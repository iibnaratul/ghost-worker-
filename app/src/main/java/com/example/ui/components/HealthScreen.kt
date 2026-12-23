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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.domain.model.HealthSnapshot
import com.example.domain.model.VoiceCapabilityStatus
import com.example.ui.theme.GhostActionButton
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.OledBlack
import com.example.ui.theme.SectionHeader
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import java.util.Locale

@Composable
fun HealthScreen(
    snapshot: HealthSnapshot?,
    voiceStatus: VoiceCapabilityStatus,
    onRefresh: () -> Unit,
    onClearScratch: () -> Unit,
    onExportBackup: () -> Unit,
    onOpenModelSetup: () -> Unit,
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
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close health dashboard", tint = GlyphWhite)
            }
            Text("JARVIS // SELF-CARE HEALTH", style = MaterialTheme.typography.headlineSmall, color = GlyphWhite, modifier = Modifier.weight(1f))
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                GhostPanel {
                    SectionHeader(title = "RUNTIME & DEVICE HEALTH", meta = if (snapshot?.nativeLibLoaded == true) "SO OK" else "NO NATIVE LIB")
                    Spacer(Modifier.height(6.dp))
                    if (snapshot == null) {
                        Text("Loading real device telemetry...", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    } else {
                        HealthRow("APP VERSION", "v${snapshot.appVersionName} (code=${snapshot.appVersionCode})")
                        HealthRow("MODEL STATUS", snapshot.modelStatusLabel)
                        HealthRow("NATIVE LIB", if (snapshot.nativeLibLoaded) "PRESENT & LOADED" else "MISSING (NON-NATIVE BUILD)")
                        HealthRow("RAM FREE", "${Formatters.bytes(snapshot.availableRamBytes)} / ${Formatters.bytes(snapshot.totalRamBytes)}")
                        HealthRow("STORAGE FREE", "${Formatters.bytes(snapshot.freeStorageBytes)} / ${Formatters.bytes(snapshot.totalStorageBytes)}")
                        HealthRow(
                            "BATTERY",
                            "${snapshot.battery.percent}%${if (snapshot.battery.isCharging) " (charging)" else ""} · ${String.format(Locale.US, "%.1f", snapshot.battery.temperatureC)}°C",
                        )
                        HealthRow("ERROR / WARN LOGS", "${snapshot.errorLogCount} error(s) · ${snapshot.warningLogCount} warning(s)")
                        HealthRow("JARVIS MEMORIES", "${snapshot.memoryItemCount} item(s)")
                        HealthRow("SKILLS / PROPOSALS", "${snapshot.skillCount} skill(s) · ${snapshot.pendingProposalCount} pending")
                        HealthRow("SANDBOX SIZE", Formatters.bytes(snapshot.sandboxBytes))
                        HealthRow("LAST BACKUP", snapshot.lastBackupAt?.let { Formatters.dateTime(it) } ?: "never")
                        HealthRow("LAST REFLECTION", snapshot.lastReflectionAt?.let { Formatters.dateTime(it) } ?: "never")
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostActionButton(label = "REFRESH", onClick = onRefresh, modifier = Modifier.weight(1f).testTag("health_refresh"))
                        GhostActionButton(label = "MODEL SETUP", onClick = onOpenModelSetup, primary = true, modifier = Modifier.weight(1f))
                    }
                }
            }

            item {
                GhostPanel(borderColor = SignalCyan) {
                    SectionHeader(title = "VOICE CAPABILITY (PHASE 2)", meta = "HONEST CHECK")
                    Spacer(Modifier.height(6.dp))
                    Text("STT: ${voiceStatus.sttLabel}", style = MaterialTheme.typography.bodySmall, color = if (voiceStatus.onDeviceSttAvailable) SignalGreen else SignalAmber)
                    Spacer(Modifier.height(4.dp))
                    Text("TTS: ${voiceStatus.ttsLabel}", style = MaterialTheme.typography.bodySmall, color = if (voiceStatus.ttsReady) GlyphWhite else SignalRed)
                    Spacer(Modifier.height(4.dp))
                    Text(voiceStatus.wakeWordNote, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                }
            }

            item {
                GhostPanel(borderColor = SignalAmber) {
                    SectionHeader(title = "MAINTENANCE PROPOSALS", meta = "APPROVAL-GATED")
                    Spacer(Modifier.height(6.dp))
                    if (snapshot == null || snapshot.maintenanceProposals.isEmpty()) {
                        Text("Zero urgent maintenance items detected right now.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    } else {
                        snapshot.maintenanceProposals.forEach { p ->
                            Text("• $p", style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostActionButton(label = "CLEAR SCRATCH", onClick = onClearScratch, modifier = Modifier.weight(1f))
                        GhostActionButton(label = "BACKUP JSON", onClick = onExportBackup, primary = true, modifier = Modifier.weight(1f))
                    }
                }
            }

            item {
                GhostPanel {
                    SectionHeader(title = "UPDATE AWARENESS & LIMITS", meta = "OFFLINE")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "• No silent updates: app updates require CI build + owner install.\n" +
                            "• Zero INTERNET permission: updates/models are brought in manually.\n" +
                            "• MANAGE_EXTERNAL_STORAGE is for personal/sideloaded builds; Play Store restricts it to file managers.\n" +
                            "• WorkManager tasks run opportunistically — Android limits continuous background monitoring.",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphGrey,
                    )
                }
            }
        }
    }
}

@Composable
private fun HealthRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
        Text(value, style = MaterialTheme.typography.labelSmall, color = GlyphWhite)
    }
}
