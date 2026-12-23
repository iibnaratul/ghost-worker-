package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.data.local.database.CommandMessageEntity
import com.example.domain.model.CuriosityQuestion
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.ModelRuntimeStatus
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
import com.example.ui.theme.SignalAmberDim
import com.example.ui.theme.SignalBadge
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SignalRedDim
import com.example.ui.theme.SurfacePanel

private val QUICK_COMMANDS = listOf(
    "Battery status",
    "Daily brief",
    "Torch on",
    "Torch off",
    "Find all duplicate images.",
    "What do you remember about me?",
    "Organize my Downloads folder.",
    "Summarize every PDF in my Documents folder.",
)

@Composable
fun BrainScreen(
    modelState: ModelRuntimeState,
    commands: List<CommandMessageEntity>,
    onPickModel: () -> Unit,
    onOpenModelSetup: () -> Unit,
    onLoadModel: () -> Unit,
    onUnloadModel: () -> Unit,
    onCancelInference: () -> Unit,
    onSubmitCommand: (String) -> Unit,
    onClearCommands: () -> Unit,
    onOpenApprovals: () -> Unit,
    curiosityQuestion: CuriosityQuestion? = null,
    onSaveCuriosity: (CuriosityQuestion, String) -> Unit = { _, _ -> },
    onSkipCuriosity: (String) -> Unit = {},
    ttsMuted: Boolean = true,
    onToggleTtsMute: () -> Unit = {},
    onPushToTalk: () -> Unit = {},
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(commands.size) {
        if (commands.isNotEmpty()) {
            listState.animateScrollToItem(commands.size)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(OledBlack)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Honest Local GGUF Runtime Panel
            item {
                val border = when (modelState.status) {
                    ModelRuntimeStatus.READY_LOADED -> SignalGreen
                    ModelRuntimeStatus.READY_UNLOADED -> SignalCyan
                    ModelRuntimeStatus.MISSING_NATIVE_LIB -> SignalAmber
                    else -> SignalRed
                }
                GhostPanel(borderColor = border, padding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Memory, contentDescription = null, tint = border, modifier = Modifier.size(18.dp))
                            Text("GHOST//BRAIN · LLAMA.CPP", style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                        }
                        SignalBadge(
                            text = modelState.status.label,
                            color = border,
                            backgroundColor = when (border) {
                                SignalAmber -> SignalAmberDim
                                SignalRed -> SignalRedDim
                                else -> SurfacePanel
                            },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = modelState.statusDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = GlyphGrey,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = modelState.statusDetailBn,
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphDim,
                    )
                    modelState.headerInfo?.takeIf { it.isValid }?.let { h ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "GGUF v${h.version} · ${h.architecture.ifBlank { "arch?" }} · ${h.quantization.ifBlank { "?" }} · ${h.tensorCount} tensors · ${Formatters.bytes(h.fileSizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalCyan,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostActionButton(
                            label = "INSTALL / VERIFY",
                            onClick = onOpenModelSetup,
                            modifier = Modifier.weight(1f).testTag("brain_pick_model"),
                        )
                        when (modelState.status) {
                            ModelRuntimeStatus.READY_LOADED -> GhostActionButton(
                                label = "UNLOAD RAM",
                                onClick = onUnloadModel,
                                destructive = true,
                                modifier = Modifier.weight(1f),
                            )
                            ModelRuntimeStatus.GENERATING -> GhostActionButton(
                                label = "CANCEL",
                                onClick = onCancelInference,
                                destructive = true,
                                modifier = Modifier.weight(1f),
                            )
                            else -> GhostActionButton(
                                label = "LOAD MODEL",
                                onClick = onLoadModel,
                                enabled = modelState.headerInfo?.isValid == true && modelState.nativeLibraryLoaded,
                                primary = modelState.nativeLibraryLoaded && modelState.headerInfo?.isValid == true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Command Header + Clear
            item {
                DotMatrixDivider()
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionHeader(title = "COMMAND PLANNER", modifier = Modifier.weight(1f), meta = "STRUCTURED TOOLS")
                    if (commands.isNotEmpty()) {
                        IconButton(onClick = onClearCommands) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear terminal history", tint = GlyphGrey, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QUICK_COMMANDS.forEach { sample ->
                        GhostChipButton(
                            label = sample.take(24),
                            selected = false,
                            onClick = { onSubmitCommand(sample) },
                        )
                    }
                }
            }

            // Gentle one-at-a-time Curiosity prompt (confirmed before saving to memory)
            curiosityQuestion?.let { q ->
                item {
                    var answer by remember(q.memoryKey) { mutableStateOf("") }
                    GhostPanel(borderColor = SignalCyan, padding = 12.dp) {
                        SectionHeader(title = "CURIOSITY (OPTIONAL)", meta = "CONFIRM TO SAVE")
                        Spacer(Modifier.height(4.dp))
                        Text(q.promptEn, style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                        Text(q.promptBn, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                        if (q.quickOptions.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                q.quickOptions.forEach { opt ->
                                    GhostChipButton(
                                        label = opt,
                                        selected = answer == opt,
                                        onClick = { onSaveCuriosity(q, opt) },
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = answer,
                                onValueChange = { answer = it },
                                placeholder = { Text("Type answer (optional)", style = MaterialTheme.typography.labelSmall, color = GlyphDim) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (q.quickOptions.isEmpty()) {
                                GhostActionButton(
                                    label = "SAVE TO MEMORY",
                                    enabled = answer.isNotBlank(),
                                    primary = true,
                                    onClick = { onSaveCuriosity(q, answer.trim()) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            GhostActionButton(
                                label = "SKIP",
                                onClick = { onSkipCuriosity(q.memoryKey) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            if (commands.isEmpty()) {
                item {
                    GhostPanel {
                        Text(
                            text = "TERMINAL READY. Issue a natural-language task below. The deterministic planner parses your intent into structured tool calls, validates permissions with Guardian, and queues any file mutations into APPROVALS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = GlyphGrey,
                        )
                    }
                }
            } else {
                items(commands, key = { it.id }) { msg ->
                    val isUser = msg.role == "USER"
                    GhostPanel(
                        borderColor = if (isUser) GlyphWhite else HairlineBorder,
                        backgroundColor = if (isUser) SurfacePanel else OledBlack,
                        padding = 12.dp,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (isUser) "USER // PROMPT" else (msg.title ?: msg.role),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isUser) GlyphWhite else SignalCyan,
                                )
                                msg.permissionLevel?.let { lvl ->
                                    SignalBadge(
                                        text = lvl,
                                        color = if (lvl == "L4") SignalRed else if (lvl == "L3" || lvl == "L2") SignalAmber else SignalGreen,
                                        backgroundColor = SurfacePanel,
                                    )
                                }
                            }
                            Text(Formatters.shortTime(msg.timestamp), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                        }
                        Spacer(Modifier.height(6.dp))
                        if (!isUser && (!msg.truthLabel.isNullOrBlank() || !msg.engineLabel.isNullOrBlank())) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                msg.truthLabel?.let { truth ->
                                    val tColor = when (truth) {
                                        "VERIFIED" -> SignalGreen
                                        "MEMORY" -> SignalCyan
                                        "INFERENCE", "GUESS" -> SignalAmber
                                        else -> SignalRed
                                    }
                                    SignalBadge(text = truth, color = tColor, backgroundColor = SurfacePanel)
                                }
                                msg.engineLabel?.let { eng ->
                                    Text(eng, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                                }
                                if (msg.tokenCount > 0) {
                                    Text("${msg.tokenCount}T", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(
                            text = msg.body,
                            style = if (isUser) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                            color = if (isUser) GlyphWhite else GlyphGrey,
                        )
                        msg.sourceCitation?.takeIf { it.isNotBlank() }?.let { src ->
                            Spacer(Modifier.height(4.dp))
                            Text("SOURCE: $src", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                        }
                        msg.toolsUsed?.takeIf { it.isNotBlank() }?.let { tools ->
                            Spacer(Modifier.height(4.dp))
                            Text("TOOLS: $tools", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                        }
                        if (msg.pendingOpsCount > 0) {
                            Spacer(Modifier.height(8.dp))
                            GhostActionButton(
                                label = "REVIEW ${msg.pendingOpsCount} APPROVAL(S) →",
                                onClick = onOpenApprovals,
                                primary = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }

        // Command Input Dock (Text first; optional Push-to-Talk + TTS mute toggle)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfacePanel)
                .border(1.dp, HairlineBorder)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onToggleTtsMute, modifier = Modifier.testTag("brain_tts_mute")) {
                Icon(
                    imageVector = if (ttsMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                    contentDescription = if (ttsMuted) "Unmute Jarvis TTS" else "Mute Jarvis TTS",
                    tint = if (ttsMuted) GlyphDim else SignalCyan,
                )
            }
            IconButton(onClick = onPushToTalk, modifier = Modifier.testTag("brain_ptt_button")) {
                Icon(
                    imageVector = Icons.Outlined.Mic,
                    contentDescription = "Push-to-talk (on-device STT if available)",
                    tint = GlyphGrey,
                )
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("> EN / বাংলা / Banglish command...", style = MaterialTheme.typography.bodySmall, color = GlyphDim) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GlyphWhite,
                    unfocusedBorderColor = HairlineBorder,
                    focusedTextColor = GlyphWhite,
                    unfocusedTextColor = GlyphWhite,
                    cursorColor = SignalRed,
                ),
                modifier = Modifier.weight(1f).testTag("brain_command_input"),
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(if (input.isNotBlank()) GlyphWhite else SurfacePanel, RoundedCornerShape(2.dp))
                    .border(1.dp, if (input.isNotBlank()) GlyphWhite else HairlineBorder, RoundedCornerShape(2.dp)),
                contentAlignment = Alignment.Center,
            ) {
                IconButton(
                    onClick = {
                        if (input.isNotBlank()) {
                            onSubmitCommand(input.trim())
                            input = ""
                        }
                    },
                    enabled = input.isNotBlank(),
                    modifier = Modifier.testTag("brain_send_button"),
                ) {
                    Icon(
                        imageVector = if (modelState.status == ModelRuntimeStatus.GENERATING) Icons.Outlined.Cancel else Icons.Outlined.Send,
                        contentDescription = stringResource(R.string.cd_send_command),
                        tint = if (input.isNotBlank()) OledBlack else GlyphDim,
                    )
                }
            }
        }
    }
}
