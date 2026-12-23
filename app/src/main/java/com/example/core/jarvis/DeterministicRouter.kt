package com.example.core.jarvis

import java.util.Locale

data class DeterministicRoute(
    val tool: String,
    val arg: String = "",
    val secondaryArg: String = "",
    val matchedLanguage: String = "en",
)

/**
 * Deterministic-first command router supporting English, Bangla (বাংলা), and Banglish.
 * Executes obvious device/file/memory commands instantaneously with zero LLM latency.
 * Returns null for ambiguous, conversational, or complex requests so the local LLM
 * (or an honest clarifying question) can handle them.
 */
object DeterministicRouter {

    private val alarmTimeRegex = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|টা|ta)?", RegexOption.IGNORE_CASE)

    fun route(rawInput: String): DeterministicRoute? {
        val text = rawInput.trim()
        if (text.isBlank()) return null
        val lower = text.lowercase(Locale.US)
        val lang = detectLanguage(text)

        // Device model / phone fact
        if (containsAny(lower, "device model", "phone model", "what phone", "which phone", "mobile model", "model ki", "phone er model")) {
            return DeterministicRoute("device_model", "Nothing Phone 3a", matchedLanguage = lang)
        }
        // Today's date
        if (containsAny(lower, "today's date", "todays date", "current date", "what is the date", "ajker date", "আজকের তারিখ")) {
            val df = java.text.SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US).format(java.util.Date())
            return DeterministicRoute("current_date", df, matchedLanguage = lang)
        }
        // Assistant identity / who are you
        if (containsAny(lower, "tumi ke", "who are you", "what is your name", "what's your name", "tomar nam ki", "তোমার নাম কী")) {
            return DeterministicRoute("assistant_identity", "GHOST//WORKER Jarvis (Qwen2.5-1.5B local GGUF)", matchedLanguage = lang)
        }
        // Curiosity ask
        if (containsAny(lower, "ask me questions", "curiosity", "ask question", "kicchu jiggesh koro", "kichu jiggesh karo")) {
            return DeterministicRoute("curiosity_ask", "", matchedLanguage = lang)
        }

        // 1. Torch / Flashlight (EN / BN / Banglish)
        if (containsAny(lower, "torch", "flashlight", "টর্চ", "ফ্ল্যাশলাইট", "লাইট")) {
            val turnOff = containsAny(lower, "off", "stop", "close", "বন্ধ", "অফ", "bondho", "niva")
            val turnOn = containsAny(lower, "on", "start", "open", "জ্বালাও", "চালু", "অন", "jalao", "chalu", "kholo")
            if (turnOff && !turnOn) return DeterministicRoute("torch", "off", matchedLanguage = lang)
            if (turnOn && !turnOff) return DeterministicRoute("torch", "on", matchedLanguage = lang)
            return DeterministicRoute("torch", "toggle", matchedLanguage = lang)
        }

        // 2. Open installed app
        val openEn = Regex("^(?:open|launch|start)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
        if (openEn != null) {
            val app = openEn.groupValues[1].trim().removeSuffix(".")
            if (app.isNotBlank() && !containsAny(app.lowercase(Locale.US), "model", "brain", "files", "download", "downloads", "folder")) {
                return DeterministicRoute("open_app", app, matchedLanguage = lang)
            }
        }
        val openBn = Regex("^(.+?)\\s+(?:খোলো|খুলে দাও|ওপেন করো|kholo|open koro)$", RegexOption.IGNORE_CASE).find(text)
        if (openBn != null) {
            val app = openBn.groupValues[1].trim()
            if (app.isNotBlank()) return DeterministicRoute("open_app", app, matchedLanguage = lang)
        }

        // 3. Alarm
        if (containsAny(lower, "alarm", "অ্যালার্ম", "এলার্ম", "ঘড়ি")) {
            val normalized = banglaDigitsToAscii(text)
            val m = alarmTimeRegex.find(normalized)
            if (m != null) {
                var hour = m.groupValues[1].toIntOrNull() ?: 7
                val min = (m.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
                val suffix = m.groupValues[3].lowercase(Locale.US)
                if (suffix == "pm" && hour in 1..11) hour += 12
                if (suffix == "am" && hour == 12) hour = 0
                hour = hour.coerceIn(0, 23)
                val hhmm = String.format(Locale.US, "%02d:%02d", hour, min)
                return DeterministicRoute("set_alarm", hhmm, text.take(40), matchedLanguage = lang)
            }
        }

        // 4. Reminder
        val remindEn = Regex("^(?:remind me(?: to)?|set reminder(?: for)?)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
        if (remindEn != null) {
            val item = remindEn.groupValues[1].trim().removeSuffix(".")
            if (item.isNotBlank()) return DeterministicRoute("set_reminder", item, matchedLanguage = lang)
        }
        if (containsAny(text, "মনে করিয়ে দাও", "রিমাইন্ডার") || containsAny(lower, "mone koriye dao", "reminder dao")) {
            val cleaned = text
                .replace("মনে করিয়ে দাও", "")
                .replace("রিমাইন্ডার", "")
                .replace("mone koriye dao", "", ignoreCase = true)
                .replace("reminder dao", "", ignoreCase = true)
                .trim()
            if (cleaned.isNotBlank()) return DeterministicRoute("set_reminder", cleaned, matchedLanguage = lang)
        }

        // 5. Save explicit memory ("remember that X" / "মনে রাখো X")
        val rememberEn = Regex("^(?:remember(?: that)?|save memory|note that)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
        if (rememberEn != null) {
            val fact = rememberEn.groupValues[1].trim().removeSuffix(".")
            if (fact.isNotBlank()) return DeterministicRoute("create_note", fact, "PREFERENCE", matchedLanguage = lang)
        }
        if (containsAny(text, "মনে রাখো", "সেভ রাখো") || containsAny(lower, "mone rakho")) {
            val fact = text
                .replace("মনে রাখো", "")
                .replace("সেভ রাখো", "")
                .replace("mone rakho", "", ignoreCase = true)
                .trim()
            if (fact.isNotBlank()) return DeterministicRoute("create_note", fact, "PREFERENCE", matchedLanguage = lang)
        }

        // 6. Recall memory
        if (containsAny(lower, "what is my name", "what's my name", "whats my name", "amar nam ki", "amar name ki") ||
            containsAny(text, "আমার নাম কী", "আমার নাম কি")
        ) {
            return DeterministicRoute("recall_memory", "owner_name", matchedLanguage = lang)
        }
        if (containsAny(lower, "what do you remember", "recall memory", "my preference", "know about me", "amar somporke") ||
            containsAny(text, "আমার সম্পর্কে কী জানো", "কী মনে আছে", "মেমোরি দেখাও")
        ) {
            return DeterministicRoute("recall_memory", "", matchedLanguage = lang)
        }

        // 7. Battery / Device status
        if (containsAny(lower, "battery", "device status", "system status", "ram status", "ram koto", "charge koto", "charge কত") ||
            containsAny(text, "ব্যাটারি", "র‍্যাম", "ডিভাইস স্ট্যাটাস", "চার্জ কত")
        ) {
            return DeterministicRoute("device_status", "", matchedLanguage = lang)
        }

        // 8. Storage report
        if (containsAny(lower, "storage", "free space", "disk space", "jayga koto", "storage koto") ||
            containsAny(text, "স্টোরেজ", "জায়গা কত", "ফাঁকা জায়গা")
        ) {
            return DeterministicRoute("storage_report", "", matchedLanguage = lang)
        }

        // 9. Duplicate report
        if (containsAny(lower, "duplicate", "dupes", "same file") || containsAny(text, "ডুপ্লিকেট", "একই ফাইল")) {
            val scope = if (containsAny(lower, "image", "photo", "pic") || containsAny(text, "ছবি", "ইমেজ")) "images" else "all"
            return DeterministicRoute("duplicate_report", scope, matchedLanguage = lang)
        }

        // 10. Volume / Brightness guidance
        if (containsAny(lower, "volume", "sound", "brightness", "bright", "সাউন্ড", "ভলিউম", "আলো", "ব্রাইটনেস")) {
            val mode = when {
                containsAny(lower, "brightness", "bright", "আলো", "ব্রাইটনেস") -> "brightness"
                containsAny(lower, "up", "increase", "বাড়াও", "barao") -> "volume_up"
                containsAny(lower, "down", "decrease", "lower", "কমাও", "komao") -> "volume_down"
                containsAny(lower, "mute", "silent", "মিউট") -> "volume_mute"
                else -> "volume_status"
            }
            return DeterministicRoute("device_guidance", mode, matchedLanguage = lang)
        }

        // 11. Daily Brief
        if (containsAny(lower, "daily brief", "morning brief", "brief me", "today brief", "ajker report") ||
            containsAny(text, "আজকের রিপোর্ট", "ডেইলি ব্রিফ")
        ) {
            return DeterministicRoute("daily_brief", "", matchedLanguage = lang)
        }

        // 12. Health Check
        if (containsAny(lower, "health check", "self care", "self-care", "diagnostics") ||
            containsAny(text, "হেলথ চেক", "সেল্ফ কেয়ার", "স্বাস্থ্য")
        ) {
            return DeterministicRoute("health_check", "", matchedLanguage = lang)
        }

        // 13. Reflection / Self-report
        if (containsAny(lower, "reflect", "self report", "self-report", "improve yourself") ||
            containsAny(text, "নিজেকে বিশ্লেষণ", "সেল্ফ রিপোর্ট")
        ) {
            return DeterministicRoute("reflect_now", "", matchedLanguage = lang)
        }

        // 14. Search files
        val searchEn = Regex("^(?:search(?: for)?|find(?: file| files| document| documents)?(?: containing)?)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
        if (searchEn != null) {
            val q = searchEn.groupValues[1].trim().removeSuffix(".")
            if (q.isNotBlank() && !containsAny(q.lowercase(Locale.US), "duplicate", "dupes")) {
                return DeterministicRoute("search_files", q, matchedLanguage = lang)
            }
        }
        if (containsAny(text, "খুঁজো", "ফাইল খুঁজো") || containsAny(lower, "khujo", "khuje dao")) {
            val q = text
                .replace("ফাইল খুঁজো", "")
                .replace("খুঁজো", "")
                .replace("khuje dao", "", ignoreCase = true)
                .replace("khujo", "", ignoreCase = true)
                .trim()
            if (q.isNotBlank()) return DeterministicRoute("search_files", q, matchedLanguage = lang)
        }

        // 15. Explicit sandbox terminal prefix (bare "help" is reserved for ChatRouter HELP)
        if (lower.startsWith("sh ") || lower.startsWith("term ") || lower in setOf("ls", "pwd", "env")) {
            val cmd = if (lower.startsWith("sh ") || lower.startsWith("term ")) {
                text.substringAfter(' ').trim()
            } else text
            return DeterministicRoute("terminal_command", cmd, matchedLanguage = lang)
        }

        return null
    }

    fun detectLanguage(text: String): String {
        if (text.any { it in '\u0980'..'\u09FF' }) return "bn"
        val lower = text.lowercase(Locale.US)
        val banglishWords = setOf(
            "koto", "kholo", "jalao", "bondho", "khujo", "khuje", "amar", "mone", "rakho",
            "dao", "barao", "komao", "ajker", "khobor", "kemon", "acho", "achen", "valo",
            "bhalo", "tumi", "tomar", "rajdhani", "koro", "korcho", "dhonnobad", "nam",
            "paro", "korte", "apni", "obostha", "achi",
        )
        val tokens = lower.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        if (tokens.any { it in banglishWords }) return "banglish"
        if (tokens.contains("ki") && tokens.any { it in setOf("er", "hocche", "korbo", "somporke", "tai", "na") }) return "banglish"
        return "en"
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }

    private fun banglaDigitsToAscii(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            if (ch in '০'..'৯') sb.append(('0'.code + (ch.code - '০'.code)).toChar())
            else sb.append(ch)
        }
        return sb.toString()
    }
}
