package com.example.core.jarvis

import java.util.Locale

enum class PendingActionState {
    NEEDS_AUTH,
    NEEDS_SCAN,
    PLAN_READY,
    AWAITING_APPROVAL,
    EXECUTING,
    DONE,
    CANCELLED,
    FAILED,
}

data class PendingPlanItem(
    val documentUri: String,
    val fileId: Long,
    val fileName: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val relativePath: String,
    val category: String, // Bangla / English / Hindi / Unknown / Music / ...
    val confidence: String, // HIGH / MEDIUM / LOW
    val reason: String,
)

data class PendingAction(
    val id: String,
    val type: String, // organize_music_by_language | organize_folder
    val targetPath: String, // e.g. Download/snaptube/snaptube audio
    val matchedFolderId: Long? = null,
    val matchedFolderUri: String? = null,
    val matchedFolderName: String? = null,
    val categories: List<String> = listOf("Bangla", "English", "Hindi", "Unknown"),
    val state: PendingActionState = PendingActionState.NEEDS_AUTH,
    val parked: Boolean = false,
    val notifyOnDone: Boolean = false,
    val totalIndexedInScope: Int = 0,
    val planItems: List<PendingPlanItem> = emptyList(),
    val receiptSummary: String = "",
    val undoOpIdsCsv: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val isOpen: Boolean
        get() = state !in setOf(PendingActionState.DONE, PendingActionState.CANCELLED, PendingActionState.FAILED)

    val label: String
        get() = when (type) {
            "organize_music_by_language" -> "organise music by language ($targetPath)"
            else -> "organise $targetPath"
        }
}

sealed interface PendingFollowUpIntent {
    data object CheckAuthorized : PendingFollowUpIntent
    data object RequestScan : PendingFollowUpIntent
    data object Advance : PendingFollowUpIntent
    data object Status : PendingFollowUpIntent
    data object NotifyWhenDone : PendingFollowUpIntent
    data object Cancel : PendingFollowUpIntent
    data object ParkForNewChat : PendingFollowUpIntent
}

/**
 * Pure-Kotlin state machine & follow-up router for multi-turn PendingAction tasks.
 * Prevents "authorized", "scan", "yes", "go", "ok", "do all work", "what about my music",
 * "when you create", "notify me" from falling through to free-chat hallucinations.
 */
object PendingActionMachine {

    private val authPhrases = setOf(
        "authorized", "authorised", "i authorized", "i authorised", "done auth", "allow korechi",
        "allowed", "permission given", "gave access", "granted", "selected", "done",
        "অনুমোদন করেছি", "দিয়েছি", "হয়েছে",
    )

    private val scanPhrases = setOf(
        "scan", "acan", "rescan", "scan now", "scan folder", "scan kor", "scan koro",
        "স্ক্যান", "স্ক্যান করো",
    )

    private val advancePhrases = setOf(
        "yes", "yep", "yeah", "go", "go ahead", "ok", "okay", "ok do it", "ok then do all work",
        "do all work", "do it", "start", "proceed", "run", "make plan", "create plan",
        "koro", "kor", "haa", "hya", "ঠিক আছে", "হ্যাঁ", "করো", "শুরু করো",
    )

    private val statusPhrases = listOf(
        "what about my music", "what about my file", "when you create", "when will you",
        "status", "progress", "update", "where are we", "are you done", "is it done",
        "how many", "ki holo", "koto dur", "হয়েছে কি", "কতদূর", "কি হলো",
    )

    private val notifyPhrases = listOf(
        "notify me", "notifying me", "notification", "let me know", "tell me when",
        "when done", "when your work done", "when work done", "janabe", "জানাবে", "নোটিফিকেশন",
    )

    private val cancelPhrases = setOf(
        "cancel", "stop", "abort", "nevermind", "never mind", "forget it", "bad dao", "বাতিল", "থামো",
    )

    private val parkPhrases = setOf(
        "new chat", "change topic", "something else", "another topic", "later", "pause",
    )

    fun detectFollowUp(rawInput: String, action: PendingAction?): PendingFollowUpIntent? {
        if (action == null || !action.isOpen) return null
        val lower = rawInput.trim().lowercase(Locale.US)
        val norm = lower.replace(Regex("[!?.,।]+$"), "").trim()
        if (norm.isBlank()) return null

        // Order matters: cancel / park / notify / status / scan / auth / advance
        if (norm in cancelPhrases || lower.startsWith("cancel ")) return PendingFollowUpIntent.Cancel
        if (norm in parkPhrases || lower.startsWith("new chat")) return PendingFollowUpIntent.ParkForNewChat

        // Never hijack identity, greeting, help, capability, memory, or deterministic commands
        val peek = ChatRouter.classify(rawInput)
        if (peek.type in setOf(ChatRouteType.HELP, ChatRouteType.CAPABILITY, ChatRouteType.MEMORY)) return null
        if (peek.type == ChatRouteType.DETERMINISTIC && peek.deterministicRoute != null) return null

        if (notifyPhrases.any { lower.contains(it) }) return PendingFollowUpIntent.NotifyWhenDone
        if (statusPhrases.any { lower.contains(it) }) return PendingFollowUpIntent.Status
        if (norm in scanPhrases || norm.startsWith("scan ") || norm.startsWith("acan")) return PendingFollowUpIntent.RequestScan
        if (norm in authPhrases || lower.contains("authorized") || lower.contains("authorised") || lower.contains("allow korechi")) {
            return PendingFollowUpIntent.CheckAuthorized
        }
        if (norm in advancePhrases ||
            (lower.startsWith("ok") && lower.contains("do")) ||
            lower.contains("do all work") ||
            lower.contains("go ahead") ||
            lower.contains("start organizing") ||
            lower.contains("proceed")
        ) {
            return PendingFollowUpIntent.Advance
        }
        return null
    }

    /**
     * Parses requests like:
     * "in download folder a folder name snaptube in snaptube a folder name snaptube audio where i gave many music bangla English Hindi organise all song by language"
     * Returns (targetSubpath, categories, isByLanguage) or null if not an organize-by-language request.
     */
    fun parseOrganizeByLanguageRequest(rawInput: String): Triple<String, List<String>, Boolean>? {
        val lower = rawInput.trim().lowercase(Locale.US)
        val asksOrganize = listOf("organise", "organize", "separate", "seperate", "sort", "group", "arrange", "alada", "guchao", "গোছাও", "আলাদা", "সাজাও")
            .any { lower.contains(it) }
        val asksMusic = listOf("music", "song", "songs", "audio", "mp3", "snaptube audio", "গান")
            .any { lower.contains(it) }
        val asksLanguage = listOf("by language", "language", "bangla", "bengali", "hindi", "english", "ভাষা")
            .any { lower.contains(it) }
        if (!asksOrganize || !(asksMusic && asksLanguage)) return null

        val path = buildString {
            when {
                lower.contains("snaptube audio") && lower.contains("snaptube") && lower.contains("download") ->
                    append("Download/snaptube/snaptube audio")
                lower.contains("snaptube audio") ->
                    append("snaptube/snaptube audio")
                lower.contains("snaptube") && lower.contains("download") ->
                    append("Download/snaptube")
                lower.contains("snaptube") ->
                    append("snaptube")
                lower.contains("download") ->
                    append("Download")
                lower.contains("music") ->
                    append("Music")
                else -> append("Download")
            }
        }
        val cats = mutableListOf<String>()
        if (lower.contains("bangla") || lower.contains("bengali") || lower.contains("বাংলা")) cats.add("Bangla")
        if (lower.contains("english")) cats.add("English")
        if (lower.contains("hindi") || lower.contains("হিন্দি")) cats.add("Hindi")
        if (cats.isEmpty()) {
            cats.addAll(listOf("Bangla", "English", "Hindi"))
        }
        if ("Unknown" !in cats) cats.add("Unknown")
        return Triple(path, cats, true)
    }

    fun formatStatusReply(action: PendingAction): String {
        return when (action.state) {
            PendingActionState.NEEDS_AUTH ->
                "Waiting for folder authorization for '${action.targetPath}'. Tap AUTHORIZE FOLDER (you can pick Download, snaptube, or SnapTube Audio directly). Zero files moved."
            PendingActionState.NEEDS_SCAN ->
                "Authorized '${action.matchedFolderName ?: action.targetPath}', waiting to scan for real audio counts. Tap SCAN NOW (0 files moved yet)."
            PendingActionState.PLAN_READY, PendingActionState.AWAITING_APPROVAL -> {
                val grouped = action.planItems.groupingBy { it.category }.eachCount()
                val breakdown = grouped.entries.joinToString(" · ") { "${it.key}: ${it.value}" }
                "Plan ready — ${action.planItems.size} song(s) ($breakdown). Waiting for your APPROVE & MOVE tap. Zero files moved yet."
            }
            PendingActionState.EXECUTING ->
                "Executing approved SAF moves for '${action.targetPath}'. Do not close the app until the receipt appears."
            PendingActionState.DONE ->
                action.receiptSummary.ifBlank { "Done — receipt recorded." }
            PendingActionState.CANCELLED ->
                "Cancelled '${action.label}'. Zero files were moved."
            PendingActionState.FAILED ->
                "Task failed: ${action.receiptSummary.ifBlank { "check Activity log" }}. Zero silent changes made."
        }
    }

    // ---- Pure-Kotlin escape-safe persistence codec (zero org.json dependency; JVM-test friendly) ----

    private fun enc(s: String): String =
        s.replace("\\", "\\\\").replace("|", "\\p").replace("\n", "\\n").replace("=", "\\e")

    private fun dec(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> sb.append('\\')
                    'p' -> sb.append('|')
                    'n' -> sb.append('\n')
                    'e' -> sb.append('=')
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(s[i])
                i++
            }
        }
        return sb.toString()
    }

    fun serialize(action: PendingAction?): String {
        if (action == null) return ""
        val sb = StringBuilder()
        fun kv(k: String, v: String) {
            sb.append(k).append('=').append(enc(v)).append('\n')
        }
        kv("id", action.id)
        kv("type", action.type)
        kv("targetPath", action.targetPath)
        kv("matchedFolderId", action.matchedFolderId?.toString().orEmpty())
        kv("matchedFolderUri", action.matchedFolderUri.orEmpty())
        kv("matchedFolderName", action.matchedFolderName.orEmpty())
        kv("categories", action.categories.joinToString(","))
        kv("state", action.state.name)
        kv("parked", action.parked.toString())
        kv("notifyOnDone", action.notifyOnDone.toString())
        kv("totalIndexedInScope", action.totalIndexedInScope.toString())
        kv("receiptSummary", action.receiptSummary)
        kv("undoOpIdsCsv", action.undoOpIdsCsv)
        kv("createdAt", action.createdAt.toString())
        kv("updatedAt", action.updatedAt.toString())
        for (item in action.planItems) {
            val row = listOf(
                enc(item.documentUri),
                item.fileId.toString(),
                enc(item.fileName),
                item.sizeBytes.toString(),
                item.lastModified.toString(),
                enc(item.relativePath),
                enc(item.category),
                enc(item.confidence),
                enc(item.reason),
            ).joinToString("|")
            sb.append("item=").append(row).append('\n')
        }
        return sb.toString()
    }

    fun deserialize(raw: String): PendingAction? {
        if (raw.isBlank()) return null
        val map = mutableMapOf<String, String>()
        val items = mutableListOf<PendingPlanItem>()
        for (line in raw.lines()) {
            val idx = line.indexOf('=')
            if (idx <= 0) continue
            val k = line.substring(0, idx)
            val v = line.substring(idx + 1)
            if (k == "item") {
                val p = v.split('|')
                if (p.size >= 9) {
                    items.add(
                        PendingPlanItem(
                            documentUri = dec(p[0]),
                            fileId = p[1].toLongOrNull() ?: 0L,
                            fileName = dec(p[2]),
                            sizeBytes = p[3].toLongOrNull() ?: 0L,
                            lastModified = p[4].toLongOrNull() ?: 0L,
                            relativePath = dec(p[5]),
                            category = dec(p[6]),
                            confidence = dec(p[7]),
                            reason = dec(p[8]),
                        )
                    )
                }
            } else {
                map[k] = dec(v)
            }
        }
        val id = map["id"] ?: return null
        return PendingAction(
            id = id,
            type = map["type"].orEmpty().ifBlank { "organize_music_by_language" },
            targetPath = map["targetPath"].orEmpty().ifBlank { "Download" },
            matchedFolderId = map["matchedFolderId"]?.toLongOrNull(),
            matchedFolderUri = map["matchedFolderUri"]?.takeIf { it.isNotBlank() },
            matchedFolderName = map["matchedFolderName"]?.takeIf { it.isNotBlank() },
            categories = map["categories"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                .ifEmpty { listOf("Bangla", "English", "Hindi", "Unknown") },
            state = runCatching { PendingActionState.valueOf(map["state"].orEmpty()) }
                .getOrDefault(PendingActionState.NEEDS_AUTH),
            parked = map["parked"].toBoolean(),
            notifyOnDone = map["notifyOnDone"].toBoolean(),
            totalIndexedInScope = map["totalIndexedInScope"]?.toIntOrNull() ?: 0,
            planItems = items,
            receiptSummary = map["receiptSummary"].orEmpty(),
            undoOpIdsCsv = map["undoOpIdsCsv"].orEmpty(),
            createdAt = map["createdAt"]?.toLongOrNull() ?: System.currentTimeMillis(),
            updatedAt = map["updatedAt"]?.toLongOrNull() ?: System.currentTimeMillis(),
        )
    }
}
