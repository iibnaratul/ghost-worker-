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
import com.example.core.common.Formatters
import com.example.domain.model.DeviceHardwareSnapshot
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

@Composable
fun ModelSetupScreen(
    modelState: ModelRuntimeState,
    hardware: DeviceHardwareSnapshot,
    onPickModel: () -> Unit,
    onCopyInternal: () -> Unit,
    onLoadModel: () -> Unit,
    onUnloadModel: () -> Unit,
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
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close model setup", tint = GlyphWhite)
            }
            Text("MODEL // INSTALL & VERIFY", style = MaterialTheme.typography.headlineSmall, color = GlyphWhite, modifier = Modifier.weight(1f))
            val statusColor = when (modelState.status) {
                ModelRuntimeStatus.READY_LOADED -> SignalGreen
                ModelRuntimeStatus.READY_UNLOADED -> SignalCyan
                ModelRuntimeStatus.MISSING_NATIVE_LIB, ModelRuntimeStatus.UNCONFIGURED -> SignalAmber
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
                ModelRuntimeStatus.READY_LOADED -> SignalGreen
                ModelRuntimeStatus.READY_UNLOADED -> SignalCyan
                ModelRuntimeStatus.MISSING_NATIVE_LIB -> SignalAmber
                else -> SignalRed
            }
            GhostPanel(borderColor = borderColor) {
                SectionHeader(title = "RUNTIME DIAGNOSTICS", meta = if (modelState.nativeLibraryLoaded) "SO OK" else "SO MISSING")
                Spacer(Modifier.height(6.dp))
                Text(modelState.statusDetail, style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                Spacer(Modifier.height(4.dp))
                Text(modelState.statusDetailBn, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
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
                    InfoRow("FILE NAME", modelState.modelDisplayName ?: "—")
                    InfoRow("MODEL NAME", header.modelName.ifBlank { "not specified in header" })
                    InfoRow("ARCHITECTURE", header.architecture.ifBlank { "unknown" })
                    InfoRow("QUANTIZATION", header.quantization.ifBlank { "unspecified" })
                    InfoRow("SIZE LABEL", header.sizeLabel.ifBlank { "—" })
                    InfoRow("GGUF VERSION", "v${header.version} (${header.tensorCount} tensors · ${header.kvCount} KV)")
                    InfoRow("FILE SIZE", Formatters.bytes(header.fileSizeBytes))
                    InfoRow("STORAGE MODE", if (modelState.isCopiedInternal) "APP-PRIVATE COPY" else "SAF REFERENCE")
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
                    if (modelState.status == ModelRuntimeStatus.READY_LOADED) {
                        GhostActionButton(label = "UNLOAD FROM RAM", onClick = onUnloadModel, destructive = true, modifier = Modifier.fillMaxWidth())
                    } else {
                        GhostActionButton(label = "LOAD INTO RAM (LAZY)", onClick = onLoadModel, primary = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            DotMatrixDivider()

            // Qwen3-1.7B-Instruct Q4_K_M Placement Guide
            GhostPanel {
                SectionHeader(title = "QWEN3-1.7B-INSTRUCT Q4_K_M GUIDE", meta = "OFFLINE")
                Spacer(Modifier.height(8.dp))
                InfoRow("RECOMMENDED FILE", "Qwen3-1.7B-Instruct-Q4_K_M.gguf")
                InfoRow("EXPECTED SIZE", "~1.1 GB – 1.2 GB")
                InfoRow("FREE STORAGE NEEDED", "≥ 2.5 GB (copy + headroom)")
                InfoRow("EST. RAM USAGE", "~1.5 GB – 1.9 GB (ctx 2048)")
                InfoRow("RECOMMENDED PATH", "Download/ or Documents/Models/")
                InfoRow("YOUR FREE STORAGE", Formatters.bytes(hardware.freeStorageBytes))
                Spacer(Modifier.height(8.dp))
                Text(
                    "1. Transfer the .gguf file to your phone manually via USB or browser — GHOST//WORKER never downloads multi-GB models automatically.\n" +
                        "2. Tap PICK .GGUF (SAF) to reference it in-place with zero duplicate disk usage, or COPY INTERNAL to copy it into app-private storage.\n" +
                        "3. On 8GB devices (Nothing Phone 3a), keep context length at 1024–2048 and enable lazy unload. The model also auto-unloads during Android critical low-memory callbacks.",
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
                        "libghost_llama.so is bundled and loaded. You can load a verified GGUF model above."
                    } else {
                        "This build was compiled without NDK/CMake. To bundle libghost_llama.so, push to GitHub to run .github/workflows/android.yml (NDK r26+ + CMake 3.22.1 + llama.cpp) and install the uploaded ghostworker-arm64-debug-apk artifact."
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
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
        Text(value, style = MaterialTheme.typography.labelSmall, color = GlyphWhite)
    }
}
