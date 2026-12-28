package dev.motty.terminal.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import kotlin.math.ceil
import kotlin.math.max

/**
 * Glyphs rasterized with [Paint] into one OpenGL texture, in slots of one cell (two for wide
 * characters). Mono glyphs are drawn white so the shader can tint them; color glyphs (emoji)
 * keep their colors. Use only on the GL thread.
 */
internal class GlyphAtlas(textSizePx: Float) {
    class Glyph(val u0: Float, val v0: Float, val u1: Float, val v1: Float, val isColor: Boolean)

    private val paints = Array(4) { style ->
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, style)
            textSize = textSizePx
            color = Color.WHITE
        }
    }

    val cellWidth: Int
    val cellHeight: Int
    private val baseline: Float

    init {
        val paint = paints[Typeface.NORMAL]
        val metrics = paint.fontMetrics
        cellWidth = max(1, ceil(paint.measureText("M")).toInt())
        cellHeight = max(1, ceil(metrics.descent - metrics.ascent + metrics.leading).toInt())
        baseline = -metrics.ascent + metrics.leading / 2f
    }

    val underlineY: Int get() = (baseline + 2f).toInt().coerceAtMost(cellHeight - 1)

    private var texture = 0
    private val glyphs = HashMap<GlyphKey, Glyph>()
    private var nextX = 0
    private var nextY = 0
    private val slotBitmaps = HashMap<Int, Bitmap>()

    private data class GlyphKey(val text: String, val style: Int, val wide: Boolean)

    /** Creates the texture. Call when the GL context is (re)created; earlier glyphs are dropped. */
    fun createTexture() {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, SIZE, SIZE, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        clear()
    }

    fun bind() {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
    }

    /**
     * The atlas entry for [text], rasterizing it first if needed. Returns null if the atlas is
     * full; the caller then calls [clear] and redraws the frame.
     */
    fun glyph(text: String, bold: Boolean, italic: Boolean, wide: Boolean): Glyph? {
        val style = (if (bold) Typeface.BOLD else 0) or (if (italic) Typeface.ITALIC else 0)
        val key = GlyphKey(text, style, wide)
        glyphs[key]?.let { return it }

        val width = if (wide) cellWidth * 2 else cellWidth
        if (nextX + width > SIZE) {
            nextX = 0
            nextY += cellHeight
        }
        if (nextY + cellHeight > SIZE) return null

        val bitmap = rasterize(text, paints[style], width)
        val isColor = hasColor(bitmap)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, nextX, nextY, bitmap)

        val glyph = Glyph(
            u0 = nextX.toFloat() / SIZE,
            v0 = nextY.toFloat() / SIZE,
            u1 = (nextX + width).toFloat() / SIZE,
            v1 = (nextY + cellHeight).toFloat() / SIZE,
            isColor = isColor,
        )
        glyphs[key] = glyph
        nextX += width
        return glyph
    }

    fun clear() {
        glyphs.clear()
        nextX = 0
        nextY = 0
    }

    private fun rasterize(text: String, paint: Paint, width: Int): Bitmap {
        val bitmap = slotBitmaps.getOrPut(width) { Bitmap.createBitmap(width, cellHeight, Bitmap.Config.ARGB_8888) }
        bitmap.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bitmap)
        val measured = paint.measureText(text)
        if (measured > width && measured > 0f) {
            // Emoji and other glyphs wider than their cells are scaled down to fit.
            val scale = width / measured
            canvas.save()
            canvas.scale(scale, scale, 0f, baseline)
            canvas.drawText(text, 0f, baseline, paint)
            canvas.restore()
        } else {
            canvas.drawText(text, (width - measured) / 2f, baseline, paint)
        }
        return bitmap
    }

    /** True if the glyph has non-gray pixels, as color emoji do. */
    private fun hasColor(bitmap: Bitmap): Boolean {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.any { p ->
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            r != g || g != b
        }
    }

    companion object {
        const val SIZE = 2048
    }
}
