package com.example.domain.model

import com.example.data.local.database.CommandMessageEntity

/**
 * Anti-hallucination truth label attached to every substantive Jarvis response.
 * "I don't know" is always preferred over guessing or fabricating facts.
 */
enum class TruthLabel(val code: String, val description: String) {
    VERIFIED("VERIFIED", "Checked via deterministic tool, file, or device API"),
    MEMORY("MEMORY", "Recalled from local owner-confirmed memory"),
    INFERENCE("INFERENCE", "Reasoned from available context; not directly measured"),
    GUESS("GUESS", "Low-confidence estimate; verify before relying on it"),
    DONT_KNOW("DON'T KNOW", "Insufficient verified data to answer accurately"),
}

enum class JarvisMemoryCategory(val label: String) {
    FACT("FACT"),
    PREFERENCE("PREF"),
    PROJECT("PROJECT"),
    PERSON("PERSON"),
    DIARY("DIARY"),
    LESSON("LESSON"),
}

data class JarvisToolSpec(
    val name: String,
    val description: String,
    val permissionLevel: PermissionLevel,
    val requiresApproval: Boolean,
    val schemaHint: String,
)

/**
 * Canonical allow-listed tool registry. Every tool declares its Guardian level
 * and whether owner approval is required before execution.
 */
object JarvisToolRegistry {
    val tools: List<JarvisToolSpec> = listOf(
        JarvisToolSpec("device_status", "Read battery %, charging, temp, RAM, and model status", PermissionLevel.L0_READ, false, "{\"tool\":\"device_status\"}"),
        JarvisToolSpec("storage_report", "Report free/used storage and largest indexed files", PermissionLevel.L0_READ, false, "{\"tool\":\"storage_report\"}"),
        JarvisToolSpec("duplicate_report", "Find SHA-256 duplicate clusters in indexed storage", PermissionLevel.L1_ANALYZE, false, "{\"tool\":\"duplicate_report\",\"query\":\"images|all\"}"),
        JarvisToolSpec("search_files", "Search indexed files and extracted document text", PermissionLevel.L0_READ, false, "{\"tool\":\"search_files\",\"query\":\"keyword\"}"),
        JarvisToolSpec("summarize_document", "Summarize indexed PDFs/documents locally", PermissionLevel.L1_ANALYZE, false, "{\"tool\":\"summarize_document\",\"query\":\"filename\"}"),
        JarvisToolSpec("recall_memory", "Recall owner-confirmed memories with source and date", PermissionLevel.L0_READ, false, "{\"tool\":\"recall_memory\",\"query\":\"topic\"}"),
        JarvisToolSpec("create_note", "Save a local memory note or confirmed preference", PermissionLevel.L2_PROPOSE, false, "{\"tool\":\"create_note\",\"query\":\"title|content\"}"),
        JarvisToolSpec("torch", "Toggle device flashlight via CameraManager", PermissionLevel.L3_EXEC, false, "{\"tool\":\"torch\",\"query\":\"on|off\"}"),
        JarvisToolSpec("open_app", "Launch an installed app by name", PermissionLevel.L3_EXEC, false, "{\"tool\":\"open_app\",\"query\":\"app name\"}"),
        JarvisToolSpec("set_alarm", "Open system Clock alarm intent with requested hour/minute", PermissionLevel.L3_EXEC, false, "{\"tool\":\"set_alarm\",\"query\":\"HH:MM\"}"),
        JarvisToolSpec("set_reminder", "Save a local reminder shown in Daily Brief", PermissionLevel.L2_PROPOSE, false, "{\"tool\":\"set_reminder\",\"query\":\"text\"}"),
        JarvisToolSpec("propose_workflow", "Queue a file workflow or folder scaffold for approval", PermissionLevel.L3_EXEC, true, "{\"tool\":\"propose_workflow\",\"project\":\"name\"}"),
        JarvisToolSpec("terminal_command", "Run allow-listed sandbox command or queue dangerous command", PermissionLevel.L3_EXEC, true, "{\"tool\":\"terminal_command\",\"query\":\"command\"}"),
        JarvisToolSpec("propose_skill_edit", "Draft a versioned Lane A skill edit with diff and sandbox test", PermissionLevel.L2_PROPOSE, true, "{\"tool\":\"propose_skill_edit\",\"query\":\"slug\"}"),
        JarvisToolSpec("health_check", "Inspect app, RAM, battery, error log, and backup health", PermissionLevel.L0_READ, false, "{\"tool\":\"health_check\"}"),
    )

    val toolNames: Set<String> = tools.map { it.name }.toSet()

    fun find(name: String): JarvisToolSpec? = tools.firstOrNull { it.name == name }
}

data class TruthCheckResult(
    val label: TruthLabel,
    val body: String,
    val sourceCitation: String,
    val downgraded: Boolean = false,
)

/**
 * Anti-hallucination self-check engine.
 * - Prefers VERIFIED output copied directly from deterministic tools.
 * - Downgrades ungrounded LLM claims lacking source evidence.
 */
object TruthEngine {
    private val numberRegex = Regex("\\b\\d+(?:[.,]\\d+)?\\b")

    fun verifyResponse(
        proposedText: String,
        toolOutput: String?,
        sourceCitation: String,
        isFromMemory: Boolean = false,
        isLlmGenerated: Boolean = false,
    ): TruthCheckResult {
        val trimmed = proposedText.trim()
        if (trimmed.isBlank()) {
            return TruthCheckResult(
                label = TruthLabel.DONT_KNOW,
                body = "I don't have enough verified information to answer that yet.",
                sourceCitation = "no source",
                downgraded = true,
            )
        }
        val lower = trimmed.lowercase()
        if (lower.contains("i don't know") || lower.contains("do not know") || lower.contains("cannot verify") || lower.contains("জানি না")) {
            return TruthCheckResult(TruthLabel.DONT_KNOW, trimmed, sourceCitation.ifBlank { "self-check" })
        }
        if (isFromMemory) {
            return TruthCheckResult(
                label = TruthLabel.MEMORY,
                body = trimmed,
                sourceCitation = sourceCitation.ifBlank { "Room jarvis_memories" },
            )
        }
        if (!isLlmGenerated && !toolOutput.isNullOrBlank()) {
            return TruthCheckResult(
                label = TruthLabel.VERIFIED,
                body = trimmed,
                sourceCitation = sourceCitation.ifBlank { "deterministic tool" },
            )
        }
        if (isLlmGenerated) {
            if (toolOutput.isNullOrBlank()) {
                return TruthCheckResult(
                    label = TruthLabel.INFERENCE,
                    body = trimmed,
                    sourceCitation = sourceCitation.ifBlank { "local LLM (no tool source)" },
                    downgraded = true,
                )
            }
            val toolNumbers = numberRegex.findAll(toolOutput).map { it.value }.toSet()
            val claimNumbers = numberRegex.findAll(trimmed).map { it.value }.toSet()
            val ungroundedNumbers = claimNumbers.filter { it !in toolNumbers }
            return if (ungroundedNumbers.isEmpty()) {
                TruthCheckResult(
                    label = TruthLabel.VERIFIED,
                    body = trimmed,
                    sourceCitation = sourceCitation.ifBlank { "tool output verified" },
                )
            } else {
                TruthCheckResult(
                    label = TruthLabel.INFERENCE,
                    body = "$trimmed\n\n[Truth check: unverified numeric token(s) ${ungroundedNumbers.take(4).joinToString(", ")} not found in tool output; downgraded to INFERENCE.]",
                    sourceCitation = sourceCitation.ifBlank { "partial tool match" },
                    downgraded = true,
                )
            }
        }
        return TruthCheckResult(TruthLabel.DONT_KNOW, trimmed, "unverified")
    }
}

data class CuriosityQuestion(
    val memoryKey: String,
    val category: JarvisMemoryCategory,
    val promptEn: String,
    val promptBn: String,
    val quickOptions: List<String> = emptyList(),
)

data class DailyBrief(
    val greeting: String,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val batteryTempC: Float,
    val freeStorageBytes: Long,
    val totalStorageBytes: Long,
    val pendingApprovals: Int,
    val remindersToday: List<String>,
    val observation: String,
    val generatedAt: Long,
)

data class BatterySnapshot(
    val percent: Int = -1,
    val isCharging: Boolean = false,
    val temperatureC: Float = 0f,
    val voltageMv: Int = 0,
)

data class VoiceCapabilityStatus(
    val onDeviceSttAvailable: Boolean,
    val sttLabel: String,
    val ttsReady: Boolean,
    val ttsBanglaAvailable: Boolean,
    val ttsLabel: String,
    val wakeWordSupported: Boolean = false,
    val wakeWordNote: String = "Experimental wake word is OFF (not bundled; continuous listening drains battery).",
    val dndNote: String = "",
    val sttLabelShort: String = "",
    val banglaVoiceNotice: String = "",
)

data class HealthSnapshot(
    val appVersionName: String,
    val appVersionCode: Int,
    val modelStatusLabel: String,
    val nativeLibLoaded: Boolean,
    val availableRamBytes: Long,
    val totalRamBytes: Long,
    val freeStorageBytes: Long,
    val totalStorageBytes: Long,
    val battery: BatterySnapshot,
    val errorLogCount: Int,
    val warningLogCount: Int,
    val memoryItemCount: Int,
    val skillCount: Int,
    val pendingProposalCount: Int,
    val sandboxBytes: Long,
    val lastBackupAt: Long?,
    val lastReflectionAt: Long?,
    val maintenanceProposals: List<String>,
)

data class JarvisSandboxEntry(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
)

data class JarvisSkillTestResult(
    val passed: Boolean,
    val total: Int,
    val passedCount: Int,
    val details: String,
)

data class CommandRouterOutcome(
    val handled: Boolean,
    val toolName: String,
    val title: String,
    val body: String,
    val truthLabel: TruthLabel,
    val engineLabel: String,
    val sourceCitation: String,
    val permissionLevel: PermissionLevel,
    val pendingOpsCount: Int = 0,
    val followUpMessage: CommandMessageEntity? = null,
)
