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

#ifndef GHOST_LLAMA_COMMIT
#define GHOST_LLAMA_COMMIT "unknown"
#endif
#ifndef GHOST_LLAMA_DATE
#define GHOST_LLAMA_DATE "unknown"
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
//   -12  : Generation aborted/cancelled (user cancel or 30s TTFT watchdog)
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
#endif
    std::string load_mode = "unknown";
    std::string chat_template_mode = "none";
    std::atomic<bool> cancel_requested{false};
    std::atomic<int> gen_phase{PHASE_IDLE};
    std::atomic<int> gen_tokens{0};
    std::atomic<int64_t> gen_start_ms{0};
    std::atomic<int64_t> gen_ttft_ms{-1};
    std::mutex mutex;
};

#if GHOST_HAS_LLAMA
bool ghost_abort_cb(void* data) {
    if (!data) return false;
    auto* session = static_cast<GhostSession*>(data);
    return session->cancel_requested.load(std::memory_order_relaxed);
}
#endif

std::mutex g_sessions_mutex;
std::unordered_map<int64_t, GhostSession*> g_sessions;
std::atomic<int64_t> g_next_session_id{1};

std::mutex g_log_mutex;
std::deque<std::string> g_log_ring;
std::string g_last_load_mode;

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

JNIEXPORT jlong JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeLoadModel(
        JNIEnv* env,
        jobject /* thiz */,
        jint fd,
        jstring modelPath,
        jint contextLength,
        jint threads) {
#if GHOST_HAS_LLAMA
    clear_log_ring();
    set_last_load_mode("");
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

    push_log_line("INFO", ("Loading " + target_path + " via llama.cpp " GHOST_LLAMA_COMMIT).c_str());

    llama_model_params mparams = llama_model_default_params();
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

    uint32_t safe_ctx = static_cast<uint32_t>(contextLength >= 256 ? contextLength : 1024);
    int32_t safe_threads = static_cast<int32_t>(threads >= 1 ? (threads > 8 ? 8 : threads) : 4);
    uint32_t safe_batch = safe_ctx < 256u ? safe_ctx : 256u;
    uint32_t safe_ubatch = safe_batch < 128u ? safe_batch : 128u;

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = safe_ctx;
    cparams.n_batch = safe_batch;
    cparams.n_ubatch = safe_ubatch;
    cparams.n_threads = safe_threads;
    cparams.n_threads_batch = safe_threads;

    llama_context* ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        push_log_line("ERR", ("llama_init_from_model failed (ctx=" + std::to_string(safe_ctx) + ", batch=" + std::to_string(safe_batch) + ")").c_str());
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
    session->load_mode = active_mode;

    // Register cooperative abort callback so nativeCancel interrupts even prefill inside llama_process().
    llama_set_abort_callback(ctx, ghost_abort_cb, session);

    set_last_load_mode(active_mode);
    int64_t handle_id = register_session(session);
    const char* has_tmpl = llama_model_chat_template(model, nullptr);
    std::string ok_msg = "Loaded GGUF session id=" + std::to_string(handle_id) +
        " mode=" + active_mode + " ctx=" + std::to_string(safe_ctx) +
        " batch=" + std::to_string(safe_batch) + " threads=" + std::to_string(safe_threads) +
        " chat_tmpl=" + std::string(has_tmpl ? "present" : "missing");
    LOGI("%s", ok_msg.c_str());
    push_log_line("INFO", ok_msg.c_str());
    return static_cast<jlong>(handle_id);
#else
    (void) env; (void) fd; (void) modelPath; (void) contextLength; (void) threads;
    LOGE("Compiled without LLAMA_CPP_DIR; nativeLoadModel unavailable.");
    return -100L;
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
#if GHOST_HAS_LLAMA
    GhostSession* session = find_session(handle);
    if (!session) return -6;
    std::lock_guard<std::mutex> lock(session->mutex);
    if (!session->model || !session->ctx) return -6;

    session->cancel_requested.store(false);
    session->gen_tokens.store(0);
    session->gen_ttft_ms.store(-1);
    const int64_t t_start = now_ms();
    session->gen_start_ms.store(t_start);
    session->gen_phase.store(PHASE_TEMPLATE);

    const char* p_chars = prompt ? env->GetStringUTFChars(prompt, nullptr) : nullptr;
    std::string raw_prompt = p_chars ? p_chars : "";
    if (p_chars) env->ReleaseStringUTFChars(prompt, p_chars);

    jclass cb_cls = env->GetObjectClass(callback);
    jmethodID on_token = env->GetMethodID(cb_cls, "onToken", "(Ljava/lang/String;)V");
    env->DeleteLocalRef(cb_cls);
    if (!on_token) {
        session->gen_phase.store(PHASE_IDLE);
        return -5;
    }

    // Step 1: Apply model's chat template (or ChatML fallback) so Instruct models respond concisely with EOS.
    bool tmpl_applied = false;
    std::string tmpl_mode;
    std::string prompt_str = apply_model_chat_template(session->model, raw_prompt, tmpl_applied, tmpl_mode);
    session->chat_template_mode = tmpl_mode;
    push_log_line("INFO", ("GEN start: template=" + tmpl_mode + " temp=" + std::to_string(temperature) + " maxTok=" + std::to_string(maxTokens)).c_str());

    // Step 2: Tokenize (add_special=false when template already contains special tokens to avoid double-BOS).
    session->gen_phase.store(PHASE_TOKENIZE);
    const llama_vocab* vocab = llama_model_get_vocab(session->model);
    std::vector<llama_token> tokens(prompt_str.size() + 64);
    const bool add_bos = !tmpl_applied;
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
        push_log_line("ERR", "llama_tokenize returned no tokens.");
        session->gen_phase.store(PHASE_IDLE);
        return -4;
    }
    if (static_cast<uint32_t>(n_tokens) >= session->n_ctx) {
        push_log_line("ERR", ("Prompt length " + std::to_string(n_tokens) + " exceeds ctx " + std::to_string(session->n_ctx)).c_str());
        session->gen_phase.store(PHASE_IDLE);
        return -3;
    }
    tokens.resize(static_cast<size_t>(n_tokens));
    push_log_line("INFO", ("Tokenized " + std::to_string(n_tokens) + " prompt token(s) (add_bos=" + (add_bos ? "1" : "0") + ")").c_str());

    // Step 3: Clear KV cache & prefill prompt in safe n_batch chunks.
    session->gen_phase.store(PHASE_PREFILL);
    llama_memory_clear(llama_get_memory(session->ctx), true);

    llama_batch_ext* batch = llama_batch_ext_init(session->ctx);
    if (!batch) {
        push_log_line("ERR", "llama_batch_ext_init failed.");
        session->gen_phase.store(PHASE_IDLE);
        return -2;
    }

    const uint32_t max_batch_u = llama_n_batch(session->ctx);
    const int32_t max_batch = (max_batch_u > 0) ? static_cast<int32_t>(max_batch_u) : 256;

    llama_pos cur_pos = 0;
    int32_t last_logits_idx = -1;
    for (int32_t offset = 0; offset < n_tokens; offset += max_batch) {
        if (session->cancel_requested.load()) {
            push_log_line("WARN", "Generation cancelled during prompt prefill.");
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
                push_log_line("ERR", ("llama_batch_ext_add_token failed at offset=" + std::to_string(offset)).c_str());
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

        int32_t rc = llama_process(session->ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (session->cancel_requested.load()) {
            push_log_line("WARN", "llama_process aborted via cancel/watchdog during prefill.");
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_DONE);
            return -12;
        }
        if (rc != 0) {
            push_log_line("ERR", ("llama_process failed on prompt chunk offset=" + std::to_string(offset) + " rc=" + std::to_string(rc)).c_str());
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_IDLE);
            return -4;
        }
    }
    push_log_line("INFO", ("Prefill complete in " + std::to_string(now_ms() - t_start) + "ms (logits_idx=" + std::to_string(last_logits_idx) + ")").c_str());

    // Step 4: Initialize sampler safely — pure GREEDY when temperature <= 0.0 (never divide by 0.0!).
    session->gen_phase.store(PHASE_SAMPLING);
    auto sparams = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(sparams);
    if (!smpl) {
        llama_batch_ext_free(batch);
        session->gen_phase.store(PHASE_IDLE);
        return -2;
    }
    if (temperature <= 0.001f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    int32_t budget = maxTokens > 0 ? maxTokens : 256;
    if (static_cast<uint32_t>(n_tokens + budget) > session->n_ctx) {
        budget = static_cast<int32_t>(session->n_ctx) - n_tokens - 1;
    }
    if (budget <= 0) {
        llama_sampler_free(smpl);
        llama_batch_ext_free(batch);
        session->gen_phase.store(PHASE_DONE);
        return 0;
    }

    std::string pending_out;
    int generated = 0;
    int32_t sample_idx = (last_logits_idx >= 0) ? last_logits_idx : -1;
    bool hit_stop = false;

    for (int32_t i = 0; i < budget; ++i) {
        if (session->cancel_requested.load()) {
            push_log_line("WARN", ("Generation cancelled after " + std::to_string(generated) + " token(s).").c_str());
            llama_sampler_free(smpl);
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_DONE);
            return generated > 0 ? generated : -12;
        }

        llama_token new_token = llama_sampler_sample(smpl, session->ctx, sample_idx);
        llama_sampler_accept(smpl, new_token);

        if (llama_vocab_is_eog(vocab, new_token)) {
            push_log_line("INFO", ("Hit EOG token at step " + std::to_string(i)).c_str());
            hit_stop = true;
            break;
        }

        char piece[256];
        int n = llama_token_to_piece(vocab, new_token, piece, sizeof(piece), 0, true);
        if (n > 0) {
            pending_out.append(piece, static_cast<size_t>(n));
            bool stop_str = false;
            size_t stop_safe_len = check_stop_strings(pending_out, stop_str);
            size_t emit_len = stop_str ? stop_safe_len : utf8_complete_prefix_len(pending_out, stop_safe_len);
            if (emit_len > 0) {
                std::string emit = pending_out.substr(0, emit_len);
                pending_out.erase(0, emit_len);
                jstring jstr = env->NewStringUTF(emit.c_str());
                if (jstr) {
                    env->CallVoidMethod(callback, on_token, jstr);
                    env->DeleteLocalRef(jstr);
                }
                if (env->ExceptionCheck()) {
                    push_log_line("ERR", "Java exception thrown inside TokenCallback; aborting generation.");
                    hit_stop = true;
                    break;
                }
            }
            if (stop_str) {
                push_log_line("INFO", ("Hit stop string at step " + std::to_string(i)).c_str());
                hit_stop = true;
                break;
            }
        }

        generated++;
        session->gen_tokens.store(generated);
        if (generated == 1) {
            int64_t ttft = now_ms() - t_start;
            session->gen_ttft_ms.store(ttft);
            session->gen_phase.store(PHASE_DECODING);
            push_log_line("INFO", ("First token generated in " + std::to_string(ttft) + "ms").c_str());
        }

        if (i + 1 >= budget) break;

        llama_batch_ext_clear(batch);
        int32_t next_idx = llama_batch_ext_add_token(batch, 0, new_token);
        if (next_idx < 0) {
            push_log_line("ERR", ("llama_batch_ext_add_token failed on token step=" + std::to_string(i)).c_str());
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
        if (session->cancel_requested.load()) {
            push_log_line("WARN", "llama_process aborted via cancel during decode.");
            llama_sampler_free(smpl);
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_DONE);
            return generated > 0 ? generated : -12;
        }
        if (rc != 0) {
            push_log_line("ERR", ("llama_process failed on token step=" + std::to_string(i) + " rc=" + std::to_string(rc)).c_str());
            llama_sampler_free(smpl);
            llama_batch_ext_free(batch);
            session->gen_phase.store(PHASE_IDLE);
            return -4;
        }
    }

    // Flush any trailing non-stop characters buffered inside pending_out
    if (!hit_stop && !pending_out.empty()) {
        size_t flush_len = utf8_complete_prefix_len(pending_out, pending_out.size());
        if (flush_len > 0) {
            std::string emit = pending_out.substr(0, flush_len);
            jstring jstr = env->NewStringUTF(emit.c_str());
            if (jstr) {
                env->CallVoidMethod(callback, on_token, jstr);
                env->DeleteLocalRef(jstr);
            }
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
        }
    }

    int64_t total_ms = now_ms() - t_start;
    push_log_line("INFO", ("GEN done: " + std::to_string(generated) + " token(s) in " + std::to_string(total_ms) + "ms").c_str());
    session->gen_phase.store(PHASE_DONE);
    llama_sampler_free(smpl);
    llama_batch_ext_free(batch);
    return generated;
#else
    (void) env; (void) handle; (void) prompt; (void) maxTokens; (void) temperature; (void) callback;
    return -100;
#endif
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
    std::string joined = get_log_ring_joined();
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
    std::string ver = std::string("llama.cpp ") + GHOST_LLAMA_COMMIT + " (" + GHOST_LLAMA_DATE + ")";
    return env->NewStringUTF(ver.c_str());
#else
    return env->NewStringUTF("llama.cpp not bundled (GHOST_HAS_LLAMA=0)");
#endif
}

JNIEXPORT jstring JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeGetGenStats(JNIEnv* env, jobject /* thiz */, jlong handle) {
    GhostSession* session = find_session(handle);
    if (!session) {
        return env->NewStringUTF("PHASE=IDLE|TOKENS=0|ELAPSED_MS=0|TTFT_MS=-1");
    }
    int64_t start = session->gen_start_ms.load();
    int64_t elapsed = (start > 0) ? (now_ms() - start) : 0;
    std::string out = std::string("PHASE=") + phase_name(session->gen_phase.load()) +
        "|TOKENS=" + std::to_string(session->gen_tokens.load()) +
        "|ELAPSED_MS=" + std::to_string(elapsed) +
        "|TTFT_MS=" + std::to_string(session->gen_ttft_ms.load());
    return env->NewStringUTF(out.c_str());
}

} // extern "C"
