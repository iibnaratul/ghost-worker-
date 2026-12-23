package com.example.core.planner

import com.example.core.common.Formatters
import com.example.data.local.database.AuthorizedFolderEntity
import com.example.data.local.database.DocumentIntelligenceEntity
import com.example.data.local.database.IndexedFileEntity
import com.example.data.local.database.PendingOperationEntity
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.FileCategory
import com.example.domain.model.OperationStatus
import com.example.domain.model.OperationType
import com.example.domain.model.PermissionLevel
import java.util.Locale

data class PlannerOutcome(
    val title: String,
    val body: String,
    val toolsUsed: List<String>,
    val permissionLevel: PermissionLevel,
    val proposedOperations: List<PendingOperationEntity> = emptyList(),
)

/**
 * Deterministic structured tool planner converting natural-language commands into
 * explicit tool invocations and Guardian-validated PendingOperation proposals.
 * Never generates arbitrary shell commands or mutates files directly.
 */
class AgentPlanner {

    fun planCommand(
        rawCommand: String,
        folders: List<AuthorizedFolderEntity>,
        files: List<IndexedFileEntity>,
        documents: List<DocumentIntelligenceEntity>,
        duplicates: List<DuplicateGroup>,
    ): PlannerOutcome {
        val cmd = rawCommand.trim()
        val lower = cmd.lowercase(Locale.US)

        return when {
            lower.contains("duplicate") -> handleDuplicates(cmd, duplicates, files)
            lower.contains("largest") || lower.contains("biggest") || lower.contains("report") -> handleLargestReport(cmd, folders, files)
            lower.contains("summarize") && lower.contains("pdf") -> handleSummarizePdfs(cmd, files, documents)
            lower.contains("folder structure") || lower.contains("new project") || lower.contains("scaffold") -> handleProjectStructure(cmd, folders)
            lower.contains("organize") || lower.contains("clean") || lower.contains("sort") || lower.contains("rename") -> handleOrganizeProposals(cmd, folders, files)
            lower.contains("containing") || lower.contains("search") || lower.contains("find") || lower.contains("related to") -> handleSearch(cmd, files, documents)
            lower.contains("status") || lower.contains("health") || lower.contains("memory") -> handleStatusSummary(folders, files, documents, duplicates)
            else -> handleFallbackPlan(cmd, files, documents)
        }
    }

    private fun handleDuplicates(
        cmd: String,
        duplicates: List<DuplicateGroup>,
        files: List<IndexedFileEntity>,
    ): PlannerOutcome {
        val imagesOnly = cmd.contains("image", ignoreCase = true) || cmd.contains("photo", ignoreCase = true)
        val filtered = if (imagesOnly) {
            val imageIds = files.filter { it.category == FileCategory.IMAGE.name }.map { it.id }.toSet()
            duplicates.filter { g -> g.fileIds.any { it in imageIds } }
        } else duplicates

        if (filtered.isEmpty()) {
            return PlannerOutcome(
                title = "TOOL: dedupe_sha256",
                body = if (files.isEmpty()) {
                    "No indexed files yet. Grant a folder via SAF and tap SCAN to compute SHA-256 hashes."
                } else {
                    "Verified ${files.size} indexed files by SHA-256. Zero duplicate${if (imagesOnly) " image" else ""} clusters detected."
                },
                toolsUsed = listOf("read_index", "group_by_sha256"),
                permissionLevel = PermissionLevel.L0_READ,
            )
        }

        val mirrorIds = com.example.core.storage.SafPathMatcher.findOverlappingMirrorIds(files)
        val totalWaste = filtered.sumOf { it.totalWastedBytes }
        val ops = mutableListOf<PendingOperationEntity>()
        val sb = StringBuilder()
        sb.appendLine("Found ${filtered.size} true duplicate cluster(s), reclaimable: ${Formatters.bytes(totalWaste)}.")
        filtered.take(6).forEachIndexed { idx, g ->
            sb.appendLine("${idx + 1}. [${g.fileCount}x · ${Formatters.bytes(g.sizeBytes)}] ${g.fileNames.joinToString(" | ")} (hash ${Formatters.shortHash(g.sha256)})")
            // Propose L4 delete ONLY for distinct redundant physical copies, never overlapping-root mirrors!
            g.fileIds.drop(1).take(1).forEach { dupId ->
                val f = files.find { it.id == dupId }
                if (f != null && f.id !in mirrorIds) {
                    ops.add(
                        PendingOperationEntity(
                            operationType = OperationType.DELETE.name,
                            permissionLevel = PermissionLevel.L4_RESTRICTED.name,
                            status = OperationStatus.PENDING.name,
                            title = "Remove duplicate: ${f.name}",
                            rationale = "Matches SHA-256 ${Formatters.shortHash(f.sha256)} of '${g.fileNames.first()}' (${f.relativePath}). Reclaims ${Formatters.bytes(f.sizeBytes)}.",
                            targetFileId = f.id,
                            targetUri = f.documentUri,
                            targetName = f.name,
                            expectedModifiedAt = f.lastModified,
                            expectedSizeBytes = f.sizeBytes,
                            sourceCommand = cmd,
                        )
                    )
                }
            }
        }
        if (mirrorIds.isNotEmpty()) {
            sb.appendLine("\nNote: Overlapping-root entries excluded (${mirrorIds.size} mirror rows) — no delete proposed for them.")
        }
        if (ops.isNotEmpty()) {
            sb.append("\nQueued ${ops.size} L4 RESTRICTED delete proposal(s) for explicit double-confirmation in APPROVALS.")
        }
        return PlannerOutcome(
            title = "PLAN: DUPLICATE AUDIT",
            body = sb.toString().trim(),
            toolsUsed = listOf("read_index", "group_by_sha256", "propose_l4_cleanup"),
            permissionLevel = if (ops.isNotEmpty()) PermissionLevel.L4_RESTRICTED else PermissionLevel.L0_READ,
            proposedOperations = ops,
        )
    }

    private fun handleLargestReport(
        cmd: String,
        folders: List<AuthorizedFolderEntity>,
        files: List<IndexedFileEntity>,
    ): PlannerOutcome {
        if (files.isEmpty()) {
            return PlannerOutcome(
                title = "TOOL: storage_report",
                body = "No indexed files available to generate a size report. Authorize a folder and scan first.",
                toolsUsed = listOf("read_index"),
                permissionLevel = PermissionLevel.L0_READ,
            )
        }
        val top = files.sortedByDescending { it.sizeBytes }.take(15)
        val total = files.sumOf { it.sizeBytes }
        val reportText = buildString {
            appendLine("# GHOST//WORKER Storage Report")
            appendLine("Generated: ${Formatters.dateTime(System.currentTimeMillis())}")
            appendLine("Indexed files: ${files.size} (${Formatters.bytes(total)})")
            appendLine()
            top.forEachIndexed { i, f ->
                appendLine("${i + 1}. ${f.name} — ${Formatters.bytes(f.sizeBytes)} [${f.category}] ${f.relativePath}")
            }
        }
        val ops = mutableListOf<PendingOperationEntity>()
        val targetFolder = folders.firstOrNull()
        if (targetFolder != null) {
            ops.add(
                PendingOperationEntity(
                    operationType = OperationType.WRITE_REPORT.name,
                    permissionLevel = PermissionLevel.L3_EXEC.name,
                    status = OperationStatus.PENDING.name,
                    title = "Save report: ghost_largest_files.md",
                    rationale = "Persist largest-files report to '${targetFolder.displayName}' without overwriting existing files.",
                    secondaryTargetUri = targetFolder.treeUri,
                    targetName = "ghost_largest_files.md",
                    proposedValue = reportText,
                    sourceCommand = cmd,
                )
            )
        }
        return PlannerOutcome(
            title = "PLAN: LARGEST FILES REPORT",
            body = reportText.trim() + if (ops.isNotEmpty()) "\n\nQueued L3 WRITE_REPORT operation for approval." else "",
            toolsUsed = listOf("read_index", "rank_by_size", "propose_write_report"),
            permissionLevel = if (ops.isNotEmpty()) PermissionLevel.L2_PROPOSE else PermissionLevel.L0_READ,
            proposedOperations = ops,
        )
    }

    private fun handleSummarizePdfs(
        cmd: String,
        files: List<IndexedFileEntity>,
        documents: List<DocumentIntelligenceEntity>,
    ): PlannerOutcome {
        val pdfs = files.filter { it.extension.equals("pdf", ignoreCase = true) }
        if (pdfs.isEmpty()) {
            return PlannerOutcome(
                title = "TOOL: pdf_batch_summary",
                body = "No PDF files found in indexed folders. Grant a folder containing PDFs and run SCAN.",
                toolsUsed = listOf("read_index", "filter_ext:pdf"),
                permissionLevel = PermissionLevel.L0_READ,
            )
        }
        val docMap = documents.associateBy { it.fileId }
        val sb = StringBuilder("Found ${pdfs.size} PDF(s):\n")
        pdfs.take(10).forEachIndexed { idx, f ->
            val doc = docMap[f.id]
            if (doc != null) {
                sb.appendLine("${idx + 1}. ${f.name} [${doc.extractionStatus}] — ${doc.summary.take(140)}")
            } else {
                sb.appendLine("${idx + 1}. ${f.name} [NOT EXTRACTED] — Open in FILES/DOC viewer to run local extraction.")
            }
        }
        return PlannerOutcome(
            title = "TOOL: PDF INTELLIGENCE SCAN",
            body = sb.toString().trim(),
            toolsUsed = listOf("read_index", "filter_ext:pdf", "read_doc_memory"),
            permissionLevel = PermissionLevel.L1_ANALYZE,
        )
    }

    private fun handleProjectStructure(
        cmd: String,
        folders: List<AuthorizedFolderEntity>,
    ): PlannerOutcome {
        val targetFolder = folders.firstOrNull()
        val projectRoot = Regex("for\\s+(?:my\\s+|a\\s+)?([a-zA-Z0-9_\\- ]{2,24})", RegexOption.IGNORE_CASE)
            .find(cmd)?.groupValues?.get(1)?.trim()
            ?.replace(Regex("\\s+"), "_")
            ?: "NewProject"
        val structure = listOf("01_Docs", "02_Assets", "03_Notes", "04_Exports", "05_Archive")
        val ops = if (targetFolder != null) {
            structure.map { sub ->
                PendingOperationEntity(
                    operationType = OperationType.CREATE_FOLDER.name,
                    permissionLevel = PermissionLevel.L3_EXEC.name,
                    status = OperationStatus.PENDING.name,
                    title = "Create folder: ${projectRoot}_$sub",
                    rationale = "Prepare project structure inside authorized folder '${targetFolder.displayName}'.",
                    secondaryTargetUri = targetFolder.treeUri,
                    targetName = "${projectRoot}_$sub",
                    proposedValue = "${projectRoot}_$sub",
                    sourceCommand = cmd,
                )
            }
        } else emptyList()

        val body = buildString {
            appendLine("Proposed deterministic project layout for '$projectRoot':")
            structure.forEach { appendLine("  └── ${projectRoot}_$it/") }
            if (targetFolder == null) {
                append("\nAuthorize a target folder via SAF first to queue folder creation.")
            } else {
                append("\nQueued ${ops.size} L3 CREATE_FOLDER approval item(s) targeting '${targetFolder.displayName}'.")
            }
        }
        return PlannerOutcome(
            title = "PLAN: PROJECT SCAFFOLD",
            body = body.trim(),
            toolsUsed = listOf("parse_intent:scaffold", "propose_mkdir"),
            permissionLevel = PermissionLevel.L2_PROPOSE,
            proposedOperations = ops,
        )
    }

    private fun handleOrganizeProposals(
        cmd: String,
        folders: List<AuthorizedFolderEntity>,
        files: List<IndexedFileEntity>,
    ): PlannerOutcome {
        if (files.isEmpty()) {
            return PlannerOutcome(
                title = "TOOL: organize_plan",
                body = "No indexed files found yet. Authorize Downloads or another folder via SAF and scan first.",
                toolsUsed = listOf("read_index"),
                permissionLevel = PermissionLevel.L0_READ,
            )
        }
        val renameCandidates = files.filter { !it.suggestedName.isNullOrBlank() }.take(8)
        val categories = files.groupBy { it.category }.mapValues { it.value.size }
        val ops = renameCandidates.map { f ->
            PendingOperationEntity(
                operationType = OperationType.RENAME.name,
                permissionLevel = PermissionLevel.L3_EXEC.name,
                status = OperationStatus.PENDING.name,
                title = "Rename: ${f.name}",
                rationale = "Standardize filename for ${f.category} indexing → '${f.suggestedName}'. Zero overwrite.",
                targetFileId = f.id,
                targetUri = f.documentUri,
                targetName = f.name,
                expectedModifiedAt = f.lastModified,
                expectedSizeBytes = f.sizeBytes,
                proposedValue = f.suggestedName,
                sourceCommand = cmd,
            )
        }
        val sb = StringBuilder()
        sb.appendLine("Category breakdown across ${files.size} files:")
        categories.entries.sortedByDescending { it.value }.forEach { (cat, count) ->
            sb.appendLine("  • $cat: $count file(s)")
        }
        if (ops.isNotEmpty()) {
            sb.append("\nProposed ${ops.size} safe rename(s) into APPROVALS (Level 3). No files were changed yet.")
        } else {
            sb.append("\nAll indexed filenames already follow clean naming conventions.")
        }
        return PlannerOutcome(
            title = "PLAN: ORGANIZE WORKSPACE",
            body = sb.toString().trim(),
            toolsUsed = listOf("read_index", "categorize_mime", "propose_rename"),
            permissionLevel = if (ops.isNotEmpty()) PermissionLevel.L2_PROPOSE else PermissionLevel.L0_READ,
            proposedOperations = ops,
        )
    }

    private fun handleSearch(
        cmd: String,
        files: List<IndexedFileEntity>,
        documents: List<DocumentIntelligenceEntity>,
    ): PlannerOutcome {
        val keyword = extractSearchTerm(cmd)
        if (keyword.isBlank()) {
            return PlannerOutcome(
                title = "TOOL: semantic_filter",
                body = "Could not extract search term. Try: \"Find documents containing cybersecurity\"",
                toolsUsed = listOf("parse_intent:search"),
                permissionLevel = PermissionLevel.L0_READ,
            )
        }
        val fileHits = files.filter {
            it.name.contains(keyword, ignoreCase = true) ||
                it.relativePath.contains(keyword, ignoreCase = true) ||
                it.category.contains(keyword, ignoreCase = true)
        }
        val docHits = documents.filter {
            it.extractedText.contains(keyword, ignoreCase = true) ||
                it.summary.contains(keyword, ignoreCase = true) ||
                it.keywordsCsv.contains(keyword, ignoreCase = true)
        }

        val sb = StringBuilder("Local search results for \"$keyword\":\n")
        sb.appendLine("Filename matches: ${fileHits.size}")
        fileHits.take(6).forEach { sb.appendLine("  [FILE] ${it.name} (${Formatters.bytes(it.sizeBytes)})") }
        sb.appendLine("Document content matches: ${docHits.size}")
        docHits.take(6).forEach { sb.appendLine("  [DOC] ${it.fileName}: ${it.summary.take(100)}") }
        if (fileHits.isEmpty() && docHits.isEmpty()) {
            sb.append("\nNo matches in local Room index. Extract more documents or scan additional folders.")
        }
        return PlannerOutcome(
            title = "TOOL: LOCAL INDEX SEARCH",
            body = sb.toString().trim(),
            toolsUsed = listOf("parse_intent:search", "query_files_room", "query_docs_room"),
            permissionLevel = PermissionLevel.L0_READ,
        )
    }

    private fun handleStatusSummary(
        folders: List<AuthorizedFolderEntity>,
        files: List<IndexedFileEntity>,
        documents: List<DocumentIntelligenceEntity>,
        duplicates: List<DuplicateGroup>,
    ): PlannerOutcome {
        val totalSize = files.sumOf { it.sizeBytes }
        return PlannerOutcome(
            title = "SYSTEM STATUS SNAPSHOT",
            body = buildString {
                appendLine("Authorized SAF folders: ${folders.size}")
                appendLine("Indexed files: ${files.size} (${Formatters.bytes(totalSize)})")
                appendLine("Extracted documents: ${documents.size}")
                appendLine("Duplicate clusters: ${duplicates.size}")
                append("Network mode: STRICTLY OFFLINE (zero INTERNET permission)")
            },
            toolsUsed = listOf("read_telemetry", "read_index"),
            permissionLevel = PermissionLevel.L0_READ,
        )
    }

    fun supportedCommandsHelp(language: String = "en"): PlannerOutcome {
        val body = when (language) {
            "bn" -> """
                সহায়ক কমান্ডসমূহ:
                • টর্চ চালু / বন্ধ করো · অ্যালার্ম ৭:৩০ am · অ্যাপ খোলো
                • ব্যাটারি / স্টোরেজ / ডেইলি ব্রিফ / হেলথ চেক
                • মনে রাখো <তথ্য> · আমার নাম কী · আমার সম্পর্কে কী জানো
                • find duplicate images · organize downloads · summarize every PDF · report of largest files · find documents containing <word>
                • সাধারণ চ্যাট: হাই, কেমন আছো, প্রশ্ন বা ব্যাখ্যা — সরাসরি লোকাল LLM উত্তর দেবে।
            """.trimIndent()
            "banglish" -> """
                Supported commands:
                • Device: torch on/off · open <app> · set alarm 7:30 am · battery koto · storage koto · daily brief
                • Memory: remember that <fact> · amar nam <Name> · amar nam ki · what do you know about me
                • Files: find duplicate images · organize downloads · summarize every PDF · report of largest files · find documents containing <word>
                • Chat: hi, ki khobor, general question — directly streams from local GGUF model.
            """.trimIndent()
            else -> """
                Supported commands:
                • Device: torch on/off · open <app> · set alarm 7:30 am · remind me <text> · battery status · storage report · daily brief · health check
                • Memory: remember that <fact> · my name is <Name> · what is my name · what do you know about me
                • Files: find duplicate images · organize downloads · summarize every PDF · create a report of largest files · find documents containing <word> · prepare a folder structure for <project>
                • Sandbox: sh ls · term pwd · env
                • Chat: greet or ask any general question — streams directly from local GGUF.
            """.trimIndent()
        }
        return PlannerOutcome(
            title = "HELP // SUPPORTED COMMANDS",
            body = body,
            toolsUsed = emptyList(),
            permissionLevel = PermissionLevel.L0_READ,
        )
    }

    private fun handleFallbackPlan(
        cmd: String,
        files: List<IndexedFileEntity>,
        documents: List<DocumentIntelligenceEntity>,
    ): PlannerOutcome {
        return PlannerOutcome(
            title = "CLARIFY INTENT",
            body = "I didn't match a specific file tool for \"${cmd.take(60)}\". Did you want me to search indexed files, run a file report, or just chat?",
            toolsUsed = emptyList(),
            permissionLevel = PermissionLevel.L0_READ,
        )
    }

    private fun extractSearchTerm(cmd: String): String {
        val patterns = listOf(
            Regex("containing\\s+(?:the\\s+word\\s+)?[\"']?([a-zA-Z0-9_\\- ]{2,32})", RegexOption.IGNORE_CASE),
            Regex("related\\s+to\\s+(?:my\\s+)?[\"']?([a-zA-Z0-9_\\- ]{2,32})", RegexOption.IGNORE_CASE),
            Regex("find\\s+(?:files\\s+|documents\\s+)?[\"']?([a-zA-Z0-9_\\-]{2,32})", RegexOption.IGNORE_CASE),
            Regex("search\\s+(?:for\\s+)?[\"']?([a-zA-Z0-9_\\- ]{2,32})", RegexOption.IGNORE_CASE),
        )
        for (p in patterns) {
            val match = p.find(cmd)?.groupValues?.get(1)?.trim()
            if (!match.isNullOrBlank()) {
                return match.removeSuffix("folder").removeSuffix("project").trim()
            }
        }
        return ""
    }
}
