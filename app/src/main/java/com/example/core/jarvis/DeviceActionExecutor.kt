package com.example.core.jarvis

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.Settings
import com.example.domain.model.BatterySnapshot
import java.util.Locale

/**
 * Executes real Android device actions deterministically without requiring the LLM.
 * - Torch uses CameraManager.setTorchMode (no CAMERA runtime permission needed on API 23+).
 * - Alarm uses system AlarmClock intent (SET_ALARM normal permission).
 * - Open App resolves installed launcher apps safely via <queries> (no QUERY_ALL_PACKAGES).
 */
class DeviceActionExecutor(private val context: Context) {

    @Volatile
    private var torchEnabledState: Boolean = false

    fun readBattery(): BatterySnapshot {
        return runCatching {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent == null) return BatterySnapshot()
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) (level * 100) / scale else -1
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
            val voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
            BatterySnapshot(
                percent = pct,
                isCharging = charging,
                temperatureC = tempTenths / 10f,
                voltageMv = voltage,
            )
        }.getOrDefault(BatterySnapshot())
    }

    fun setTorch(mode: String): Result<String> = runCatching {
        val cm = context.getSystemService(CameraManager::class.java)
            ?: error("CameraManager unavailable on this device.")
        val camId = cm.cameraIdList.firstOrNull { id ->
            val chars = cm.getCameraCharacteristics(id)
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val lensBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            hasFlash && lensBack
        } ?: cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: error("No hardware flash unit detected.")

        val target = when (mode.lowercase(Locale.US)) {
            "on" -> true
            "off" -> false
            else -> !torchEnabledState
        }
        cm.setTorchMode(camId, target)
        torchEnabledState = target
        if (target) "Flashlight turned ON (cameraId=$camId)." else "Flashlight turned OFF (cameraId=$camId)."
    }

    fun openAppByName(query: String): Result<String> = runCatching {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val q = query.trim().lowercase(Locale.US)
        val match = apps.firstOrNull { ri ->
            val label = ri.loadLabel(pm).toString().lowercase(Locale.US)
            label == q
        } ?: apps.firstOrNull { ri ->
            val label = ri.loadLabel(pm).toString().lowercase(Locale.US)
            label.contains(q) || ri.activityInfo.packageName.lowercase(Locale.US).contains(q)
        } ?: error("No installed launcher app matched '$query'.")

        val pkg = match.activityInfo.packageName
        val label = match.loadLabel(pm).toString()
        val launch = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: error("App '$label' ($pkg) has no launch intent.")
        context.startActivity(launch)
        "Launched $label ($pkg)."
    }

    fun setAlarm(hhmm: String, label: String = "GHOST//WORKER"): Result<String> = runCatching {
        val parts = hhmm.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: error("Invalid hour in '$hhmm'.")
        val min = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: error("Invalid minute in '$hhmm'.")
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, min)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "GHOST//WORKER" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Opened Clock alarm screen for ${String.format(Locale.US, "%02d:%02d", hour, min)} (confirm in Clock)."
    }

    fun handleVolumeOrBrightness(mode: String): Result<String> = runCatching {
        val am = context.getSystemService(AudioManager::class.java)
            ?: error("AudioManager unavailable.")
        when (mode) {
            "brightness" -> {
                val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                "Opened Display settings so you can adjust brightness safely (no WRITE_SETTINGS permission required)."
            }
            "volume_up" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                "Media volume raised to $cur/$max."
            }
            "volume_down" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                "Media volume lowered to $cur/$max."
            }
            "volume_mute" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                "Media stream muted."
            }
            else -> {
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val ring = am.getStreamVolume(AudioManager.STREAM_RING)
                val ringMax = am.getStreamMaxVolume(AudioManager.STREAM_RING)
                "Media volume: $cur/$max · Ring volume: $ring/$ringMax."
            }
        }
    }

    fun isTermuxInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo("com.termux", 0)
        true
    }.getOrDefault(false)
}
