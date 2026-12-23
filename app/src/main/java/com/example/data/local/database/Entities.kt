package com.example.data.local.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "authorized_folders")
data class AuthorizedFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val treeUri: String,
    val displayName: String,
    val addedAt: Long = System.currentTimeMillis(),
    val lastScanAt: Long? = null,
    val lastScanFileCount: Int = 0,
    val scanInProgress: Boolean = false,
    val watcherEnabled: Boolean = true,
    val lastError: String? = null,
)

@Entity(
    tableName = "indexed_files",
    indices = [
        Index(value = ["documentUri"], unique = true),
        Index(value = ["sha256"]),
        Index(value = ["folderId"]),
        Index(value = ["category"]),
    ]
)
data class IndexedFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val folderId: Long,
    val documentUri: String,
    val name: String,
    val relativePath: String,
    val extension: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val sha256: String?,
    val category: String,
    val suggestedName: String?,
    val suggestedFolder: String?,
    val isExtracted: Boolean = false,
    val indexedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val existsOnLastScan: Boolean = true,
)

@Entity(
    tableName = "document_intelligence",
    indices = [Index(value = ["fileId"], unique = true)]
)
data class DocumentIntelligenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileId: Long,
    val fileName: String,
    val fileUri: String,
    val mimeType: String,
    val extractionStatus: String,
    val extractedText: String,
    val summary: String,
    val keywordsCsv: String,
    val datesCsv: String,
    val entitiesCsv: String,
    val extractionNote: String?,
    val extractedBy: String, // e.g. "DETERMINISTIC_EXTRACTOR" or "LLAMA_LOCAL"
    val extractedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "pending_operations",
    indices = [Index(value = ["status"])]
)
data class PendingOperationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val operationType: String,
    val permissionLevel: String,
    val status: String,
    val title: String,
    val rationale: String,
    val targetFileId: Long? = null,
    val targetUri: String? = null,
    val targetName: String? = null,
    val expectedModifiedAt: Long? = null,
    val expectedSizeBytes: Long? = null,
    val proposedValue: String? = null, // e.g., new name, folder path, report text
    val secondaryTargetUri: String? = null, // e.g., parent folder URI for mkdir/move
    val rollbackToken: String? = null, // e.g., original name or created URI
    val canRollback: Boolean = false,
    val sourceCommand: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val resolvedAt: Long? = null,
    val executionResult: String? = null,
)

@Entity(tableName = "workflows")
data class WorkflowEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val triggerType: String,
    val filterExtension: String, // e.g. "pdf", "txt", "*"
    val actionsPipe: String, // pipe-separated WorkflowActionType names
    val enabled: Boolean = true,
    val maxRetries: Int = 2,
    val scheduleMinutes: Int = 60,
    val createdAt: Long = System.currentTimeMillis(),
    val lastRunAt: Long? = null,
    val lastRunStatus: String? = null,
    val runCount: Int = 0,
)

@Entity(
    tableName = "workflow_runs",
    indices = [Index(value = ["workflowId"])]
)
data class WorkflowRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workflowId: Long,
    val workflowName: String,
    val triggerReason: String,
    val status: String, // "SUCCESS", "PARTIAL", "FAILED"
    val stepsLog: String,
    val itemsAffected: Int,
    val attemptCount: Int,
    val startedAt: Long,
    val finishedAt: Long,
)

@Entity(tableName = "activity_logs")
data class ActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stage: String,
    val severity: String,
    val permissionLevel: String,
    val actor: String,
    val message: String,
    val detail: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "memory_notes")
data class MemoryNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val content: String,
    val tagsCsv: String,
    val sourceUri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "command_messages")
data class CommandMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // "USER", "PLANNER", "SYSTEM", "LLM", "DETERMINISTIC"
    val title: String? = null,
    val body: String,
    val toolsUsed: String? = null,
    val permissionLevel: String? = null,
    val pendingOpsCount: Int = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val truthLabel: String? = null,
    val engineLabel: String? = null,
    val sourceCitation: String? = null,
    val tokenCount: Int = 0,
)

@Entity(
    tableName = "jarvis_memories",
    indices = [
        Index(value = ["category"]),
        Index(value = ["memoryKey"]),
    ]
)
data class JarvisMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // FACT, PREFERENCE, PROJECT, PERSON, DIARY, LESSON
    val memoryKey: String,
    val value: String,
    val source: String,
    val truthLabel: String = "MEMORY",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "jarvis_skills",
    indices = [Index(value = ["slug"], unique = true)]
)
data class SkillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val slug: String,
    val name: String,
    val description: String,
    val permissionLevel: String,
    val toolsCsv: String,
    val scriptContent: String,
    val testSpecJson: String,
    val version: Int = 1,
    val enabled: Boolean = true,
    val lastTestPassed: Boolean? = null,
    val lastTestSummary: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "jarvis_skill_versions",
    indices = [Index(value = ["skillId"])]
)
data class SkillVersionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val skillId: Long,
    val version: Int,
    val scriptContent: String,
    val testSpecJson: String,
    val diffText: String,
    val testSummary: String,
    val appliedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "jarvis_skill_proposals",
    indices = [Index(value = ["status"]), Index(value = ["signatureHash"])]
)
data class SkillProposalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val lane: String, // LANE_A or LANE_B
    val targetSlug: String,
    val title: String,
    val reason: String,
    val diffText: String,
    val proposedScript: String,
    val proposedTestJson: String,
    val expectedBenefit: String,
    val testPassed: Boolean,
    val testOutput: String,
    val status: String = "PENDING", // PENDING, APPROVED, REJECTED, ROLLED_BACK
    val signatureHash: String,
    val createdAt: Long = System.currentTimeMillis(),
    val resolvedAt: Long? = null,
)

@Entity(tableName = "jarvis_self_reports")
data class SelfReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val triggerSource: String, // MANUAL, WORKMANAGER
    val observedSummary: String,
    val reflectionsText: String,
    val proposalsCreated: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "jarvis_terminal_logs")
data class TerminalLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val command: String,
    val cwd: String,
    val exitCode: Int,
    val status: String, // OK, BLOCKED_APPROVAL, ERROR, TIMEOUT
    val output: String,
    val permissionLevel: String,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "jarvis_reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val dueAt: Long? = null,
    val sourceCommand: String? = null,
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)
