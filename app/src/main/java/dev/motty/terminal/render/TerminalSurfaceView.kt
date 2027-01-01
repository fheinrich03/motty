package dev.motty.terminal.render

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.text.InputType
import android.util.TypedValue
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import dev.motty.data.AppSettings
import dev.motty.terminal.HostClipboard
import dev.motty.terminal.TerminalKey
import dev.motty.terminal.TerminalMods
import dev.motty.terminal.TerminalSession
import dev.motty.theme.Themes
import kotlin.math.abs

/**
 * The terminal on screen: a GPU-rendered [GLSurfaceView] that also takes soft and hardware
 * keyboard input, scroll gestures and text selection for the attached [TerminalSession].
 */
@SuppressLint("ViewConstructor")
class TerminalSurfaceView(context: Context, textSizeSp: Float = DEFAULT_TEXT_SIZE_SP) : GLSurfaceView(context) {
    internal var session: TerminalSession? = null
        private set
    private var grid: IntArray? = null

    private val renderer = TerminalRenderer(
        textSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSizeSp, resources.displayMetrics),
    ) { cols, rows, cellWidth, cellHeight ->
        grid = intArrayOf(cols, rows, cellWidth, cellHeight)
        session?.resize(cols, rows, cellWidth, cellHeight)
    }

    val cellWidth get() = renderer.cellWidth
    val cellHeight get() = renderer.cellHeight

    private val selection = TerminalSelection(this)

    /** True from a long press that selected a word until the finger lifts: moving extends the selection. */
    private var dragSelecting = false

    /** Whether the current gesture scrolls; decided once, at its first move. */
    private var scrollingVertically: Boolean? = null

    /** Rows sent for the current drag; it follows the finger from where it went down. */
    private var draggedRows = 0

    /** True if the last touch-down stopped a fling: its tap does nothing else. */
    private var downStoppedFling = false

    private val scroller = OverScroller(context)
    private var flingLastY = 0
    private var flingRemainder = 0f
    private var flingX = 0f
    private var flingY = 0f

    /** True while a fling keeps scrolling after the finger lifted. */
    internal val isFlinging get() = !scroller.isFinished

    private val flingStep = object : Runnable {
        override fun run() {
            val session = session
            if (session == null || !scroller.computeScrollOffset()) return
            flingRemainder += (scroller.currY - flingLastY) * scrollFactor / renderer.cellHeight
            flingLastY = scroller.currY
            val rows = flingRemainder.toInt()
            if (rows != 0) {
                flingRemainder -= rows
                session.swipe(rows, flingX, flingY)
            }
            postOnAnimation(this)
        }
    }

    /** Settings › Terminal › Scroll speed: rows per finger distance, 1 for one row per cell height. */
    private val scrollFactor get() = AppSettings.scrollSpeed.label.removeSuffix("×").toFloat()

    private fun stopFling() {
        scroller.forceFinished(true)
        removeCallbacks(flingStep)
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            downStoppedFling = isFlinging
            stopFling()
            scrollingVertically = null
            draggedRows = 0
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (downStoppedFling) return true
            when {
                selection.isActive -> selection.finish()
                // Programs that track the mouse get the tap as a click; the toolbar still opens the keyboard.
                session?.tap(e.x, e.y) == true -> requestFocus()
                else -> showKeyboard()
            }
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (session == null) return
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            dragSelecting = selection.startAt(e.x, e.y)
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            val down = e1 ?: return false
            val vertical = scrollingVertically ?: (abs(e2.y - down.y) >= abs(e2.x - down.x)).also { scrollingVertically = it }
            if (!vertical) return false
            // Measured from the touch-down, so the distance the touch slop held back scrolls too.
            val rows = ((down.y - e2.y) * scrollFactor / renderer.cellHeight).toInt()
            if (rows != draggedRows) {
                session?.swipe(rows - draggedRows, e2.x, e2.y)
                draggedRows = rows
            }
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            val down = e1 ?: return false
            if (scrollingVertically != true || session == null) return false
            flingRemainder = (down.y - e2.y) * scrollFactor / renderer.cellHeight - draggedRows
            flingLastY = 0
            flingX = e2.x
            flingY = e2.y
            scroller.fling(0, 0, 0, -velocityY.toInt(), 0, 0, Int.MIN_VALUE, Int.MAX_VALUE)
            postOnAnimation(flingStep)
            return true
        }
    })

    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        isFocusable = true
        isFocusableInTouchMode = true
    }

    private val screenChanged: () -> Unit = {
        requestRender()
        if (selection.isActive) post { selection.refresh() }
    }

    private val themeChanged: () -> Unit = { requestRender() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Themes.addListener(themeChanged)
        requestRender()
    }

    override fun onDetachedFromWindow() {
        Themes.removeListener(themeChanged)
        super.onDetachedFromWindow()
    }

    private val hostClipboard: (HostClipboard) -> Unit = { content -> post { selection.hostClipboard(content) } }

    fun attach(session: TerminalSession) {
        this.session = session
        renderer.terminal = session.terminal
        session.onScreenChanged = screenChanged
        session.onHostClipboard = hostClipboard
        grid?.let { (cols, rows, cellWidth, cellHeight) -> session.resize(cols, rows, cellWidth, cellHeight) }
        requestRender()
    }

    fun detach() {
        stopFling()
        selection.finish()
        // A view that replaced this one (e.g. for a new text size) may already own the session.
        session?.let { attached ->
            if (attached.onScreenChanged === screenChanged) attached.onScreenChanged = null
            if (attached.onHostClipboard === hostClipboard) attached.onHostClipboard = null
        }
        session = null
        renderer.terminal = null
    }

    /** Sees key events before the terminal, for keys the app remaps such as the volume keys. True consumes the event. */
    var keyInterceptor: ((KeyEvent) -> Boolean)? = null

    fun showKeyboard() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, 0)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handled = gestures.onTouchEvent(event)
        if (!dragSelecting) return handled || super.onTouchEvent(event)
        // The gesture detector ignores the rest of a long press, so follow the finger here.
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> selection.dragTo(event.x, event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragSelecting = false
        }
        return true
    }

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // Like other Android terminals: no suggestions or autocorrect, and no fullscreen editor.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_ACTION_NONE
        return TerminalInputConnection()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyInterceptor?.invoke(event) == true) return true
        val session = session ?: return super.onKeyDown(keyCode, event)
        var mods = 0
        if (event.isCtrlPressed) mods = mods or TerminalMods.CTRL
        if (event.isAltPressed) mods = mods or TerminalMods.ALT
        if (event.isShiftPressed) mods = mods or TerminalMods.SHIFT

        val key = specialKey(keyCode)
        if (key != null) {
            session.sendKey(key, mods)
            return true
        }
        val unicode = event.getUnicodeChar(event.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK).inv())
        if (unicode != 0 && unicode and KeyCharacterMap.COMBINING_ACCENT == 0) {
            session.typeText(String(Character.toChars(unicode)), mods and TerminalMods.SHIFT.inv())
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        keyInterceptor?.invoke(event) == true || super.onKeyUp(keyCode, event)

    /** Receives soft keyboard input and passes it to the session as soon as it is committed. */
    private inner class TerminalInputConnection : BaseInputConnection(this@TerminalSurfaceView, true) {
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            super.commitText(text, newCursorPosition)
            flush()
            return true
        }

        override fun finishComposingText(): Boolean {
            super.finishComposingText()
            flush()
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            // Keyboards send this for backspace; the text to delete lives on the host.
            val editable = editable
            if (editable != null && editable.isNotEmpty()) return super.deleteSurroundingText(beforeLength, afterLength)
            repeat(beforeLength.coerceAtLeast(if (afterLength == 0) 1 else 0)) { session?.sendKey(TerminalKey.BACKSPACE) }
            repeat(afterLength) { session?.sendKey(TerminalKey.DELETE) }
            return true
        }

        private fun flush() {
            val editable = editable ?: return
            val text = editable.toString()
            editable.clear()
            if (text.isNotEmpty()) session?.typeText(text)
        }
    }

    companion object {
        const val DEFAULT_TEXT_SIZE_SP = 13f

        private fun specialKey(keyCode: Int): Int? = when (keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> TerminalKey.ENTER
            KeyEvent.KEYCODE_DEL -> TerminalKey.BACKSPACE
            KeyEvent.KEYCODE_FORWARD_DEL -> TerminalKey.DELETE
            KeyEvent.KEYCODE_TAB -> TerminalKey.TAB
            KeyEvent.KEYCODE_ESCAPE -> TerminalKey.ESCAPE
            KeyEvent.KEYCODE_DPAD_UP -> TerminalKey.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> TerminalKey.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> TerminalKey.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> TerminalKey.RIGHT
            KeyEvent.KEYCODE_MOVE_HOME -> TerminalKey.HOME
            KeyEvent.KEYCODE_MOVE_END -> TerminalKey.END
            KeyEvent.KEYCODE_PAGE_UP -> TerminalKey.PAGE_UP
            KeyEvent.KEYCODE_PAGE_DOWN -> TerminalKey.PAGE_DOWN
            KeyEvent.KEYCODE_INSERT -> TerminalKey.INSERT
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> TerminalKey.function(keyCode - KeyEvent.KEYCODE_F1 + 1)
            else -> null
        }
    }
}
