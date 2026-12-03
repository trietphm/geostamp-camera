package io.github.trietphm.geostamp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the stamp block (big time, date, weekday, address, coordinates, note) into a bitmap.
 *
 * The same code renders both the live preview overlay and the stamp burned into the saved photo,
 * so what you see on screen is what ends up in the file. All sizes scale with [imageWidth]
 * against a 1080 px reference, which keeps the stamp proportional at any resolution.
 */
object StampRenderer {
    private const val REFERENCE_WIDTH = 1080f
    private val ACCENT = Color.rgb(255, 196, 0)

    fun margin(imageWidth: Int): Float = 36f * imageWidth / REFERENCE_WIDTH

    fun render(info: StampInfo, imageWidth: Int): Bitmap {
        val s = imageWidth / REFERENCE_WIDTH
        val pad = 28f * s
        val barWidth = 7f * s
        val gap = 22f * s
        val lineGap = 6f * s
        val maxContentWidth = max(1, (imageWidth * 0.86f - 2 * pad).toInt())

        val timePaint = textPaint(104f * s, bold = true, s)
        val datePaint = textPaint(34f * s, bold = true, s)
        val dayPaint = textPaint(32f * s, bold = false, s)
        val bodyPaint = textPaint(32f * s, bold = false, s)
        val notePaint = textPaint(32f * s, bold = true, s).apply { color = ACCENT }

        // Header: "14:32 | 03/12/2026
        //               |  Thursday"
        val timeText = info.timeText()
        val dateText = info.dateText()
        val dayText = info.weekdayText()
        val timeHeight = capHeight(timePaint)
        val timeWidth = timePaint.measureText(timeText)
        val sideWidth = max(datePaint.measureText(dateText), dayPaint.measureText(dayText))
        val headerWidth = timeWidth + gap + barWidth + gap + sideWidth

        // Body lines, wrapped to the available width.
        val body = buildList {
            add(info.placeText() to bodyPaint)
            info.coordinatesText()?.let { add(it to bodyPaint) }
            info.detailsText()?.let { add(it to bodyPaint) }
            if (info.note.isNotBlank()) add(info.note.trim() to notePaint)
        }.filter { it.first.isNotEmpty() }
            .map { (text, paint) -> layout(text, paint, maxContentWidth) }

        val bodyWidth = body.maxOfOrNull { widest(it) } ?: 0f
        val bodyHeight = body.sumOf { it.height } + lineGap * max(0, body.size - 1)
        val contentWidth = min(max(headerWidth, bodyWidth), maxContentWidth.toFloat())

        val width = ceil(contentWidth + 2 * pad).toInt()
        val bodyTop = pad + timeHeight + gap * 1.1f
        val height = ceil(if (body.isEmpty()) pad + timeHeight + pad else bodyTop + bodyHeight + pad).toInt()

        val bitmap = Bitmap.createBitmap(max(1, width), max(1, height), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(96, 0, 0, 0) }
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), 18f * s, 18f * s, bg)

        // Big time.
        val timeBaseline = pad + timeHeight
        canvas.drawText(timeText, pad, timeBaseline, timePaint)

        // Accent bar between time and date.
        val barX = pad + timeWidth + gap
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT }
        canvas.drawRoundRect(RectF(barX, pad, barX + barWidth, timeBaseline), barWidth / 2, barWidth / 2, barPaint)

        // Date on top, weekday at the bottom, aligned with the time.
        val sideX = barX + barWidth + gap
        canvas.drawText(dateText, sideX, pad + capHeight(datePaint), datePaint)
        canvas.drawText(dayText, sideX, timeBaseline, dayPaint)

        // Body.
        var y = bodyTop
        for (layout in body) {
            canvas.save()
            canvas.translate(pad, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + lineGap
        }
        return bitmap
    }

    private fun textPaint(size: Float, bold: Boolean, s: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = size
        typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        setShadowLayer(3f * s, 0f, 1.5f * s, Color.argb(160, 0, 0, 0))
    }

    /** Height of digits above the baseline, used to align text tightly. */
    private fun capHeight(paint: Paint): Float {
        val bounds = Rect()
        paint.getTextBounds("0123456789", 0, 10, bounds)
        return -bounds.top.toFloat()
    }

    private fun layout(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setMaxLines(3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

    private fun widest(layout: StaticLayout): Float =
        (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: 0f
}
