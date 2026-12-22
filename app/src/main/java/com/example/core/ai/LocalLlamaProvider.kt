package com.example.core.ai

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import androidx.documentfile.provider.DocumentFile
import com.example.core.common.Formatters
import com.example.domain.model.GgufHeaderInfo
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.ModelRuntimeStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Real llama.cpp local provider implementation.
 * - Runs inference on a dedicated single-thread dispatcher (never blocks UI).
 * - Checks available RAM before loading to prevent silent OOM crashes.
 * - Auto-unloads on Android low-memory callbacks.
 * - Reports explicit bilingual (English + Bangla) error states honestly.
 * - NEVER fabricates or simulates LLM responses.
 */
class LocalLlamaProvider(private val context: Context) : LocalLlmProvider {

    override val providerName: String = "llama.cpp (Qwen3-1.7B-Instruct GGUF)"

    // Dedicated single-threaded executor for native llama.cpp inference (thread-safe, non-UI)
    private val inferenceDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ghost-llama-inference").apply { priority = Thread.NORM_PRIORITY - 1 }
    }.asCoroutineDispatcher()

    private val providerScope = CoroutineScope(SupervisorJob() + inferenceDispatcher)

    @Volatile
    private var nativeHandle: Long = 0L
    private var openPfd: ParcelFileDescriptor? = null

    private val _state = MutableStateFlow(initialState())
    override val state: StateFlow<ModelRuntimeState> = _state.asStateFlow()

    private fun initialState(): ModelRuntimeState {
        return if (LlamaNativeBridge.isNativeLoaded) {
            ModelRuntimeState(
                status = ModelRuntimeStatus.UNCONFIGURED,
                nativeLibraryLoaded = true,
                statusDetail = "Native llama.cpp runtime ready. Select a local Qwen3-1.7B-Instruct Q4_K_M .gguf file.",
                statusDetailBn = "নেটিভ llama.cpp রানটাইম প্রস্তুত। স্থানীয় .gguf মডেল ফাইল নির্বাচন করুন।",
            )
        } else {
            ModelRuntimeState(
                status = ModelRuntimeStatus.MISSING_NATIVE_LIB,
                nativeLibraryLoaded = false,
                nativeError = LlamaNativeBridge.loadError,
                statusDetail = "libghost_llama.so is not bundled in this APK. Build via GitHub Actions CI or local NDK (-PGHOST_BUILD_NATIVE=true). Deterministic engines remain active.",
                statusDetailBn = "এই APK-তে libghost_llama.so নেটিভ লাইব্রেরি যুক্ত নেই। NDK / GitHub Actions CI দিয়ে বিল্ড করুন। ডিটারমিনিস্টিক ইঞ্জিন চালু আছে।",
            )
        }
    }

    override suspend fun inspectModel(uriString: String, displayName: String?): GgufHeaderInfo =
        withContext(inferenceDispatcher) {
            try {
                if (uriString.startsWith("file://")) {
                    val file = File(Uri.parse(uriString).path.orEmpty())
                    if (!file.exists() || !file.canRead()) {
                        return@withContext GgufHeaderInfo(
                            isValid = false,
                            error = "Model file missing or unreadable at ${file.name}."
                        )
                    }
                    return@withContext file.inputStream().use { GgufHeaderParser.parse(it, file.length()) }
                }
                val uri = Uri.parse(uriString)
                val size = DocumentFile.fromSingleUri(context, uri)?.length() ?: 0L
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    GgufHeaderParser.parse(stream, size)
                } ?: GgufHeaderInfo(
                    isValid = false,
                    fileSizeBytes = size,
                    error = "Unable to open SAF stream for selected GGUF file."
                )
            } catch (e: Exception) {
                GgufHeaderInfo(
                    isValid = false,
                    error = "Cannot inspect model: ${e.message ?: "permission revoked or missing file"}"
                )
            }
        }

    override suspend fun configureModel(
        uriString: String,
        displayName: String?,
        contextLength: Int,
        threads: Int,
    ) {
        val header = inspectModel(uriString, displayName)
        val isInternal = uriString.startsWith("file://")
        val estimatedRam = if (header.isValid) estimateRamBytes(header.fileSizeBytes, contextLength) else 0L
        val missingFile = header.error?.contains("missing", ignoreCase = true) == true ||
            header.error?.contains("Unable to open", ignoreCase = true) == true

        val status = when {
            missingFile -> ModelRuntimeStatus.MISSING_MODEL
            !header.isValid -> ModelRuntimeStatus.INVALID_GGUF
            !LlamaNativeBridge.isNativeLoaded -> ModelRuntimeStatus.MISSING_NATIVE_LIB
            else -> ModelRuntimeStatus.READY_UNLOADED
        }
        val (en, bn) = when (status) {
            ModelRuntimeStatus.MISSING_MODEL ->
                "Model file missing or inaccessible. Re-select your .gguf file via SAF." to
                    "মডেল ফাইল পাওয়া যায়নি বা অ্যাক্সেস নেই। পুনরায় .gguf ফাইল নির্বাচন করুন।"
            ModelRuntimeStatus.INVALID_GGUF ->
                "Corrupted or invalid GGUF file: ${header.error ?: "bad header"}" to
                    "ক্ষতিগ্রস্ত বা অবৈধ GGUF ফাইল: ${header.error ?: "ভুল হেডার"}।"
            ModelRuntimeStatus.MISSING_NATIVE_LIB ->
                "Valid GGUF v${header.version} (${header.quantization.ifBlank { "unknown quant" }}, ${header.tensorCount} tensors) verified! Native libghost_llama.so is not bundled in this build." to
                    "বৈধ GGUF v${header.version} যাচাই হয়েছে! তবে এই বিল্ডে libghost_llama.so নেই।"
            else ->
                "GGUF v${header.version} (${header.architecture.ifBlank { "unknown" }} · ${header.quantization.ifBlank { "?" }}) verified · est. RAM ${Formatters.bytes(estimatedRam)}." to
                    "GGUF v${header.version} যাচাই হয়েছে · আনুমানিক RAM ${Formatters.bytes(estimatedRam)} · লোড করতে প্রস্তুত।"
        }
        _state.value = ModelRuntimeState(
            status = status,
            nativeLibraryLoaded = LlamaNativeBridge.isNativeLoaded,
            nativeError = LlamaNativeBridge.loadError,
            modelUri = uriString,
            modelDisplayName = displayName ?: header.modelName.ifBlank { "model.gguf" },
            isCopiedInternal = isInternal,
            headerInfo = header,
            contextLength = contextLength,
            threadCount = threads,
            estimatedRamBytes = estimatedRam,
            statusDetail = en,
            statusDetailBn = bn,
        )
    }

    override suspend fun copyModelToInternalStorage(uriString: String, displayName: String): Result<String> =
        withContext(inferenceDispatcher) {
            try {
                val srcUri = Uri.parse(uriString)
                val size = DocumentFile.fromSingleUri(context, srcUri)?.length() ?: 0L
                val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
                val stat = StatFs(Environment.getDataDirectory().path)
                val required = size + (256L * 1024 * 1024) // Keep 256MB headroom
                if (size > 0L && stat.availableBytes < required) {
                    val msg = "Insufficient free storage to copy model (need ${Formatters.bytes(required)}, free ${Formatters.bytes(stat.availableBytes)})."
                    _state.value = _state.value.copy(
                        copyProgressPercent = null,
                        statusDetail = msg,
                        statusDetailBn = "মডেল কপি করার জন্য পর্যাপ্ত স্টোরেজ নেই।",
                    )
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                val safeName = Formatters.sanitizeFileName(displayName).let { if (it.endsWith(".gguf", true)) it else "$it.gguf" }
                val dest = File(modelsDir, safeName)
                if (dest.exists() && dest.length() == size && size > 0L) {
                    return@withContext Result.success(Uri.fromFile(dest).toString())
                }

                _state.value = _state.value.copy(copyProgressPercent = 0)
                context.contentResolver.openInputStream(srcUri)?.use { input ->
                    FileOutputStream(dest).use { output ->
                        val buffer = ByteArray(1024 * 1024)
                        var copied = 0L
                        var lastPct = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            if (size > 0L) {
                                val pct = ((copied * 100L) / size).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    _state.value = _state.value.copy(copyProgressPercent = pct)
                                }
                            }
                        }
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Could not open source model stream."))

                _state.value = _state.value.copy(copyProgressPercent = null, isCopiedInternal = true)
                Result.success(Uri.fromFile(dest).toString())
            } catch (e: Exception) {
                _state.value = _state.value.copy(copyProgressPercent = null)
                Result.failure(e)
            }
        }

    override suspend fun loadModel(): Result<Unit> = withContext(inferenceDispatcher) {
        val current = _state.value
        val uriString = current.modelUri
            ?: return@withContext failWith(
                ModelRuntimeStatus.MISSING_MODEL,
                "No GGUF model file selected.",
                "কোনো GGUF মডেল ফাইল নির্বাচন করা হয়নি।"
            )
        if (current.headerInfo?.isValid != true) {
            return@withContext failWith(
                ModelRuntimeStatus.INVALID_GGUF,
                current.headerInfo?.error ?: "Corrupted or invalid GGUF file.",
                "ক্ষতিগ্রস্ত বা অবৈধ GGUF ফাইল।"
            )
        }
        if (!LlamaNativeBridge.isNativeLoaded) {
            return@withContext failWith(
                ModelRuntimeStatus.MISSING_NATIVE_LIB,
                "libghost_llama.so is missing. Build with Android NDK + llama.cpp via CI or -PGHOST_BUILD_NATIVE=true.",
                "libghost_llama.so নেটিভ লাইব্রেরি পাওয়া যায়নি। NDK/CI বিল্ড প্রয়োজন।"
            )
        }
        if (nativeHandle != 0L) return@withContext Result.success(Unit)

        // Check real available RAM before mapping weights
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val estimated = estimateRamBytes(current.headerInfo.fileSizeBytes, current.contextLength)
        if (memInfo.lowMemory || (estimated > 0L && memInfo.availMem < estimated)) {
            return@withContext failWith(
                ModelRuntimeStatus.OUT_OF_MEMORY,
                "Insufficient RAM to load model safely (est. need ${Formatters.bytes(estimated)}, available ${Formatters.bytes(memInfo.availMem)}). Close background apps or lower context length.",
                "মডেল লোড করার জন্য পর্যাপ্ত RAM নেই (প্রয়োজন ~${Formatters.bytes(estimated)}, খালি ${Formatters.bytes(memInfo.availMem)})। ব্যাকগ্রাউন্ড অ্যাপ বন্ধ করুন।"
            )
        }

        _state.value = current.copy(
            status = ModelRuntimeStatus.LOADING,
            statusDetail = "Mapping GGUF weights on dedicated inference thread...",
            statusDetailBn = "ডেডিকেটেড থ্রেডে GGUF মডেল লোড হচ্ছে...",
        )

        try {
            val handle: Long
            if (uriString.startsWith("file://")) {
                val path = Uri.parse(uriString).path.orEmpty()
                if (!File(path).exists()) {
                    return@withContext failWith(
                        ModelRuntimeStatus.MISSING_MODEL,
                        "Copied model file missing from app storage.",
                        "অ্যাপ স্টোরেজে কপি করা মডেল ফাইল পাওয়া যায়নি।"
                    )
                }
                handle = LlamaNativeBridge.nativeLoadModel(-1, path, current.contextLength, current.threadCount)
            } else {
                val pfd = context.contentResolver.openFileDescriptor(Uri.parse(uriString), "r")
                    ?: return@withContext failWith(
                        ModelRuntimeStatus.MISSING_MODEL,
                        "Cannot open file descriptor for SAF model URI.",
                        "SAF মডেল ফাইলের অনুমতি বা অ্যাক্সেস পাওয়া যায়নি।"
                    )
                handle = LlamaNativeBridge.nativeLoadModel(pfd.fd, "", current.contextLength, current.threadCount)
                if (handle > 0L) openPfd = pfd else pfd.close()
            }

            return@withContext when {
                handle == -100L -> failWith(
                    ModelRuntimeStatus.MISSING_NATIVE_LIB,
                    "Native library was compiled without llama.cpp sources (GHOST_HAS_LLAMA=0).",
                    "নেটিভ লাইব্রেরি llama.cpp সোর্স ছাড়া কম্পাইল হয়েছে।"
                )
                handle == -2L -> failWith(
                    ModelRuntimeStatus.OUT_OF_MEMORY,
                    "Out of memory creating llama context (ctx=${current.contextLength}). Lower context length and retry.",
                    "llama কনটেক্সট তৈরিতে মেমোরি শেষ (OOM)। কনটেক্সট দৈর্ঘ্য কমিয়ে চেষ্টা করুন।"
                )
                handle <= 0L -> failWith(
                    ModelRuntimeStatus.INVALID_GGUF,
                    "llama.cpp refused model (code=$handle). Verify Qwen3 GGUF integrity.",
                    "llama.cpp মডেলটি লোড করতে ব্যর্থ হয়েছে (কোড=$handle)। ফাইল যাচাই করুন।"
                )
                else -> {
                    nativeHandle = handle
                    _state.value = current.copy(
                        status = ModelRuntimeStatus.READY_LOADED,
                        estimatedRamBytes = estimated,
                        statusDetail = "Loaded in RAM (ctx=${current.contextLength}, threads=${current.threadCount}).",
                        statusDetailBn = "মডেল RAM-এ লোড হয়েছে (ctx=${current.contextLength}, threads=${current.threadCount})।",
                    )
                    Result.success(Unit)
                }
            }
        } catch (t: OutOfMemoryError) {
            failWith(
                ModelRuntimeStatus.OUT_OF_MEMORY,
                "Out of memory while mapping GGUF weights.",
                "GGUF ওজন লোড করার সময় মেমোরি শেষ (OOM)।"
            )
        } catch (t: Throwable) {
            failWith(
                ModelRuntimeStatus.ERROR,
                "Model load error: ${t.message ?: t.javaClass.simpleName}",
                "মডেল লোড ত্রুটি: ${t.message ?: t.javaClass.simpleName}"
            )
        }
    }

    private fun failWith(status: ModelRuntimeStatus, en: String, bn: String): Result<Unit> {
        _state.value = _state.value.copy(
            status = status,
            statusDetail = en,
            statusDetailBn = bn,
        )
        return Result.failure(IllegalStateException(en))
    }

    override suspend fun unloadModel(reason: String?) = withContext(inferenceDispatcher) {
        val h = nativeHandle
        if (h != 0L && LlamaNativeBridge.isNativeLoaded) {
            runCatching { LlamaNativeBridge.nativeCancel(h) }
            runCatching { LlamaNativeBridge.nativeUnloadModel(h) }
        }
        nativeHandle = 0L
        runCatching { openPfd?.close() }
        openPfd = null
        val cur = _state.value
        val detail = reason ?: "Native weights unloaded to preserve device RAM."
        val detailBn = if (reason != null) "কম মেমোরির কারণে মডেল আনলোড হয়েছে।" else "RAM বাঁচাতে মডেল আনলোড করা হয়েছে।"
        _state.value = cur.copy(
            status = when {
                cur.modelUri == null -> if (LlamaNativeBridge.isNativeLoaded) ModelRuntimeStatus.UNCONFIGURED else ModelRuntimeStatus.MISSING_NATIVE_LIB
                cur.headerInfo?.isValid == false -> ModelRuntimeStatus.INVALID_GGUF
                !LlamaNativeBridge.isNativeLoaded -> ModelRuntimeStatus.MISSING_NATIVE_LIB
                else -> ModelRuntimeStatus.READY_UNLOADED
            },
            statusDetail = detail,
            statusDetailBn = detailBn,
        )
    }

    override fun onMemoryPressure(critical: Boolean) {
        if (critical && nativeHandle != 0L) {
            providerScope.launch {
                unloadModel("Auto-unloaded model due to Android low-memory callback.")
            }
        }
    }

    override fun generateStream(prompt: String, maxTokens: Int, temperature: Float): Flow<String> =
        callbackFlow {
            val handle = nativeHandle
            if (!LlamaNativeBridge.isNativeLoaded || handle == 0L) {
                close(IllegalStateException("Local LLM is not loaded. No fake output generated."))
                return@callbackFlow
            }
            val start = System.currentTimeMillis()
            var tokenCount = 0
            _state.value = _state.value.copy(status = ModelRuntimeStatus.GENERATING)
            try {
                val result = LlamaNativeBridge.nativeGenerateStream(
                    handle = handle,
                    prompt = prompt,
                    maxTokens = maxTokens,
                    temperature = temperature,
                    callback = object : LlamaNativeBridge.TokenCallback {
                        override fun onToken(piece: String) {
                            tokenCount++
                            trySend(piece)
                        }
                    },
                )
                if (result < 0) {
                    val (en, bn) = when (result) {
                        -3 -> "Prompt exceeded context window (${_state.value.contextLength} tokens)." to "প্রম্পট কনটেক্সট সীমা অতিক্রম করেছে।"
                        -2 -> "Out of memory initializing sampler." to "স্যাম্পলার তৈরিতে মেমোরি শেষ (OOM)।"
                        else -> "Inference failed (native code $result)." to "ইনফারেন্স ব্যর্থ হয়েছে (কোড $result)।"
                    }
                    _state.value = _state.value.copy(
                        status = if (result == -2) ModelRuntimeStatus.OUT_OF_MEMORY else ModelRuntimeStatus.ERROR,
                        statusDetail = en,
                        statusDetailBn = bn,
                    )
                    close(IllegalStateException(en))
                    return@callbackFlow
                }
                val elapsedSec = ((System.currentTimeMillis() - start).coerceAtLeast(1L)) / 1000f
                _state.value = _state.value.copy(
                    status = ModelRuntimeStatus.READY_LOADED,
                    lastTokensPerSec = if (tokenCount > 0) tokenCount / elapsedSec else 0f,
                )
                close()
            } catch (ce: CancellationException) {
                cancelGeneration()
                _state.value = _state.value.copy(status = ModelRuntimeStatus.READY_LOADED)
                close(ce)
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    status = ModelRuntimeStatus.ERROR,
                    statusDetail = "Inference error: ${t.message}",
                    statusDetailBn = "ইনফারেন্স ত্রুটি: ${t.message ?: "অজানা"}",
                )
                close(t)
            }
            awaitClose { cancelGeneration() }
        }.flowOn(inferenceDispatcher)

    override fun cancelGeneration() {
        val h = nativeHandle
        if (h != 0L && LlamaNativeBridge.isNativeLoaded) {
            runCatching { LlamaNativeBridge.nativeCancel(h) }
        }
    }

    companion object {
        /** Conservative RAM estimate: GGUF file size + KV cache overhead (~256KB per ctx token for 1.7B). */
        fun estimateRamBytes(fileSizeBytes: Long, contextLength: Int): Long {
            if (fileSizeBytes <= 0L) return 0L
            val kvOverhead = contextLength.toLong() * 256L * 1024L
            return fileSizeBytes + kvOverhead + (256L * 1024L * 1024L)
        }
    }
}
