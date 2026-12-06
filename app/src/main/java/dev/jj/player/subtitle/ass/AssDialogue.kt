package dev.jj.player.subtitle.ass

import kotlinx.serialization.Serializable

@Serializable
internal data class AssScript(
    val width: Float = 384f,
    val height: Float = 288f,
    val scaledBorderAndShadow: Boolean = false,
    val wrapStyle: Int = 0
)

@Serializable
internal data class AssMargins(val left: Float = 20f, val right: Float = 20f, val vertical: Float = 20f)

@Serializable
internal data class AssStyle(
    val name: String = "Default",
    val font: String = "Arial",
    val size: Float = 18f,
    val primary: Int = -1,
    val secondary: Int = 0xffffff00.toInt(),
    val outlineColor: Int = 0xff000000.toInt(),
    val shadowColor: Int = 0x80000000.toInt(),
    val weight: Int = 400,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikeout: Boolean = false,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val spacing: Float = 0f,
    val angle: Float = 0f,
    val borderStyle: Int = 1,
    val outlineX: Float = 2f,
    val outlineY: Float = 2f,
    val shadowX: Float = 2f,
    val shadowY: Float = 2f,
    val alignment: Int = 2,
    val margins: AssMargins = AssMargins()
)

@Serializable
internal data class AssRun(val text: String, val style: AssStyle)

@Serializable
internal data class AssPosition(
    val x: Float,
    val y: Float,
    val endX: Float = x,
    val endY: Float = y,
    val startMs: Long = 0,
    val endMs: Long? = null
) {
    val moves: Boolean get() = x != endX || y != endY

    fun fractionAt(elapsedMs: Long, durationMs: Long): Float {
        val end = endMs ?: durationMs
        if (end <= startMs) return if (elapsedMs < startMs) 0f else 1f
        return ((elapsedMs - startMs).toDouble() / (end - startMs)).coerceIn(0.0, 1.0).toFloat()
    }
}

@Serializable
internal data class AssDialogue(
    val script: AssScript,
    val runs: List<AssRun>,
    val startUs: Long,
    val endUs: Long,
    val layer: Int,
    val alignment: Int,
    val margins: AssMargins,
    val position: AssPosition? = null,
    val fontSource: String? = null
)
