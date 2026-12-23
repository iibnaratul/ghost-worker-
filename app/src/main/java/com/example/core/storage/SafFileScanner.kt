package com.example.core.storage

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.documentfile.provider.DocumentFile
import com.example.core.common.Formatters
import com.example.data.local.database.AuthorizedFolderEntity
import com.example.data.local.database.IndexedFileEntity
import com.example.domain.model.DeviceHardwareSnapshot
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.FileCategory
import com.example.domain.model.StorageBreakdownItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.util.Locale

data class ScanBatchResult(
    val files: List<IndexedFileEntity>,
    val newCount: Int,
    val modifiedCount: Int,
    val removedCount: Int,
    val errors: List<String>,
)

data class ExecutionOutcome(
    val success: Boolean,
    val message: String,
    val rollbackToken: String? = null,
    val canRollback: Boolean = false,
)

class SafFileScanner(private val context: Context) {

    fun classifyCategory(extension: String, mimeType: String): FileCategory {
        val ext = extension.lowercase(Locale.US)
        val mime = mimeType.lowercase(Locale.US)
        return when {
            ext == "pdf" || mime == "application/pdf" -> FileCategory.PDF
            ext in setOf("txt", "md", "markdown", "doc", "docx", "rtf", "odt") -> FileCategory.DOCUMENT
            ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "bmp", "svg") || mime.startsWith("image/") -> FileCategory.IMAGE
            ext in setOf("mp4", "mkv", "mov", "avi", "webm") || mime.startsWith("video/") -> FileCategory.VIDEO
            ext in setOf("mp3", "wav", "flac", "ogg", "m4a", "aac", "opus") || mime.startsWith("audio/") -> FileCategory.AUDIO
            ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2") -> FileCategory.ARCHIVE
            ext in setOf("kt", "java", "py", "js", "ts", "c", "cpp", "h", "rs", "go", "sh", "xml", "html", "css", "yaml", "yml", "toml", "gradle") -> FileCategory.CODE
            ext in setOf("csv", "json", "tsv", "sql", "db", "sqlite", "gguf") -> FileCategory.DATA
            ext in setOf("apk", "aab", "xapk") -> FileCategory.INSTALLER
            else -> FileCategory.OTHER
        }
    }

    fun suggestCleanFileName(originalName: String, category: FileCategory, lastModified: Long): String? {
        val dotIdx = originalName.lastIndexOf('.')
        val base = if (dotIdx > 0) originalName.substring(0, dotIdx) else originalName
        val ext = if (dotIdx > 0) originalName.substring(dotIdx).lowercase(Locale.US) else ""
        val messy = Regex("(\\s{2,}|_copy\\b|\\(\\d+\\)|^IMG_\\d{8}_\\d+|^VID_\\d{8}_\\d+|^Screenshot_\\d+|[^a-zA-Z0-9._-])")
        if (!messy.containsMatchIn(base) && base.length <= 42) return null

        val cleaned = base
            .replace(Regex("[^a-zA-Z0-9]+"), "_")
            .trim('_')
            .lowercase(Locale.US)
            .take(36)
            .ifBlank { category.label.lowercase(Locale.US) }

        val datePrefix = Formatters.dateOnly(lastModified).replace("-", "")
        val suggestion = if (cleaned.startsWith(datePrefix)) {
            "$cleaned$ext"
        } else {
            "${datePrefix}_$cleaned$ext"
        }
        return suggestion.takeIf { it != originalName }
    }

    /**
     * Streams file bytes in 64KB chunks to compute SHA-256 without loading large files into RAM.
     * Caps automatic hashing at 128MB to keep 8GB devices responsive during bulk scans.
     */
    suspend fun computeSha256(uri: Uri, sizeBytes: Long, maxAutoHashBytes: Long = 128L * 1024 * 1024): String? =
        withContext(Dispatchers.IO) {
            if (sizeBytes <= 0L || sizeBytes > maxAutoHashBytes) return@withContext null
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                    }
                    digest.digest().joinToString("") { "%02x".format(it) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }
        }

    suspend fun scanFolder(
        folder: AuthorizedFolderEntity,
        existingByUri: Map<String, IndexedFileEntity>,
        maxFilesPerScan: Int = 500,
    ): ScanBatchResult = withContext(Dispatchers.IO) {
        val treeUri = Uri.parse(folder.treeUri)
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext ScanBatchResult(
                files = emptyList(),
                newCount = 0,
                modifiedCount = 0,
                removedCount = 0,
                errors = listOf("Unable to resolve SAF tree URI for ${folder.displayName}."),
            )

        if (!root.canRead()) {
            return@withContext ScanBatchResult(
                files = emptyList(),
                newCount = 0,
                modifiedCount = 0,
                removedCount = 0,
                errors = listOf("Read permission revoked or unavailable for ${folder.displayName}."),
            )
        }

        val discovered = mutableListOf<IndexedFileEntity>()
        val seenUris = HashSet<String>()
        val errors = mutableListOf<String>()
        var newCount = 0
        var modifiedCount = 0

        suspend fun traverse(dir: DocumentFile, prefix: String, depth: Int) {
            if (depth > 6 || discovered.size >= maxFilesPerScan) return
            val children = try {
                dir.listFiles()
            } catch (e: Exception) {
                errors.add("Cannot list $prefix: ${e.message ?: "unknown SAF error"}")
                return
            }
            for (doc in children) {
                currentCoroutineContext().ensureActive()
                if (discovered.size >= maxFilesPerScan) break
                val name = doc.name ?: continue
                if (name.startsWith(".")) continue
                val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                if (doc.isDirectory) {
                    traverse(doc, rel, depth + 1)
                } else if (doc.isFile) {
                    val uriStr = doc.uri.toString()
                    seenUris.add(uriStr)
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                    val mime = doc.type ?: "application/octet-stream"
                    val size = doc.length()
                    val modified = doc.lastModified()
                    val existing = existingByUri[uriStr]
                    val unchanged = existing != null &&
                        existing.sizeBytes == size &&
                        existing.lastModified == modified &&
                        existing.name == name

                    if (existing == null) {
                        newCount++
                    } else if (!unchanged) {
                        modifiedCount++
                    }

                    val hash = if (unchanged && !existing?.sha256.isNullOrBlank()) {
                        existing!!.sha256
                    } else {
                        computeSha256(doc.uri, size)
                    }
                    val category = classifyCategory(ext, mime)
                    discovered.add(
                        IndexedFileEntity(
                            id = existing?.id ?: 0,
                            folderId = folder.id,
                            documentUri = uriStr,
                            name = name,
                            relativePath = rel,
                            extension = ext,
                            mimeType = mime,
                            sizeBytes = size,
                            lastModified = modified,
                            sha256 = hash,
                            category = category.name,
                            suggestedName = suggestCleanFileName(name, category, modified),
                            suggestedFolder = category.suggestedFolder,
                            isExtracted = if (unchanged) existing?.isExtracted ?: false else false,
                            indexedAt = existing?.indexedAt ?: System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis(),
                            existsOnLastScan = true,
                        )
                    )
                }
            }
        }

        traverse(root, "", 0)
        val removedCount = existingByUri.keys.count { it !in seenUris }
        ScanBatchResult(
            files = discovered,
            newCount = newCount,
            modifiedCount = modifiedCount,
            removedCount = removedCount,
            errors = errors,
        )
    }

    fun inspectLiveDocument(uriString: String): Triple<Boolean, Long?, Long?> {
        return try {
            val uri = Uri.parse(uriString)
            val doc = DocumentFile.fromSingleUri(context, uri)
            if (doc != null && doc.exists()) {
                Triple(true, doc.lastModified(), doc.length())
            } else {
                Triple(false, null, null)
            }
        } catch (_: Exception) {
            Triple(false, null, null)
        }
    }

    suspend fun renameDocument(uriString: String, newName: String): ExecutionOutcome =
        withContext(Dispatchers.IO) {
            try {
                val uri = Uri.parse(uriString)
                val doc = DocumentFile.fromSingleUri(context, uri)
                    ?: return@withContext ExecutionOutcome(false, "Cannot open SAF document.")
                val originalName = doc.name ?: return@withContext ExecutionOutcome(false, "Missing original filename.")
                if (originalName == newName) {
                    return@withContext ExecutionOutcome(false, "Target name matches current filename.")
                }
                val safeName = Formatters.sanitizeFileName(newName)
                val renamed = doc.renameTo(safeName)
                if (renamed) {
                    ExecutionOutcome(
                        success = true,
                        message = "Renamed '$originalName' → '$safeName'.",
                        rollbackToken = originalName,
                        canRollback = true,
                    )
                } else {
                    ExecutionOutcome(false, "Document provider refused rename (conflict or read-only SAF tree).")
                }
            } catch (e: Exception) {
                ExecutionOutcome(false, "Rename failed: ${e.message ?: "SAF error"}")
            }
        }

    suspend fun createFolder(treeUriString: String, folderName: String): ExecutionOutcome =
        withContext(Dispatchers.IO) {
            try {
                val root = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))
                    ?: return@withContext ExecutionOutcome(false, "Cannot access authorized folder tree.")
                val safeName = Formatters.sanitizeFileName(folderName)
                val existing = root.findFile(safeName)
                if (existing != null && existing.isDirectory) {
                    return@withContext ExecutionOutcome(false, "Folder '$safeName' already exists (no overwrite).")
                }
                val created = root.createDirectory(safeName)
                    ?: return@withContext ExecutionOutcome(false, "Provider refused folder creation.")
                ExecutionOutcome(
                    success = true,
                    message = "Created folder '$safeName'.",
                    rollbackToken = created.uri.toString(),
                    canRollback = true,
                )
            } catch (e: Exception) {
                ExecutionOutcome(false, "Create folder failed: ${e.message ?: "SAF error"}")
            }
        }

    fun readAudioMetadata(uriString: String): Triple<String?, String?, String?> {
        val mmr = android.media.MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, Uri.parse(uriString))
            val title = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
            val artist = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
            // No universal language metadata key on all API levels; genre occasionally hints language
            val genre = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_GENRE)
            Triple(title, artist, genre)
        } catch (_: Exception) {
            Triple(null, null, null)
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun resolveNestedDir(root: DocumentFile, relativePath: String, createMissing: Boolean): DocumentFile? {
        val parts = relativePath.replace('\\', '/').split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." }
        var cur: DocumentFile = root
        for (part in parts) {
            val safePart = Formatters.sanitizeFileName(part).ifBlank { part }
            val existing = cur.findFile(part)?.takeIf { it.isDirectory }
                ?: cur.findFile(safePart)?.takeIf { it.isDirectory }
            cur = existing
                ?: (if (createMissing) cur.createDirectory(safePart) else null)
                ?: return null
        }
        return cur
    }

    /**
     * Moves a SAF document into [subfolderName] (supports nested path like `SnapTube Audio/Bangla`)
     * under [treeUriString] using DocumentsContract.moveDocument.
     * Resolves the real source parent document URI for files inside nested folders.
     * Never silently overwrites: resolves name collisions by appending a numeric suffix when needed.
     */
    suspend fun moveDocumentIntoSubfolder(
        treeUriString: String,
        docUriString: String,
        subfolderName: String,
        sourceRelativePath: String = "",
    ): ExecutionOutcome = withContext(Dispatchers.IO) {
        try {
            val treeUri = Uri.parse(treeUriString)
            val root = DocumentFile.fromTreeUri(context, treeUri)
                ?: return@withContext ExecutionOutcome(false, "Cannot access authorized SAF folder tree.")
            val destDir = resolveNestedDir(root, subfolderName.ifBlank { "Music" }, createMissing = true)
                ?: return@withContext ExecutionOutcome(false, "Provider refused creating '$subfolderName/' folder.")

            val srcDocUri = Uri.parse(docUriString)
            val srcDoc = DocumentFile.fromSingleUri(context, srcDocUri)
                ?: return@withContext ExecutionOutcome(false, "Source file handle unavailable.")
            if (!srcDoc.exists()) {
                return@withContext ExecutionOutcome(false, "Source file no longer exists.")
            }
            val fileName = srcDoc.name ?: "file"

            // Skip if file already lives inside destination folder
            if (destDir.findFile(fileName)?.uri?.toString() == docUriString) {
                return@withContext ExecutionOutcome(true, "'$fileName' is already inside $subfolderName/.", canRollback = false)
            }

            // Collision protection: never overwrite silently
            val existingSameName = destDir.findFile(fileName)
            var renamedNote = ""
            if (existingSameName != null) {
                val base = fileName.substringBeforeLast('.', fileName)
                val ext = fileName.substringAfterLast('.', "")
                val suffix = System.currentTimeMillis() % 10_000
                val uniqueName = if (ext.isNotBlank() && ext != fileName) "${base}_$suffix.$ext" else "${base}_$suffix"
                if (!srcDoc.renameTo(uniqueName)) {
                    return@withContext ExecutionOutcome(
                        false,
                        "Skipped '$fileName': name collision in $subfolderName/ and provider refused rename (no overwrite)."
                    )
                }
                renamedNote = " (renamed to $uniqueName to avoid overwrite)"
            }

            // Resolve true source parent URI (supports files living in nested subfolders like SnapTube Audio/)
            val relParent = sourceRelativePath.replace('\\', '/').substringBeforeLast('/', "")
                .takeIf { sourceRelativePath.contains('/') }
                .orEmpty()
            val parentDocUri = if (relParent.isNotBlank()) {
                resolveNestedDir(root, relParent, createMissing = false)?.uri
            } else {
                null
            } ?: run {
                val rootDocId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
                android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            }

            val movedUri = android.provider.DocumentsContract.moveDocument(
                context.contentResolver,
                srcDoc.uri,
                parentDocUri,
                destDir.uri,
            )
            if (movedUri != null) {
                val rollback = "${movedUri}|${destDir.uri}|$parentDocUri"
                ExecutionOutcome(
                    success = true,
                    message = "Moved '$fileName' → $subfolderName/$renamedNote",
                    rollbackToken = rollback,
                    canRollback = true,
                )
            } else {
                ExecutionOutcome(
                    success = false,
                    message = "Provider refused SAF move for '$fileName'. No file was deleted or overwritten.",
                    canRollback = false,
                )
            }
        } catch (e: UnsupportedOperationException) {
            ExecutionOutcome(false, "This Android document provider does not support SAF moveDocument.")
        } catch (e: Exception) {
            ExecutionOutcome(false, "Move failed: ${e.message ?: "SAF error"}")
        }
    }

    suspend fun rollbackMoveDocument(rollbackToken: String): ExecutionOutcome = withContext(Dispatchers.IO) {
        try {
            val parts = rollbackToken.split('|')
            if (parts.size != 3) {
                return@withContext ExecutionOutcome(false, "Invalid move rollback metadata.")
            }
            val movedUri = Uri.parse(parts[0])
            val currentParentUri = Uri.parse(parts[1])
            val originalParentUri = Uri.parse(parts[2])
            val restored = android.provider.DocumentsContract.moveDocument(
                context.contentResolver,
                movedUri,
                currentParentUri,
                originalParentUri,
            )
            if (restored != null) {
                ExecutionOutcome(true, "Moved file back to original folder.", canRollback = false)
            } else {
                ExecutionOutcome(false, "Document provider refused moving file back.")
            }
        } catch (e: Exception) {
            ExecutionOutcome(false, "Undo move failed: ${e.message ?: "SAF error"}")
        }
    }

    suspend fun writeTextArtifact(
        treeUriString: String,
        fileName: String,
        content: String,
        mimeType: String = "text/plain",
    ): ExecutionOutcome = withContext(Dispatchers.IO) {
        try {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))
                ?: return@withContext ExecutionOutcome(false, "Cannot access authorized folder tree.")
            val safeName = Formatters.sanitizeFileName(fileName)
            val candidateName = if (root.findFile(safeName) != null) {
                val base = safeName.substringBeforeLast('.')
                val ext = safeName.substringAfterLast('.', "txt")
                "${base}_${System.currentTimeMillis() % 10000}.$ext"
            } else safeName

            val created = root.createFile(mimeType, candidateName)
                ?: return@withContext ExecutionOutcome(false, "Provider refused file creation.")
            context.contentResolver.openOutputStream(created.uri)?.use { out ->
                OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                    writer.write(content)
                }
            } ?: return@withContext ExecutionOutcome(false, "Unable to open output stream for '$candidateName'.")

            ExecutionOutcome(
                success = true,
                message = "Saved '$candidateName' (${Formatters.bytes(content.toByteArray().size.toLong())}).",
                rollbackToken = created.uri.toString(),
                canRollback = true,
            )
        } catch (e: Exception) {
            ExecutionOutcome(false, "Write failed: ${e.message ?: "SAF error"}")
        }
    }

    suspend fun deleteDocument(uriString: String): ExecutionOutcome = withContext(Dispatchers.IO) {
        try {
            val doc = DocumentFile.fromSingleUri(context, Uri.parse(uriString))
                ?: return@withContext ExecutionOutcome(false, "Document handle unavailable.")
            val name = doc.name ?: "file"
            val deleted = doc.delete()
            if (deleted) {
                ExecutionOutcome(
                    success = true,
                    message = "Deleted '$name'. Android SAF deletion is permanent (cannot rollback).",
                    canRollback = false,
                )
            } else {
                ExecutionOutcome(false, "Provider refused deletion of '$name'.")
            }
        } catch (e: Exception) {
            ExecutionOutcome(false, "Delete failed: ${e.message ?: "SAF error"}")
        }
    }

    fun getDeviceHardwareSnapshot(): DeviceHardwareSnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val dataStat = try {
            StatFs(Environment.getDataDirectory().path)
        } catch (_: Exception) {
            null
        }
        val totalStorage = dataStat?.totalBytes ?: 0L
        val freeStorage = dataStat?.availableBytes ?: 0L
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val abis = Build.SUPPORTED_ABIS.joinToString(",")
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { Build.SOC_MODEL }.getOrDefault("").orEmpty()
        } else {
            ""
        }
        return DeviceHardwareSnapshot(
            totalRamBytes = memInfo.totalMem,
            availableRamBytes = memInfo.availMem,
            lowMemory = memInfo.lowMemory,
            totalStorageBytes = totalStorage,
            freeStorageBytes = freeStorage,
            cpuAbi = abi,
            coreCount = Runtime.getRuntime().availableProcessors(),
            socModel = soc,
            hardware = Build.HARDWARE.orEmpty(),
            supportedAbis = abis,
        )
    }

    /**
     * Finds TRUE duplicate clusters only:
     * Deduplicates entries representing the exact same physical file across overlapping roots first,
     * so authorizing both `snaptube` and `SnapTube Audio` NEVER reports 500 false duplicates.
     */
    fun findDuplicateGroups(files: List<IndexedFileEntity>): List<DuplicateGroup> {
        val uniquePhysical = SafPathMatcher.dedupeCanonicalFiles(files)
        return uniquePhysical
            .filter { !it.sha256.isNullOrBlank() && it.sizeBytes > 0L }
            .groupBy { it.sha256!! }
            .filter { (_, group) -> group.size >= 2 }
            .map { (hash, group) ->
                val size = group.first().sizeBytes
                DuplicateGroup(
                    sha256 = hash,
                    sizeBytes = size,
                    fileCount = group.size,
                    totalWastedBytes = size * (group.size - 1),
                    fileNames = group.map { it.name },
                    fileIds = group.map { it.id },
                    filePaths = group.map { it.relativePath.ifBlank { it.name } },
                )
            }
            .sortedByDescending { it.totalWastedBytes }
    }

    fun computeStorageBreakdown(files: List<IndexedFileEntity>): List<StorageBreakdownItem> {
        val uniquePhysical = SafPathMatcher.dedupeCanonicalFiles(files)
        return uniquePhysical
            .groupBy { runCatching { FileCategory.valueOf(it.category) }.getOrDefault(FileCategory.OTHER) }
            .map { (cat, list) ->
                StorageBreakdownItem(
                    category = cat,
                    count = list.size,
                    bytes = list.sumOf { it.sizeBytes },
                )
            }
            .sortedByDescending { it.bytes }
    }

    fun resolveTreeDisplayName(treeUri: Uri): String {
        val doc = DocumentFile.fromTreeUri(context, treeUri)
        return doc?.name?.takeIf { it.isNotBlank() }
            ?: treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "Selected Folder" }
            ?: "Selected Folder"
    }
}
