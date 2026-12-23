package com.example

import com.example.core.jarvis.CapabilityRegistry
import com.example.core.jarvis.DeterministicRouter
import com.example.core.jarvis.ActionGrounding
import com.example.core.jarvis.ChatPromptBuilder
import com.example.core.jarvis.CuriosityEngine
import com.example.domain.model.JarvisMemoryCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityHonestyTest {

    @Test
    fun capabilityRegistryAnswersTruthfullyWithoutInventingWebSearch() {
        val q1 = CapabilityRegistry.matchQuestion("what can you do for me")
        assertNotNull(q1)
        assertTrue(q1!!.body.contains("What I CAN do") || q1.body.contains("offline AI assistant"))

        val q2 = CapabilityRegistry.matchQuestion("can you search in web")
        assertNotNull(q2)
        assertTrue(q2!!.body.contains("zero INTERNET permission") || q2.body.contains("cannot search the web"))

        val q3 = CapabilityRegistry.matchQuestion("can you update yourself")
        assertNotNull(q3)
        assertTrue(q3!!.body.contains("approval-gated") || q3.body.contains("tap approval"))
    }

    @Test
    fun deterministicRouterRoutesDeviceFactsAndIdentity() {
        val r1 = DeterministicRouter.route("device model")
        assertNotNull(r1)
        assertEquals("device_model", r1?.tool)

        val r2 = DeterministicRouter.route("today's date")
        assertNotNull(r2)
        assertEquals("current_date", r2?.tool)

        val r3 = DeterministicRouter.route("tumi ke")
        assertNotNull(r3)
        assertEquals("assistant_identity", r3?.tool)

        val r4 = DeterministicRouter.route("ask me questions")
        assertNotNull(r4)
        assertEquals("curiosity_ask", r4?.tool)
    }

    @Test
    fun actionGroundingGuardBlocksFalseClaims() {
        val falseClaims = listOf(
            "I searched the web and found the latest news.",
            "I have turned on your smart home lights.",
            "I sent an email to your contact.",
            "Created by Anthropic, creators of Claude.",
        )
        for (claim in falseClaims) {
            val res = ActionGrounding.guardChatActionClaim(claim, hasToolReceipt = false)
            assertTrue("Should flag false claim: '$claim'", res.flagged)
        }
    }

    @Test
    fun chatPromptBuilderEnforcesOfflineSystemPrompt() {
        val built = ChatPromptBuilder.buildChatMlPrompt(
            userMessage = "Hello",
            history = emptyList(),
            memories = emptyList(),
        )
        assertTrue(built.prompt.contains("offline"))
    }
}
