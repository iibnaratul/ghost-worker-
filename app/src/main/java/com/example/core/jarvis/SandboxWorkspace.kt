package com.example.core.jarvis

import android.content.Context
import com.example.domain.model.JarvisSandboxEntry
import java.io.File
import java.net.URLDecoder

/**
 * App-private Jarvis sandbox workspace:
 *   filesDir/jarvis_sandbox/
 *     skills/
 *     scripts/
 *     memory_exports/
 *     logs/
 *     scratch/
 *
 * Strictly confined inside [rootDir]. Blocks traversal (`..`, `%2e%2e`) and symlinks outside root.
 */
class SandboxWorkspace(context: Context) {

    val rootDir: File = File(context.filesDir, "jarvis_sandbox").also { ensureLayout(it) }

    companion object {
        val SUBDIRS = listOf("skills", "scripts", "memory_exports", "logs", "scratch")

        fun ensureLayout(root: File) {
            if (!root.exists()) root.mkdirs()
            SUBDIRS.forEach { name ->
                val d = File(root, name)
                if (!d.exists()) d.mkdirs()
            }
            val readme = File(root, "README.txt")
            if (!readme.exists()) {
                readme.writeText(
                    "GHOST//WORKER JARVIS SANDBOX\n" +
                        "Strictly app-private workspace. No root access. No network access.\n" +
                        "Subdirs: skills/, scripts/, memory_exports/, logs/, scratch/\n"
                )
            }
        }

        fun resolveConfined(root: File, relativePath: String): File? {
            val decoded = runCatching { URLDecoder.decode(relativePath, "UTF-8") }.getOrDefault(relativePath)
            val cleaned = decoded.replace('\\', '/').trim().removePrefix("/")
            if (cleaned.contains("..") || cleaned.contains('\u0000')) return null
            val candidate = if (cleaned.isEmpty() || cleaned == ".") root else File(root, cleaned)
            val rootCanon = runCatching { root.canonicalPath }.getOrNull() ?: return null
            val candCanon = runCatching { candidate.canonicalPath }.getOrNull() ?: return null
            return if (candCanon == rootCanon || candCanon.startsWith("$rootCanon/")) candidate else null
        }

        fun listEntries(root: File, relativePath: String): List<JarvisSandboxEntry> {
            val dir = resolveConfined(root, relativePath) ?: return emptyList()
            if (!dir.exists() || !dir.isDirectory) return emptyList()
            val rootCanon = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)
            return dir.listFiles().orEmpty()
                .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                .map { f ->
                    val rel = f.canonicalPath.removePrefix(rootCanon).trimStart('/')
                    JarvisSandboxEntry(
                        name = f.name,
                        relativePath = rel,
                        isDirectory = f.isDirectory,
                        sizeBytes = if (f.isFile) f.length() else 0L,
                        lastModified = f.lastModified(),
                    )
                }
        }

        fun dirSizeBytes(dir: File): Long {
            if (!dir.exists()) return 0L
            return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
    }
}
