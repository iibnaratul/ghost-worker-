package com.example.core.jarvis

import java.util.Locale

data class TtsVoiceInfo(
    val name: String,
    val localeTag: String,
    val displayLanguage: String,
    val isNetworkRequired: Boolean,
    val qualityLabel: String, // HIGH, NORMAL, ROBOTIC-FALLBACK
    val qualityScore: Int,
)

/**
 * Pure-Kotlin speech preparation for natural, non-robotic Jarvis TTS:
 * - Strips markdown, chips, truth labels, SOURCE/TOOLS lines, and token metrics.
 * - Expands abbreviations (TTFT, SAF, GGUF, RAM, GB/MB/KB, tok/s, ms).
 * - Formats decimals naturally ("136.4 GB" -> "136 point 4 gigabytes").
 * - Splits streaming output into complete spoken sentences for low-latency speech.
 * - Classifies Android TTS voices honestly (HIGH / NORMAL / ROBOTIC-FALLBACK).
 */
object SpeechTextSanitizer {

    const val MAX_SPOKEN_CHARS = 260
    const val DEFAULT_SPEECH_RATE = 0.95f
    const val DEFAULT_SPEECH_PITCH = 1.0f

    private val dropLinePrefixes = listOf(
        "source:", "tools:", "ctx ~", "plan id:", "rollback:", "hash:", "sha-256:",
    )

    private val abbreviationMap = listOf(
        Regex("\\bTTFT\\b") to "time to first token",
        Regex("\\bSAF\\b") to "storage access",
        Regex("\\bGGUF\\b") to "model file",
        Regex("\\bSTT\\b") to "speech recognition",
        Regex("\\bTTS\\b") to "voice output",
        Regex("\\bRAM\\b") to "memory",
        Regex("\\bCPU\\b") to "processor",
        Regex("\\bDND\\b") to "do not disturb",
        Regex("\\bPDFs\\b") to "PDF files",
        Regex("\\bL0\\b") to "level 0",
        Regex("\\bL1\\b") to "level 1",
        Regex("\\bL2\\b") to "level 2",
        Regex("\\bL3\\b") to "level 3",
        Regex("\\bL4\\b") to "level 4",
        Regex("tok/s", RegexOption.IGNORE_CASE) to "tokens per second",
        Regex("\\b([0-9]+)\\.([0-9]+)\\s*GB\\b", RegexOption.IGNORE_CASE) to "$1 point $2 gigabytes",
        Regex("\\b([0-9]+)\\s*GB\\b", RegexOption.IGNORE_CASE) to "$1 gigabytes",
        Regex("\\b([0-9]+)\\.([0-9]+)\\s*MB\\b", RegexOption.IGNORE_CASE) to "$1 point $2 megabytes",
        Regex("\\b([0-9]+)\\s*MB\\b", RegexOption.IGNORE_CASE) to "$1 megabytes",
        Regex("\\b([0-9]+)\\.([0-9]+)\\s*KB\\b", RegexOption.IGNORE_CASE) to "$1 point $2 kilobytes",
        Regex("\\b([0-9]+)\\s*KB\\b", RegexOption.IGNORE_CASE) to "$1 kilobytes",
        Regex("\\b([0-9]+)\\s*ms\\b", RegexOption.IGNORE_CASE) to "$1 milliseconds",
        Regex("~?\\b\\d+T\\b") to "",
    )

    private val routeAndBadgeNoise = Regex(
        "\\[(?:VERIFIED|MEMORY|INFERENCE|GUESS|DON'T KNOW|CHAT|DETERMINISTIC|CLARIFY|HELP|CAPABILITY|RECEIPT|cancelled)\\]",
        RegexOption.IGNORE_CASE,
    )

    fun sanitizeForSpeech(rawText: String, language: String = "en", summarizeIfLong: Boolean = true): String {
        if (rawText.isBlank()) return ""
        val cleanedLines = rawText.lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() && dropLinePrefixes.none { p -> line.lowercase(Locale.US).startsWith(p) }
            }
            .joinToString(". ")

        var s = cleanedLines
            .replace(routeAndBadgeNoise, " ")
            .replace(Regex("`+"), "")
            .replace(Regex("\\*+"), "")
            .replace(Regex("^#+\\s*", RegexOption.MULTILINE), "")
            .replace(Regex("[•▪▸└├─│→▍]"), ", ")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("\\([^)]*\\bsource:[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\([^)]*\\bsrc:[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("([0-9]+)%"), "$1 percent")

        for ((pattern, replacement) in abbreviationMap) {
            s = s.replace(pattern, replacement)
        }

        // Normalize punctuation & whitespace for natural prosody
        s = s
            .replace(Regex("\\.{2,}"), ".")
            .replace(Regex("\\s*,\\s*,+"), ", ")
            .replace(Regex("\\s+([,.!?।])"), "$1")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim(',', ' ')

        if (!summarizeIfLong || s.length <= MAX_SPOKEN_CHARS) return s

        val sentences = splitIntoSentences(s)
        val summary = buildString {
            for (part in sentences) {
                if (length + part.length > MAX_SPOKEN_CHARS && isNotEmpty()) break
                if (isNotEmpty()) append(' ')
                append(part)
            }
        }.ifBlank { s.take(MAX_SPOKEN_CHARS).substringBeforeLast(' ') }

        val tail = when (language) {
            "bn" -> "বাকি বিস্তারিত স্ক্রিনে আছে।"
            "banglish" -> "Baki details screen e ache."
            else -> "Details are on screen."
        }
        return "$summary $tail".trim()
    }

    /**
     * Splits text into natural sentence chunks.
     * Supports English (`.`, `!`, `?`) and Bangla danda (`।`).
     */
    fun splitIntoSentences(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val result = mutableListOf<String>()
        val buf = StringBuilder()
        for (i in text.indices) {
            val ch = text[i]
            buf.append(ch)
            val isTerminator = ch == '.' || ch == '!' || ch == '?' || ch == '।'
            if (isTerminator) {
                val next = text.getOrNull(i + 1)
                val isDecimal = ch == '.' && next?.isDigit() == true && text.getOrNull(i - 1)?.isDigit() == true
                if (!isDecimal && (next == null || next.isWhitespace())) {
                    val sentence = buf.toString().trim()
                    if (sentence.length >= 2) result.add(sentence)
                    buf.clear()
                }
            }
        }
        val rem = buf.toString().trim()
        if (rem.isNotBlank()) result.add(rem)
        return result
    }

    /**
     * Extracts newly completed sentences from a streaming buffer.
     * Returns (completedSentences, remainingIncompleteTail).
     */
    fun popCompletedSentences(streamBuffer: String): Pair<List<String>, String> {
        val completed = mutableListOf<String>()
        var lastCut = 0
        for (i in streamBuffer.indices) {
            val ch = streamBuffer[i]
            if (ch == '.' || ch == '!' || ch == '?' || ch == '।') {
                val prev = streamBuffer.getOrNull(i - 1)
                val next = streamBuffer.getOrNull(i + 1)
                val isDecimal = ch == '.' && prev?.isDigit() == true && next?.isDigit() == true
                if (!isDecimal && next?.isWhitespace() == true) {
                    val piece = streamBuffer.substring(lastCut, i + 1).trim()
                    if (piece.length >= 6) {
                        completed.add(piece)
                        lastCut = i + 1
                    }
                }
            }
        }
        return completed to streamBuffer.substring(lastCut)
    }

    fun classifyVoiceQuality(
        voiceName: String,
        androidQuality: Int,
        isNetworkRequired: Boolean,
    ): Pair<String, Int> {
        val lower = voiceName.lowercase(Locale.US)
        val neuralHint = listOf("neural", "wavenet", "natural", "studio", "journey", "hd", "hq", "sfg", "tpd", "x-bn", "x-en")
            .any { lower.contains(it) }
        val localHighHint = listOf("local", "enhanced", "high").any { lower.contains(it) }
        return when {
            androidQuality >= 400 || (neuralHint && !isNetworkRequired) || (androidQuality >= 300 && localHighHint) ->
                "HIGH" to 3
            androidQuality >= 300 || isNetworkRequired || neuralHint ->
                "NORMAL" to 2
            else ->
                "ROBOTIC-FALLBACK" to 1
        }
    }

    fun isBanglaText(text: String): Boolean = text.any { it in '\u0980'..'\u09FF' }
}
