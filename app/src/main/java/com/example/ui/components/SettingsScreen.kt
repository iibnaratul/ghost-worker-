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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.data.local.preferences.GhostUserPrefs
import com.example.domain.model.DeviceHardwareSnapshot
import com.example.domain.model.ModelRuntimeState
import com.example.ui.theme.DotMatrixDivider
import com.example.ui.theme.GhostActionButton
import com.example.ui.theme.GhostChipButton
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.OledBlack
import com.example.ui.theme.SectionHeader
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalBadge
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SurfacePanel

@Composable
fun SettingsScreen(
    prefs: GhostUserPrefs,
    modelState: ModelRuntimeState,
    hardware: DeviceHardwareSnapshot,
    onUpdateInference: (Int, Int, Boolean) -> Unit,
    onUpdateWatcher: (Boolean, Int) -> Unit,
    onUpdateSecurity: (Boolean, Boolean) -> Unit,
    onPickModel: () -> Unit,
    onUnloadModel: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
) {
    var ctxSlider by remember(prefs.contextLength) { mutableFloatStateOf(prefs.contextLength.toFloat()) }
    var thrSlider by remember(prefs.threadCount) { mutableFloatStateOf(prefs.threadCount.toFloat()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Security Posture
        item {
            SectionHeader(title = "SECURITY & PRIVACY POSTURE", meta = "ZERO CLOUD")
            Spacer(Modifier.height(8.dp))
            GhostPanel(borderColor = SignalGreen) {
                SecurityRow("INTERNET PERMISSION", "ABSENT", SignalGreen)
                SecurityRow("CLOUD AI / FIREBASE", "DISABLED", SignalGreen)
                SecurityRow("STORAGE ACCESS", "SCOPED SAF ONLY", SignalGreen)
                SecurityRow("SHELL EXECUTION", "BLOCKED", SignalGreen)
                SecurityRow("SILENT DELETE/OVERWRITE", "FORBIDDEN", SignalGreen)
                SecurityRow("NATIVE LIB (libghost_llama.so)", if (modelState.nativeLibraryLoaded) "LOADED" else "NOT BUNDLED", if (modelState.nativeLibraryLoaded) SignalGreen else SignalAmber)
            }
        }

        // Performance & Local AI (8GB RAM Tuning)
        item {
            SectionHeader(title = "GHOST//BRAIN PERFORMANCE", meta = "8GB RAM TARGET")
            Spacer(Modifier.height(8.dp))
            GhostPanel {
                Text("CONTEXT LENGTH: ${ctxSlider.toInt()} tokens", style = MaterialTheme.typography.labelMedium, color = GlyphWhite)
                Slider(
                    value = ctxSlider,
                    onValueChange = { ctxSlider = it },
                    valueRange = 512f..4096f,
                    steps = 6,
                    colors = SliderDefaults.colors(thumbColor = GlyphWhite, activeTrackColor = GlyphWhite, inactiveTrackColor = SurfacePanel),
                )
                Text("CPU THREADS: ${thrSlider.toInt()} / ${hardware.coreCount} cores", style = MaterialTheme.typography.labelMedium, color = GlyphWhite)
                Slider(
                    value = thrSlider,
                    onValueChange = { thrSlider = it },
                    valueRange = 1f..hardware.coreCount.coerceIn(2, 8).toFloat(),
                    steps = (hardware.coreCount.coerceIn(2, 8) - 2).coerceAtLeast(0),
                    colors = SliderDefaults.colors(thumbColor = GlyphWhite, activeTrackColor = GlyphWhite, inactiveTrackColor = SurfacePanel),
                )
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Keep Model Resident", style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                        Text("Off recommended on 8GB RAM (lazy load/unload).", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    }
                    Switch(
                        checked = prefs.keepModelLoaded,
                        onCheckedChange = { onUpdateInference(ctxSlider.toInt(), thrSlider.toInt(), it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = OledBlack, checkedTrackColor = GlyphWhite),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostActionButton(
                        label = "APPLY CONFIG",
                        onClick = { onUpdateInference(ctxSlider.toInt(), thrSlider.toInt(), prefs.keepModelLoaded) },
                        primary = true,
                        modifier = Modifier.weight(1f),
                    )
                    GhostActionButton(
                        label = "PICK .GGUF",
                        onClick = onPickModel,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (modelState.status.name == "READY_LOADED") {
                    Spacer(Modifier.height(8.dp))
                    GhostActionButton(label = "UNLOAD MODEL NOW", onClick = onUnloadModel, destructive = true, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // Ghost Watcher (WorkManager)
        item {
            SectionHeader(title = "GHOST//WATCHER", meta = "WORKMANAGER")
            Spacer(Modifier.height(8.dp))
            GhostPanel {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Periodic Background Scan", style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                        Text("Android Doze enforces ≥15m WorkManager intervals.", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    }
                    Switch(
                        checked = prefs.watcherEnabled,
                        onCheckedChange = { onUpdateWatcher(it, prefs.scanIntervalMinutes) },
                        colors = SwitchDefaults.colors(checkedThumbColor = OledBlack, checkedTrackColor = GlyphWhite),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("INTERVAL (MINUTES)", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 60, 180).forEach { min ->
                        GhostChipButton(
                            label = "${min}M",
                            selected = prefs.scanIntervalMinutes == min,
                            onClick = { onUpdateWatcher(prefs.watcherEnabled, min) },
                        )
                    }
                }
            }
        }

        // Guardian Switches
        item {
            SectionHeader(title = "GUARDIAN CONTROLS", meta = "L0–L4")
            Spacer(Modifier.height(8.dp))
            GhostPanel {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Strict Approval Mode", style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                        Text("Enforce explicit extra confirmation for L4 actions.", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    }
                    Switch(
                        checked = prefs.strictApprovalMode,
                        onCheckedChange = { onUpdateSecurity(it, prefs.notificationsEnabled) },
                        colors = SwitchDefaults.colors(checkedThumbColor = OledBlack, checkedTrackColor = GlyphWhite),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Workflow Notifications", style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                        Text("Alert on completed background workflow runs.", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    }
                    Switch(
                        checked = prefs.notificationsEnabled,
                        onCheckedChange = { onUpdateSecurity(prefs.strictApprovalMode, it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = OledBlack, checkedTrackColor = GlyphWhite),
                    )
                }
            }
        }

        // Hardware Info & Backup
        item {
            SectionHeader(title = "HARDWARE & BACKUP", meta = hardware.cpuAbi.uppercase())
            Spacer(Modifier.height(8.dp))
            GhostPanel {
                SecurityRow("TOTAL RAM", Formatters.bytes(hardware.totalRamBytes), GlyphWhite)
                SecurityRow("AVAILABLE RAM", Formatters.bytes(hardware.availableRamBytes), if (hardware.lowMemory) SignalRed else SignalGreen)
                SecurityRow("FREE STORAGE", Formatters.bytes(hardware.freeStorageBytes), GlyphWhite)
                SecurityRow("CPU CORES", "${hardware.coreCount}", GlyphWhite)
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostActionButton(label = "EXPORT BACKUP", onClick = onExportBackup, modifier = Modifier.weight(1f))
                    GhostActionButton(label = "RESTORE BACKUP", onClick = onImportBackup, modifier = Modifier.weight(1f))
                }
            }
        }

        // Honest Android Limitations
        item {
            DotMatrixDivider()
            Spacer(Modifier.height(6.dp))
            GhostPanel(borderColor = SignalAmber) {
                Text("HONEST ANDROID PLATFORM LIMITATIONS", style = MaterialTheme.typography.labelLarge, color = SignalAmber)
                Spacer(Modifier.height(6.dp))
                Text(
                    "1. Real-time continuous FileObserver monitoring is restricted for SAF document trees and Doze mode; periodic WorkManager scans (≥15m) + manual rescan are used.\n" +
                        "2. SAF deletions are permanent (Android provides no Trash rollback for arbitrary DocumentFile deletes).\n" +
                        "3. Native llama.cpp inference requires building libghost_llama.so locally with Android NDK + llama.cpp (-PGHOST_BUILD_NATIVE=true) and installing a local Qwen3-1.7B-Instruct Q4_K_M GGUF file.\n" +
                        "4. Pure-Kotlin PDF extraction reads uncompressed/FlateDecode text streams; scanned image PDFs require OCR.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GlyphGrey,
                )
            }
        }
    }
}

@Composable
private fun SecurityRow(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color) {
    Row(
        modifier = Modifier.fillMaxWidth().height(28.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
        SignalBadge(text = value, color = valueColor, backgroundColor = SurfacePanel)
    }
}
