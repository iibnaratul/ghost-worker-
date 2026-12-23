#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <cctype>
#include <cerrno>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <deque>
#include <mutex>
#include <new>
#include <string>
#include <unordered_map>
#include <vector>

#if GHOST_HAS_LLAMA
#include "llama.h"
#endif

#ifndef GHOST_LLAMA_REF
#define GHOST_LLAMA_REF "unknown"
#endif
#ifndef GHOST_LLAMA_COMMIT
#define GHOST_LLAMA_COMMIT "unknown"
#endif
#ifndef GHOST_LLAMA_DATE
#define GHOST_LLAMA_DATE "unknown"
#endif
#ifndef GHOST_ARM_ARCH
#define GHOST_ARM_ARCH "unknown"
#endif

#define LOG_TAG "GhostLlamaJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Strict JNI handle & error contract:
//   >= 1 : Opaque POSITIVE session ID mapped in g_sessions (NEVER a raw pointer,
//          preventing ARM64 TBI/MTE 0xB4xxxxxx tagged pointers from turning negative!).
//    0   : Invalid / uninitialized handle.
//   -1   : File not found / permission denied / unreadable fd
//   -2   : Context creation failed / out-of-memory
//   -3   : Prompt exceeds configured context window
//   -4   : llama_process / tokenize failed
//   -5   : Missing TokenCallback.onToken method
//   -6   : Invalid session handle
//   -7   : Unsupported model architecture
//   -8   : Unsupported GGUF version
//   -9   : Unsupported tensor type
//   -10  : mmap failure (even after non-mmap fallback)
//   -11  : Invalid or corrupted GGUF data
//   -12  : Generation aborted/cancelled (user cancel or watchdog)
//   -13  : Backend graph/ubatch compute error (fail-fast abort, e.g. ggml error 1)
//   -100 : Compiled without llama.cpp sources (GHOST_HAS_LLAMA=0)
namespace {

constexpr size_t kMaxLogLines = 64;
constexpr size_t kMaxLogLineChars = 256;

enum GenPhase : int {
    PHASE_IDLE = 0,
    PHASE_TEMPLATE = 1,
    PHASE_TOKENIZE = 2,
    PHASE_PREFILL = 3,
    PHASE_SAMPLING = 4,
    PHASE_DECODING = 5,
    PHASE_DONE = 6,
};

const char* phase_name(int p) {
    switch (p) {
        case PHASE_TEMPLATE: return "TEMPLATE";
        case PHASE_TOKENIZE: return "TOKENIZE";
        case PHASE_PREFILL: return "PREFILL";
        case PHASE_SAMPLING: return "SAMPLING";
        case PHASE_DECODING: return "DECODING";
        case PHASE_DONE: return "DONE";
        default: return "IDLE";
    }
}

int64_t now_ms() {
    using namespace std::chrono;
    return duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count();
}

struct GhostSession {
#if GHOST_HAS_LLAMA
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    uint32_t n_ctx = 1024;
    uint32_t n_batch = 32;
    uint32_t n_ubatch = 32;
    int32_t n_threads = 4;
    int32_t flash_attn_mode = 0; // 0=DISABLED, -1=AUTO, 1=ENABLED
#endif
    std::string load_mode = "unknown";
    std::string load_cfg_summary = "none";
    std::mutex meta_mutex;
    std::string chat_template_mode = "none";
    std::string sampler_summary = "none";
    std::string stop_ids_summary = "none";
    std::atomic<bool> cancel_requested{false};
    std::atomic<int> gen_phase{PHASE_IDLE};
    std::atomic<int> gen_tokens{0};
    std::atomic<int> gen_jni_emits{0};
    std::atomic<int64_t> gen_start_ms{0};
    std::atomic<int64_t> gen_ttft_ms{-1};
    std::atomic<int64_t> gen_last_tok_ms{0};
    std::mutex mutex;
};

// Fail-fast latch tripped inside ghost_llama_log_cb on ggml backend/ubatch compute errors
// so llama_process aborts immediately (<1s) instead of waiting for the 30s TTFT watchdog.
std::atomic<bool> g_compute_error_latched{false};

#if GHOST_HAS_LLAMA
bool ghost_abort_cb(void* data) {
    if (!data) return g_compute_error_latched.load(std::memory_order_relaxed);
    auto* session = static_cast<GhostSession*>(data);
    return session->cancel_requested.load(std::memory_order_relaxed) ||
           g_compute_error_latched.load(std::memory_order_relaxed);
}
#endif

std::mutex g_sessions_mutex;
std::unordered_map<int64_t, GhostSession*> g_sessions;
std::atomic<int64_t> g_next_session_id{1};

std::mutex g_log_mutex;
std::deque<std::string> g_log_ring;
std::string g_last_load_mode;
std::string g_last_load_cfg;
std::string g_last_compute_error;

void clear_log_ring() {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    g_log_ring.clear();
}

void push_log_line(const char* level_tag, const char* raw) {
    if (!raw || raw[0] == '\0') return;
    std::string line(raw);
    while (!line.empty() && (line.back() == '\n' || line.back() == '\r')) {
        line.pop_back();
    }
    if (line.empty()) return;
    if (line.size() > kMaxLogLineChars) {
        line.resize(kMaxLogLineChars);
    }
    std::string entry = std::string("[") + level_tag + "] " + line;
    std::lock_guard<std::mutex> lock(g_log_mutex);
    g_log_ring.push_back(entry);
    while (g_log_ring.size() > kMaxLogLines) {
        g_log_ring.pop_front();
    }
}

std::string get_log_ring_joined() {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    std::string out;
    for (size_t i = 0; i < g_log_ring.size(); ++i) {
        if (i > 0) out.push_back('\n');
        out += g_log_ring[i];
    }
    return out;
}

void set_session_meta(GhostSession* session, const std::string& tmpl, const std::string& sampler, const std::string& stops) {
    std::lock_guard<std::mutex> lock(session->meta_mutex);
    session->chat_template_mode = tmpl;
    session->sampler_summary = sampler;
    session->stop_ids_summary = stops;
}

void log_stage(int64_t t_start, const char* level, const std::string& msg) {
    const int64_t dt = (t_start > 0) ? (now_ms() - t_start) : 0;
    const std::string line = "[+" + std::to_string(dt) + "ms] " + msg;
    push_log_line(level, line.c_str());
    LOGI("%s", line.c_str());
}

std::string sanitize_mutf8(const std::string& in) {
    std::string out;
    out.reserve(in.size());
    const size_t n = in.size();
    size_t i = 0;
    while (i < n) {
        const unsigned char c0 = static_cast<unsigned char>(in[i]);
        if (c0 == 0x00) {
            out.push_back(' ');
            i++;
        } else if (c0 < 0x80) {
            out.push_back(static_cast<char>(c0));
            i++;
        } else if ((c0 & 0xE0) == 0xC0 && i + 1 < n && (static_cast<unsigned char>(in[i + 1]) & 0xC0) == 0x80) {
            out.push_back(in[i]);
            out.push_back(in[i + 1]);
            i += 2;
        } else if ((c0 & 0xF0) == 0xE0 && i + 2 < n &&
                   (static_cast<unsigned char>(in[i + 1]) & 0xC0) == 0x80 &&
                   (static_cast<unsigned char>(in[i + 2]) & 0xC0) == 0x80) {
            out.push_back(in[i]);
            out.push_back(in[i + 1]);
            out.push_back(in[i + 2]);
            i += 3;
        } else if ((c0 & 0xF8) == 0xF0 && i + 3 < n &&
                   (static_cast<unsigned char>(in[i + 1]) & 0xC0) == 0x80 &&
                   (static_cast<unsigned char>(in[i + 2]) & 0xC0) == 0x80 &&
                   (static_cast<unsigned char>(in[i + 3]) & 0xC0) == 0x80) {
            // 4-byte UTF-8 is rejected by Android ART NewStringUTF (Modified UTF-8).
            out.push_back('?');
            i += 4;
        } else {
            out.push_back('?');
            i++;
        }
    }
    return out;
}

std::string escape_preview(const std::string& s, size_t max_chars = 96) {
    std::string out;
    out.reserve(std::min(s.size(), max_chars));
    for (size_t i = 0; i < s.size() && out.size() < max_chars; ++i) {
        char c = s[i];
        if (c == '\n') out += "\\n";
        else if (c == '\r') continue;
        else out.push_back(c);
    }
    out = sanitize_mutf8(out);
    if (s.size() > max_chars) out += "...";
    return out;
}

// Emits UTF-8 bytes directly via onTokenBytes([B)V when available (safe for 4-byte UTF-8 emojis
// and multi-byte Bangla text without Android ART Modified-UTF-8 CheckJNI issues).
bool emit_utf8_to_kotlin(
        JNIEnv* env,
        jobject callback,
        jmethodID on_token_bytes,
        jmethodID on_token_str,
        const std::string& emit) {
    if (emit.empty()) return true;
    if (on_token_bytes) {
        const jsize len = static_cast<jsize>(emit.size());
        jbyteArray arr = env->NewByteArray(len);
        if (!arr) return false;
        env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte*>(emit.data()));
        env->CallVoidMethod(callback, on_token_bytes, arr);
        env->DeleteLocalRef(arr);
    } else if (on_token_str) {
        jstring jstr = env->NewStringUTF(emit.c_str());
        if (!jstr) return false;
        env->CallVoidMethod(callback, on_token_str, jstr);
        env->DeleteLocalRef(jstr);
    } else {
        return false;
    }
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    return true;
}

std::string to_lower_copy(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) {
        return static_cast<char>(std::tolower(c));
    });
    return s;
}

void set_last_load_mode(const std::string& mode) {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    g_last_load_mode = mode;
}

std::string get_last_load_mode() {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    return g_last_load_mode;
}

void set_last_load_cfg(const std::string& cfg) {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    g_last_load_cfg = cfg;
}

std::string get_last_load_cfg() {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    return g_last_load_cfg;
}

void set_last_compute_error(const std::string& err) {
    std::string cleaned = err;
    for (char& c : cleaned) {
        if (c == '\n' || c == '\r' || c == '|') c = ' ';
    }
    if (cleaned.size() > 180) cleaned.resize(180);
    std::lock_guard<std::mutex> lock(g_log_mutex);
    g_last_compute_error = cleaned;
}

std::string get_last_compute_error() {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    return g_last_compute_error;
}

const char* flash_attn_label(int32_t mode) {
    if (mode == 1) return "ON";
    if (mode == -1) return "AUTO";
    return "OFF";
}

GhostSession* find_session(jlong handle) {
    if (handle <= 0) return nullptr;
    std::lock_guard<std::mutex> lock(g_sessions_mutex);
    auto it = g_sessions.find(static_cast<int64_t>(handle));
    return (it != g_sessions.end()) ? it->second : nullptr;
}

int64_t register_session(GhostSession* session) {
    int64_t id = g_next_session_id.fetch_add(1);
    if (id <= 0) {
        g_next_session_id.store(1);
        id = g_next_session_id.fetch_add(1);
    }
    std::lock_guard<std::mutex> lock(g_sessions_mutex);
    g_sessions[id] = session;
    return id;
}

GhostSession* unregister_session(jlong handle) {
    if (handle <= 0) return nullptr;
    std::lock_guard<std::mutex> lock(g_sessions_mutex);
    auto it = g_sessions.find(static_cast<int64_t>(handle));
    if (it == g_sessions.end()) return nullptr;
    GhostSession* session = it->second;
    g_sessions.erase(it);
    return session;
}

jlong classify_load_error_from_logs() {
    const std::string logs = to_lower_copy(get_log_ring_joined());
    if (logs.find("unknown model architecture") != std::string::npos ||
        logs.find("unsupported model architecture") != std::string::npos) {
        return -7L;
    }
    if (logs.find("unsupported gguf version") != std::string::npos ||
        logs.find("gguf version") != std::string::npos) {
        return -8L;
    }
    if (logs.find("unknown tensor type") != std::string::npos ||
        logs.find("unsupported tensor type") != std::string::npos ||
        logs.find("invalid tensor type") != std::string::npos) {
        return -9L;
    }
    if (logs.find("failed to mmap") != std::string::npos ||
        logs.find("mmap failed") != std::string::npos) {
        return -10L;
    }
    if (logs.find("failed to allocate") != std::string::npos ||
        logs.find("out of memory") != std::string::npos ||
        logs.find("cannot allocate memory") != std::string::npos) {
        return -2L;
    }
    if (logs.find("no such file") != std::string::npos ||
        logs.find("permission denied") != std::string::npos ||
        logs.find("failed to open") != std::string::npos) {
        return -1L;
    }
    if (logs.find("invalid magic") != std::string::npos ||
        logs.find("corrupt") != std::string::npos ||
        logs.find("error loading model") != std::string::npos ||
        logs.find("failed to load model") != std::string::npos) {
        return -11L;
    }
    return -1L;
}

#if GHOST_HAS_LLAMA
void ghost_llama_log_cb(enum ggml_log_level level, const char* text, void* /* user_data */) {
    if (!text) return;
    const char* tag = "INFO";
    int prio = ANDROID_LOG_INFO;
    switch (level) {
        case GGML_LOG_LEVEL_ERROR:
            tag = "ERR";
            prio = ANDROID_LOG_ERROR;
            break;
        case GGML_LOG_LEVEL_WARN:
            tag = "WARN";
            prio = ANDROID_LOG_WARN;
            break;
        case GGML_LOG_LEVEL_DEBUG:
            return;
        case GGML_LOG_LEVEL_CONT:
        case GGML_LOG_LEVEL_INFO:
        default:
            tag = "INFO";
            prio = ANDROID_LOG_INFO;
            break;
    }
    __android_log_print(prio, LOG_TAG, "%s", text);
    push_log_line(tag, text);
    if (level == GGML_LOG_LEVEL_ERROR) {
        const std::string lower = to_lower_copy(text);
        if (lower.find("failed to compute graph") != std::string::npos ||
            lower.find("graph_compute_async failed") != std::string::npos ||
            lower.find("ggml_backend_sched_graph_compute") != std::string::npos ||
            lower.find("process_ubatch: failed") != std::string::npos) {
            set_last_compute_error(text);
            g_compute_error_latched.store(true, std::memory_order_relaxed);
        }
    }
}

std::atomic<bool> g_logger_installed{false};
std::atomic<bool> g_backend_initialized{false};

void ensure_llama_ready() {
    bool expected_log = false;
    if (g_logger_installed.compare_exchange_strong(expected_log, true)) {
        llama_log_set(ghost_llama_log_cb, nullptr);
    }
    bool expected_be = false;
    if (g_backend_initialized.compare_exchange_strong(expected_be, true)) {
        llama_backend_init();
    }
}

// Applies the model's own GGUF tokenizer.chat_template when available,
// falling back to ChatML for Qwen/SmolLM2-style prompts if metadata is missing/rejected.
std::string apply_model_chat_template(
        const llama_model* model,
        const std::string& raw_user_prompt,
        bool& out_template_applied,
        std::string& out_mode) {
    out_template_applied = false;
    out_mode = "raw";

    // Avoid double-wrapping prompts that already carry explicit ChatML markers.
    if (raw_user_prompt.find("<|im_start|>") != std::string::npos) {
        out_template_applied = true;
        out_mode = "preformatted";
        return raw_user_prompt;
    }

    const char* model_tmpl = llama_model_chat_template(model, nullptr);
    const char* sys_prompt = "You are GHOST//WORKER, a concise, accurate offline assistant.";
    llama_chat_message msgs[2] = {
        { "system", sys_prompt },
        { "user", raw_user_prompt.c_str() },
    };

    if (model_tmpl && model_tmpl[0] != '\0') {
        int32_t needed = llama_chat_apply_template(model_tmpl, msgs, 2, true, nullptr, 0);
        if (needed > 0 && needed < 16384) {
            std::string formatted(static_cast<size_t>(needed) + 1, '\0');
            int32_t written = llama_chat_apply_template(
                model_tmpl, msgs, 2, true, formatted.data(), static_cast<int32_t>(formatted.size())
            );
            if (written > 0) {
                formatted.resize(static_cast<size_t>(written));
                out_template_applied = true;
                out_mode = "gguf-template";
                return formatted;
            }
        }
    }

    // Fallback to standard ChatML template (works for Qwen2.5/Qwen3/SmolLM2-Instruct).
    int32_t needed = llama_chat_apply_template("chatml", msgs, 2, true, nullptr, 0);
    if (needed > 0 && needed < 16384) {
        std::string formatted(static_cast<size_t>(needed) + 1, '\0');
        int32_t written = llama_chat_apply_template(
            "chatml", msgs, 2, true, formatted.data(), static_cast<int32_t>(formatted.size())
        );
        if (written > 0) {
            formatted.resize(static_cast<size_t>(written));
            out_template_applied = true;
            out_mode = "chatml-builtin";
            return formatted;
        }
    }

    // Deterministic inline ChatML fallback if built-in matcher declined.
    out_template_applied = true;
    out_mode = "chatml-inline";
    return std::string("<|im_start|>system\n") + sys_prompt +
           "<|im_end|>\n<|im_start|>user\n" + raw_user_prompt +
           "<|im_end|>\n<|im_start|>assistant\n";
}
#endif

// Common EOS / end-of-turn stop sequences checked during streaming.
const char* kStopStrings[] = {
    "<|im_end|>",
    "<|endoftext|>",
    "<|eot_id|>",
    "<|end|>",
    "</s>",
};

// Returns length of prefix safe to emit (holding back potential partial stop string)
// and sets out_stopped = true if a full stop string was matched (and strips it).
size_t check_stop_strings(std::string& buffer, bool& out_stopped) {
    out_stopped = false;
    size_t earliest_match = std::string::npos;
    for (const char* stop : kStopStrings) {
        size_t pos = buffer.find(stop);
        if (pos != std::string::npos && pos < earliest_match) {
            earliest_match = pos;
        }
    }
    if (earliest_match != std::string::npos) {
        out_stopped = true;
        return earliest_match;
    }

    // Hold back tail if it matches a prefix of any stop string
    size_t hold = 0;
    for (const char* stop : kStopStrings) {
        std::string st(stop);
        size_t max_check = std::min(buffer.size(), st.size() - 1);
        for (size_t k = max_check; k > 0; --k) {
            if (buffer.compare(buffer.size() - k, k, st, 0, k) == 0) {
                if (k > hold) hold = k;
                break;
            }
        }
    }
    return buffer.size() - hold;
}

// Validates UTF-8 prefix boundary so partial multi-byte characters (e.g. Bengali)
// wait for the next token instead of passing invalid Modified UTF-8 to NewStringUTF.
size_t utf8_complete_prefix_len(const std::string& s, size_t max_len) {
    size_t len = std::min(s.size(), max_len);
    if (len == 0) return 0;
    size_t i = len;
    size_t back = 0;
    while (i > 0 && back < 4) {
        unsigned char c = static_cast<unsigned char>(s[i - 1]);
        if ((c & 0xC0) == 0x80) {
            i--;
            back++;
        } else {
            size_t expected = 1;
            if ((c & 0xE0) == 0xC0) expected = 2;
            else if ((c & 0xF0) == 0xE0) expected = 3;
            else if ((c & 0xF8) == 0xF0) expected = 4;
            else return len;
            size_t available = len - (i - 1);
            if (available < expected) {
                return i - 1;
            }
            return len;
        }
    }
    return len;
}

} // namespace

extern "C" {

static jlong run_load_model(
        JNIEnv* env,
        jint fd,
        jstring modelPath,
        jint contextLength,
        jint threads,
        jint batchSize,
        jint ubatchSize,
        jint flashAttnMode) {
#if GHOST_HAS_LLAMA
    clear_log_ring();
    set_last_load_mode("");
    set_last_load_cfg("");
    set_last_compute_error("");
    g_compute_error_latched.store(false);
    ensure_llama_ready();

    const char* path_chars = modelPath ? env->GetStringUTFChars(modelPath, nullptr) : nullptr;
    std::string resolved_path = path_chars ? path_chars : "";
    if (path_chars) env->ReleaseStringUTFChars(modelPath, path_chars);

    if (fd < 0 && resolved_path.rfind("content://", 0) == 0) {
        push_log_line("ERR", "Native side received content:// URI directly; filesystem path or fd required.");
        return -1L;
    }

    const std::string target_path = (fd >= 0) ? ("/proc/self/fd/" + std::to_string(fd)) : resolved_path;
    if (target_path.empty()) {
        push_log_line("ERR", "No model path or valid fd provided.");
        return -1L;
    }

    errno = 0;
    FILE* probe = std::fopen(target_path.c_str(), "rb");
    if (!probe) {
        const int err = errno;
        std::string msg = "Cannot open model path '" + target_path + "': errno=" + std::to_string(err) + " (" + std::strerror(err) + ")";
        LOGE("%s", msg.c_str());
        push_log_line("ERR", msg.c_str());
        return -1L;
    }
    std::fclose(probe);

    const uint32_t safe_ctx = static_cast<uint32_t>(contextLength >= 256 ? contextLength : 1024);
    const int32_t safe_threads = static_cast<int32_t>(threads >= 1 ? (threads > 8 ? 8 : threads) : 4);
    uint32_t safe_batch = static_cast<uint32_t>(batchSize >= 8 ? batchSize : 16);
    if (safe_batch > safe_ctx) safe_batch = safe_ctx;
    uint32_t safe_ubatch = static_cast<uint32_t>(ubatchSize >= 8 ? ubatchSize : 16);
    if (safe_ubatch > safe_batch) safe_ubatch = safe_batch;
    const int32_t safe_fa = (flashAttnMode == 1 || flashAttnMode == 0 || flashAttnMode == -1) ? flashAttnMode : -1;

    push_log_line("INFO", ("BUILD ref=" GHOST_LLAMA_REF " commit=" GHOST_LLAMA_COMMIT " (" GHOST_LLAMA_DATE ") arch=" GHOST_ARM_ARCH " backend=CPU(ngl=0)"));
    const char* sys_info = llama_print_system_info();
    if (sys_info && sys_info[0] != '\0') {
        push_log_line("INFO", (std::string("SYSINFO ") + sys_info).c_str());
    }
    push_log_line("INFO", ("Loading " + target_path + " fa=" + flash_attn_label(safe_fa) +
        " ctx=" + std::to_string(safe_ctx) + " b=" + std::to_string(safe_batch) +
        " ub=" + std::to_string(safe_ubatch) + " thr=" + std::to_string(safe_threads) +
        " kv=f16/f16 ngl=0").c_str());

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0; // Explicit CPU-only backend (zero GPU/Vulkan/OpenCL offload).
    mparams.load_mode = LLAMA_LOAD_MODE_MMAP;
    std::string active_mode = "mmap";
    llama_model* model = llama_model_load_from_file(target_path.c_str(), mparams);

    if (!model) {
        jlong err_after_mmap = classify_load_error_from_logs();
        const bool should_retry_nommap = (err_after_mmap != -7L && err_after_mmap != -8L && err_after_mmap != -9L);
        if (should_retry_nommap) {
            push_log_line("WARN", "mmap load returned null; retrying with LLAMA_LOAD_MODE_NONE (non-mmap fallback)...");
            mparams.load_mode = LLAMA_LOAD_MODE_NONE;
            active_mode = "no-mmap (fallback)";
            model = llama_model_load_from_file(target_path.c_str(), mparams);
        }
        if (!model) {
            jlong code = classify_load_error_from_logs();
            if (code == -1L && err_after_mmap == -10L) code = -10L;
            LOGE("llama_model_load_from_file failed for %s (classified code=%lld)", target_path.c_str(), static_cast<long long>(code));
            return code;
        }
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = safe_ctx;
    cparams.n_batch = safe_batch;
    cparams.n_ubatch = safe_ubatch;
    cparams.n_threads = safe_threads;
    cparams.n_threads_batch = safe_threads;
    cparams.type_k = GGML_TYPE_F16;
    cparams.type_v = GGML_TYPE_F16;
    cparams.offload_kqv = false;
    cparams.op_offload = false;
    cparams.flash_attn_type =
        (safe_fa == 1) ? LLAMA_FLASH_ATTN_TYPE_ENABLED :
        (safe_fa == -1) ? LLAMA_FLASH_ATTN_TYPE_AUTO :
        LLAMA_FLASH_ATTN_TYPE_DISABLED;

    llama_context* ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        push_log_line("ERR", ("llama_init_from_model failed (ctx=" + std::to_string(safe_ctx) +
            ", b=" + std::to_string(safe_batch) + ", ub=" + std::to_string(safe_ubatch) +
            ", fa=" + flash_attn_label(safe_fa) + ")").c_str());
        llama_model_free(model);
        return -2L;
    }

    auto* session = new (std::nothrow) GhostSession();
    if (!session) {
        llama_free(ctx);
        llama_model_free(model);
        push_log_line("ERR", "Out of memory allocating GhostSession.");
        return -2L;
    }
    session->model = model;
    session->ctx = ctx;
    session->n_ctx = safe_ctx;
    session->n_batch = safe_batch;
    session->n_ubatch = safe_ubatch;
    session->n_threads = safe_threads;
    session->flash_attn_mode = safe_fa;
    session->load_mode = active_mode;

    std::string cfg_summary = std::string("CPU(ngl=0) fa=") + flash_attn_label(safe_fa) +
        " ctx=" + std::to_string(safe_ctx) +
        " b/ub=" + std::to_string(safe_batch) + "/" + std::to_string(safe_ubatch) +
        " thr=" + std::to_string(safe_threads) +
        " kv=f16/f16 mode=" + active_mode;
    session->load_cfg_summary = cfg_summary;

    // Register cooperative abort callback so both cancel AND latched compute errors abort immediately.
    llama_set_abort_callback(ctx, ghost_abort_cb, session);

    set_last_load_mode(active_mode);
    set_last_load_cfg(cfg_summary);
    int64_t handle_id = register_session(session);
    const char* has_tmpl = llama_model_chat_template(model, nullptr);
    std::string ok_msg = "Loaded GGUF session id=" + std::to_string(handle_id) +
        " " + cfg_summary + " chat_tmpl=" + std::string(has_tmpl ? "present" : "missing");
    LOGI("%s", ok_msg.c_str());
    push_log_line("INFO", ok_msg.c_str());
    return static_cast<jlong>(handle_id);
#else
    (void) env; (void) fd; (void) modelPath; (void) contextLength; (void) threads;
    (void) batchSize; (void) ubatchSize; (void) flashAttnMode;
    LOGE("Compiled without LLAMA_CPP_DIR; nativeLoadModel unavailable.");
    return -100L;
#endif
}

JNIEXPORT jlong JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeLoadModel(
        JNIEnv* env,
        jobject /* thiz */,
        jint fd,
        jstring modelPath,
        jint contextLength,
        jint threads) {
    // Proven Nothing Phone 3a defaults: batch=16, ubatch=16, flash_attn=AUTO (-1).
    return run_load_model(env, fd, modelPath, contextLength, threads, 16, 16, -1);
}

JNIEXPORT jlong JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeLoadModelEx(
        JNIEnv* env,
        jobject /* thiz */,
        jint fd,
        jstring modelPath,
        jint contextLength,
        jint threads,
        jint batchSize,
        jint ubatchSize,
        jint flashAttnMode) {
    return run_load_model(env, fd, modelPath, contextLength, threads, batchSize, ubatchSize, flashAttnMode);
}

static jint run_generate_stream(
        JNIEnv* env,
        jlong handle,
        jstring prompt,
        jint maxTokens,
        jfloat temperature,
        jfloat topP,
        jint topK,
        jboolean useChatTemplate,
        jobject callback) {
#if GHOST_HAS_LLAMA
    GhostSession* session = find_session(handle);
    if (!session) return -6;
    std::lock_guard<std::mutex> lock(session->mutex);
    if (!session->model || !session->ctx) return -6;

    session->cancel_requested.store(false);
    g_compute_error_latched.store(false);
    set_last_compute_error("");
    session->gen_tokens.store(0);
    session->gen_jni_emits.store(0);
    session->gen_ttft_ms.store(-1);
    const int64_t t_start = now_ms();
    session->gen_start_ms.store(t_start);
    session->gen_last_tok_ms.store(t_start);
    session->gen_phase.store(PHASE_TEMPLATE);

    const char* p_chars = prompt ? env->GetStringUTFChars(prompt, nullptr) : nullptr;
    std::string raw_prompt = p_chars ? p_chars : "";
    if (p_chars) env->ReleaseStringUTFChars(prompt, p_chars);

    jclass cb_cls = env->GetObjectClass(callback);
    jmethodID on_token_bytes = env->GetMethodID(cb_cls, "onTokenBytes", "([B)V");
    if (env->ExceptionCheck()) env->ExceptionClear();
    jmethodID on_token_str = env->GetMethodID(cb_cls, "onToken", "(Ljava/lang/String;)V");
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(cb_cls);
    if (!on_token_bytes && !on_token_str) {
        session->gen_phase.store(PHASE_IDLE);
        return -5;
    }

    // Step 1: Build prompt (raw completion bypasses chat template for engine isolation).
    bool tmpl_applied = false;
    std::string tmpl_mode = "raw-completion";
    std::string prompt_str = raw_prompt;
    if (useChatTemplate == JNI_TRUE) {
        prompt_str = apply_model_chat_template(session->model, raw_prompt, tmpl_applied, tmpl_mode);
    }
    const float safe_temp = (temperature == temperature && temperature >= 0.0f) ? temperature : 0.0f;
    const float safe_top_p = (topP == topP && topP > 0.0f && topP <= 1.0f) ? topP : 0.9f;
    const int32_t safe_top_k = (topK > 0) ? topK : 40;
    const std::string sampler_desc = (safe_temp <= 0.001f)
        ? "greedy(temp=0.0,pen=off)"
        : ("top_k=" + std::to_string(safe_top_k) + ",top_p=" + std::to_string(safe_top_p).substr(0, 4) +
           ",temp=" + std::to_string(safe_temp).substr(0, 4) + ",pen=1.10(64)");

    // Step 2: Tokenize and resolve explicit stop token IDs (EOS, EOT, <|im_end|>, <|endoftext|>, ...).
    session->gen_phase.store(PHASE_TOKENIZE);
    const llama_vocab* vocab = llama_model_get_vocab(session->model);
    std::vector<llama_token> stop_ids;
    std::string stop_desc;
    auto add_stop_id = [&](llama_token tid, const char* label) {
        if (tid < 0) return;
        for (llama_token existing : stop_ids) {
            if (existing == tid) return;
        }
        stop_ids.push_back(tid);
        if (!stop_desc.empty()) stop_desc += ",";
        stop_desc += std::to_string(tid) + "(" + label + ")";
    };

    const llama_token bos_id = llama_vocab_bos(vocab);
    const llama_token eos_id = llama_vocab_eos(vocab);
    const llama_token eot_id = llama_vocab_eot(vocab);
    add_stop_id(eos_id, "eos");
    add_stop_id(eot_id, "eot");
    for (const char* stop_str : kStopStrings) {
        llama_token tmp_tok[4] = {-1, -1, -1, -1};
        const int nt = llama_tokenize(
            vocab, stop_str, static_cast<int32_t>(std::strlen(stop_str)), tmp_tok, 4, false, true
        );
        if (nt == 1 && tmp_tok[0] >= 0) {
            add_stop_id(tmp_tok[0], stop_str);
        }
    }
    if (stop_desc.empty()) stop_desc = "eog-only";
    set_session_meta(session, tmpl_mode, sampler_desc, stop_desc);

    log_stage(t_start, "INFO", "PROMPT_BUILT mode=" + tmpl_mode + " chars=" + std::to_string(prompt_str.size()) +
        " preview=\"" + escape_preview(prompt_str) + "\"");
    log_stage(t_start, "INFO", "STOP_IDS bos=" + std::to_string(bos_id) + " stops=[" + stop_desc + "]");

    std::vector<llama_token> tokens(prompt_str.size() + 64);
    const bool add_bos = (useChatTemplate == JNI_FALSE) || !tmpl_applied;
    int n_tokens = llama_tokenize(
        vocab,
        prompt_str.c_str(),
        static_cast<int32_t>(prompt_str.size()),
        tokens.data(),
        static_cast<int32_t>(tokens.size()),
        add_bos,
        true
    );
    if (n_tokens < 0) {
        tokens.resize(static_cast<size_t>(-n_tokens));
        n_tokens = llama_tokenize(
            vocab,
            prompt_str.c_str(),
            static_cast<int32_t>(prompt_str.size()),
            tokens.data(),
            static_cast<int32_t>(tokens.size()),
            add_bos,
            true
        );
    }
    if (n_tokens <= 0) {
        log_stage(t_start, "ERR", "TOKENIZE failed: returned " + std::to_string(n_tokens));
        session->gen_phase.store(PHASE_IDLE);
        return -4;
    }
    if (static_cast<uint32_t>(n_tokens) >= session->n_ctx) {
        log_stage(t_start, "ERR", "TOKENIZE overflow: prompt=" + std::to_string(n_tokens) + " >= ctx=" + std::to_string(session->n_ctx));
        session->gen_phase.store(PHASE_IDLE);
        return -3;
    }
    tokens.resize(static_cast<size_t>(n_tokens));
    log_stage(t_start, "INFO", "TOKENIZED n=" + std::to_string(n_tokens) + "/" + std::to_string(session->n_ctx) +
        " add_bos=" + (add_bos ? "1" : "0") + " sampler=" + sampler_desc + " cb=" + (on_token_bytes ? "bytes" : "str"));

    // Step 3: Clear KV cache cleanly for back-to-back generations and prefill prompt in safe n_batch chunks.
    session->gen_phase.store(PHASE_PREFILL);
    if (auto* mem = llama_get_memory(session->ctx)) {
        llama_memory_clear(mem, true);
    }

    llama_batch_ext* batch = llama_batch_ext_init(session->ctx);
    if (!batch) {
        log_stage(t_start, "ERR", "llama_batch_ext_init failed.");
        session->gen_phase.store(PHASE_IDLE);
        return -2;
    }

    const uint32_t max_batch_u = llama_n_batch(session->ctx);
    const int32_t max_batch = (max_batch_u > 0) ? static_cast<int32_t>(max_batch_u) : static_cast<int32_t>(session->n_batch);
    log_stage(t_start, "INFO", "PREFILL_START tokens=" + std::to_string(n_tokens) +
        " b/ub=" + std::to_string(max_batch) + "/" + std::to_string(session->n_ubatch) +
        " fa=" + flash_attn_label(session->flash_attn_mode) +
        " thr=" + std::to_string(session->n_threads) +
        " ctx=" + std::to_string(session->n_ctx));

    llama_pos cur_pos = 0;
    int32_t last_logits_idx = -1;
    int32_t prefill_chunks = 0;
    for (int32_t offset = 0; offset < n_tokens; offset += max_batch) {
        if (g_compute_error_latched.load()) {
            log_stage(t_start, "ERR", "COMPUTE_FAILED latched before prefill chunk=" + std::to_string(prefill_chunks) +
                " detail=" + get_last_compute_error());
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_IDLE);
            return -13;
        }
        if (session->cancel_requested.load()) {
            log_stage(t_start, "WARN", "CANCELLED during prefill before chunk " + std::to_string(prefill_chunks));
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_DONE);
            return -12;
        }
        int32_t chunk = n_tokens - offset;
        if (chunk > max_batch) chunk = max_batch;

        llama_batch_ext_clear(batch);
        last_logits_idx = -1;
        for (int32_t j = 0; j < chunk; ++j) {
            int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[static_cast<size_t>(offset + j)]);
            if (idx < 0) {
                log_stage(t_start, "ERR", "llama_batch_ext_add_token failed at offset=" + std::to_string(offset));
                llama_batch_ext_free(batch);
                session->gen_phase.store(PHASE_IDLE);
                return -4;
            }
            llama_pos pos = cur_pos + j;
            llama_batch_ext_set_pos(batch, idx, &pos);
            if (offset + j == n_tokens - 1) {
                llama_batch_ext_set_output_logits(batch, idx, true);
                last_logits_idx = idx;
            }
        }
        cur_pos += chunk;
        prefill_chunks++;

        int32_t rc = llama_process(session->ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (g_compute_error_latched.load()) {
            log_stage(t_start, "ERR", "COMPUTE_FAILED stage=prefill chunk=" + std::to_string(prefill_chunks) +
                " tokens=" + std::to_string(n_tokens) + " b/ub=" + std::to_string(max_batch) + "/" +
                std::to_string(session->n_ubatch) + " rc=" + std::to_string(rc) +
                " detail=" + get_last_compute_error());
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_IDLE);
            return -13;
        }
        if (session->cancel_requested.load()) {
            log_stage(t_start, "WARN", "ABORTED inside llama_process prefill chunk=" + std::to_string(prefill_chunks));
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_DONE);
            return -12;
        }
        if (rc != 0) {
            std::string err_msg = "PREFILL failed chunk=" + std::to_string(prefill_chunks) +
                " tokens=" + std::to_string(n_tokens) + " b/ub=" + std::to_string(max_batch) + "/" +
                std::to_string(session->n_ubatch) + " rc=" + std::to_string(rc);
            set_last_compute_error(err_msg);
            log_stage(t_start, "ERR", err_msg);
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_IDLE);
            return (rc == -1 || rc == 1) ? -13 : -4;
        }
    }
    if (last_logits_idx < 0) {
        log_stage(t_start, "ERR", "PREFILL produced invalid last_logits_idx=-1");
        llama_batch_ext_free(batch);
        session->gen_phase.store(PHASE_IDLE);
        return -4;
    }
    log_stage(t_start, "INFO", "PREFILL_END chunks=" + std::to_string(prefill_chunks) + " logits_idx=" + std::to_string(last_logits_idx));

    // Step 4: Initialize sampler safely — pure GREEDY at temp <= 0.001, zero penalty corruption.
    session->gen_phase.store(PHASE_SAMPLING);
    auto sparams = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(sparams);
    if (!smpl) {
        llama_batch_ext_free(batch);
        session->gen_phase.store(PHASE_IDLE);
        return -2;
    }
    if (safe_temp <= 0.001f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(safe_top_k));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(safe_top_p, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_penalties(
            llama_vocab_n_tokens(vocab),
            64,
            1.10f,
            0.0f,
            0.0f
        ));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(safe_temp));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    int32_t budget = maxTokens > 0 ? maxTokens : 256;
    if (static_cast<uint32_t>(n_tokens + budget) > session->n_ctx) {
        budget = static_cast<int32_t>(session->n_ctx) - n_tokens - 1;
    }
    if (budget <= 0) {
        log_stage(t_start, "WARN", "Zero token budget remaining after prompt.");
        llama_sampler_free(smpl);
        llama_batch_ext_free(batch);
        session->gen_phase.store(PHASE_DONE);
        return 0;
    }

    auto is_stop_token = [&](llama_token tok) -> bool {
        if (llama_vocab_is_eog(vocab, tok)) return true;
        for (llama_token s : stop_ids) {
            if (tok == s) return true;
        }
        return false;
    };

    std::string pending_out;
    int generated = 0;
    int jni_emits = 0;
    int32_t sample_idx = last_logits_idx;
    bool hit_stop = false;

    for (int32_t i = 0; i < budget; ++i) {
        if (session->cancel_requested.load()) {
            log_stage(t_start, "WARN", "CANCELLED after sampled=" + std::to_string(generated) + " emits=" + std::to_string(jni_emits));
            llama_sampler_free(smpl);
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_DONE);
            return -12;
        }

        llama_token new_token = llama_sampler_sample(smpl, session->ctx, sample_idx);
        llama_sampler_accept(smpl, new_token);

        if (is_stop_token(new_token)) {
            log_stage(t_start, "INFO", "STOP_TOKEN step=" + std::to_string(i) + " id=" + std::to_string(new_token));
            hit_stop = true;
            break;
        }

        char piece_buf[256];
        int n = llama_token_to_piece(vocab, new_token, piece_buf, sizeof(piece_buf), 0, true);
        std::string piece_str;
        if (n > 0) {
            piece_str.assign(piece_buf, static_cast<size_t>(n));
        } else if (n < 0) {
            std::vector<char> dyn(static_cast<size_t>(-n));
            int n2 = llama_token_to_piece(vocab, new_token, dyn.data(), static_cast<int32_t>(dyn.size()), 0, true);
            if (n2 > 0) piece_str.assign(dyn.data(), static_cast<size_t>(n2));
        }

        generated++;
        session->gen_tokens.store(generated);
        session->gen_last_tok_ms.store(now_ms());
        if (generated == 1) {
            const int64_t ttft = now_ms() - t_start;
            session->gen_ttft_ms.store(ttft);
            session->gen_phase.store(PHASE_DECODING);
            log_stage(t_start, "INFO", "FIRST_TOKEN id=" + std::to_string(new_token) + " bytes=" + std::to_string(piece_str.size()) + " ttft=" + std::to_string(ttft) + "ms");
        } else if (generated <= 6 || (generated % 16) == 0) {
            log_stage(t_start, "INFO", "SAMPLED #" + std::to_string(generated) + " id=" + std::to_string(new_token) + " bytes=" + std::to_string(piece_str.size()));
        }

        if (!piece_str.empty()) {
            pending_out.append(piece_str);
            bool stop_str = false;
            size_t stop_safe_len = check_stop_strings(pending_out, stop_str);
            size_t emit_len = stop_str ? stop_safe_len : utf8_complete_prefix_len(pending_out, stop_safe_len);
            if (emit_len > 0) {
                std::string emit = pending_out.substr(0, emit_len);
                pending_out.erase(0, emit_len);
                if (!emit_utf8_to_kotlin(env, callback, on_token_bytes, on_token_str, emit)) {
                    log_stage(t_start, "ERR", "JNI callback failed/threw at step=" + std::to_string(i));
                    hit_stop = true;
                    break;
                }
                jni_emits++;
                session->gen_jni_emits.store(jni_emits);
            }
            if (stop_str) {
                log_stage(t_start, "INFO", "STOP_STRING step=" + std::to_string(i) + " id=" + std::to_string(new_token));
                hit_stop = true;
                break;
            }
        }

        if (i + 1 >= budget) break;

        llama_batch_ext_clear(batch);
        int32_t next_idx = llama_batch_ext_add_token(batch, 0, new_token);
        if (next_idx < 0) {
            log_stage(t_start, "ERR", "llama_batch_ext_add_token failed on step=" + std::to_string(i));
            llama_sampler_free(smpl);
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_IDLE);
            return -4;
        }
        llama_pos next_pos = cur_pos++;
        llama_batch_ext_set_pos(batch, next_idx, &next_pos);
        llama_batch_ext_set_output_logits(batch, next_idx, true);
        sample_idx = next_idx;

        int32_t rc = llama_process(session->ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (g_compute_error_latched.load()) {
            log_stage(t_start, "ERR", "COMPUTE_FAILED stage=decode step=" + std::to_string(i) +
                " sampled=" + std::to_string(generated) + " rc=" + std::to_string(rc) +
                " detail=" + get_last_compute_error());
            llama_sampler_free(smpl);
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_IDLE);
            return -13;
        }
        if (session->cancel_requested.load()) {
            log_stage(t_start, "WARN", "ABORTED inside llama_process decode after sampled=" + std::to_string(generated));
            llama_sampler_free(smpl);
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_DONE);
            return -12;
        }
        if (rc != 0) {
            std::string err_msg = "DECODE failed step=" + std::to_string(i) + " rc=" + std::to_string(rc);
            set_last_compute_error(err_msg);
            log_stage(t_start, "ERR", err_msg);
            llama_sampler_free(smpl);
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_IDLE);
            return (rc == -1 || rc == 1) ? -13 : -4;
        }
    }

    // Flush any trailing valid UTF-8 characters buffered inside pending_out
    if (!hit_stop && !pending_out.empty()) {
        size_t flush_len = utf8_complete_prefix_len(pending_out, pending_out.size());
        if (flush_len > 0) {
            std::string emit = pending_out.substr(0, flush_len);
            if (emit_utf8_to_kotlin(env, callback, on_token_bytes, on_token_str, emit)) {
                jni_emits++;
                session->gen_jni_emits.store(jni_emits);
            }
        }
    }

    log_stage(t_start, "INFO", "GEN_DONE sampled=" + std::to_string(generated) + " jni_emits=" + std::to_string(jni_emits) +
        (hit_stop ? " stop=eos_or_seq" : " stop=max_tokens"));
    session->gen_phase.store(PHASE_DONE);
    llama_sampler_free(smpl);
    llama_batch_ext_free(batch);
    return generated;
#else
    (void) env; (void) handle; (void) prompt; (void) maxTokens; (void) temperature;
    (void) topP; (void) topK; (void) useChatTemplate; (void) callback;
    return -100;
#endif
}

JNIEXPORT jint JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeGenerateStream(
        JNIEnv* env,
        jobject /* thiz */,
        jlong handle,
        jstring prompt,
        jint maxTokens,
        jfloat temperature,
        jobject callback) {
    return run_generate_stream(env, handle, prompt, maxTokens, temperature, 0.9f, 40, JNI_TRUE, callback);
}

JNIEXPORT jint JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeGenerateStreamEx(
        JNIEnv* env,
        jobject /* thiz */,
        jlong handle,
        jstring prompt,
        jint maxTokens,
        jfloat temperature,
        jfloat topP,
        jint topK,
        jboolean useChatTemplate,
        jobject callback) {
    return run_generate_stream(env, handle, prompt, maxTokens, temperature, topP, topK, useChatTemplate, callback);
}

JNIEXPORT void JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeCancel(JNIEnv* /* env */, jobject /* thiz */, jlong handle) {
    GhostSession* session = find_session(handle);
    if (session) {
        session->cancel_requested.store(true);
    }
}

JNIEXPORT void JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeUnloadModel(JNIEnv* /* env */, jobject /* thiz */, jlong handle) {
    GhostSession* session = unregister_session(handle);
    if (!session) return;
    {
        std::lock_guard<std::mutex> lock(session->mutex);
        session->cancel_requested.store(true);
#if GHOST_HAS_LLAMA
        if (session->ctx) {
            llama_free(session->ctx);
            session->ctx = nullptr;
        }
        if (session->model) {
            llama_model_free(session->model);
            session->model = nullptr;
        }
#endif
    }
    delete session;
    LOGI("Unloaded GGUF session id=%lld and freed native memory.", static_cast<long long>(handle));
}

JNIEXPORT jstring JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeSystemInfo(JNIEnv* env, jobject /* thiz */) {
#if GHOST_HAS_LLAMA
    return env->NewStringUTF(llama_print_system_info());
#else
    return env->NewStringUTF("GHOST_HAS_LLAMA=0 (rebuild with -PGHOST_BUILD_NATIVE=true -PLLAMA_CPP_DIR=...)");
#endif
}

JNIEXPORT jstring JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeGetLastLogs(JNIEnv* env, jobject /* thiz */) {
    std::string joined = sanitize_mutf8(get_log_ring_joined());
    return env->NewStringUTF(joined.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeGetLastLoadMode(JNIEnv* env, jobject /* thiz */) {
    std::string mode = get_last_load_mode();
    return env->NewStringUTF(mode.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeGetLlamaVersion(JNIEnv* env, jobject /* thiz */) {
#if GHOST_HAS_LLAMA
    std::string ver = std::string("llama.cpp ") + GHOST_LLAMA_REF + " (" + GHOST_LLAMA_COMMIT + ", " + GHOST_LLAMA_DATE + ")";
    return env->NewStringUTF(ver.c_str());
#else
    return env->NewStringUTF("llama.cpp not bundled (GHOST_HAS_LLAMA=0)");
#endif
}

JNIEXPORT jstring JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeGetBuildInfo(JNIEnv* env, jobject /* thiz */) {
#if GHOST_HAS_LLAMA
    std::string sys = llama_print_system_info();
    for (char& c : sys) {
        if (c == '\n' || c == '\r' || c == '|') c = ' ';
    }
    if (sys.size() > 260) sys.resize(260);
    std::string out = sanitize_mutf8(
        std::string("TAG=") + GHOST_LLAMA_REF +
        "|COMMIT=" + GHOST_LLAMA_COMMIT +
        "|DATE=" + GHOST_LLAMA_DATE +
        "|ARCH=" + GHOST_ARM_ARCH +
        "|BACKEND=CPU" +
        "|LOAD_CFG=" + get_last_load_cfg() +
        "|FUSED=no runtime toggle in llama.cpp C API; CPU-only" +
        "|SYSINFO=" + sys);
    return env->NewStringUTF(out.c_str());
#else
    return env->NewStringUTF("TAG=none|COMMIT=none|DATE=none|ARCH=none|BACKEND=NONE|LOAD_CFG=none|FUSED=n/a|SYSINFO=GHOST_HAS_LLAMA=0");
#endif
}

JNIEXPORT jstring JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeGetGenStats(JNIEnv* env, jobject /* thiz */, jlong handle) {
    GhostSession* session = find_session(handle);
    if (!session) {
        return env->NewStringUTF("PHASE=IDLE|TOKENS=0|EMITS=0|ELAPSED_MS=0|TTFT_MS=-1|LAST_AGO_MS=0|TMPL=none|SAMPLER=none|STOPS=none|LAST_ERR=");
    }
    const int64_t now = now_ms();
    const int64_t start = session->gen_start_ms.load();
    const int64_t last_tok = session->gen_last_tok_ms.load();
    const int64_t elapsed = (start > 0) ? (now - start) : 0;
    const int64_t last_ago = (last_tok > 0) ? (now - last_tok) : elapsed;
    std::string tmpl, sampler, stops;
    {
        std::lock_guard<std::mutex> lock(session->meta_mutex);
        tmpl = session->chat_template_mode;
        sampler = session->sampler_summary;
        stops = session->stop_ids_summary;
    }
    std::string out = sanitize_mutf8(
        std::string("PHASE=") + phase_name(session->gen_phase.load()) +
        "|TOKENS=" + std::to_string(session->gen_tokens.load()) +
        "|EMITS=" + std::to_string(session->gen_jni_emits.load()) +
        "|ELAPSED_MS=" + std::to_string(elapsed) +
        "|TTFT_MS=" + std::to_string(session->gen_ttft_ms.load()) +
        "|LAST_AGO_MS=" + std::to_string(last_ago) +
        "|TMPL=" + tmpl +
        "|SAMPLER=" + sampler +
        "|STOPS=" + stops +
        "|LAST_ERR=" + get_last_compute_error());
    return env->NewStringUTF(out.c_str());
}

} // extern "C"
