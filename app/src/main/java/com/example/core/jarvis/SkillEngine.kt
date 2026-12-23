package com.example.core.jarvis

import com.example.data.local.database.SkillEntity
import com.example.domain.model.JarvisSkillTestResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Lane A versioned skill engine & Lane B unified diff patch exporter.
 * Pure Kotlin test runner + diff generator so skill verification runs identically
 * in JVM unit tests and inside the on-device sandbox.
 */
object SkillEngine {

    fun starterSkills(): List<SkillEntity> = listOf(
        SkillEntity(
            slug = "duplicate_audit",
            name = "Duplicate Audit Checklist",
            description = "Structured checklist for safe SHA-256 duplicate cleanup with Guardian L4 approval.",
            permissionLevel = "L4",
            toolsCsv = "duplicate_report,storage_report",
            scriptContent = buildString {
                appendLine("# Skill: duplicate_audit")
                appendLine("1. Verify exact SHA-256 match before proposing removal.")
                appendLine("2. Compare file sizes and keep newest or original copy.")
                appendLine("3. Queue deletions strictly under Guardian L4 approval.")
                appendLine("4. Never delete automatically without owner confirmation.")
            }.trim(),
            testSpecJson = """[
                {"type":"contains","value":"SHA-256"},
                {"type":"contains","value":"L4"},
                {"type":"not_contains","value":"rm -rf"},
                {"type":"min_lines","value":"3"}
            ]""".trimIndent(),
            version = 1,
            lastTestPassed = true,
            lastTestSummary = "4/4 assertions passed",
        ),
        SkillEntity(
            slug = "storage_health",
            name = "Storage Health Triage",
            description = "Read-only storage & RAM triage steps tailored for 8GB/256GB handhelds.",
            permissionLevel = "L0",
            toolsCsv = "device_status,storage_report",
            scriptContent = buildString {
                appendLine("# Skill: storage_health")
                appendLine("1. Read real free/total storage from StatFs.")
                appendLine("2. Check available RAM before loading GGUF models.")
                appendLine("3. Keep ctx=1024 default when free RAM is under 3 GB.")
            }.trim(),
            testSpecJson = """[
                {"type":"contains","value":"StatFs"},
                {"type":"contains","value":"ctx=1024"},
                {"type":"min_lines","value":"3"}
            ]""".trimIndent(),
            version = 1,
            lastTestPassed = true,
            lastTestSummary = "3/3 assertions passed",
        ),
    )

    fun mirrorSkillToSandbox(sandboxRoot: File, skill: SkillEntity) {
        SandboxWorkspace.ensureLayout(sandboxRoot)
        val dir = File(File(sandboxRoot, "skills"), skill.slug)
        if (!dir.exists()) dir.mkdirs()
        val manifest = JSONObject()
            .put("slug", skill.slug)
            .put("name", skill.name)
            .put("description", skill.description)
            .put("permissionLevel", skill.permissionLevel)
            .put("tools", JSONArray(skill.toolsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }))
            .put("version", skill.version)
            .put("enabled", skill.enabled)
        File(dir, "manifest.json").writeText(manifest.toString(2))
        File(dir, "script.txt").writeText(skill.scriptContent)
        File(dir, "tests.json").writeText(skill.testSpecJson)
    }

    fun executeSkillScript(scriptContent: String): String {
        val lines = scriptContent.lines().filter { it.isNotBlank() }
        return if (lines.isEmpty()) "(empty skill script)" else lines.joinToString("\n")
    }

    fun runTests(scriptContent: String, testSpecJson: String): JarvisSkillTestResult {
        val output = executeSkillScript(scriptContent)
        val lines = output.lines().filter { it.isNotBlank() }
        val specs = parseSimpleTestSpecs(testSpecJson)
        if (specs.isEmpty()) {
            return JarvisSkillTestResult(false, 0, 0, "FAIL: Skill must define at least 1 test assertion.")
        }
        var passed = 0
        val report = mutableListOf<String>()
        specs.forEachIndexed { idx, (type, value) ->
            val ok = when (type) {
                "contains" -> output.contains(value, ignoreCase = true)
                "not_contains" -> !output.contains(value, ignoreCase = true)
                "non_empty" -> output.isNotBlank()
                "min_lines" -> lines.size >= (value.toIntOrNull() ?: 1)
                "matches" -> runCatching { Regex(value, RegexOption.IGNORE_CASE).containsMatchIn(output) }.getOrDefault(false)
                else -> false
            }
            if (ok) passed++
            report.add("${if (ok) "PASS" else "FAIL"} #${idx + 1} [$type] '$value'")
        }
        return JarvisSkillTestResult(
            passed = passed == specs.size,
            total = specs.size,
            passedCount = passed,
            details = "${if (passed == specs.size) "PASS" else "BLOCKED"} ($passed/${specs.size})\n${report.joinToString("\n")}",
        )
    }

    /** Pure Kotlin parser so sandbox tests work in JVM unit tests without Robolectric org.json stubs. */
    private fun parseSimpleTestSpecs(json: String): List<Pair<String, String>> {
        val regex = Regex("\\{\\s*\"type\"\\s*:\\s*\"([^\"]+)\"\\s*,\\s*\"value\"\\s*:\\s*\"([^\"]*)\"\\s*\\}")
        return regex.findAll(json).map { it.groupValues[1].trim() to it.groupValues[2] }.toList()
    }

    fun generateUnifiedDiff(oldText: String, newText: String, label: String): String {
        val oldLines = if (oldText.isBlank()) emptyList() else oldText.lines()
        val newLines = if (newText.isBlank()) emptyList() else newText.lines()
        val sb = StringBuilder()
        sb.appendLine("--- a/$label")
        sb.appendLine("+++ b/$label")
        val max = maxOf(oldLines.size, newLines.size)
        for (i in 0 until max) {
            val o = oldLines.getOrNull(i)
            val n = newLines.getOrNull(i)
            when {
                o == n && o != null -> sb.appendLine(" $o")
                o != null && n == null -> sb.appendLine("-$o")
                o == null && n != null -> sb.appendLine("+$n")
                else -> {
                    if (o != null) sb.appendLine("-$o")
                    if (n != null) sb.appendLine("+$n")
                }
            }
        }
        return sb.toString().trimEnd()
    }

    fun signatureHash(slug: String, script: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest("$slug::$script".toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }

    fun exportLaneBPatch(sandboxRoot: File, slug: String, title: String, diffText: String): File {
        SandboxWorkspace.ensureLayout(sandboxRoot)
        val safe = slug.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(40)
        val file = File(File(sandboxRoot, "memory_exports"), "patch_${safe}.diff")
        file.writeText("# Lane B Core Patch Proposal: $title\n# Apply via GitHub/CI review — NEVER auto-installed.\n\n$diffText\n")
        return file
    }
}
