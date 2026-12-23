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
)

/**
 * Builds ultra-compact ChatML prompts for fast local streaming chat.
 * - Base system prompt stays strictly under ~60 tokens (NO tool schema, NO command dump).
 * - Injects up to 3 relevant owner-confirmed memories (never unconfirmed curiosity items).
 * - Trims oldest conversational turns to fit safely inside the active context budget.
 */
object ChatPromptBuilder {

    const val BASE_SYSTEM_PROMPT =
        "You are Jarvis, a calm, concise offline assistant. Reply in 1-3 short sentences matching the user's language (English, Bangla, or Banglish). Be honest; never invent device or file facts."

    const val DEFAULT_MAX_REPLY_TOKENS = 160
    const val DEFAULT_CTX_RESERVE_TOKENS = 200
    const val MAX_HISTORY_MESSAGES = 6 // last 3 turns (user + assistant pairs)

    private val allowedMemoryCategories = setOf("FACT", "PREFERENCE", "PERSON", "PROJECT")

    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        // Conservative estimate for Qwen2.5 tokenizer (handles ASCII & UTF-8 Bangla safely)
        val asciiChars = text.count { it.code < 128 }
        val nonAsciiChars = text.length - asciiChars
        return ceil(asciiChars / 3.8 + nonAsciiChars / 1.8).toInt().coerceAtLeast(1)
    }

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

        val lowerWords = userMessage.lowercase(Locale.US)
            .split(Regex("[^\\p{L}0-9]+"))
            .filter { it.length >= 3 }
            .toSet()

        val scored = confirmed.map { mem ->
            var score = 0
            if (mem.memoryKey == "owner_name") score += 10
            if (mem.memoryKey == "preferred_language") score += 6
            val haystack = "${mem.memoryKey} ${mem.value}".lowercase(Locale.US)
            lowerWords.forEach { w -> if (haystack.contains(w)) score += 3 }
            if (mem.category == "PREFERENCE") score += 2
            mem to score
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
            if (chosenMemories.isNotEmpty()) {
                append(" Known owner facts: ")
                append(chosenMemories.joinToString("; ") { "${it.memoryKey}=${it.value.take(40)}" })
                append(".")
            }
        }

        val maxPromptTokens = (contextLength - reserveForReply).coerceAtLeast(256)
        val userBlock = formatTurn("user", userMessage.trim())
        val assistantOpen = "<|im_start|>assistant\n"
        val systemBlock = formatTurn("system", systemText)

        var usedTokens = estimateTokens(systemBlock) + estimateTokens(userBlock) + estimateTokens(assistantOpen)

        // Keep only recent conversational turns (skip tool dumps / planner errors)
        val convoHistory = history
            .filter { it.role == "USER" || it.role == "CHAT" || it.role == "MEMORY" }
            .filter { it.body.isNotBlank() && !it.body.startsWith("Local model isn't loaded") }
            .takeLast(MAX_HISTORY_MESSAGES)

        // Avoid duplicating the just-inserted latest USER message if caller passed full DB list
        val trimmedHistory = if (convoHistory.lastOrNull()?.role == "USER" &&
            convoHistory.lastOrNull()?.body?.trim() == userMessage.trim()
        ) {
            convoHistory.dropLast(1)
        } else {
            convoHistory
        }

        val selectedReversed = mutableListOf<String>()
        for (msg in trimmedHistory.asReversed()) {
            val role = if (msg.role == "USER") "user" else "assistant"
            val snippet = msg.body.trim().take(240)
            val block = formatTurn(role, snippet)
            val cost = estimateTokens(block)
            if (usedTokens + cost > maxPromptTokens) break
            selectedReversed.add(block)
            usedTokens += cost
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
        )
    }

    private fun formatTurn(role: String, content: String): String =
        "<|im_start|>$role\n${content.replace("<|im_end|>", "").replace("<|im_start|>", "")}<|im_end|>\n"
}
