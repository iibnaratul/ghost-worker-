package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.data.local.database.TerminalLogEntity
import com.example.domain.model.JarvisSandboxEntry
import com.example.ui.theme.GhostActionButton
import com.example.ui.theme.GhostChipButton
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.OledBlack
import com.example.ui.theme.SectionHeader
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalBadge
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SurfacePanel
import com.example.ui.theme.SurfaceVoid

private val QUICK_TERM_CMDS = listOf("help", "env", "ls", "ls skills", "run-skill duplicate_audit", "test-skill duplicate_audit", "pwd")

@Composable
fun TerminalScreen(
    sandboxEntries: List<JarvisSandboxEntry>,
    currentCwd: String,
    logs: List<TerminalLogEntity>,
    onBrowseDir: (String) -> Unit,
    onRunCommand: (String) -> Unit,
    onClearLogs: () -> Unit,
    onOpenApprovals: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    var command by remember { mutableStateOf("") }
    var showFiles by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, HairlineBorder)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close terminal", tint = GlyphWhite)
            }
            Text("SANDBOX // TERMINAL", style = MaterialTheme.typography.headlineSmall, color = GlyphWhite, modifier = Modifier.weight(1f))
            IconButton(onClick = onClearLogs) {
                Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear terminal logs", tint = GlyphGrey)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GhostChipButton(label = "CONSOLE (${logs.size})", selected = !showFiles, onClick = { showFiles = false })
            GhostChipButton(label = "SANDBOX (${sandboxEntries.size})", selected = showFiles, onClick = {
                onBrowseDir(currentCwd)
                showFiles = true
            })
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                GhostPanel {
                    Text(
                        "App-private deterministic runner (cwd=/$currentCwd). No root, no proot Linux fake shell, no network. " +
                            "Dangerous commands (rm, delete, mv, curl, pkg, termux) are blocked pending L3/L4 approval.",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphGrey,
                    )
                }
            }

            if (showFiles) {
                if (currentCwd.isNotBlank()) {
                    item {
                        GhostActionButton(
                            label = "← UP (parent folder)",
                            onClick = {
                                val up = currentCwd.substringBeforeLast('/', "")
                                onBrowseDir(up)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                items(sandboxEntries, key = { it.relativePath }) { entry ->
                    GhostPanel(
                        onClick = {
                            if (entry.isDirectory) onBrowseDir(entry.relativePath)
                            else {
                                onRunCommand("cat ${entry.relativePath}")
                                showFiles = false
                            }
                        },
                        padding = 10.dp,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(
                                imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.InsertDriveFile,
                                contentDescription = entry.name,
                                tint = if (entry.isDirectory) SignalCyan else GlyphGrey,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.name, style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                                Text(if (entry.isDirectory) "directory" else Formatters.bytes(entry.sizeBytes), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                        }
                    }
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QUICK_TERM_CMDS.forEach { cmd ->
                            GhostChipButton(label = cmd, selected = false, onClick = { onRunCommand(cmd) })
                        }
                    }
                }

                if (logs.isEmpty()) {
                    item {
                        GhostPanel {
                            Text("Sandbox ready. Tap 'help', 'env', or 'ls' to inspect the workspace.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                        }
                    }
                } else {
                    items(logs, key = { it.id }) { log ->
                        val badgeColor = when (log.status) {
                            "OK" -> SignalGreen
                            "BLOCKED_APPROVAL" -> SignalAmber
                            else -> SignalRed
                        }
                        GhostPanel(borderColor = if (log.status == "BLOCKED_APPROVAL") SignalAmber else HairlineBorder, padding = 10.dp) {
                            SectionHeader(title = "$ ${log.command}", meta = log.status)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = log.output,
                                style = MaterialTheme.typography.labelSmall,
                                color = GlyphWhite,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(SurfaceVoid)
                                    .border(1.dp, HairlineBorder)
                                    .padding(8.dp),
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SignalBadge(text = "${log.permissionLevel} · exit=${log.exitCode}", color = badgeColor, backgroundColor = SurfacePanel)
                                Text(Formatters.shortTime(log.timestamp), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            if (log.status == "BLOCKED_APPROVAL") {
                                Spacer(Modifier.height(6.dp))
                                GhostActionButton(
                                    label = "REVIEW IN APPROVALS →",
                                    onClick = onOpenApprovals,
                                    primary = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfacePanel)
                .border(1.dp, HairlineBorder)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = command,
                onValueChange = { command = it },
                placeholder = { Text("$ ls, hash, run-skill...", style = MaterialTheme.typography.bodySmall, color = GlyphDim) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GlyphWhite,
                    unfocusedBorderColor = HairlineBorder,
                    focusedTextColor = GlyphWhite,
                    unfocusedTextColor = GlyphWhite,
                ),
                modifier = Modifier.weight(1f).testTag("terminal_command_input"),
            )
            GhostActionButton(
                label = "RUN",
                primary = true,
                enabled = command.isNotBlank(),
                onClick = {
                    val trimmed = command.trim()
                    if (trimmed.isNotBlank()) {
                        onRunCommand(trimmed)
                        command = ""
                    }
                },
                modifier = Modifier.testTag("terminal_run_button"),
            )
        }
    }
}
