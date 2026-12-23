package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import com.example.core.ai.GgufHeaderParser
import com.example.core.ai.LlamaNativeBridge
import com.example.core.common.Formatters
import com.example.domain.model.DeviceHardwareSnapshot
import com.example.domain.model.FlashAttnMode
import com.example.domain.model.LlamaDiagnosticConfig
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.ModelRuntimeStatus
import com.example.ui.theme.DotMatrixDivider
import com.example.ui.theme.GhostActionButton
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
import java.util.Locale

@Composable
fun ModelSetupScreen(
    modelState: ModelRuntimeState,
    hardware: DeviceHardwareSnapshot,
    smokeTestLabel: String = "",
    smokeTestOutput: String = "",
    smokeTestRunning: Boolean = false,
    prefillBenchmarks: Map<String, String> = emptyMap(),
    onPickModel: () -> Unit,
    onCopyInternal: () -> Unit,
    onLoadModel: () -> Unit,
    onUnloadModel: () -> Unit,
    onUpdateDiagConfig: (LlamaDiagnosticConfig) -> Unit = {},
    onReloadWithConfig: (LlamaDiagnosticConfig) -> Unit = {},
    onRunDecode1Test: () -> Unit = {},
    onRunRawTest: () -> Unit = {},
    onRunSmokeTest: () -> Unit = {},
    onRunBanglaTest: () -> Unit = {},
    onRunLongCancelTest: () -> Unit = {},
    onRunWatchdogTest: () -> Unit = {},
    onCancelInference: () -> Unit = {},
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val buildInfo = remember(modelState.nativeBuildInfo) {
        LlamaNativeBridge.parseBuildInfo(modelState.nativeBuildInfo)
    }
    var draftCfg by remember(modelState.diagConfig) {
        mutableStateOf(modelState.diagConfig)
    }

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
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close model setup", tint = GlyphWhite)
            }
            Text("MODEL // INSTALL & VERIFY", style = MaterialTheme.typography.headlineSmall, color = GlyphWhite, modifier = Modifier.weight(1f))
            val statusColor = when (modelState.status) {
                ModelRuntimeStatus.READY_LOADED, ModelRuntimeStatus.GENERATING -> SignalGreen
                ModelRuntimeStatus.READY_UNLOADED -> SignalCyan
                ModelRuntimeStatus.MISSING_NATIVE_LIB, ModelRuntimeStatus.UNCONFIGURED, ModelRuntimeStatus.LOADING -> SignalAmber
                else -> SignalRed
            }
            SignalBadge(text = modelState.status.label, color = statusColor, backgroundColor = SurfacePanel, modifier = Modifier.padding(end = 10.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Bilingual Live Status Panel
            val borderColor = when (modelState.status) {
                ModelRuntimeStatus.READY_LOADED, ModelRuntimeStatus.GENERATING -> SignalGreen
                ModelRuntimeStatus.READY_UNLOADED -> SignalCyan
                ModelRuntimeStatus.MISSING_NATIVE_LIB, ModelRuntimeStatus.LOADING -> SignalAmber
                else -> SignalRed
            }
            GhostPanel(borderColor = borderColor) {
                SectionHeader(title = "RUNTIME DIAGNOSTICS", meta = if (modelState.nativeLibraryLoaded) "SO OK" else "SO MISSING")
                Spacer(Modifier.height(6.dp))
                Text(modelState.statusDetail, style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                Spacer(Modifier.height(4.dp))
                Text(modelState.statusDetailBn, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                if (modelState.llamaVersion.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    InfoRow("LLAMA.CPP BUILD", modelState.llamaVersion)
                }
                if (buildInfo.arch.isNotBlank() && buildInfo.arch != "unknown") {
                    InfoRow("ARM ARCH / BACKEND", "${buildInfo.arch} · ${buildInfo.backend} (ngl=0)")
                }
                if (buildInfo.sysInfo.isNotBlank()) {
                    InfoRow("CPU FEATURES", buildInfo.cpuFeaturesSummary())
                }
                val socLine = listOf(
                    hardware.socModel.takeIf { it.isNotBlank() },
                    hardware.hardware.takeIf { it.isNotBlank() },
                    hardware.supportedAbis.takeIf { it.isNotBlank() } ?: hardware.cpuAbi,
                ).filterNotNull().joinToString(" · ")
                if (socLine.isNotBlank()) {
                    InfoRow("DEVICE SOC / ABI", socLine)
                }
                InfoRow("ACTIVE A/B CONFIG", modelState.diagConfig.shortLabel())
                if (modelState.loadModeLabel.isNotBlank()) {
                    InfoRow("LOAD MODE", modelState.loadModeLabel.uppercase())
                }
                if (modelState.ramCheckSummary.isNotBlank()) {
                    InfoRow("RAM CHECK", modelState.ramCheckSummary)
                }
                if (modelState.lastTokensPerSec > 0f) {
                    InfoRow("MEASURED SPEED", "${String.format(Locale.US, "%.1f", modelState.lastTokensPerSec)} tok/s")
                }
                if (modelState.lastTtftMs >= 0L) {
                    InfoRow("TIME TO FIRST TOKEN", "${modelState.lastTtftMs} ms")
                }
                if (modelState.lastComputeError.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "LAST COMPUTE ERROR: ${modelState.lastComputeError}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalRed,
                        modifier = Modifier.testTag("model_setup_last_compute_error"),
                    )
                }
                Spacer(Modifier.height(8.dp))
                VerificationChecklistRow(modelState = modelState)
                if (modelState.copyProgressPercent != null) {
                    Spacer(Modifier.height(10.dp))
                    Text("COPYING TO APP STORAGE: ${modelState.copyProgressPercent}%", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { modelState.copyProgressPercent / 100f },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = SignalCyan,
                        trackColor = HairlineBorder,
                    )
                }
            }

            // Native llama.cpp log ring buffer (bilingual label, visible on-device without adb)
            if (modelState.nativeLogTail.isNotBlank()) {
                GhostPanel(borderColor = if (modelState.status == ModelRuntimeStatus.READY_LOADED || modelState.status == ModelRuntimeStatus.GENERATING) HairlineBorder else SignalAmber) {
                    SectionHeader(title = "LLAMA.CPP NATIVE LOG", meta = "নেটিভ লগ")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = modelState.nativeLogTail,
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphGrey,
                    )
                }
            }

            // A/B Diagnostics Toggles (no rebuild needed — persisted + one-tap reload)
            if (modelState.headerInfo?.isValid == true && modelState.nativeLibraryLoaded) {
                GhostPanel(borderColor = if (draftCfg != modelState.diagConfig) SignalAmber else HairlineBorder) {
                    SectionHeader(
                        title = "A/B ENGINE CONFIG (CPU-ONLY)",
                        meta = if (draftCfg != modelState.diagConfig) "UNSAVED" else "ACTIVE",
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Flip one setting at a time, tap RELOAD WITH CONFIG, then run DECODE-1. KV cache fixed at f16/f16, n_gpu_layers=0. ${modelState.diagConfig.fusedOpsNote}.",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphDim,
                    )
                    Spacer(Modifier.height(8.dp))
                    ToggleGroupRow(
                        label = "FLASH ATTENTION (default: AUTO)",
                        options = FlashAttnMode.entries.map { it.label to (draftCfg.flashAttnMode == it) },
                        onSelect = { idx ->
                            val next = draftCfg.copy(flashAttnMode = FlashAttnMode.entries[idx])
                            draftCfg = next
                            onUpdateDiagConfig(next)
                        },
                        tagPrefix = "diag_fa",
                    )
                    Spacer(Modifier.height(6.dp))
                    ToggleGroupRow(
                        label = "BATCH / UBATCH (default: 16/16)",
                        options = LlamaDiagnosticConfig.BATCH_PRESETS.map { (b, ub) ->
                            "$b/$ub" to (draftCfg.batchSize == b && draftCfg.ubatchSize == ub)
                        },
                        onSelect = { idx ->
                            val (b, ub) = LlamaDiagnosticConfig.BATCH_PRESETS[idx]
                            val next = draftCfg.copy(batchSize = b, ubatchSize = ub)
                            draftCfg = next
                            onUpdateDiagConfig(next)
                        },
                        tagPrefix = "diag_batch",
                    )
                    Spacer(Modifier.height(6.dp))
                    ToggleGroupRow(
                        label = "THREADS",
                        options = LlamaDiagnosticConfig.THREAD_PRESETS.map { t ->
                            "$t THR" to (draftCfg.threads == t)
                        },
                        onSelect = { idx ->
                            val next = draftCfg.copy(threads = LlamaDiagnosticConfig.THREAD_PRESETS[idx])
                            draftCfg = next
                            onUpdateDiagConfig(next)
                        },
                        tagPrefix = "diag_thr",
                    )
                    Spacer(Modifier.height(6.dp))
                    ToggleGroupRow(
                        label = "CONTEXT WINDOW (KV: f16/f16)",
                        options = LlamaDiagnosticConfig.CTX_PRESETS.map { c ->
                            "$c" to (draftCfg.contextLength == c)
                        },
                        onSelect = { idx ->
                            val next = draftCfg.copy(contextLength = LlamaDiagnosticConfig.CTX_PRESETS[idx])
                            draftCfg = next
                            onUpdateDiagConfig(next)
                        },
                        tagPrefix = "diag_ctx",
                    )
                    Spacer(Modifier.height(10.dp))
                    GhostActionButton(
                        label = "RELOAD WITH CONFIG (${draftCfg.flashAttnMode.label} · ${draftCfg.batchSize}/${draftCfg.ubatchSize} · ${draftCfg.threads}T)",
                        onClick = { onReloadWithConfig(draftCfg) },
                        primary = draftCfg != modelState.diagConfig,
                        enabled = !smokeTestRunning && modelState.status != ModelRuntimeStatus.LOADING,
                        modifier = Modifier.fillMaxWidth().testTag("model_setup_reload_cfg"),
                    )
                }
            }

            // On-device generation diagnostics & minimal repro acceptance tests (DECODE-1 first)
            if (modelState.status == ModelRuntimeStatus.READY_LOADED || modelState.status == ModelRuntimeStatus.GENERATING || smokeTestOutput.isNotBlank() || modelState.genElapsedMs > 0L) {
                GhostPanel(borderColor = if (smokeTestRunning) SignalCyan else if (modelState.lastComputeError.isNotBlank()) SignalRed else SignalGreen) {
                    SectionHeader(
                        title = "GENERATION DIAGNOSTICS & TESTS",
                        meta = if (smokeTestRunning) {
                            "${modelState.genPhase} · ${modelState.genTokenCount}T"
                        } else if (modelState.lastTokensPerSec > 0f) {
                            "${String.format(Locale.US, "%.1f", modelState.lastTokensPerSec)} TOK/S"
                        } else {
                            "REAL GEN"
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    if (smokeTestLabel.isNotBlank()) {
                        InfoRow("ACTIVE TEST", smokeTestLabel)
                    } else {
                        Text(
                            text = "Run DECODE-1 first (4-token raw prompt → 1 token) to isolate kernel compute errors fast. Compute errors abort in <1s; watchdogs: 30s TTFT · 15s stall.",
                            style = MaterialTheme.typography.labelSmall,
                            color = GlyphDim,
                        )
                    }
                    if (smokeTestRunning || modelState.genElapsedMs > 0L || modelState.genTokenCount > 0 || modelState.genKtReceived > 0) {
                        Spacer(Modifier.height(6.dp))
                        val elapsedSec = modelState.genElapsedMs / 1000f
                        val ttftText = if (modelState.lastTtftMs >= 0L) "${modelState.lastTtftMs}ms" else "—"
                        val tpsText = if (modelState.lastTokensPerSec > 0f) "${String.format(Locale.US, "%.1f", modelState.lastTokensPerSec)}" else "—"
                        InfoRow("PHASE", modelState.genPhase)
                        InfoRow("SAMPLED / JNI→KT", "${modelState.genTokenCount} · ${modelState.genJniEmits}→${modelState.genKtReceived}")
                        InfoRow("ELAPSED / TTFT / TOK/S", "${String.format(Locale.US, "%.1f", elapsedSec)}s · $ttftText · $tpsText")
                    }
                    if (modelState.lastTemplateMode.isNotBlank() && modelState.lastTemplateMode != "none") {
                        InfoRow("TEMPLATE", modelState.lastTemplateMode)
                    }
                    if (modelState.lastSamplerSummary.isNotBlank() && modelState.lastSamplerSummary != "none") {
                        InfoRow("SAMPLER", modelState.lastSamplerSummary)
                    }
                    if (modelState.lastStopIdsSummary.isNotBlank() && modelState.lastStopIdsSummary != "none") {
                        InfoRow("STOP IDS", modelState.lastStopIdsSummary)
                    }
                    if (smokeTestOutput.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(OledBlack)
                                .border(1.dp, HairlineBorder)
                                .padding(10.dp),
                        ) {
                            Text(
                                text = smokeTestOutput,
                                style = MaterialTheme.typography.bodySmall,
                                color = GlyphWhite,
                                modifier = Modifier.testTag("model_setup_smoke_output"),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (smokeTestRunning) {
                        GhostActionButton(
                            label = "CANCEL GENERATION",
                            onClick = onCancelInference,
                            destructive = true,
                            modifier = Modifier.fillMaxWidth().testTag("model_setup_smoke_cancel"),
                        )
                    } else if (modelState.status == ModelRuntimeStatus.READY_LOADED) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            GhostActionButton(
                                label = "1. DECODE-1 (4-TOK → 1-TOK)",
                                onClick = onRunDecode1Test,
                                primary = true,
                                modifier = Modifier.fillMaxWidth().testTag("model_setup_decode1_run"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                GhostActionButton(
                                    label = "2. RAW COMPLETION",
                                    onClick = onRunRawTest,
                                    modifier = Modifier.weight(1f).testTag("model_setup_raw_run"),
                                )
                                GhostActionButton(
                                    label = "3. CHAT SMOKE (2+2)",
                                    onClick = onRunSmokeTest,
                                    modifier = Modifier.weight(1f).testTag("model_setup_smoke_run"),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                GhostActionButton(
                                    label = "4. BANGLA TEST",
                                    onClick = onRunBanglaTest,
                                    modifier = Modifier.weight(1f).testTag("model_setup_bangla_run"),
                                )
                                GhostActionButton(
                                    label = "5. LONG (CANCEL)",
                                    onClick = onRunLongCancelTest,
                                    modifier = Modifier.weight(1f).testTag("model_setup_long_run"),
                                )
                            }
                            GhostActionButton(
                                label = "6. WATCHDOG (OVERSIZED)",
                                onClick = onRunWatchdogTest,
                                modifier = Modifier.fillMaxWidth().testTag("model_setup_watchdog_run"),
                            )
                            if (prefillBenchmarks.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "PREFILL A/B COMPARE (16/16 default vs 64/64 test)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SignalCyan,
                                )
                                prefillBenchmarks.entries.forEach { (cfgLabel, stats) ->
                                    Text("• $cfgLabel → $stats", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                                }
                            }
                        }
                    }
                }
            }

            // GGUF Header Inspection Results
            val header = modelState.headerInfo
            GhostPanel {
                SectionHeader(
                    title = "GGUF HEADER INSPECTOR",
                    meta = if (header?.isValid == true) "MAGIC OK" else "UNVERIFIED",
                )
                Spacer(Modifier.height(8.dp))
                if (header == null) {
                    Text("No .gguf file selected yet. Pick a file via SAF to verify magic bytes (0x46554747), version, quantization, and tensor count.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                } else if (!header.isValid) {
                    Text("INVALID: ${header.error}", style = MaterialTheme.typography.bodySmall, color = SignalRed)
                } else {
                    val archSupported = GgufHeaderParser.isKnownSupportedArchitecture(header.architecture)
                    InfoRow("FILE NAME", modelState.modelDisplayName ?: "—")
                    InfoRow("MODEL NAME", header.modelName.ifBlank { "not specified in header" })
                    InfoRow("ARCHITECTURE", header.architecture.ifBlank { "unknown" } + if (!archSupported) " (UNRECOGNIZED)" else "")
                    InfoRow("QUANTIZATION", header.quantization.ifBlank { "unspecified" })
                    InfoRow("SIZE LABEL", header.sizeLabel.ifBlank { "—" })
                    InfoRow("GGUF VERSION", "v${header.version} (${header.tensorCount} tensors · ${header.kvCount} KV)")
                    InfoRow("FILE SIZE", Formatters.bytes(header.fileSizeBytes))
                    InfoRow("STORAGE MODE", modelState.storageModeLabel.ifBlank { if (modelState.isCopiedInternal) "APP-PRIVATE COPY" else "SAF FD (/proc/self/fd)" })
                    if (modelState.modelSha256Short.isNotBlank()) {
                        val verifyTag = if (modelState.copyVerified == true) " · OK" else if (modelState.copyVerified == false) " · MISMATCH" else ""
                        InfoRow("COPY SHA-256", "${modelState.modelSha256Short}$verifyTag")
                    }
                    InfoRow("CONTEXT / THREADS", "ctx=${modelState.contextLength} · thr=${modelState.threadCount}")
                    InfoRow("EST. RAM NEEDED", Formatters.bytes(modelState.estimatedRamBytes))
                    InfoRow("AVAILABLE RAM", Formatters.bytes(hardware.availableRamBytes))
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostActionButton(
                        label = "PICK .GGUF (SAF)",
                        onClick = onPickModel,
                        primary = header == null,
                        modifier = Modifier.weight(1f).testTag("model_setup_pick"),
                    )
                    GhostActionButton(
                        label = "COPY INTERNAL",
                        onClick = onCopyInternal,
                        enabled = header?.isValid == true && !modelState.isCopiedInternal && modelState.copyProgressPercent == null,
                        modifier = Modifier.weight(1f).testTag("model_setup_copy"),
                    )
                }
                if (header?.isValid == true && modelState.nativeLibraryLoaded) {
                    Spacer(Modifier.height(8.dp))
                    if (modelState.status == ModelRuntimeStatus.READY_LOADED || modelState.status == ModelRuntimeStatus.GENERATING) {
                        GhostActionButton(label = "UNLOAD FROM RAM", onClick = onUnloadModel, destructive = true, modifier = Modifier.fillMaxWidth())
                    } else {
                        GhostActionButton(label = "LOAD INTO RAM (LAZY)", onClick = onLoadModel, primary = true, modifier = Modifier.fillMaxWidth().testTag("model_setup_load"))
                    }
                }
            }

            DotMatrixDivider()

            // Model Placement Guide
            GhostPanel {
                SectionHeader(title = "LOCAL GGUF PLACEMENT GUIDE", meta = "OFFLINE")
                Spacer(Modifier.height(8.dp))
                InfoRow("SMALL TEST MODEL", "SmolLM2-360M-Instruct-Q4_K_M.gguf")
                InfoRow("RECOMMENDED MODEL", "Qwen3-1.7B-Instruct-Q4_K_M.gguf")
                InfoRow("FREE STORAGE NEEDED", "≥ 2.5 GB (for 1.7B copy + headroom)")
                InfoRow("FIRST-LOAD CONTEXT", "1024 tokens (safer RAM default)")
                InfoRow("YOUR FREE STORAGE", Formatters.bytes(hardware.freeStorageBytes))
                Spacer(Modifier.height(8.dp))
                Text(
                    "1. Transfer the .gguf file manually via USB or browser — GHOST//WORKER never downloads models automatically.\n" +
                        "2. Tap PICK .GGUF (SAF) to test via /proc/self/fd, or COPY INTERNAL to place a SHA-256 verified copy in app-private storage (recommended for mmap reliability).\n" +
                        "3. On 8GB devices (Nothing Phone 3a), start at ctx=1024 and keep lazy unload enabled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GlyphGrey,
                )
            }

            // Native Build Info
            GhostPanel(borderColor = if (modelState.nativeLibraryLoaded) SignalGreen else SignalAmber) {
                SectionHeader(title = "NATIVE LIB (ARM64-V8A)", meta = if (modelState.nativeLibraryLoaded) "PRESENT" else "MISSING")
                Spacer(Modifier.height(6.dp))
                Text(
                    if (modelState.nativeLibraryLoaded) {
                        "libghost_llama.so is bundled (${modelState.llamaVersion}). Native session IDs are positive opaque handles."
                    } else {
                        "This build was compiled without NDK/CMake. To bundle libghost_llama.so, push to GitHub to run .github/workflows/android.yml and install the uploaded ghostworker-arm64-debug-apk artifact."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = GlyphGrey,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "এই অ্যাপটি নেটওয়ার্ক ছাড়াই সম্পূর্ণ অফলাইনে কাজ করে। মডেল ছাড়াও ডিটারমিনিস্টিক এক্সট্রাক্টর ও প্ল্যানার সচল থাকে।",
                    style = MaterialTheme.typography.labelSmall,
                    color = GlyphDim,
                )
            }
        }
    }
}

@Composable
private fun VerificationChecklistRow(modelState: ModelRuntimeState) {
    val libLoaded = modelState.nativeLibraryLoaded
    val fileValid = modelState.headerInfo?.isValid == true
    val inRam = modelState.status == ModelRuntimeStatus.READY_LOADED || modelState.status == ModelRuntimeStatus.GENERATING
    val firstTok = modelState.lastTtftMs >= 0L
    val completed = modelState.genPhase == "DONE" && modelState.genTokenCount > 0

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CheckChip(label = "LIB PRESENT", ok = libLoaded, modifier = Modifier.weight(1f))
            CheckChip(label = "LIB LOADED", ok = libLoaded, modifier = Modifier.weight(1f))
            CheckChip(label = "MODEL FILE", ok = fileValid, modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CheckChip(label = "IN RAM", ok = inRam, modifier = Modifier.weight(1f))
            CheckChip(label = "FIRST TOK", ok = firstTok, modifier = Modifier.weight(1f))
            CheckChip(label = "COMPLETED", ok = completed, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CheckChip(label: String, ok: Boolean, modifier: Modifier = Modifier) {
    val accent = if (ok) SignalGreen else GlyphDim
    Text(
        text = if (ok) "● $label" else "○ $label",
        style = MaterialTheme.typography.labelSmall,
        color = accent,
        maxLines = 1,
        modifier = modifier
            .background(OledBlack)
            .border(1.dp, if (ok) SignalGreen else HairlineBorder)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    )
}

@Composable
private fun ToggleGroupRow(
    label: String,
    options: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit,
    tagPrefix: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEachIndexed { idx, (text, selected) ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .widthIn(min = 56.dp)
                        .background(if (selected) SurfacePanel else OledBlack)
                        .border(1.dp, if (selected) SignalCyan else HairlineBorder)
                        .clickable { onSelect(idx) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("${tagPrefix}_$idx"),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) SignalCyan else GlyphGrey,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = GlyphDim, modifier = Modifier.padding(end = 8.dp))
        Text(
            value,
            style = MaterialTheme.typography.labelSmall,
            color = GlyphWhite,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}
