package com.example.core.ai

import com.example.domain.model.ModelRuntimeStatus

/**
 * JNI binding contract for native llama.cpp Android runtime (`libghost_llama.so`, ARM64-v8a).
 *
 * Handle contract (matched with `app/src/main/cpp/ghost_llama_jni.cpp`):
 * - Valid session handles are strictly POSITIVE opaque IDs (`>= 1L`) from a native handle table,
 *   never raw heap pointers (prevents ARM64 TBI/MTE 0xB4xxxxxx tagged pointers appearing negative).
 * - Error codes are explicit documented negative integers (`-1..-11`, `-100`).
 */
object LlamaNativeBridge {

    interface TokenCallback {
        fun onToken(piece: String)
        fun onTokenBytes(bytes: ByteArray) {
            onToken(bytes.toString(Charsets.UTF_8))
        }
    }

    const val ERR_IO_OR_PERMISSION = -1L
    const val ERR_OOM_OR_CONTEXT = -2L
    const val ERR_PROMPT_TOO_LONG = -3L
    const val ERR_PROCESS_OR_TOKENIZE = -4L
    const val ERR_MISSING_CALLBACK = -5L
    const val ERR_INVALID_HANDLE = -6L
    const val ERR_UNSUPPORTED_ARCH = -7L
    const val ERR_UNSUPPORTED_GGUF_VERSION = -8L
    const val ERR_UNSUPPORTED_TENSOR_TYPE = -9L
    const val ERR_MMAP_FAILED = -10L
    const val ERR_CORRUPT_GGUF = -11L
    const val ERR_ABORTED = -12L
    const val ERR_COMPUTE_FAILED = -13L
    const val ERR_NO_LLAMA_SOURCES = -100L

    data class GenStats(
        val phase: String = "IDLE",
        val tokens: Int = 0,
        val jniEmits: Int = 0,
        val elapsedMs: Long = 0L,
        val ttftMs: Long = -1L,
        val lastTokenAgoMs: Long = 0L,
        val templateMode: String = "none",
        val samplerSummary: String = "none",
        val stopIdsSummary: String = "none",
        val lastError: String = "",
    )

    data class BuildInfo(
        val tag: String = "unknown",
        val commit: String = "unknown",
        val date: String = "unknown",
        val arch: String = "unknown",
        val backend: String = "unknown",
        val loadCfg: String = "none",
        val fusedNote: String = "no runtime toggle",
        val sysInfo: String = "",
    ) {
        fun cpuFeaturesSummary(): String {
            if (sysInfo.isBlank()) return "unavailable"
            val keys = listOf("NEON", "ARM_FMA", "FP16_VA", "DOTPROD", "I8MM", "SVE", "MATMUL_INT8", "SME", "BF16")
            val found = keys.mapNotNull { k ->
                val regex = Regex("""\b$k\s*=\s*([01])""")
                val m = regex.find(sysInfo)
                if (m != null) "$k=${m.groupValues[1]}" else null
            }
            return if (found.isNotEmpty()) found.joinToString(" ") else sysInfo.take(140)
        }
    }

    fun parseBuildInfo(raw: String): BuildInfo {
        if (raw.isBlank()) return BuildInfo()
        val sysMarker = "|SYSINFO="
        val sysIdx = raw.indexOf(sysMarker)
        val headerPart = if (sysIdx >= 0) raw.substring(0, sysIdx) else raw
        val sysInfoPart = if (sysIdx >= 0) raw.substring(sysIdx + sysMarker.length) else ""
        val map = headerPart.split('|').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx > 0) part.substring(0, idx) to part.substring(idx + 1) else null
        }.toMap()
        return BuildInfo(
            tag = map["TAG"] ?: "unknown",
            commit = map["COMMIT"] ?: "unknown",
            date = map["DATE"] ?: "unknown",
            arch = map["ARCH"] ?: "unknown",
            backend = map["BACKEND"] ?: "unknown",
            loadCfg = map["LOAD_CFG"] ?: "none",
            fusedNote = map["FUSED"] ?: "no runtime toggle",
            sysInfo = if (sysIdx >= 0) sysInfoPart else (map["SYSINFO"] ?: ""),
        )
    }

    fun parseGenStats(raw: String): GenStats {
        if (raw.isBlank()) return GenStats()
        val map = raw.split('|').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx > 0) part.substring(0, idx) to part.substring(idx + 1) else null
        }.toMap()
        return GenStats(
            phase = map["PHASE"] ?: "IDLE",
            tokens = map["TOKENS"]?.toIntOrNull() ?: 0,
            jniEmits = map["EMITS"]?.toIntOrNull() ?: 0,
            elapsedMs = map["ELAPSED_MS"]?.toLongOrNull() ?: 0L,
            ttftMs = map["TTFT_MS"]?.toLongOrNull() ?: -1L,
            lastTokenAgoMs = map["LAST_AGO_MS"]?.toLongOrNull() ?: 0L,
            templateMode = map["TMPL"] ?: "none",
            samplerSummary = map["SAMPLER"] ?: "none",
            stopIdsSummary = map["STOPS"] ?: "none",
            lastError = map["LAST_ERR"] ?: "",
        )
    }

    /** Bilingual fail-fast description for negative return codes from [nativeGenerateStreamEx]. */
    fun describeGenError(code: Int, contextLength: Int, lastPhase: String, handle: Long, lastErr: String): Pair<String, String> {
        val detail = lastErr.takeIf { it.isNotBlank() }?.let { " [$it]" } ?: ""
        return when (code) {
            ERR_COMPUTE_FAILED.toInt() ->
                "Compute graph failed immediately (stage=$lastPhase, code=-13)$detail. Try RELOAD WITH CONFIG (flash_attn=OFF, b/ub=32/32, thr=2 or 1)." to
                    "গ্রাফ কম্পিউট ব্যর্থ হয়েছে (ধাপ=$lastPhase, কোড=-13)। flash_attn=OFF, b/ub=32/32 দিয়ে RELOAD করুন।"
            -3 ->
                "Prompt exceeded context window ($contextLength tokens, stage=$lastPhase, code=-3)." to
                    "প্রম্পট কনটেক্সট সীমা ($contextLength টোকেন) অতিক্রম করেছে (কোড=-3)।"
            -2 ->
                "Out of memory initializing sampler or batch (code=-2)." to
                    "স্যাম্পলার বা ব্যাচ তৈরিতে মেমোরি শেষ (OOM, কোড=-2)।"
            -4 ->
                "Tokenization or llama_process failed (stage=$lastPhase, code=-4)$detail. See native log below." to
                    "টোকেনাইজ বা প্রসেস ব্যর্থ হয়েছে (ধাপ=$lastPhase, কোড=-4)।"
            -5 ->
                "Missing JNI TokenCallback method (code=-5)." to
                    "JNI কলব্যাক মেথড পাওয়া যায়নি (কোড=-5)।"
            -6 ->
                "Invalid native session handle ($handle, code=-6). Reload model." to
                    "অবৈধ নেটিভ সেশন হ্যান্ডেল ($handle, কোড=-6)। পুনরায় লোড করুন।"
            else ->
                "Inference failed (native code $code, stage=$lastPhase)$detail. See native log below." to
                    "ইনফারেন্স ব্যর্থ হয়েছে (কোড $code, ধাপ=$lastPhase)। নিচের লগ দেখুন।"
        }
    }

    data class LoadErrorInfo(
        val status: ModelRuntimeStatus,
        val detailEn: String,
        val detailBn: String,
    )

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

    /** Maps a non-positive return value from [nativeLoadModel] into an honest bilingual diagnostic. */
    fun describeLoadError(code: Long, contextLength: Int, architecture: String, llamaVersion: String): LoadErrorInfo {
        val archLabel = architecture.ifBlank { "unknown" }
        val verLabel = llamaVersion.ifBlank { "unknown" }
        return when (code) {
            ERR_NO_LLAMA_SOURCES -> LoadErrorInfo(
                ModelRuntimeStatus.MISSING_NATIVE_LIB,
                "Native library was compiled without llama.cpp sources (GHOST_HAS_LLAMA=0).",
                "নেটিভ লাইব্রেরি llama.cpp সোর্স ছাড়া কম্পাইল হয়েছে।",
            )
            ERR_IO_OR_PERMISSION -> LoadErrorInfo(
                ModelRuntimeStatus.MISSING_MODEL,
                "File not found, unreadable, or permission denied opening model (code=$code).",
                "মডেল ফাইল খোলা যায়নি: ফাইল নেই বা অনুমতি নেই (কোড=$code)।",
            )
            ERR_OOM_OR_CONTEXT -> LoadErrorInfo(
                ModelRuntimeStatus.OUT_OF_MEMORY,
                "Out of memory creating llama context (ctx=$contextLength, code=$code). Lower context length and retry.",
                "llama কনটেক্সট তৈরিতে মেমোরি শেষ (OOM, ctx=$contextLength, কোড=$code)।",
            )
            ERR_UNSUPPORTED_ARCH -> LoadErrorInfo(
                ModelRuntimeStatus.INVALID_GGUF,
                "Unsupported model architecture '$archLabel' in bundled $verLabel (code=$code). Update llama.cpp or choose a llama/qwen3 GGUF.",
                "বান্ডেল করা $verLabel বিল্ডে '$archLabel' আর্কিটেকচার সমর্থিত নয় (কোড=$code)।",
            )
            ERR_UNSUPPORTED_GGUF_VERSION -> LoadErrorInfo(
                ModelRuntimeStatus.INVALID_GGUF,
                "Unsupported GGUF format version for $verLabel (code=$code).",
                "এই $verLabel বিল্ডে GGUF ভার্সন সমর্থিত নয় (কোড=$code)।",
            )
            ERR_UNSUPPORTED_TENSOR_TYPE -> LoadErrorInfo(
                ModelRuntimeStatus.INVALID_GGUF,
                "Unsupported tensor quantization type in this GGUF file for $verLabel (code=$code).",
                "এই GGUF ফাইলের টেন্সর টাইপ $verLabel-এ সমর্থিত নয় (কোড=$code)।",
            )
            ERR_MMAP_FAILED -> LoadErrorInfo(
                ModelRuntimeStatus.ERROR,
                "mmap failed on Android storage and non-mmap fallback also failed (code=$code). Try COPY INTERNAL.",
                "Android স্টোরেজে mmap এবং নন-mmap ফলব্যাক উভয়ই ব্যর্থ হয়েছে (কোড=$code)।",
            )
            ERR_CORRUPT_GGUF -> LoadErrorInfo(
                ModelRuntimeStatus.INVALID_GGUF,
                "llama.cpp reported invalid or corrupted GGUF data (code=$code). Check SHA-256 and re-copy.",
                "llama.cpp অবৈধ বা ক্ষতিগ্রস্ত GGUF ডেটা রিপোর্ট করেছে (কোড=$code)।",
            )
            0L -> LoadErrorInfo(
                ModelRuntimeStatus.ERROR,
                "Native load returned empty handle (0). Check native log output below.",
                "নেটিভ লোড খালি হ্যান্ডেল (0) দিয়েছে। নিচের লগ দেখুন।",
            )
            else -> {
                val hex = "0x${java.lang.Long.toHexString(code)}"
                LoadErrorInfo(
                    ModelRuntimeStatus.ERROR,
                    "Unexpected native return code=$code ($hex). Expected positive session ID or error -1..-13; verify native binary matches app version.",
                    "অপ্রত্যাশিত নেটিভ কোড=$code ($hex)। নিচের llama.cpp লগ পরীক্ষা করুন।",
                )
            }
        }
    }

    external fun nativeLoadModel(
        fd: Int,
        modelPath: String,
        contextLength: Int,
        threads: Int,
    ): Long

    external fun nativeLoadModelEx(
        fd: Int,
        modelPath: String,
        contextLength: Int,
        threads: Int,
        batchSize: Int,
        ubatchSize: Int,
        flashAttnMode: Int,
    ): Long

    external fun nativeGenerateStream(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        callback: TokenCallback,
    ): Int

    external fun nativeGenerateStreamEx(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        useChatTemplate: Boolean,
        callback: TokenCallback,
    ): Int

    external fun nativeCancel(handle: Long)

    external fun nativeUnloadModel(handle: Long)

    external fun nativeSystemInfo(): String

    external fun nativeGetLastLogs(): String

    external fun nativeGetLastLoadMode(): String

    external fun nativeGetLlamaVersion(): String

    external fun nativeGetBuildInfo(): String

    external fun nativeGetGenStats(handle: Long): String
}
