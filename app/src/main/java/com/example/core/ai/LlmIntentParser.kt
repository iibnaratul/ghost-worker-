package com.example.core.ai

import java.util.Locale

data class ParsedToolIntent(
    val tool: String,
    val query: String = "",
    val project: String = "",
    val canonicalCommand: String,
)

/**
 * Validates structured JSON tool intent output emitted by the local GGUF model.
 * Uses pure-Kotlin parsing (no Android org.json dependency) so it runs identically
 * in JVM unit tests and on Android. Strictly allow-lists safe planner tools and
 * rejects shell commands, path traversal, or unknown tools.
 */
object LlmIntentParser {
    private val allowedTools = setOf(
        "find_duplicates",
        "largest_report",
        "summarize_pdfs",
        "project_scaffold",
        "organize_workspace",
        "search_index",
        "system_status",
        // Jarvis Phase 1+ tools
        "device_status",
        "storage_report",
        "duplicate_report",
        "search_files",
        "summarize_document",
        "recall_memory",
        "create_note",
        "torch",
        "open_app",
        "set_alarm",
        "set_reminder",
        "propose_workflow",
        "health_check",
    )

    fun buildIntentPrompt(userCommand: String): String = buildString {
        appendLine("You are an intent router. Output ONLY a single compact JSON object with no explanation.")
        appendLine("Allowed tools: ${allowedTools.joinToString(", ")}.")
        appendLine("Schema: {\"tool\":\"<allowed_tool>\",\"query\":\"<optional keyword>\",\"project\":\"<optional project name>\"}")
        appendLine("If unsure, output {\"tool\":\"unknown\"}. Never output shell commands, file paths, or code.")
        appendLine("User request: ${userCommand.replace("\n", " ").take(400)}")
        append("JSON:")
    }

    private val invalidSlotWords = setOf(
        "me", "it", "this", "that", "you", "us", "them", "him", "her",
        "all", "anything", "something", "nothing", "hi", "hello", "hey",
        "help", "what", "who", "how", "why", "yes", "no", "ok", "okay",
    )

    fun parseAndValidate(rawLlmOutput: String): ParsedToolIntent? {
        val jsonSlice = extractJsonObject(rawLlmOutput) ?: return null
        val confStr = extractJsonStringField(jsonSlice, "confidence")?.trim()?.lowercase(Locale.US)
        if (confStr != null && confStr in setOf("low", "medium", "med", "none", "unsure")) return null
        val confNum = Regex("\"confidence\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)")
            .find(jsonSlice)?.groupValues?.get(1)?.toDoubleOrNull()
        if (confNum != null && confNum < 0.75) return null

        val tool = extractJsonStringField(jsonSlice, "tool")?.trim()?.lowercase(Locale.US) ?: return null
        if (tool !in allowedTools) return null
        val query = sanitizeParam(extractJsonStringField(jsonSlice, "query").orEmpty())
        val project = sanitizeParam(extractJsonStringField(jsonSlice, "project").orEmpty())
        val hasValidQuery = query.length >= 2 && query.lowercase(Locale.US) !in invalidSlotWords

        val canonical = when (tool) {
            "find_duplicates", "duplicate_report" -> if (query.contains("image", true)) "Find all duplicate images." else "Find duplicate files."
            "largest_report", "storage_report" -> "Create a report of my largest files."
            "summarize_pdfs", "summarize_document" -> "Summarize every PDF in my Documents folder."
            "project_scaffold", "propose_workflow" -> {
                if (project.isBlank() || project.lowercase(Locale.US) in invalidSlotWords) return null
                "Prepare a folder structure for $project."
            }
            "organize_workspace" -> "Organize my Downloads folder."
            "search_index", "search_files" -> {
                if (!hasValidQuery) return null
                "Find documents containing $query."
            }
            "system_status", "device_status" -> "Check system status."
            "recall_memory" -> "What do you remember about me?"
            "create_note" -> if (hasValidQuery) "Remember that $query" else return null
            "torch" -> if (query.equals("off", true)) "torch off" else "torch on"
            "open_app" -> if (hasValidQuery) "open $query" else return null
            "set_alarm" -> if (query.isNotBlank()) "set alarm $query" else return null
            "set_reminder" -> if (hasValidQuery) "remind me $query" else return null
            "health_check" -> "health check"
            else -> return null
        }
        return ParsedToolIntent(tool = tool, query = query, project = project, canonicalCommand = canonical)
    }

    private fun extractJsonObject(text: String): String? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start == -1 || end <= start) return null
        return text.substring(start, end + 1)
    }

    private fun extractJsonStringField(json: String, field: String): String? {
        val pattern = Regex("\"${Regex.escape(field)}\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        return pattern.find(json)?.groupValues?.get(1)
            ?.replace("\\\"", "\"")
            ?.replace("\\\\", "\\")
    }

    private fun sanitizeParam(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9_\\- ]"), "").trim().take(32)
    }
}
