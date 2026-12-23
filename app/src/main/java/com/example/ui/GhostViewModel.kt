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
import com.example.domain.model.AgentPipelineStage
import com.example.domain.model.DeviceHardwareSnapshot
import com.example.domain.model.DocAnswerResult
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.StorageBreakdownItem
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

    val folders: StateFlow<List<AuthorizedFolderEntity>> =
        repo.folders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val files: StateFlow<List<IndexedFileEntity>> =
        repo.files.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    private var activeScanJob: Job? = null

    val duplicates: StateFlow<List<DuplicateGroup>> =
        repo.duplicateGroups.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val storageBreakdown: StateFlow<List<StorageBreakdownItem>> =
        repo.storageBreakdown.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            repo.initialize()
            refreshHardware()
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
