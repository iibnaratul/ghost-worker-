package com.example

import com.example.core.jarvis.ActionGrounding
import com.example.core.jarvis.ActionTaskState
import com.example.core.jarvis.CapabilityRegistry
import com.example.core.jarvis.ChatPromptBuilder
import com.example.core.jarvis.ChatRouteType
import com.example.core.jarvis.ChatRouter
import com.example.core.jarvis.SpeechTextSanitizer
import com.example.data.local.database.CommandMessageEntity
import com.example.data.local.database.JarvisMemoryEntity
import com.example.domain.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionVoiceTest {

    // ---- Capability Registry ----

    @Test
    fun `capability registry answers self improvement honestly in EN BN and Banglish`() {
        val en = CapabilityRegistry.matchQuestion("can you update yourself")
        assertNotNull(en)
        assertEquals("self_improve", en!!.capabilityId)
        assertTrue(en.body.contains("approval", ignoreCase = true))

        val bn = CapabilityRegistry.matchQuestion("নিজেকে আপডেট করতে পারো?")
        assertNotNull(bn)
        assertEquals("self_improve", bn!!.capabilityId)

        val banglish = CapabilityRegistry.matchQuestion("tumi nijeke update korte paro?")
        assertNotNull(banglish)
        assertEquals("self_improve", banglish!!.capabilityId)

        val route = ChatRouter.classify("can you update yourself")
        assertEquals(ChatRouteType.CAPABILITY, route.type)
    }

    @Test
    fun `capability registry covers voice organize offline and overview`() {
        assertEquals("voice", CapabilityRegistry.matchQuestion("can you speak bangla?")?.capabilityId)
        assertEquals("file_organize", CapabilityRegistry.matchQuestion("can you organize files?")?.capabilityId)
        assertEquals("offline", CapabilityRegistry.matchQuestion("are you offline?")?.capabilityId)
        assertEquals("overview", CapabilityRegistry.matchQuestion("what are your capabilities?")?.capabilityId)
        assertNull(CapabilityRegistry.matchQuestion("what is the capital of bangladesh?"))
    }

    // ---- Multi-turn Action Grounding ----

    @Test
    fun `multi turn organize flow combines folder and music category into one plan`() {
        val t1 = ActionGrounding.evaluateTurn("can you organise my file", ActionTaskState(), nowMs = 1000L)
        assertTrue(t1.handled)
        assertNotNull(t1.followUpPrompt)
        assertTrue(t1.nextState.isActive)

        val t2 = ActionGrounding.evaluateTurn("download folder", t1.nextState, nowMs = 2000L)
        assertTrue(t2.handled)
        assertNotNull(t2.followUpPrompt)
        assertEquals("Downloads", t2.nextState.folderHint)
        assertNull(t2.nextState.targetCategory)

        val t3 = ActionGrounding.evaluateTurn("separate all music", t2.nextState, nowMs = 3000L)
        assertTrue(t3.handled)
        assertNull(t3.followUpPrompt)
        assertEquals("Downloads", t3.executeOrganizeFolder)
        assertEquals(FileCategory.AUDIO, t3.executeOrganizeCategory)
        assertFalse(t3.nextState.isActive)
    }

    @Test
    fun `single turn separate all music in download folder triggers plan directly`() {
        val out = ActionGrounding.evaluateTurn("separate all music in download folder", ActionTaskState())
        assertTrue(out.handled)
        assertEquals("Downloads", out.executeOrganizeFolder)
        assertEquals(FileCategory.AUDIO, out.executeOrganizeCategory)
    }

    @Test
    fun `cancel clears pending multi turn organize state`() {
        val t1 = ActionGrounding.evaluateTurn("organise my files", ActionTaskState(), nowMs = 1000L)
        assertTrue(t1.nextState.isActive)
        val t2 = ActionGrounding.evaluateTurn("cancel", t1.nextState, nowMs = 2000L)
        assertTrue(t2.handled)
        assertFalse(t2.nextState.isActive)
        assertTrue(t2.followUpPrompt!!.contains("Cancelled", ignoreCase = true))
    }

    // ---- Post-generation Action-Claim Guard ----

    @Test
    fun `action claim guard blocks ungrounded promises and claims`() {
        val bad1 = ActionGrounding.guardChatActionClaim(
            "All files within the Downloads folder will be separated into a dedicated Music subfolder.",
            hasToolReceipt = false,
        )
        assertTrue(bad1.flagged)
        assertTrue(bad1.safeBody.contains("No tool ran", ignoreCase = true))

        val bad2 = ActionGrounding.guardChatActionClaim(
            "I have moved your 12 songs into Music.",
            hasToolReceipt = false,
        )
        assertTrue(bad2.flagged)

        val badBn = ActionGrounding.guardChatActionClaim(
            "আমি সব গান আলাদা করে দিয়েছি।",
            hasToolReceipt = false,
            language = "bn",
        )
        assertTrue(badBn.flagged)

        // Allowed when a real tool receipt exists
        val okWithReceipt = ActionGrounding.guardChatActionClaim(
            "I have moved your 12 songs into Music.",
            hasToolReceipt = true,
        )
        assertFalse(okWithReceipt.flagged)

        // Normal conversation is untouched
        val okChat = ActionGrounding.guardChatActionClaim(
            "Dhaka is the capital of Bangladesh.",
            hasToolReceipt = false,
        )
        assertFalse(okChat.flagged)
    }

    // ---- Natural Voice Sanitizer ----

    @Test
    fun `speech sanitizer strips noise expands units and formats decimals naturally`() {
        val raw = "[VERIFIED] **Free storage**: 136.4 GB at 10.5 tok/s, TTFT 929ms in SAF.\nSOURCE: Room index\nTOOLS: storage"
        val clean = SpeechTextSanitizer.sanitizeForSpeech(raw)
        assertFalse(clean.contains("VERIFIED"))
        assertFalse(clean.contains("SOURCE:"))
        assertFalse(clean.contains("TOOLS:"))
        assertFalse(clean.contains("**"))
        assertTrue(clean.contains("136 point 4 gigabytes"))
        assertTrue(clean.contains("tokens per second"))
        assertTrue(clean.contains("time to first token"))
        assertTrue(clean.contains("storage access"))
    }

    @Test
    fun `speech sanitizer splits EN and Bangla sentences and summarizes long text`() {
        val enChunks = SpeechTextSanitizer.splitIntoSentences("Hello there. How are you? Everything is 1.5 GB.")
        assertEquals(3, enChunks.size)

        val bnChunks = SpeechTextSanitizer.splitIntoSentences("নমস্কার। আমি জার্ভিস। আপনি কেমন আছেন?")
        assertEquals(3, bnChunks.size)

        val (done, tail) = SpeechTextSanitizer.popCompletedSentences("First sentence here. Partial tail")
        assertEquals(listOf("First sentence here."), done)
        assertEquals(" Partial tail", tail)

        val longText = "Sentence one is long enough to add up nicely. ".repeat(10)
        val summary = SpeechTextSanitizer.sanitizeForSpeech(longText, language = "banglish", summarizeIfLong = true)
        assertTrue(summary.endsWith("Baki details screen e ache."))
    }

    @Test
    fun `voice quality classifier grades HIGH NORMAL and ROBOTIC-FALLBACK honestly`() {
        assertEquals("HIGH", SpeechTextSanitizer.classifyVoiceQuality("en-us-x-sfg-local", 400, false).first)
        assertEquals("NORMAL", SpeechTextSanitizer.classifyVoiceQuality("en-us-x-tpd-network", 300, true).first)
        assertEquals("ROBOTIC-FALLBACK", SpeechTextSanitizer.classifyVoiceQuality("en-default", 200, false).first)
    }

    // ---- Context Hygiene ----

    @Test
    fun `chat prompt builder injects zero memories for generic questions and signals trimming`() {
        val mems = listOf(
            JarvisMemoryEntity(category = "FACT", memoryKey = "owner_name", value = "Aratul", source = "owner", truthLabel = "MEMORY"),
            JarvisMemoryEntity(category = "PREFERENCE", memoryKey = "preferred_language", value = "Banglish", source = "owner", truthLabel = "MEMORY"),
        )
        val generic = ChatPromptBuilder.buildChatMlPrompt(
            userMessage = "Bangladesh er rajdhani ki?",
            history = emptyList(),
            memories = mems,
            languageHint = "banglish",
            voiceOn = true,
        )
        assertTrue("Generic question should inject zero memories", generic.memoryUsedKeys.isEmpty())
        assertTrue(generic.prompt.contains("Spoken mode:"))

        val longHistory = (1..12).map { i ->
            CommandMessageEntity(id = i.toLong(), role = if (i % 2 == 0) "CHAT" else "USER", body = "Message number $i " + "word ".repeat(20))
        }
        val trimmed = ChatPromptBuilder.buildChatMlPrompt(
            userMessage = "tell me a joke",
            history = longHistory,
            memories = mems,
        )
        assertTrue(trimmed.contextTrimmed)
        assertTrue(trimmed.includedTurns <= ChatPromptBuilder.MAX_HISTORY_MESSAGES)
    }
}
