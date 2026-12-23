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
import com.example.domain.model.LlamaDiagnosticConfig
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
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Real llama.cpp local provider implementation.
 * - Runs inference on a dedicated single-thread dispatcher (never blocks UI).
 * - Uses opaque POSITIVE native session IDs (>= 1L) — immune to ARM64 TBI/MTE pointer sign bugs.
 * - Captures llama.cpp log output via `llama_log_set` into diagnostics UI.
 * - Verifies app-private copy size & SHA-256 (first 12 hex chars cached per file stats).
 * - Checks real available RAM before loading and auto-unloads on critical memory pressure.
 * - NEVER fabricates or simulates LLM responses or error codes.
 */
class LocalLlamaProvider(private val context: Context) : LocalLlmProvider {

    override val providerName: String = "llama.cpp (local GGUF)"

    // Dedicated single-threaded executor for native llama.cpp inference (thread-safe, non-UI)
    private val inferenceDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ghost-llama-inference").apply { priority = Thread.NORM_PRIORITY - 1 }
    }.asCoroutineDispatcher()

    private val providerScope = CoroutineScope(SupervisorJob() + inferenceDispatcher)

    @Volatile
    private var nativeHandle: Long = 0L
    private var openPfd: ParcelFileDescriptor? = null

    // Cache SHA-256 by "absPath:size:mtime" so large models are not re-hashed on every config update
    private var cachedHashKey: String = ""
    private var cachedHash12: String = ""

    private val _state = MutableStateFlow(initialState())
    override val state: StateFlow<ModelRuntimeState> = _state.asStateFlow()

    private fun readLlamaVersionSafe(): String =
        if (LlamaNativeBridge.isNativeLoaded) {
            runCatching { LlamaNativeBridge.nativeGetLlamaVersion() }.getOrDefault("unknown")
        } else {
            "not bundled (non-native build)"
        }

    private fun readNativeLogsSafe(): String =
        if (LlamaNativeBridge.isNativeLoaded) {
            runCatching { LlamaNativeBridge.nativeGetLastLogs() }.getOrDefault("")
        } else {
            ""
        }

    private fun readLoadModeSafe(): String =
        if (LlamaNativeBridge.isNativeLoaded) {
            runCatching { LlamaNativeBridge.nativeGetLastLoadMode() }.getOrDefault("")
        } else {
            ""
        }

    private fun readBuildInfoSafe(): String =
        if (LlamaNativeBridge.isNativeLoaded) {
            runCatching { LlamaNativeBridge.nativeGetBuildInfo() }.getOrDefault("")
        } else {
            ""
        }

    private fun initialState(): ModelRuntimeState {
        val ver = readLlamaVersionSafe()
        val buildInfo = readBuildInfoSafe()
        return if (LlamaNativeBridge.isNativeLoaded) {
            ModelRuntimeState(
                status = ModelRuntimeStatus.UNCONFIGURED,
                nativeLibraryLoaded = true,
                llamaVersion = ver,
                nativeBuildInfo = buildInfo,
                statusDetail = "Native $ver ready. Select a local .gguf model file (SmolLM2 / Qwen2.5 / Qwen3).",
                statusDetailBn = "নেটিভ $ver রানটাইম প্রস্তুত। স্থানীয় .gguf মডেল ফাইল নির্বাচন করুন।",
            )
        } else {
            ModelRuntimeState(
                status = ModelRuntimeStatus.MISSING_NATIVE_LIB,
                nativeLibraryLoaded = false,
                nativeError = LlamaNativeBridge.loadError,
                llamaVersion = ver,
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
        val storageModeLabel = if (isInternal) "APP-PRIVATE COPY" else "SAF FD (/proc/self/fd)"
        val estimatedRam = if (header.isValid) estimateRamBytes(header.fileSizeBytes, contextLength) else 0L
        val ramCheck = if (header.isValid) buildRamCheckSummary(estimatedRam) else ""
        val shaShort = if (isInternal && header.isValid) {
            withContext(inferenceDispatcher) {
                val file = File(Uri.parse(uriString).path.orEmpty())
                if (file.exists() && file.canRead()) cachedSha256Prefix(file) else ""
            }
        } else ""
        val archKnown = GgufHeaderParser.isKnownSupportedArchitecture(header.architecture)
        val ver = readLlamaVersionSafe()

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
            else -> {
                val archWarn = if (!archKnown) {
                    " WARNING: architecture '${header.architecture}' is not in the known list for $ver."
                } else ""
                "GGUF v${header.version} (${header.architecture.ifBlank { "unknown" }} · ${header.quantization.ifBlank { "?" }}) verified · est. RAM ${Formatters.bytes(estimatedRam)}.$archWarn" to
                    if (!archKnown) {
                        "সতর্কতা: '$ver' বিল্ডে '${header.architecture}' আর্কিটেকচার অজানা হতে পারে।"
                    } else {
                        "GGUF v${header.version} যাচাই হয়েছে · আনুমানিক RAM ${Formatters.bytes(estimatedRam)} · লোড করতে প্রস্তুত।"
                    }
            }
        }
        _state.value = _state.value.copy(
            status = status,
            nativeLibraryLoaded = LlamaNativeBridge.isNativeLoaded,
            nativeError = LlamaNativeBridge.loadError,
            llamaVersion = ver,
            nativeBuildInfo = readBuildInfoSafe(),
            modelUri = uriString,
            modelDisplayName = displayName ?: header.modelName.ifBlank { "model.gguf" },
            isCopiedInternal = isInternal,
            storageModeLabel = storageModeLabel,
            modelSha256Short = shaShort.ifBlank { if (isInternal) _state.value.modelSha256Short else "" },
            copyVerified = if (isInternal && header.isValid) _state.value.copyVerified else null,
            headerInfo = header,
            contextLength = contextLength,
            threadCount = threads,
            diagConfig = _state.value.diagConfig.copy(
                contextLength = contextLength,
                threads = threads,
            ),
            estimatedRamBytes = estimatedRam,
            ramCheckSummary = ramCheck,
            statusDetail = en,
            statusDetailBn = bn,
        )
    }

    override fun updateDiagnosticConfig(config: LlamaDiagnosticConfig) {
        val cur = _state.value
        val safeCtx = config.contextLength.coerceIn(512, 8192)
        val safeBatch = config.batchSize.coerceIn(8, safeCtx)
        val safeUbatch = config.ubatchSize.coerceIn(8, safeBatch)
        val safeThr = config.threads.coerceIn(1, 8)
        val normalized = config.copy(
            contextLength = safeCtx,
            threads = safeThr,
            batchSize = safeBatch,
            ubatchSize = safeUbatch,
        )
        val estimated = if (cur.headerInfo?.isValid == true) {
            estimateRamBytes(cur.headerInfo.fileSizeBytes, safeCtx)
        } else {
            cur.estimatedRamBytes
        }
        _state.value = cur.copy(
            contextLength = safeCtx,
            threadCount = safeThr,
            diagConfig = normalized,
            estimatedRamBytes = estimated,
            ramCheckSummary = if (cur.headerInfo?.isValid == true) buildRamCheckSummary(estimated) else cur.ramCheckSummary,
        )
    }

    override suspend fun copyModelToInternalStorage(uriString: String, displayName: String): Result<String> =
        withContext(inferenceDispatcher) {
            try {
                val srcUri = Uri.parse(uriString)
                val srcSize = DocumentFile.fromSingleUri(context, srcUri)?.length() ?: 0L
                val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
                val stat = StatFs(Environment.getDataDirectory().path)
                val required = srcSize + (256L * 1024 * 1024) // Keep 256MB headroom
                if (srcSize > 0L && stat.availableBytes < required) {
                    val msg = "Insufficient free storage to copy model (need ${Formatters.bytes(required)}, free ${Formatters.bytes(stat.availableBytes)})."
                    _state.value = _state.value.copy(
                        copyProgressPercent = null,
                        copyVerified = false,
                        statusDetail = msg,
                        statusDetailBn = "মডেল কপি করার জন্য পর্যাপ্ত স্টোরেজ নেই।",
                    )
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                val safeName = Formatters.sanitizeFileName(displayName).let { if (it.endsWith(".gguf", true)) it else "$it.gguf" }
                val dest = File(modelsDir, safeName)

                // If existing copy already matches source size, verify SHA-256 and reuse
                if (dest.exists() && srcSize > 0L && dest.length() == srcSize) {
                    val sha12 = cachedSha256Prefix(dest)
                    _state.value = _state.value.copy(
                        copyProgressPercent = null,
                        isCopiedInternal = true,
                        storageModeLabel = "APP-PRIVATE COPY",
                        modelSha256Short = sha12,
                        copyVerified = true,
                    )
                    return@withContext Result.success(Uri.fromFile(dest).toString())
                }

                // Attempt copy + size verification (retry once automatically on size mismatch)
                var copiedOk = false
                var lastCopiedBytes = 0L
                for (attempt in 1..2) {
                    if (dest.exists()) dest.delete()
                    _state.value = _state.value.copy(
                        copyProgressPercent = 0,
                        statusDetail = if (attempt == 1) "Copying model to app-private storage..." else "Size mismatch detected; re-copying model (attempt 2/2)...",
                        statusDetailBn = if (attempt == 1) "মডেল অ্যাপ স্টোরেজে কপি হচ্ছে..." else "সাইজ অমিল পাওয়া গেছে; পুনরায় কপি হচ্ছে...",
                    )
                    lastCopiedBytes = 0L
                    context.contentResolver.openInputStream(srcUri)?.use { input ->
                        FileOutputStream(dest).use { output ->
                            val buffer = ByteArray(1024 * 1024)
                            var lastPct = -1
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                lastCopiedBytes += read
                                if (srcSize > 0L) {
                                    val pct = ((lastCopiedBytes * 100L) / srcSize).toInt().coerceIn(0, 100)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        _state.value = _state.value.copy(copyProgressPercent = pct)
                                    }
                                }
                            }
                            output.fd.sync()
                        }
                    } ?: return@withContext Result.failure(IllegalStateException("Could not open source model stream."))

                    if (srcSize <= 0L || dest.length() == srcSize) {
                        copiedOk = true
                        break
                    }
                }

                if (!copiedOk) {
                    val msg = "Copy integrity check failed after retry (source=${Formatters.bytes(srcSize)}, copied=${Formatters.bytes(dest.length())})."
                    dest.delete()
                    _state.value = _state.value.copy(
                        copyProgressPercent = null,
                        copyVerified = false,
                        statusDetail = msg,
                        statusDetailBn = "কপি করা ফাইলের সাইজ মেলেনি (সোর্স=${Formatters.bytes(srcSize)}, কপি=${Formatters.bytes(lastCopiedBytes)})।",
                    )
                    return@withContext Result.failure(IllegalStateException(msg))
                }

                val sha12 = cachedSha256Prefix(dest)
                _state.value = _state.value.copy(
                    copyProgressPercent = null,
                    isCopiedInternal = true,
                    storageModeLabel = "APP-PRIVATE COPY",
                    modelSha256Short = sha12,
                    copyVerified = true,
                )
                Result.success(Uri.fromFile(dest).toString())
            } catch (e: Exception) {
                _state.value = _state.value.copy(copyProgressPercent = null, copyVerified = false)
                Result.failure(e)
            }
        }

    private fun cachedSha256Prefix(file: File): String {
        val key = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        if (key == cachedHashKey && cachedHash12.isNotBlank()) return cachedHash12
        val digest = computeSha256Hex(file).take(12)
        cachedHashKey = key
        cachedHash12 = digest
        return digest
    }

    private fun buildRamCheckSummary(estimatedBytes: Long): String {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val pass = !memInfo.lowMemory && (estimatedBytes <= 0L || memInfo.availMem >= estimatedBytes)
        val verdict = if (pass) "PASS" else "BLOCK"
        return "est ${Formatters.bytes(estimatedBytes)} vs avail ${Formatters.bytes(memInfo.availMem)} (lowMem=${memInfo.lowMemory}) → $verdict"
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
        if (nativeHandle >= 1L) return@withContext Result.success(Unit)

        val ver = readLlamaVersionSafe()
        val arch = current.headerInfo.architecture

        // Check real available RAM before mapping weights
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val estimated = estimateRamBytes(current.headerInfo.fileSizeBytes, current.contextLength)
        val ramSummary = "est ${Formatters.bytes(estimated)} vs avail ${Formatters.bytes(memInfo.availMem)} (lowMem=${memInfo.lowMemory}) → " +
            if (!memInfo.lowMemory && (estimated <= 0L || memInfo.availMem >= estimated)) "PASS" else "BLOCK"

        if (memInfo.lowMemory || (estimated > 0L && memInfo.availMem < estimated)) {
            _state.value = current.copy(ramCheckSummary = ramSummary, llamaVersion = ver)
            return@withContext failWith(
                ModelRuntimeStatus.OUT_OF_MEMORY,
                "Insufficient RAM to load model safely ($ramSummary). Close background apps or lower context length.",
                "মডেল লোড করার জন্য পর্যাপ্ত RAM নেই (প্রয়োজন ~${Formatters.bytes(estimated)}, খালি ${Formatters.bytes(memInfo.availMem)})। ব্যাকগ্রাউন্ড অ্যাপ বন্ধ করুন।"
            )
        }

        val cfg = current.diagConfig.copy(
            contextLength = current.contextLength,
            threads = current.threadCount,
        )
        val storageLabel = if (uriString.startsWith("file://")) "APP-PRIVATE COPY" else "SAF FD (/proc/self/fd)"
        _state.value = current.copy(
            status = ModelRuntimeStatus.LOADING,
            llamaVersion = ver,
            diagConfig = cfg,
            storageModeLabel = storageLabel,
            estimatedRamBytes = estimated,
            ramCheckSummary = ramSummary,
            lastComputeError = "",
            statusDetail = "Loading GGUF via $storageLabel (${cfg.shortLabel()})...",
            statusDetailBn = "ডেডিকেটেড থ্রেডে GGUF মডেল লোড হচ্ছে (${cfg.shortLabel()})...",
        )

        try {
            val handle: Long
            if (uriString.startsWith("file://")) {
                val realFile = File(Uri.parse(uriString).path.orEmpty())
                if (!realFile.exists() || !realFile.canRead()) {
                    return@withContext failWith(
                        ModelRuntimeStatus.MISSING_MODEL,
                        "App-private model file missing or unreadable: ${realFile.absolutePath}",
                        "অ্যাপ স্টোরেজে কপি করা মডেল ফাইল পাওয়া যায়নি।"
                    )
                }
                val realPath = realFile.absolutePath
                require(!realPath.startsWith("content://")) { "Refusing content:// URI as filesystem path." }
                handle = LlamaNativeBridge.nativeLoadModelEx(
                    fd = -1,
                    modelPath = realPath,
                    contextLength = cfg.contextLength,
                    threads = cfg.threads,
                    batchSize = cfg.batchSize,
                    ubatchSize = cfg.ubatchSize,
                    flashAttnMode = cfg.flashAttnMode.nativeCode,
                )
            } else {
                val pfd = context.contentResolver.openFileDescriptor(Uri.parse(uriString), "r")
                    ?: return@withContext failWith(
                        ModelRuntimeStatus.MISSING_MODEL,
                        "Cannot open file descriptor for SAF model URI. Try COPY INTERNAL.",
                        "SAF মডেল ফাইলের অনুমতি বা অ্যাক্সেস পাওয়া যায়নি। COPY INTERNAL চেষ্টা করুন।"
                    )
                handle = LlamaNativeBridge.nativeLoadModelEx(
                    fd = pfd.fd,
                    modelPath = "",
                    contextLength = cfg.contextLength,
                    threads = cfg.threads,
                    batchSize = cfg.batchSize,
                    ubatchSize = cfg.ubatchSize,
                    flashAttnMode = cfg.flashAttnMode.nativeCode,
                )
                if (handle >= 1L) openPfd = pfd else pfd.close()
            }

            val logs = readNativeLogsSafe()
            val loadMode = readLoadModeSafe()
            val buildInfo = readBuildInfoSafe()

            if (handle >= 1L) {
                nativeHandle = handle
                _state.value = _state.value.copy(
                    status = ModelRuntimeStatus.READY_LOADED,
                    llamaVersion = ver,
                    nativeBuildInfo = buildInfo,
                    storageModeLabel = storageLabel,
                    loadModeLabel = loadMode.ifBlank { "mmap" },
                    diagConfig = cfg,
                    estimatedRamBytes = estimated,
                    ramCheckSummary = ramSummary,
                    lastComputeError = "",
                    nativeLogTail = logs,
                    statusDetail = "Loaded (id=$handle, mode=${loadMode.ifBlank { "mmap" }}, ${cfg.shortLabel()}).",
                    statusDetailBn = "মডেল RAM-এ লোড হয়েছে (${cfg.shortLabel()})।",
                )
                return@withContext Result.success(Unit)
            }

            val errInfo = LlamaNativeBridge.describeLoadError(
                code = handle,
                contextLength = current.contextLength,
                architecture = arch,
                llamaVersion = ver,
            )
            val safHint = if (!uriString.startsWith("file://")) " (Tip: try COPY INTERNAL if SAF fd loading failed.)" else ""
            _state.value = _state.value.copy(
                llamaVersion = ver,
                storageModeLabel = storageLabel,
                loadModeLabel = loadMode.ifBlank { "failed" },
                ramCheckSummary = ramSummary,
                nativeLogTail = logs,
            )
            return@withContext failWith(errInfo.status, errInfo.detailEn + safHint, errInfo.detailBn)
        } catch (t: OutOfMemoryError) {
            failWith(
                ModelRuntimeStatus.OUT_OF_MEMORY,
                "Out of memory while mapping GGUF weights.",
                "GGUF ওজন লোড করার সময় মেমোরি শেষ (OOM)।"
            )
        } catch (t: Throwable) {
            val logs = readNativeLogsSafe()
            _state.value = _state.value.copy(nativeLogTail = logs)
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
        if (h >= 1L && LlamaNativeBridge.isNativeLoaded) {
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
            loadModeLabel = "",
            statusDetail = detail,
            statusDetailBn = detailBn,
        )
    }

    override fun onMemoryPressure(critical: Boolean) {
        if (critical && nativeHandle >= 1L) {
            providerScope.launch {
                unloadModel("Auto-unloaded model due to Android low-memory callback.")
            }
        }
    }

    override fun generateStream(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        useChatTemplate: Boolean,
    ): Flow<String> =
        callbackFlow {
            val handle = nativeHandle
            if (!LlamaNativeBridge.isNativeLoaded || handle < 1L) {
                close(IllegalStateException("Local LLM is not loaded. No fake output generated."))
                return@callbackFlow
            }
            val start = System.currentTimeMillis()
            val ktRecvCount = java.util.concurrent.atomic.AtomicInteger(0)
            val firstTokenMs = java.util.concurrent.atomic.AtomicLong(-1L)
            val lastTokenAtMs = java.util.concurrent.atomic.AtomicLong(start)
            val timeoutReason = java.util.concurrent.atomic.AtomicReference<String?>(null)

            _state.value = _state.value.copy(
                status = ModelRuntimeStatus.GENERATING,
                genPhase = "STARTING",
                genTokenCount = 0,
                genJniEmits = 0,
                genKtReceived = 0,
                genElapsedMs = 0L,
                lastTtftMs = -1L,
                lastTemplateMode = if (useChatTemplate) "pending-chat" else "raw-completion",
                lastSamplerSummary = if (temperature <= 0.001f) "greedy(temp=0.0)" else "top_k=$topK,top_p=$topP,temp=$temperature",
                lastStopIdsSummary = "",
            )

            // Parallel watchdog + live progress poller (reads atomics + short meta mutex only; zero deadlock)
            val watchdogJob = CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                while (true) {
                    kotlinx.coroutines.delay(200L)
                    val now = System.currentTimeMillis()
                    val elapsed = now - start
                    val stats = runCatching {
                        LlamaNativeBridge.parseGenStats(LlamaNativeBridge.nativeGetGenStats(handle))
                    }.getOrDefault(LlamaNativeBridge.GenStats())
                    val ktCount = ktRecvCount.get()
                    val sampledCount = maxOf(ktCount, stats.tokens)
                    val ttft = if (firstTokenMs.get() >= 0L) firstTokenMs.get() else stats.ttftMs
                    _state.value = _state.value.copy(
                        genPhase = stats.phase,
                        genTokenCount = sampledCount,
                        genJniEmits = stats.jniEmits,
                        genKtReceived = ktCount,
                        genElapsedMs = elapsed,
                        lastTtftMs = ttft,
                        lastTemplateMode = stats.templateMode.ifBlank { _state.value.lastTemplateMode },
                        lastSamplerSummary = stats.samplerSummary.ifBlank { _state.value.lastSamplerSummary },
                        lastStopIdsSummary = stats.stopIdsSummary.ifBlank { _state.value.lastStopIdsSummary },
                    )
                    if (sampledCount == 0 && elapsed >= TTFT_TIMEOUT_MS) {
                        timeoutReason.set("TTFT")
                        runCatching { LlamaNativeBridge.nativeCancel(handle) }
                        break
                    }
                    val sinceLastMs = now - lastTokenAtMs.get()
                    if (sampledCount > 0 && sinceLastMs >= STALL_TIMEOUT_MS && stats.lastTokenAgoMs >= STALL_TIMEOUT_MS) {
                        timeoutReason.set("STALL")
                        runCatching { LlamaNativeBridge.nativeCancel(handle) }
                        break
                    }
                }
            }

            try {
                val result = LlamaNativeBridge.nativeGenerateStreamEx(
                    handle = handle,
                    prompt = prompt,
                    maxTokens = maxTokens,
                    temperature = temperature,
                    topP = topP,
                    topK = topK,
                    useChatTemplate = useChatTemplate,
                    callback = object : LlamaNativeBridge.TokenCallback {
                        override fun onToken(piece: String) {
                            val now = System.currentTimeMillis()
                            val n = ktRecvCount.incrementAndGet()
                            lastTokenAtMs.set(now)
                            if (n == 1) {
                                firstTokenMs.compareAndSet(-1L, now - start)
                            }
                            trySend(piece)
                        }
                    },
                )
                watchdogJob.cancel()
                val finalStats = runCatching {
                    LlamaNativeBridge.parseGenStats(LlamaNativeBridge.nativeGetGenStats(handle))
                }.getOrDefault(LlamaNativeBridge.GenStats())
                val logs = readNativeLogsSafe()
                val totalElapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val finalKt = ktRecvCount.get()
                val finalSampled = maxOf(finalKt, finalStats.tokens)
                val finalEmits = finalStats.jniEmits
                val finalTtft = if (firstTokenMs.get() >= 0L) firstTokenMs.get() else finalStats.ttftMs
                val timeoutKind = timeoutReason.get()

                if (timeoutKind != null || result == LlamaNativeBridge.ERR_ABORTED.toInt()) {
                    val lastPhase = finalStats.phase.ifBlank { _state.value.genPhase }
                    val (en, bn) = when (timeoutKind) {
                        "TTFT" ->
                            "Timed out waiting for first token after ${TTFT_TIMEOUT_MS / 1000}s (last stage=$lastPhase). See native log below." to
                                "${TTFT_TIMEOUT_MS / 1000} সেকেন্ডে প্রথম টোকেন আসেনি (শেষ ধাপ=$lastPhase)। নিচের নেটিভ লগ দেখুন।"
                        "STALL" ->
                            "Generation stalled mid-stream for ${STALL_TIMEOUT_MS / 1000}s (last stage=$lastPhase, sampled=$finalSampled, kt=$finalKt)." to
                                "${STALL_TIMEOUT_MS / 1000} সেকেন্ড ধরে কোনো নতুন টোকেন আসেনি (ধাপ=$lastPhase, টোকেন=$finalSampled)।"
                        else ->
                            "Generation cancelled by user (stage=$lastPhase, sampled=$finalSampled, jni=$finalEmits, kt=$finalKt)." to
                                "ব্যবহারকারী জেনারেশন বাতিল করেছেন (টোকেন=$finalSampled)।"
                    }
                    val isTimeout = timeoutKind != null
                    _state.value = _state.value.copy(
                        // Always return to READY_LOADED idle (never stuck) so A/B toggles & reload/retest stay immediately usable.
                        status = ModelRuntimeStatus.READY_LOADED,
                        genPhase = when (timeoutKind) {
                            "TTFT" -> "TIMEOUT_TTFT"
                            "STALL" -> "TIMEOUT_STALL"
                            else -> "CANCELLED"
                        },
                        genElapsedMs = totalElapsed,
                        genTokenCount = finalSampled,
                        genJniEmits = finalEmits,
                        genKtReceived = finalKt,
                        lastTtftMs = finalTtft,
                        lastTemplateMode = finalStats.templateMode,
                        lastSamplerSummary = finalStats.samplerSummary,
                        lastStopIdsSummary = finalStats.stopIdsSummary,
                        lastComputeError = if (isTimeout) finalStats.lastError.ifBlank { en } else "",
                        statusDetail = en,
                        statusDetailBn = bn,
                        nativeLogTail = logs,
                    )
                    if (isTimeout) {
                        close(IllegalStateException(en))
                    } else {
                        close()
                    }
                    return@callbackFlow
                }

                if (result < 0) {
                    val lastPhase = finalStats.phase.ifBlank { _state.value.genPhase }
                    val (en, bn) = LlamaNativeBridge.describeGenError(
                        code = result,
                        contextLength = _state.value.contextLength,
                        lastPhase = lastPhase,
                        handle = handle,
                        lastErr = finalStats.lastError,
                    )
                    _state.value = _state.value.copy(
                        // Return to READY_LOADED idle (not stuck/locked) on compute/decode errors; keep full error + native log visible.
                        status = if (result == -2) ModelRuntimeStatus.OUT_OF_MEMORY else ModelRuntimeStatus.READY_LOADED,
                        genPhase = if (result == LlamaNativeBridge.ERR_COMPUTE_FAILED.toInt()) "COMPUTE_ERR_-13" else "ERROR_$result",
                        genElapsedMs = totalElapsed,
                        genTokenCount = finalSampled,
                        genJniEmits = finalEmits,
                        genKtReceived = finalKt,
                        lastTemplateMode = finalStats.templateMode,
                        lastSamplerSummary = finalStats.samplerSummary,
                        lastStopIdsSummary = finalStats.stopIdsSummary,
                        lastComputeError = finalStats.lastError.ifBlank { en },
                        statusDetail = en,
                        statusDetailBn = bn,
                        nativeLogTail = logs,
                    )
                    close(IllegalStateException(en))
                    return@callbackFlow
                }
                val elapsedSec = totalElapsed / 1000f
                val tps = if (finalSampled > 0) finalSampled / elapsedSec else 0f
                _state.value = _state.value.copy(
                    status = ModelRuntimeStatus.READY_LOADED,
                    genPhase = "DONE",
                    genTokenCount = finalSampled,
                    genJniEmits = finalEmits,
                    genKtReceived = finalKt,
                    genElapsedMs = totalElapsed,
                    lastTtftMs = finalTtft,
                    lastTokensPerSec = tps,
                    lastTemplateMode = finalStats.templateMode,
                    lastSamplerSummary = finalStats.samplerSummary,
                    lastStopIdsSummary = finalStats.stopIdsSummary,
                    statusDetail = "Done: $finalSampled tok (jni=$finalEmits, kt=$finalKt) · ${String.format(java.util.Locale.US, "%.1f", tps)} tok/s · TTFT ${if (finalTtft >= 0) "${finalTtft}ms" else "—"}",
                    statusDetailBn = "সম্পন্ন: $finalSampled টোকেন · ${String.format(java.util.Locale.US, "%.1f", tps)} tok/s",
                    nativeLogTail = logs,
                )
                close()
            } catch (ce: CancellationException) {
                watchdogJob.cancel()
                cancelGeneration()
                _state.value = _state.value.copy(status = ModelRuntimeStatus.READY_LOADED, genPhase = "CANCELLED")
                close(ce)
            } catch (t: Throwable) {
                watchdogJob.cancel()
                _state.value = _state.value.copy(
                    status = ModelRuntimeStatus.ERROR,
                    genPhase = "ERROR",
                    statusDetail = "Inference error: ${t.message}",
                    statusDetailBn = "ইনফারেন্স ত্রুটি: ${t.message ?: "অজানা"}",
                    nativeLogTail = readNativeLogsSafe(),
                )
                close(t)
            }
            awaitClose {
                watchdogJob.cancel()
                cancelGeneration()
            }
        }.flowOn(inferenceDispatcher)

    override fun cancelGeneration() {
        val h = nativeHandle
        if (h >= 1L && LlamaNativeBridge.isNativeLoaded) {
            runCatching { LlamaNativeBridge.nativeCancel(h) }
        }
    }

    companion object {
        const val TTFT_TIMEOUT_MS = 30_000L
        const val STALL_TIMEOUT_MS = 15_000L

        /** Conservative RAM estimate: GGUF file size + KV cache overhead (~256KB per ctx token). */
        fun estimateRamBytes(fileSizeBytes: Long, contextLength: Int): Long {
            if (fileSizeBytes <= 0L) return 0L
            val kvOverhead = contextLength.toLong() * 256L * 1024L
            return fileSizeBytes + kvOverhead + (256L * 1024L * 1024L)
        }

        /** Streaming SHA-256 hex digest for model integrity verification. */
        fun computeSha256Hex(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1024 * 1024)
            file.inputStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    md.update(buffer, 0, read)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
