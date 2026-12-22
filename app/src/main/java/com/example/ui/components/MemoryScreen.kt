package com.example.ui.components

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.example.data.local.database.DocumentIntelligenceEntity
import com.example.data.local.database.MemoryNoteEntity
import com.example.ui.theme.DotMatrixDivider
import com.example.ui.theme.GhostActionButton
import com.example.ui.theme.GhostChipButton
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SectionHeader
import com.example.ui.theme.SignalBadge
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SurfacePanel
import com.example.ui.theme.SurfaceVoid

@Composable
fun MemoryScreen(
    documents: List<DocumentIntelligenceEntity>,
    notes: List<MemoryNoteEntity>,
    onOpenDocument: (DocumentIntelligenceEntity) -> Unit,
    onDeleteDocument: (Long) -> Unit,
    onAddNote: (String, String, String) -> Unit,
    onDeleteNote: (Long) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
) {
    var mode by remember { mutableStateOf("DOCS") }
    var search by remember { mutableStateOf("") }
    var showAddNote by remember { mutableStateOf(false) }

    val filteredDocs = remember(documents, search) {
        if (search.isBlank()) documents
        else documents.filter {
            it.fileName.contains(search, true) ||
                it.summary.contains(search, true) ||
                it.keywordsCsv.contains(search, true) ||
                it.extractedText.contains(search, true)
        }
    }
    val filteredNotes = remember(notes, search) {
        if (search.isBlank()) notes
        else notes.filter {
            it.title.contains(search, true) ||
                it.content.contains(search, true) ||
                it.tagsCsv.contains(search, true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SectionHeader(title = "GHOST//MEMORY (ROOM)", meta = "LOCAL-ONLY SQLITE")
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostActionButton(label = "EXPORT JSON", onClick = onExportBackup, modifier = Modifier.weight(1f))
                GhostActionButton(label = "RESTORE JSON", onClick = onImportBackup, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search summaries, text, keywords, notes...", style = MaterialTheme.typography.bodySmall, color = GlyphDim) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = GlyphGrey) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }) {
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
                ),
                modifier = Modifier.fillMaxWidth().testTag("memory_search_input"),
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GhostChipButton(label = "DOCS (${documents.size})", selected = mode == "DOCS", onClick = { mode = "DOCS" })
                GhostChipButton(label = "NOTES (${notes.size})", selected = mode == "NOTES", onClick = { mode = "NOTES" })
                Spacer(Modifier.weight(1f))
                if (mode == "NOTES") {
                    GhostActionButton(label = "+ NOTE", onClick = { showAddNote = true }, primary = true)
                }
            }
        }

        if (mode == "DOCS") {
            if (filteredDocs.isEmpty()) {
                item {
                    GhostPanel {
                        Text(stringResource(R.string.empty_memory_title), style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(R.string.empty_memory_hint), style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    }
                }
            } else {
                items(filteredDocs, key = { "doc_${it.id}" }) { doc ->
                    GhostPanel(onClick = { onOpenDocument(doc) }, padding = 12.dp) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(doc.fileName, style = MaterialTheme.typography.titleMedium, color = GlyphWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(Formatters.dateTime(doc.extractedAt), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            SignalBadge(
                                text = doc.extractionStatus,
                                color = if (doc.extractionStatus == "EXTRACTED") SignalGreen else SignalCyan,
                                backgroundColor = SurfacePanel,
                            )
                            IconButton(onClick = { onDeleteDocument(doc.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete document memory", tint = SignalRed, modifier = Modifier.size(18.dp))
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(doc.summary, style = MaterialTheme.typography.bodySmall, color = GlyphGrey, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (doc.keywordsCsv.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text("KW: ${doc.keywordsCsv}", style = MaterialTheme.typography.labelSmall, color = SignalCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        } else {
            if (filteredNotes.isEmpty()) {
                item {
                    GhostPanel {
                        Text("NO MEMORY NOTES", style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                        Spacer(Modifier.height(4.dp))
                        Text("Tap + NOTE to save local project context or workflow outputs.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    }
                }
            } else {
                items(filteredNotes, key = { "note_${it.id}" }) { note ->
                    GhostPanel(padding = 12.dp) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(note.title, style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                                Text(Formatters.dateTime(note.createdAt), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            IconButton(onClick = { onDeleteNote(note.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete memory note", tint = SignalRed, modifier = Modifier.size(18.dp))
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(note.content, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                        if (note.tagsCsv.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text("TAGS: ${note.tagsCsv}", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                        }
                    }
                }
            }
        }
    }

    if (showAddNote) {
        var title by remember { mutableStateOf("") }
        var content by remember { mutableStateOf("") }
        var tags by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddNote = false },
            containerColor = SurfaceVoid,
            titleContentColor = GlyphWhite,
            title = { Text("ADD MEMORY NOTE", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("Content") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = tags, onValueChange = { tags = it }, label = { Text("Tags (comma separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(
                    enabled = title.isNotBlank() && content.isNotBlank(),
                    onClick = {
                        onAddNote(title.trim(), content.trim(), tags.trim())
                        showAddNote = false
                    },
                ) {
                    Text("SAVE", color = GlyphWhite, style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddNote = false }) { Text("CANCEL", color = GlyphGrey) }
            },
        )
    }
}
