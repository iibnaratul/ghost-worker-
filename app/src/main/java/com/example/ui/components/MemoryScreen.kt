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
import com.example.data.local.database.JarvisMemoryEntity
import com.example.data.local.database.MemoryNoteEntity
import com.example.data.local.database.ReminderEntity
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
    jarvisMemories: List<JarvisMemoryEntity> = emptyList(),
    reminders: List<ReminderEntity> = emptyList(),
    onSaveJarvisMemory: (String, String, String) -> Unit = { _, _, _ -> },
    onDeleteJarvisMemory: (Long) -> Unit = {},
    onWipeJarvisMemories: () -> Unit = {},
    onAddReminder: (String) -> Unit = {},
    onToggleReminder: (Long, Boolean) -> Unit = { _, _ -> },
    onDeleteReminder: (Long) -> Unit = {},
) {
    var mode by remember { mutableStateOf("DOCS") }
    var search by remember { mutableStateOf("") }
    var showAddNote by remember { mutableStateOf(false) }
    var showAddJarvis by remember { mutableStateOf(false) }
    var showAddReminder by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }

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
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                GhostChipButton(label = "DOCS (${documents.size})", selected = mode == "DOCS", onClick = { mode = "DOCS" })
                GhostChipButton(label = "NOTES (${notes.size})", selected = mode == "NOTES", onClick = { mode = "NOTES" })
                GhostChipButton(label = "JARVIS (${jarvisMemories.size})", selected = mode == "JARVIS", onClick = { mode = "JARVIS" })
                GhostChipButton(label = "REM (${reminders.size})", selected = mode == "REM", onClick = { mode = "REM" })
            }
            if (mode == "NOTES" || mode == "JARVIS" || mode == "REM") {
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (mode) {
                        "NOTES" -> GhostActionButton(label = "+ NOTE", onClick = { showAddNote = true }, primary = true, modifier = Modifier.weight(1f))
                        "JARVIS" -> {
                            GhostActionButton(label = "+ MEMORY", onClick = { showAddJarvis = true }, primary = true, modifier = Modifier.weight(1f))
                            GhostActionButton(label = "WIPE ALL", onClick = { confirmWipe = true }, destructive = true, enabled = jarvisMemories.isNotEmpty(), modifier = Modifier.weight(1f))
                        }
                        "REM" -> GhostActionButton(label = "+ REMINDER", onClick = { showAddReminder = true }, primary = true, modifier = Modifier.weight(1f))
                    }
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
        } else if (mode == "NOTES") {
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
        } else if (mode == "JARVIS") {
            val filteredMem = if (search.isBlank()) jarvisMemories else jarvisMemories.filter {
                it.memoryKey.contains(search, true) || it.value.contains(search, true) || it.category.contains(search, true)
            }
            if (filteredMem.isEmpty()) {
                item {
                    GhostPanel {
                        Text("NO JARVIS MEMORIES", style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                        Spacer(Modifier.height(4.dp))
                        Text("Teach preferences via Brain ('remember that ...'), curiosity prompts, or + MEMORY. Everything stays strictly on-device.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    }
                }
            } else {
                items(filteredMem, key = { "jm_${it.id}" }) { mem ->
                    GhostPanel(padding = 12.dp) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mem.memoryKey, style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                                Text("Source: ${mem.source} · ${Formatters.dateTime(mem.updatedAt)}", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            SignalBadge(text = mem.category, color = SignalCyan, backgroundColor = SurfacePanel)
                            IconButton(onClick = { onDeleteJarvisMemory(mem.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete Jarvis memory", tint = SignalRed, modifier = Modifier.size(18.dp))
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(mem.value, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    }
                }
            }
        } else {
            if (reminders.isEmpty()) {
                item {
                    GhostPanel {
                        Text("NO REMINDERS", style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                        Spacer(Modifier.height(4.dp))
                        Text("Say 'remind me ...' in Brain or tap + REMINDER. Active reminders appear in Daily Brief.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    }
                }
            } else {
                items(reminders, key = { "rem_${it.id}" }) { r ->
                    GhostPanel(padding = 12.dp) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(if (r.done) "[DONE] ${r.title}" else r.title, style = MaterialTheme.typography.titleMedium, color = if (r.done) GlyphDim else GlyphWhite)
                                Text(Formatters.dateTime(r.createdAt), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            GhostChipButton(label = if (r.done) "REOPEN" else "DONE", selected = r.done, onClick = { onToggleReminder(r.id, !r.done) })
                            IconButton(onClick = { onDeleteReminder(r.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete reminder", tint = SignalRed, modifier = Modifier.size(18.dp))
                            }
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

    if (showAddJarvis) {
        var cat by remember { mutableStateOf("PREFERENCE") }
        var key by remember { mutableStateOf("") }
        var value by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddJarvis = false },
            containerColor = SurfaceVoid,
            titleContentColor = GlyphWhite,
            title = { Text("ADD JARVIS MEMORY", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = cat, onValueChange = { cat = it }, label = { Text("Category (FACT/PREFERENCE/PROJECT/PERSON/DIARY/LESSON)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = key, onValueChange = { key = it }, label = { Text("Key (e.g. reply_style)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text("Value") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = key.isNotBlank() && value.isNotBlank(), onClick = {
                    onSaveJarvisMemory(cat.trim().uppercase(), key.trim(), value.trim())
                    showAddJarvis = false
                }) { Text("SAVE", color = GlyphWhite) }
            },
            dismissButton = { TextButton(onClick = { showAddJarvis = false }) { Text("CANCEL", color = GlyphGrey) } },
        )
    }

    if (showAddReminder) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddReminder = false },
            containerColor = SurfaceVoid,
            titleContentColor = GlyphWhite,
            title = { Text("ADD REMINDER", style = MaterialTheme.typography.headlineSmall) },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Reminder") }, singleLine = false, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    onAddReminder(text.trim())
                    showAddReminder = false
                }) { Text("SAVE", color = GlyphWhite) }
            },
            dismissButton = { TextButton(onClick = { showAddReminder = false }) { Text("CANCEL", color = GlyphGrey) } },
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            containerColor = SurfaceVoid,
            titleContentColor = SignalRed,
            title = { Text("WIPE JARVIS MEMORY?", style = MaterialTheme.typography.headlineSmall) },
            text = { Text("This permanently deletes all ${jarvisMemories.size} personal memory record(s) from local Room storage. Docs & Notes are unaffected.", color = GlyphGrey) },
            confirmButton = {
                TextButton(onClick = {
                    onWipeJarvisMemories()
                    confirmWipe = false
                }) { Text("WIPE ALL", color = SignalRed) }
            },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("CANCEL", color = GlyphGrey) } },
        )
    }
}
