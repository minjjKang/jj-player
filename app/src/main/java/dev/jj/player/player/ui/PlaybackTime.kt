package dev.jj.player.player.ui

internal fun formatPlaybackDuration(ms: Long): String = formatPlaybackSeconds(ms.coerceAtLeast(0L) / 1_000L)

internal fun formatPlaybackSeconds(totalSeconds: Long): String {
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return buildString(8) {
        if (hours > 0L) append(hours).append(':')
        if (minutes < 10L) append('0')
        append(minutes).append(':')
        if (seconds < 10L) append('0')
        append(seconds)
    }
}

internal fun parsePlaybackTime(input: String, durationMs: Long): Long? {
    val fields = input.trim().split(':')
    if (durationMs <= 0 || fields.size !in 2..3) return null
    var total = 0L
    val limit = durationMs / 1000
    for ((index, field) in fields.withIndex()) {
        if (field.isEmpty() || field.any { it !in '0'..'9' }) return null
        val value = field.toLongOrNull() ?: return null
        if (index > 0 && (value >= 60 || field.length > 2)) return null
        if (value > limit || total > (limit - value) / 60) return null
        total = total * 60 + value
    }
    return total * 1000
}
