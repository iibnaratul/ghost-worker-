package com.example.core.jarvis

import com.example.data.local.database.CommandMessageEntity
import com.example.data.local.database.JarvisMemoryEntity
import java.util.Locale
import kotlin.math.ceil

data class BuiltChatPrompt(
    val prompt: String,
    val systemPromptTokens: Int,
    val totalEstimatedTokens: Int,
    val includedTurns: Int,
    val memoryUsedKeys: List<String>,
    val contextTrimmed: Boolean = false,
)

/**
 * Builds ultra-compact ChatML prompts for fast local streaming chat.
 * - Base system prompt stays strictly under ~60 tokens (NO tool schema, NO command dump).
 * - Enforces action honesty ("never claim or promise file/device actions").
 * - Injects up to 3 relevant owner-confirmed memories ONLY when relevant to the prompt.
 * - Caps conversational history to last 6 messages / ~300 tokens and signals trimming.
 * - Adds concise spoken-style rule when voice output is ON.
 */
object ChatPromptBuilder {

    const val BASE_SYSTEM_PROMPT =
        "You are Jarvis, a concise offline assistant. Match the user's language (EN/Bangla/Banglish) in 1-3 sentences. Never claim you performed or will perform file/device actions; only tools with approval and a receipt do."

    const val DEFAULT_MAX_REPLY_TOKENS = 160
    const val DEFAULT_CTX_RESERVE_TOKENS = 200
    const val MAX_HISTORY_MESSAGES = 6 // last 3 turns (user + assistant pairs)
    const val MAX_HISTORY_TOKENS = 300

    private val allowedMemoryCategories = setOf("FACT", "PREFERENCE", "PERSON", "PROJECT")

    private val personalContextMarkers = listOf(
        "my ", "me ", "me?", "i am", "i'm", "i like", "i prefer", "remember",
        "know about me", "my name", "who am i", "for me",
        "amar ", "ami ", "amake ", "আমার ", "আমি ", "আমাকে ",
    )

    private val greetingPersonalMarkers = setOf(
        "hi", "hello", "hey", "salam", "salaam", "good morning", "good evening", "good afternoon",
        "ki khobor", "kemon acho", "kemon achen", "হাই", "হ্যালো", "কেমন আছো",
    )

    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        val asciiChars = text.count { it.code < 128 }
        val nonAsciiChars = text.length - asciiChars
        return ceil(asciiChars / 3.8 + nonAsciiChars / 1.8).toInt().coerceAtLeast(1)
    }

    /**
     * Strict relevance-gated memory selection:
     * Generic world-knowledge questions (e.g. "Bangladesh er rajdhani ki?") inject ZERO memories.
     */
    fun selectRelevantMemories(
        userMessage: String,
        allMemories: List<JarvisMemoryEntity>,
        limit: Int = 3,
    ): List<JarvisMemoryEntity> {
        val confirmed = allMemories.filter {
            it.category in allowedMemoryCategories &&
                it.truthLabel == "MEMORY" &&
                !it.source.contains("unconfirmed", ignoreCase = true) &&
                !it.source.contains("skipped", ignoreCase = true) &&
                it.value.isNotBlank()
        }
        if (confirmed.isEmpty()) return emptyList()

        val lower = userMessage.trim().lowercase(Locale.US)
        val normalized = lower.replace(Regex("[!?.,।]+$"), "").trim()
        val isPersonal = personalContextMarkers.any { lower.contains(it) }
        val isGreeting = normalized in greetingPersonalMarkers ||
            greetingPersonalMarkers.any { normalized.startsWith("$it ") }

        val queryWords = lower
            .split(Regex("[^\\p{L}0-9]+"))
            .filter { it.length >= 3 }
            .filterNot { it in setOf("the", "and", "for", "what", "who", "how", "why", "are", "you", "your", "this", "that", "with", "from", "korte", "paro", "koto", "kemon", "acho") }
            .toSet()

        val scored = confirmed.mapNotNull { mem ->
            var score = 0
            val haystack = "${mem.memoryKey} ${mem.value}".lowercase(Locale.US)
            val memWords = haystack.split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 3 }.toSet()

            // Direct keyword overlap always qualifies
            val overlap = queryWords.intersect(memWords)
            if (overlap.isNotEmpty()) score += overlap.size * 5

            // Owner name/language only injected for personal prompts or greetings
            if (isGreeting && mem.memoryKey == "owner_name") score += 6
            if (isPersonal && mem.memoryKey == "owner_name") score += 8
            if (isPersonal && mem.memoryKey == "preferred_language") score += 4

            if (score > 0) mem to score else null
        }.sortedWith(compareByDescending<Pair<JarvisMemoryEntity, Int>> { it.second }.thenByDescending { it.first.updatedAt })

        return scored.take(limit).map { it.first }
    }

    fun buildChatMlPrompt(
        userMessage: String,
        history: List<CommandMessageEntity>,
        memories: List<JarvisMemoryEntity>,
        contextLength: Int = 1024,
        reserveForReply: Int = DEFAULT_CTX_RESERVE_TOKENS,
        languageHint: String = "en",
        voiceOn: Boolean = false,
        maxHistoryTokens: Int = MAX_HISTORY_TOKENS,
    ): BuiltChatPrompt {
        val chosenMemories = selectRelevantMemories(userMessage, memories, limit = 3)
        val memKeys = chosenMemories.map { it.memoryKey }
        val baseTokens = estimateTokens(BASE_SYSTEM_PROMPT)

        val systemText = buildString {
            append(BASE_SYSTEM_PROMPT)
            when (languageHint) {
                "bn" -> append(" Respond in Bangla.")
                "banglish" -> append(" Respond in simple Banglish.")
            }
            if (voiceOn) {
                append(" Spoken mode: 1-2 short natural sentences, no lists or symbols.")
            }
            if (chosenMemories.isNotEmpty()) {
                append(" Relevant owner facts: ")
                append(chosenMemories.joinToString("; ") { "${it.memoryKey}=${it.value.take(36)}" })
                append(".")
            }
        }

        val maxPromptTokens = (contextLength - reserveForReply).coerceAtLeast(256)
        val userBlock = formatTurn("user", userMessage.trim())
        val assistantOpen = "<|im_start|>assistant\n"
        val systemBlock = formatTurn("system", systemText)

        var usedTokens = estimateTokens(systemBlock) + estimateTokens(userBlock) + estimateTokens(assistantOpen)

        val allConvo = history
            .filter { it.role == "USER" || it.role == "CHAT" || it.role == "MEMORY" }
            .filter { it.body.isNotBlank() && !it.body.startsWith("Local model isn't loaded") }

        val withoutLatestUser = if (allConvo.lastOrNull()?.role == "USER" &&
            allConvo.lastOrNull()?.body?.trim() == userMessage.trim()
        ) {
            allConvo.dropLast(1)
        } else {
            allConvo
        }

        val historyCandidates = withoutLatestUser.takeLast(MAX_HISTORY_MESSAGES)
        var trimmed = withoutLatestUser.size > historyCandidates.size

        val selectedReversed = mutableListOf<String>()
        var historyTokenUsed = 0
        for (msg in historyCandidates.asReversed()) {
            val role = if (msg.role == "USER") "user" else "assistant"
            val snippet = msg.body.trim().take(200)
            val block = formatTurn(role, snippet)
            val cost = estimateTokens(block)
            if (usedTokens + cost > maxPromptTokens || historyTokenUsed + cost > maxHistoryTokens) {
                trimmed = true
                break
            }
            selectedReversed.add(block)
            usedTokens += cost
            historyTokenUsed += cost
        }
        val selectedBlocks = selectedReversed.asReversed()

        val prompt = buildString {
            append(systemBlock)
            selectedBlocks.forEach { append(it) }
            append(userBlock)
            append(assistantOpen)
        }

        return BuiltChatPrompt(
            prompt = prompt,
            systemPromptTokens = baseTokens,
            totalEstimatedTokens = usedTokens,
            includedTurns = selectedBlocks.size,
            memoryUsedKeys = memKeys,
            contextTrimmed = trimmed,
        )
    }

    private fun formatTurn(role: String, content: String): String =
        "<|im_start|>$role\n${content.replace("<|im_end|>", "").replace("<|im_start|>", "")}<|im_end|>\n"
}
