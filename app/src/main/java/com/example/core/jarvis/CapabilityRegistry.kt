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
    val actionTool: String? = null,
)

/**
 * Deterministic single source of truth for GHOST//WORKER's real capabilities.
 * Prevents the small local LLM from falsely denying or inventing features
 * (e.g., web search, smart home, or self-update capabilities).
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

        // 1. Web search / internet capability questions (CANNOT)
        val asksWeb = containsAny(
            lower,
            "search in web", "search web", "search internet", "browse internet", "browsing",
            "online search", "google search", "live news", "real-time", "weather today",
            "tumi ki internet", "internet use", "web search", "online a khujte",
        )
        if (asksWeb) {
            val body = when (lang) {
                "bn" -> "না, আমি ইন্টারনেট বা ওয়েব সার্চ করতে পারি না কারণ এই অ্যাপে কোনো INTERNET permission নেই। তবে আমি আপনার ফোনের ফাইল, ডকুমেন্ট, বা লোকাল মেমোরি সার্চ করতে পারি। nearest alternative: ফোন বা ফোল্ডারে ফাইল সার্চ করুন।"
                "banglish" -> "Na, ami internet ba web search korte pari na karon ei app e kono INTERNET permission nei. Kintu ami tomar phone er file, document, ba local memory search korte pari."
                else -> "No, I cannot search the web or browse the internet because this app has zero INTERNET permission. Nearest alternative: I can search your local files, indexed documents, and saved memories instantly."
            }
            return CapabilityAnswer(
                capabilityId = "web_search",
                title = "CAPABILITY // WEB SEARCH (OFFLINE)",
                body = body,
                citation = "CapabilityRegistry (Zero Internet Privacy Guarantee)",
            )
        }
        // File organize capability
        val asksOrganize = containsAny(lower, "organize files", "organise files", "organize file", "organise file", "file organize", "file organise", "separate files", "file alada", "fiel organize", "can you organize")
        if (asksOrganize) {
            val body = when (lang) {
                "bn" -> "আমি SAF ফোল্ডারের মাধ্যমে ফাইল (যেমন গান, ছবি, ভিডিও) আলাদা বা অর্গানাইজ করতে পারি। প্রথমে ফোল্ডার ও ফাইল টাইপ সিলেক্ট করতে হবে এবং আপনার ট্যাপ অনুমোদন ছাড়া কিছু মুভ হয় না।"
                "banglish" -> "Ami SAF folder diye file (music, image, video) organize korte pari. Tomar tap approval chara kichui move hoy na."
                else -> "I can SAF-authorize folders and organize files (music, images, videos, docs) into subfolders with your tap approval."
            }
            return CapabilityAnswer(
                capabilityId = "file_organize",
                title = "CAPABILITY // FILE ORGANISE",
                body = body,
                citation = "CapabilityRegistry (SafOrganizer)",
                actionTool = "open_files",
            )
        }
        // Offline privacy capability
        val asksOffline = containsAny(lower, "are you offline", "offline mode", "private", "internet", "কোন ইন্টারনেট", "offline ki")
        if (asksOffline) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ, আমি ১০০% অফলাইন। এই অ্যাপের কোনো INTERNET permission নেই। আপনার চ্যাট, মেমোরি ও ফাইল স্ক্যান সম্পূর্ণ ডিভাইসের ভেতরে থাকে।"
                "banglish" -> "Hya, ami 100% offline. Ei app er kono INTERNET permission nei. Sob data device er bhitore thake."
                else -> "Yes, I am 100% offline with zero INTERNET permission. All chat, memory, and file scans remain strictly on-device."
            }
            return CapabilityAnswer(
                capabilityId = "offline",
                title = "CAPABILITY // STRICTLY OFFLINE",
                body = body,
                citation = "CapabilityRegistry (PrivacyGuard)",
            )
        }

        // 2. Terminal capability / execution questions
        val asksTerminal = containsAny(
            lower,
            "run your terminal", "terminal chalate paro", "terminal command", "run terminal",
            "sandbox terminal", "use terminal",
        )
        if (asksTerminal) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ! আমার একটি স্যান্ডবক্স টার্মিনাল মডিউল আছে যা অনুমোদিত কমান্ড (ls, pwd, grep ইত্যাদি) চালাতে পারে এবং মিউটেটিং কমান্ডের জন্য অনুমোদন নেয়।"
                "banglish" -> "Hya! Amar ekta sandbox terminal module ache ja allow-listed command run korte pare ar mutating command er jonno approval queue banay."
                else -> "Yes! I have a Sandbox Terminal module that runs allow-listed inspection commands and queues mutating terminal operations for L3/L4 approval."
            }
            return CapabilityAnswer(
                capabilityId = "terminal",
                title = "CAPABILITY // SANDBOX TERMINAL",
                body = body,
                citation = "CapabilityRegistry (SandboxTerminalRunner)",
                actionTool = "open_terminal",
            )
        }

        // 3. Skills / update skills questions
        val asksSkills = containsAny(
            lower,
            "show skills", "update your skills", "what skills", "list skills",
            "skils gulo", "skill dekhaw",
        )
        if (asksSkills) {
            val body = when (lang) {
                "bn" -> "আমার কাছে বেশ কিছু লোকাল স্কিল নিবন্ধিত আছে (যেমন file_scanner, memory_curator, self_reflector)। আপনি Skills স্ক্রিন থেকে এগুলো দেখতে ও অনুমোদন-ভিত্তিক এডিট প্রপোজ করতে পারেন।"
                "banglish" -> "Amar kase kichu local skill registered ache. Tumi Skills tab theke egulo dekhte ar approval-gated edit propose korte paro."
                else -> "I have built-in skills registered (file_scanner, memory_curator, self_reflector). You can view and propose approval-gated skill edits from the Skills screen."
            }
            return CapabilityAnswer(
                capabilityId = "skills",
                title = "CAPABILITY // REGISTERED SKILLS",
                body = body,
                citation = "CapabilityRegistry (SkillEngine)",
                actionTool = "open_skills",
            )
        }

        // 4. Self-update / self-improvement questions
        val asksSelfUpdate = containsAny(
            lower,
            "update yourself", "upgrade yourself", "improve yourself", "modify yourself",
            "edit yourself", "self update", "self-update", "self improve", "self-improve",
            "can you learn", "do you learn", "update your code", "change your code", "what you can di",
            "update your self code", "update by self", "add your capability", "nijeke update",
            "nijeke improve", "update korte paro", "নিজেকে আপডেট", "নিজেকে উন্নত",
        )
        if (asksSelfUpdate) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ, অনুমোদন-ভিত্তিক ভাবে পারি। আমি নিজের লগ ও ফিডব্যাক দেখে স্কিল উন্নতির প্রস্তাব (diff + sandbox test) তৈরি করতে পারি। আপনার ট্যাপ অনুমোদন ছাড়া কিছু বদলায় না।"
                "banglish" -> "Hya, approval-gated bhabe pari. Log ar feedback dekhe skill improvement propose korte pari. Tomar tap approval chara kichui change hoy na."
                else -> "Yes, with your tap approval. I can propose skill improvements (diff + sandbox test) from logs and feedback. Nothing auto-applies without your approval."
            }
            return CapabilityAnswer(
                capabilityId = "self_improve",
                title = "CAPABILITY // SELF-IMPROVEMENT",
                body = body,
                citation = "CapabilityRegistry (ReflectionEngine + SkillEngine)",
                actionTool = "open_skills",
            )
        }

        // 5. Voice / speech questions
        val asksVoice = containsAny(
            lower,
            "can you speak", "can you talk", "do you have voice", "voice support",
            "read aloud", "can you listen", "hear me", "bangla bolte paro",
            "kotha bolte paro", "kotha shunte paro", "কথা বলতে পারো", "কথা শুনতে পারো",
        )
        if (asksVoice) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ। Android TTS দিয়ে উত্তর পড়ে শোনাতে পারি (Config-এ ভয়েস নির্বাচন, রেট ও পিচ আছে)। পুশ-টু-টক STT অন-ডিভাইস উপলব্ধ থাকলে কাজ করে। ইন্টারনেট অনুমতি নেই।"
                "banglish" -> "Hya. Android TTS diye uttor pore shonate pari (Config e voice audition, rate, pitch ache). Push-to-talk STT on-device available hole kaj kore."
                else -> "Yes. I speak replies via Android TTS with voice audition, rate/pitch controls, and push-to-talk on-device STT (zero INTERNET permission)."
            }
            return CapabilityAnswer(
                capabilityId = "voice",
                title = "CAPABILITY // VOICE",
                body = body,
                citation = "CapabilityRegistry (VoiceBridge TTS/STT)",
            )
        }

        // 6. General capabilities / what can you do questions ("what can you do for me", "ki ki korte paro", etc.)
        val asksGeneral = containsAny(
            lower,
            "what can you do", "what can you do for me", "ki ki korte paro", "tomar kaj ki",
            "what are your capabilities", "what can you really do", "your features",
            "tomar feature ki", "ki korte parbe", "কী কী করতে পারো", "কি কি করতে পারো", "features", "help",
        )
        if (asksGeneral) {
            val body = when (lang) {
                "bn" -> "আমি আপনার অফলাইন AI সহকারী। আমি যা করতে পারি:\n• লোকাল GGUF চ্যাট ও কনফার্মড মেমোরি\n• ডিভাইস তথ্য, ব্যাটারি, স্টোরেজ, টর্চ ও রিমাইন্ডার\n• SAF ফোল্ডার স্ক্যান ও ফাইল অর্গানাইজ (অনুমোদন সাপেক্ষে)\n• SHA-256 ডুপ্লিকেট ডিটেকশন ও আনডু\n• ভয়েস TTS ও পুশ-টু-টক\n\nযা পারি না: ইন্টারনেট/ওয়েব সার্চ, স্মার্ট-হোম কন্ট্রোল, বা ইন্টারনেট রিয়েল-টাইম ডেটা।"
                "banglish" -> "Ami apnar offline AI assistant. Ja korte pari:\n• Local GGUF chat & memory\n• Device status, battery, torch, reminders\n• SAF folder scan & file organize (with approval)\n• SHA-256 dupes detection\n• Voice TTS & STT\n\nJa pari na: internet/web search, smart home control, cloud sync."
                else -> "I am your offline AI companion. What I CAN do:\n• Local GGUF chat & confirmed memory\n• Device info, battery, storage, torch, reminders\n• SAF folder scan & file organize (with your approval)\n• SHA-256 duplicate detection & undo\n• Voice TTS & push-to-talk STT\n\nWhat I CANNOT do: Web search / internet browsing (zero INTERNET permission), smart-home control, or real-time cloud APIs."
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
