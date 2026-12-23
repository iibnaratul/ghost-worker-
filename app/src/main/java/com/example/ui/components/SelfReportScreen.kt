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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.data.local.database.SelfReportEntity
import com.example.ui.theme.GhostActionButton
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.OledBlack
import com.example.ui.theme.SectionHeader
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalGreen

@Composable
fun SelfReportScreen(
    reports: List<SelfReportEntity>,
    reflectionScheduled: Boolean,
    onToggleSchedule: (Boolean) -> Unit,
    onRunNow: () -> Unit,
    onOpenSkills: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }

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
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close self report", tint = GlyphWhite)
            }
            Text("JARVIS // SELF-REPORTS", style = MaterialTheme.typography.headlineSmall, color = GlyphWhite, modifier = Modifier.weight(1f))
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                GhostPanel {
                    SectionHeader(title = "REFLECTION LOOP", meta = "OBSERVE → REFLECT → PROPOSE")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Reads real Room logs, commands, and runtime telemetry. Zero fabricated events. Never modifies skills or code without your approval.",
                        style = MaterialTheme.typography.bodySmall,
                        color = GlyphGrey,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Nightly WorkManager reflection", style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                            Text("Charging + battery-not-low constraints. Low battery cost (does not wake LLM).", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                        }
                        Switch(checked = reflectionScheduled, onCheckedChange = onToggleSchedule)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostActionButton(
                            label = "RUN REFLECTION NOW",
                            onClick = onRunNow,
                            primary = true,
                            modifier = Modifier.weight(1f).testTag("self_report_run_now"),
                        )
                        GhostActionButton(
                            label = "VIEW PROPOSALS",
                            onClick = onOpenSkills,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (reports.isEmpty()) {
                item {
                    GhostPanel {
                        Text("No self-reports recorded yet. Tap RUN REFLECTION NOW to inspect real logs.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    }
                }
            } else {
                items(reports, key = { it.id }) { r ->
                    GhostPanel(padding = 12.dp) {
                        SectionHeader(title = Formatters.dateTime(r.createdAt), meta = r.triggerSource)
                        Spacer(Modifier.height(6.dp))
                        Text("OBSERVED", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                        Text(r.observedSummary, style = MaterialTheme.typography.labelSmall, color = GlyphWhite)
                        Spacer(Modifier.height(6.dp))
                        Text("REFLECTION", style = MaterialTheme.typography.labelSmall, color = SignalGreen)
                        Text(r.reflectionsText, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                        Spacer(Modifier.height(4.dp))
                        Text("Proposals drafted: ${r.proposalsCreated}", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    }
                }
            }
        }
    }
}
