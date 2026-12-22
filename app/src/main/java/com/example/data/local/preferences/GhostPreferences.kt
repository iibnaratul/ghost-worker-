package com.example.data.local.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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
    val keepModelLoaded: Boolean = false,
    val watcherEnabled: Boolean = false,
    val scanIntervalMinutes: Int = 60,
    val strictApprovalMode: Boolean = true,
    val notificationsEnabled: Boolean = true,
)

class GhostPreferences(private val context: Context) {
    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val MODEL_URI = stringPreferencesKey("model_uri")
        val MODEL_NAME = stringPreferencesKey("model_name")
        val CONTEXT_LENGTH = intPreferencesKey("context_length")
        val THREAD_COUNT = intPreferencesKey("thread_count")
        val KEEP_MODEL_LOADED = booleanPreferencesKey("keep_model_loaded")
        val WATCHER_ENABLED = booleanPreferencesKey("watcher_enabled")
        val SCAN_INTERVAL_MIN = intPreferencesKey("scan_interval_min")
        val STRICT_APPROVAL = booleanPreferencesKey("strict_approval")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
    }

    val prefsFlow: Flow<GhostUserPrefs> = context.ghostDataStore.data.map { p ->
        GhostUserPrefs(
            onboardingCompleted = p[Keys.ONBOARDING_COMPLETED] ?: false,
            modelUri = p[Keys.MODEL_URI],
            modelDisplayName = p[Keys.MODEL_NAME],
            contextLength = p[Keys.CONTEXT_LENGTH] ?: 1024,
            threadCount = p[Keys.THREAD_COUNT] ?: Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
            keepModelLoaded = p[Keys.KEEP_MODEL_LOADED] ?: false,
            watcherEnabled = p[Keys.WATCHER_ENABLED] ?: false,
            scanIntervalMinutes = p[Keys.SCAN_INTERVAL_MIN] ?: 60,
            strictApprovalMode = p[Keys.STRICT_APPROVAL] ?: true,
            notificationsEnabled = p[Keys.NOTIFICATIONS] ?: true,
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
}
