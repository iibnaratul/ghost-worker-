package com.example.data.local.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ghostDataStore by preferencesDataStore(name = "ghost_worker_prefs")

data class GhostUserPrefs(
    val onboardingCompleted: Boolean = false,
    val modelUri: String? = null,
    val modelDisplayName: String? = null,
    val contextLength: Int = 1024,
    val threadCount: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
    val batchSize: Int = 16,
    val ubatchSize: Int = 16,
    val flashAttnCode: Int = -1, // -1=AUTO (proven default), 0=DISABLED, 1=ENABLED
    val keepModelLoaded: Boolean = true,
    val watcherEnabled: Boolean = false,
    val scanIntervalMinutes: Int = 60,
    val strictApprovalMode: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val reflectionEnabled: Boolean = false,
    val ttsMuted: Boolean = true,
    val ttsVoiceNameEn: String = "",
    val ttsVoiceNameBn: String = "",
    val ttsRate: Float = 0.95f,
    val ttsPitch: Float = 0.85f,
    val ttsVoiceVerdictsCsv: String = "", // e.g. "en-gb-x-rjs-local=LIKE,en-us-x-sfg=ROBOTIC"
    val sttLocaleMode: String = "auto", // auto, en-US, bn-BD
    val experimentalWakeWord: Boolean = false,
    val lastBackupAt: Long? = null,
    val skippedCuriosityCsv: String = "",
    val pendingActionRaw: String = "",
)

class GhostPreferences(private val context: Context) {
    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val MODEL_URI = stringPreferencesKey("model_uri")
        val MODEL_NAME = stringPreferencesKey("model_name")
        val CONTEXT_LENGTH = intPreferencesKey("context_length")
        val THREAD_COUNT = intPreferencesKey("thread_count")
        val BATCH_SIZE = intPreferencesKey("diag_batch_size")
        val UBATCH_SIZE = intPreferencesKey("diag_ubatch_size")
        val FLASH_ATTN_CODE = intPreferencesKey("diag_flash_attn_code")
        val KEEP_MODEL_LOADED = booleanPreferencesKey("keep_model_loaded")
        val WATCHER_ENABLED = booleanPreferencesKey("watcher_enabled")
        val SCAN_INTERVAL_MIN = intPreferencesKey("scan_interval_min")
        val STRICT_APPROVAL = booleanPreferencesKey("strict_approval")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val REFLECTION_ENABLED = booleanPreferencesKey("reflection_enabled")
        val TTS_MUTED = booleanPreferencesKey("tts_muted")
        val TTS_VOICE_EN = stringPreferencesKey("tts_voice_en")
        val TTS_VOICE_BN = stringPreferencesKey("tts_voice_bn")
        val TTS_RATE = androidx.datastore.preferences.core.floatPreferencesKey("tts_rate")
        val TTS_PITCH = androidx.datastore.preferences.core.floatPreferencesKey("tts_pitch")
        val TTS_VOICE_VERDICTS = stringPreferencesKey("tts_voice_verdicts")
        val STT_LOCALE = stringPreferencesKey("stt_locale_mode")
        val EXP_WAKE_WORD = booleanPreferencesKey("exp_wake_word")
        val LAST_BACKUP_AT = longPreferencesKey("last_backup_at")
        val SKIPPED_CURIOSITY_CSV = stringPreferencesKey("skipped_curiosity_csv")
        val PENDING_ACTION_RAW = stringPreferencesKey("pending_action_raw")
    }

    val prefsFlow: Flow<GhostUserPrefs> = context.ghostDataStore.data.map { p ->
        GhostUserPrefs(
            onboardingCompleted = p[Keys.ONBOARDING_COMPLETED] ?: false,
            modelUri = p[Keys.MODEL_URI],
            modelDisplayName = p[Keys.MODEL_NAME],
            contextLength = p[Keys.CONTEXT_LENGTH] ?: 1024,
            threadCount = p[Keys.THREAD_COUNT] ?: Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
            batchSize = p[Keys.BATCH_SIZE] ?: 16,
            ubatchSize = p[Keys.UBATCH_SIZE] ?: 16,
            flashAttnCode = p[Keys.FLASH_ATTN_CODE] ?: -1,
            keepModelLoaded = p[Keys.KEEP_MODEL_LOADED] ?: true,
            watcherEnabled = p[Keys.WATCHER_ENABLED] ?: false,
            scanIntervalMinutes = p[Keys.SCAN_INTERVAL_MIN] ?: 60,
            strictApprovalMode = p[Keys.STRICT_APPROVAL] ?: true,
            notificationsEnabled = p[Keys.NOTIFICATIONS] ?: true,
            reflectionEnabled = p[Keys.REFLECTION_ENABLED] ?: false,
            ttsMuted = p[Keys.TTS_MUTED] ?: true,
            ttsVoiceNameEn = p[Keys.TTS_VOICE_EN] ?: "",
            ttsVoiceNameBn = p[Keys.TTS_VOICE_BN] ?: "",
            ttsRate = p[Keys.TTS_RATE] ?: 0.95f,
            ttsPitch = p[Keys.TTS_PITCH] ?: 0.85f,
            ttsVoiceVerdictsCsv = p[Keys.TTS_VOICE_VERDICTS] ?: "",
            sttLocaleMode = p[Keys.STT_LOCALE] ?: "auto",
            experimentalWakeWord = p[Keys.EXP_WAKE_WORD] ?: false,
            lastBackupAt = p[Keys.LAST_BACKUP_AT],
            skippedCuriosityCsv = p[Keys.SKIPPED_CURIOSITY_CSV] ?: "",
            pendingActionRaw = p[Keys.PENDING_ACTION_RAW] ?: "",
        )
    }

    suspend fun setOnboardingCompleted(done: Boolean) {
        context.ghostDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = done }
    }

    suspend fun setModel(uri: String?, name: String?) {
        context.ghostDataStore.edit {
            if (uri == null) it.remove(Keys.MODEL_URI) else it[Keys.MODEL_URI] = uri
            if (name == null) it.remove(Keys.MODEL_NAME) else it[Keys.MODEL_NAME] = name
        }
    }

    suspend fun setInferenceConfig(contextLength: Int, threadCount: Int, keepLoaded: Boolean) {
        context.ghostDataStore.edit {
            it[Keys.CONTEXT_LENGTH] = contextLength.coerceIn(512, 8192)
            it[Keys.THREAD_COUNT] = threadCount.coerceIn(1, 8)
            it[Keys.KEEP_MODEL_LOADED] = keepLoaded
        }
    }

    suspend fun setDiagnosticConfig(
        contextLength: Int,
        threadCount: Int,
        batchSize: Int,
        ubatchSize: Int,
        flashAttnCode: Int,
    ) {
        val safeCtx = contextLength.coerceIn(512, 8192)
        val safeBatch = batchSize.coerceIn(8, safeCtx)
        val safeUbatch = ubatchSize.coerceIn(8, safeBatch)
        val safeFa = if (flashAttnCode == 1 || flashAttnCode == -1) flashAttnCode else 0
        context.ghostDataStore.edit {
            it[Keys.CONTEXT_LENGTH] = safeCtx
            it[Keys.THREAD_COUNT] = threadCount.coerceIn(1, 8)
            it[Keys.BATCH_SIZE] = safeBatch
            it[Keys.UBATCH_SIZE] = safeUbatch
            it[Keys.FLASH_ATTN_CODE] = safeFa
        }
    }

    suspend fun setWatcherConfig(enabled: Boolean, intervalMinutes: Int) {
        context.ghostDataStore.edit {
            it[Keys.WATCHER_ENABLED] = enabled
            it[Keys.SCAN_INTERVAL_MIN] = intervalMinutes.coerceIn(15, 720)
        }
    }

    suspend fun setSecurityConfig(strictApproval: Boolean, notifications: Boolean) {
        context.ghostDataStore.edit {
            it[Keys.STRICT_APPROVAL] = strictApproval
            it[Keys.NOTIFICATIONS] = notifications
        }
    }

    suspend fun setReflectionEnabled(enabled: Boolean) {
        context.ghostDataStore.edit { it[Keys.REFLECTION_ENABLED] = enabled }
    }

    suspend fun setTtsMuted(muted: Boolean) {
        context.ghostDataStore.edit { it[Keys.TTS_MUTED] = muted }
    }

    suspend fun setVoicePrefs(
        voiceEn: String? = null,
        voiceBn: String? = null,
        rate: Float? = null,
        pitch: Float? = null,
        sttLocale: String? = null,
    ) {
        context.ghostDataStore.edit { p ->
            voiceEn?.let { p[Keys.TTS_VOICE_EN] = it }
            voiceBn?.let { p[Keys.TTS_VOICE_BN] = it }
            rate?.let { p[Keys.TTS_RATE] = it.coerceIn(0.65f, 1.45f) }
            pitch?.let { p[Keys.TTS_PITCH] = it.coerceIn(0.75f, 1.35f) }
            sttLocale?.let { p[Keys.STT_LOCALE] = it }
        }
    }

    suspend fun setLastBackupAt(timestamp: Long) {
        context.ghostDataStore.edit { it[Keys.LAST_BACKUP_AT] = timestamp }
    }

    suspend fun markCuriositySkipped(key: String) {
        context.ghostDataStore.edit { p ->
            val current = (p[Keys.SKIPPED_CURIOSITY_CSV] ?: "")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableSet()
            current.add(key)
            p[Keys.SKIPPED_CURIOSITY_CSV] = current.joinToString(",")
        }
    }

    suspend fun setVoiceVerdict(voiceName: String, verdict: String) {
        if (voiceName.isBlank()) return
        context.ghostDataStore.edit { p ->
            val current = parseVoiceVerdicts(p[Keys.TTS_VOICE_VERDICTS].orEmpty()).toMutableMap()
            current[voiceName.replace(",", "_").replace("=", "_")] = verdict
            p[Keys.TTS_VOICE_VERDICTS] = current.entries.joinToString(",") { "${it.key}=${it.value}" }
        }
    }

    suspend fun setPendingActionRaw(raw: String) {
        context.ghostDataStore.edit { p ->
            if (raw.isBlank()) p.remove(Keys.PENDING_ACTION_RAW)
            else p[Keys.PENDING_ACTION_RAW] = raw
        }
    }

    companion object {
        fun parseVoiceVerdicts(csv: String): Map<String, String> {
            if (csv.isBlank()) return emptyMap()
            return csv.split(',')
                .mapNotNull { entry ->
                    val idx = entry.indexOf('=')
                    if (idx <= 0) null
                    else entry.substring(0, idx).trim() to entry.substring(idx + 1).trim()
                }
                .toMap()
        }
    }
}
