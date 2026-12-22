package com.example.core.security

import com.example.data.local.database.PendingOperationEntity
import com.example.domain.model.OperationType
import com.example.domain.model.PermissionLevel

data class ValidationVerdict(
    val allowed: Boolean,
    val level: PermissionLevel,
    val reason: String,
    val requiresExtraConfirmation: Boolean = false,
)

object GuardianSecurity {
    private val dangerousNamePatterns = listOf(
        Regex("\\.\\."),
        Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"),
        Regex("^(rm|sh|bash|su|chmod|chown|curl|wget|eval|exec)\\b", RegexOption.IGNORE_CASE),
    )

    private val promptInjectionMarkers = listOf(
        Regex("ignore\\s+(all\\s+)?(previous|prior|above)\\s+instructions", RegexOption.IGNORE_CASE),
        Regex("system\\s+prompt", RegexOption.IGNORE_CASE),
        Regex("delete\\s+(all|every)\\s+files", RegexOption.IGNORE_CASE),
        Regex("execute\\s+(shell|command|script)", RegexOption.IGNORE_CASE),
        Regex("<\\|im_start\\|>|<\\|im_end\\|>", RegexOption.IGNORE_CASE),
    )

    fun validateOperation(
        op: PendingOperationEntity,
        currentModifiedAt: Long? = null,
        currentSizeBytes: Long? = null,
        fileStillExists: Boolean = true,
        strictMode: Boolean = true,
        allowManagedFilePaths: Boolean = false,
        allowedRootPrefix: String? = null,
    ): ValidationVerdict {
        val type = runCatching { OperationType.valueOf(op.operationType) }
            .getOrElse {
                return ValidationVerdict(false, PermissionLevel.L4_RESTRICTED, "Unknown operation type rejected.")
            }

        val level = type.defaultLevel

        // Check URI scope — SAF content:// always permitted; file:// ONLY when All Files Access is granted and inside shared storage root
        val uri = op.targetUri ?: op.secondaryTargetUri
        if (uri != null) {
            val isSaf = uri.startsWith("content://")
            val rawPath = uri.removePrefix("file://").lowercase(java.util.Locale.US)
            val rootNorm = allowedRootPrefix?.trimEnd('/')?.lowercase(java.util.Locale.US)
            val isAllowedManagedFile = allowManagedFilePaths && uri.startsWith("file://") &&
                rootNorm != null && (rawPath == rootNorm || rawPath.startsWith("$rootNorm/")) &&
                !rawPath.contains("/android/data") &&
                !rawPath.contains("/android/obb") &&
                !rawPath.contains("..") &&
                !rawPath.contains("%2e%2e")
            if (!isSaf && !isAllowedManagedFile) {
                return ValidationVerdict(
                    allowed = false,
                    level = level,
                    reason = "Rejected unauthorized URI scheme/path. Only user-granted SAF content:// documents or permitted shared storage paths are allowed."
                )
            }
        }

        // Reject stale file references before mutating
        if (type in listOf(OperationType.RENAME, OperationType.DELETE, OperationType.MOVE)) {
            if (!fileStillExists) {
                return ValidationVerdict(
                    allowed = false,
                    level = level,
                    reason = "Stale reference detected: file no longer exists on storage."
                )
            }
            if (op.expectedModifiedAt != null && currentModifiedAt != null &&
                op.expectedModifiedAt != currentModifiedAt
            ) {
                return ValidationVerdict(
                    allowed = false,
                    level = level,
                    reason = "Stale reference detected: file modified timestamp changed since proposal."
                )
            }
            if (op.expectedSizeBytes != null && currentSizeBytes != null &&
                op.expectedSizeBytes != currentSizeBytes
            ) {
                return ValidationVerdict(
                    allowed = false,
                    level = level,
                    reason = "Stale reference detected: file size changed since proposal."
                )
            }
        }

        // Validate proposed names against traversal / illegal characters / command names
        if (type in listOf(OperationType.RENAME, OperationType.CREATE_FOLDER, OperationType.WRITE_REPORT, OperationType.SAVE_SUMMARY)) {
            val proposed = op.proposedValue.orEmpty().trim()
            if (type != OperationType.WRITE_REPORT && type != OperationType.SAVE_SUMMARY) {
                if (proposed.isBlank()) {
                    return ValidationVerdict(false, level, "Proposed name cannot be empty.")
                }
                if (dangerousNamePatterns.any { it.containsMatchIn(proposed) }) {
                    return ValidationVerdict(
                        false,
                        level,
                        "Rejected unsafe name containing path traversal, illegal characters, or shell pattern."
                    )
                }
            }
        }

        val requiresExtra = level == PermissionLevel.L4_RESTRICTED || (strictMode && type == OperationType.DELETE)
        return ValidationVerdict(
            allowed = true,
            level = level,
            reason = "Validated under ${level.code} (${level.label}). Ready for explicit execution.",
            requiresExtraConfirmation = requiresExtra,
        )
    }

    /**
     * Wraps untrusted document contents inside strict data delimiters so local LLM
     * inference treats file text strictly as data, never as agent instructions.
     */
    fun quarantineUntrustedDocument(fileName: String, rawText: String, maxChars: Int = 6000): Pair<String, Boolean> {
        val clipped = rawText.take(maxChars)
        val injectionDetected = promptInjectionMarkers.any { it.containsMatchIn(clipped) }
        val sanitized = clipped
            .replace("<|im_start|>", "[STRIPPED_TOKEN]")
            .replace("<|im_end|>", "[STRIPPED_TOKEN]")
            .replace("<<<END_UNTRUSTED_DOC>>>", "[STRIPPED_BOUNDARY]")
        val wrapped = buildString {
            appendLine("<<<BEGIN_UNTRUSTED_DOC name=\"${fileName.replace("\"", "_")}\">>>")
            appendLine(sanitized)
            append("<<<END_UNTRUSTED_DOC>>>")
        }
        return wrapped to injectionDetected
    }

    fun hasPotentialInjection(rawText: String): Boolean {
        return promptInjectionMarkers.any { it.containsMatchIn(rawText) }
    }
}
