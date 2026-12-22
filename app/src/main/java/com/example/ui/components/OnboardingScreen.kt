package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.ModelRuntimeState
import com.example.ui.theme.DotMatrixBackgroundBand
import com.example.ui.theme.DotMatrixDivider
import com.example.ui.theme.GhostActionButton
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.OledBlack
import com.example.ui.theme.PipelineStrip
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.StatusGlyph

@Composable
fun OnboardingScreen(
    folderCount: Int,
    modelState: ModelRuntimeState,
    onPickFolder: () -> Unit,
    onPickModel: () -> Unit,
    onComplete: () -> Unit,
) {
    var step by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Header with dot-matrix band
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(2.dp))
            ) {
                DotMatrixBackgroundBand(modifier = Modifier.fillMaxSize())
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusGlyph(color = SignalRed, pulsing = true, size = 8.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "INIT // BOOT SEQUENCE 0${step + 1}/03",
                            style = MaterialTheme.typography.labelMedium,
                            color = GlyphGrey,
                        )
                    }
                    Text(
                        text = "GHOST//WORKER",
                        style = MaterialTheme.typography.displayMedium,
                        color = GlyphWhite,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                repeat(3) { idx ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .background(if (idx <= step) GlyphWhite else HairlineBorder)
                    )
                }
            }
        }

        AnimatedContent(targetState = step, label = "onboarding_step") { current ->
            when (current) {
                0 -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Outlined.Shield, contentDescription = null, tint = GlyphWhite)
                    Text(
                        text = "YOUR DEVICE. YOUR DATA. YOUR AGENT.",
                        style = MaterialTheme.typography.headlineLarge,
                        color = GlyphWhite,
                    )
                    Text(
                        text = "GHOST//WORKER operates strictly offline with zero INTERNET permission, zero cloud AI APIs, and zero Firebase.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = GlyphGrey,
                    )
                    DotMatrixDivider()
                    PipelineStrip(activeStage = 2)
                    GhostPanel {
                        Text("DETERMINISTIC SAFETY MODEL", style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Every file mutation requires Guardian validation (L0–L4). No silent deletes, no silent overwrites, no arbitrary shell commands. Untrusted document text is quarantined from agent instructions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = GlyphGrey,
                        )
                    }
                }

                1 -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = GlyphWhite)
                    Text(
                        text = "SCOPED FOLDER ACCESS",
                        style = MaterialTheme.typography.headlineLarge,
                        color = GlyphWhite,
                    )
                    Text(
                        text = "Grant access only to folders you choose via Android Storage Access Framework (SAF). You can revoke access anytime.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = GlyphGrey,
                    )
                    GhostPanel(
                        borderColor = if (folderCount > 0) SignalGreen else HairlineBorder
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("AUTHORIZED TREES", style = MaterialTheme.typography.labelMedium, color = GlyphGrey)
                            Text(
                                text = if (folderCount > 0) "$folderCount ACTIVE" else "NONE",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (folderCount > 0) SignalGreen else SignalAmber,
                            )
                        }
                    }
                    GhostActionButton(
                        label = "GRANT FOLDER ACCESS (SAF)",
                        onClick = onPickFolder,
                        primary = folderCount == 0,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_pick_folder"),
                    )
                }

                else -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Outlined.Memory, contentDescription = null, tint = GlyphWhite)
                    Text(
                        text = "LOCAL GGUF ENGINE",
                        style = MaterialTheme.typography.headlineLarge,
                        color = GlyphWhite,
                    )
                    Text(
                        text = "Target runtime: Qwen3-1.7B-Instruct (Q4_K_M .gguf) via llama.cpp ARM64 JNI. If libghost_llama.so is not yet compiled in, all deterministic engines still run 100% locally.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = GlyphGrey,
                    )
                    GhostPanel(borderColor = if (modelState.nativeLibraryLoaded) SignalGreen else SignalAmber) {
                        Text(
                            text = "RUNTIME: ${modelState.status.label}",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (modelState.nativeLibraryLoaded) SignalGreen else SignalAmber,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = modelState.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = GlyphGrey,
                        )
                    }
                    GhostActionButton(
                        label = "SELECT .GGUF MODEL FILE",
                        onClick = onPickModel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_pick_model"),
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (step > 0) {
                    GhostActionButton(
                        label = "BACK",
                        onClick = { step-- },
                        modifier = Modifier.weight(1f),
                    )
                }
                GhostActionButton(
                    label = if (step < 2) "NEXT STEP" else "ENTER SYSTEM",
                    onClick = { if (step < 2) step++ else onComplete() },
                    primary = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(if (step < 2) "onboarding_next" else "onboarding_finish"),
                )
            }
            Text(
                text = "GHOST//WORKER v1.0.0 · OFFLINE-ONLY · ZERO TELEMETRY",
                style = MaterialTheme.typography.labelSmall,
                color = GlyphDim,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}
