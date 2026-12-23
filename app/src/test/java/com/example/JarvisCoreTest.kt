package com.example

import com.example.core.ai.LlmIntentParser
import com.example.core.jarvis.CuriosityEngine
import com.example.core.jarvis.DeterministicRouter
import com.example.core.jarvis.ReflectionEngine
import com.example.core.jarvis.SandboxTerminalRunner
import com.example.core.jarvis.SandboxWorkspace
import com.example.core.jarvis.SkillEngine
import com.example.data.local.database.CommandMessageEntity
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.ModelRuntimeStatus
import com.example.domain.model.TruthEngine
import com.example.domain.model.TruthLabel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class JarvisCoreTest {

    @Test
    fun `truth engine verifies grounded output and downgrades ungrounded llm numbers`() {
        val verified = TruthEngine.verifyResponse(
            proposedText = "Battery is 82% and charging.",
            toolOutput = "battery=82 charging=true",
            sourceCitation = "BatteryManager",
            isLlmGenerated = false,
        )
        assertEquals(TruthLabel.VERIFIED, verified.label)

        val mem = TruthEngine.verifyResponse(
            proposedText = "You prefer Bangla replies.",
            toolOutput = null,
            sourceCitation = "Room jarvis_memories",
            isFromMemory = true,
        )
        assertEquals(TruthLabel.MEMORY, mem.label)

        val hallucinated = TruthEngine.verifyResponse(
            proposedText = "You have 999 GB free storage.",
            toolOutput = "Free internal storage: 120 GB",
            sourceCitation = "StatFs",
            isLlmGenerated = true,
        )
        assertEquals(TruthLabel.INFERENCE, hallucinated.label)
        assertTrue(hallucinated.downgraded)
        assertTrue(hallucinated.body.contains("999"))

        val blank = TruthEngine.verifyResponse("", null, "")
        assertEquals(TruthLabel.DONT_KNOW, blank.label)
    }

    @Test
    fun `deterministic router handles EN BN and Banglish without LLM`() {
        assertEquals("torch", DeterministicRouter.route("torch on")?.tool)
        assertEquals("off", DeterministicRouter.route("টর্চ বন্ধ করো")?.arg)
        assertEquals("open_app", DeterministicRouter.route("open Calculator")?.tool)
        assertEquals("open_app", DeterministicRouter.route("YouTube kholo")?.tool)
        assertEquals("07:30", DeterministicRouter.route("set alarm 7:30 am")?.arg)
        assertEquals("19:00", DeterministicRouter.route("অ্যালার্ম ৭:০০ pm")?.arg)
        assertEquals("set_reminder", DeterministicRouter.route("remind me call Alice")?.tool)
        assertEquals("create_note", DeterministicRouter.route("remember that I prefer short answers")?.tool)
        assertEquals("recall_memory", DeterministicRouter.route("আমার সম্পর্কে কী জানো")?.tool)
        assertEquals("device_status", DeterministicRouter.route("battery status")?.tool)
        assertEquals("device_status", DeterministicRouter.route("ram koto")?.tool)
        assertEquals("storage_report", DeterministicRouter.route("জায়গা কত আছে")?.tool)
        assertEquals("duplicate_report", DeterministicRouter.route("duplicate image")?.tool)
        assertEquals("daily_brief", DeterministicRouter.route("daily brief")?.tool)
        assertEquals("health_check", DeterministicRouter.route("health check")?.tool)
        assertEquals("search_files", DeterministicRouter.route("find invoice")?.tool)
        assertEquals("terminal_command", DeterministicRouter.route("ls")?.tool)
        assertNull(DeterministicRouter.route("Tell me a philosophical story about autumn."))
    }

    @Test
    fun `llm intent parser supports new jarvis tools and rejects unknown or shell`() {
        assertEquals("torch", LlmIntentParser.parseAndValidate("""{"tool":"torch","query":"on"}""")?.tool)
        assertEquals("device_status", LlmIntentParser.parseAndValidate("""{"tool":"device_status"}""")?.tool)
        assertEquals("recall_memory", LlmIntentParser.parseAndValidate("""{"tool":"recall_memory"}""")?.tool)
        assertNull(LlmIntentParser.parseAndValidate("""{"tool":"unknown"}"""))
        assertNull(LlmIntentParser.parseAndValidate("""{"tool":"run_bash","query":"ls"}"""))
    }

    @Test
    fun `skill engine builds unified diff and blocks failing sandbox tests`() {
        val diff = SkillEngine.generateUnifiedDiff("line1\nline2", "line1\nline2\nline3", "skills/demo/script.txt")
        assertTrue(diff.contains("--- a/skills/demo/script.txt"))
        assertTrue(diff.contains("+++ b/skills/demo/script.txt"))
        assertTrue(diff.contains("+line3"))

        val starter = SkillEngine.starterSkills().first()
        val pass = SkillEngine.runTests(starter.scriptContent, starter.testSpecJson)
        assertTrue(pass.passed)

        val fail = SkillEngine.runTests("bad script with rm -rf /", starter.testSpecJson)
        assertFalse(fail.passed)
        assertTrue(fail.details.contains("BLOCKED"))
    }

    @Test
    fun `sandbox terminal blocks traversal and dangerous commands and runs safe builtins`() = runTest {
        val root = Files.createTempDirectory("ghost_sandbox_test").toFile()
        try {
            SandboxWorkspace.ensureLayout(root)
            File(root, "scratch/hello.txt").writeText("abc")

            assertNull(SandboxWorkspace.resolveConfined(root, "../outside.txt"))
            assertNull(SandboxWorkspace.resolveConfined(root, "%2e%2e/secret.txt"))
            assertNotNull(SandboxWorkspace.resolveConfined(root, "scratch/hello.txt"))

            val okLs = SandboxTerminalRunner.execute(root, "ls scratch")
            assertEquals("OK", okLs.status)
            assertTrue(okLs.output.contains("hello.txt"))

            val okHash = SandboxTerminalRunner.execute(root, "hash scratch/hello.txt")
            assertEquals("OK", okHash.status)
            assertTrue(okHash.output.contains("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"))

            val blockedRm = SandboxTerminalRunner.execute(root, "rm -rf scratch")
            assertEquals("BLOCKED_APPROVAL", blockedRm.status)
            assertEquals("rm -rf scratch", blockedRm.requiresApprovalCommand)

            val blockedCurl = SandboxTerminalRunner.execute(root, "curl https://example.com")
            assertEquals("BLOCKED_APPROVAL", blockedCurl.status)

            val blockedTermux = SandboxTerminalRunner.execute(root, "termux pkg install python")
            assertEquals("BLOCKED_APPROVAL", blockedTermux.status)

            val skills = SkillEngine.starterSkills()
            val runSkill = SandboxTerminalRunner.execute(root, "run-skill duplicate_audit", skills = skills)
            assertEquals("OK", runSkill.status)
            assertTrue(runSkill.output.contains("SHA-256"))

            val testSkill = SandboxTerminalRunner.execute(root, "test-skill storage_health", skills = skills)
            assertEquals("OK", testSkill.status)
            assertTrue(testSkill.output.contains("PASS"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `curiosity engine returns one question and respects known and skipped keys`() {
        val q1 = CuriosityEngine.nextQuestion(emptySet(), emptySet())
        assertNotNull(q1)
        val q2 = CuriosityEngine.nextQuestion(setOf(q1!!.memoryKey), emptySet())
        assertNotNull(q2)
        assertTrue(q1.memoryKey != q2!!.memoryKey)
        val none = CuriosityEngine.nextQuestion(
            setOf("preferred_language", "primary_focus", "brief_priority", "owner_name", "work_style"),
            emptySet(),
        )
        assertNull(none)
    }

    @Test
    fun `reflection engine reports honestly on quiet logs and respects rejected proposals`() {
        val quiet = ReflectionEngine.runReflection(
            triggerSource = "MANUAL",
            logs = emptyList(),
            commands = emptyList(),
            skills = SkillEngine.starterSkills(),
            modelState = ModelRuntimeState(status = ModelRuntimeStatus.MISSING_NATIVE_LIB),
            rejectedSignatures = emptySet(),
            existingPendingSignatures = emptySet(),
        )
        assertTrue(quiet.report.reflectionsText.contains("Quiet period"))
        assertTrue(quiet.newProposals.isEmpty())

        val repeated = listOf(
            CommandMessageEntity(role = "USER", body = "Check duplicate photos"),
            CommandMessageEntity(role = "USER", body = "Check duplicate photos"),
        )
        val proposed = ReflectionEngine.runReflection(
            triggerSource = "MANUAL",
            logs = emptyList(),
            commands = repeated,
            skills = SkillEngine.starterSkills(),
            modelState = ModelRuntimeState(status = ModelRuntimeStatus.MISSING_NATIVE_LIB),
            rejectedSignatures = emptySet(),
            existingPendingSignatures = emptySet(),
        )
        assertEquals(1, proposed.newProposals.size)
        val sig = proposed.newProposals.first().signatureHash

        val suppressed = ReflectionEngine.runReflection(
            triggerSource = "MANUAL",
            logs = emptyList(),
            commands = repeated,
            skills = SkillEngine.starterSkills(),
            modelState = ModelRuntimeState(status = ModelRuntimeStatus.MISSING_NATIVE_LIB),
            rejectedSignatures = setOf(sig),
            existingPendingSignatures = emptySet(),
        )
        assertTrue(suppressed.newProposals.isEmpty())
    }
}
