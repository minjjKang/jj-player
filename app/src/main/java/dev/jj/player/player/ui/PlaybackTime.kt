package dev.jj.player.player.ui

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
