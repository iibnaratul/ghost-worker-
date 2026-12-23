package com.example.core.storage

import com.example.data.local.database.AuthorizedFolderEntity
import com.example.data.local.database.IndexedFileEntity
import java.net.URLDecoder
import java.util.Locale

data class RootOverlapWarning(
    val parentFolderId: Long,
    val parentName: String,
    val parentPath: String,
    val childFolderId: Long,
    val childName: String,
    val childPath: String,
    val message: String,
)

/**
 * Pure-Kotlin SAF path normalizer, subtree matcher, overlap detector, and canonical file identity resolver.
 * Fixes:
 * - Authorizing `snaptube` or `SnapTube Audio` satisfies tasks targeting `Download/snaptube/snaptube audio`.
 * - Same physical file reached via overlapping SAF roots collapses to ONE canonical physical file.
 * - Handles URL-encoded document IDs, externalstorage primary:, raw:, and file:// URIs.
 */
object SafPathMatcher {

    fun decodeSafe(value: String): String {
        return try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }
    }

    /**
     * Extracts a normalized lowercase path such as `download/snaptube/snaptube audio`.
     */
    fun extractCanonicalPath(uriString: String, displayNameHint: String = ""): String {
        val raw = decodeSafe(uriString).trim()
        if (raw.isBlank()) return normalizeSegments(displayNameHint)

        if (raw.startsWith("file://", ignoreCase = true)) {
            val stripped = raw.removePrefix("file://")
                .replace(Regex("^/storage/emulated/\\d+/", RegexOption.IGNORE_CASE), "")
                .replace(Regex("^/sdcard/", RegexOption.IGNORE_CASE), "")
            return normalizeSegments(stripped)
        }

        // SAF document/tree URIs: prefer `/document/<docId>` if present, else `/tree/<treeId>`
        val docPart = when {
            raw.contains("/document/") -> raw.substringAfterLast("/document/").substringBefore('?')
            raw.contains("/tree/") -> raw.substringAfterLast("/tree/").substringBefore('?')
            else -> raw.substringAfterLast('/')
        }
        val decodedDoc = decodeSafe(docPart)
        val afterColon = when {
            decodedDoc.startsWith("raw:", ignoreCase = true) ->
                decodedDoc.removePrefix("raw:")
                    .replace(Regex("^/storage/emulated/\\d+/", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("^/sdcard/", RegexOption.IGNORE_CASE), "")
            decodedDoc.contains(':') -> decodedDoc.substringAfter(':')
            else -> decodedDoc
        }
        val normalized = normalizeSegments(afterColon)
        return when {
            normalized.isNotBlank() && !normalized.matches(Regex("^[0-9]+$")) -> normalized
            displayNameHint.isNotBlank() -> normalizeSegments(displayNameHint)
            else -> normalized
        }
    }

    fun extractDocumentId(uriString: String): String {
        val decoded = decodeSafe(uriString)
        return when {
            decoded.contains("/document/") -> decodeSafe(decoded.substringAfterLast("/document/").substringBefore('?'))
            decoded.contains("/tree/") -> decodeSafe(decoded.substringAfterLast("/tree/").substringBefore('?'))
            else -> decoded
        }
    }

    fun normalizeSegments(raw: String): String {
        return raw.replace('\\', '/')
            .split('/')
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() && it != "." }
            .joinToString("/")
    }

    /**
     * Returns true if an authorized SAF tree covers [targetPath].
     * Works for:
     * - Parent grant (`Download` covers `Download/snaptube/snaptube audio`)
     * - Mid-level grant (`snaptube` covers `Download/snaptube/snaptube audio`)
     * - Exact deepest grant (`SnapTube Audio` covers `Download/snaptube/snaptube audio`)
     */
    fun treeCoversTarget(treeUri: String, displayName: String, targetPath: String): Boolean {
        val targetNorm = normalizeSegments(targetPath)
        if (targetNorm.isBlank()) return true

        val treeNorm = extractCanonicalPath(treeUri, displayName)
        val dispNorm = normalizeSegments(displayName)
        val targetSegs = targetNorm.split('/').filter { it.isNotBlank() }
        val treeSegs = treeNorm.split('/').filter { it.isNotBlank() }

        if (treeNorm.isNotBlank()) {
            // Exact or ancestor
            if (targetNorm == treeNorm || targetNorm.startsWith("$treeNorm/")) return true
            // Subtree inside target (e.g. user authorized SnapTube Audio directly)
            if (treeNorm.startsWith("$targetNorm/") || treeNorm.endsWith("/$targetNorm")) return true
            // Any tail of tree matches prefix of target or vice versa (handles missing `Download/` prefix)
            val treeLast = treeSegs.lastOrNull()
            if (treeLast != null && treeLast.length >= 3 && treeLast in targetSegs) {
                return true
            }
        }

        if (dispNorm.length >= 3 && dispNorm in targetSegs) return true
        return false
    }

    /**
     * Picks the best covering authorized folder, preferring the deepest / most-specific match.
     */
    fun pickBestCoveringFolder(
        folders: List<AuthorizedFolderEntity>,
        targetPath: String,
    ): AuthorizedFolderEntity? {
        return folders
            .filter { treeCoversTarget(it.treeUri, it.displayName, targetPath) }
            .maxByOrNull { extractCanonicalPath(it.treeUri, it.displayName).length }
    }

    /**
     * Computes relative subpath inside [folder] for [targetPath] if it's a nested folder.
     * Example: folder = `download/snaptube`, target = `download/snaptube/snaptube audio` -> `snaptube audio`.
     */
    fun relativeSubpathInside(folder: AuthorizedFolderEntity, targetPath: String): String {
        val folderNorm = extractCanonicalPath(folder.treeUri, folder.displayName)
        val targetNorm = normalizeSegments(targetPath)
        if (folderNorm.isBlank() || targetNorm.isBlank()) return ""
        if (targetNorm == folderNorm) return ""
        if (targetNorm.startsWith("$folderNorm/")) {
            return targetNorm.removePrefix("$folderNorm/")
        }
        val fLast = folderNorm.substringAfterLast('/')
        val idx = targetNorm.split('/').indexOfFirst { it == fLast }
        if (idx >= 0) {
            val rest = targetNorm.split('/').drop(idx + 1).joinToString("/")
            if (rest.isNotBlank()) return rest
        }
        return ""
    }

    /**
     * Detects parent/child overlapping authorized roots (e.g. `snaptube` and `SnapTube Audio`).
     */
    fun detectOverlappingRoots(folders: List<AuthorizedFolderEntity>): List<RootOverlapWarning> {
        val withPaths = folders.map { it to extractCanonicalPath(it.treeUri, it.displayName) }
        val warnings = mutableListOf<RootOverlapWarning>()
        for ((parent, pPath) in withPaths) {
            if (pPath.isBlank()) continue
            for ((child, cPath) in withPaths) {
                if (parent.id == child.id || cPath.isBlank()) continue
                if (cPath.startsWith("$pPath/") && cPath != pPath) {
                    warnings.add(
                        RootOverlapWarning(
                            parentFolderId = parent.id,
                            parentName = parent.displayName,
                            parentPath = pPath,
                            childFolderId = child.id,
                            childName = child.displayName,
                            childPath = cPath,
                            message = "${child.displayName} is inside ${parent.displayName} — indexing once (keep deepest root to avoid overlap).",
                        )
                    )
                }
            }
        }
        return warnings
    }

    /**
     * Canonical physical identity key for an indexed file.
     * Collapses the SAME physical file reached through overlapping SAF roots into ONE key.
     */
    fun canonicalFileKey(file: IndexedFileEntity): String {
        val docPath = extractCanonicalPath(file.documentUri, file.relativePath.ifBlank { file.name })
        if (docPath.contains('/') && !docPath.matches(Regex("^[0-9]+$"))) {
            return "path:$docPath"
        }
        // Fallback when provider gives opaque numeric ID: combine lowercase name + exact size + rounded mtime
        val normName = file.name.trim().lowercase(Locale.US)
        val bucketMod = file.lastModified / 2000L
        return "meta:$normName|${file.sizeBytes}|$bucketMod"
    }

    /**
     * Deduplicates overlapping-root entries representing the exact same physical file.
     * Keeps the entry with the shorter relative path (i.e. from the deepest authorized root) or existing SHA-256.
     */
    fun dedupeCanonicalFiles(files: List<IndexedFileEntity>): List<IndexedFileEntity> {
        if (files.size <= 1) return files
        val grouped = files.groupBy { canonicalFileKey(it) }
        return grouped.values.map { entries ->
            entries.sortedWith(
                compareByDescending<IndexedFileEntity> { !it.sha256.isNullOrBlank() }
                    .thenBy { it.relativePath.length }
                    .thenByDescending { it.updatedAt }
            ).first()
        }
    }

    /**
     * Returns IDs of entries that are overlapping-root mirrors of another indexed entry.
     * Duplicate delete operations must NEVER treat these as independent duplicates.
     */
    fun findOverlappingMirrorIds(files: List<IndexedFileEntity>): Set<Long> {
        val grouped = files.groupBy { canonicalFileKey(it) }
        val mirrors = mutableSetOf<Long>()
        for (entries in grouped.values) {
            if (entries.size > 1) {
                entries.forEach { mirrors.add(it.id) }
            }
        }
        return mirrors
    }
}
