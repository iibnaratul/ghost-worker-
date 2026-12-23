package com.example

import com.example.core.ai.LlmIntentParser
import com.example.core.jarvis.ChatPromptBuilder
import com.example.core.jarvis.ChatRouteType
import com.example.core.jarvis.ChatRouter
import com.example.core.jarvis.DeterministicRouter
import com.example.core.jarvis.ReflectionEngine
import com.example.core.jarvis.SkillEngine
import com.example.core.planner.AgentPlanner
import com.example.data.local.database.ActivityLogEntity
import com.example.data.local.database.CommandMessageEntity
import com.example.data.local.database.JarvisMemoryEntity
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.ModelRuntimeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRoutingTest {

    @Test
    fun `greetings smalltalk identity and general questions always route to CHAT`() {
        val cases = listOf(
            "hi",
            "hello",
            "hey",
            "assalamu alaikum",
            "salam",
            "ki khobor",
            "kemon acho?",
            "কেমন আছো?",
            "valo acho?",
            "tumi ke?",
            "tomar nam ki?",
            "ki koro?",
            "dhonnobad",
            "thanks",
            "bye",
            "good morning",
            "Bangladesh er rajdhani ki?",
        )
        cases.forEach { prompt ->
            val d = ChatRouter.classify(prompt)
            assertEquals("Expected CHAT for '$prompt', got ${d.type} (${d.reason})", ChatRouteType.CHAT, d.type)
        }

        assertEquals("banglish", ChatRouter.classify("ki khobor").language)
        assertEquals("banglish", ChatRouter.classify("kemon acho?").language)
        assertEquals("bn", ChatRouter.classify("কেমন আছো?").language)
        assertEquals("banglish", ChatRouter.classify("Bangladesh er rajdhani ki?").language)
    }

    @Test
    fun `explicit deterministic device and file commands stay DETERMINISTIC`() {
        val torch = ChatRouter.classify("torch on")
        assertEquals(ChatRouteType.DETERMINISTIC, torch.type)
        assertEquals("torch", torch.deterministicRoute?.tool)
        assertEquals("on", torch.deterministicRoute?.arg)

        val battery = ChatRouter.classify("battery koto")
        assertEquals(ChatRouteType.DETERMINISTIC, battery.type)
        assertEquals("device_status", battery.deterministicRoute?.tool)

        val dupes = ChatRouter.classify("find duplicate images")
        assertEquals(ChatRouteType.DETERMINISTIC, dupes.type)
        assertEquals("duplicate_report", dupes.deterministicRoute?.tool)

        val org = ChatRouter.classify("organize downloads")
        assertEquals(ChatRouteType.DETERMINISTIC, org.type)
        assertNotNull(org.plannerCommand)

        val term = ChatRouter.classify("sh ls")
        assertEquals(ChatRouteType.DETERMINISTIC, term.type)
        assertEquals("terminal_command", term.deterministicRoute?.tool)
    }

    @Test
    fun `memory save name intro and recall route to MEMORY accurately`() {
        val tea = ChatRouter.classify("remember that I like tea")
        assertEquals(ChatRouteType.MEMORY, tea.type)
        assertEquals("create_note", tea.deterministicRoute?.tool)

        val nameSave = ChatRouter.classify("amar nam Ratul")
        assertEquals(ChatRouteType.MEMORY, nameSave.type)
        assertEquals("owner_name", nameSave.memorySaveKey)
        assertEquals("Ratul", nameSave.memorySaveValue)
        assertEquals("PERSON", nameSave.memorySaveCategory)

        val nameRecall = ChatRouter.classify("amar nam ki")
        assertEquals(ChatRouteType.MEMORY, nameRecall.type)
        assertEquals("recall_memory", nameRecall.deterministicRoute?.tool)
        assertEquals("owner_name", nameRecall.deterministicRoute?.arg)

        val nameRecallQ = ChatRouter.classify("amar nam ki?")
        assertEquals(ChatRouteType.MEMORY, nameRecallQ.type)
        assertEquals("owner_name", nameRecallQ.deterministicRoute?.arg)

        val whatKnow = ChatRouter.classify("what do you know about me")
        assertEquals(ChatRouteType.MEMORY, whatKnow.type)
        assertEquals("recall_memory", whatKnow.deterministicRoute?.tool)

        // Ensure question phrase "amar nam ki?" is NEVER saved as a name
        assertNull(nameRecallQ.memorySaveValue)
    }

    @Test
    fun `ambiguous bare noun triggers CLARIFY and help triggers HELP only`() {
        val downloads = ChatRouter.classify("downloads")
        assertEquals(ChatRouteType.CLARIFY, downloads.type)
        assertNotNull(downloads.clarifyPrompt)
        assertTrue(downloads.clarifyPrompt!!.contains("Downloads", ignoreCase = true))

        val pdf = ChatRouter.classify("pdf")
        assertEquals(ChatRouteType.CLARIFY, pdf.type)

        // Bare "help" must route to HELP, not terminal_command
        assertNull(DeterministicRouter.route("help"))
        assertEquals(ChatRouteType.HELP, ChatRouter.classify("help").type)
        assertEquals(ChatRouteType.HELP, ChatRouter.classify("ki ki korte paro").type)

        // Planner fallback never dumps Supported commands
        val planner = AgentPlanner()
        val fallback = planner.planCommand("hi", emptyList(), emptyList(), emptyList(), emptyList())
        assertFalse(fallback.body.contains("Supported commands:"))
        assertFalse(fallback.body.contains("Could not extract search term"))

        val explicitHelp = planner.supportedCommandsHelp("en")
        assertTrue(explicitHelp.body.contains("Supported commands:"))
    }

    @Test
    fun `llm intent parser rejects vague pronouns like me and low confidence`() {
        assertNull(LlmIntentParser.parseAndValidate("""{"tool":"search_files","query":"me?"}"""))
        assertNull(LlmIntentParser.parseAndValidate("""{"tool":"search_index","query":"it"}"""))
        assertNull(LlmIntentParser.parseAndValidate("""{"tool":"search_index","query":""}"""))
        assertNull(LlmIntentParser.parseAndValidate("""{"tool":"open_app","query":"hi"}"""))
        assertNull(LlmIntentParser.parseAndValidate("""{"tool":"search_files","query":"invoice","confidence":0.4}"""))
        assertNull(LlmIntentParser.parseAndValidate("""{"tool":"search_files","query":"invoice","confidence":"low"}"""))
        assertNotNull(LlmIntentParser.parseAndValidate("""{"tool":"search_files","query":"invoice","confidence":0.9}"""))
    }

    @Test
    fun `chat prompt builder keeps short system prompt injects confirmed memory only and trims history`() {
        val baseTokens = ChatPromptBuilder.estimateTokens(ChatPromptBuilder.BASE_SYSTEM_PROMPT)
        assertTrue("Expected base system prompt < 60 tokens, got $baseTokens", baseTokens < 60)
        assertFalse(ChatPromptBuilder.BASE_SYSTEM_PROMPT.contains("find_duplicates"))
        assertFalse(ChatPromptBuilder.BASE_SYSTEM_PROMPT.contains("Schema:"))

        val memories = listOf(
            JarvisMemoryEntity(category = "PERSON", memoryKey = "owner_name", value = "Ratul", source = "owner command", truthLabel = "MEMORY"),
            JarvisMemoryEntity(category = "PREFERENCE", memoryKey = "tea", value = "likes green tea", source = "owner command", truthLabel = "MEMORY"),
            JarvisMemoryEntity(category = "PREFERENCE", memoryKey = "draft", value = "unconfirmed note", source = "unconfirmed curiosity", truthLabel = "GUESS"),
        )
        val history = (1..10).map { i ->
            CommandMessageEntity(
                role = if (i % 2 == 1) "USER" else "CHAT",
                body = "Turn message number $i with some conversation words to test trimming inside ctx budget.",
            )
        }
        val built = ChatPromptBuilder.buildChatMlPrompt(
            userMessage = "What is my tea preference?",
            history = history,
            memories = memories,
            contextLength = 512,
            reserveForReply = 200,
            languageHint = "en",
        )
        assertTrue(built.prompt.startsWith("<|im_start|>system\n"))
        assertTrue(built.prompt.endsWith("<|im_start|>assistant\n"))
        assertTrue(built.prompt.contains("Ratul"))
        assertTrue(built.prompt.contains("green tea"))
        assertFalse(built.prompt.contains("unconfirmed note"))
        assertTrue(built.memoryUsedKeys.contains("owner_name"))
        assertTrue(built.includedTurns <= ChatPromptBuilder.MAX_HISTORY_MESSAGES)
        assertTrue(built.totalEstimatedTokens <= 512 - 200 + 20)
    }

    @Test
    fun `reflection engine consumes ROUTE_FIX feedback logs into Lane A approval-gated proposal`() {
        val logs = listOf(
            ActivityLogEntity(
                stage = "REMEMBER",
                severity = "WARN",
                permissionLevel = "L1",
                actor = "ROUTE_FIX",
                message = "Wrong route flagged: 'ami valo achi' (DETERMINISTIC → CHAT)",
                detail = "input=ami valo achi|actual=DETERMINISTIC|expected=CHAT",
            )
        )
        val res = ReflectionEngine.runReflection(
            triggerSource = "MANUAL",
            logs = logs,
            commands = emptyList(),
            skills = SkillEngine.starterSkills(),
            modelState = ModelRuntimeState(status = ModelRuntimeStatus.READY_LOADED),
            rejectedSignatures = emptySet(),
            existingPendingSignatures = emptySet(),
        )
        val prop = res.newProposals.firstOrNull { it.targetSlug.startsWith("router_fix_") }
        assertNotNull(prop)
        assertEquals("LANE_A", prop!!.lane)
        assertTrue(prop.testPassed)
        assertTrue(prop.title.contains("CHAT"))
    }
}
