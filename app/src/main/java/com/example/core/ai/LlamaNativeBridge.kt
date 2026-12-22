package com.example.core.ai

/**
 * JNI binding contract for native llama.cpp Android runtime (`libghost_llama.so`, ARM64-v8a).
 *
 * Paired C++ implementation lives in `app/src/main/cpp/ghost_llama_jni.cpp`.
 * Build with NDK + CMake + llama.cpp source via `-PGHOST_BUILD_NATIVE=true`.
 */
object LlamaNativeBridge {

    interface TokenCallback {
        fun onToken(piece: String)
    }

    val isNativeLoaded: Boolean
    val loadError: String?

    init {
        var loaded = false
        var err: String? = null
        try {
            System.loadLibrary("ghost_llama")
            loaded = true
        } catch (t: UnsatisfiedLinkError) {
            err = "libghost_llama.so not bundled in this build (${t.message?.take(80) ?: "UnsatisfiedLinkError"})."
        } catch (t: Throwable) {
            err = "Native load error: ${t.javaClass.simpleName}"
        }
        isNativeLoaded = loaded
        loadError = err
    }

    external fun nativeLoadModel(
        fd: Int,
        modelPath: String,
        contextLength: Int,
        threads: Int,
    ): Long

    external fun nativeGenerateStream(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        callback: TokenCallback,
    ): Int

    external fun nativeCancel(handle: Long)

    external fun nativeUnloadModel(handle: Long)

    external fun nativeSystemInfo(): String
}
