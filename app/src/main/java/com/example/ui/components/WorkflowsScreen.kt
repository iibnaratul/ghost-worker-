package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.data.local.database.WorkflowEntity
import com.example.data.local.database.WorkflowRunEntity
import com.example.domain.model.TriggerType
import com.example.domain.model.WorkflowActionType
import com.example.ui.theme.DotMatrixDivider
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkflowsScreen(
    workflows: List<WorkflowEntity>,
    runs: List<WorkflowRunEntity>,
    onToggleWorkflow: (WorkflowEntity) -> Unit,
    onRunWorkflow: (WorkflowEntity) -> Unit,
    onSaveWorkflow: (WorkflowEntity) -> Unit,
    onDeleteWorkflow: (WorkflowEntity) -> Unit,
) {
    var showBuilder by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionHeader(title = "AUTO//PILOT ENGINE", modifier = Modifier.weight(1f), meta = "${workflows.size} FLOWS")
                GhostActionButton(
                    label = "+ NEW",
                    onClick = { showBuilder = true },
                    primary = true,
                    modifier = Modifier.testTag("workflows_new_button"),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Deterministic sequential pipelines. File-mutating steps always route through the Guardian Approval Queue.",
                style = MaterialTheme.typography.bodySmall,
                color = GlyphGrey,
            )
        }

        items(workflows, key = { it.id }) { wf ->
            val actions = wf.actionsPipe.split('|').filter { it.isNotBlank() }
            GhostPanel(borderColor = if (wf.enabled) HairlineBorder else SurfacePanel) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(wf.name, style = MaterialTheme.typography.titleLarge, color = if (wf.enabled) GlyphWhite else GlyphDim)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                            SignalBadge(text = wf.triggerType, color = SignalCyan, backgroundColor = SurfacePanel)
                            SignalBadge(text = "EXT: .${wf.filterExtension}", color = GlyphGrey, backgroundColor = SurfacePanel)
                        }
                    }
                    Switch(
                        checked = wf.enabled,
                        onCheckedChange = { onToggleWorkflow(wf) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OledBlack,
                            checkedTrackColor = GlyphWhite,
                            uncheckedThumbColor = GlyphGrey,
                            uncheckedTrackColor = SurfacePanel,
                        ),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(wf.description, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                Spacer(Modifier.height(10.dp))

                // Visual Sequential Node Graph
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    actions.forEachIndexed { idx, actName ->
                        val act = runCatching { WorkflowActionType.valueOf(actName) }.getOrNull()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(OledBlack, RoundedCornerShape(2.dp))
                                .border(1.dp, if (act?.requiresApproval == true) SignalAmber else HairlineBorder, RoundedCornerShape(2.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("0${idx + 1} · ${act?.label ?: actName}", style = MaterialTheme.typography.labelMedium, color = GlyphWhite)
                            if (act?.requiresApproval == true) {
                                SignalBadge(text = "APPROVAL", color = SignalAmber, backgroundColor = SurfacePanel)
                            }
                        }
                        if (idx < actions.lastIndex) {
                            Icon(
                                Icons.Outlined.ArrowDownward,
                                contentDescription = null,
                                tint = GlyphDim,
                                modifier = Modifier.size(12.dp).align(Alignment.CenterHorizontally),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "RUNS: ${wf.runCount} · LAST: ${wf.lastRunStatus ?: "NEVER"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphDim,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onDeleteWorkflow(wf) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete workflow", tint = SignalRed, modifier = Modifier.size(18.dp))
                        }
                        GhostActionButton(
                            label = "RUN",
                            onClick = { onRunWorkflow(wf) },
                            primary = true,
                        )
                    }
                }
            }
        }

        // Execution History
        item {
            DotMatrixDivider()
            Spacer(Modifier.height(8.dp))
            SectionHeader(title = "EXECUTION HISTORY", meta = "${runs.size} RUNS")
        }

        if (runs.isEmpty()) {
            item {
                GhostPanel {
                    Text("No workflow runs recorded yet. Tap RUN on any workflow above.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                }
            }
        } else {
            items(runs.take(15), key = { "run_${it.id}" }) { run ->
                GhostPanel(padding = 10.dp) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(run.workflowName, style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                        SignalBadge(
                            text = run.status,
                            color = if (run.status == "SUCCESS") SignalGreen else SignalAmber,
                            backgroundColor = SurfacePanel,
                        )
                    }
                    Text("${run.triggerReason} · ${Formatters.dateTime(run.startedAt)}", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    Spacer(Modifier.height(4.dp))
                    Text(run.stepsLog, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                }
            }
        }
    }

    if (showBuilder) {
        WorkflowBuilderDialog(
            onDismiss = { showBuilder = false },
            onSave = {
                onSaveWorkflow(it)
                showBuilder = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkflowBuilderDialog(
    onDismiss: () -> Unit,
    onSave: (WorkflowEntity) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var ext by remember { mutableStateOf("pdf") }
    var trigger by remember { mutableStateOf(TriggerType.MANUAL) }
    val selectedActions = remember { mutableStateListOf(WorkflowActionType.VALIDATE_FILE, WorkflowActionType.EXTRACT_TEXT, WorkflowActionType.NOTIFY_USER) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceVoid,
        titleContentColor = GlyphWhite,
        textContentColor = GlyphGrey,
        title = { Text("BUILD WORKFLOW", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Workflow Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = GlyphWhite, unfocusedBorderColor = HairlineBorder, focusedTextColor = GlyphWhite, unfocusedTextColor = GlyphWhite),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    maxLines = 2,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = GlyphWhite, unfocusedBorderColor = HairlineBorder, focusedTextColor = GlyphWhite, unfocusedTextColor = GlyphWhite),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = ext,
                    onValueChange = { ext = it.trim().lowercase().removePrefix(".") },
                    label = { Text("Extension Filter (e.g. pdf, txt, *)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = GlyphWhite, unfocusedBorderColor = HairlineBorder, focusedTextColor = GlyphWhite, unfocusedTextColor = GlyphWhite),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("TRIGGER", style = MaterialTheme.typography.labelMedium, color = GlyphWhite)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TriggerType.entries.forEach { t ->
                        GhostChipButton(label = t.label, selected = trigger == t, onClick = { trigger = t })
                    }
                }
                Text("SEQUENTIAL ACTIONS (${selectedActions.size})", style = MaterialTheme.typography.labelMedium, color = GlyphWhite)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    WorkflowActionType.entries.forEach { action ->
                        val active = action in selectedActions
                        GhostChipButton(
                            label = action.label,
                            selected = active,
                            onClick = { if (active) selectedActions.remove(action) else selectedActions.add(action) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && selectedActions.isNotEmpty(),
                onClick = {
                    onSave(
                        WorkflowEntity(
                            name = name.trim(),
                            description = description.trim().ifBlank { "Custom deterministic workflow." },
                            triggerType = trigger.name,
                            filterExtension = ext.ifBlank { "*" },
                            actionsPipe = selectedActions.joinToString("|") { it.name },
                        )
                    )
                },
            ) {
                Text("SAVE FLOW", color = GlyphWhite, style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL", color = GlyphGrey, style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}
