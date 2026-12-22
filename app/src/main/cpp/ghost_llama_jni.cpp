#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <mutex>
#include <new>
#include <string>
#include <vector>

#if GHOST_HAS_LLAMA
#include "llama.h"
#endif

#define LOG_TAG "GhostLlamaJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Distinct negative JNI status codes surfaced to Kotlin with bilingual diagnostics:
//  -1   : Model load failed (missing/corrupted GGUF or unreadable fd)
//  -2   : Context creation failed (likely insufficient RAM / OOM)
//  -3   : Prompt exceeds configured context window
//  -4   : llama_decode failed during prompt or token step
//  -5   : Missing TokenCallback.onToken method
//  -6   : Invalid session handle
//  -100 : Compiled without llama.cpp sources
struct GhostSession {
#if GHOST_HAS_LLAMA
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    uint32_t n_ctx = 2048;
#endif
    std::atomic<bool> cancel_requested{false};
    std::mutex mutex;
};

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
    const char* path_chars = modelPath ? env->GetStringUTFChars(modelPath, nullptr) : nullptr;
    std::string resolved_path = path_chars ? path_chars : "";
    if (path_chars) env->ReleaseStringUTFChars(modelPath, path_chars);

    // Prefer /proc/self/fd/<fd> for Android SAF ContentResolver descriptors
    std::string target_path = (fd >= 0) ? ("/proc/self/fd/" + std::to_string(fd)) : resolved_path;
    if (target_path.empty()) {
        LOGE("No model path or valid fd provided.");
        return -1L;
    }

    try {
        llama_backend_init();

        llama_model_params mparams = llama_model_default_params();
        mparams.use_mmap = true;
        llama_model* model = llama_model_load_from_file(target_path.c_str(), mparams);
        if (!model) {
            LOGE("llama_model_load_from_file failed for %s", target_path.c_str());
            return -1L;
        }

        uint32_t safe_ctx = static_cast<uint32_t>(contextLength >= 256 ? contextLength : 2048);
        int32_t safe_threads = static_cast<int32_t>(threads >= 1 ? threads : 4);

        llama_context_params cparams = llama_context_default_params();
        cparams.n_ctx = safe_ctx;
        cparams.n_threads = safe_threads;
        cparams.n_threads_batch = safe_threads;

        llama_context* ctx = llama_init_from_model(model, cparams);
        if (!ctx) {
            LOGE("llama_init_from_model failed (ctx=%u) — likely OOM", safe_ctx);
            llama_model_free(model);
            return -2L;
        }

        auto* session = new (std::nothrow) GhostSession();
        if (!session) {
            llama_free(ctx);
            llama_model_free(model);
            return -2L;
        }
        session->model = model;
        session->ctx = ctx;
        session->n_ctx = safe_ctx;
        LOGI("Loaded GGUF session ctx=%u threads=%d", safe_ctx, safe_threads);
        return reinterpret_cast<jlong>(session);
    } catch (const std::bad_alloc&) {
        LOGE("std::bad_alloc during nativeLoadModel");
        return -2L;
    } catch (...) {
        LOGE("Unhandled C++ exception during nativeLoadModel");
        return -1L;
    }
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
    if (handle <= 0) return -6;
    auto* session = reinterpret_cast<GhostSession*>(handle);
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
    if (n_tokens <= 0) return -4;
    if (static_cast<uint32_t>(n_tokens) >= session->n_ctx) {
        LOGE("Prompt length %d exceeds context length %u", n_tokens, session->n_ctx);
        return -3;
    }
    tokens.resize(static_cast<size_t>(n_tokens));

    llama_memory_clear(llama_get_memory(session->ctx), true);

    llama_batch batch = llama_batch_get_one(tokens.data(), static_cast<int32_t>(tokens.size()));
    if (llama_decode(session->ctx, batch) != 0) {
        LOGE("llama_decode failed on prompt batch");
        return -4;
    }

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(sparams);
    if (!smpl) return -2;
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature >= 0.0f ? temperature : 0.2f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    int32_t budget = maxTokens > 0 ? maxTokens : 256;
    if (static_cast<uint32_t>(n_tokens + budget) > session->n_ctx) {
        budget = static_cast<int32_t>(session->n_ctx) - n_tokens - 1;
    }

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
            std::string str(piece, static_cast<size_t>(n));
            jstring jstr = env->NewStringUTF(str.c_str());
            if (jstr) {
                env->CallVoidMethod(callback, on_token, jstr);
                env->DeleteLocalRef(jstr);
            }
            if (env->ExceptionCheck()) {
                LOGE("Java exception thrown inside TokenCallback; aborting generation.");
                break;
            }
        }
        generated++;

        llama_batch next = llama_batch_get_one(&new_token, 1);
        if (llama_decode(session->ctx, next) != 0) {
            LOGE("llama_decode failed on token step %d", i);
            llama_sampler_free(smpl);
            return -4;
        }
    }

    llama_sampler_free(smpl);
    return generated;
#else
    (void) env; (void) handle; (void) prompt; (void) maxTokens; (void) temperature; (void) callback;
    return -100;
#endif
}

JNIEXPORT void JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeCancel(JNIEnv* /* env */, jobject /* thiz */, jlong handle) {
    if (handle > 0) {
        auto* session = reinterpret_cast<GhostSession*>(handle);
        session->cancel_requested.store(true);
    }
}

JNIEXPORT void JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeUnloadModel(JNIEnv* /* env */, jobject /* thiz */, jlong handle) {
    if (handle <= 0) return;
    auto* session = reinterpret_cast<GhostSession*>(handle);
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
        llama_backend_free();
#endif
    }
    delete session;
    LOGI("Unloaded GGUF session and freed native memory.");
}

JNIEXPORT jstring JNICALL
Java_com_example_core_ai_LlamaNativeBridge_nativeSystemInfo(JNIEnv* env, jobject /* thiz */) {
#if GHOST_HAS_LLAMA
    return env->NewStringUTF(llama_print_system_info());
#else
    return env->NewStringUTF("GHOST_HAS_LLAMA=0 (rebuild with -PGHOST_BUILD_NATIVE=true -PLLAMA_CPP_DIR=...)");
#endif
}

} // extern "C"
