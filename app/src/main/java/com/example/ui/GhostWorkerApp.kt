package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.storage.AllFilesAccessHelper
import com.example.ui.components.ActivityScreen
import com.example.ui.components.BrainScreen
import com.example.ui.components.DocumentViewerSheet
import com.example.ui.components.FilesScreen
import com.example.ui.components.HealthScreen
import com.example.ui.components.HomeScreen
import com.example.ui.components.MemoryScreen
import com.example.ui.components.ModelSetupScreen
import com.example.ui.components.OnboardingScreen
import com.example.ui.components.SelfReportScreen
import com.example.ui.components.SettingsScreen
import com.example.ui.components.SkillsScreen
import com.example.ui.components.TerminalScreen
import com.example.ui.components.WorkflowsScreen
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.OledBlack
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalRed
import com.example.ui.theme.StatusGlyph
import com.example.ui.theme.SurfacePanel
import com.example.ui.theme.SurfaceVoid
import kotlinx.coroutines.flow.collectLatest

@Composable
fun GhostWorkerApp(viewModel: GhostViewModel) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val userPrefs by viewModel.userPrefs.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val files by viewModel.files.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val operations by viewModel.operations.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val executedCount by viewModel.executedCount.collectAsStateWithLifecycle()
    val workflows by viewModel.workflows.collectAsStateWithLifecycle()
    val workflowRuns by viewModel.workflowRuns.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val commands by viewModel.commands.collectAsStateWithLifecycle()
    val streamingChatMessage by viewModel.streamingChatMessage.collectAsStateWithLifecycle()
    val modelState by viewModel.modelState.collectAsStateWithLifecycle()
    val pipelineStage by viewModel.pipelineStage.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val activeScanMessage by viewModel.activeScanMessage.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val allFilesAccessGranted by viewModel.allFilesAccessGranted.collectAsStateWithLifecycle()
    val nativeDirListing by viewModel.nativeDirListing.collectAsStateWithLifecycle()
    val nativeSortOrder by viewModel.nativeSortOrder.collectAsStateWithLifecycle()
    val duplicates by viewModel.duplicates.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val activeDocument by viewModel.activeDocument.collectAsStateWithLifecycle()
    val docAnswer by viewModel.docAnswer.collectAsStateWithLifecycle()
    val showModelSetup by viewModel.showModelSetup.collectAsStateWithLifecycle()
    val isBusyDoc by viewModel.isBusyDoc.collectAsStateWithLifecycle()
    val jarvisOverlay by viewModel.jarvisOverlay.collectAsStateWithLifecycle()
    val dailyBrief by viewModel.dailyBrief.collectAsStateWithLifecycle()
    val healthSnapshot by viewModel.healthSnapshot.collectAsStateWithLifecycle()
    val jarvisMemories by viewModel.jarvisMemories.collectAsStateWithLifecycle()
    val skills by viewModel.skills.collectAsStateWithLifecycle()
    val skillProposals by viewModel.skillProposals.collectAsStateWithLifecycle()
    val selfReports by viewModel.selfReports.collectAsStateWithLifecycle()
    val terminalLogs by viewModel.terminalLogs.collectAsStateWithLifecycle()
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()
    val sandboxEntries by viewModel.sandboxEntries.collectAsStateWithLifecycle()
    val sandboxCwd by viewModel.sandboxCwd.collectAsStateWithLifecycle()
    val curiosityQuestion by viewModel.curiosityQuestion.collectAsStateWithLifecycle()
    val ttsSpeaking by viewModel.ttsSpeaking.collectAsStateWithLifecycle()
    val sttListening by viewModel.sttListening.collectAsStateWithLifecycle()
    val sttPartialText by viewModel.sttPartialText.collectAsStateWithLifecycle()
    val availableVoices by viewModel.availableVoices.collectAsStateWithLifecycle()
    val dndWarning by viewModel.dndWarning.collectAsStateWithLifecycle()
    val prefillBenchmarks by viewModel.prefillBenchmarks.collectAsStateWithLifecycle()
    val pendingAction by viewModel.pendingAction.collectAsStateWithLifecycle()
    val overlappingRoots by viewModel.overlappingRoots.collectAsStateWithLifecycle()
    val uniqueFiles by viewModel.uniqueFiles.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshAllFilesAccess()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openAllFilesSettings: () -> Unit = {
        runCatching {
            context.startActivity(AllFilesAccessHelper.buildSettingsIntent(context))
        }.onFailure {
            runCatching { context.startActivity(AllFilesAccessHelper.buildFallbackSettingsIntent()) }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.toast.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.onFolderPicked(uri)
    }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.onModelPicked(uri)
    }

    val exportBackupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) viewModel.exportBackup(uri)
    }

    val importBackupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importBackup(uri)
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.triggerPushToTalk()
    }

    LaunchedEffect(userPrefs.onboardingCompleted) {
        if (userPrefs.onboardingCompleted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    // Back from secondary tabs returns to HOME cleanly
    if (selectedTab != GhostTab.HOME && activeDocument == null && userPrefs.onboardingCompleted) {
        BackHandler { viewModel.selectTab(GhostTab.HOME) }
    }

    if (!userPrefs.onboardingCompleted) {
        OnboardingScreen(
            folderCount = folders.size,
            modelState = modelState,
            onPickFolder = { folderPicker.launch(null) },
            onPickModel = { modelPicker.launch(arrayOf("*/*")) },
            onComplete = { viewModel.completeOnboarding() },
        )
        return
    }

    if (showModelSetup) {
        val smokeOutput by viewModel.smokeTestOutput.collectAsStateWithLifecycle()
        val smokeLabel by viewModel.smokeTestLabel.collectAsStateWithLifecycle()
        val smokeRunning by viewModel.smokeTestRunning.collectAsStateWithLifecycle()
        ModelSetupScreen(
            modelState = modelState,
            hardware = hardware,
            smokeTestLabel = smokeLabel,
            smokeTestOutput = smokeOutput,
            smokeTestRunning = smokeRunning,
            prefillBenchmarks = prefillBenchmarks,
            onPickModel = { modelPicker.launch(arrayOf("*/*")) },
            onCopyInternal = { viewModel.copyModelToInternal() },
            onLoadModel = { viewModel.loadModel() },
            onUnloadModel = { viewModel.unloadModel() },
            onUpdateDiagConfig = { viewModel.updateDiagnosticConfig(it) },
            onReloadWithConfig = { viewModel.reloadModelWithConfig(it) },
            onRunDecode1Test = { viewModel.runDecode1Test() },
            onRunRawTest = { viewModel.runRawCompletionTest() },
            onRunSmokeTest = { viewModel.runModelSmokeTest() },
            onRunBanglaTest = { viewModel.runBanglaTest() },
            onRunLongCancelTest = { viewModel.runLongCancelTest() },
            onRunWatchdogTest = { viewModel.runWatchdogOversizedTest() },
            onCancelInference = { viewModel.cancelInference() },
            onClose = { viewModel.closeModelSetup() },
        )
        return
    }

    if (activeDocument != null) {
        DocumentViewerSheet(
            document = activeDocument!!,
            answer = docAnswer,
            isBusy = isBusyDoc,
            onAskQuestion = { viewModel.askQuestionOnActiveDoc(it) },
            onClose = { viewModel.closeDocumentViewer() },
        )
        return
    }

    when (jarvisOverlay) {
        JarvisOverlay.SKILLS -> {
            SkillsScreen(
                skills = skills,
                proposals = skillProposals,
                onTestSkill = { viewModel.testSkill(it) },
                onProposeEdit = { s, note -> viewModel.proposeSkillEdit(s, note) },
                onRollbackSkill = { viewModel.rollbackSkill(it) },
                onApproveProposal = { viewModel.approveSkillProposal(it) },
                onRejectProposal = { viewModel.rejectSkillProposal(it) },
                onClose = { viewModel.closeJarvisOverlay() },
            )
            return
        }
        JarvisOverlay.TERMINAL -> {
            TerminalScreen(
                sandboxEntries = sandboxEntries,
                currentCwd = sandboxCwd,
                logs = terminalLogs,
                onBrowseDir = { viewModel.browseSandboxDir(it) },
                onRunCommand = { viewModel.runTerminalCommand(it) },
                onClearLogs = { viewModel.clearTerminalLogs() },
                onOpenApprovals = {
                    viewModel.closeJarvisOverlay()
                    viewModel.selectTab(GhostTab.ACTIVITY)
                },
                onClose = { viewModel.closeJarvisOverlay() },
            )
            return
        }
        JarvisOverlay.SELF_REPORT -> {
            SelfReportScreen(
                reports = selfReports,
                reflectionScheduled = userPrefs.reflectionEnabled,
                onToggleSchedule = { viewModel.setReflectionSchedule(it) },
                onRunNow = { viewModel.runReflectionNow() },
                onOpenSkills = { viewModel.openJarvisOverlay(JarvisOverlay.SKILLS) },
                onClose = { viewModel.closeJarvisOverlay() },
            )
            return
        }
        JarvisOverlay.HEALTH -> {
            HealthScreen(
                snapshot = healthSnapshot,
                voiceStatus = viewModel.getVoiceStatus(),
                onRefresh = { viewModel.refreshHealthSnapshot() },
                onClearScratch = { viewModel.clearScratchCache() },
                onExportBackup = { exportBackupPicker.launch("ghostworker_backup.json") },
                onOpenModelSetup = {
                    viewModel.closeJarvisOverlay()
                    viewModel.openModelSetup()
                },
                onClose = { viewModel.closeJarvisOverlay() },
            )
            return
        }
        JarvisOverlay.NONE -> Unit
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(OledBlack)) {
        val isWide = maxWidth >= 720.dp

        Scaffold(
            containerColor = OledBlack,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        containerColor = SurfacePanel,
                        contentColor = GlyphWhite,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(2.dp),
                        modifier = Modifier.padding(12.dp).border(1.dp, HairlineBorder),
                    ) {
                        Text(data.visuals.message, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            bottomBar = {
                if (!isWide) {
                    GhostBottomNav(
                        selectedTab = selectedTab,
                        pendingCount = pendingCount,
                        onSelect = { viewModel.selectTab(it) },
                    )
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isWide) {
                    GhostNavRail(
                        selectedTab = selectedTab,
                        pendingCount = pendingCount,
                        onSelect = { viewModel.selectTab(it) },
                    )
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    // Compact Top Status Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(OledBlack)
                            .border(width = 1.dp, color = HairlineBorder)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusGlyph(
                                color = if (isScanning) SignalRed else GlyphWhite,
                                pulsing = isScanning,
                                size = 7.dp,
                            )
                            Text(
                                text = "GHOST//${selectedTab.label}",
                                style = MaterialTheme.typography.headlineSmall,
                                color = GlyphWhite,
                            )
                        }
                        Text(
                            text = if (pendingCount > 0) "$pendingCount PENDING" else "LOCAL · OFFLINE",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (pendingCount > 0) SignalAmber else GlyphDim,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Crossfade(
                            targetState = selectedTab,
                            label = "ghost_tab_switch",
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = if (isWide) 900.dp else 640.dp),
                        ) { tab ->
                            when (tab) {
                                GhostTab.HOME -> HomeScreen(
                                    pipelineStage = pipelineStage,
                                    isScanning = isScanning,
                                    activeScanMessage = activeScanMessage,
                                    allFilesAccessGranted = allFilesAccessGranted,
                                    modelState = modelState,
                                    userPrefs = userPrefs,
                                    folders = folders,
                                    fileCount = uniqueFiles.size,
                                    extractedCount = documents.size,
                                    pendingCount = pendingCount,
                                    executedCount = executedCount,
                                    duplicateCount = duplicates.size,
                                    indexedBytes = uniqueFiles.sumOf { it.sizeBytes },
                                    hardware = hardware,
                                    recentLogs = logs,
                                    onScanAll = { viewModel.scanAllFolders() },
                                    onPickFolder = { folderPicker.launch(null) },
                                    onNavigate = { viewModel.selectTab(it) },
                                    onQuickCommand = { viewModel.submitCommand(it) },
                                    dailyBrief = dailyBrief,
                                    onOpenSkills = { viewModel.openJarvisOverlay(JarvisOverlay.SKILLS) },
                                    onOpenTerminal = { viewModel.openJarvisOverlay(JarvisOverlay.TERMINAL) },
                                    onOpenSelfReport = { viewModel.openJarvisOverlay(JarvisOverlay.SELF_REPORT) },
                                    onOpenHealth = { viewModel.openJarvisOverlay(JarvisOverlay.HEALTH) },
                                )

                                GhostTab.FILES -> FilesScreen(
                                    folders = folders,
                                    files = uniqueFiles,
                                    duplicates = duplicates,
                                    isScanning = isScanning,
                                    scanProgress = scanProgress,
                                    allFilesAccessGranted = allFilesAccessGranted,
                                    nativeDirListing = nativeDirListing,
                                    nativeSortOrder = nativeSortOrder,
                                    onRequestAllFilesAccess = openAllFilesSettings,
                                    onPickFolder = { folderPicker.launch(null) },
                                    onRevokeFolder = { viewModel.revokeFolder(it) },
                                    onScanAll = { viewModel.scanAllFolders() },
                                    onCancelScan = { viewModel.cancelScan() },
                                    onBrowseNativeDir = { viewModel.browseNativeDir(it) },
                                    onNavigateUpNative = { viewModel.navigateUpNative() },
                                    onSetNativeSort = { viewModel.setNativeSortOrder(it) },
                                    onExtractNative = { viewModel.inspectAndExtractNativeEntry(it) },
                                    onProposeRenameNative = { e, name -> viewModel.proposeRenameNative(e, name) },
                                    onProposeDeleteNative = { viewModel.proposeDeleteNative(it) },
                                    onExtractFile = { viewModel.inspectAndExtractFile(it) },
                                    onProposeRename = { f, name -> viewModel.proposeRename(f, name) },
                                    onProposeDelete = { viewModel.proposeDelete(it) },
                                    onGenerateReport = {
                                        viewModel.submitCommand("Create a report of my largest files.")
                                        viewModel.selectTab(GhostTab.BRAIN)
                                    },
                                    overlappingRoots = overlappingRoots,
                                    rawIndexCount = files.size,
                                    getPermissionLabel = { viewModel.getFolderPermissionLabel(it) },
                                    onKeepDeepestRoot = { viewModel.keepDeepestRootOnly(it) },
                                )

                                GhostTab.BRAIN -> BrainScreen(
                                    modelState = modelState,
                                    commands = commands,
                                    streamingMessage = streamingChatMessage,
                                    onPickModel = { modelPicker.launch(arrayOf("*/*")) },
                                    onOpenModelSetup = { viewModel.openModelSetup() },
                                    onLoadModel = { viewModel.loadModel() },
                                    onReloadModel = { viewModel.reloadModelWithConfig(modelState.diagConfig) },
                                    onUnloadModel = { viewModel.unloadModel() },
                                    onCancelInference = { viewModel.cancelInference() },
                                    onSubmitCommand = { viewModel.submitCommand(it) },
                                    onClearCommands = { viewModel.clearCommands() },
                                    onOpenApprovals = { viewModel.selectTab(GhostTab.ACTIVITY) },
                                    onReportWrongRoute = { prompt, msg, expected -> viewModel.reportWrongRoute(prompt, msg, expected) },
                                    curiosityQuestion = curiosityQuestion,
                                    onSaveCuriosity = { q, ans -> viewModel.saveCuriosityAnswer(q, ans) },
                                    onSkipCuriosity = { viewModel.skipCuriosityQuestion(it) },
                                    ttsMuted = userPrefs.ttsMuted,
                                    ttsSpeaking = ttsSpeaking,
                                    sttListening = sttListening,
                                    sttPartialText = sttPartialText,
                                    dndWarning = dndWarning,
                                    onToggleTtsMute = { viewModel.toggleTtsMute() },
                                    onStopSpeaking = { viewModel.stopSpeaking() },
                                    onStopListening = { viewModel.stopListening() },
                                    onPushToTalk = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    onAuthorizeDownloads = { folderPicker.launch(null) },
                                    onScanDownloads = { viewModel.scanAllFolders() },
                                    onApproveMovePlan = { viewModel.approveMovePlanBatch(it) },
                                    onRejectMovePlan = { viewModel.rejectMovePlanBatch(it) },
                                    onUndoMoveBatch = { viewModel.undoMoveBatch(it) },
                                    pendingAction = pendingAction,
                                    onResumePendingAction = { viewModel.resumeParkedPendingAction() },
                                    onOverridePlanLanguage = { uri, cat -> viewModel.overridePlanItemLanguage(uri, cat) },
                                    onApproveLanguagePlan = { viewModel.approveLanguagePlan(it) },
                                    onRejectLanguagePlan = { viewModel.rejectLanguagePlan(it) },
                                )

                                GhostTab.WORKFLOWS -> WorkflowsScreen(
                                    workflows = workflows,
                                    runs = workflowRuns,
                                    onToggleWorkflow = { viewModel.toggleWorkflow(it) },
                                    onRunWorkflow = { viewModel.runWorkflow(it) },
                                    onSaveWorkflow = { viewModel.saveWorkflow(it) },
                                    onDeleteWorkflow = { viewModel.deleteWorkflow(it) },
                                )

                                GhostTab.MEMORY -> MemoryScreen(
                                    documents = documents,
                                    notes = notes,
                                    onOpenDocument = { viewModel.openDocumentEntity(it) },
                                    onDeleteDocument = { viewModel.deleteDocumentMemory(it) },
                                    onAddNote = { t, c, tags -> viewModel.addNote(t, c, tags) },
                                    onDeleteNote = { viewModel.deleteNote(it) },
                                    onExportBackup = { exportBackupPicker.launch("ghostworker_backup.json") },
                                    onImportBackup = { importBackupPicker.launch(arrayOf("application/json", "*/*")) },
                                    jarvisMemories = jarvisMemories,
                                    reminders = reminders,
                                    onSaveJarvisMemory = { cat, key, value -> viewModel.saveJarvisMemory(cat, key, value) },
                                    onDeleteJarvisMemory = { viewModel.deleteJarvisMemory(it) },
                                    onWipeJarvisMemories = { viewModel.wipeJarvisMemories() },
                                    onAddReminder = { viewModel.addReminder(it) },
                                    onToggleReminder = { id, done -> viewModel.toggleReminder(id, done) },
                                    onDeleteReminder = { viewModel.deleteReminder(it) },
                                )

                                GhostTab.ACTIVITY -> ActivityScreen(
                                    operations = operations,
                                    logs = logs,
                                    onApprove = { op, extra -> viewModel.approveOperation(op, extra) },
                                    onReject = { viewModel.rejectOperation(it) },
                                    onRollback = { viewModel.rollbackOperation(it) },
                                    onClearLogs = { viewModel.clearLogs() },
                                )

                                GhostTab.SETTINGS -> SettingsScreen(
                                    prefs = userPrefs,
                                    modelState = modelState,
                                    hardware = hardware,
                                    onUpdateInference = { c, t, k -> viewModel.updateInferenceConfig(c, t, k) },
                                    onUpdateWatcher = { e, m -> viewModel.updateWatcherConfig(e, m) },
                                    onUpdateSecurity = { s, n -> viewModel.updateSecurityConfig(s, n) },
                                    onPickModel = { modelPicker.launch(arrayOf("*/*")) },
                                    onUnloadModel = { viewModel.unloadModel() },
                                    onExportBackup = { exportBackupPicker.launch("ghostworker_backup.json") },
                                    onImportBackup = { importBackupPicker.launch(arrayOf("application/json", "*/*")) },
                                    voiceStatus = viewModel.getVoiceStatus(),
                                    availableVoices = availableVoices,
                                    ttsSpeaking = ttsSpeaking,
                                    onToggleTtsMute = { viewModel.toggleTtsMute() },
                                    onStopSpeaking = { viewModel.stopSpeaking() },
                                    onUpdateVoicePrefs = { en, bn, rate, pitch, loc -> viewModel.updateVoicePrefs(en, bn, rate, pitch, loc) },
                                    onAuditionVoice = { name, lang -> viewModel.auditionVoice(name, lang) },
                                    onSetVoiceVerdict = { name, verdict -> viewModel.setVoiceVerdict(name, verdict) },
                                    onResetVoiceDefaults = { viewModel.resetVoiceDefaults() },
                                    onOpenSystemTtsSettings = { viewModel.openSystemTtsSettings() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun tabIcon(tab: GhostTab, selected: Boolean): ImageVector = when (tab) {
    GhostTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    GhostTab.FILES -> if (selected) Icons.Filled.Folder else Icons.Outlined.Folder
    GhostTab.BRAIN -> if (selected) Icons.Filled.Memory else Icons.Outlined.Memory
    GhostTab.WORKFLOWS -> if (selected) Icons.Filled.Bolt else Icons.Outlined.Bolt
    GhostTab.MEMORY -> if (selected) Icons.Filled.Storage else Icons.Outlined.Storage
    GhostTab.ACTIVITY -> if (selected) Icons.Filled.ReceiptLong else Icons.Outlined.ReceiptLong
    GhostTab.SETTINGS -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
}

@Composable
private fun GhostBottomNav(
    selectedTab: GhostTab,
    pendingCount: Int,
    onSelect: (GhostTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceVoid)
            .border(width = 1.dp, color = HairlineBorder)
            .navigationBarsPadding()
            .height(62.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GhostTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            val showDot = tab == GhostTab.ACTIVITY && pendingCount > 0
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable { onSelect(tab) }
                    .testTag("nav_${tab.route}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(contentAlignment = Alignment.TopEnd) {
                    Icon(
                        imageVector = tabIcon(tab, selected),
                        contentDescription = tab.label,
                        tint = if (selected) GlyphWhite else GlyphDim,
                        modifier = Modifier.size(20.dp),
                    )
                    if (showDot) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(SignalRed, CircleShape)
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = tab.label.take(6),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 0.3.sp),
                    color = if (selected) GlyphWhite else GlyphDim,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .width(18.dp)
                        .height(2.dp)
                        .background(if (selected) SignalRed else androidx.compose.ui.graphics.Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun GhostNavRail(
    selectedTab: GhostTab,
    pendingCount: Int,
    onSelect: (GhostTab) -> Unit,
) {
    Column(
        modifier = Modifier
            .width(82.dp)
            .fillMaxHeight()
            .background(SurfaceVoid)
            .border(width = 1.dp, color = HairlineBorder)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        GhostTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            val showDot = tab == GhostTab.ACTIVITY && pendingCount > 0
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clickable { onSelect(tab) }
                    .testTag("rail_${tab.route}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(contentAlignment = Alignment.TopEnd) {
                    Icon(
                        imageVector = tabIcon(tab, selected),
                        contentDescription = tab.label,
                        tint = if (selected) GlyphWhite else GlyphDim,
                        modifier = Modifier.size(20.dp),
                    )
                    if (showDot) {
                        Box(modifier = Modifier.size(7.dp).background(SignalRed, CircleShape))
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                    color = if (selected) GlyphWhite else GlyphDim,
                    maxLines = 1,
                )
            }
        }
    }
}
