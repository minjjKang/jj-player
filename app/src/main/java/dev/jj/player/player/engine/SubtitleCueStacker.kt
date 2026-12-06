package dev.jj.player.player.engine

import android.text.Layout
import android.text.SpannableStringBuilder
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi

/**
 * Media3's CanvasSubtitleOutput draws each Cue independently, so simultaneous SRT/VTT cues
 * that share the same default or aligned anchor overlap at identical coordinates. Stack cues
 * that occupy the same layout slot into one multi-line Cue while preserving inline spans.
 */
@OptIn(UnstableApi::class)
internal object SubtitleCueStacker {
    private data class CueSlot(
        val line: Float,
        val lineType: Int,
        val lineAnchor: Int,
        val position: Float,
        val positionAnchor: Int,
        val textAlignment: Layout.Alignment?,
        val multiRowAlignment: Layout.Alignment?,
        val verticalType: Int,
        val size: Float,
        val windowColorSet: Boolean,
        val windowColor: Int,
        val textSize: Float,
        val textSizeType: Int
    )

    fun stackOverlappingCues(cues: List<Cue>): List<Cue> {
        if (cues.size <= 1) return cues
        val output = mutableListOf<Any>()
        val slotToGroup = mutableMapOf<CueSlot, MutableList<Cue>>()
        for (cue in cues) {
            val text = cue.text
            if (cue.bitmap != null || text.isNullOrEmpty()) {
                output.add(cue)
                continue
            }
            val slot = CueSlot(
                line = normalizeFloat(cue.line),
                lineType = cue.lineType,
                lineAnchor = cue.lineAnchor,
                position = normalizeFloat(cue.position),
                positionAnchor = cue.positionAnchor,
                textAlignment = cue.textAlignment,
                multiRowAlignment = cue.multiRowAlignment,
                verticalType = cue.verticalType,
                size = normalizeFloat(cue.size),
                windowColorSet = cue.windowColorSet,
                windowColor = cue.windowColor,
                textSize = normalizeFloat(cue.textSize),
                textSizeType = cue.textSizeType
            )
            val existing = slotToGroup[slot]
            if (existing != null) {
                existing.add(cue)
            } else {
                val group = mutableListOf(cue)
                slotToGroup[slot] = group
                output.add(group)
            }
        }
        if (output.size == cues.size) return cues
        return output.map { entry ->
            when (entry) {
                is Cue -> entry
                is List<*> -> {
                    @Suppress("UNCHECKED_CAST")
                    val group = entry as List<Cue>
                    if (group.size == 1) {
                        group[0]
                    } else {
                        val merged = SpannableStringBuilder()
                        group.forEachIndexed { index, cue ->
                            if (index > 0) merged.append('\n')
                            merged.append(cue.text)
                        }
                        group[0].buildUpon().setText(merged).build()
                    }
                }
                else -> error("Unexpected cue entry")
            }
        }
    }

    private fun normalizeFloat(value: Float): Float = if (value.isNaN()) Cue.DIMEN_UNSET else value
}
