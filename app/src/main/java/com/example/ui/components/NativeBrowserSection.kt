package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.core.storage.AllFilesAccessHelper
import com.example.core.storage.FileSortOrder
import com.example.core.storage.NativeDirEntry
import com.example.core.storage.NativeDirListing
import com.example.ui.theme.GhostChipButton
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberDim
import com.example.ui.theme.SignalBadge
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SurfacePanel

@Composable
fun NativeBrowserHeader(
    listing: NativeDirListing,
    sortOrder: FileSortOrder,
    onNavigateUp: () -> Unit,
    onBrowsePath: (String) -> Unit,
    onSetSortOrder: (FileSortOrder) -> Unit,
) {
    val rootPath = AllFilesAccessHelper.sharedStorageRoot().absolutePath.trimEnd('/')
    val rel = listing.currentPath.removePrefix(rootPath).trim('/')
    val segments = if (rel.isEmpty()) emptyList() else rel.split('/').filter { it.isNotBlank() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Breadcrumb bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (listing.parentPath != null) {
                IconButton(
                    onClick = onNavigateUp,
                    modifier = Modifier.testTag("native_browser_up"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Navigate up one folder",
                        tint = GlyphWhite,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                GhostChipButton(
                    label = "STORAGE",
                    selected = segments.isEmpty(),
                    onClick = { onBrowsePath(rootPath) },
                )
                var acc = rootPath
                segments.forEachIndexed { idx, seg ->
                    acc = "$acc/$seg"
                    val target = acc
                    Text("/", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    GhostChipButton(
                        label = seg.uppercase(),
                        selected = idx == segments.lastIndex,
                        onClick = { onBrowsePath(target) },
                    )
                }
            }
        }

        // Sort order chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("SORT:", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
            FileSortOrder.entries.forEach { order ->
                GhostChipButton(
                    label = order.label,
                    selected = sortOrder == order,
                    onClick = { onSetSortOrder(order) },
                )
            }
            if (listing.hasNoMediaHint) {
                SignalBadge(
                    text = ".NOMEDIA HINT",
                    color = SignalCyan,
                    backgroundColor = SurfacePanel,
                )
            }
        }

        if (listing.error != null) {
            GhostPanel(
                borderColor = if (listing.isRestricted) SignalAmber else SignalRed,
                backgroundColor = if (listing.isRestricted) SignalAmberDim else SurfacePanel,
                padding = 10.dp,
            ) {
                Text(
                    text = listing.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (listing.isRestricted) SignalAmber else SignalRed,
                )
            }
        }
    }
}

@Composable
fun NativeDirEntryRow(
    entry: NativeDirEntry,
    onClick: () -> Unit,
) {
    GhostPanel(
        padding = 12.dp,
        borderColor = if (entry.isRestricted) SignalAmber else HairlineBorder,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = when {
                        entry.isRestricted -> Icons.Outlined.Lock
                        entry.isDirectory -> Icons.Outlined.Folder
                        else -> Icons.Outlined.Description
                    },
                    contentDescription = if (entry.isDirectory) "Folder" else "File",
                    tint = when {
                        entry.isRestricted -> SignalAmber
                        entry.isDirectory -> SignalCyan
                        else -> GlyphWhite
                    },
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (entry.isRestricted) SignalAmber else GlyphWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            entry.isRestricted -> "System restricted (Android/data or obb)"
                            entry.isDirectory -> "${entry.childCount} item(s) · ~${Formatters.bytes(entry.sizeBytes)}"
                            else -> "${Formatters.bytes(entry.sizeBytes)} · ${Formatters.dateTime(entry.lastModified)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphGrey,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when {
                    entry.isRestricted -> SignalBadge(
                        text = "RESTRICTED",
                        color = SignalAmber,
                        backgroundColor = SignalAmberDim,
                    )
                    entry.hasNoMediaHint -> SignalBadge(
                        text = ".NOMEDIA",
                        color = SignalCyan,
                        backgroundColor = SurfacePanel,
                    )
                    entry.isDirectory -> SignalBadge(
                        text = "DIR",
                        color = GlyphGrey,
                        backgroundColor = SurfacePanel,
                    )
                    else -> SignalBadge(
                        text = entry.extension.ifBlank { "FILE" }.uppercase().take(6),
                        color = GlyphGrey,
                        backgroundColor = SurfacePanel,
                    )
                }
            }
        }
    }
}
