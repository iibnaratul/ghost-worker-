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
import com.example.core.jarvis.TtsVoiceInfo
import com.example.data.local.preferences.GhostUserPrefs
import com.example.domain.model.DeviceHardwareSnapshot
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.VoiceCapabilityStatus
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
import com.example.ui.theme.SignalCyan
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
    voiceStatus: VoiceCapabilityStatus? = null,
    availableVoices: List<TtsVoiceInfo> = emptyList(),
    ttsSpeaking: Boolean = false,
    onToggleTtsMute: () -> Unit = {},
    onStopSpeaking: () -> Unit = {},
    onUpdateVoicePrefs: (voiceEn: String?, voiceBn: String?, rate: Float?, pitch: Float?, sttLocale: String?) -> Unit = { _, _, _, _, _ -> },
    onAuditionVoice: (voiceName: String, sampleLang: String) -> Unit = { _, _ -> },
    onSetVoiceVerdict: (voiceName: String, verdict: String) -> Unit = { _, _ -> },
    onResetVoiceDefaults: () -> Unit = {},
    onOpenSystemTtsSettings: () -> Unit = {},
) {
    var ctxSlider by remember(prefs.contextLength) { mutableFloatStateOf(prefs.contextLength.toFloat()) }
    var thrSlider by remember(prefs.threadCount) { mutableFloatStateOf(prefs.threadCount.toFloat()) }
    var rateSlider by remember(prefs.ttsRate) { mutableFloatStateOf(prefs.ttsRate) }
    var pitchSlider by remember(prefs.ttsPitch) { mutableFloatStateOf(prefs.ttsPitch) }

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
                        Text("Keep Model Loaded", style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                        Text("ON by default so chat stays warm between turns (Android still unloads on critical low memory).", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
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

        // Voice Jarvis (TTS, STT, Audition & Natural Prosody)
        item {
            SectionHeader(title = "VOICE JARVIS (TTS & STT)", meta = if (prefs.ttsMuted) "VOICE OFF" else "VOICE ON")
            Spacer(Modifier.height(8.dp))
            GhostPanel {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Speak Replies Aloud (TTS)", style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                        Text("Speaks only reply text (no chips, citations, or markdown).", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    }
                    Switch(
                        checked = !prefs.ttsMuted,
                        onCheckedChange = { wantOn -> if (wantOn == prefs.ttsMuted) onToggleTtsMute() },
                        colors = SwitchDefaults.colors(checkedThumbColor = OledBlack, checkedTrackColor = GlyphWhite),
                    )
                }
                if (ttsSpeaking) {
                    Spacer(Modifier.height(6.dp))
                    GhostActionButton(label = "STOP SPEAKING NOW", onClick = onStopSpeaking, destructive = true, modifier = Modifier.fillMaxWidth())
                }
                voiceStatus?.let { vs ->
                    Spacer(Modifier.height(6.dp))
                    SecurityRow(
                        "ON-DEVICE STT",
                        vs.sttLabelShort.ifBlank { if (vs.onDeviceSttAvailable) "ON-DEVICE" else "UNAVAILABLE" },
                        if (vs.onDeviceSttAvailable) SignalGreen else SignalAmber,
                    )
                    if (vs.dndNote.isNotBlank()) {
                        Text("NOTE: ${vs.dndNote}", style = MaterialTheme.typography.labelSmall, color = SignalAmber)
                    }
                    if (vs.banglaVoiceNotice.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(vs.banglaVoiceNotice, style = MaterialTheme.typography.labelSmall, color = SignalAmber)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("SPEECH RATE: ${String.format(java.util.Locale.US, "%.2fx", rateSlider)} (default 0.95x)", style = MaterialTheme.typography.labelMedium, color = GlyphWhite)
                Slider(
                    value = rateSlider,
                    onValueChange = { rateSlider = it },
                    onValueChangeFinished = { onUpdateVoicePrefs(null, null, rateSlider, null, null) },
                    valueRange = 0.70f..1.40f,
                    colors = SliderDefaults.colors(thumbColor = GlyphWhite, activeTrackColor = GlyphWhite, inactiveTrackColor = SurfacePanel),
                )
                Text("SPEECH PITCH: ${String.format(java.util.Locale.US, "%.2f", pitchSlider)} (default 0.85 · male Jarvis)", style = MaterialTheme.typography.labelMedium, color = GlyphWhite)
                Slider(
                    value = pitchSlider,
                    onValueChange = { pitchSlider = it },
                    onValueChangeFinished = { onUpdateVoicePrefs(null, null, null, pitchSlider, null) },
                    valueRange = 0.75f..1.30f,
                    colors = SliderDefaults.colors(thumbColor = GlyphWhite, activeTrackColor = GlyphWhite, inactiveTrackColor = SurfacePanel),
                )
                Spacer(Modifier.height(6.dp))
                GhostActionButton(
                    label = "RESET TO JARVIS DEFAULT (MALE en-GB · 0.85 / 0.95)",
                    onClick = {
                        rateSlider = 0.95f
                        pitchSlider = 0.85f
                        onResetVoiceDefaults()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text("PUSH-TO-TALK LOCALE", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("auto" to "AUTO", "en-US" to "EN", "bn-BD" to "বাংলা").forEach { (code, label) ->
                        GhostChipButton(
                            label = label,
                            selected = prefs.sttLocaleMode == code,
                            onClick = { onUpdateVoicePrefs(null, null, null, null, code) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Experimental Wake Word (OFF)", style = MaterialTheme.typography.titleMedium, color = GlyphDim)
                        Text("Disabled by default — always-listening drains battery and requires separate audio model.", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                    }
                    Switch(
                        checked = false,
                        onCheckedChange = {},
                        enabled = false,
                    )
                }
                Spacer(Modifier.height(10.dp))
                GhostActionButton(
                    label = "OPEN SYSTEM TTS SETTINGS (GET GOOGLE TTS bn-BD / EN)",
                    onClick = onOpenSystemTtsSettings,
                    primary = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (availableVoices.isNotEmpty()) {
                    val verdicts = remember(prefs.ttsVoiceVerdictsCsv) {
                        com.example.data.local.preferences.GhostPreferences.parseVoiceVerdicts(prefs.ttsVoiceVerdictsCsv)
                    }
                    val enVoices = availableVoices.filter { !it.localeTag.startsWith("bn", ignoreCase = true) }.take(8)
                    val bnVoices = availableVoices.filter { it.localeTag.startsWith("bn", ignoreCase = true) }.take(6)
                    val groups = listOf("ENGLISH (en-GB MALE FIRST)" to enVoices, "BANGLA (bn-BD / bn-IN)" to bnVoices)
                        .filter { it.second.isNotEmpty() }

                    groups.forEach { (groupTitle, list) ->
                        Spacer(Modifier.height(10.dp))
                        Text("$groupTitle · ${list.size} SHOWN", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                        list.forEach { v ->
                            val isBn = v.localeTag.startsWith("bn", ignoreCase = true)
                            val selected = if (isBn) prefs.ttsVoiceNameBn == v.name else prefs.ttsVoiceNameEn == v.name
                            val verdict = verdicts[v.name.replace(",", "_").replace("=", "_")]
                            val qColor = when (v.qualityLabel) {
                                "HIGH" -> SignalGreen
                                "NORMAL" -> SignalAmber
                                else -> SignalRed
                            }
                            Spacer(Modifier.height(6.dp))
                            GhostPanel(borderColor = if (selected) SignalGreen else SurfacePanel, padding = 8.dp) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${v.displayLanguage} · ${v.name.takeLast(24)}", style = MaterialTheme.typography.labelSmall, color = GlyphWhite)
                                            Spacer(Modifier.height(2.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                SignalBadge(text = v.qualityLabel, color = qColor, backgroundColor = SurfacePanel)
                                                SignalBadge(
                                                    text = if (v.genderLabel == "UNKNOWN") "NEUTRAL?" else v.genderLabel,
                                                    color = when (v.genderLabel) {
                                                        "MALE" -> SignalCyan
                                                        "FEMALE" -> SignalAmber
                                                        else -> GlyphGrey
                                                    },
                                                    backgroundColor = SurfacePanel,
                                                )
                                                SignalBadge(
                                                    text = if (v.isNetworkRequired) "NETWORK" else "OFFLINE",
                                                    color = if (v.isNetworkRequired) SignalRed else SignalGreen,
                                                    backgroundColor = SurfacePanel,
                                                )
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            GhostChipButton(
                                                label = if (isBn) "SAMPLE" else "TEST",
                                                selected = false,
                                                onClick = { onAuditionVoice(v.name, if (isBn) "bn" else "en") },
                                            )
                                            GhostChipButton(
                                                label = if (selected) "USED" else "USE",
                                                selected = selected,
                                                onClick = {
                                                    if (isBn) onUpdateVoicePrefs(null, v.name, null, null, null)
                                                    else onUpdateVoicePrefs(v.name, null, null, null, null)
                                                },
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("VERDICT:", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                                        GhostChipButton(
                                            label = "LIKE",
                                            selected = verdict == "LIKE",
                                            onClick = { onSetVoiceVerdict(v.name, "LIKE") },
                                        )
                                        GhostChipButton(
                                            label = "ROBOTIC",
                                            selected = verdict == "ROBOTIC",
                                            onClick = { onSetVoiceVerdict(v.name, "ROBOTIC") },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "OFFLINE NEURAL VOICE STATUS (NOT INSTALLED): This APK has zero INTERNET permission, so no in-app download is performed. Candidate Piper / sherpa-onnx VITS male packs for a future approved sideload build: en_GB-alan-medium (~63 MB), en_US-ryan-medium (~63 MB), en_GB-northern_english_male-medium (~63 MB), bn MMS/VITS (~110 MB). Bangla sentences automatically stay separate from English phonemes.",
                    style = MaterialTheme.typography.labelSmall,
                    color = GlyphDim,
                )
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
