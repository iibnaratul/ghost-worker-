package com.example.core.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object Formatters {
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val dateTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    private val dateOnlyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun bytes(sizeBytes: Long): String {
        if (sizeBytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(sizeBytes.toDouble()) / log10(1024.0))
            .toInt()
            .coerceIn(0, units.lastIndex)
        val value = sizeBytes / 1024.0.pow(digitGroups.toDouble())
        return if (digitGroups == 0) {
            "$sizeBytes B"
        } else {
            String.format(Locale.US, "%.1f %s", value, units[digitGroups])
        }
    }

    fun shortTime(epochMillis: Long): String = timeFormat.format(Date(epochMillis))

    fun dateTime(epochMillis: Long): String = dateTimeFormat.format(Date(epochMillis))

    fun dateOnly(epochMillis: Long): String = dateOnlyFormat.format(Date(epochMillis))

    fun shortHash(sha256: String?): String {
        if (sha256.isNullOrBlank()) return "—"
        return if (sha256.length > 16) "${sha256.take(8)}…${sha256.takeLast(6)}" else sha256
    }

    fun sanitizeFileName(raw: String): String {
        return raw
            .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_")
            .replace(Regex("\\.\\.+"), ".")
            .trim()
            .trim('.')
            .take(120)
            .ifBlank { "unnamed_file" }
    }
}
