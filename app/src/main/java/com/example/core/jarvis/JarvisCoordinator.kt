package com.example.core.jarvis

import android.content.Context
import com.example.BuildConfig
import com.example.core.common.Formatters
import com.example.data.local.database.CommandMessageEntity
import com.example.data.local.database.GhostDatabase
import com.example.data.local.database.JarvisMemoryEntity
import com.example.data.local.database.PendingOperationEntity
import com.example.data.local.database.ReminderEntity
import com.example.data.local.database.SkillEntity
import com.example.data.local.database.SkillProposalEntity
import com.example.data.local.database.SkillVersionEntity
import com.example.data.local.database.TerminalLogEntity
import com.example.data.local.preferences.GhostPreferences
import com.example.domain.model.DailyBrief
import com.example.domain.model.DeviceHardwareSnapshot
import com.example.domain.model.EngineType
import com.example.domain.model.HealthSnapshot
import com.example.domain.model.JarvisSandboxEntry
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.OperationStatus
import com.example.domain.model.OperationType
import com.example.domain.model.PermissionLevel
import com.example.domain.model.TruthEngine
import com.example.domain.model.TruthLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Locale

class JarvisCoordinator(
    private val context: Context,
    private val database: GhostDatabase,
    private val preferences: GhostPreferences,
) {
    val sandbox = SandboxWorkspace(context)
    val device = DeviceActionExecutor(context)
    val voice = VoiceBridge(context)

    private val memoryDao = database.jarvisMemoryDao()
    private val skillDao = database.skillDao()
    private val reportDao = database.selfReportDao()
    private val terminalDao = database.terminalLogDao()
    private val reminderDao = database.reminderDao()
    private val logDao = database.activityLogDao()
    private val opDao = database.operationDao()
    private val cmdDao = database.commandMessageDao()

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        SandboxWorkspace.ensureLayout(sandbox.rootDir)
        val existing = skillDao.getAll()
        if (existing.isEmpty()) {
            SkillEngine.starterSkills().forEach { starter ->
                val id = skillDao.upsert(starter)
                skillDao.insertVersion(
                    SkillVersionEntity(
                        skillId = id,
                        version = starter.version,
                        scriptContent = starter.scriptContent,
                        testSpecJson = starter.testSpecJson,
                        diffText = SkillEngine.generateUnifiedDiff("", starter.scriptContent, "skills/${starter.slug}/script.txt"),
                        testSummary = starter.lastTestSummary ?: "seeded",
                    )
                )
                SkillEngine.mirrorSkillToSandbox(sandbox.rootDir, starter)
            }
        } else {
            existing.forEach { SkillEngine.mirrorSkillToSandbox(sandbox.rootDir, it) }
        }
    }

    suspend fun tryDeterministicCommand(
        rawCommand: String,
        hardware: DeviceHardwareSnapshot,
        modelState: ModelRuntimeState,
        duplicateGroupCount: Int,
        duplicateWastedBytes: Long,
        fileCount: Int,
        overrideRoute: DeterministicRoute? = null,
    ): CommandMessageEntity? = withContext(Dispatchers.IO) {
        val route = overrideRoute ?: DeterministicRouter.route(rawCommand) ?: return@withContext null
        val isBn = route.matchedLanguage == "bn"
        when (route.tool) {
            "torch" -> {
                val res = device.setTorch(route.arg)
                val body = res.getOrElse { "Torch error: ${it.message}" }
                buildMsg(
                    title = "TORCH",
                    body = if (isBn && res.isSuccess) {
                        if (route.arg == "off") "টর্চ বন্ধ করা হয়েছে।\n$body" else "টর্চ চালু করা হয়েছে।\n$body"
                    } else body,
                    tool = "torch",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "CameraManager.setTorchMode",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "open_app" -> {
                val res = device.openAppByName(route.arg)
                val body = res.getOrElse { "Could not open '${route.arg}': ${it.message}" }
                buildMsg(
                    title = "OPEN APP",
                    body = body,
                    tool = "open_app",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "PackageManager launcher lookup",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "set_alarm" -> {
                val res = device.setAlarm(route.arg, route.secondaryArg)
                val body = res.getOrElse { "Alarm error: ${it.message}" }
                buildMsg(
                    title = "SET ALARM",
                    body = body,
                    tool = "set_alarm",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "AlarmClock.ACTION_SET_ALARM",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "set_reminder" -> {
                reminderDao.insert(ReminderEntity(title = route.arg, sourceCommand = rawCommand))
                buildMsg(
                    title = "REMINDER SAVED",
                    body = if (isBn) "রিমাইন্ডার সংরক্ষিত হয়েছে: \"${route.arg}\" (ডেইলি ব্রিফে দেখা যাবে)।"
                    else "Saved local reminder: \"${route.arg}\". It now appears in your Daily Brief.",
                    tool = "set_reminder",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room jarvis_reminders",
                    level = PermissionLevel.L2_PROPOSE,
                )
            }

            "create_note" -> {
                val key = route.arg.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(28).ifBlank { "note_${System.currentTimeMillis() % 10000}" }
                memoryDao.upsert(
                    JarvisMemoryEntity(
                        category = route.secondaryArg.ifBlank { "FACT" },
                        memoryKey = key,
                        value = route.arg,
                        source = "owner command",
                        truthLabel = TruthLabel.MEMORY.code,
                    )
                )
                buildMsg(
                    title = "MEMORY SAVED",
                    body = if (isBn) "মেমোরিতে সংরক্ষিত: \"${route.arg}\" (উৎস: আপনার নির্দেশ)।"
                    else "Saved to local Jarvis Memory (source: owner command): \"${route.arg}\".",
                    tool = "create_note",
                    truth = TruthLabel.MEMORY,
                    citation = "Room jarvis_memories · key=$key",
                    level = PermissionLevel.L2_PROPOSE,
                    role = "MEMORY",
                    engine = "LOCAL MEMORY",
                )
            }

            "recall_memory" -> {
                if (route.arg == "owner_name") {
                    val nameMem = memoryDao.findByKey("owner_name")
                    val body = if (nameMem != null && nameMem.value.isNotBlank()) {
                        when (route.matchedLanguage) {
                            "bn" -> "আপনার নাম ${nameMem.value}। (উৎস: ${nameMem.source}, ${Formatters.dateTime(nameMem.updatedAt)})"
                            "banglish" -> "Tomar nam ${nameMem.value}. (source: ${nameMem.source}, ${Formatters.dateTime(nameMem.updatedAt)})"
                            else -> "Your name is ${nameMem.value}. (source: ${nameMem.source}, ${Formatters.dateTime(nameMem.updatedAt)})"
                        }
                    } else {
                        when (route.matchedLanguage) {
                            "bn" -> "আমি এখনো আপনার নাম জানি না। বলুন: \"আমার নাম <নাম>\"।"
                            "banglish" -> "Ami ekhono tomar nam jani na. Bolo: \"amar nam <Name>\"."
                            else -> "I don't know your name yet. Say \"my name is <Name>\" or answer the curiosity prompt."
                        }
                    }
                    return@withContext buildMsg(
                        title = "MEMORY RECALL",
                        body = body,
                        tool = "recall_memory",
                        truth = if (nameMem != null) TruthLabel.MEMORY else TruthLabel.DONT_KNOW,
                        citation = if (nameMem != null) "Room jarvis_memories · key=owner_name" else "owner_name not stored",
                        level = PermissionLevel.L0_READ,
                        role = "MEMORY",
                        engine = "LOCAL MEMORY",
                    )
                }
                val memories = memoryDao.getAll()
                val body = if (memories.isEmpty()) {
                    if (isBn) "এখনো কোনো ব্যক্তিগত মেমোরি সংরক্ষিত নেই।" else "I have no saved owner memories yet. Tell me \"remember that ...\" or answer the curiosity prompt."
                } else {
                    memories.take(12).joinToString("\n") { m ->
                        "• [${m.category}] ${m.memoryKey}: ${m.value} (src: ${m.source}, ${Formatters.dateTime(m.updatedAt)})"
                    }
                }
                buildMsg(
                    title = "MEMORY RECALL",
                    body = body,
                    tool = "recall_memory",
                    truth = if (memories.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.MEMORY,
                    citation = "Room jarvis_memories (${memories.size} row(s))",
                    level = PermissionLevel.L0_READ,
                    role = "MEMORY",
                    engine = "LOCAL MEMORY",
                )
            }

            "device_status" -> {
                val bat = device.readBattery()
                val usedRam = (hardware.totalRamBytes - hardware.availableRamBytes).coerceAtLeast(0L)
                val body = buildString {
                    appendLine("Battery: ${if (bat.percent >= 0) "${bat.percent}%" else "unknown"}${if (bat.isCharging) " (charging)" else ""} · ${String.format(Locale.US, "%.1f", bat.temperatureC)}°C")
                    appendLine("RAM: ${Formatters.bytes(usedRam)} used / ${Formatters.bytes(hardware.totalRamBytes)} (${Formatters.bytes(hardware.availableRamBytes)} free)")
                    appendLine("CPU: ${hardware.coreCount} cores · ABI ${hardware.cpuAbi}")
                    append("Local AI: ${modelState.status.label} · nativeLib=${if (modelState.nativeLibraryLoaded) "loaded" else "missing"}")
                }
                buildMsg(
                    title = "DEVICE STATUS",
                    body = body,
                    tool = "device_status",
                    truth = TruthLabel.VERIFIED,
                    citation = "BatteryManager + ActivityManager",
                    level = PermissionLevel.L0_READ,
                )
            }

            "storage_report" -> {
                val body = buildString {
                    appendLine("Free internal storage: ${Formatters.bytes(hardware.freeStorageBytes)} / ${Formatters.bytes(hardware.totalStorageBytes)}")
                    appendLine("Indexed files: $fileCount")
                    append("Jarvis sandbox size: ${Formatters.bytes(SandboxWorkspace.dirSizeBytes(sandbox.rootDir))}")
                }
                buildMsg(
                    title = "STORAGE REPORT",
                    body = body,
                    tool = "storage_report",
                    truth = TruthLabel.VERIFIED,
                    citation = "StatFs + Room indexed_files",
                    level = PermissionLevel.L0_READ,
                )
            }

            "duplicate_report" -> {
                // Delegate actual deletion proposals to existing planner when user asks for full duplicate workflow
                val body = "Found $duplicateGroupCount SHA-256 duplicate cluster(s) wasting ${Formatters.bytes(duplicateWastedBytes)}. Open FILES → DUPES or ask 'Find all duplicate images.' to queue L4 review proposals."
                buildMsg(
                    title = "DUPLICATE REPORT",
                    body = body,
                    tool = "duplicate_report",
                    truth = TruthLabel.VERIFIED,
                    citation = "SHA-256 indexed_files ($fileCount scanned)",
                    level = PermissionLevel.L1_ANALYZE,
                )
            }

            "device_guidance" -> {
                val res = device.handleVolumeOrBrightness(route.arg)
                buildMsg(
                    title = "DEVICE CONTROL",
                    body = res.getOrElse { "Action failed: ${it.message}" },
                    tool = "device_guidance",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "AudioManager / Settings.ACTION_DISPLAY_SETTINGS",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "search_files" -> {
                val files = database.fileDao().search(route.arg)
                val docs = database.documentDao().searchContent(route.arg)
                val body = if (files.isEmpty() && docs.isEmpty()) {
                    "No indexed files or documents matched '${route.arg}'. Check that your folder is scanned in FILES."
                } else {
                    buildString {
                        if (files.isNotEmpty()) {
                            appendLine("Files (${files.size}):")
                            files.take(6).forEach { appendLine("• ${it.name} (${Formatters.bytes(it.sizeBytes)})") }
                        }
                        if (docs.isNotEmpty()) {
                            appendLine("Document content hits (${docs.size}):")
                            docs.take(4).forEach { appendLine("• ${it.fileName}: ${it.summary.take(100)}") }
                        }
                    }.trim()
                }
                buildMsg(
                    title = "FILE SEARCH",
                    body = body,
                    tool = "search_files",
                    truth = if (files.isEmpty() && docs.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.VERIFIED,
                    citation = "Room indexed_files + document_intelligence",
                    level = PermissionLevel.L0_READ,
                )
            }

            "daily_brief" -> {
                val brief = buildDailyBrief(hardware, opDao.getAll().count { it.status == OperationStatus.PENDING.name })
                val body = buildString {
                    appendLine(brief.greeting)
                    appendLine("Battery: ${brief.batteryPercent}%${if (brief.isCharging) " (charging)" else ""} · ${String.format(Locale.US, "%.1f", brief.batteryTempC)}°C")
                    appendLine("Storage free: ${Formatters.bytes(brief.freeStorageBytes)} / ${Formatters.bytes(brief.totalStorageBytes)}")
                    appendLine("Pending approvals: ${brief.pendingApprovals}")
                    if (brief.remindersToday.isNotEmpty()) {
                        appendLine("Reminders (${brief.remindersToday.size}): ${brief.remindersToday.take(3).joinToString("; ")}")
                    }
                    append("Note: ${brief.observation}")
                }
                buildMsg(
                    title = "DAILY BRIEF",
                    body = body,
                    tool = "daily_brief",
                    truth = TruthLabel.VERIFIED,
                    citation = "BatteryManager + StatFs + Room",
                    level = PermissionLevel.L0_READ,
                )
            }

            "health_check" -> {
                val snap = buildHealthSnapshot(hardware, modelState)
                val body = buildString {
                    appendLine("App: v${snap.appVersionName} (${snap.appVersionCode})")
                    appendLine("Model: ${snap.modelStatusLabel} · nativeLib=${if (snap.nativeLibLoaded) "loaded" else "missing"}")
                    appendLine("RAM free: ${Formatters.bytes(snap.availableRamBytes)} / ${Formatters.bytes(snap.totalRamBytes)}")
                    appendLine("Logs: ${snap.errorLogCount} error(s), ${snap.warningLogCount} warning(s)")
                    appendLine("Memory items: ${snap.memoryItemCount} · Skills: ${snap.skillCount} (${snap.pendingProposalCount} proposal(s) pending)")
                    append("Last backup: ${snap.lastBackupAt?.let { Formatters.dateTime(it) } ?: "never"}")
                }
                buildMsg(
                    title = "HEALTH CHECK",
                    body = body,
                    tool = "health_check",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room + ActivityManager + BatteryManager",
                    level = PermissionLevel.L0_READ,
                )
            }

            "reflect_now" -> {
                val res = runReflectionCycle("MANUAL", modelState)
                buildMsg(
                    title = "SELF-REPORT",
                    body = "${res.report.observedSummary}\n\n${res.report.reflectionsText}\n\nProposals drafted: ${res.report.proposalsCreated}",
                    tool = "reflect_now",
                    truth = TruthLabel.VERIFIED,
                    citation = "ReflectionEngine (Room logs)",
                    level = PermissionLevel.L1_ANALYZE,
                )
            }

            "terminal_command" -> {
                val res = runTerminalCommand(route.arg, "")
                buildMsg(
                    title = "TERMINAL [${res.status}]",
                    body = res.output,
                    tool = "terminal_command",
                    truth = TruthLabel.VERIFIED,
                    citation = "SandboxTerminalRunner (exit=${res.exitCode})",
                    level = PermissionLevel.entries.firstOrNull { it.code == res.permissionLevel } ?: PermissionLevel.L1_ANALYZE,
                    pendingOps = if (res.status == "BLOCKED_APPROVAL") 1 else 0,
                )
            }

            else -> null
        }
    }

    suspend fun buildDailyBrief(
        hardware: DeviceHardwareSnapshot,
        pendingApprovals: Int,
    ): DailyBrief = withContext(Dispatchers.IO) {
        val bat = device.readBattery()
        val reminders = reminderDao.getActive().map { it.title }
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when (hour) {
            in 5..11 -> "Good morning — local brief ready."
            in 12..16 -> "Good afternoon — local brief ready."
            in 17..21 -> "Good evening — local brief ready."
            else -> "Night watch — local brief ready."
        }
        val obs = when {
            pendingApprovals > 0 -> "$pendingApprovals operation(s) waiting for your approval."
            bat.percent in 1..20 && !bat.isCharging -> "Battery is low (${bat.percent}%) — defer large model runs."
            hardware.freeStorageBytes < 2L * 1024 * 1024 * 1024 -> "Under 2 GB free storage — review duplicates before copying large GGUFs."
            reminders.isNotEmpty() -> "You have ${reminders.size} active local reminder(s)."
            else -> "System quiet. Zero unreviewed issues."
        }
        DailyBrief(
            greeting = greeting,
            batteryPercent = bat.percent,
            isCharging = bat.isCharging,
            batteryTempC = bat.temperatureC,
            freeStorageBytes = hardware.freeStorageBytes,
            totalStorageBytes = hardware.totalStorageBytes,
            pendingApprovals = pendingApprovals,
            remindersToday = reminders,
            observation = obs,
            generatedAt = System.currentTimeMillis(),
        )
    }

    suspend fun buildHealthSnapshot(
        hardware: DeviceHardwareSnapshot,
        modelState: ModelRuntimeState,
    ): HealthSnapshot = withContext(Dispatchers.IO) {
        val logs = logDao.getAll()
        val prefs = preferences.prefsFlow.first()
        val skills = skillDao.getAll()
        val pendingProps = skillDao.getAllProposals().count { it.status == "PENDING" }
        val sandboxBytes = SandboxWorkspace.dirSizeBytes(sandbox.rootDir)
        val latestReport = reportDao.getLatest()
        val proposals = mutableListOf<String>()
        val scratchBytes = SandboxWorkspace.dirSizeBytes(File(sandbox.rootDir, "scratch"))
        if (scratchBytes > 0L) proposals.add("Clear scratch cache (${Formatters.bytes(scratchBytes)})")
        if (logs.size > 150) proposals.add("Archive ${logs.size} activity logs to keep Room lean")
        if (prefs.lastBackupAt == null) proposals.add("Create first JSON backup of memories & skills")
        if (modelState.contextLength > 1024 && hardware.availableRamBytes < 3L * 1024 * 1024 * 1024) {
            proposals.add("Lower context length to ctx=1024 for safer RAM headroom")
        }
        HealthSnapshot(
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            modelStatusLabel = modelState.status.label,
            nativeLibLoaded = modelState.nativeLibraryLoaded,
            availableRamBytes = hardware.availableRamBytes,
            totalRamBytes = hardware.totalRamBytes,
            freeStorageBytes = hardware.freeStorageBytes,
            totalStorageBytes = hardware.totalStorageBytes,
            battery = device.readBattery(),
            errorLogCount = logs.count { it.severity == "ERROR" },
            warningLogCount = logs.count { it.severity == "WARN" },
            memoryItemCount = memoryDao.getAll().size,
            skillCount = skills.size,
            pendingProposalCount = pendingProps,
            sandboxBytes = sandboxBytes,
            lastBackupAt = prefs.lastBackupAt,
            lastReflectionAt = latestReport?.createdAt,
            maintenanceProposals = proposals,
        )
    }

    suspend fun runTerminalCommand(command: String, cwdRelative: String): TerminalLogEntity =
        withContext(Dispatchers.IO) {
            val skills = skillDao.getAll()
            val result = SandboxTerminalRunner.execute(
                sandboxRoot = sandbox.rootDir,
                rawCommand = command,
                cwdRelative = cwdRelative,
                skills = skills,
                termuxInstalled = device.isTermuxInstalled(),
            )
            if (result.status == "BLOCKED_APPROVAL" && result.requiresApprovalCommand != null) {
                opDao.insert(
                    PendingOperationEntity(
                        operationType = OperationType.WRITE_REPORT.name,
                        permissionLevel = result.permissionLevel.name,
                        status = OperationStatus.PENDING.name,
                        title = "Sandbox command approval: ${result.requiresApprovalCommand.take(40)}",
                        rationale = "Guardian blocked a potentially mutating/external sandbox command. Review exact command before deciding.\nExact command: ${result.requiresApprovalCommand}",
                        proposedValue = result.requiresApprovalCommand,
                        sourceCommand = command,
                    )
                )
            }
            val entity = TerminalLogEntity(
                command = result.command,
                cwd = result.cwd,
                exitCode = result.exitCode,
                status = result.status,
                output = result.output,
                permissionLevel = result.permissionLevel.code,
            )
            terminalDao.insert(entity)
            entity
        }

    fun listSandboxDir(relativePath: String): List<JarvisSandboxEntry> =
        SandboxWorkspace.listEntries(sandbox.rootDir, relativePath)

    suspend fun runReflectionCycle(triggerSource: String, modelState: ModelRuntimeState): ReflectionResult =
        withContext(Dispatchers.IO) {
            val logs = logDao.getAll()
            val cmds = cmdDao.getRecent(150)
            val skills = skillDao.getAll()
            val rejected = skillDao.getRejectedProposals().map { it.signatureHash }.toSet()
            val pending = skillDao.getAllProposals().filter { it.status == "PENDING" }.map { it.signatureHash }.toSet()
            val result = ReflectionEngine.runReflection(
                triggerSource = triggerSource,
                logs = logs,
                commands = cmds,
                skills = skills,
                modelState = modelState,
                rejectedSignatures = rejected,
                existingPendingSignatures = pending,
            )
            reportDao.insert(result.report)
            result.newProposals.forEach { skillDao.insertProposal(it) }
            result
        }

    suspend fun testSkill(skill: SkillEntity): String = withContext(Dispatchers.IO) {
        val res = SkillEngine.runTests(skill.scriptContent, skill.testSpecJson)
        skillDao.update(
            skill.copy(
                lastTestPassed = res.passed,
                lastTestSummary = "${res.passedCount}/${res.total} assertions passed",
                updatedAt = System.currentTimeMillis(),
            )
        )
        res.details
    }

    suspend fun proposeSampleSkillEdit(skill: SkillEntity, note: String): SkillProposalEntity =
        withContext(Dispatchers.IO) {
            val addition = if (note.isNotBlank()) note.trim() else "Check timestamp and verify owner approval before execution."
            val proposedScript = "${skill.scriptContent.trim()}\n- $addition"
            val testRes = SkillEngine.runTests(proposedScript, skill.testSpecJson)
            val prop = SkillProposalEntity(
                lane = "LANE_A",
                targetSlug = skill.slug,
                title = "Edit '${skill.slug}' (v${skill.version} → v${skill.version + 1})",
                reason = "Owner-requested Lane A skill refinement draft.",
                diffText = SkillEngine.generateUnifiedDiff(skill.scriptContent, proposedScript, "skills/${skill.slug}/script.txt"),
                proposedScript = proposedScript,
                proposedTestJson = skill.testSpecJson,
                expectedBenefit = "Captures updated checklist step with automated test verification.",
                testPassed = testRes.passed,
                testOutput = testRes.details,
                status = "PENDING",
                signatureHash = SkillEngine.signatureHash(skill.slug, proposedScript),
            )
            val id = skillDao.insertProposal(prop)
            prop.copy(id = id)
        }

    suspend fun approveProposal(proposal: SkillProposalEntity): Result<String> = withContext(Dispatchers.IO) {
        if (!proposal.testPassed) {
            return@withContext Result.failure(IllegalStateException("Blocked: sandbox tests failed. Fix tests before approving."))
        }
        if (proposal.lane == "LANE_B") {
            val file = SkillEngine.exportLaneBPatch(sandbox.rootDir, proposal.targetSlug, proposal.title, proposal.diffText)
            skillDao.updateProposal(proposal.copy(status = "APPROVED", resolvedAt = System.currentTimeMillis()))
            return@withContext Result.success("Exported Lane B diff to ${file.relativeTo(sandbox.rootDir).path} (for GitHub/CI review — never auto-installed).")
        }
        val existing = skillDao.findBySlug(proposal.targetSlug)
        val now = System.currentTimeMillis()
        if (existing == null) {
            val created = SkillEntity(
                slug = proposal.targetSlug,
                name = proposal.targetSlug.replace('_', ' ').replaceFirstChar { it.uppercase() },
                description = proposal.reason,
                permissionLevel = "L2",
                toolsCsv = "search_files",
                scriptContent = proposal.proposedScript,
                testSpecJson = proposal.proposedTestJson,
                version = 1,
                lastTestPassed = proposal.testPassed,
                lastTestSummary = proposal.testOutput.lines().firstOrNull(),
                updatedAt = now,
            )
            val id = skillDao.upsert(created)
            skillDao.insertVersion(
                SkillVersionEntity(
                    skillId = id,
                    version = 1,
                    scriptContent = created.scriptContent,
                    testSpecJson = created.testSpecJson,
                    diffText = proposal.diffText,
                    testSummary = created.lastTestSummary ?: "passed",
                )
            )
            SkillEngine.mirrorSkillToSandbox(sandbox.rootDir, created)
        } else {
            val nextVer = existing.version + 1
            val updated = existing.copy(
                scriptContent = proposal.proposedScript,
                testSpecJson = proposal.proposedTestJson,
                version = nextVer,
                lastTestPassed = proposal.testPassed,
                lastTestSummary = proposal.testOutput.lines().firstOrNull(),
                updatedAt = now,
            )
            skillDao.update(updated)
            skillDao.insertVersion(
                SkillVersionEntity(
                    skillId = existing.id,
                    version = nextVer,
                    scriptContent = updated.scriptContent,
                    testSpecJson = updated.testSpecJson,
                    diffText = proposal.diffText,
                    testSummary = updated.lastTestSummary ?: "passed",
                )
            )
            SkillEngine.mirrorSkillToSandbox(sandbox.rootDir, updated)
        }
        skillDao.updateProposal(proposal.copy(status = "APPROVED", resolvedAt = now))
        Result.success("Applied Lane A skill '${proposal.targetSlug}' with version bump.")
    }

    suspend fun rejectProposal(proposal: SkillProposalEntity) = withContext(Dispatchers.IO) {
        skillDao.updateProposal(proposal.copy(status = "REJECTED", resolvedAt = System.currentTimeMillis()))
    }

    suspend fun rollbackSkill(skill: SkillEntity): Result<String> = withContext(Dispatchers.IO) {
        val versions = skillDao.getVersions(skill.id)
        if (versions.size < 2) {
            return@withContext Result.failure(IllegalStateException("No previous version available to roll back."))
        }
        val prev = versions[1]
        val restored = skill.copy(
            scriptContent = prev.scriptContent,
            testSpecJson = prev.testSpecJson,
            version = prev.version,
            lastTestSummary = "rolled back to v${prev.version}",
            updatedAt = System.currentTimeMillis(),
        )
        skillDao.update(restored)
        SkillEngine.mirrorSkillToSandbox(sandbox.rootDir, restored)
        Result.success("Rolled back '${skill.slug}' to v${prev.version}.")
    }

    suspend fun verifyGroundedAnswer(
        proposedText: String,
        toolOutput: String?,
        sourceCitation: String,
        isLlmGenerated: Boolean,
    ) = TruthEngine.verifyResponse(
        proposedText = proposedText,
        toolOutput = toolOutput,
        sourceCitation = sourceCitation,
        isLlmGenerated = isLlmGenerated,
    )

    private fun buildMsg(
        title: String,
        body: String,
        tool: String,
        truth: TruthLabel,
        citation: String,
        level: PermissionLevel,
        pendingOps: Int = 0,
        role: String = "DETERMINISTIC",
        engine: String = EngineType.DETERMINISTIC_PLANNER.label,
    ) = CommandMessageEntity(
        role = role,
        title = title,
        body = body,
        toolsUsed = tool,
        permissionLevel = level.code,
        pendingOpsCount = pendingOps,
        truthLabel = truth.code,
        engineLabel = engine,
        sourceCitation = citation,
    )
}
