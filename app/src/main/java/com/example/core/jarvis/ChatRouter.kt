package com.example.core.jarvis

import java.util.Locale

enum class ChatRouteType(val label: String) {
    DETERMINISTIC("DETERMINISTIC"),
    MEMORY("MEMORY"),
    CHAT("CHAT"),
    CLARIFY("CLARIFY"),
    HELP("HELP"),
    CAPABILITY("CAPABILITY"),
}

data class ChatRouteDecision(
    val type: ChatRouteType,
    val language: String = "en",
    val reason: String = "",
    val deterministicRoute: DeterministicRoute? = null,
    val plannerCommand: String? = null,
    val clarifyPrompt: String? = null,
    val memorySaveKey: String? = null,
    val memorySaveValue: String? = null,
    val memorySaveCategory: String = "PREFERENCE",
)

/**
 * Confidence-ordered router for GHOST//BRAIN.
 *
 * Routing order (strict):
 * 1. Explicit HELP request ("help", "ki ki korte paro", "supported commands") -> HELP
 * 2. Explicit MEMORY command ("remember that...", "amar nam <X>", "amar nam ki", "what do you know about me") -> MEMORY
 * 3. High-confidence DETERMINISTIC device/terminal/file tool command -> DETERMINISTIC
 * 4. Greeting, smalltalk, identity, general question, opinion, explanation -> CHAT
 * 5. Ambiguous bare file/folder noun alone (e.g. "downloads", "pdf", "files") -> CLARIFY
 * 6. Everything else defaults to conversational CHAT (never a guessed search error dump).
 */
object ChatRouter {

    private val helpExact = setOf(
        "help", "/help", "commands", "supported commands", "command list",
        "what can you do", "what can you do?", "ki ki korte paro", "ki ki korte paro?",
        "tumi ki ki korte paro", "tumi ki ki korte paro?", "কী কী করতে পারো", "কী কী করতে পারো?",
        "কি কি করতে পারো", "কি কি করতে পারো?", "সাহায্য", "হেল্প",
    )

    private val greetingTokens = setOf(
        "hi", "hii", "hiii", "hello", "helo", "hey", "heyy", "yo", "sup", "hola",
        "salam", "salaam", "assalamu", "alaikum", "assalamualaikum", "adaab",
        "thanks", "thank", "ty", "thx", "dhonnobad", "bye", "goodbye", "cya",
        "হাই", "হ্যালো", "হেলো", "সালাম", "আসসালামু", "ধন্যবাদ", "বাই",
    )

    private val smalltalkPhrases = listOf(
        "good morning", "good afternoon", "good evening", "good night",
        "how are you", "who are you", "what is your name", "what's your name",
        "what are you doing", "nice to meet", "see you",
        "ki khobor", "kemon acho", "kemon achen", "valo acho", "bhalo acho",
        "tumi ke", "tomar nam ki", "tomar name ki", "apni ke", "ki koro", "ki korcho",
        "ki obostha", "sob thik", "shuvo sokal", "shuvo ratri",
        "কেমন আছো", "কেমন আছেন", "কী খবর", "কি খবর", "ভালো আছো", "তুমি কে",
        "তোমার নাম কী", "তোমার নাম কি", "কী করছো", "কি করছো", "কী করো", "শুভ সকাল", "শুভ রাত্রি",
    )

    private val bareAmbiguousNouns = mapOf(
        "download" to "Downloads",
        "downloads" to "Downloads",
        "ডাউনলোড" to "Downloads",
        "file" to "files",
        "files" to "files",
        "ফাইল" to "files",
        "folder" to "folders",
        "folders" to "folders",
        "ফোল্ডার" to "folders",
        "doc" to "documents",
        "docs" to "documents",
        "document" to "documents",
        "documents" to "documents",
        "pdf" to "PDF files",
        "pdfs" to "PDF files",
        "image" to "images",
        "images" to "images",
        "photo" to "photos",
        "photos" to "photos",
        "pic" to "photos",
        "pics" to "photos",
        "video" to "videos",
        "videos" to "videos",
        "audio" to "audio files",
        "music" to "music files",
    )

    private val nameSavePatterns = listOf(
        Regex("^(?:my name is|call me|i am|i'm)\\s+([\\p{L}][\\p{L} .'-]{1,32})[.!]?$", RegexOption.IGNORE_CASE),
        Regex("^(?:amar nam|amar name)\\s+([\\p{L}][\\p{L} .'-]{1,32})[.!]?$", RegexOption.IGNORE_CASE),
        Regex("^(?:আমার নাম)\\s+([\\p{L}][\\p{L} .'-]{1,32})[।.!]?$", RegexOption.IGNORE_CASE),
    )

    private val rejectedNameValues = setOf(
        "ki", "what", "who", "ke", "কী", "কি", "কে", "fine", "good", "here", "back",
        "ready", "busy", "tired", "happy", "sad", "okay", "ok", "sure", "testing",
        "valo", "bhalo", "bhalo achi", "valo achi", "going", "asking", "trying",
        "looking", "searching", "wondering", "curious", "not", "just",
    )

    private val nameRecallPhrases = listOf(
        "what is my name", "what's my name", "whats my name", "do you know my name",
        "who am i", "who ami i", "who m i", "who i am", "do you know who i am",
        "amar nam ki", "amar name ki", "ami ke", "আমার নাম কী", "আমার নাম কি", "আমি কে",
    )

    fun classify(rawInput: String): ChatRouteDecision {
        val text = rawInput.trim()
        if (text.isBlank()) {
            return ChatRouteDecision(ChatRouteType.CHAT, "en", "empty")
        }
        val lower = text.lowercase(Locale.US)
        val normalized = lower.replace(Regex("[!?.,।]+$"), "").trim()
        val lang = DeterministicRouter.detectLanguage(text)

        // 1. Explicit HELP only
        if (lower in helpExact || normalized in helpExact ||
            lower.contains("supported commands") ||
            lower.contains("ki ki korte paro") ||
            text.contains("কী কী করতে পারো") ||
            text.contains("কি কি করতে পারো")
        ) {
            return ChatRouteDecision(
                type = ChatRouteType.HELP,
                language = lang,
                reason = "explicit_help",
            )
        }

        // 1b. Self-awareness / capability registry (deterministic, never hallucinated by LLM)
        val capability = CapabilityRegistry.matchQuestion(text)
        if (capability != null) {
            return ChatRouteDecision(
                type = ChatRouteType.CAPABILITY,
                language = lang,
                reason = "capability:${capability.capabilityId}",
            )
        }

        // 2. Explicit MEMORY: name recall / introduction / remember / recall
        if (nameRecallPhrases.any { normalized.contains(it) || lower.contains(it) }) {
            return ChatRouteDecision(
                type = ChatRouteType.MEMORY,
                language = lang,
                reason = "recall_owner_name",
                deterministicRoute = DeterministicRoute("recall_memory", "owner_name", matchedLanguage = lang),
            )
        }

        for (pattern in nameSavePatterns) {
            val match = pattern.find(text)
            if (match != null) {
                val candidate = match.groupValues[1].trim()
                val candLower = candidate.lowercase(Locale.US)
                val firstWord = candLower.split(Regex("\\s+")).firstOrNull().orEmpty()
                if (candidate.length in 2..32 &&
                    !candidate.contains('?') &&
                    candLower !in rejectedNameValues &&
                    firstWord !in rejectedNameValues &&
                    !firstWord.endsWith("ing")
                ) {
                    return ChatRouteDecision(
                        type = ChatRouteType.MEMORY,
                        language = lang,
                        reason = "save_owner_name",
                        memorySaveKey = "owner_name",
                        memorySaveValue = candidate,
                        memorySaveCategory = "PERSON",
                    )
                }
            }
        }

        // Explicit remember/recall rules from DeterministicRouter
        val detRoute = DeterministicRouter.route(text)
        if (detRoute != null && (detRoute.tool == "create_note" || detRoute.tool == "recall_memory")) {
            return ChatRouteDecision(
                type = ChatRouteType.MEMORY,
                language = detRoute.matchedLanguage,
                reason = "explicit_memory:${detRoute.tool}",
                deterministicRoute = detRoute,
            )
        }

        // 3. Explicit high-confidence planner file workflow commands
        val isExplicitFilePlan =
            (containsWordVerb(lower, "organize", "sort", "clean") && containsAny(lower, "download", "downloads", "folder", "files", "file", "workspace")) ||
                (containsWordVerb(lower, "summarize", "summary") && containsAny(lower, "pdf", "pdfs", "document", "documents")) ||
                (containsAny(lower, "largest files", "biggest files", "report of largest", "report of my largest", "size report")) ||
                containsAny(lower, "folder structure", "new project", "scaffold") ||
                (containsAny(lower, "documents containing", "files containing", "related to"))

        if (isExplicitFilePlan) {
            return ChatRouteDecision(
                type = ChatRouteType.DETERMINISTIC,
                language = lang,
                reason = "explicit_file_planner",
                plannerCommand = text,
            )
        }

        // 4. High-confidence deterministic device / terminal / file tools
        if (detRoute != null) {
            return ChatRouteDecision(
                type = ChatRouteType.DETERMINISTIC,
                language = detRoute.matchedLanguage,
                reason = "deterministic:${detRoute.tool}",
                deterministicRoute = detRoute,
            )
        }

        // 5. Explicit greeting & smalltalk -> always CHAT
        val words = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        if ((words.isNotEmpty() && words.size <= 4 && words.any { it in greetingTokens }) ||
            smalltalkPhrases.any { normalized.contains(it) || lower.contains(it) }
        ) {
            return ChatRouteDecision(
                type = ChatRouteType.CHAT,
                language = lang,
                reason = "greeting_or_smalltalk",
            )
        }

        // 6. Ambiguous bare file/folder noun alone -> CLARIFY (never a silent guessed search)
        val bareTarget = if (words.size == 1) bareAmbiguousNouns[words[0]] else null
        if (bareTarget != null) {
            val clarify = when (lang) {
                "bn" -> "$bareTarget নিয়ে কী করতে চান — খুঁজব, তালিকা দেখাব, নাকি গুছিয়ে দেব?"
                "banglish" -> "$bareTarget niye ki korbo — khujbo, list dekhabo, naki organize korbo?"
                else -> "What would you like me to do with your $bareTarget — search, list, or organize them?"
            }
            return ChatRouteDecision(
                type = ChatRouteType.CLARIFY,
                language = lang,
                reason = "ambiguous_bare_noun:${words[0]}",
                clarifyPrompt = clarify,
            )
        }

        // 7. Default: conversational CHAT (general questions, explanations, Bangla/Banglish/EN)
        return ChatRouteDecision(
            type = ChatRouteType.CHAT,
            language = lang,
            reason = "default_chat",
        )
    }

    private fun containsWordVerb(lower: String, vararg verbs: String): Boolean {
        return verbs.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(lower) }
    }

    private fun containsAny(lower: String, vararg needles: String): Boolean =
        needles.any { lower.contains(it) }
}
