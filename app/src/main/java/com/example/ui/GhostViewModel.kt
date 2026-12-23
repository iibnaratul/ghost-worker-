package com.example.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.storage.FileSortOrder
import com.example.core.storage.NativeDirEntry
import com.example.core.storage.NativeDirListing
import com.example.core.storage.ScanProgress
import com.example.data.local.database.ActivityLogEntity
import com.example.data.local.database.AuthorizedFolderEntity
import com.example.data.local.database.CommandMessageEntity
import com.example.data.local.database.DocumentIntelligenceEntity
import com.example.data.local.database.IndexedFileEntity
import com.example.data.local.database.MemoryNoteEntity
import com.example.data.local.database.PendingOperationEntity
import com.example.data.local.database.WorkflowEntity
import com.example.data.local.database.WorkflowRunEntity
import com.example.data.local.preferences.GhostUserPrefs
import com.example.data.repository.GhostRepository
import com.example.core.jarvis.CuriosityEngine
import com.example.core.jarvis.PendingAction
import com.example.core.jarvis.TtsVoiceInfo
import com.example.core.storage.RootOverlapWarning
import com.example.core.storage.SafPathMatcher
import com.example.data.local.database.JarvisMemoryEntity
import com.example.data.local.database.ReminderEntity
import com.example.data.local.database.SelfReportEntity
import com.example.data.local.database.SkillEntity
import com.example.data.local.database.SkillProposalEntity
import com.example.data.local.database.TerminalLogEntity
import com.example.domain.model.AgentPipelineStage
import com.example.domain.model.CuriosityQuestion
import com.example.domain.model.DailyBrief
import com.example.domain.model.DeviceHardwareSnapshot
import com.example.domain.model.DocAnswerResult
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.HealthSnapshot
import com.example.domain.model.JarvisSandboxEntry
import com.example.domain.model.LlamaDiagnosticConfig
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.StorageBreakdownItem
import com.example.domain.model.VoiceCapabilityStatus
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class GhostTab(val route: String, val label: String) {
    HOME("home", "HOME"),
    FILES("files", "FILES"),
    BRAIN("brain", "BRAIN"),
    WORKFLOWS("workflows", "FLOWS"),
    MEMORY("memory", "MEMORY"),
    ACTIVITY("activity", "LOG"),
    SETTINGS("settings", "CONFIG"),
}

enum class JarvisOverlay {
    NONE,
    SKILLS,
    TERMINAL,
    SELF_REPORT,
    HEALTH,
}

class GhostViewModel(private val repo: GhostRepository) : ViewModel() {

    private val _selectedTab = MutableStateFlow(GhostTab.HOME)
    val selectedTab: StateFlow<GhostTab> = _selectedTab.asStateFlow()

    private val _activeDocument = MutableStateFlow<DocumentIntelligenceEntity?>(null)
    val activeDocument: StateFlow<DocumentIntelligenceEntity?> = _activeDocument.asStateFlow()

    private val _docAnswer = MutableStateFlow<DocAnswerResult?>(null)
    val docAnswer: StateFlow<DocAnswerResult?> = _docAnswer.asStateFlow()

    private val _showModelSetup = MutableStateFlow(false)
    val showModelSetup: StateFlow<Boolean> = _showModelSetup.asStateFlow()

    private val _isBusyDoc = MutableStateFlow(false)
    val isBusyDoc: StateFlow<Boolean> = _isBusyDoc.asStateFlow()

    private val _hardware = MutableStateFlow(repo.getHardwareSnapshot())
    val hardware: StateFlow<DeviceHardwareSnapshot> = _hardware.asStateFlow()

    private val _toast = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toast: SharedFlow<String> = _toast.asSharedFlow()

    val ttsSpeaking: StateFlow<Boolean> = repo.jarvis.voice.ttsSpeaking
    val sttListening: StateFlow<Boolean> = repo.jarvis.voice.sttListening
    val sttPartialText: StateFlow<String> = repo.jarvis.voice.sttPartialText
    val availableVoices: StateFlow<List<TtsVoiceInfo>> = repo.jarvis.voice.availableVoices
    val dndWarning: StateFlow<String?> = repo.jarvis.voice.dndWarning
    val ttsBanglaAvailable: StateFlow<Boolean> = repo.jarvis.voice.ttsBanglaAvailable
    val prefillBenchmarks: StateFlow<Map<String, String>> = repo.prefillBenchmarks
    val pendingAction: StateFlow<PendingAction?> = repo.pendingAction
    val overlappingRoots: StateFlow<List<RootOverlapWarning>> = repo.overlappingRoots

    val folders: StateFlow<List<AuthorizedFolderEntity>> =
        repo.folders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val files: StateFlow<List<IndexedFileEntity>> =
        repo.files.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val uniqueFiles: StateFlow<List<IndexedFileEntity>> =
        combine(repo.files) { arr -> SafPathMatcher.dedupeCanonicalFiles(arr[0]) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val documents: StateFlow<List<DocumentIntelligenceEntity>> =
        repo.documents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val operations: StateFlow<List<PendingOperationEntity>> =
        repo.operations.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingOperations: StateFlow<List<PendingOperationEntity>> =
        repo.pendingOperations.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingCount: StateFlow<Int> =
        repo.pendingCount.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val executedCount: StateFlow<Int> =
        repo.executedCount.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val workflows: StateFlow<List<WorkflowEntity>> =
        repo.workflows.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val workflowRuns: StateFlow<List<WorkflowRunEntity>> =
        repo.workflowRuns.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val logs: StateFlow<List<ActivityLogEntity>> =
        repo.logs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<MemoryNoteEntity>> =
        repo.notes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val commands: StateFlow<List<CommandMessageEntity>> =
        repo.commands.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val userPrefs: StateFlow<GhostUserPrefs> =
        repo.userPrefs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GhostUserPrefs())

    val modelState: StateFlow<ModelRuntimeState> = repo.modelState
    val pipelineStage: StateFlow<AgentPipelineStage> = repo.pipelineStage
    val isScanning: StateFlow<Boolean> = repo.isScanning
    val activeScanMessage: StateFlow<String?> = repo.activeScanMessage
    val scanProgress: StateFlow<ScanProgress?> = repo.scanProgress
    val allFilesAccessGranted: StateFlow<Boolean> = repo.allFilesAccessGranted
    val nativeDirListing: StateFlow<NativeDirListing?> = repo.nativeDirListing
    val nativeSortOrder: StateFlow<FileSortOrder> = repo.nativeSortOrder
    val streamingChatMessage: StateFlow<CommandMessageEntity?> = repo.streamingChatMessage

    private var activeScanJob: Job? = null

    val duplicates: StateFlow<List<DuplicateGroup>> =
        repo.duplicateGroups.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val storageBreakdown: StateFlow<List<StorageBreakdownItem>> =
        repo.storageBreakdown.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- Jarvis State ---
    private val _jarvisOverlay = MutableStateFlow(JarvisOverlay.NONE)
    val jarvisOverlay: StateFlow<JarvisOverlay> = _jarvisOverlay.asStateFlow()

    private val _dailyBrief = MutableStateFlow<DailyBrief?>(null)
    val dailyBrief: StateFlow<DailyBrief?> = _dailyBrief.asStateFlow()

    private val _healthSnapshot = MutableStateFlow<HealthSnapshot?>(null)
    val healthSnapshot: StateFlow<HealthSnapshot?> = _healthSnapshot.asStateFlow()

    private val _sandboxCwd = MutableStateFlow("")
    val sandboxCwd: StateFlow<String> = _sandboxCwd.asStateFlow()

    private val _sandboxEntries = MutableStateFlow<List<JarvisSandboxEntry>>(emptyList())
    val sandboxEntries: StateFlow<List<JarvisSandboxEntry>> = _sandboxEntries.asStateFlow()

    val jarvisMemories: StateFlow<List<JarvisMemoryEntity>> =
        repo.jarvisMemories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val skills: StateFlow<List<SkillEntity>> =
        repo.skills.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val skillProposals: StateFlow<List<SkillProposalEntity>> =
        repo.skillProposals.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selfReports: StateFlow<List<SelfReportEntity>> =
        repo.selfReports.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val terminalLogs: StateFlow<List<TerminalLogEntity>> =
        repo.terminalLogs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reminders: StateFlow<List<ReminderEntity>> =
        repo.reminders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val curiosityQuestion: StateFlow<CuriosityQuestion?> = combine(jarvisMemories, userPrefs) { mems, prefs ->
        val known = mems.map { it.memoryKey }.toSet()
        val skipped = prefs.skippedCuriosityCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        CuriosityEngine.nextQuestion(known, skipped)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        viewModelScope.launch {
            repo.initialize()
            refreshHardware()
            refreshDailyBrief()
            browseSandboxDir("")
        }
    }

    fun selectTab(tab: GhostTab) {
        _selectedTab.value = tab
    }

    fun refreshHardware() {
        _hardware.value = repo.getHardwareSnapshot()
    }

    fun completeOnboarding() {
        viewModelScope.launch { repo.preferences.setOnboardingCompleted(true) }
    }

    fun onFolderPicked(uri: Uri) {
        viewModelScope.launch {
            val res = repo.authorizeFolder(uri)
            res.onSuccess { emitToast("Authorized folder: ${it.displayName}") }
                .onFailure { emitToast("Permission failed: ${it.message}") }
        }
    }

    fun revokeFolder(folder: AuthorizedFolderEntity) {
        viewModelScope.launch {
            repo.revokeFolder(folder)
            emitToast("Revoked access: ${folder.displayName}")
        }
    }

    fun refreshAllFilesAccess() {
        viewModelScope.launch {
            repo.refreshAllFilesAccess()
            refreshHardware()
        }
    }

    fun browseNativeDir(path: String) {
        viewModelScope.launch { repo.browseNativeDir(path) }
    }

    fun navigateUpNative() {
        viewModelScope.launch { repo.navigateUpNative() }
    }

    fun setNativeSortOrder(order: FileSortOrder) {
        viewModelScope.launch { repo.setNativeSortOrder(order) }
    }

    fun inspectAndExtractNativeEntry(entry: NativeDirEntry) {
        if (entry.isDirectory) return
        viewModelScope.launch {
            _isBusyDoc.value = true
            _docAnswer.value = null
            val indexed = repo.ensureIndexedForNativeEntry(entry)
            val existing = documents.value.find { it.fileId == indexed.id }
            val doc = existing ?: repo.extractDocument(indexed)
            _activeDocument.value = doc
            _isBusyDoc.value = false
        }
    }

    fun proposeRenameNative(entry: NativeDirEntry, newName: String) {
        viewModelScope.launch {
            repo.proposeRenameFromNative(entry, newName)
            emitToast("Queued L3 rename proposal for approval.")
        }
    }

    fun proposeDeleteNative(entry: NativeDirEntry) {
        viewModelScope.launch {
            repo.proposeDeleteFromNative(entry)
            emitToast("Queued L4 delete confirmation in LOG > APPROVALS.")
        }
    }

    fun scanAllFolders() {
        if (activeScanJob?.isActive == true) return
        activeScanJob = viewModelScope.launch {
            repo.scanAllFolders()
            refreshHardware()
        }
    }

    fun scanFolder(id: Long) {
        if (activeScanJob?.isActive == true) return
        activeScanJob = viewModelScope.launch {
            repo.scanFolderById(id)
            refreshHardware()
        }
    }

    fun cancelScan() {
        activeScanJob?.cancel()
        activeScanJob = null
        emitToast("Cancelling scan...")
    }

    fun inspectAndExtractFile(file: IndexedFileEntity) {
        viewModelScope.launch {
            _isBusyDoc.value = true
            _docAnswer.value = null
            val existing = documents.value.find { it.fileId == file.id }
            val doc = existing ?: repo.extractDocument(file)
            _activeDocument.value = doc
            _isBusyDoc.value = false
        }
    }

    fun reExtractDocument(file: IndexedFileEntity) {
        viewModelScope.launch {
            _isBusyDoc.value = true
            _docAnswer.value = null
            val doc = repo.extractDocument(file)
            _activeDocument.value = doc
            _isBusyDoc.value = false
        }
    }

    fun openDocumentEntity(doc: DocumentIntelligenceEntity) {
        _docAnswer.value = null
        _activeDocument.value = doc
    }

    fun closeDocumentViewer() {
        _activeDocument.value = null
        _docAnswer.value = null
    }

    fun askQuestionOnActiveDoc(question: String) {
        val doc = _activeDocument.value ?: return
        viewModelScope.launch {
            _isBusyDoc.value = true
            _docAnswer.value = repo.askDocumentQuestion(doc, question)
            _isBusyDoc.value = false
        }
    }

    fun submitCommand(command: String) {
        viewModelScope.launch { repo.submitCommand(command) }
    }

    fun clearCommands() {
        viewModelScope.launch { repo.clearCommands() }
    }

    fun reportWrongRoute(
        originalUserPrompt: String,
        message: CommandMessageEntity,
        expectedRoute: com.example.core.jarvis.ChatRouteType,
    ) {
        viewModelScope.launch {
            repo.reportWrongRoute(originalUserPrompt, message, expectedRoute)
            emitToast("Saved correction (${expectedRoute.label}). Reflection can draft a rule.")
        }
    }

    fun proposeRename(file: IndexedFileEntity, newName: String) {
        viewModelScope.launch {
            repo.proposeRename(file, newName)
            emitToast("Queued L3 rename proposal for approval.")
        }
    }

    fun proposeDelete(file: IndexedFileEntity) {
        viewModelScope.launch {
            repo.proposeDelete(file)
            emitToast("Queued L4 delete confirmation in LOG > APPROVALS.")
        }
    }

    fun approveOperation(op: PendingOperationEntity, extraL4Confirmed: Boolean = false) {
        viewModelScope.launch {
            val out = repo.approveAndExecute(op, extraL4Confirmed)
            emitToast(out.message)
        }
    }

    fun rejectOperation(op: PendingOperationEntity) {
        viewModelScope.launch {
            repo.rejectOperation(op)
            emitToast("Rejected: ${op.title}")
        }
    }

    fun rollbackOperation(op: PendingOperationEntity) {
        viewModelScope.launch {
            val out = repo.rollbackOperation(op)
            emitToast(out.message)
        }
    }

    fun saveWorkflow(wf: WorkflowEntity) {
        viewModelScope.launch {
            repo.saveWorkflow(wf)
            emitToast("Saved workflow: ${wf.name}")
        }
    }

    fun toggleWorkflow(wf: WorkflowEntity) {
        viewModelScope.launch { repo.toggleWorkflow(wf) }
    }

    fun runWorkflow(wf: WorkflowEntity) {
        viewModelScope.launch {
            val run = repo.runWorkflow(wf)
            emitToast("${wf.name}: ${run.status} (${run.itemsAffected} affected)")
        }
    }

    fun deleteWorkflow(wf: WorkflowEntity) {
        viewModelScope.launch { repo.deleteWorkflow(wf) }
    }

    fun addNote(title: String, content: String, tags: String) {
        viewModelScope.launch {
            repo.addMemoryNote(title, content, tags)
            emitToast("Saved memory note.")
        }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch { repo.deleteMemoryNote(id) }
    }

    fun deleteDocumentMemory(id: Long) {
        viewModelScope.launch { repo.deleteDocumentMemory(id) }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repo.clearLogs()
            emitToast("Activity log cleared.")
        }
    }

    fun openModelSetup() {
        refreshHardware()
        _showModelSetup.value = true
    }

    fun closeModelSetup() {
        _showModelSetup.value = false
    }

    fun copyModelToInternal() {
        viewModelScope.launch {
            repo.copyCurrentModelToInternal()
                .onSuccess { emitToast("Model copied to app-private storage.") }
                .onFailure { emitToast(it.message ?: "Copy failed.") }
            refreshHardware()
        }
    }

    fun onModelPicked(uri: Uri) {
        viewModelScope.launch {
            repo.selectModelUri(uri)
            emitToast(repo.modelState.value.statusDetail)
        }
    }

    fun loadModel() {
        viewModelScope.launch {
            val res = repo.llmProvider.loadModel()
            res.onSuccess { emitToast("Local GGUF model loaded.") }
                .onFailure { emitToast(it.message ?: "Unable to load model.") }
            refreshHardware()
        }
    }

    fun unloadModel() {
        viewModelScope.launch {
            repo.llmProvider.unloadModel()
            emitToast("Model unloaded · RAM released.")
            refreshHardware()
        }
    }

    private val _smokeTestOutput = MutableStateFlow("")
    val smokeTestOutput: StateFlow<String> = _smokeTestOutput.asStateFlow()

    private val _smokeTestLabel = MutableStateFlow("")
    val smokeTestLabel: StateFlow<String> = _smokeTestLabel.asStateFlow()

    private val _smokeTestRunning = MutableStateFlow(false)
    val smokeTestRunning: StateFlow<Boolean> = _smokeTestRunning.asStateFlow()

    fun cancelInference() {
        repo.llmProvider.cancelGeneration()
    }

    fun updateDiagnosticConfig(config: LlamaDiagnosticConfig) {
        viewModelScope.launch {
            repo.updateDiagnosticConfig(config)
        }
    }

    fun reloadModelWithConfig(config: LlamaDiagnosticConfig) {
        if (_smokeTestRunning.value) return
        viewModelScope.launch {
            _smokeTestOutput.value = ""
            _smokeTestLabel.value = "RELOAD (${config.shortLabel()})"
            val res = repo.reloadModelWithDiagnosticConfig(config)
            res.onSuccess { emitToast("Reloaded: ${config.shortLabel()}") }
                .onFailure { emitToast(it.message ?: "Reload failed.") }
            refreshHardware()
        }
    }

    fun runDecode1Test() = runDiagnosticGeneration(
        label = "DECODE-1 (4-tok → 1-tok)",
        prompt = "2 + 2 =",
        maxTokens = 1,
        temperature = 0.0f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = false,
    )

    fun runRawCompletionTest() = runDiagnosticGeneration(
        label = "RAW COMPLETION (no template)",
        prompt = "The capital of Bangladesh is",
        maxTokens = 32,
        temperature = 0.0f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = false,
    )

    fun runModelSmokeTest() = runDiagnosticGeneration(
        label = "CHAT SMOKE (2 + 2)",
        prompt = "Answer in one short sentence: What is 2 + 2?",
        maxTokens = 48,
        temperature = 0.0f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = true,
    )

    fun runBanglaTest() = runDiagnosticGeneration(
        label = "BANGLA TEST",
        prompt = "বাংলাদেশের রাজধানী কী? এক বাক্যে উত্তর দাও।",
        maxTokens = 64,
        temperature = 0.7f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = true,
    )

    fun runLongCancelTest() = runDiagnosticGeneration(
        label = "LONG (CANCEL TEST)",
        prompt = "Write a detailed numbered list of 20 practical tips to organize files on an Android phone.",
        maxTokens = 256,
        temperature = 0.7f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = true,
    )

    fun runWatchdogOversizedTest() = runDiagnosticGeneration(
        label = "WATCHDOG (OVERSIZED)",
        prompt = List(1300) { "token" }.joinToString(" "),
        maxTokens = 16,
        temperature = 0.0f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = false,
    )

    private fun runDiagnosticGeneration(
        label: String,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        useChatTemplate: Boolean,
    ) {
        if (_smokeTestRunning.value) return
        viewModelScope.launch {
            _smokeTestRunning.value = true
            _smokeTestLabel.value = label
            _smokeTestOutput.value = ""
            val sb = StringBuilder()
            val startMs = System.currentTimeMillis()
            var lastUiEmitMs = 0L
            var tokenCount = 0
            try {
                repo.llmProvider.generateStream(
                    prompt = prompt,
                    maxTokens = maxTokens,
                    temperature = temperature,
                    topP = topP,
                    topK = topK,
                    useChatTemplate = useChatTemplate,
                ).collect { piece ->
                    tokenCount++
                    sb.append(piece)
                    val now = System.currentTimeMillis()
                    if (tokenCount == 1 || (now - lastUiEmitMs) >= 50L) {
                        lastUiEmitMs = now
                        _smokeTestOutput.value = sb.toString()
                    }
                }
                val runtimeAfter = repo.modelState.value
                val finalText = sb.toString()
                if (runtimeAfter.genPhase == "CANCELLED") {
                    _smokeTestOutput.value = if (finalText.isNotBlank()) "$finalText\n\n[cancelled]" else "[cancelled before first token]"
                    emitToast("$label cancelled ($tokenCount chunks kept).")
                } else {
                    _smokeTestOutput.value = finalText
                    val sec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000f
                    val tps = if (runtimeAfter.lastTokensPerSec > 0f) runtimeAfter.lastTokensPerSec else if (tokenCount > 0) tokenCount / sec else 0f
                    val ttftPart = if (runtimeAfter.lastTtftMs >= 0L) " · TTFT ${runtimeAfter.lastTtftMs}ms" else ""
                    val summary = if (runtimeAfter.genTokenCount > 0 || tokenCount > 0) {
                        "$label OK: ${runtimeAfter.genTokenCount}T (${String.format(java.util.Locale.US, "%.1f", tps)} tok/s$ttftPart)"
                    } else {
                        "$label returned 0 tokens."
                    }
                    if (runtimeAfter.lastTtftMs >= 0L) {
                        val cfg = runtimeAfter.diagConfig
                        repo.recordPrefillBenchmark(
                            label = "$label · b/ub=${cfg.batchSize}/${cfg.ubatchSize}",
                            ttftMs = runtimeAfter.lastTtftMs,
                            tokPerSec = tps,
                        )
                    }
                    emitToast(summary)
                }
            } catch (t: Throwable) {
                val partial = sb.toString()
                val errLine = "ERROR: ${t.message ?: t.javaClass.simpleName}"
                _smokeTestOutput.value = if (partial.isNotBlank()) "$partial\n\n$errLine" else errLine
                emitToast(t.message ?: "$label failed.")
            } finally {
                _smokeTestRunning.value = false
                refreshHardware()
            }
        }
    }

    fun updateInferenceConfig(contextLength: Int, threads: Int, keepLoaded: Boolean) {
        viewModelScope.launch {
            repo.updateInferenceConfig(contextLength, threads, keepLoaded)
            emitToast("Inference config updated (ctx=$contextLength, thr=$threads).")
        }
    }

    fun updateWatcherConfig(enabled: Boolean, intervalMinutes: Int) {
        viewModelScope.launch {
            repo.updateWatcherConfig(enabled, intervalMinutes)
            emitToast(if (enabled) "Watcher enabled (${intervalMinutes}m)." else "Watcher disabled.")
        }
    }

    fun updateSecurityConfig(strictApproval: Boolean, notifications: Boolean) {
        viewModelScope.launch { repo.updateSecurityConfig(strictApproval, notifications) }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            repo.exportBackupToUri(uri)
                .onSuccess { emitToast("Backup exported ($it bytes).") }
                .onFailure { emitToast("Backup failed: ${it.message}") }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            repo.importBackupFromUri(uri)
                .onSuccess { emitToast("Restored $it memory record(s).") }
                .onFailure { emitToast("Restore failed: ${it.message}") }
        }
    }

    // --- Jarvis UI Actions ---

    fun openJarvisOverlay(overlay: JarvisOverlay) {
        _jarvisOverlay.value = overlay
        when (overlay) {
            JarvisOverlay.HEALTH -> refreshHealthSnapshot()
            JarvisOverlay.TERMINAL -> browseSandboxDir(_sandboxCwd.value)
            else -> Unit
        }
    }

    fun closeJarvisOverlay() {
        _jarvisOverlay.value = JarvisOverlay.NONE
        refreshDailyBrief()
    }

    fun refreshDailyBrief() {
        viewModelScope.launch {
            runCatching { _dailyBrief.value = repo.buildDailyBrief() }
        }
    }

    fun refreshHealthSnapshot() {
        viewModelScope.launch {
            refreshHardware()
            runCatching { _healthSnapshot.value = repo.buildHealthSnapshot() }
        }
    }

    fun saveJarvisMemory(category: String, key: String, value: String, source: String = "owner entry") {
        viewModelScope.launch {
            repo.saveJarvisMemory(category, key, value, source)
            emitToast("Saved memory '$key'.")
        }
    }

    fun deleteJarvisMemory(id: Long) {
        viewModelScope.launch { repo.deleteJarvisMemory(id) }
    }

    fun wipeJarvisMemories() {
        viewModelScope.launch {
            repo.wipeJarvisMemories()
            emitToast("All Jarvis personal memories wiped.")
        }
    }

    fun saveCuriosityAnswer(question: CuriosityQuestion, answer: String) {
        saveJarvisMemory(question.category.name, question.memoryKey, answer, source = "curiosity prompt (confirmed)")
    }

    fun skipCuriosityQuestion(key: String) {
        viewModelScope.launch { repo.skipCuriosityQuestion(key) }
    }

    fun addReminder(title: String) {
        viewModelScope.launch {
            repo.addReminder(title)
            refreshDailyBrief()
            emitToast("Reminder saved.")
        }
    }

    fun toggleReminder(id: Long, done: Boolean) {
        viewModelScope.launch {
            repo.toggleReminder(id, done)
            refreshDailyBrief()
        }
    }

    fun deleteReminder(id: Long) {
        viewModelScope.launch {
            repo.deleteReminder(id)
            refreshDailyBrief()
        }
    }

    fun browseSandboxDir(relativePath: String) {
        _sandboxCwd.value = relativePath
        _sandboxEntries.value = repo.listSandboxDir(relativePath)
    }

    fun runTerminalCommand(command: String) {
        viewModelScope.launch {
            val res = repo.runTerminalCommand(command, _sandboxCwd.value)
            browseSandboxDir(_sandboxCwd.value)
            if (res.status == "BLOCKED_APPROVAL") {
                emitToast("Command blocked — queued in APPROVALS.")
            }
        }
    }

    fun clearTerminalLogs() {
        viewModelScope.launch { repo.clearTerminalLogs() }
    }

    fun runReflectionNow() {
        viewModelScope.launch {
            val res = repo.runReflectionCycle("MANUAL")
            emitToast("Self-report saved (${res.newProposals.size} proposal(s)).")
        }
    }

    fun setReflectionSchedule(enabled: Boolean) {
        viewModelScope.launch {
            repo.setReflectionSchedule(enabled)
            emitToast(if (enabled) "Nightly reflection scheduled (charging)." else "Nightly reflection disabled.")
        }
    }

    fun testSkill(skill: SkillEntity) {
        viewModelScope.launch {
            val details = repo.testSkill(skill)
            emitToast(details.lines().firstOrNull() ?: "Skill test complete.")
        }
    }

    fun proposeSkillEdit(skill: SkillEntity, note: String) {
        viewModelScope.launch {
            val p = repo.proposeSkillEdit(skill, note)
            emitToast("Drafted proposal: ${p.title}")
        }
    }

    fun approveSkillProposal(proposal: SkillProposalEntity) {
        viewModelScope.launch {
            repo.approveSkillProposal(proposal)
                .onSuccess { emitToast(it) }
                .onFailure { emitToast("Blocked: ${it.message}") }
        }
    }

    fun rejectSkillProposal(proposal: SkillProposalEntity) {
        viewModelScope.launch {
            repo.rejectSkillProposal(proposal)
            emitToast("Rejected proposal (remembered so it won't repeat).")
        }
    }

    fun rollbackSkill(skill: SkillEntity) {
        viewModelScope.launch {
            repo.rollbackSkill(skill)
                .onSuccess { emitToast(it) }
                .onFailure { emitToast(it.message ?: "Rollback unavailable.") }
        }
    }

    fun getVoiceStatus(): VoiceCapabilityStatus = repo.getVoiceStatus()

    fun toggleTtsMute() {
        viewModelScope.launch {
            val next = !userPrefs.value.ttsMuted
            repo.setTtsMuted(next)
            emitToast(if (next) "Jarvis voice OFF." else "Jarvis voice ON.")
        }
    }

    fun stopSpeaking() {
        repo.stopSpeaking()
        emitToast("Stopped speaking.")
    }

    fun stopListening() {
        repo.stopListening()
    }

    fun updateVoicePrefs(
        voiceEn: String? = null,
        voiceBn: String? = null,
        rate: Float? = null,
        pitch: Float? = null,
        sttLocale: String? = null,
    ) {
        viewModelScope.launch {
            repo.updateVoicePrefs(voiceEn, voiceBn, rate, pitch, sttLocale)
        }
    }

    fun auditionVoice(voiceName: String, sampleLang: String) {
        val warning = repo.auditionVoice(voiceName, sampleLang)
        if (!warning.isNullOrBlank()) {
            emitToast(warning)
        }
    }

    fun setVoiceVerdict(voiceName: String, verdict: String) {
        viewModelScope.launch {
            repo.setVoiceVerdict(voiceName, verdict)
            emitToast("Saved voice verdict: $verdict")
        }
    }

    fun resetVoiceDefaults() {
        viewModelScope.launch {
            repo.resetVoiceToJarvisDefaults()
            emitToast("Reset to Jarvis male default (en-GB preferred · pitch 0.85 · rate 0.95).")
        }
    }

    fun openSystemTtsSettings() {
        val ok = repo.openSystemTtsSettings()
        if (!ok) emitToast("Could not open Android TTS Settings on this device.")
    }

    fun approveMovePlanBatch(opIdsCsv: String) {
        viewModelScope.launch {
            val msg = repo.executeMovePlanBatch(opIdsCsv)
            emitToast(msg.lineSequence().firstOrNull() ?: "Move receipt recorded.")
        }
    }

    fun rejectMovePlanBatch(opIdsCsv: String) {
        viewModelScope.launch {
            repo.rejectMovePlanBatch(opIdsCsv)
            emitToast("Cancelled — 0 files moved.")
        }
    }

    fun undoMoveBatch(opIdsCsv: String) {
        viewModelScope.launch {
            val msg = repo.undoMoveBatch(opIdsCsv)
            emitToast(msg)
        }
    }

    fun getFolderPermissionLabel(treeUri: String): String = repo.getFolderPermissionLabel(treeUri)

    fun keepDeepestRootOnly(warning: RootOverlapWarning) {
        viewModelScope.launch {
            repo.keepDeepestRootOnly(warning)
            emitToast("Removed parent root '${warning.parentName}', kept '${warning.childName}'.")
        }
    }

    fun resumeParkedPendingAction() {
        viewModelScope.launch {
            repo.resumeParkedPendingAction()
        }
    }

    fun overridePlanItemLanguage(docUri: String, newCategory: String) {
        viewModelScope.launch {
            repo.overridePlanItemLanguage(docUri, newCategory)
        }
    }

    fun approveLanguagePlan(actionId: String) {
        viewModelScope.launch {
            val receipt = repo.executePendingLanguagePlan(actionId)
            emitToast(receipt.lineSequence().firstOrNull() ?: "Language organize receipt recorded.")
        }
    }

    fun rejectLanguagePlan(actionId: String) {
        viewModelScope.launch {
            repo.rejectPendingLanguagePlan(actionId)
            emitToast("Rejected plan — 0 files moved.")
        }
    }

    fun triggerPushToTalk() {
        if (repo.jarvis.voice.sttListening.value) {
            repo.stopListening()
            return
        }
        val localeMode = userPrefs.value.sttLocaleMode
        repo.jarvis.voice.startPushToTalk(
            localeMode = localeMode,
            onPartial = { /* exposed via sttPartialText flow */ },
            onResult = { spoken ->
                emitToast("Heard: $spoken")
                submitCommand(spoken)
            },
            onError = { err -> emitToast(err) },
        )
    }

    fun clearScratchCache() {
        viewModelScope.launch {
            val removed = repo.runMaintenanceClearScratch()
            refreshHealthSnapshot()
            emitToast("Cleared $removed temporary scratch file(s).")
        }
    }

    private fun emitToast(msg: String) {
        _toast.tryEmit(msg)
    }

    class Factory(private val repo: GhostRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GhostViewModel(repo) as T
        }
    }
}
