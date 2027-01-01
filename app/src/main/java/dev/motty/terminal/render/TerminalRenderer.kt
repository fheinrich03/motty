package dev.motty.terminal.render

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.Log
import dev.motty.terminal.GhosttyTerminal
import dev.motty.terminal.TerminalSnapshot
import dev.motty.theme.TerminalColors
import dev.motty.theme.Themes
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

/**
 * Draws a [GhosttyTerminal] with OpenGL ES 3.0, the way Ghostty's own renderers do: one pass of
 * cell backgrounds, then instanced glyph quads from a [GlyphAtlas], then decorations and the
 * cursor. Each frame takes one snapshot of the terminal (one JNI call).
 */
internal class TerminalRenderer(
    textSizePx: Float,
    private val onGridSize: (cols: Int, rows: Int, cellWidth: Int, cellHeight: Int) -> Unit,
) : GLSurfaceView.Renderer {
    @Volatile
    var terminal: GhosttyTerminal? = null

    private val atlas = GlyphAtlas(textSizePx)
    val cellWidth get() = atlas.cellWidth
    val cellHeight get() = atlas.cellHeight

    private val snapshot = TerminalSnapshot()

    /** The theme's terminal colours for the frame being built: selection and the glyph under the cursor. */
    private var theme: TerminalColors = Themes.terminalColors
    private var viewportWidth = 1
    private var viewportHeight = 1

    private var rectProgram = 0
    private var glyphProgram = 0
    private var rectViewport = 0
    private var glyphViewport = 0
    private var glyphAtlasUniform = 0
    private var quadBuffer = 0
    private var rectVao = 0
    private var glyphVao = 0
    private var rectInstances = 0
    private var glyphInstances = 0

    private var rects = InstanceData(RECT_FLOATS)
    private var glyphs = InstanceData(GLYPH_FLOATS)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        rectProgram = Shaders.program(Shaders.RECT_VERTEX, Shaders.RECT_FRAGMENT)
        glyphProgram = Shaders.program(Shaders.GLYPH_VERTEX, Shaders.GLYPH_FRAGMENT)
        rectViewport = GLES30.glGetUniformLocation(rectProgram, "u_viewport")
        glyphViewport = GLES30.glGetUniformLocation(glyphProgram, "u_viewport")
        glyphAtlasUniform = GLES30.glGetUniformLocation(glyphProgram, "u_atlas")

        val buffers = IntArray(3)
        GLES30.glGenBuffers(3, buffers, 0)
        quadBuffer = buffers[0]
        rectInstances = buffers[1]
        glyphInstances = buffers[2]
        val quad = floatBuffer(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadBuffer)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.capacity() * 4, quad, GLES30.GL_STATIC_DRAW)

        val vaos = IntArray(2)
        GLES30.glGenVertexArrays(2, vaos, 0)
        rectVao = vaos[0]
        glyphVao = vaos[1]
        setUpVao(rectVao, rectInstances, intArrayOf(4, 4))
        setUpVao(glyphVao, glyphInstances, intArrayOf(4, 4, 4, 1))

        atlas.createTexture()
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
    }

    /** Binds the unit quad at location 0 and per-instance attributes of [sizes] floats from 1 on. */
    private fun setUpVao(vao: Int, instances: Int, sizes: IntArray) {
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadBuffer)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instances)
        val stride = sizes.sum() * 4
        var offset = 0
        sizes.forEachIndexed { i, size ->
            val location = i + 1
            GLES30.glEnableVertexAttribArray(location)
            GLES30.glVertexAttribPointer(location, size, GLES30.GL_FLOAT, false, stride, offset)
            GLES30.glVertexAttribDivisor(location, 1)
            offset += size * 4
        }
        GLES30.glBindVertexArray(0)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = max(1, width)
        viewportHeight = max(1, height)
        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
        val cols = max(1, viewportWidth / atlas.cellWidth)
        val rows = max(1, viewportHeight / atlas.cellHeight)
        onGridSize(cols, rows, atlas.cellWidth, atlas.cellHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val terminal = terminal
        if (terminal == null) {
            val background = Themes.terminalColors.background
            GLES30.glClearColor(red(background), green(background), blue(background), 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }
        // A theme change reaches a terminal here, on the render thread, before its next snapshot.
        terminal.syncThemeColors()
        theme = Themes.terminalColors
        terminal.snapshot(snapshot)
        if (!buildFrame()) {
            // The atlas ran out of room: start it over and build the frame again.
            atlas.clear()
            if (!buildFrame()) Log.w(TAG, "glyph atlas too small for one frame")
        }

        val bg = snapshot.defaultBackground
        GLES30.glClearColor(red(bg), green(bg), blue(bg), 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        drawRects(rects, 0, rects.backgroundCount)
        drawGlyphs()
        drawRects(rects, rects.backgroundCount, rects.count - rects.backgroundCount)
    }

    /** Fills [rects] and [glyphs] from [snapshot]. Returns false if the atlas is full. */
    private fun buildFrame(): Boolean {
        rects.reset()
        glyphs.reset()
        val s = snapshot
        val cols = s.cols
        val rows = s.rows
        if (cols == 0 || rows == 0) return true
        val cw = atlas.cellWidth.toFloat()
        val ch = atlas.cellHeight.toFloat()
        val cursorIndex = if (s.cursorVisible) s.cursorY * cols + s.cursorX else -1
        val cursorColor = if (s.cursorColor >= 0) s.cursorColor else s.defaultForeground
        val blockCursor = s.cursorStyle == TerminalSnapshot.CURSOR_BLOCK

        // Pass 1: backgrounds that differ from the default (and the block cursor).
        for (index in 0 until cols * rows) {
            val flags = s.flags(index)
            val (_, bg) = colors(index, flags)
            val x = (index % cols) * cw
            val y = (index / cols) * ch
            if (index == cursorIndex && blockCursor) {
                rects.add(x, y, cw, ch, cursorColor, 1f)
            } else if (bg != s.defaultBackground) {
                rects.add(x, y, cw, ch, bg, 1f)
            }
        }
        rects.backgroundCount = rects.count

        // Pass 2: glyphs, and decorations into the second half of rects.
        val thickness = max(1f, ch / 16f)
        for (index in 0 until cols * rows) {
            val flags = s.flags(index)
            val wide = (flags shr TerminalSnapshot.WIDE_SHIFT) and TerminalSnapshot.WIDE_MASK
            if (wide == TerminalSnapshot.WIDE_SPACER_TAIL || wide == TerminalSnapshot.WIDE_SPACER_HEAD) continue
            var (fg, _) = colors(index, flags)
            if (index == cursorIndex && blockCursor) fg = theme.cursorText
            val alpha = if (flags and TerminalSnapshot.FLAG_FAINT != 0) 0.5f else 1f
            val x = (index % cols) * cw
            val y = (index / cols) * ch
            val isWide = wide == TerminalSnapshot.WIDE_WIDE
            val width = if (isWide) cw * 2 else cw

            val codepoint = s.codepoint(index)
            if (codepoint > 0x20 && flags and TerminalSnapshot.FLAG_INVISIBLE == 0) {
                val text = s.grapheme(index) ?: String(Character.toChars(codepoint))
                val glyph = atlas.glyph(
                    text,
                    bold = flags and TerminalSnapshot.FLAG_BOLD != 0,
                    italic = flags and TerminalSnapshot.FLAG_ITALIC != 0,
                    wide = isWide,
                ) ?: return false
                glyphs.addGlyph(x, y, width, ch, glyph, fg, alpha)
            }

            val underline = (flags shr TerminalSnapshot.UNDERLINE_SHIFT) and TerminalSnapshot.UNDERLINE_MASK
            if (underline != 0) {
                rects.add(x, y + atlas.underlineY, width, thickness, fg, alpha)
                if (underline == UNDERLINE_DOUBLE) rects.add(x, y + atlas.underlineY - 2 * thickness, width, thickness, fg, alpha)
            }
            if (flags and TerminalSnapshot.FLAG_STRIKETHROUGH != 0) rects.add(x, y + ch / 2f, width, thickness, fg, alpha)
            if (flags and TerminalSnapshot.FLAG_OVERLINE != 0) rects.add(x, y, width, thickness, fg, alpha)
        }

        if (cursorIndex >= 0 && !blockCursor) {
            val x = s.cursorX * cw
            val y = s.cursorY * ch
            val line = max(2f, thickness * 2)
            when (s.cursorStyle) {
                TerminalSnapshot.CURSOR_BAR -> rects.add(x, y, line, ch, cursorColor, 1f)
                TerminalSnapshot.CURSOR_UNDERLINE -> rects.add(x, y + ch - line, cw, line, cursorColor, 1f)
                else -> {
                    rects.add(x, y, cw, line, cursorColor, 1f)
                    rects.add(x, y + ch - line, cw, line, cursorColor, 1f)
                    rects.add(x, y, line, ch, cursorColor, 1f)
                    rects.add(x + cw - line, y, line, ch, cursorColor, 1f)
                }
            }
        }
        return true
    }

    /** The cell's foreground and background: inverse video applied, or the theme's selection colours if selected. */
    private fun colors(index: Int, flags: Int): Pair<Int, Int> {
        if (flags and TerminalSnapshot.FLAG_SELECTED != 0) return theme.selectionForeground to theme.selectionBackground
        val s = snapshot
        val fg = if (flags and TerminalSnapshot.FLAG_HAS_FG != 0) s.foreground(index) else s.defaultForeground
        val bg = if (flags and TerminalSnapshot.FLAG_HAS_BG != 0) s.background(index) else s.defaultBackground
        return if (flags and TerminalSnapshot.FLAG_INVERSE != 0) bg to fg else fg to bg
    }

    private fun drawRects(data: InstanceData, first: Int, count: Int) {
        if (count <= 0) return
        GLES30.glUseProgram(rectProgram)
        GLES30.glUniform2f(rectViewport, viewportWidth.toFloat(), viewportHeight.toFloat())
        upload(rectInstances, data, first, count)
        GLES30.glBindVertexArray(rectVao)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, count)
        GLES30.glBindVertexArray(0)
    }

    private fun drawGlyphs() {
        if (glyphs.count == 0) return
        GLES30.glUseProgram(glyphProgram)
        GLES30.glUniform2f(glyphViewport, viewportWidth.toFloat(), viewportHeight.toFloat())
        GLES30.glUniform1i(glyphAtlasUniform, 0)
        atlas.bind()
        upload(glyphInstances, glyphs, 0, glyphs.count)
        GLES30.glBindVertexArray(glyphVao)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, glyphs.count)
        GLES30.glBindVertexArray(0)
    }

    private fun upload(buffer: Int, data: InstanceData, first: Int, count: Int) {
        val floats = data.buffer(first, count)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffer)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, count * data.stride * 4, floats, GLES30.GL_STREAM_DRAW)
    }

    /** A growable array of per-instance floats. */
    private class InstanceData(val stride: Int) {
        private var array = FloatArray(stride * 1024)
        private var direct: FloatBuffer = floatBuffer(array.size)
        var count = 0
            private set
        var backgroundCount = 0

        fun reset() {
            count = 0
            backgroundCount = 0
        }

        private fun next(): Int {
            if ((count + 1) * stride > array.size) {
                array = array.copyOf(array.size * 2)
                direct = floatBuffer(array.size)
            }
            return count++ * stride
        }

        fun add(x: Float, y: Float, w: Float, h: Float, rgb: Int, alpha: Float) {
            val i = next()
            array[i] = x
            array[i + 1] = y
            array[i + 2] = w
            array[i + 3] = h
            array[i + 4] = red(rgb)
            array[i + 5] = green(rgb)
            array[i + 6] = blue(rgb)
            array[i + 7] = alpha
        }

        fun addGlyph(x: Float, y: Float, w: Float, h: Float, glyph: GlyphAtlas.Glyph, rgb: Int, alpha: Float) {
            val i = next()
            array[i] = x
            array[i + 1] = y
            array[i + 2] = w
            array[i + 3] = h
            array[i + 4] = glyph.u0
            array[i + 5] = glyph.v0
            array[i + 6] = glyph.u1
            array[i + 7] = glyph.v1
            array[i + 8] = red(rgb)
            array[i + 9] = green(rgb)
            array[i + 10] = blue(rgb)
            array[i + 11] = alpha
            array[i + 12] = if (glyph.isColor) 1f else 0f
        }

        fun buffer(first: Int, count: Int): FloatBuffer {
            direct.clear()
            direct.put(array, first * stride, count * stride)
            direct.flip()
            return direct
        }
    }

    companion object {
        private const val TAG = "TerminalRenderer"
        private const val RECT_FLOATS = 8
        private const val GLYPH_FLOATS = 13
        private const val UNDERLINE_DOUBLE = 2

        private fun red(rgb: Int) = ((rgb shr 16) and 0xFF) / 255f
        private fun green(rgb: Int) = ((rgb shr 8) and 0xFF) / 255f
        private fun blue(rgb: Int) = (rgb and 0xFF) / 255f

        private fun floatBuffer(size: Int): FloatBuffer =
            ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        private fun floatBuffer(values: FloatArray): FloatBuffer = floatBuffer(values.size).apply {
            put(values)
            flip()
        }
    }
}
