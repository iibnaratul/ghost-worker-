package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.data.local.database.SkillEntity
import com.example.data.local.database.SkillProposalEntity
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

@Composable
fun SkillsScreen(
    skills: List<SkillEntity>,
    proposals: List<SkillProposalEntity>,
    onTestSkill: (SkillEntity) -> Unit,
    onProposeEdit: (SkillEntity, String) -> Unit,
    onRollbackSkill: (SkillEntity) -> Unit,
    onApproveProposal: (SkillProposalEntity) -> Unit,
    onRejectProposal: (SkillProposalEntity) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    var tab by remember { mutableStateOf("SKILLS") }
    var editTarget by remember { mutableStateOf<SkillEntity?>(null) }

    val pendingCount = proposals.count { it.status == "PENDING" }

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
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close skills", tint = GlyphWhite)
            }
            Text("JARVIS // SKILLS & DIFFS", style = MaterialTheme.typography.headlineSmall, color = GlyphWhite, modifier = Modifier.weight(1f))
            SignalBadge(
                text = if (pendingCount > 0) "$pendingCount PENDING" else "${skills.size} SKILLS",
                color = if (pendingCount > 0) SignalAmber else SignalGreen,
                backgroundColor = SurfacePanel,
                modifier = Modifier.padding(end = 10.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GhostChipButton(label = "SKILLS (${skills.size})", selected = tab == "SKILLS", onClick = { tab = "SKILLS" })
            GhostChipButton(label = "PROPOSALS (${proposals.size})", selected = tab == "PROPOSALS", onClick = { tab = "PROPOSALS" })
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                GhostPanel {
                    Text(
                        "LANE A (in-app skills): versioned, diffed, sandbox-tested, approval-gated, one-tap rollback. " +
                            "LANE B (core code): unified diff patch proposals exported for GitHub/CI review only — never self-installed.",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphGrey,
                    )
                }
            }

            if (tab == "SKILLS") {
                items(skills, key = { it.id }) { skill ->
                    GhostPanel(padding = 12.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${skill.name} (v${skill.version})", style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                                Text("${skill.slug} · ${skill.permissionLevel} · tools: ${skill.toolsCsv}", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            SignalBadge(
                                text = when (skill.lastTestPassed) {
                                    true -> "TEST PASS"
                                    false -> "TEST FAIL"
                                    null -> "UNTESTED"
                                },
                                color = when (skill.lastTestPassed) {
                                    true -> SignalGreen
                                    false -> SignalRed
                                    null -> SignalAmber
                                },
                                backgroundColor = SurfacePanel,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(skill.description, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            skill.scriptContent,
                            style = MaterialTheme.typography.labelSmall,
                            color = GlyphWhite,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(SurfaceVoid)
                                .border(1.dp, HairlineBorder)
                                .padding(8.dp),
                        )
                        skill.lastTestSummary?.let {
                            Spacer(Modifier.height(4.dp))
                            Text("Last test: $it", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GhostActionButton(label = "RUN TEST", onClick = { onTestSkill(skill) }, modifier = Modifier.weight(1f).testTag("skill_test_${skill.slug}"))
                            GhostActionButton(label = "DRAFT EDIT", onClick = { editTarget = skill }, primary = true, modifier = Modifier.weight(1f))
                            GhostActionButton(label = "ROLLBACK", onClick = { onRollbackSkill(skill) }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            } else {
                if (proposals.isEmpty()) {
                    item {
                        GhostPanel {
                            Text("No skill proposals yet. Run Reflection or tap DRAFT EDIT on a skill.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                        }
                    }
                } else {
                    items(proposals, key = { it.id }) { prop ->
                        val statusColor = when (prop.status) {
                            "PENDING" -> SignalAmber
                            "APPROVED" -> SignalGreen
                            else -> SignalRed
                        }
                        GhostPanel(borderColor = if (prop.status == "PENDING") SignalAmber else HairlineBorder, padding = 12.dp) {
                            SectionHeader(title = "${prop.lane} · ${prop.title}", meta = prop.status)
                            Spacer(Modifier.height(4.dp))
                            Text(prop.reason, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                            Text("Benefit: ${prop.expectedBenefit}", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                prop.diffText,
                                style = MaterialTheme.typography.labelSmall,
                                color = GlyphWhite,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(SurfaceVoid)
                                    .border(1.dp, HairlineBorder)
                                    .padding(8.dp),
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Sandbox test: ${prop.testOutput}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (prop.testPassed) SignalGreen else SignalRed,
                            )
                            Text(Formatters.dateTime(prop.createdAt), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            if (prop.status == "PENDING") {
                                Spacer(Modifier.height(8.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GhostActionButton(
                                        label = if (prop.lane == "LANE_B") "EXPORT DIFF" else "APPROVE & BUMP",
                                        onClick = { onApproveProposal(prop) },
                                        enabled = prop.testPassed,
                                        primary = true,
                                        modifier = Modifier.weight(1f).testTag("proposal_approve_${prop.id}"),
                                    )
                                    GhostActionButton(
                                        label = "REJECT",
                                        onClick = { onRejectProposal(prop) },
                                        destructive = true,
                                        modifier = Modifier.weight(1f).testTag("proposal_reject_${prop.id}"),
                                    )
                                }
                            } else {
                                Spacer(Modifier.height(4.dp))
                                SignalBadge(text = prop.status, color = statusColor, backgroundColor = SurfacePanel)
                            }
                        }
                    }
                }
            }
        }
    }

    editTarget?.let { skill ->
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editTarget = null },
            containerColor = SurfaceVoid,
            titleContentColor = GlyphWhite,
            title = { Text("PROPOSE LANE A EDIT", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Draft a checklist addition for '${skill.slug}'. A unified diff and sandbox test will be created for approval.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("New rule or checklist step") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onProposeEdit(skill, note)
                    editTarget = null
                    tab = "PROPOSALS"
                }) {
                    Text("DRAFT DIFF", color = GlyphWhite)
                }
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) { Text("CANCEL", color = GlyphGrey) }
            },
        )
    }
}
