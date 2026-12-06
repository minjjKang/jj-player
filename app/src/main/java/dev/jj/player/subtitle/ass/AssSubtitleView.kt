package dev.jj.player.subtitle.ass

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.view.View
import java.text.Bidi
import kotlin.math.ceil
import kotlin.math.max

internal class AssSubtitleView(context: Context) : View(context) {
    var fontResolver: AssFontResolver? = null
        set(value) {
            if (field === value) return
            field = value
            fontsChanged()
        }
    var positionUs: () -> Long = { 0L }
    var isPlaying: () -> Boolean = { false }

    private var dialogues = emptyList<AssDialogue>()
    private val layouts = mutableMapOf<AssDialogue, DialogueLayout>()
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val occupied = FloatArray(9)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(dialogues: List<AssDialogue>) {
        if (this.dialogues == dialogues) return
        this.dialogues = dialogues.sortedBy(AssDialogue::layer)
        layouts.keys.retainAll(dialogues.toSet())
        visibility = if (dialogues.isEmpty()) INVISIBLE else VISIBLE
        invalidate()
    }

    fun fontsChanged() {
        layouts.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (dialogues.isEmpty() || width == 0 || height == 0) return
        val timeUs = positionUs()
        occupied.fill(0f)
        for (dialogue in dialogues) {
            val laidOut = layouts.getOrPut(dialogue) { layout(dialogue) }
            drawDialogue(canvas, dialogue, laidOut, timeUs)
        }
        if (isPlaying() && dialogues.any { it.position?.moves == true && timeUs < it.endUs }) {
            postInvalidateOnAnimation()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layouts.clear()
    }

    @SuppressLint("WrongConstant")
    private fun layout(dialogue: AssDialogue): DialogueLayout {
        val text = SpannableStringBuilder()
        val runs = dialogue.runs.map { run ->
            val start = text.length
            text.append(run.text)
            val font = fontResolver?.resolve(run.style, dialogue.fontSource)
                ?: AssFontResolver.ResolvedFont(android.graphics.Typeface.DEFAULT)
            StyledRange(start, text.length, run.style, font).also { range ->
                text.setSpan(object : MetricAffectingSpan() {
                    override fun updateMeasureState(paint: TextPaint) = range.configure(paint)
                    override fun updateDrawState(paint: TextPaint) = range.configure(paint)
                }, range.start, range.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        val script = dialogue.script
        val available = if (script.wrapStyle == 2) 1_000_000 else
            ceil((script.width - dialogue.margins.left - dialogue.margins.right) *
                (width / script.width) / (height / script.height)).toInt().coerceAtLeast(1)
        val lineLayout = StaticLayout.Builder.obtain(text, 0, text.length, TextPaint(Paint.ANTI_ALIAS_FLAG), available)
            .setIncludePad(false)
            .setBreakStrategy(
                if (script.wrapStyle == 0 || script.wrapStyle == 3) Layout.BREAK_STRATEGY_BALANCED
                else Layout.BREAK_STRATEGY_SIMPLE
            )
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
        val plain = text.toString()
        val lines = List(lineLayout.lineCount) { index ->
            val start = lineLayout.getLineStart(index)
            val end = lineLayout.getLineEnd(index)
            visualLine(plain, start, end, runs)
        }
        return DialogueLayout(plain, lines, lines.sumOf { it.height.toDouble() }.toFloat())
    }

    private fun visualLine(text: String, start: Int, end: Int, runs: List<StyledRange>): Line {
        var visibleEnd = end
        while (visibleEnd > start && (text[visibleEnd - 1] == '\n' || text[visibleEnd - 1] == ' ')) visibleEnd--
        val pieces = mutableListOf<Piece>()
        var advance = 0f
        var ascent = 0f
        var descent = 0f
        if (visibleEnd > start) {
            val bidi = Bidi(text.substring(start, visibleEnd), Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
            val runCount = bidi.runCount
            val levels = ByteArray(runCount) { bidi.getRunLevel(it).toByte() }
            val logicalStarts = IntArray(runCount) { bidi.getRunStart(it) }
            val logicalLimits = IntArray(runCount) { bidi.getRunLimit(it) }
            val visualOrder = Array(runCount) { it }
            Bidi.reorderVisually(levels, 0, visualOrder, 0, runCount)
            for (runIndex in visualOrder) {
                val left = start + logicalStarts[runIndex]
                val right = start + logicalLimits[runIndex]
                val rtl = (levels[runIndex].toInt() and 1) != 0
                val visualRanges = if (rtl) runs.asReversed() else runs
                for (range in visualRanges) {
                    val from = maxOf(left, range.start)
                    val to = minOf(right, range.end)
                    if (to <= from) continue
                    range.configure(paint)
                    val measured = paint.getRunAdvance(text, from, to, left, right, rtl, to)
                    pieces += Piece(range, from, to, left, right, rtl, advance, measured)
                    advance += measured
                    val scale = lineMetricScale()
                    ascent = max(ascent, -paint.ascent() * scale)
                    descent = max(descent, paint.descent() * scale)
                }
            }
        }
        if (pieces.isEmpty()) {
            val range = runs.firstOrNull { start < it.end } ?: runs.last()
            range.configure(paint)
            val scale = lineMetricScale()
            ascent = -paint.ascent() * scale
            descent = paint.descent() * scale
        }
        return Line(pieces, advance, ascent, descent)
    }

    // Keep the font's baseline proportion while capping padded CJK line metrics at one em.
    private fun lineMetricScale() = (paint.textSize / (paint.descent() - paint.ascent())).coerceAtMost(1f)

    private fun drawDialogue(canvas: Canvas, dialogue: AssDialogue, layout: DialogueLayout, timeUs: Long) {
        val script = dialogue.script
        val sx = width / script.width
        val sy = height / script.height
        val anchorColumn = (dialogue.alignment - 1) % 3
        val anchorRow = (dialogue.alignment - 1) / 3
        val margin = dialogue.margins
        val position = dialogue.position
        val x: Float
        val y: Float
        if (position != null) {
            val progress = position.fractionAt(
                (timeUs - dialogue.startUs) / 1000, (dialogue.endUs - dialogue.startUs) / 1000
            )
            x = position.x + (position.endX - position.x) * progress
            y = position.y + (position.endY - position.y) * progress
        } else {
            x = when (anchorColumn) {
                0 -> margin.left
                1 -> (script.width + margin.left - margin.right) / 2
                else -> script.width - margin.right
            }
            val stacked = occupied[dialogue.alignment - 1]
            y = when (anchorRow) {
                0 -> script.height - margin.vertical - stacked
                1 -> script.height / 2 - stacked
                else -> margin.vertical + stacked
            }
            occupied[dialogue.alignment - 1] = stacked + layout.height + 1
        }
        val save = canvas.save()
        canvas.translate(x * sx, y * sy)
        canvas.scale(sy, sy)
        val borderScale = if (script.scaledBorderAndShadow) 1f else 1f / sy
        val firstStyle = dialogue.runs.first().style
        if (firstStyle.borderStyle == 4 && firstStyle.shadowColor ushr 24 != 0) {
            val width = layout.lines.maxOf(Line::width)
            val left = -anchorColumn * width / 2
            val top = -(2 - anchorRow) * layout.height / 2
            val padX = (firstStyle.outlineX + firstStyle.shadowX.coerceAtLeast(0f)) * borderScale
            val padY = (firstStyle.outlineY + firstStyle.shadowY.coerceAtLeast(0f)) * borderScale
            val box = canvas.save()
            canvas.rotate(-firstStyle.angle)
            boxPaint.color = firstStyle.shadowColor
            canvas.drawRect(left - padX, top - padY, left + width + padX, top + layout.height + padY, boxPaint)
            canvas.restoreToCount(box)
        }
        for (pass in Pass.entries) {
            var top = -(2 - anchorRow) * layout.height / 2
            for (line in layout.lines) {
                val left = -anchorColumn * line.width / 2
                for (piece in line.pieces) {
                    drawPiece(canvas, layout.text, piece, pass, left + piece.x, top, line, borderScale)
                }
                top += line.height
            }
        }
        canvas.restoreToCount(save)
    }

    private fun drawPiece(
        canvas: Canvas,
        text: String,
        piece: Piece,
        pass: Pass,
        x: Float,
        top: Float,
        line: Line,
        borderScale: Float
    ) {
        val style = piece.range.style
        if (style.scaleX == 0f || style.scaleY == 0f) return
        val shadow = pass == Pass.SHADOW
        val fill = pass == Pass.FILL
        val color = when (pass) {
            Pass.SHADOW -> style.shadowColor
            Pass.BORDER -> style.outlineColor
            Pass.FILL -> style.primary
        }
        if (color ushr 24 == 0 || (shadow && (style.borderStyle == 4 || style.shadowX == 0f && style.shadowY == 0f))) return
        val save = canvas.save()
        canvas.rotate(-style.angle)
        canvas.translate(x, top)
        if (shadow) canvas.translate(style.shadowX * borderScale, style.shadowY * borderScale)
        val outlineX = style.outlineX * borderScale
        val outlineY = style.outlineY * borderScale
        if (!fill && style.borderStyle == 3) {
            boxPaint.color = color
            canvas.drawRect(-outlineX, -outlineY, piece.width + outlineX, line.height + outlineY, boxPaint)
        } else {
            piece.range.configure(paint)
            paint.color = color
            paint.style = Paint.Style.FILL
            if (!fill && (outlineX > 0 || outlineY > 0)) {
                paint.strokeWidth = max(outlineX, outlineY) * 2
                paint.strokeJoin = Paint.Join.ROUND
                paint.style = if (shadow) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
            }
            if (fill || shadow || outlineX > 0 || outlineY > 0) {
                canvas.drawTextRun(text, piece.start, piece.end, piece.contextStart, piece.contextEnd,
                    0f, line.ascent, piece.rtl, paint)
            }
        }
        canvas.restoreToCount(save)
    }

    private enum class Pass { SHADOW, BORDER, FILL }

    private data class StyledRange(
        val start: Int,
        val end: Int,
        val style: AssStyle,
        val font: AssFontResolver.ResolvedFont
    ) {
        fun configure(paint: TextPaint) {
            paint.typeface = font.typeface
            paint.isFakeBoldText = font.fakeBold || (style.weight >= 600 && !font.typeface.isBold)
            paint.textSkewX = font.skew
            paint.isUnderlineText = style.underline
            paint.isStrikeThruText = style.strikeout
            paint.textSize = (style.size * style.scaleY).coerceIn(0.1f, 100_000f)
            paint.textScaleX = (style.scaleX / style.scaleY.coerceAtLeast(0.001f)).coerceIn(0.001f, 1000f)
            paint.letterSpacing = (style.spacing / (paint.textSize * paint.textScaleX)).coerceIn(-1f, 10f)
        }
    }

    private data class Piece(
        val range: StyledRange,
        val start: Int,
        val end: Int,
        val contextStart: Int,
        val contextEnd: Int,
        val rtl: Boolean,
        val x: Float,
        val width: Float
    )
    private data class Line(val pieces: List<Piece>, val width: Float, val ascent: Float, val descent: Float) {
        val height: Float get() = ascent + descent
    }
    private data class DialogueLayout(val text: String, val lines: List<Line>, val height: Float)
}
