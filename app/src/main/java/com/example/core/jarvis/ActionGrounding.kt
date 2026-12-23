package com.example.core.jarvis

import com.example.domain.model.FileCategory
import java.util.Locale

enum class PendingActionIntent {
    NONE,
    ORGANIZE_FOLDER,
}

/**
 * Multi-turn slot state so "organise my file" -> "download folder" -> "separate all music"
 * resolves as ONE grounded tool workflow instead of three disconnected chats.
 */
data class ActionTaskState(
    val intent: PendingActionIntent = PendingActionIntent.NONE,
    val folderHint: String? = null,
    val targetCategory: FileCategory? = null,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val isActive: Boolean get() = intent != PendingActionIntent.NONE
}

data class ActionPlanSlotOutcome(
    val handled: Boolean,
    val nextState: ActionTaskState = ActionTaskState(),
    val followUpPrompt: String? = null,
    val executeOrganizeFolder: String? = null,
    val executeOrganizeCategory: FileCategory? = null,
    val language: String = "en",
)

data class ActionClaimGuardResult(
    val flagged: Boolean,
    val safeBody: String,
    val matchedPhrase: String? = null,
)

/**
 * Action-grounding engine ("no receipt, no claim"):
 * 1. Detects file-organization / move / separate intents and carries slots across turns.
 * 2. Post-generation guard blocks LLM replies that claim or promise file/device actions
 *    when no tool executed and no receipt exists in that turn.
 */
object ActionGrounding {

    private const val TASK_TTL_MS = 5 * 60 * 1000L

    private val cancelWords = setOf("cancel", "stop", "nevermind", "never mind", "bad dao", "বাতিল", "থামো")

    private val organizeVerbs = listOf(
        "organize", "organise", "separate", "seperate", "sort", "move", "group", "arrange",
        "put all", "clean up", "guchao", "alada", "sorao", "সরাও", "আলাদা", "গোছাও", "সাজাও",
    )

    private val folderHints = mapOf(
        "snaptube audio" to "snaptube/snaptube audio",
        "snaptube" to "snaptube",
        "downloads" to "Downloads",
        "download" to "Downloads",
        "ডাউনলোড" to "Downloads",
        "documents" to "Documents",
        "document" to "Documents",
        "docs" to "Documents",
        "pictures" to "Pictures",
        "dcim" to "DCIM",
        "music" to "Music",
    )

    private val categoryHints = listOf(
        FileCategory.AUDIO to listOf("music", "song", "songs", "audio", "mp3", "m4a", "flac", "wav", "ogg", "গান", "অডিও", "মিউজিক"),
        FileCategory.IMAGE to listOf("image", "images", "photo", "photos", "pic", "pics", "ছবি", "ইমেজ"),
        FileCategory.VIDEO to listOf("video", "videos", "movie", "movies", "ভিডিও"),
        FileCategory.PDF to listOf("pdf", "pdfs"),
        FileCategory.DOCUMENT to listOf("doc", "docs", "document", "documents", "ডকুমেন্ট"),
        FileCategory.ARCHIVE to listOf("zip", "rar", "7z", "archive", "archives"),
    )

    private val forbiddenClaimPatterns = listOf(
        Regex("\\b(?:i have|i've|we have|we've)\\s+(?:moved|organized|organised|separated|sorted|deleted|renamed|created|turned on|turned off|sent|opened|set|started organizing|started organising)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:will be|has been|have been|are now|is now)\\s+(?:moved|organized|organised|separated|sorted|deleted|renamed|placed into|transferred|copied|completed shortly|processed shortly)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bi\\s+(?:will|'ll)\\s+(?:proceed|go to|move|separate|organize|organise|sort|delete|rename|put|notify|inform|alert|let you know|create the|start organizing|start organising|handle)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:i'm|i am|we're|we are)\\s+(?:currently|now|about to)\\s+(?:organizing|organising|moving|sorting|separating|scanning|creating|deleting|renaming|processing|handling)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:let's|lets)\\s+(?:get started|start|begin)\\s+(?:with\\s+)?(?:organizing|organising|moving|sorting|separating)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:proceeding with|ensuring all|this process will be completed|once (?:the )?organization is complete|once (?:it's|it is) done,? i'll notify)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:successfully|already)\\s+(?:moved|organized|organised|separated|deleted|renamed|sorted)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bi\\s+(?:moved|deleted|renamed|separated|organized|organised)\\s+(?:all|your|the|\\d+)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:searched the web|search the web|browsed the internet|browse the internet|turned on your smart home|smart home lights|sent an email|created by anthropic|creators of claude)\\b", RegexOption.IGNORE_CASE),
        Regex("(?:সরিয়ে ফেলেছি|আলাদা করে দিয়েছি|গুছিয়ে দিয়েছি|মুছে ফেলেছি|আমি এখন গুছাচ্ছি|কাজ শেষ হলে জানাব|move kore diyechi|separate kore diyechi)", RegexOption.IGNORE_CASE),
    )

    fun evaluateTurn(
        rawInput: String,
        currentState: ActionTaskState,
        nowMs: Long = System.currentTimeMillis(),
        authorizedFolderNames: List<String> = emptyList(),
    ): ActionPlanSlotOutcome {
        val text = rawInput.trim()
        if (text.isBlank()) return ActionPlanSlotOutcome(handled = false)
        val lower = text.lowercase(Locale.US)
        val lang = DeterministicRouter.detectLanguage(text)

        // Expire stale pending slot state
        val activeState = if (currentState.isActive && (nowMs - currentState.updatedAt) <= TASK_TTL_MS) {
            currentState
        } else {
            ActionTaskState()
        }

        if (activeState.isActive && lower in cancelWords) {
            val msg = when (lang) {
                "bn" -> "ঠিক আছে, ফাইল সাজানোর কাজ বাতিল করা হলো। কোনো ফাইল পরিবর্তন হয়নি।"
                "banglish" -> "Thik ache, file organize plan cancel kora holo. Kono file change hoyni."
                else -> "Cancelled the organize plan. No files were touched."
            }
            return ActionPlanSlotOutcome(
                handled = true,
                nextState = ActionTaskState(),
                followUpPrompt = msg,
                language = lang,
            )
        }

        // Never hijack HELP, CAPABILITY, MEMORY/identity, or high-confidence DETERMINISTIC routes!
        val chatPeek = ChatRouter.classify(text)
        if (chatPeek.type in setOf(ChatRouteType.HELP, ChatRouteType.CAPABILITY, ChatRouteType.MEMORY)) {
            return ActionPlanSlotOutcome(handled = false, nextState = activeState, language = lang)
        }
        if (chatPeek.type == ChatRouteType.DETERMINISTIC && chatPeek.deterministicRoute != null) {
            return ActionPlanSlotOutcome(handled = false, nextState = activeState, language = lang)
        }

        val hasOrganizeVerb = organizeVerbs.any { v ->
            if (v.any { it.code >= 128 }) lower.contains(v)
            else Regex("\\b${Regex.escape(v)}\\b").containsMatchIn(lower)
        }
        val detectedAuthFolder = detectAuthorizedFolderMatch(lower, authorizedFolderNames)
        val detectedFolder = detectedAuthFolder ?: detectFolderHint(lower, text)
        val detectedCategory = detectCategoryHint(lower, text)

        // Ignore "music" alone as a folder hint when user says "separate all music"
        val cleanFolder = if (detectedFolder.equals("Music", ignoreCase = true) && detectedCategory == FileCategory.AUDIO && detectedAuthFolder == null) {
            null
        } else {
            detectedFolder
        }

        val shouldActivate = hasOrganizeVerb && (
            detectedAuthFolder != null ||
                containsAny(lower, "file", "files", "folder", "download", "downloads", "snaptube", "music", "audio", "song", "photo", "image", "video", "pdf", "doc", "ফাইল", "ফোল্ডার", "ডাউনলোড", "গান", "ছবি", "ভিডিও")
                || activeState.isActive
            )

        if (!activeState.isActive && !shouldActivate) {
            return ActionPlanSlotOutcome(handled = false, nextState = ActionTaskState(), language = lang)
        }

        // Escape active slot immediately for greetings, smalltalk, identity questions, or ANY input supplying zero new slot info!
        if (activeState.isActive && !hasOrganizeVerb && cleanFolder == null && detectedCategory == null) {
            return ActionPlanSlotOutcome(handled = false, nextState = activeState, language = lang)
        }

        val mergedFolder = cleanFolder ?: activeState.folderHint
        val mergedCategory = detectedCategory ?: activeState.targetCategory

        // Both folder AND target category ready -> trigger real deterministic plan!
        if (mergedFolder != null && mergedCategory != null) {
            return ActionPlanSlotOutcome(
                handled = true,
                nextState = ActionTaskState(),
                executeOrganizeFolder = mergedFolder,
                executeOrganizeCategory = mergedCategory,
                language = lang,
            )
        }

        val updated = ActionTaskState(
            intent = PendingActionIntent.ORGANIZE_FOLDER,
            folderHint = mergedFolder,
            targetCategory = mergedCategory,
            updatedAt = nowMs,
        )

        val prompt = when {
            mergedFolder == null && mergedCategory == null -> when (lang) {
                "bn" -> "কোন ফোল্ডারটি গুছাবেন (যেমন Downloads) এবং কোন ধরনের ফাইল আলাদা করবেন (যেমন music, images, videos, PDFs)?"
                "banglish" -> "Kon folder organize korbo (jemon Downloads) ar kon dhoroner file alada korbo (music, images, videos, PDFs)?"
                else -> "I'll prepare a plan first — nothing moves without your approval. Which folder should I check (e.g., Downloads) and which file type (music, images, videos, or PDFs)?"
            }
            mergedFolder == null -> {
                val catLabel = mergedCategory?.label ?: "selected"
                when (lang) {
                    "bn" -> "$catLabel ফাইল আলাদা করার প্ল্যান বানাব। কোন ফোল্ডারটি চেক করব (যেমন Downloads)?"
                    "banglish" -> "$catLabel file alada korar plan banabo. Kon folder check korbo (jemon Downloads)?"
                    else -> "Got it — I'll prepare a plan to separate ${catLabel.lowercase(Locale.US)} files. Which folder should I check (e.g., Downloads)?"
                }
            }
            else -> when (lang) {
                "bn" -> "$mergedFolder ফোল্ডারের কোন ধরনের ফাইল আলাদা করব (যেমন music, images, videos, PDFs)?"
                "banglish" -> "$mergedFolder folder e kon dhoroner file alada korbo (jemon music, images, videos, PDFs)?"
                else -> "Got it — $mergedFolder folder. Which file type should I separate into its own subfolder (music, images, videos, or PDFs)?"
            }
        }

        return ActionPlanSlotOutcome(
            handled = true,
            nextState = updated,
            followUpPrompt = prompt,
            language = lang,
        )
    }

    /**
     * Post-generation honesty guard: blocks LLM free-chat output that claims or promises
     * a file/device action when NO tool receipt was created in the turn.
     */
    fun guardChatActionClaim(
        replyText: String,
        hasToolReceipt: Boolean,
        language: String = "en",
        activePendingAction: PendingAction? = null,
    ): ActionClaimGuardResult {
        if (hasToolReceipt || replyText.isBlank()) {
            return ActionClaimGuardResult(flagged = false, safeBody = replyText)
        }
        for (pattern in forbiddenClaimPatterns) {
            val match = pattern.find(replyText)
            if (match != null) {
                val statusHint = if (activePendingAction != null && activePendingAction.isOpen) {
                    " " + PendingActionMachine.formatStatusReply(activePendingAction)
                } else {
                    ""
                }
                val correction = when (language) {
                    "bn" -> "আমি চ্যাট থেকে কোনো ফাইল বা ডিভাইস কাজ করিনি — কোনো টুল চলেনি এবং কিছুই বদলায়নি।$statusHint"
                    "banglish" -> "Ami chat theke kono file ba device action korini — kono tool run hoyni, kichu change hoyni.$statusHint"
                    else -> "No tool ran and nothing was changed — I cannot perform or promise file/device actions in free chat.$statusHint"
                }
                return ActionClaimGuardResult(
                    flagged = true,
                    safeBody = correction.trim(),
                    matchedPhrase = match.value,
                )
            }
        }
        return ActionClaimGuardResult(flagged = false, safeBody = replyText)
    }

    private fun detectAuthorizedFolderMatch(lower: String, authorizedFolderNames: List<String>): String? {
        if (authorizedFolderNames.isEmpty()) return null
        val normInput = lower.replace(Regex("[!?.,।]+$"), "").trim()
        return authorizedFolderNames
            .filter { it.isNotBlank() && it.trim().length >= 3 }
            .sortedByDescending { it.length }
            .firstOrNull { rawName ->
                val n = rawName.trim().lowercase(Locale.US)
                normInput == n || normInput.contains(n) || (n.length >= 5 && n.contains(normInput) && normInput.length >= 4)
            }
    }

    private fun detectFolderHint(lower: String, raw: String): String? {
        for ((k, v) in folderHints) {
            if (k.any { it.code >= 128 }) {
                if (raw.contains(k)) return v
            } else if (k.contains(' ')) {
                if (lower.contains(k)) return v
            } else if (Regex("\\b${Regex.escape(k)}\\b").containsMatchIn(lower)) {
                return v
            }
        }
        return null
    }

    private fun detectCategoryHint(lower: String, raw: String): FileCategory? {
        for ((cat, words) in categoryHints) {
            if (words.any { w ->
                    if (w.any { it.code >= 128 }) raw.contains(w)
                    else Regex("\\b${Regex.escape(w)}\\b").containsMatchIn(lower)
                }
            ) {
                return cat
            }
        }
        return null
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
