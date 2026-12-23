package com.example.domain.model

enum class PermissionLevel(val code: String, val label: String, val description: String) {
    L0_READ("L0", "READ", "Read accessible user-selected files and metadata"),
    L1_ANALYZE("L1", "ANALYZE", "Extract and analyze document contents locally"),
    L2_PROPOSE("L2", "PROPOSE", "Generate proposed file plans without mutation"),
    L3_EXEC("L3", "EXEC", "Execute individually approved file operations"),
    L4_RESTRICTED("L4", "RESTRICTED", "Destructive operations requiring extra confirmation"),
}

enum class FileCategory(val label: String, val suggestedFolder: String) {
    DOCUMENT("DOCS", "Documents"),
    PDF("PDF", "Documents/PDF"),
    IMAGE("IMAGE", "Media/Images"),
    VIDEO("VIDEO", "Media/Video"),
    AUDIO("AUDIO", "Media/Audio"),
    ARCHIVE("ARCHIVE", "Archives"),
    CODE("CODE", "Dev/Code"),
    DATA("DATA", "Data"),
    INSTALLER("APK", "Installers"),
    OTHER("OTHER", "Misc"),
}

enum class OperationType(val label: String, val defaultLevel: PermissionLevel) {
    RENAME("RENAME", PermissionLevel.L3_EXEC),
    CREATE_FOLDER("MKDIR", PermissionLevel.L3_EXEC),
    MOVE("MOVE", PermissionLevel.L3_EXEC),
    WRITE_REPORT("REPORT", PermissionLevel.L3_EXEC),
    SAVE_SUMMARY("SUMMARY", PermissionLevel.L3_EXEC),
    DELETE("DELETE", PermissionLevel.L4_RESTRICTED),
    REVOKE_FOLDER("REVOKE", PermissionLevel.L4_RESTRICTED),
}

enum class OperationStatus {
    PENDING,
    APPROVED,
    REJECTED,
    EXECUTED,
    FAILED,
    ROLLED_BACK,
}

enum class ExtractionStatus {
    PENDING,
    EXTRACTED,
    PARTIAL,
    ENCRYPTED,
    SCANNED_OR_EMPTY,
    UNSUPPORTED,
    ERROR,
}

enum class AgentPipelineStage(val index: Int, val label: String) {
    IDLE(-1, "IDLE"),
    PERCEIVE(0, "PERCEIVE"),
    UNDERSTAND(1, "UNDERSTAND"),
    PLAN(2, "PLAN"),
    VERIFY(3, "VERIFY"),
    EXECUTE(4, "EXECUTE"),
    REMEMBER(5, "REMEMBER"),
}

enum class TriggerType(val label: String) {
    FILE_CREATED("NEW FILE"),
    SCHEDULED("SCHEDULED"),
    MANUAL("MANUAL"),
}

enum class WorkflowActionType(val label: String, val requiresApproval: Boolean) {
    VALIDATE_FILE("VALIDATE FILE", false),
    EXTRACT_TEXT("EXTRACT TEXT", false),
    SUMMARIZE_DOC("SUMMARIZE DOC", false),
    HASH_AND_DEDUPE("HASH + DEDUPE", false),
    SAVE_SUMMARY_MEMORY("SAVE TO MEMORY", false),
    PROPOSE_ORGANIZE("PROPOSE SORT", true),
    NOTIFY_USER("NOTIFY USER", false),
}

enum class LogSeverity {
    INFO,
    WARN,
    SECURITY,
    ERROR,
    SUCCESS,
}

enum class ModelRuntimeStatus(val label: String) {
    UNCONFIGURED("NOT MOUNTED"),
    MISSING_NATIVE_LIB("NO NATIVE LIB"),
    MISSING_MODEL("MODEL MISSING"),
    INVALID_GGUF("INVALID GGUF"),
    OUT_OF_MEMORY("LOW RAM / OOM"),
    READY_UNLOADED("VERIFIED · IDLE"),
    LOADING("LOADING"),
    READY_LOADED("LOADED"),
    GENERATING("GENERATING"),
    ERROR("ERROR"),
}

enum class EngineType(val label: String) {
    LOCAL_GGUF("LOCAL GGUF"),
    EXTRACTIVE_FALLBACK("EXTRACTIVE FALLBACK"),
    DETERMINISTIC_PLANNER("DETERMINISTIC PLANNER"),
}

data class DocAnswerResult(
    val text: String,
    val engineType: EngineType,
    val engineDetail: String,
    val tokensPerSec: Float = 0f,
)

data class GgufHeaderInfo(
    val isValid: Boolean,
    val version: Int = 0,
    val tensorCount: Long = 0L,
    val kvCount: Long = 0L,
    val architecture: String = "",
    val modelName: String = "",
    val quantization: String = "",
    val sizeLabel: String = "",
    val fileSizeBytes: Long = 0L,
    val error: String? = null,
)

enum class FlashAttnMode(val nativeCode: Int, val label: String) {
    DISABLED(0, "OFF"),
    AUTO(-1, "AUTO"),
    ENABLED(1, "ON");

    companion object {
        fun fromNativeCode(code: Int): FlashAttnMode = when (code) {
            1 -> ENABLED
            -1 -> AUTO
            else -> DISABLED
        }
    }
}

data class LlamaDiagnosticConfig(
    val contextLength: Int = 1024,
    val threads: Int = 4,
    val batchSize: Int = 16,
    val ubatchSize: Int = 16,
    val flashAttnMode: FlashAttnMode = FlashAttnMode.AUTO,
    val kvCacheType: String = "f16/f16",
    val gpuLayers: Int = 0,
    val fusedOpsNote: String = "No runtime fused-ops toggle in llama.cpp v1.2.0 C API; CPU-only",
) {
    fun shortLabel(): String =
        "fa=${flashAttnMode.label} · b/ub=$batchSize/$ubatchSize · thr=$threads · ctx=$contextLength · kv=$kvCacheType · ngl=$gpuLayers"

    companion object {
        val BATCH_PRESETS: List<Pair<Int, Int>> = listOf(
            16 to 16,
            32 to 32,
            64 to 64,
            128 to 64,
            256 to 128,
        )
        val THREAD_PRESETS: List<Int> = listOf(4, 2, 1)
        val CTX_PRESETS: List<Int> = listOf(512, 1024, 2048)
    }
}

data class ModelRuntimeState(
    val status: ModelRuntimeStatus = ModelRuntimeStatus.UNCONFIGURED,
    val nativeLibraryLoaded: Boolean = false,
    val nativeError: String? = null,
    val llamaVersion: String = "",
    val nativeBuildInfo: String = "",
    val modelUri: String? = null,
    val modelDisplayName: String? = null,
    val isCopiedInternal: Boolean = false,
    val storageModeLabel: String = "",
    val loadModeLabel: String = "",
    val modelSha256Short: String = "",
    val copyVerified: Boolean? = null,
    val headerInfo: GgufHeaderInfo? = null,
    val contextLength: Int = 1024,
    val threadCount: Int = 4,
    val diagConfig: LlamaDiagnosticConfig = LlamaDiagnosticConfig(),
    val estimatedRamBytes: Long = 0L,
    val ramCheckSummary: String = "",
    val lastTokensPerSec: Float = 0f,
    val lastTtftMs: Long = -1L,
    val genPhase: String = "IDLE",
    val genTokenCount: Int = 0,
    val genJniEmits: Int = 0,
    val genKtReceived: Int = 0,
    val genElapsedMs: Long = 0L,
    val lastTemplateMode: String = "",
    val lastSamplerSummary: String = "",
    val lastStopIdsSummary: String = "",
    val lastComputeError: String = "",
    val statusDetail: String = "Select a local Qwen3-1.7B-Instruct .gguf file to inspect and configure.",
    val statusDetailBn: String = "স্থানীয় Qwen3-1.7B-Instruct .gguf ফাইল নির্বাচন করুন।",
    val nativeLogTail: String = "",
    val copyProgressPercent: Int? = null,
    val smokeTestOutput: String = "",
    val smokeTestRunning: Boolean = false,
)

data class DeviceHardwareSnapshot(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val lowMemory: Boolean,
    val totalStorageBytes: Long,
    val freeStorageBytes: Long,
    val cpuAbi: String,
    val coreCount: Int,
    val socModel: String = "",
    val hardware: String = "",
    val supportedAbis: String = "",
)

data class DocumentExtractionResult(
    val status: ExtractionStatus,
    val text: String,
    val summary: String,
    val keywords: List<String>,
    val dates: List<String>,
    val entities: List<String>,
    val note: String? = null,
)

data class DuplicateGroup(
    val sha256: String,
    val sizeBytes: Long,
    val fileCount: Int,
    val totalWastedBytes: Long,
    val fileNames: List<String>,
    val fileIds: List<Long>,
    val filePaths: List<String> = emptyList(),
)

data class StorageBreakdownItem(
    val category: FileCategory,
    val count: Int,
    val bytes: Long,
)
