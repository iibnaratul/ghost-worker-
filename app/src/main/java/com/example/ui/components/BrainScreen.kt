package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import com.example.core.jarvis.ChatPromptBuilder
import com.example.core.jarvis.ChatRouteType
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
    "hi",
    "ki khobor?",
    "Battery status",
    "Torch on",
    "Daily brief",
    "Find all duplicate images.",
    "What do you remember about me?",
    "Help",
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun BrainScreen(
    modelState: ModelRuntimeState,
    commands: List<CommandMessageEntity>,
    streamingMessage: CommandMessageEntity? = null,
    onPickModel: () -> Unit,
    onOpenModelSetup: () -> Unit,
    onLoadModel: () -> Unit,
    onReloadModel: () -> Unit = onLoadModel,
    onUnloadModel: () -> Unit,
    onCancelInference: () -> Unit,
    onSubmitCommand: (String) -> Unit,
    onClearCommands: () -> Unit,
    onOpenApprovals: () -> Unit,
    onReportWrongRoute: (String, CommandMessageEntity, ChatRouteType) -> Unit = { _, _, _ -> },
    curiosityQuestion: CuriosityQuestion? = null,
    onSaveCuriosity: (CuriosityQuestion, String) -> Unit = { _, _ -> },
    onSkipCuriosity: (String) -> Unit = {},
    ttsMuted: Boolean = true,
    ttsSpeaking: Boolean = false,
    sttListening: Boolean = false,
    sttPartialText: String = "",
    dndWarning: String? = null,
    onToggleTtsMute: () -> Unit = {},
    onStopSpeaking: () -> Unit = {},
    onStopListening: () -> Unit = {},
    onPushToTalk: () -> Unit = {},
    onAuthorizeDownloads: () -> Unit = {},
    onScanDownloads: () -> Unit = {},
    onApproveMovePlan: (String) -> Unit = {},
    onRejectMovePlan: (String) -> Unit = {},
    onUndoMoveBatch: (String) -> Unit = {},
    pendingAction: com.example.core.jarvis.PendingAction? = null,
    onResumePendingAction: () -> Unit = {},
    onOverridePlanLanguage: (String, String) -> Unit = { _, _ -> },
    onApproveLanguagePlan: (String) -> Unit = {},
    onRejectLanguagePlan: (String) -> Unit = {},
) {
    var input by remember { mutableStateOf("") }
    var wrongRouteTarget by remember { mutableStateOf<Pair<String, CommandMessageEntity>?>(null) }
    var showMicRationale by remember { mutableStateOf(false) }
    var micAskedOnce by remember { mutableStateOf(false) }
    var actedPlanIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val listState = rememberLazyListState()

    val isGenerating = modelState.status == ModelRuntimeStatus.GENERATING || streamingMessage != null
    val ctxUsedTokens by remember(commands) {
        derivedStateOf {
            commands
                .filter { it.role == "USER" || it.role == "CHAT" || it.role == "MEMORY" }
                .takeLast(ChatPromptBuilder.MAX_HISTORY_MESSAGES)
                .sumOf { ChatPromptBuilder.estimateTokens(it.body.take(240)) } +
                ChatPromptBuilder.estimateTokens(ChatPromptBuilder.BASE_SYSTEM_PROMPT)
        }
    }

    LaunchedEffect(commands.size, streamingMessage?.body?.length) {
        val totalItems = commands.size + if (streamingMessage != null) 1 else 0
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems + 2)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(OledBlack)) {
        // Persistent PendingAction chip banner (survives restarts & model unloads)
        if (pendingAction != null && pendingAction.isOpen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfacePanel)
                    .border(1.dp, SignalAmber)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "PENDING: ${pendingAction.label} [${pendingAction.state.name}]",
                    style = MaterialTheme.typography.labelSmall,
                    color = SignalAmber,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.size(8.dp))
                GhostChipButton(
                    label = if (pendingAction.parked) "RESUME" else "STATUS",
                    selected = true,
                    onClick = {
                        if (pendingAction.parked) onResumePendingAction()
                        else onSubmitCommand("status")
                    },
                )
            }
        }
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
                    ModelRuntimeStatus.GENERATING -> SignalCyan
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
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val cfgLabel = "CFG: ${modelState.diagConfig.flashAttnMode.label} · ${modelState.diagConfig.batchSize}/${modelState.diagConfig.ubatchSize} · t${modelState.diagConfig.threads} · c${modelState.contextLength}"
                        SignalBadge(text = cfgLabel, color = SignalCyan, backgroundColor = SurfacePanel)
                        val warmText = when (modelState.status) {
                            ModelRuntimeStatus.READY_LOADED -> "WARM"
                            ModelRuntimeStatus.LOADING -> "LOADING"
                            ModelRuntimeStatus.GENERATING -> "BUSY"
                            else -> "COLD"
                        }
                        val warmColor = when (modelState.status) {
                            ModelRuntimeStatus.READY_LOADED -> SignalGreen
                            ModelRuntimeStatus.LOADING, ModelRuntimeStatus.GENERATING -> SignalCyan
                            else -> SignalAmber
                        }
                        SignalBadge(text = warmText, color = warmColor, backgroundColor = SurfacePanel)
                    }
                    modelState.headerInfo?.takeIf { it.isValid }?.let { h ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "GGUF v${h.version} · ${h.architecture.ifBlank { "arch?" }} · ${h.quantization.ifBlank { "?" }} · ${Formatters.bytes(h.fileSizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = GlyphDim,
                        )
                    }
                    if (modelState.lastComputeError.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "LAST ENGINE ERROR: ${modelState.lastComputeError.take(140)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalRed,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostActionButton(
                            label = "INSTALL / VERIFY",
                            onClick = onOpenModelSetup,
                            modifier = Modifier.weight(1f).testTag("brain_pick_model"),
                        )
                        when {
                            modelState.status == ModelRuntimeStatus.GENERATING -> GhostActionButton(
                                label = "CANCEL",
                                onClick = onCancelInference,
                                destructive = true,
                                modifier = Modifier.weight(1f).testTag("brain_cancel_model"),
                            )
                            modelState.status == ModelRuntimeStatus.READY_LOADED && modelState.lastComputeError.isNotBlank() -> GhostActionButton(
                                label = "RELOAD",
                                onClick = onReloadModel,
                                primary = true,
                                modifier = Modifier.weight(1f).testTag("brain_reload_model"),
                            )
                            modelState.status == ModelRuntimeStatus.READY_LOADED -> GhostActionButton(
                                label = "UNLOAD RAM",
                                onClick = onUnloadModel,
                                destructive = true,
                                modifier = Modifier.weight(1f),
                            )
                            else -> GhostActionButton(
                                label = "LOAD MODEL",
                                onClick = onLoadModel,
                                enabled = modelState.headerInfo?.isValid == true && modelState.nativeLibraryLoaded,
                                primary = modelState.nativeLibraryLoaded && modelState.headerInfo?.isValid == true,
                                modifier = Modifier.weight(1f).testTag("brain_load_model"),
                            )
                        }
                    }
                }
            }

            // Chat & Command Header + Context Token Budget + New Chat
            item {
                DotMatrixDivider()
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionHeader(
                        title = "CHAT & COMMANDS",
                        modifier = Modifier.weight(1f),
                        meta = "CTX ~$ctxUsedTokens/${modelState.contextLength}T",
                    )
                    if (commands.isNotEmpty()) {
                        GhostChipButton(
                            label = "NEW CHAT",
                            selected = false,
                            onClick = onClearCommands,
                            modifier = Modifier.testTag("brain_new_chat"),
                        )
                        IconButton(onClick = onClearCommands, modifier = Modifier.testTag("brain_clear_history")) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear chat history", tint = GlyphGrey, modifier = Modifier.size(18.dp))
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

            if (commands.isEmpty() && streamingMessage == null) {
                item {
                    GhostPanel {
                        Text(
                            text = "READY. Say \"hi\", \"ki khobor?\", or ask anything in EN / বাংলা / Banglish for streaming local chat. Explicit commands (torch, battery, reminders, duplicates) execute instantly without the LLM. Long-press any reply to report a wrong route.",
                            style = MaterialTheme.typography.bodySmall,
                            color = GlyphGrey,
                        )
                    }
                }
            } else {
                itemsIndexed(commands, key = { _, m -> m.id }) { idx, msg ->
                    val isUser = msg.role == "USER"
                    val routeChip = when (msg.role) {
                        "PLANNER" -> "DETERMINISTIC"
                        else -> msg.role
                    }
                    val routeColor = when (routeChip) {
                        "CHAT" -> SignalCyan
                        "MEMORY" -> SignalGreen
                        "CAPABILITY" -> SignalGreen
                        "ACTION_PLAN" -> SignalAmber
                        "RECEIPT" -> SignalGreen
                        "CLARIFY" -> SignalAmber
                        "HELP" -> GlyphGrey
                        else -> GlyphWhite
                    }
                    val prevUserPrompt = if (!isUser) {
                        commands.take(idx).lastOrNull { it.role == "USER" }?.body.orEmpty()
                    } else ""
                    val hasMemoryUsed = msg.sourceCitation?.contains("memory used:") == true
                    val hasContextTrimmed = msg.sourceCitation?.contains("context trimmed") == true

                    val cardModifier = if (!isUser) {
                        Modifier.combinedClickable(
                            onClick = {},
                            onLongClick = { wrongRouteTarget = prevUserPrompt to msg },
                        ).testTag("brain_reply_${msg.id}")
                    } else {
                        Modifier
                    }

                    Box(modifier = cardModifier) {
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
                                        text = if (isUser) "USER" else (msg.title ?: routeChip),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isUser) GlyphWhite else routeColor,
                                    )
                                    if (!isUser) {
                                        SignalBadge(text = routeChip, color = routeColor, backgroundColor = SurfacePanel)
                                    }
                                    msg.permissionLevel?.takeIf { !isUser && it != "L0" }?.let { lvl ->
                                        SignalBadge(
                                            text = lvl,
                                            color = if (lvl == "L4") SignalRed else SignalAmber,
                                            backgroundColor = SurfacePanel,
                                        )
                                    }
                                }
                                Text(Formatters.shortTime(msg.timestamp), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            Spacer(Modifier.height(6.dp))
                            if (!isUser && (!msg.truthLabel.isNullOrBlank() || !msg.engineLabel.isNullOrBlank())) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                    if (hasMemoryUsed) {
                                        SignalBadge(text = "MEMORY USED", color = SignalCyan, backgroundColor = SurfacePanel)
                                    }
                                    if (hasContextTrimmed) {
                                        SignalBadge(text = "CONTEXT TRIMMED", color = SignalAmber, backgroundColor = SurfacePanel)
                                    }
                                    msg.engineLabel?.let { eng ->
                                        Text(eng, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                                    }
                                    if (msg.tokenCount > 0) {
                                        Text("~${msg.tokenCount}T", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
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
                            msg.toolsUsed?.takeIf { it.isNotBlank() && it != "chat_stream" && it != "model_not_loaded" }?.let { tools ->
                                Spacer(Modifier.height(4.dp))
                                Text("TOOLS: $tools", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            if (!isUser && msg.toolsUsed == "model_not_loaded") {
                                Spacer(Modifier.height(8.dp))
                                val canDirectLoad = modelState.headerInfo?.isValid == true && modelState.nativeLibraryLoaded
                                GhostActionButton(
                                    label = if (canDirectLoad) "LOAD MODEL NOW" else "INSTALL / SETUP MODEL",
                                    onClick = if (canDirectLoad) onLoadModel else onOpenModelSetup,
                                    primary = true,
                                    modifier = Modifier.fillMaxWidth().testTag("brain_chat_load_cta"),
                                )
                            }
                            if (!isUser && msg.toolsUsed == "action_auth_downloads") {
                                Spacer(Modifier.height(8.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GhostActionButton(
                                        label = "AUTHORIZE DOWNLOADS",
                                        onClick = onAuthorizeDownloads,
                                        primary = true,
                                        modifier = Modifier.weight(1f).testTag("action_auth_downloads_btn"),
                                    )
                                    GhostActionButton(
                                        label = "SCAN NOW",
                                        onClick = onScanDownloads,
                                        modifier = Modifier.weight(1f).testTag("action_scan_after_auth_btn"),
                                    )
                                }
                            }
                            if (!isUser && msg.toolsUsed == "action_scan_downloads") {
                                Spacer(Modifier.height(8.dp))
                                GhostActionButton(
                                    label = "SCAN DOWNLOADS NOW",
                                    onClick = onScanDownloads,
                                    primary = true,
                                    modifier = Modifier.fillMaxWidth().testTag("action_scan_downloads_btn"),
                                )
                            }
                            val langPlanId = msg.toolsUsed?.takeIf { it.startsWith("plan_lang_move:") }?.removePrefix("plan_lang_move:")
                            if (!isUser && !langPlanId.isNullOrBlank() && pendingAction != null && pendingAction.id == langPlanId && pendingAction.planItems.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text("TAP ANY SONG TO CHANGE CATEGORY BEFORE APPROVAL:", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                                Spacer(Modifier.height(4.dp))
                                val cats = pendingAction.categories
                                pendingAction.planItems.take(8).forEach { item ->
                                    val confColor = when (item.confidence) {
                                        "HIGH", "OWNER" -> SignalGreen
                                        "MEDIUM" -> SignalAmber
                                        else -> SignalRed
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${item.fileName.take(28)} (${item.confidence})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = GlyphGrey,
                                            modifier = Modifier.weight(1f),
                                        )
                                        GhostChipButton(
                                            label = item.category,
                                            selected = true,
                                            accentColor = confColor,
                                            onClick = {
                                                val idxCur = cats.indexOf(item.category).coerceAtLeast(0)
                                                val nextCat = cats[(idxCur + 1) % cats.size]
                                                onOverridePlanLanguage(item.documentUri, nextCat)
                                            },
                                        )
                                    }
                                }
                                if (pendingAction.planItems.size > 8) {
                                    Text("…and ${pendingAction.planItems.size - 8} more song(s)", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                                }
                                Spacer(Modifier.height(8.dp))
                                val handled = pendingAction.state !in setOf(
                                    com.example.core.jarvis.PendingActionState.PLAN_READY,
                                    com.example.core.jarvis.PendingActionState.AWAITING_APPROVAL,
                                )
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GhostActionButton(
                                        label = if (handled) pendingAction.state.name else "APPROVE & MOVE (${pendingAction.planItems.size})",
                                        enabled = !handled,
                                        primary = true,
                                        onClick = { onApproveLanguagePlan(langPlanId) },
                                        modifier = Modifier.weight(1f).testTag("action_approve_lang_btn"),
                                    )
                                    GhostActionButton(
                                        label = "REJECT",
                                        enabled = !handled,
                                        destructive = true,
                                        onClick = { onRejectLanguagePlan(langPlanId) },
                                        modifier = Modifier.weight(1f).testTag("action_reject_lang_btn"),
                                    )
                                }
                            }
                            val movePlanCsv = msg.toolsUsed?.takeIf { it.startsWith("plan_move:") }?.removePrefix("plan_move:")
                            if (!isUser && !movePlanCsv.isNullOrBlank()) {
                                Spacer(Modifier.height(8.dp))
                                val alreadyHandled = msg.id in actedPlanIds
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GhostActionButton(
                                        label = if (alreadyHandled) "SUBMITTED" else "APPROVE & MOVE",
                                        enabled = !alreadyHandled,
                                        primary = true,
                                        onClick = {
                                            actedPlanIds = actedPlanIds + msg.id
                                            onApproveMovePlan(movePlanCsv)
                                        },
                                        modifier = Modifier.weight(1f).testTag("action_approve_move_btn"),
                                    )
                                    GhostActionButton(
                                        label = "REJECT",
                                        enabled = !alreadyHandled,
                                        destructive = true,
                                        onClick = {
                                            actedPlanIds = actedPlanIds + msg.id
                                            onRejectMovePlan(movePlanCsv)
                                        },
                                        modifier = Modifier.weight(1f).testTag("action_reject_move_btn"),
                                    )
                                }
                            }
                            val undoCsv = msg.toolsUsed?.takeIf { it.startsWith("receipt_undo:") }?.removePrefix("receipt_undo:")
                            if (!isUser && !undoCsv.isNullOrBlank()) {
                                Spacer(Modifier.height(8.dp))
                                val undone = msg.id in actedPlanIds
                                GhostActionButton(
                                    label = if (undone) "UNDO REQUESTED" else "UNDO MOVE (SAF)",
                                    enabled = !undone,
                                    onClick = {
                                        actedPlanIds = actedPlanIds + msg.id
                                        onUndoMoveBatch(undoCsv)
                                    },
                                    modifier = Modifier.fillMaxWidth().testTag("action_undo_move_btn"),
                                )
                            }
                            if (msg.pendingOpsCount > 0 && movePlanCsv.isNullOrBlank()) {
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

            // Live token-by-token streaming assistant bubble
            streamingMessage?.let { live ->
                item(key = "streaming_live_bubble") {
                    GhostPanel(borderColor = SignalCyan, backgroundColor = OledBlack, padding = 12.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("JARVIS // CHAT", style = MaterialTheme.typography.labelLarge, color = SignalCyan)
                                SignalBadge(text = "CHAT", color = SignalCyan, backgroundColor = SurfacePanel)
                                SignalBadge(text = "INFERENCE", color = SignalAmber, backgroundColor = SurfacePanel)
                            }
                            Text("${modelState.genTokenCount}T", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (live.body.isNotBlank()) "${live.body}▍" else "Thinking (${modelState.genPhase})...",
                            style = MaterialTheme.typography.bodySmall,
                            color = GlyphWhite,
                            modifier = Modifier.testTag("brain_streaming_body"),
                        )
                        live.sourceCitation?.takeIf { it.isNotBlank() }?.let { src ->
                            Spacer(Modifier.height(4.dp))
                            Text("SOURCE: $src · CTX ~${live.tokenCount}T", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                        }
                        Spacer(Modifier.height(8.dp))
                        GhostActionButton(
                            label = "CANCEL STREAM",
                            onClick = onCancelInference,
                            destructive = true,
                            modifier = Modifier.fillMaxWidth().testTag("brain_stream_cancel"),
                        )
                    }
                }
            }
        }

        // Live voice / DND / STT status bars
        if (!ttsMuted && !dndWarning.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfacePanel)
                    .border(1.dp, SignalAmber)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("AUDIO NOTE: $dndWarning", style = MaterialTheme.typography.labelSmall, color = SignalAmber)
            }
        }
        if (ttsSpeaking) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfacePanel)
                    .border(1.dp, SignalCyan)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("SPEAKING...", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                GhostChipButton(
                    label = "STOP SPEAKING",
                    selected = true,
                    onClick = onStopSpeaking,
                )
            }
        }
        if (sttListening) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfacePanel)
                    .border(1.dp, SignalRed)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (sttPartialText.isNotBlank()) "LISTENING: $sttPartialText" else "LISTENING (ON-DEVICE STT)...",
                    style = MaterialTheme.typography.labelSmall,
                    color = GlyphWhite,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.size(8.dp))
                GhostChipButton(
                    label = "STOP MIC",
                    selected = true,
                    onClick = onStopListening,
                )
            }
        }

        // Command / Chat Input Dock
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
                    contentDescription = if (ttsMuted) "Turn voice ON" else "Turn voice OFF",
                    tint = if (ttsMuted) GlyphDim else SignalCyan,
                )
            }
            IconButton(
                onClick = {
                    if (sttListening) {
                        onStopListening()
                    } else if (!micAskedOnce) {
                        showMicRationale = true
                    } else {
                        onPushToTalk()
                    }
                },
                modifier = Modifier.testTag("brain_ptt_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Mic,
                    contentDescription = if (sttListening) "Stop listening" else "Push-to-talk (on-device STT)",
                    tint = if (sttListening) SignalRed else GlyphGrey,
                )
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("> EN / বাংলা / Banglish chat or cmd...", style = MaterialTheme.typography.bodySmall, color = GlyphDim) },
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
            val actionEnabled = input.isNotBlank() || isGenerating
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        when {
                            isGenerating -> SignalRed
                            input.isNotBlank() -> GlyphWhite
                            else -> SurfacePanel
                        },
                        RoundedCornerShape(2.dp),
                    )
                    .border(
                        1.dp,
                        when {
                            isGenerating -> SignalRed
                            input.isNotBlank() -> GlyphWhite
                            else -> HairlineBorder
                        },
                        RoundedCornerShape(2.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                IconButton(
                    onClick = {
                        if (isGenerating) {
                            onCancelInference()
                        } else if (input.isNotBlank()) {
                            onSubmitCommand(input.trim())
                            input = ""
                        }
                    },
                    enabled = actionEnabled,
                    modifier = Modifier.testTag("brain_send_button"),
                ) {
                    Icon(
                        imageVector = if (isGenerating) Icons.Outlined.Cancel else Icons.Outlined.Send,
                        contentDescription = if (isGenerating) "Cancel generation" else stringResource(R.string.cd_send_command),
                        tint = if (actionEnabled) OledBlack else GlyphDim,
                    )
                }
            }
        }
    }

    // Long-press "Wrong route" correction dialog
    wrongRouteTarget?.let { (userPrompt, targetMsg) ->
        AlertDialog(
            onDismissRequest = { wrongRouteTarget = null },
            containerColor = SurfacePanel,
            title = {
                Text("WRONG ROUTE?", style = MaterialTheme.typography.titleSmall, color = GlyphWhite)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Prompt: \"${userPrompt.ifBlank { "(unknown)" }.take(80)}\"\nRouted as: ${if (targetMsg.role == "PLANNER") "DETERMINISTIC" else targetMsg.role}",
                        style = MaterialTheme.typography.bodySmall,
                        color = GlyphGrey,
                    )
                    Text(
                        text = "Pick the route it should have taken. Saved as a Lesson so Reflection can propose an approval-gated router fix.",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphDim,
                    )
                    listOf(
                        ChatRouteType.CHAT,
                        ChatRouteType.DETERMINISTIC,
                        ChatRouteType.MEMORY,
                        ChatRouteType.CLARIFY,
                    ).forEach { expected ->
                        GhostActionButton(
                            label = "SHOULD BE ${expected.label}",
                            onClick = {
                                onReportWrongRoute(userPrompt, targetMsg, expected)
                                wrongRouteTarget = null
                            },
                            modifier = Modifier.fillMaxWidth().testTag("wrong_route_${expected.label.lowercase()}"),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { wrongRouteTarget = null }) {
                    Text("CANCEL", color = GlyphGrey)
                }
            },
        )
    }

    if (showMicRationale) {
        AlertDialog(
            onDismissRequest = { showMicRationale = false },
            containerColor = SurfacePanel,
            title = {
                Text("PUSH-TO-TALK MICROPHONE", style = MaterialTheme.typography.titleSmall, color = GlyphWhite)
            },
            text = {
                Text(
                    "GHOST//WORKER uses your microphone ONLY while you tap Push-to-Talk. It requests Android's on-device speech recognizer and has zero INTERNET permission — no audio ever leaves your phone. There is no always-listening wake word.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GlyphGrey,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    micAskedOnce = true
                    showMicRationale = false
                    onPushToTalk()
                }) {
                    Text("CONTINUE", color = SignalCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showMicRationale = false }) {
                    Text("CANCEL", color = GlyphGrey)
                }
            },
        )
    }
}
