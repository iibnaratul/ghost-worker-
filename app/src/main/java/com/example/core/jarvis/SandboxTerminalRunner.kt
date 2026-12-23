package com.example.core.jarvis

import com.example.data.local.database.SkillEntity
import com.example.domain.model.PermissionLevel
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import java.util.Locale

data class SandboxCommandResult(
    val command: String,
    val cwd: String,
    val exitCode: Int,
    val status: String, // OK, BLOCKED_APPROVAL, ERROR, TIMEOUT
    val output: String,
    val permissionLevel: PermissionLevel,
    val requiresApprovalCommand: String? = null,
)

/**
 * Deterministic sandbox command runner (NO shell exec, NO root, NO fake proot Linux).
 * Executes only allow-listed built-in commands with strict path confinement, timeout,
 * and output cap. Dangerous/mutating/external commands are blocked and queued for
 * L3/L4 owner approval showing the exact command string.
 */
object SandboxTerminalRunner {
    const val TIMEOUT_MS = 5_000L
    const val MAX_OUTPUT_CHARS = 8_000

    private val dangerousTokens = listOf(
        "rm ", "rm\t", "delete", "del ", "rmdir", "mv ", "chmod", "chown",
        "curl", "wget", "apt", "pkg", "pip", "npm", "install", "uninstall",
        "su ", "sudo", "sh ", "bash", "python", "perl", "dd ", "mkfs", "termux",
    )

    fun isDangerousCommand(command: String): Boolean {
        val norm = " ${command.trim().lowercase(Locale.US)} "
        if (norm.contains("..") || norm.contains("%2e%2e") || norm.contains("&&") || norm.contains("||") || norm.contains(";") || norm.contains("|") || norm.contains("`") || norm.contains("$(")) {
            return true
        }
        return dangerousTokens.any { token ->
            val t = token.trim()
            norm.contains(" $t ") || norm.startsWith(" $t ") || command.trim().equals(t, ignoreCase = true)
        }
    }

    suspend fun execute(
        sandboxRoot: File,
        rawCommand: String,
        cwdRelative: String = "",
        skills: List<SkillEntity> = emptyList(),
        termuxInstalled: Boolean = false,
    ): SandboxCommandResult {
        SandboxWorkspace.ensureLayout(sandboxRoot)
        val cmd = rawCommand.trim()
        if (cmd.isBlank()) {
            return SandboxCommandResult(cmd, cwdRelative.ifBlank { "/" }, 0, "OK", "Type 'help' for allow-listed sandbox commands.", PermissionLevel.L0_READ)
        }

        if (isDangerousCommand(cmd)) {
            val isL4 = cmd.lowercase(Locale.US).let { it.contains("rm ") || it.contains("delete") || it.contains("rmdir") || it.contains("mkfs") || it.contains("dd ") }
            val lvl = if (isL4) PermissionLevel.L4_RESTRICTED else PermissionLevel.L3_EXEC
            return SandboxCommandResult(
                command = cmd,
                cwd = cwdRelative.ifBlank { "/" },
                exitCode = 126,
                status = "BLOCKED_APPROVAL",
                output = "BLOCKED by Guardian (${lvl.code}): command requires explicit owner approval.\n" +
                    "Exact command: $cmd\n" +
                    "Note: GHOST//WORKER never executes arbitrary shell/proot commands without approval.",
                permissionLevel = lvl,
                requiresApprovalCommand = cmd,
            )
        }

        val timed = withTimeoutOrNull(TIMEOUT_MS) {
            runAllowListed(sandboxRoot, cmd, cwdRelative, skills, termuxInstalled)
        }
        return timed ?: SandboxCommandResult(
            command = cmd,
            cwd = cwdRelative.ifBlank { "/" },
            exitCode = 124,
            status = "TIMEOUT",
            output = "Command exceeded ${TIMEOUT_MS}ms sandbox timeout.",
            permissionLevel = PermissionLevel.L1_ANALYZE,
        )
    }

    private fun runAllowListed(
        sandboxRoot: File,
        cmd: String,
        cwdRelative: String,
        skills: List<SkillEntity>,
        termuxInstalled: Boolean,
    ): SandboxCommandResult {
        val parts = cmd.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val verb = parts.first().lowercase(Locale.US)
        val arg = cmd.substringAfter(parts.first(), "").trim()
        val displayCwd = if (cwdRelative.isBlank()) "/" else "/$cwdRelative"

        val result = when (verb) {
            "help" -> ok(cmd, displayCwd, buildString {
                appendLine("Allow-listed deterministic sandbox commands (no root, no shell):")
                appendLine("  help                 - list built-in commands")
                appendLine("  pwd                  - show sandbox working dir")
                appendLine("  ls [subpath]         - list files inside sandbox")
                appendLine("  cat <path>           - read text file inside sandbox")
                appendLine("  stat <path>          - file size and mtime")
                appendLine("  search <keyword>     - search text files in sandbox")
                appendLine("  hash <path>          - compute SHA-256 digest")
                appendLine("  summarize <path>     - first-lines deterministic summary")
                appendLine("  run-skill <slug>     - execute a stored skill script safely")
                appendLine("  test-skill <slug>    - run sandbox assertions for a skill")
                appendLine("  env                  - show sandbox & Termux bridge status")
                appendLine("  clear-scratch        - clear scratch/ temporary files")
                append("Dangerous commands (rm, delete, mv, curl, pkg, termux) are blocked pending L3/L4 approval.")
            })

            "pwd" -> ok(cmd, displayCwd, displayCwd)

            "env" -> ok(cmd, displayCwd, buildString {
                appendLine("SANDBOX_ROOT=${sandboxRoot.name}/ (app-private)")
                appendLine("SUBDIRS=${SandboxWorkspace.SUBDIRS.joinToString(",")}")
                appendLine("SANDBOX_BYTES=${SandboxWorkspace.dirSizeBytes(sandboxRoot)}")
                appendLine("NETWORK=DISABLED (no INTERNET permission)")
                appendLine("ROOT_ACCESS=NO")
                appendLine("LINUX_PROOT=NOT BUNDLED (honest deterministic runner only)")
                append("TERMUX_BRIDGE=${if (termuxInstalled) "TERMUX INSTALLED (intent bridge requires approval)" else "TERMUX NOT INSTALLED"}")
            })

            "ls" -> {
                val target = if (arg.isNotBlank()) combineRel(cwdRelative, arg) else cwdRelative
                val entries = SandboxWorkspace.listEntries(sandboxRoot, target)
                if (SandboxWorkspace.resolveConfined(sandboxRoot, target) == null) {
                    err(cmd, displayCwd, 2, "Path blocked: outside sandbox boundary.")
                } else if (entries.isEmpty()) {
                    ok(cmd, displayCwd, "(empty directory)")
                } else {
                    val listing = entries.joinToString("\n") { e ->
                        val type = if (e.isDirectory) "DIR " else "FILE"
                        "$type ${e.sizeBytes.toString().padStart(8)}  ${e.name}"
                    }
                    ok(cmd, displayCwd, listing)
                }
            }

            "cat" -> {
                if (arg.isBlank()) return err(cmd, displayCwd, 2, "Usage: cat <path>")
                val target = SandboxWorkspace.resolveConfined(sandboxRoot, combineRel(cwdRelative, arg))
                    ?: return err(cmd, displayCwd, 2, "Path blocked: outside sandbox boundary.")
                if (!target.exists() || !target.isFile) return err(cmd, displayCwd, 1, "File not found: $arg")
                ok(cmd, displayCwd, target.readText(Charsets.UTF_8))
            }

            "stat" -> {
                if (arg.isBlank()) return err(cmd, displayCwd, 2, "Usage: stat <path>")
                val target = SandboxWorkspace.resolveConfined(sandboxRoot, combineRel(cwdRelative, arg))
                    ?: return err(cmd, displayCwd, 2, "Path blocked: outside sandbox boundary.")
                if (!target.exists()) return err(cmd, displayCwd, 1, "Not found: $arg")
                ok(cmd, displayCwd, "name=${target.name}\ntype=${if (target.isDirectory) "dir" else "file"}\nsize=${target.length()} bytes\nmodified=${target.lastModified()}")
            }

            "hash" -> {
                if (arg.isBlank()) return err(cmd, displayCwd, 2, "Usage: hash <path>")
                val target = SandboxWorkspace.resolveConfined(sandboxRoot, combineRel(cwdRelative, arg))
                    ?: return err(cmd, displayCwd, 2, "Path blocked: outside sandbox boundary.")
                if (!target.exists() || !target.isFile) return err(cmd, displayCwd, 1, "File not found: $arg")
                val md = MessageDigest.getInstance("SHA-256")
                target.inputStream().use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        md.update(buf, 0, r)
                    }
                }
                val hex = md.digest().joinToString("") { "%02x".format(it) }
                ok(cmd, displayCwd, "SHA-256 ($arg): $hex")
            }

            "search" -> {
                if (arg.isBlank()) return err(cmd, displayCwd, 2, "Usage: search <keyword>")
                val hits = mutableListOf<String>()
                sandboxRoot.walkTopDown()
                    .filter { it.isFile && it.length() <= 512_000L }
                    .forEach { f ->
                        val text = runCatching { f.readText(Charsets.UTF_8) }.getOrNull() ?: return@forEach
                        text.lines().forEachIndexed { idx, line ->
                            if (line.contains(arg, ignoreCase = true) && hits.size < 40) {
                                val rel = f.relativeTo(sandboxRoot).path
                                hits.add("$rel:${idx + 1}: ${line.take(120)}")
                            }
                        }
                    }
                ok(cmd, displayCwd, if (hits.isEmpty()) "No matches for '$arg'." else hits.joinToString("\n"))
            }

            "summarize" -> {
                if (arg.isBlank()) return err(cmd, displayCwd, 2, "Usage: summarize <path>")
                val target = SandboxWorkspace.resolveConfined(sandboxRoot, combineRel(cwdRelative, arg))
                    ?: return err(cmd, displayCwd, 2, "Path blocked: outside sandbox boundary.")
                if (!target.exists() || !target.isFile) return err(cmd, displayCwd, 1, "File not found: $arg")
                val lines = target.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
                val summary = "File: ${target.name} (${lines.size} non-empty lines, ${target.length()} bytes)\n" +
                    lines.take(5).joinToString("\n")
                ok(cmd, displayCwd, summary)
            }

            "run-skill" -> {
                val slug = arg.trim().lowercase(Locale.US)
                val skill = skills.firstOrNull { it.slug.equals(slug, ignoreCase = true) }
                    ?: return err(cmd, displayCwd, 1, "Skill not found: $slug. Available: ${skills.joinToString(", ") { it.slug }}")
                val output = SkillEngine.executeSkillScript(skill.scriptContent)
                ok(cmd, displayCwd, "SKILL ${skill.slug} v${skill.version}\n$output")
            }

            "test-skill" -> {
                val slug = arg.trim().lowercase(Locale.US)
                val skill = skills.firstOrNull { it.slug.equals(slug, ignoreCase = true) }
                    ?: return err(cmd, displayCwd, 1, "Skill not found: $slug")
                val res = SkillEngine.runTests(skill.scriptContent, skill.testSpecJson)
                SandboxCommandResult(
                    command = cmd,
                    cwd = displayCwd,
                    exitCode = if (res.passed) 0 else 1,
                    status = if (res.passed) "OK" else "ERROR",
                    output = res.details,
                    permissionLevel = PermissionLevel.L1_ANALYZE,
                )
            }

            "clear-scratch" -> {
                val scratch = File(sandboxRoot, "scratch")
                var count = 0
                scratch.listFiles().orEmpty().forEach { f ->
                    if (f.isFile && f.delete()) count++
                }
                ok(cmd, displayCwd, "Cleared $count temporary file(s) from scratch/.")
            }

            else -> err(
                cmd,
                displayCwd,
                127,
                "Unknown command '$verb'. Only allow-listed deterministic commands run here; type 'help'.",
            )
        }

        return result.copy(output = result.output.take(MAX_OUTPUT_CHARS))
    }

    private fun combineRel(cwd: String, sub: String): String {
        val c = cwd.trim('/')
        val s = sub.trim('/')
        return when {
            sub.startsWith("/") -> s
            c.isEmpty() -> s
            s.isEmpty() -> c
            else -> "$c/$s"
        }
    }

    private fun ok(cmd: String, cwd: String, out: String) =
        SandboxCommandResult(cmd, cwd, 0, "OK", out, PermissionLevel.L0_READ)

    private fun err(cmd: String, cwd: String, code: Int, out: String) =
        SandboxCommandResult(cmd, cwd, code, "ERROR", out, PermissionLevel.L1_ANALYZE)
}
