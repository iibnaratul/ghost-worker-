package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.Formatters
import com.example.data.local.database.ActivityLogEntity
import com.example.data.local.database.PendingOperationEntity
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
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SignalRedDim
import com.example.ui.theme.SurfacePanel
import com.example.ui.theme.SurfaceVoid

@Composable
fun ActivityScreen(
    operations: List<PendingOperationEntity>,
    logs: List<ActivityLogEntity>,
    onApprove: (PendingOperationEntity, Boolean) -> Unit,
    onReject: (PendingOperationEntity) -> Unit,
    onRollback: (PendingOperationEntity) -> Unit,
    onClearLogs: () -> Unit,
) {
    val pending = remember(operations) { operations.filter { it.status == "PENDING" } }
    val resolved = remember(operations) { operations.filter { it.status != "PENDING" } }
    var tab by remember { mutableStateOf(if (pending.isNotEmpty()) "APPROVALS" else "TRACE") }
    var confirmL4Op by remember { mutableStateOf<PendingOperationEntity?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SectionHeader(title = "GUARDIAN // AUDIT & APPROVALS", meta = "${pending.size} PENDING")
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GhostChipButton(label = "APPROVALS (${pending.size})", selected = tab == "APPROVALS", onClick = { tab = "APPROVALS" }, accentColor = if (pending.isNotEmpty()) SignalAmber else GlyphWhite)
                GhostChipButton(label = "TRACE (${logs.size})", selected = tab == "TRACE", onClick = { tab = "TRACE" })
                GhostChipButton(label = "HISTORY (${resolved.size})", selected = tab == "HISTORY", onClick = { tab = "HISTORY" })
            }
        }

        when (tab) {
            "APPROVALS" -> {
                if (pending.isEmpty()) {
                    item {
                        GhostPanel {
                            Text(stringResource(R.string.empty_approvals_title), style = MaterialTheme.typography.labelLarge, color = SignalGreen)
                            Spacer(Modifier.height(4.dp))
                            Text(stringResource(R.string.empty_approvals_hint), style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                        }
                    }
                } else {
                    items(pending, key = { "op_${it.id}" }) { op ->
                        val isL4 = op.permissionLevel == "L4"
                        GhostPanel(
                            borderColor = if (isL4) SignalRed else SignalAmber,
                            backgroundColor = if (isL4) SignalRedDim else SignalAmberDim,
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(op.title, style = MaterialTheme.typography.titleMedium, color = GlyphWhite, modifier = Modifier.weight(1f))
                                SignalBadge(
                                    text = "${op.permissionLevel} · ${op.operationType}",
                                    color = if (isL4) SignalRed else SignalAmber,
                                    backgroundColor = SurfacePanel,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(op.rationale, style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                            op.proposedValue?.takeIf { it.length < 160 }?.let {
                                Spacer(Modifier.height(4.dp))
                                Text("VALUE: $it", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GhostActionButton(
                                    label = "REJECT",
                                    onClick = { onReject(op) },
                                    modifier = Modifier.weight(1f).testTag("op_reject_${op.id}"),
                                )
                                GhostActionButton(
                                    label = if (isL4) "CONFIRM L4" else "APPROVE & EXEC",
                                    onClick = {
                                        if (isL4) confirmL4Op = op else onApprove(op, false)
                                    },
                                    primary = !isL4,
                                    destructive = isL4,
                                    modifier = Modifier.weight(1f).testTag("op_approve_${op.id}"),
                                )
                            }
                        }
                    }
                }
            }

            "HISTORY" -> {
                if (resolved.isEmpty()) {
                    item {
                        GhostPanel {
                            Text("No executed or rejected operations recorded yet.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                        }
                    }
                } else {
                    items(resolved, key = { "hist_${it.id}" }) { op ->
                        GhostPanel(padding = 12.dp) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(op.title, style = MaterialTheme.typography.titleMedium, color = GlyphWhite, modifier = Modifier.weight(1f))
                                SignalBadge(
                                    text = op.status,
                                    color = when (op.status) {
                                        "EXECUTED" -> SignalGreen
                                        "FAILED" -> SignalRed
                                        "ROLLED_BACK" -> SignalAmber
                                        else -> GlyphGrey
                                    },
                                    backgroundColor = SurfacePanel,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                SignalBadge(text = op.operationType, color = SignalCyan, backgroundColor = SurfacePanel)
                                SignalBadge(
                                    text = if (op.canRollback && op.status == "EXECUTED") "UNDOABLE" else if (op.status == "EXECUTED") "NO UNDO" else op.permissionLevel,
                                    color = if (op.canRollback && op.status == "EXECUTED") SignalGreen else GlyphDim,
                                    backgroundColor = SurfacePanel,
                                )
                                Text(
                                    text = Formatters.shortTime(op.resolvedAt ?: op.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GlyphDim,
                                )
                            }
                            if (op.rationale.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(op.rationale, style = MaterialTheme.typography.labelSmall, color = GlyphWhite)
                            }
                            op.executionResult?.let {
                                Spacer(Modifier.height(4.dp))
                                Text("Receipt: $it", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                            }
                            if (op.canRollback && op.status == "EXECUTED") {
                                Spacer(Modifier.height(8.dp))
                                GhostActionButton(
                                    label = "ROLLBACK",
                                    onClick = { onRollback(op) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (logs.isNotEmpty()) {
                            TextButton(onClick = onClearLogs) {
                                Text("CLEAR LOG", style = MaterialTheme.typography.labelMedium, color = SignalRed)
                            }
                        }
                    }
                }
                if (logs.isEmpty()) {
                    item {
                        GhostPanel {
                            Text("Activity trace is empty.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                        }
                    }
                } else {
                    items(logs, key = { "log_${it.id}" }) { log ->
                        GhostPanel(padding = 10.dp, borderColor = HairlineBorder) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val c = when (log.severity) {
                                        "ERROR" -> SignalRed
                                        "WARN" -> SignalAmber
                                        "SECURITY" -> SignalCyan
                                        "SUCCESS" -> SignalGreen
                                        else -> GlyphGrey
                                    }
                                    SignalBadge(text = "${log.stage} · ${log.permissionLevel}", color = c, backgroundColor = SurfacePanel)
                                    Text(log.actor, style = MaterialTheme.typography.labelSmall, color = GlyphWhite)
                                }
                                Text(Formatters.shortTime(log.timestamp), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(log.message, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                            log.detail?.takeIf { it.isNotBlank() }?.let {
                                Spacer(Modifier.height(2.dp))
                                Text(it, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                        }
                    }
                }
            }
        }
    }

    confirmL4Op?.let { op ->
        AlertDialog(
            onDismissRequest = { confirmL4Op = null },
            containerColor = SurfaceVoid,
            titleContentColor = SignalRed,
            textContentColor = GlyphWhite,
            title = { Text("L4 RESTRICTED CONFIRMATION", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    "You are about to execute a permanent action:\n\n${op.title}\n${op.rationale}\n\nAndroid SAF deletions cannot be rolled back.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onApprove(op, true)
                    confirmL4Op = null
                }) {
                    Text("EXECUTE PERMANENTLY", color = SignalRed, style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmL4Op = null }) {
                    Text("CANCEL", color = GlyphWhite, style = MaterialTheme.typography.labelLarge)
                }
            },
        )
    }
}
