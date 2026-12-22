package com.example.core.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import com.example.core.common.Formatters
import com.example.data.local.database.AuthorizedFolderEntity
import com.example.data.local.database.IndexedFileEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.util.Locale

enum class FileSortOrder(val label: String) {
    NAME("NAME"),
    SIZE("SIZE"),
    DATE("DATE"),
    TYPE("TYPE"),
}

data class ScanProgress(
    val rootName: String,
    val scannedCount: Int,
    val newCount: Int,
    val skippedRestrictedCount: Int,
    val currentPath: String,
    val bytesIndexed: Long,
)

data class NativeDirEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val childCount: Int = 0,
    val extension: String = "",
    val mimeType: String = "application/octet-stream",
    val isRestricted: Boolean = false,
    val hasNoMediaHint: Boolean = false,
    val category: String = "OTHER",
)

data class NativeDirListing(
    val currentPath: String,
    val parentPath: String?,
    val entries: List<NativeDirEntry>,
    val isRestricted: Boolean = false,
    val hasNoMediaHint: Boolean = false,
    val error: String? = null,
)

object AllFilesAccessHelper {

    fun sharedStorageRoot(): File = Environment.getExternalStorageDirectory()

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun buildSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildFallbackSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** Android 11+ restricts Android/data and Android/obb even when All Files Access is granted. */
    fun isRestrictedAndroidPath(path: String): Boolean {
        val norm = path.replace('\\', '/').trimEnd('/').lowercase(Locale.US)
        return norm.endsWith("/android/data") ||
            norm.contains("/android/data/") ||
            norm.endsWith("/android/obb") ||
            norm.contains("/android/obb/")
    }

    fun hasNoMediaHint(dir: File): Boolean {
        return runCatching { File(dir, ".nomedia").exists() }.getOrDefault(false)
    }

    fun canonicalFileUri(file: File): String = Uri.fromFile(file).toString()

    fun isInsideRoot(file: File, root: File): Boolean {
        val canonFile = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        val canonRoot = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath).trimEnd('/')
        return canonFile == canonRoot || canonFile.startsWith("$canonRoot/")
    }
}

class FullStorageScanner(
    private val context: Context,
    private val safScanner: SafFileScanner,
) {

    suspend fun listDirectory(
        dir: File,
        sortOrder: FileSortOrder = FileSortOrder.NAME,
    ): NativeDirListing = withContext(Dispatchers.IO) {
        val root = AllFilesAccessHelper.sharedStorageRoot()
        val abs = dir.absolutePath
        val parent = dir.parentFile?.takeIf { AllFilesAccessHelper.isInsideRoot(it, root) }?.absolutePath
        if (AllFilesAccessHelper.isRestrictedAndroidPath(abs)) {
            return@withContext NativeDirListing(
                currentPath = abs,
                parentPath = parent,
                entries = emptyList(),
                isRestricted = true,
                error = "Android system restricts direct access to Android/data and Android/obb even with All Files Access.",
            )
        }
        val children = try {
            dir.listFiles()
        } catch (e: Exception) {
            return@withContext NativeDirListing(
                currentPath = abs,
                parentPath = parent,
                entries = emptyList(),
                error = "Cannot list folder: ${e.message ?: "permission denied"}",
            )
        } ?: return@withContext NativeDirListing(
            currentPath = abs,
            parentPath = parent,
            entries = emptyList(),
            error = "Directory unavailable or permission not granted.",
        )

        val entries = children.map { child ->
            currentCoroutineContext().ensureActive()
            val isDir = child.isDirectory
            val restricted = isDir && AllFilesAccessHelper.isRestrictedAndroidPath(child.absolutePath)
            val ext = if (isDir) "" else child.extension.lowercase(Locale.US)
            val mime = if (isDir) "inode/directory" else {
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            }
            val size = if (isDir && !restricted) estimateFolderSizeBounded(child, maxEntries = 250) else if (isDir) 0L else child.length()
            val count = if (isDir && !restricted) runCatching { child.list()?.size ?: 0 }.getOrDefault(0) else 0
            val cat = if (isDir) "FOLDER" else safScanner.classifyCategory(ext, mime).name
            NativeDirEntry(
                path = child.absolutePath,
                name = child.name,
                isDirectory = isDir,
                sizeBytes = size,
                lastModified = child.lastModified(),
                childCount = count,
                extension = ext,
                mimeType = mime,
                isRestricted = restricted,
                hasNoMediaHint = isDir && !restricted && AllFilesAccessHelper.hasNoMediaHint(child),
                category = cat,
            )
        }

        val sorted = sortEntries(entries, sortOrder)
        NativeDirListing(
            currentPath = abs,
            parentPath = parent,
            entries = sorted,
            hasNoMediaHint = AllFilesAccessHelper.hasNoMediaHint(dir),
        )
    }

    private fun estimateFolderSizeBounded(dir: File, maxEntries: Int): Long {
        var total = 0L
        var visited = 0
        val stack = ArrayDeque<File>()
        stack.addLast(dir)
        while (stack.isNotEmpty() && visited < maxEntries) {
            val cur = stack.removeLast()
            if (AllFilesAccessHelper.isRestrictedAndroidPath(cur.absolutePath)) continue
            val list = runCatching { cur.listFiles() }.getOrNull() ?: continue
            for (f in list) {
                visited++
                if (f.isFile) {
                    total += f.length()
                } else if (f.isDirectory && visited < maxEntries) {
                    stack.addLast(f)
                }
                if (visited >= maxEntries) break
            }
        }
        return total
    }

    private fun sortEntries(entries: List<NativeDirEntry>, order: FileSortOrder): List<NativeDirEntry> {
        val comparator = when (order) {
            FileSortOrder.NAME -> compareByDescending<NativeDirEntry> { it.isDirectory }.thenBy { it.name.lowercase(Locale.US) }
            FileSortOrder.SIZE -> compareByDescending<NativeDirEntry> { it.isDirectory }.thenByDescending { it.sizeBytes }
            FileSortOrder.DATE -> compareByDescending<NativeDirEntry> { it.isDirectory }.thenByDescending { it.lastModified }
            FileSortOrder.TYPE -> compareByDescending<NativeDirEntry> { it.isDirectory }.thenBy { it.extension }.thenBy { it.name.lowercase(Locale.US) }
        }
        return entries.sortedWith(comparator)
    }

    suspend fun scanNativeRoot(
        folder: AuthorizedFolderEntity,
        existingByUri: Map<String, IndexedFileEntity>,
        maxFilesPerScan: Int = 2500,
        onProgress: (ScanProgress) -> Unit = {},
    ): ScanBatchResult = withContext(Dispatchers.IO) {
        val rootPath = Uri.parse(folder.treeUri).path.orEmpty()
        val root = File(rootPath)
        if (!root.exists() || !root.isDirectory || !root.canRead()) {
            return@withContext ScanBatchResult(
                files = emptyList(),
                newCount = 0,
                modifiedCount = 0,
                removedCount = 0,
                errors = listOf("Cannot read shared storage root '$rootPath'."),
            )
        }

        val discovered = mutableListOf<IndexedFileEntity>()
        val seenUris = HashSet<String>()
        val errors = mutableListOf<String>()
        var newCount = 0
        var modifiedCount = 0
        var skippedRestricted = 0
        var bytesIndexed = 0L
        var lastEmit = 0L

        val stack = ArrayDeque<File>()
        stack.addLast(root)
        val rootPrefix = root.absolutePath.trimEnd('/')

        while (stack.isNotEmpty() && discovered.size < maxFilesPerScan) {
            currentCoroutineContext().ensureActive()
            val dir = stack.removeLast()
            val dirPath = dir.absolutePath
            if (AllFilesAccessHelper.isRestrictedAndroidPath(dirPath)) {
                skippedRestricted++
                continue
            }
            val list = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in list) {
                currentCoroutineContext().ensureActive()
                if (discovered.size >= maxFilesPerScan) break
                val name = child.name
                if (child.isDirectory) {
                    if (AllFilesAccessHelper.isRestrictedAndroidPath(child.absolutePath)) {
                        skippedRestricted++
                    } else if (!name.startsWith(".")) {
                        stack.addLast(child)
                    }
                    continue
                }
                if (!child.isFile || name == ".nomedia") continue

                val uriStr = AllFilesAccessHelper.canonicalFileUri(child)
                seenUris.add(uriStr)
                val size = child.length()
                val modified = child.lastModified()
                val ext = child.extension.lowercase(Locale.US)
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
                val rel = child.absolutePath.removePrefix(rootPrefix).trimStart('/')
                val existing = existingByUri[uriStr]
                val unchanged = existing != null &&
                    existing.sizeBytes == size &&
                    existing.lastModified == modified &&
                    existing.name == name

                if (existing == null) newCount++ else if (!unchanged) modifiedCount++

                val hash = if (unchanged && !existing?.sha256.isNullOrBlank()) {
                    existing!!.sha256
                } else {
                    computeSha256File(child, size)
                }

                val category = safScanner.classifyCategory(ext, mime)
                bytesIndexed += size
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
                        suggestedName = safScanner.suggestCleanFileName(name, category, modified),
                        suggestedFolder = category.suggestedFolder,
                        isExtracted = if (unchanged) existing?.isExtracted ?: false else false,
                        indexedAt = existing?.indexedAt ?: System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis(),
                        existsOnLastScan = true,
                    )
                )

                val now = System.currentTimeMillis()
                if (now - lastEmit >= 200L) {
                    lastEmit = now
                    onProgress(
                        ScanProgress(
                            rootName = folder.displayName,
                            scannedCount = discovered.size,
                            newCount = newCount,
                            skippedRestrictedCount = skippedRestricted,
                            currentPath = rel,
                            bytesIndexed = bytesIndexed,
                        )
                    )
                }
            }
        }

        if (skippedRestricted > 0) {
            errors.add("Skipped $skippedRestricted Android/data or Android/obb system-restricted folder(s).")
        }
        onProgress(
            ScanProgress(
                rootName = folder.displayName,
                scannedCount = discovered.size,
                newCount = newCount,
                skippedRestrictedCount = skippedRestricted,
                currentPath = "Complete",
                bytesIndexed = bytesIndexed,
            )
        )
        val removedCount = existingByUri.keys.count { it !in seenUris }
        ScanBatchResult(
            files = discovered,
            newCount = newCount,
            modifiedCount = modifiedCount,
            removedCount = removedCount,
            errors = errors,
        )
    }

    /** Fast MediaStore pass for images/video/audio/docs, deduped against native scan URIs. */
    suspend fun scanMediaStore(
        folderId: Long,
        existingByUri: Map<String, IndexedFileEntity>,
        maxFiles: Int = 1500,
    ): ScanBatchResult = withContext(Dispatchers.IO) {
        val discovered = mutableListOf<IndexedFileEntity>()
        val errors = mutableListOf<String>()
        var newCount = 0
        val rootPrefix = AllFilesAccessHelper.sharedStorageRoot().absolutePath.trimEnd('/')
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
        )
        val selection = "${MediaStore.Files.FileColumns.SIZE} > 0 AND (" +
            "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1, 2, 3, 6)" + // IMAGE, AUDIO, VIDEO, DOCUMENT
            " OR ${MediaStore.Files.FileColumns.MIME_TYPE} = ?)"
        val selectionArgs = arrayOf("application/pdf")

        try {
            val uri = MediaStore.Files.getContentUri("external")
            context.contentResolver.query(
                uri,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val nameIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val modIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                while (cursor.moveToNext() && discovered.size < maxFiles) {
                    currentCoroutineContext().ensureActive()
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    if (path.isNullOrBlank() || AllFilesAccessHelper.isRestrictedAndroidPath(path)) continue
                    val file = File(path)
                    val uriStr = AllFilesAccessHelper.canonicalFileUri(file)
                    if (uriStr in existingByUri) continue // Already indexed by native file scan
                    val name = (if (nameIdx >= 0) cursor.getString(nameIdx) else null) ?: file.name
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else file.length()
                    val mod = (if (modIdx >= 0) cursor.getLong(modIdx) else 0L) * 1000L
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                    val mime = (if (mimeIdx >= 0) cursor.getString(mimeIdx) else null) ?: "application/octet-stream"
                    val category = safScanner.classifyCategory(ext, mime)
                    val rel = path.removePrefix(rootPrefix).trimStart('/')
                    newCount++
                    discovered.add(
                        IndexedFileEntity(
                            folderId = folderId,
                            documentUri = uriStr,
                            name = name,
                            relativePath = rel,
                            extension = ext,
                            mimeType = mime,
                            sizeBytes = size,
                            lastModified = if (mod > 0L) mod else file.lastModified(),
                            sha256 = null, // MediaStore fast path skips hashing for speed
                            category = category.name,
                            suggestedName = safScanner.suggestCleanFileName(name, category, mod),
                            suggestedFolder = category.suggestedFolder,
                            existsOnLastScan = true,
                        )
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            errors.add("MediaStore fast-path error: ${e.message ?: "unavailable"}")
        }
        ScanBatchResult(discovered, newCount = newCount, modifiedCount = 0, removedCount = 0, errors = errors)
    }

    private suspend fun computeSha256File(file: File, sizeBytes: Long, maxAutoHashBytes: Long = 128L * 1024 * 1024): String? {
        if (sizeBytes <= 0L || sizeBytes > maxAutoHashBytes || !file.canRead()) return null
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            file.inputStream().use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buf)
                    if (read <= 0) break
                    md.update(buf, 0, read)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    fun inspectLiveNativeFile(uriString: String): Triple<Boolean, Long?, Long?> {
        val file = File(Uri.parse(uriString).path.orEmpty())
        return if (file.exists()) Triple(true, file.lastModified(), file.length()) else Triple(false, null, null)
    }

    suspend fun renameNativeFile(uriString: String, newName: String): ExecutionOutcome = withContext(Dispatchers.IO) {
        val file = File(Uri.parse(uriString).path.orEmpty())
        if (!file.exists()) return@withContext ExecutionOutcome(false, "File no longer exists.")
        val safeName = Formatters.sanitizeFileName(newName)
        val target = File(file.parentFile ?: return@withContext ExecutionOutcome(false, "Missing parent folder."), safeName)
        if (target.exists()) return@withContext ExecutionOutcome(false, "Target '$safeName' already exists (no silent overwrite).")
        val oldName = file.name
        if (file.renameTo(target)) {
            ExecutionOutcome(true, "Renamed '$oldName' → '$safeName'.", rollbackToken = oldName, canRollback = true)
        } else {
            ExecutionOutcome(false, "Filesystem refused rename of '$oldName'.")
        }
    }

    suspend fun createNativeFolder(parentUriString: String, folderName: String): ExecutionOutcome = withContext(Dispatchers.IO) {
        val parent = File(Uri.parse(parentUriString).path.orEmpty())
        val safeName = Formatters.sanitizeFileName(folderName)
        val target = File(parent, safeName)
        if (target.exists()) return@withContext ExecutionOutcome(false, "Folder '$safeName' already exists (no overwrite).")
        if (target.mkdirs()) {
            ExecutionOutcome(true, "Created folder '$safeName'.", rollbackToken = AllFilesAccessHelper.canonicalFileUri(target), canRollback = true)
        } else {
            ExecutionOutcome(false, "Filesystem refused folder creation.")
        }
    }

    suspend fun writeNativeTextArtifact(parentUriString: String, fileName: String, content: String): ExecutionOutcome =
        withContext(Dispatchers.IO) {
            val parent = File(Uri.parse(parentUriString).path.orEmpty())
            val safeName = Formatters.sanitizeFileName(fileName)
            var candidate = File(parent, safeName)
            if (candidate.exists()) {
                val base = safeName.substringBeforeLast('.')
                val ext = safeName.substringAfterLast('.', "txt")
                candidate = File(parent, "${base}_${System.currentTimeMillis() % 10000}.$ext")
            }
            try {
                candidate.outputStream().use { out ->
                    OutputStreamWriter(out, Charsets.UTF_8).use { it.write(content) }
                }
                ExecutionOutcome(
                    success = true,
                    message = "Saved '${candidate.name}' (${Formatters.bytes(candidate.length())}).",
                    rollbackToken = AllFilesAccessHelper.canonicalFileUri(candidate),
                    canRollback = true,
                )
            } catch (e: Exception) {
                ExecutionOutcome(false, "Write failed: ${e.message ?: "I/O error"}")
            }
        }

    suspend fun deleteNativeFile(uriString: String): ExecutionOutcome = withContext(Dispatchers.IO) {
        val file = File(Uri.parse(uriString).path.orEmpty())
        if (!file.exists()) return@withContext ExecutionOutcome(false, "File no longer exists.")
        val name = file.name
        if (file.delete()) {
            ExecutionOutcome(true, "Deleted '$name'. Deletion is permanent (cannot rollback).", canRollback = false)
        } else {
            ExecutionOutcome(false, "Filesystem refused deletion of '$name'.")
        }
    }
}
