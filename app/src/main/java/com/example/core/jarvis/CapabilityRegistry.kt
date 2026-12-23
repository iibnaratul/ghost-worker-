package com.example.core.jarvis

import java.util.Locale

data class CapabilityEntry(
    val id: String,
    val title: String,
    val description: String,
    val requiresApproval: Boolean,
    val status: String = "ACTIVE",
)

data class CapabilityAnswer(
    val capabilityId: String,
    val title: String,
    val body: String,
    val citation: String,
)

/**
 * Deterministic single source of truth for GHOST//WORKER's real capabilities.
 * Prevents the small local LLM from falsely denying or inventing features
 * (e.g., claiming it cannot update itself when the approval-gated skill loop exists).
 */
object CapabilityRegistry {

    val capabilities: List<CapabilityEntry> = listOf(
        CapabilityEntry("chat", "Offline Local Chat", "Streams conversational replies from local GGUF (Qwen2.5-1.5B via llama.cpp).", false),
        CapabilityEntry("memory", "Confirmed Local Memory", "Saves and recalls owner facts/preferences in Room with source & date.", false),
        CapabilityEntry("device", "Device Controls", "Torch on/off, app launcher, alarm intent, local reminders, battery & RAM status.", false),
        CapabilityEntry("file_organize", "SAF File Organize", "Authorizes folders via SAF, scans real counts, plans moves (e.g. Music/), executes after tap approval, verifies counts, offers undo where SAF permits.", true),
        CapabilityEntry("duplicates", "SHA-256 Duplicate Detection", "Finds exact duplicate files by hash and queues L4 double-confirmed delete proposals.", true),
        CapabilityEntry("terminal", "Sandbox Terminal", "Runs allow-listed read/inspection commands inside app sandbox; queues mutating commands for approval.", true),
        CapabilityEntry("self_improve", "Approval-Gated Self-Improvement", "Reflects on logs & route feedback, drafts Lane A skill edits with unified diffs & sandbox tests, and exports Lane B code patches for CI review. Owner must approve before anything applies.", true),
        CapabilityEntry("voice", "Voice (TTS + Push-to-Talk STT)", "Reads replies aloud with Android TTS (voice audition, rate/pitch, sentence pauses) and accepts push-to-talk STT only when on-device recognition is available.", false),
        CapabilityEntry("offline", "Strictly Offline Privacy", "Zero INTERNET permission, zero cloud AI, zero silent deletes or overwrites.", false),
    )

    fun matchQuestion(rawInput: String): CapabilityAnswer? {
        val text = rawInput.trim()
        if (text.isBlank()) return null
        val lower = text.lowercase(Locale.US)
        val lang = DeterministicRouter.detectLanguage(text)

        // 1. Self-update / self-improvement questions
        val asksSelfUpdate = containsAny(
            lower,
            "update yourself", "upgrade yourself", "improve yourself", "modify yourself",
            "edit yourself", "self update", "self-update", "self improve", "self-improve",
            "can you learn", "do you learn", "update your code", "change your code",
            "nijeke update", "nijeke improve", "update korte paro", "নিজেকে আপডেট", "নিজেকে উন্নত",
        )
        if (asksSelfUpdate) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ, অনুমোদন-ভিত্তিক ভাবে পারি। আমি নিজের লগ ও আপনার ফিডব্যাক দেখে নতুন স্কিল উন্নতির প্রস্তাব (Lane A diff + sandbox test) এবং কোড প্যাচ (Lane B) তৈরি করতে পারি। আপনার অ্যাপ্রুভাল ছাড়া কোনো কিছুই স্বয়ংক্রিয়ভাবে ইনস্টল বা পরিবর্তিত হয় না। Skills বা Self-Report স্ক্রিন থেকে এটি দেখতে পারবেন।"
                "banglish" -> "Hya, approval-gated bhabe pari. Ami log ar tomar feedback dekhe Lane A skill improvement (diff + sandbox test) ar Lane B code patch propose korte pari. Tomar approval chara kichui auto-apply hoy na. Skills ba Self-Report tab e dekhte parbe."
                else -> "Yes — with your approval. I can propose Lane A skill improvements (unified diffs with sandbox tests) and export Lane B code patches for CI review. Nothing auto-applies or overwrites itself without your tap approval. Check Skills or Self-Report."
            }
            return CapabilityAnswer(
                capabilityId = "self_improve",
                title = "CAPABILITY // SELF-IMPROVEMENT",
                body = body,
                citation = "CapabilityRegistry (ReflectionEngine + SkillEngine)",
            )
        }

        // 2. Voice / speech questions
        val asksVoice = containsAny(
            lower,
            "can you speak", "can you talk", "do you have voice", "voice support",
            "read aloud", "can you listen", "hear me", "bangla bolte paro",
            "kotha bolte paro", "kotha shunte paro", "কথা বলতে পারো", "কথা শুনতে পারো",
        )
        if (asksVoice) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ। Android TTS দিয়ে উত্তর পড়ে শোনাতে পারি (Config-এ ভয়েস নির্বাচন, রেট ও পিচ আছে; বাংলা ভয়েস না থাকলে স্পষ্টভাবে জানাই)। আর মাইক বাটন দিয়ে পুশ-টু-টক ব্যবহার করা যায় যদি ডিভাইসে অন-ডিভাইস STT থাকে। ইন্টারনেট অনুমতি নেই।"
                "banglish" -> "Hya. Android TTS diye uttor pore shonate pari (Config e voice audition, rate, pitch ache; Bangla voice missing hole clearly bolbo). Push-to-talk mic kaj kore shudhu on-device STT available hole — zero internet permission."
                else -> "Yes. I speak replies via Android TTS with voice audition, rate/pitch controls, and honest Bangla voice availability checks. Push-to-talk STT works only when your OS reports on-device recognition available (zero INTERNET permission)."
            }
            return CapabilityAnswer(
                capabilityId = "voice",
                title = "CAPABILITY // VOICE",
                body = body,
                citation = "CapabilityRegistry (VoiceBridge TTS/STT)",
            )
        }

        // 3. File organization capabilities (general capability questions only; specific requests like "organise my file" go to ActionGrounding)
        val asksFileCap = containsAny(
            lower,
            "can you organize files", "can you organise files", "can you move files", "can you sort files",
            "are you able to organize", "are you able to organise", "file guchate paro", "ফাইল গোছাতে পারো",
        ) && !containsAny(lower, "my file", "download", "music", "song", "photo", "video", "pdf")
        if (asksFileCap) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ, নিরাপদ SAF প্রক্রিয়ায় পারি। প্রথমে ফোল্ডার অনুমোদন ও স্ক্যান করি, আসল ফাইল সংখ্যা দেখাই, এরপর প্ল্যান তৈরি করি। আপনি অনুমোদন করলেই কেবল ফাইল সরানো হয় এবং শেষে রসিদ (receipt) ও সম্ভব হলে আনডু দিই।"
                "banglish" -> "Hya, safe SAF pipeline e pari. Age folder authorize o scan kore real count dekhabo, tarpor exact file plan banabo. Tumi approve korlei move hobe, ar sheshe verify kore receipt + SAF undo dibo."
                else -> "Yes, safely through SAF. I first check folder authorization and scan real counts, build an exact move plan, wait for your approval, execute deterministically, verify before/after counts, and provide a receipt (with undo where SAF permits)."
            }
            return CapabilityAnswer(
                capabilityId = "file_organize",
                title = "CAPABILITY // FILE ORGANIZE",
                body = body,
                citation = "CapabilityRegistry (SafFileScanner + Guardian)",
            )
        }

        // 4. Offline / cloud / internet honesty
        val asksOffline = containsAny(
            lower,
            "are you offline", "do you use internet", "use the internet", "use cloud",
            "send data", "internet lage", "offline naki", "ইন্টারনেট লাগে", "অফলাইন নাকি",
        )
        if (asksOffline) {
            val body = when (lang) {
                "bn" -> "সম্পূর্ণ অফলাইন। এই অ্যাপে কোনো INTERNET permission নেই, কোনো ক্লাউড AI বা সার্ভারে আপনার ডেটা পাঠানো হয় না।"
                "banglish" -> "Puro offline. Ei app e kono INTERNET permission nei, kono cloud AI ba server e data jay na."
                else -> "Strictly offline. This app has zero INTERNET permission and sends zero data to cloud AI or external servers."
            }
            return CapabilityAnswer(
                capabilityId = "offline",
                title = "CAPABILITY // OFFLINE PRIVACY",
                body = body,
                citation = "CapabilityRegistry (AndroidManifest zero INTERNET)",
            )
        }

        // 5. General capabilities question
        val asksOverview = containsAny(
            lower,
            "what are your capabilities", "what can you really do", "your features",
            "tomar feature ki", "ki korte parbe", "তোমার ফিচার কী",
        )
        if (asksOverview) {
            val body = capabilities.joinToString("\n") { c ->
                val gate = if (c.requiresApproval) " [approval-gated]" else ""
                "• ${c.title}$gate — ${c.description}"
            }
            return CapabilityAnswer(
                capabilityId = "overview",
                title = "CAPABILITY // REGISTRY",
                body = body,
                citation = "CapabilityRegistry (${capabilities.size} verified modules)",
            )
        }

        return null
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
