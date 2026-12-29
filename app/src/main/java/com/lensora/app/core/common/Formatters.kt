package com.lensora.app.core.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

    fun timestamp(epochMillis: Long): String =
        runCatching { dateFormat.format(Date(epochMillis)) }.getOrDefault("--")

    fun duration(ms: Long?): String {
        if (ms == null) return "--"
        val totalSeconds = ms / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return if (minutes > 0) "${minutes}m ${seconds}s" else "${seconds}s"
    }

    fun percent(v: Float): String = "${(v * 100).toInt()}%"
}
