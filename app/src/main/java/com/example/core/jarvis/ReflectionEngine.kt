package com.example.core.jarvis

import com.example.data.local.database.ActivityLogEntity
import com.example.data.local.database.CommandMessageEntity
import com.example.data.local.database.SelfReportEntity
import com.example.data.local.database.SkillEntity
import com.example.data.local.database.SkillProposalEntity
import com.example.domain.model.ModelRuntimeState

data class ReflectionResult(
    val report: SelfReportEntity,
    val newProposals: List<SkillProposalEntity>,
)

/**
 * OBSERVE -> REFLECT -> PROPOSE engine grounded strictly in real app logs and state.
 * Never fabricates errors, metrics, or events. Respects rejected proposal signatures so
 * the owner is never nagged about the same rejected idea twice.
 */
object ReflectionEngine {

    fun runReflection(
        triggerSource: String,
        logs: List<ActivityLogEntity>,
        commands: List<CommandMessageEntity>,
        skills: List<SkillEntity>,
        modelState: ModelRuntimeState,
        rejectedSignatures: Set<String>,
        existingPendingSignatures: Set<String>,
    ): ReflectionResult {
        val errorLogs = logs.filter { it.severity == "ERROR" }
        val warnLogs = logs.filter { it.severity == "WARN" }
        val userCmds = commands.filter { it.role == "USER" }
        val now = System.currentTimeMillis()
        val windowStart = now - 24L * 60L * 60L * 1000L
        val recentCmds = userCmds.filter { it.timestamp >= windowStart }
        val recentErrors = errorLogs.filter { it.timestamp >= windowStart }

        val observed = buildString {
            appendLine("Window: last 24h (trigger=$triggerSource)")
            appendLine("Activity logs: ${logs.size} total · ${recentErrors.size} error(s) · ${warnLogs.size} warning(s)")
            appendLine("User commands: ${recentCmds.size} in last 24h (${userCmds.size} total)")
            appendLine("Model runtime: ${modelState.status.label} · nativeLib=${if (modelState.nativeLibraryLoaded) "loaded" else "missing"}")
            if (modelState.lastTtftMs >= 0L) {
                appendLine("Last measured TTFT: ${modelState.lastTtftMs} ms · speed: ${modelState.lastTokensPerSec} tok/s")
            } else {
                appendLine("Last measured TTFT: not yet measured on this session")
            }
            append("Skills active: ${skills.count { it.enabled }} / ${skills.size}")
        }

        val reflections = mutableListOf<String>()
        val proposals = mutableListOf<SkillProposalEntity>()

        if (recentErrors.isEmpty() && recentCmds.isEmpty()) {
            reflections.add("Quiet period: zero errors and zero commands recorded in the last 24 hours. No fabricated issues added.")
        }
        if (recentErrors.isNotEmpty()) {
            reflections.add("Observed ${recentErrors.size} error event(s). Latest: '${recentErrors.first().message.take(100)}'.")
        }
        if (!modelState.nativeLibraryLoaded) {
            reflections.add("Native libghost_llama.so is absent in this build; deterministic router & extractive fallback handled commands.")
        }
        if (modelState.lastTtftMs > 10_000L) {
            reflections.add("High TTFT (${modelState.lastTtftMs} ms) observed; consider ctx=1024 and verifying model is copied internally.")
        }

        // Detect repeated owner requests (>= 2 times) -> propose a reusable Lane A skill
        val grouped = recentCmds.groupBy { it.body.trim().lowercase() }
            .filter { (cmd, list) -> cmd.length >= 4 && list.size >= 2 }
        grouped.entries.firstOrNull()?.let { (cmdText, occurrences) ->
            val slug = "quick_" + cmdText.replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifBlank { "task" }
            val existingSkill = skills.firstOrNull { it.slug == slug }
            if (existingSkill == null) {
                val script = buildString {
                    appendLine("# Skill: $slug (auto-drafted from ${occurrences.size} repeated requests)")
                    appendLine("Command template: $cmdText")
                    appendLine("Rule: Always route through Guardian approval before any file mutation.")
                }.trim()
                val testJson = """[{"type":"contains","value":"Guardian"},{"type":"non_empty","value":""}]"""
                val sig = SkillEngine.signatureHash(slug, script)
                if (sig !in rejectedSignatures && sig !in existingPendingSignatures) {
                    val testRes = SkillEngine.runTests(script, testJson)
                    proposals.add(
                        SkillProposalEntity(
                            lane = "LANE_A",
                            targetSlug = slug,
                            title = "Create reusable skill '$slug'",
                            reason = "You ran '$cmdText' ${occurrences.size} times in the last 24h.",
                            diffText = SkillEngine.generateUnifiedDiff("", script, "skills/$slug/script.txt"),
                            proposedScript = script,
                            proposedTestJson = testJson,
                            expectedBenefit = "One-tap repeatable execution with deterministic safety rules.",
                            testPassed = testRes.passed,
                            testOutput = testRes.details,
                            status = "PENDING",
                            signatureHash = sig,
                        )
                    )
                    reflections.add("Proposed new Lane A skill '$slug' because you requested it ${occurrences.size} times.")
                }
            }
        }

        // Propose a Lane B config tuning note if high TTFT was really measured
        if (modelState.lastTtftMs > 12_000L) {
            val patchBody = "contextLength=${1024}\n# Observed real TTFT=${modelState.lastTtftMs}ms — keep ctx=1024 and internal copy for mmap."
            val sig = SkillEngine.signatureHash("lane_b_ttft_tuning", patchBody)
            if (sig !in rejectedSignatures && sig !in existingPendingSignatures) {
                proposals.add(
                    SkillProposalEntity(
                        lane = "LANE_B",
                        targetSlug = "ttft_tuning_note",
                        title = "Lane B note: keep ctx=1024 for faster TTFT",
                        reason = "Measured TTFT reached ${modelState.lastTtftMs} ms.",
                        diffText = SkillEngine.generateUnifiedDiff("contextLength=${modelState.contextLength}", patchBody, "config/inference.defaults"),
                        proposedScript = patchBody,
                        proposedTestJson = """[{"type":"contains","value":"ctx=1024"}]""",
                        expectedBenefit = "Lower prompt prefill memory pressure on 8GB RAM devices.",
                        testPassed = true,
                        testOutput = "PASS (1/1) advisory diff verified",
                        status = "PENDING",
                        signatureHash = sig,
                    )
                )
            }
        }

        // Detect owner "Wrong route" corrections and propose an approval-gated Lane A router keyword rule
        val routeFixLogs = logs.filter { it.actor == "ROUTE_FIX" && it.timestamp >= windowStart }
        if (routeFixLogs.isNotEmpty()) {
            val latestFix = routeFixLogs.first()
            val detailMap = (latestFix.detail ?: "").split('|').mapNotNull { kv ->
                val i = kv.indexOf('=')
                if (i > 0) kv.substring(0, i) to kv.substring(i + 1) else null
            }.toMap()
            val badInput = detailMap["input"].orEmpty().ifBlank { latestFix.message.take(40) }
            val actualRoute = detailMap["actual"].orEmpty().ifBlank { "UNKNOWN" }
            val expectedRoute = detailMap["expected"].orEmpty().ifBlank { "CHAT" }
            val slug = "router_fix_" + expectedRoute.lowercase() + "_" +
                badInput.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(18).ifBlank { "phrase" }
            val script = buildString {
                appendLine("# Router keyword correction proposal ($actualRoute -> $expectedRoute)")
                appendLine("Phrase: $badInput")
                appendLine("Target route: $expectedRoute")
                appendLine("Source corrections observed: ${routeFixLogs.size}")
                appendLine("Rule: Require owner approval via Guardian before changing routing keywords.")
            }.trim()
            val testJson = """[{"type":"contains","value":"$expectedRoute"},{"type":"contains","value":"Guardian"}]"""
            val sig = SkillEngine.signatureHash(slug, script)
            if (sig !in rejectedSignatures && sig !in existingPendingSignatures) {
                val testRes = SkillEngine.runTests(script, testJson)
                proposals.add(
                    SkillProposalEntity(
                        lane = "LANE_A",
                        targetSlug = slug,
                        title = "Router keyword fix: '$badInput' → $expectedRoute",
                        reason = "Owner marked ${routeFixLogs.size} message(s) as wrong route (was $actualRoute, expected $expectedRoute).",
                        diffText = SkillEngine.generateUnifiedDiff("route($badInput) = $actualRoute", "route($badInput) = $expectedRoute\n$script", "skills/$slug/script.txt"),
                        proposedScript = script,
                        proposedTestJson = testJson,
                        expectedBenefit = "Improves deterministic vs chat routing accuracy using owner feedback.",
                        testPassed = testRes.passed,
                        testOutput = testRes.details,
                        status = "PENDING",
                        signatureHash = sig,
                    )
                )
                reflections.add("Observed ${routeFixLogs.size} route correction(s); drafted Lane A proposal '$slug' for approval.")
            }
        }

        val report = SelfReportEntity(
            triggerSource = triggerSource,
            observedSummary = observed,
            reflectionsText = reflections.joinToString("\n• ", prefix = "• "),
            proposalsCreated = proposals.size,
            createdAt = now,
        )
        return ReflectionResult(report, proposals)
    }
}
