package com.example.core.jarvis

import com.example.domain.model.CuriosityQuestion
import com.example.domain.model.JarvisMemoryCategory

/**
 * Gentle, non-intrusive curiosity engine.
 * Surfaces at most ONE question at a time during active interaction.
 * Answers become Room memories ONLY after explicit owner confirmation.
 */
object CuriosityEngine {

    private val questions = listOf(
        CuriosityQuestion(
            memoryKey = "preferred_language",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "Which reply language do you prefer by default?",
            promptBn = "আপনি ডিফল্টভাবে কোন ভাষায় উত্তর পছন্দ করেন?",
            quickOptions = listOf("English", "বাংলা (Bangla)", "Banglish"),
        ),
        CuriosityQuestion(
            memoryKey = "primary_focus",
            category = JarvisMemoryCategory.PROJECT,
            promptEn = "What main project or goal should I prioritize helping you with?",
            promptBn = "কোন মূল প্রজেক্ট বা কাজে আমি সবচেয়ে বেশি সাহায্য করবো?",
            quickOptions = listOf("Coding / Dev", "Content / YouTube", "Study / Notes", "File Organization"),
        ),
        CuriosityQuestion(
            memoryKey = "brief_priority",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "What matters most in your Daily Brief?",
            promptBn = "ডেইলি ব্রিফে কোন তথ্যটি আপনার কাছে সবচেয়ে জরুরি?",
            quickOptions = listOf("Approvals", "Battery & RAM", "Storage & Dupes", "Reminders"),
        ),
        CuriosityQuestion(
            memoryKey = "owner_name",
            category = JarvisMemoryCategory.PERSON,
            promptEn = "What name would you like me to call you?",
            promptBn = "আমি আপনাকে কী নামে ডাকবো?",
            quickOptions = emptyList(),
        ),
        CuriosityQuestion(
            memoryKey = "work_style",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "Should my replies be short bullet summaries or detailed explanations?",
            promptBn = "উত্তরগুলো সংক্ষিপ্ত বুলেট আকারে নাকি বিস্তারিত হলে ভালো হয়?",
            quickOptions = listOf("Short & crisp", "Detailed"),
        ),
    )

    fun nextQuestion(knownMemoryKeys: Set<String>, skippedKeys: Set<String>): CuriosityQuestion? {
        return questions.firstOrNull { q ->
            q.memoryKey !in knownMemoryKeys && q.memoryKey !in skippedKeys
        }
    }
}
