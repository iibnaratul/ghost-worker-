#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <cctype>
#include <cerrno>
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
//   -100 : Compiled without llama.cpp sources (GHOST_HAS_LLAMA=0)
namespace {

constexpr size_t kMaxLogLines = 64;
constexpr size_t kMaxLogLineChars = 256;

struct GhostSession {
#if GHOST_HAS_LLAMA
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    uint32_t n_ctx = 1024;
#endif
    std::string load_mode = "unknown";
    std::atomic<bool> cancel_requested{false};
    std::mutex mutex;
};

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
        // Wrap safety (practically unreachable in 64-bit lifetime)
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

// Inspects captured llama.cpp logs to return a specific documented error code (-1..-11).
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
            // Skip verbose debug spam from ring buffer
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
#endif

// Validates UTF-8 prefix boundary so partial multi-byte characters (e.g. Bengali)
// wait for the next token instead of passing invalid Modified UTF-8 to NewStringUTF.
size_t utf8_complete_prefix_len(const std::string& s) {
    size_t len = s.size();
    if (len == 0) return 0;
    size_t i = len;
    // Scan back at most 3 bytes for a UTF-8 lead byte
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
            else return len; // invalid byte, flush safely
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

    // Reject raw content:// URIs on native side — caller must provide filesystem path or fd.
    if (fd < 0 && resolved_path.rfind("content://", 0) == 0) {
        push_log_line("ERR", "Native side received content:// URI directly; filesystem path or fd required.");
        return -1L;
    }

    const std::string target_path = (fd >= 0) ? ("/proc/self/fd/" + std::to_string(fd)) : resolved_path;
    if (target_path.empty()) {
        push_log_line("ERR", "No model path or valid fd provided.");
        return -1L;
    }

    // Verify fopen readability immediately for distinct file-not-found / permission error.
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

    // Attempt 1: memory-mapped load (fastest, lowest heap spike on Android).
    llama_model_params mparams = llama_model_default_params();
    mparams.load_mode = LLAMA_LOAD_MODE_MMAP;
    std::string active_mode = "mmap";
    llama_model* model = llama_model_load_from_file(target_path.c_str(), mparams);

    if (!model) {
        jlong err_after_mmap = classify_load_error_from_logs();
        // Only fall back to non-mmap if error isn't a fatal schema/arch/version/file refusal.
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

    set_last_load_mode(active_mode);
    int64_t handle_id = register_session(session);
    std::string ok_msg = "Loaded GGUF session id=" + std::to_string(handle_id) +
        " mode=" + active_mode + " ctx=" + std::to_string(safe_ctx) +
        " batch=" + std::to_string(safe_batch) + " threads=" + std::to_string(safe_threads);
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

    const char* p_chars = prompt ? env->GetStringUTFChars(prompt, nullptr) : nullptr;
    std::string prompt_str = p_chars ? p_chars : "";
    if (p_chars) env->ReleaseStringUTFChars(prompt, p_chars);

    jclass cb_cls = env->GetObjectClass(callback);
    jmethodID on_token = env->GetMethodID(cb_cls, "onToken", "(Ljava/lang/String;)V");
    env->DeleteLocalRef(cb_cls);
    if (!on_token) return -5;

    const llama_vocab* vocab = llama_model_get_vocab(session->model);
    std::vector<llama_token> tokens(prompt_str.size() + 64);
    int n_tokens = llama_tokenize(
        vocab,
        prompt_str.c_str(),
        static_cast<int32_t>(prompt_str.size()),
        tokens.data(),
        static_cast<int32_t>(tokens.size()),
        true,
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
            true,
            true
        );
    }
    if (n_tokens <= 0) {
        push_log_line("ERR", "llama_tokenize returned no tokens.");
        return -4;
    }
    if (static_cast<uint32_t>(n_tokens) >= session->n_ctx) {
        push_log_line("ERR", ("Prompt length " + std::to_string(n_tokens) + " exceeds ctx " + std::to_string(session->n_ctx)).c_str());
        return -3;
    }
    tokens.resize(static_cast<size_t>(n_tokens));

    llama_memory_clear(llama_get_memory(session->ctx), true);

    llama_batch_ext* batch = llama_batch_ext_init(session->ctx);
    if (!batch) {
        push_log_line("ERR", "llama_batch_ext_init failed.");
        return -2;
    }

    const uint32_t max_batch_u = llama_n_batch(session->ctx);
    const int32_t max_batch = (max_batch_u > 0) ? static_cast<int32_t>(max_batch_u) : 256;

    llama_pos cur_pos = 0;
    for (int32_t offset = 0; offset < n_tokens; offset += max_batch) {
        if (session->cancel_requested.load()) {
            LOGI("Inference cancelled during prompt prefill at offset=%d.", offset);
            llama_batch_ext_free(batch);
            return 0;
        }
        int32_t chunk = n_tokens - offset;
        if (chunk > max_batch) chunk = max_batch;

        llama_batch_ext_clear(batch);
        for (int32_t j = 0; j < chunk; ++j) {
            int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[static_cast<size_t>(offset + j)]);
            if (idx < 0) {
                push_log_line("ERR", ("llama_batch_ext_add_token failed at offset=" + std::to_string(offset)).c_str());
                llama_batch_ext_free(batch);
                return -4;
            }
            llama_pos pos = cur_pos + j;
            llama_batch_ext_set_pos(batch, idx, &pos);
            if (offset + j == n_tokens - 1) {
                llama_batch_ext_set_output_logits(batch, idx, true);
            }
        }
        cur_pos += chunk;

        if (llama_process(session->ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            push_log_line("ERR", ("llama_process failed on prompt chunk offset=" + std::to_string(offset)).c_str());
            llama_batch_ext_free(batch);
            return -4;
        }
    }

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(sparams);
    if (!smpl) {
        llama_batch_ext_free(batch);
        return -2;
    }
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature >= 0.0f ? temperature : 0.2f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    int32_t budget = maxTokens > 0 ? maxTokens : 256;
    if (static_cast<uint32_t>(n_tokens + budget) > session->n_ctx) {
        budget = static_cast<int32_t>(session->n_ctx) - n_tokens - 1;
    }

    std::string pending_utf8;
    int generated = 0;
    for (int32_t i = 0; i < budget; ++i) {
        if (session->cancel_requested.load()) {
            LOGI("Inference cancelled by user after %d token(s).", generated);
            break;
        }
        llama_token new_token = llama_sampler_sample(smpl, session->ctx, -1);
        if (llama_vocab_is_eog(vocab, new_token)) break;

        char piece[256];
        int n = llama_token_to_piece(vocab, new_token, piece, sizeof(piece), 0, true);
        if (n > 0) {
            pending_utf8.append(piece, static_cast<size_t>(n));
            size_t safe_len = utf8_complete_prefix_len(pending_utf8);
            if (safe_len > 0) {
                std::string emit = pending_utf8.substr(0, safe_len);
                pending_utf8.erase(0, safe_len);
                jstring jstr = env->NewStringUTF(emit.c_str());
                if (jstr) {
                    env->CallVoidMethod(callback, on_token, jstr);
                    env->DeleteLocalRef(jstr);
                }
                if (env->ExceptionCheck()) {
                    push_log_line("ERR", "Java exception thrown inside TokenCallback; aborting generation.");
                    break;
                }
            }
        }
        generated++;

        llama_batch_ext_clear(batch);
        int32_t next_idx = llama_batch_ext_add_token(batch, 0, new_token);
        if (next_idx < 0) {
            push_log_line("ERR", ("llama_batch_ext_add_token failed on token step=" + std::to_string(i)).c_str());
            llama_sampler_free(smpl);
            llama_batch_ext_free(batch);
            return -4;
        }
        llama_pos next_pos = cur_pos++;
        llama_batch_ext_set_pos(batch, next_idx, &next_pos);
        llama_batch_ext_set_output_logits(batch, next_idx, true);
        if (llama_process(session->ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            push_log_line("ERR", ("llama_process failed on token step=" + std::to_string(i)).c_str());
            llama_sampler_free(smpl);
            llama_batch_ext_free(batch);
            return -4;
        }
    }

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

} // extern "C"
