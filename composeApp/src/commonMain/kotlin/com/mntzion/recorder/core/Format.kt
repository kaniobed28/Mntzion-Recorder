package com.mntzion.recorder.core

fun formatDuration(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    fun two(v: Long) = v.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "${two(m)}:${two(s)}"
}

fun formatSize(bytes: Long): String {
    fun oneDecimal(v: Double): String {
        val tenths = (v * 10 + 0.5).toLong()
        return "${tenths / 10}.${tenths % 10}"
    }
    return when {
        bytes >= 1L shl 30 -> "${oneDecimal(bytes / (1L shl 30).toDouble())} GB"
        bytes >= 1L shl 20 -> "${oneDecimal(bytes / (1L shl 20).toDouble())} MB"
        else -> "${(bytes + 1023) / 1024} KB"
    }
}

/** A point within a recording, to a tenth of a second. */
fun formatPosition(ms: Long): String = "${formatDuration(ms)}.${ms % 1000 / 100}"
