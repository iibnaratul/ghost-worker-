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
    )

    fun buildIntentPrompt(userCommand: String): String = buildString {
        appendLine("You are an intent router. Output ONLY a single compact JSON object with no explanation.")
        appendLine("Allowed tools: find_duplicates, largest_report, summarize_pdfs, project_scaffold, organize_workspace, search_index, system_status.")
        appendLine("Schema: {\"tool\":\"<allowed_tool>\",\"query\":\"<optional keyword>\",\"project\":\"<optional project name>\"}")
        appendLine("Never output shell commands, file paths, or code.")
        appendLine("User request: ${userCommand.replace("\n", " ").take(400)}")
        append("JSON:")
    }

    fun parseAndValidate(rawLlmOutput: String): ParsedToolIntent? {
        val jsonSlice = extractJsonObject(rawLlmOutput) ?: return null
        val tool = extractJsonStringField(jsonSlice, "tool")?.trim()?.lowercase(Locale.US) ?: return null
        if (tool !in allowedTools) return null
        val query = sanitizeParam(extractJsonStringField(jsonSlice, "query").orEmpty())
        val project = sanitizeParam(extractJsonStringField(jsonSlice, "project").orEmpty())
        val canonical = when (tool) {
            "find_duplicates" -> if (query.contains("image", true)) "Find all duplicate images." else "Find duplicate files."
            "largest_report" -> "Create a report of my largest files."
            "summarize_pdfs" -> "Summarize every PDF in my Documents folder."
            "project_scaffold" -> "Prepare a folder structure for ${project.ifBlank { "a new project" }}."
            "organize_workspace" -> "Organize my Downloads folder."
            "search_index" -> if (query.isNotBlank()) "Find documents containing $query." else "Find files."
            "system_status" -> "Check system status."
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
