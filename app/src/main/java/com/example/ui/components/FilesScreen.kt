package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.Formatters
import com.example.core.storage.FileSortOrder
import com.example.core.storage.NativeDirEntry
import com.example.core.storage.NativeDirListing
import com.example.core.storage.RootOverlapWarning
import com.example.core.storage.SafPathMatcher
import com.example.core.storage.ScanProgress
import com.example.data.local.database.AuthorizedFolderEntity
import com.example.data.local.database.IndexedFileEntity
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.FileCategory
import com.example.ui.theme.DotMatrixDivider
import com.example.ui.theme.GhostActionButton
import com.example.ui.theme.GhostChipButton
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SectionHeader
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberDim
import com.example.ui.theme.SignalBadge
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalGreenDim
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SurfacePanel
import com.example.ui.theme.SurfaceVoid
import java.util.Locale

private enum class FilesViewMode { INDEX, BROWSER }

@Composable
fun FilesScreen(
    folders: List<AuthorizedFolderEntity>,
    files: List<IndexedFileEntity>,
    duplicates: List<DuplicateGroup>,
    isScanning: Boolean,
    scanProgress: ScanProgress?,
    allFilesAccessGranted: Boolean,
    nativeDirListing: NativeDirListing?,
    nativeSortOrder: FileSortOrder,
    onRequestAllFilesAccess: () -> Unit,
    onPickFolder: () -> Unit,
    onRevokeFolder: (AuthorizedFolderEntity) -> Unit,
    onScanAll: () -> Unit,
    onCancelScan: () -> Unit,
    onBrowseNativeDir: (String) -> Unit,
    onNavigateUpNative: () -> Unit,
    onSetNativeSort: (FileSortOrder) -> Unit,
    onExtractNative: (NativeDirEntry) -> Unit,
    onProposeRenameNative: (NativeDirEntry, String) -> Unit,
    onProposeDeleteNative: (NativeDirEntry) -> Unit,
    onExtractFile: (IndexedFileEntity) -> Unit,
    onProposeRename: (IndexedFileEntity, String) -> Unit,
    onProposeDelete: (IndexedFileEntity) -> Unit,
    onGenerateReport: () -> Unit,
    overlappingRoots: List<RootOverlapWarning> = emptyList(),
    rawIndexCount: Int = files.size,
    getPermissionLabel: (String) -> String = { if (it.startsWith("file://")) "ALL FILES" else "SAF" },
    onKeepDeepestRoot: (RootOverlapWarning) -> Unit = {},
) {
    var mode by remember(allFilesAccessGranted) {
        mutableStateOf(if (allFilesAccessGranted) FilesViewMode.BROWSER else FilesViewMode.INDEX)
    }
    var query by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("ALL") }
    var indexSort by remember { mutableStateOf(FileSortOrder.DATE) }
    var showDuplicatesOnly by remember { mutableStateOf(false) }
    var selectedFile by remember { mutableStateOf<IndexedFileEntity?>(null) }
    var selectedNativeEntry by remember { mutableStateOf<NativeDirEntry?>(null) }
    var renameText by remember { mutableStateOf("") }

    val duplicateIds = remember(duplicates) { duplicates.flatMap { it.fileIds }.toSet() }
    val filteredFiles = remember(files, query, selectedFilter, showDuplicatesOnly, duplicateIds, indexSort) {
        val base = files.filter { f ->
            val matchQuery = query.isBlank() ||
                f.name.contains(query, ignoreCase = true) ||
                f.relativePath.contains(query, ignoreCase = true) ||
                f.extension.contains(query, ignoreCase = true)
            val matchCat = selectedFilter == "ALL" || f.category == selectedFilter
            val matchDup = !showDuplicatesOnly || f.id in duplicateIds
            matchQuery && matchCat && matchDup
        }
        when (indexSort) {
            FileSortOrder.NAME -> base.sortedBy { it.name.lowercase(Locale.US) }
            FileSortOrder.SIZE -> base.sortedByDescending { it.sizeBytes }
            FileSortOrder.DATE -> base.sortedByDescending { it.lastModified }
            FileSortOrder.TYPE -> base.sortedWith(compareBy({ it.extension }, { it.name.lowercase(Locale.US) }))
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Bilingual All Files Access (ZArchiver-model) card
        item {
            GhostPanel(
                borderColor = if (allFilesAccessGranted) SignalGreen else SignalCyan,
                backgroundColor = if (allFilesAccessGranted) SignalGreenDim else SurfacePanel,
                padding = 12.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Outlined.Storage,
                            contentDescription = "All Files Access",
                            tint = if (allFilesAccessGranted) SignalGreen else SignalCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "ALL FILES ACCESS",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (allFilesAccessGranted) SignalGreen else GlyphWhite,
                        )
                    }
                    SignalBadge(
                        text = if (allFilesAccessGranted) "GRANTED" else "NOT GRANTED",
                        color = if (allFilesAccessGranted) SignalGreen else SignalAmber,
                        backgroundColor = SurfaceVoid,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (allFilesAccessGranted) {
                        "Full shared storage browsing is active (offline only). Android/data & Android/obb stay system-restricted."
                    } else {
                        "EN: Grant 'All files access' to browse & index shared storage like ZArchiver. Zero cloud upload.\n" +
                            "BN: ZArchiver-এর মতো পুরো স্টোরেজ ব্রাউজ ও ইনডেক্স করতে 'All files access' দিন। সব কাজ অফলাইনেই হবে।"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = GlyphGrey,
                )
                if (!allFilesAccessGranted) {
                    Spacer(Modifier.height(8.dp))
                    GhostActionButton(
                        label = "GRANT ALL FILES ACCESS",
                        onClick = onRequestAllFilesAccess,
                        primary = true,
                        modifier = Modifier.fillMaxWidth().testTag("files_grant_all_access"),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Note: Personal/sideloaded build. Google Play restricts MANAGE_EXTERNAL_STORAGE to file-manager-category apps. SAF multi-folder fallback stays available below.",
                    style = MaterialTheme.typography.labelSmall,
                    color = GlyphDim,
                )
            }
        }

        // Live scan progress + cancel control
        if (isScanning || scanProgress != null) {
            item {
                GhostPanel(borderColor = SignalCyan, padding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "SCANNING ${scanProgress?.rootName?.uppercase() ?: "STORAGE"}",
                            style = MaterialTheme.typography.labelLarge,
                            color = SignalCyan,
                        )
                        TextButton(
                            onClick = onCancelScan,
                            modifier = Modifier.testTag("files_cancel_scan"),
                        ) {
                            Text("CANCEL", style = MaterialTheme.typography.labelLarge, color = SignalRed)
                        }
                    }
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = SignalCyan,
                        trackColor = HairlineBorder,
                    )
                    if (scanProgress != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${scanProgress.scannedCount} files (+${scanProgress.newCount} new) · ${Formatters.bytes(scanProgress.bytesIndexed)} · ${scanProgress.skippedRestrictedCount} restricted skipped",
                            style = MaterialTheme.typography.labelSmall,
                            color = GlyphWhite,
                        )
                        Text(
                            text = scanProgress.currentPath,
                            style = MaterialTheme.typography.labelSmall,
                            color = GlyphDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Authorized Roots (All Files + multiple SAF trees)
        item {
            SectionHeader(title = "AUTHORIZED ROOTS", meta = "${folders.size} MOUNTED")
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostActionButton(
                    label = "+ GRANT SAF",
                    onClick = onPickFolder,
                    primary = folders.isEmpty() && !allFilesAccessGranted,
                    modifier = Modifier.weight(1f).testTag("files_grant_folder"),
                )
                GhostActionButton(
                    label = if (isScanning) "SCANNING..." else "SCAN ALL",
                    onClick = onScanAll,
                    enabled = !isScanning && folders.isNotEmpty(),
                    modifier = Modifier.weight(1f).testTag("files_scan_now"),
                )
            }
        }

        if (overlappingRoots.isNotEmpty()) {
            items(overlappingRoots, key = { "overlap_${it.parentFolderId}_${it.childFolderId}" }) { w ->
                GhostPanel(borderColor = SignalAmber, backgroundColor = SignalAmberDim, padding = 10.dp) {
                    Text("OVERLAPPING ROOTS DETECTED", style = MaterialTheme.typography.labelLarge, color = SignalAmber)
                    Spacer(Modifier.height(4.dp))
                    Text(w.message, style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                    Spacer(Modifier.height(6.dp))
                    GhostActionButton(
                        label = "KEEP '${w.childName.uppercase(Locale.US)}' ONLY (REMOVE PARENT)",
                        onClick = { onKeepDeepestRoot(w) },
                        modifier = Modifier.fillMaxWidth().testTag("keep_deepest_root_${w.childFolderId}"),
                    )
                }
            }
        }

        if (folders.isEmpty()) {
            item {
                GhostPanel {
                    Text(stringResource(R.string.empty_folders_title), style = MaterialTheme.typography.labelLarge, color = SignalAmber)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.empty_folders_hint), style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                }
            }
        } else {
            items(folders, key = { "folder_${it.id}" }) { folder ->
                val isNative = folder.treeUri.startsWith("file://")
                val permLabel = getPermissionLabel(folder.treeUri)
                val pathHint = SafPathMatcher.extractCanonicalPath(folder.treeUri, folder.displayName)
                val permColor = when {
                    permLabel.contains("R/W") || permLabel.contains("ALL FILES") -> SignalGreen
                    permLabel.contains("READ-ONLY") -> SignalAmber
                    else -> SignalRed
                }
                GhostPanel(padding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = if (isNative) Icons.Outlined.Storage else Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = if (isNative) SignalGreen else GlyphWhite,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(folder.displayName, style = MaterialTheme.typography.titleMedium, color = GlyphWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    SignalBadge(
                                        text = permLabel,
                                        color = permColor,
                                        backgroundColor = SurfacePanel,
                                    )
                                }
                                Text(
                                    text = "Path: $pathHint · ${folder.lastScanFileCount} files · ${folder.lastScanAt?.let { Formatters.dateTime(it) } ?: "Not scanned"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GlyphGrey,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        IconButton(onClick = { onRevokeFolder(folder) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove storage root", tint = SignalRed, modifier = Modifier.size(18.dp))
                        }
                    }
                    folder.lastError?.let {
                        Spacer(Modifier.height(4.dp))
                        Text("NOTE: $it", style = MaterialTheme.typography.labelSmall, color = SignalAmber)
                    }
                }
            }
        }

        // Mode toggle: NATIVE BROWSER vs MERGED INDEX
        item {
            DotMatrixDivider()
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostChipButton(
                    label = "BROWSER (ZARCHIVER)",
                    selected = mode == FilesViewMode.BROWSER,
                    onClick = { if (allFilesAccessGranted) mode = FilesViewMode.BROWSER else onRequestAllFilesAccess() },
                )
                GhostChipButton(
                    label = if (rawIndexCount != files.size) "UNIQUE (${files.size} / $rawIndexCount raw)" else "UNIQUE (${files.size})",
                    selected = mode == FilesViewMode.INDEX,
                    onClick = { mode = FilesViewMode.INDEX },
                )
            }
        }

        if (mode == FilesViewMode.BROWSER && allFilesAccessGranted && nativeDirListing != null) {
            item {
                NativeBrowserHeader(
                    listing = nativeDirListing,
                    sortOrder = nativeSortOrder,
                    onNavigateUp = onNavigateUpNative,
                    onBrowsePath = onBrowseNativeDir,
                    onSetSortOrder = onSetNativeSort,
                )
            }
            if (nativeDirListing.entries.isEmpty() && nativeDirListing.error == null) {
                item {
                    GhostPanel {
                        Text("Empty directory.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    }
                }
            } else {
                items(nativeDirListing.entries, key = { "native_${it.path}" }) { entry ->
                    NativeDirEntryRow(
                        entry = entry,
                        onClick = {
                            if (entry.isDirectory) {
                                if (!entry.isRestricted) onBrowseNativeDir(entry.path)
                            } else {
                                selectedNativeEntry = entry
                                renameText = entry.name
                            }
                        },
                    )
                }
            }
        } else {
            // Duplicate Alert Summary
            if (duplicates.isNotEmpty()) {
                item {
                    val wasted = duplicates.sumOf { it.totalWastedBytes }
                    GhostPanel(
                        borderColor = SignalAmber,
                        backgroundColor = SignalAmberDim,
                        padding = 12.dp,
                        onClick = { showDuplicatesOnly = !showDuplicatesOnly },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${duplicates.size} TRUE SHA-256 DUPLICATE CLUSTER(S)", style = MaterialTheme.typography.labelLarge, color = SignalAmber)
                                Text("Reclaimable: ${Formatters.bytes(wasted)} · Distinct paths only (mirrors excluded)", style = MaterialTheme.typography.labelSmall, color = GlyphWhite)
                            }
                            SignalBadge(
                                text = if (showDuplicatesOnly) "FILTER ON" else "VIEW",
                                color = SignalAmber,
                                backgroundColor = SurfacePanel,
                            )
                        }
                    }
                }
                if (showDuplicatesOnly) {
                    items(duplicates.take(30), key = { "dup_cluster_${it.sha256}" }) { cluster ->
                        GhostPanel(borderColor = HairlineBorder, padding = 10.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "${cluster.fileCount} copies · ${Formatters.bytes(cluster.sizeBytes)} each",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = SignalAmber,
                                    )
                                    Text(
                                        text = "sha:${cluster.sha256.take(8)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = GlyphDim,
                                    )
                                }
                                val displayPaths = cluster.filePaths.ifEmpty { cluster.fileNames }
                                displayPaths.take(4).forEach { p ->
                                    Text("• $p", style = MaterialTheme.typography.labelSmall, color = GlyphWhite)
                                }
                                if (displayPaths.size > 4) {
                                    Text("…+${displayPaths.size - 4} more copy(s)", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                                }
                                Text(
                                    "Reclaimable: ${Formatters.bytes(cluster.totalWastedBytes)} · Delete requires L4 approval (no mirror deletes).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GlyphGrey,
                                )
                            }
                        }
                    }
                }
            }

            // Search, Category & Sort Filters
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Filter indexed files, extensions, paths...", style = MaterialTheme.typography.bodySmall, color = GlyphDim) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = GlyphGrey) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.cd_clear_search), tint = GlyphGrey)
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GlyphWhite,
                        unfocusedBorderColor = HairlineBorder,
                        focusedTextColor = GlyphWhite,
                        unfocusedTextColor = GlyphWhite,
                        cursorColor = SignalRed,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("files_search_input"),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GhostChipButton(label = "ALL (${files.size})", selected = selectedFilter == "ALL", onClick = { selectedFilter = "ALL" })
                    FileCategory.entries.forEach { cat ->
                        val count = files.count { it.category == cat.name }
                        if (count > 0) {
                            GhostChipButton(
                                label = "${cat.label} ($count)",
                                selected = selectedFilter == cat.name,
                                onClick = { selectedFilter = cat.name },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("SORT:", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    FileSortOrder.entries.forEach { order ->
                        GhostChipButton(
                            label = order.label,
                            selected = indexSort == order,
                            onClick = { indexSort = order },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${filteredFiles.size} RESULT(S)", style = MaterialTheme.typography.labelMedium, color = GlyphGrey)
                    if (files.isNotEmpty()) {
                        TextButton(onClick = onGenerateReport) {
                            Text("REPORT LARGEST →", style = MaterialTheme.typography.labelMedium, color = GlyphWhite)
                        }
                    }
                }
            }

            if (filteredFiles.isEmpty()) {
                item {
                    GhostPanel {
                        Text(
                            text = if (files.isEmpty()) "No files indexed yet. Grant All Files Access or a SAF folder and scan." else "No files match your filter.",
                            style = MaterialTheme.typography.bodySmall,
                            color = GlyphGrey,
                        )
                    }
                }
            } else {
                items(filteredFiles, key = { it.id }) { file ->
                    val isDup = file.id in duplicateIds
                    GhostPanel(
                        padding = 12.dp,
                        borderColor = if (isDup) SignalAmber else HairlineBorder,
                        onClick = {
                            selectedFile = file
                            renameText = file.suggestedName ?: file.name
                        },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.name, style = MaterialTheme.typography.titleMedium, color = GlyphWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${file.relativePath} · ${Formatters.bytes(file.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GlyphGrey,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SignalBadge(text = file.category, color = if (file.isExtracted) SignalGreen else GlyphGrey, backgroundColor = SurfacePanel)
                                if (isDup) {
                                    SignalBadge(text = "DUP", color = SignalAmber, backgroundColor = SignalAmberDim)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("SHA256: ${Formatters.shortHash(file.sha256)}", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            if (!file.suggestedName.isNullOrBlank()) {
                                Text("SUGGEST: ${file.suggestedName}", style = MaterialTheme.typography.labelSmall, color = SignalCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    // Indexed File Proposal Dialog
    selectedFile?.let { file ->
        AlertDialog(
            onDismissRequest = { selectedFile = null },
            containerColor = SurfaceVoid,
            titleContentColor = GlyphWhite,
            textContentColor = GlyphGrey,
            title = { Text(file.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("MIME: ${file.mimeType}\nSIZE: ${Formatters.bytes(file.sizeBytes)}\nMOD: ${Formatters.dateTime(file.lastModified)}\nFOLDER SUGGEST: ${file.suggestedFolder ?: "—"}", style = MaterialTheme.typography.bodySmall)
                    Text("SHA-256: ${file.sha256 ?: "Not hashed (>128MB, MediaStore fast-path, or unreadable)"}", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    DotMatrixDivider()
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        label = { Text("Proposed Rename (L3 Approval)", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GlyphWhite,
                            unfocusedBorderColor = HairlineBorder,
                            focusedTextColor = GlyphWhite,
                            unfocusedTextColor = GlyphWhite,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        GhostActionButton(label = "ANALYZE DOC", onClick = { onExtractFile(file); selectedFile = null }, primary = true, modifier = Modifier.weight(1f))
                        GhostActionButton(
                            label = "QUEUE RENAME",
                            onClick = { onProposeRename(file, renameText.trim()); selectedFile = null },
                            enabled = renameText.isNotBlank() && renameText.trim() != file.name,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    GhostActionButton(label = "QUEUE DELETE (L4 RESTRICTED)", onClick = { onProposeDelete(file); selectedFile = null }, destructive = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedFile = null }) {
                    Text("CLOSE", color = GlyphWhite, style = MaterialTheme.typography.labelLarge)
                }
            },
        )
    }

    // Native Browser File Proposal Dialog (Guardian-gated)
    selectedNativeEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { selectedNativeEntry = null },
            containerColor = SurfaceVoid,
            titleContentColor = GlyphWhite,
            textContentColor = GlyphGrey,
            title = { Text(entry.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("PATH: ${entry.path}\nMIME: ${entry.mimeType}\nSIZE: ${Formatters.bytes(entry.sizeBytes)}\nMOD: ${Formatters.dateTime(entry.lastModified)}", style = MaterialTheme.typography.bodySmall)
                    DotMatrixDivider()
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        label = { Text("Proposed Rename (L3 Approval)", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GlyphWhite,
                            unfocusedBorderColor = HairlineBorder,
                            focusedTextColor = GlyphWhite,
                            unfocusedTextColor = GlyphWhite,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        GhostActionButton(label = "ANALYZE DOC", onClick = { onExtractNative(entry); selectedNativeEntry = null }, primary = true, modifier = Modifier.weight(1f))
                        GhostActionButton(
                            label = "QUEUE RENAME",
                            onClick = { onProposeRenameNative(entry, renameText.trim()); selectedNativeEntry = null },
                            enabled = renameText.isNotBlank() && renameText.trim() != entry.name,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    GhostActionButton(label = "QUEUE DELETE (L4 RESTRICTED)", onClick = { onProposeDeleteNative(entry); selectedNativeEntry = null }, destructive = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedNativeEntry = null }) {
                    Text("CLOSE", color = GlyphWhite, style = MaterialTheme.typography.labelLarge)
                }
            },
        )
    }
}
