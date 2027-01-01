package dev.motty.terminal.render

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.widget.PopupWindow
import android.widget.Toast
import dev.motty.terminal.GhosttyTerminal
import dev.motty.terminal.HostClipboard
import dev.motty.terminal.TerminalSession
import dev.motty.theme.Themes
import kotlin.math.roundToInt

/**
 * Text selection on a [TerminalSurfaceView]: long press selects a word, two handles move its
 * ends, and a floating toolbar offers Copy and Paste. The selection itself lives in
 * libghostty-vt, which also draws it; this class only turns touches into cells.
 */
internal class TerminalSelection(private val view: TerminalSurfaceView) {
    private val context: Context = view.context
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private val handles = listOf(Handle(GhosttyTerminal.SELECTION_START), Handle(GhosttyTerminal.SELECTION_END))
    private var actionMode: ActionMode? = null

    /** Where the toolbar points when it only offers Paste (long press on an empty cell). */
    private var pasteOnlyAt: Rect? = null

    /** Which end follows the finger after a long press, until it lifts. */
    private var dragging = GhosttyTerminal.SELECTION_END

    /** The long-pressed cell as col * 65536 + row; the word stays whole until the finger leaves it. */
    private var pressedCell = -1

    /** True while a selection or the paste toolbar is shown. Read from any thread. */
    @Volatile
    var isActive = false
        private set

    private val session: TerminalSession? get() = view.session
    private val cellWidth get() = view.cellWidth
    private val cellHeight get() = view.cellHeight

    /** Long press at view pixel ([x], [y]): select the word there, or offer Paste. True if a word was selected. */
    fun startAt(x: Float, y: Float): Boolean {
        val session = session ?: return false
        finish()
        val col = (x / cellWidth).toInt().coerceIn(0, session.cols - 1)
        val row = (y / cellHeight).toInt().coerceIn(0, session.rows - 1)
        isActive = true
        val selected = session.terminal.selectWord(col, row)
        if (selected) {
            dragging = GhosttyTerminal.SELECTION_END
            pressedCell = col * 65536 + row
            view.requestRender()
            refresh()
        } else {
            pasteOnlyAt = Rect(x.toInt(), y.toInt(), x.toInt() + 1, y.toInt() + 1)
        }
        showToolbar()
        // Nothing selected and nothing to paste: no toolbar to show.
        if (actionMode == null) finish()
        return selected
    }

    /** The finger moved on after the long press: the selection's end follows it. */
    fun dragTo(x: Float, y: Float) {
        val session = session ?: return
        val col = (x / cellWidth).toInt().coerceIn(0, session.cols - 1)
        val row = (y / cellHeight).toInt().coerceIn(0, session.rows - 1)
        if (col * 65536 + row == pressedCell) return
        pressedCell = -1
        moveEnd(dragging, col, row)?.let { dragging = it }
    }

    private fun moveEnd(which: Int, col: Int, row: Int): Int? {
        val now = session?.terminal?.moveSelection(which, col, row) ?: return null
        if (now < 0) return null
        view.requestRender()
        refresh()
        return now
    }

    /** Places the handles and the toolbar on the selection, or ends it if the selection is gone. */
    fun refresh() {
        if (!isActive || pasteOnlyAt != null) return
        val session = session ?: return finish()
        val bounds = session.terminal.selectionBounds() ?: return finish()
        val (startCol, startRow, endCol, endRow) = bounds
        for (handle in handles) {
            if (handle.which == GhosttyTerminal.SELECTION_START) {
                handle.place(startCol * cellWidth, (startRow + 1) * cellHeight, startRow, session.rows)
            } else {
                handle.place((endCol + 1) * cellWidth, (endRow + 1) * cellHeight, endRow, session.rows)
            }
        }
        actionMode?.invalidateContentRect()
    }

    /** Hides the selection, its handles and the toolbar. */
    fun finish() {
        if (!isActive) return
        isActive = false
        pasteOnlyAt = null
        handles.forEach { it.hide() }
        actionMode?.let {
            actionMode = null
            it.finish()
        }
        session?.terminal?.clearSelection()
        view.requestRender()
    }

    private fun showToolbar() {
        actionMode = view.startActionMode(ToolbarCallback(), ActionMode.TYPE_FLOATING)
    }

    private fun copy() {
        val text = session?.terminal?.selectionText()
        finish()
        if (text.isNullOrEmpty()) return
        setClipboard(text)
        // Android 13 and later confirm copies themselves.
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    private fun paste() {
        finish()
        val session = session ?: return
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (text.isNullOrEmpty() || session.paste(text)) return
        AlertDialog.Builder(context)
            .setTitle("Paste text with line breaks?")
            .setMessage("The program doesn't use bracketed paste, so each line break runs what comes before it.")
            .setPositiveButton("Paste") { _, _ -> session.paste(text, allowUnsafe = true) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** The program set the clipboard (OSC 52), for example tmux or vim copying. Call on the UI thread. */
    fun hostClipboard(content: HostClipboard) {
        when (content) {
            is HostClipboard.Text -> setClipboard(content.text)
            is HostClipboard.TooLarge -> Toast.makeText(
                context,
                "Copy from the host ignored: ${content.bytes / 1024} KB is over the ${MAX_HOST_CLIPBOARD_KB} KB limit",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun setClipboard(text: String) {
        clipboard?.setPrimaryClip(ClipData.newPlainText("motty", text))
    }

    private inner class ToolbarCallback : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            if (pasteOnlyAt == null) menu.add(Menu.NONE, android.R.id.copy, 0, android.R.string.copy)
            if (clipboard?.hasPrimaryClip() == true) menu.add(Menu.NONE, android.R.id.paste, 1, android.R.string.paste)
            return menu.size() > 0
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            when (item.itemId) {
                android.R.id.copy -> copy()
                android.R.id.paste -> paste()
                else -> return false
            }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            // Dismissed by the system (Back, tap outside): end the selection too.
            if (actionMode === mode) {
                actionMode = null
                finish()
            }
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            pasteOnlyAt?.let { return outRect.set(it) }
            val bounds = session?.terminal?.selectionBounds() ?: return outRect.setEmpty()
            val (startCol, startRow, endCol, endRow) = bounds
            val singleRow = startRow == endRow
            // Clamped to the view, so a selection scrolled out of sight still gets a valid rect.
            val top = (startRow * cellHeight).coerceIn(0, view.height - 1)
            outRect.set(
                if (singleRow) startCol * cellWidth else 0,
                top,
                if (singleRow) (endCol + 1) * cellWidth else view.width,
                ((endRow + 1) * cellHeight).coerceIn(top + 1, view.height),
            )
        }
    }

    /**
     * A selection handle in its own popup window, so it can hang below the terminal's last row.
     * Its tip touches the bottom-left corner of the first selected cell (start) or the
     * bottom-right corner of the last one (end).
     */
    private inner class Handle(var which: Int) {
        private val size = (HANDLE_SIZE_DP * context.resources.displayMetrics.density).roundToInt()
        private val shape = HandleView()
        private val popup = PopupWindow(shape, size, size, false).apply {
            isClippingEnabled = false
            isTouchable = true
        }
        private val surfaceInWindow = IntArray(2)
        private val surfaceOnScreen = IntArray(2)

        /** Puts the tip at view pixel ([tipX], [tipY]), hidden if [row] is scrolled away. */
        fun place(tipX: Int, tipY: Int, row: Int, rows: Int) {
            if (row !in 0 until rows || !view.isAttachedToWindow) return hide()
            shape.invalidate()
            view.getLocationInWindow(surfaceInWindow)
            val x = surfaceInWindow[0] + tipX - if (which == GhosttyTerminal.SELECTION_START) size else 0
            val y = surfaceInWindow[1] + tipY
            if (popup.isShowing) popup.update(x, y, size, size) else popup.showAtLocation(view, Gravity.NO_GRAVITY, x, y)
        }

        fun hide() {
            if (popup.isShowing) popup.dismiss()
        }

        /** Moves this end to the cell at the tip, the tip being at view pixel ([x], [y]). */
        fun dragTipTo(x: Float, y: Float) {
            val session = session ?: return
            val start = which == GhosttyTerminal.SELECTION_START
            val col = ((x / cellWidth).roundToInt() - if (start) 0 else 1).coerceIn(0, session.cols - 1)
            val row = ((y / cellHeight).roundToInt() - 1).coerceIn(0, session.rows - 1)
            val now = moveEnd(which, col, row) ?: return
            if (now != which) {
                // Dragged past the other end: the two handles swap roles.
                handles.forEach { it.which = 1 - it.which }
                refresh()
            }
        }

        @SuppressLint("ViewConstructor")
        private inner class HandleView : View(context) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            private var tipOffsetX = 0f
            private var tipOffsetY = 0f

            override fun onDraw(canvas: Canvas) {
                paint.color = Themes.current.ui.accent or OPAQUE
                val r = width / 2f
                canvas.drawCircle(r, r, r, paint)
                // The square corner is the tip, pointing up at the text.
                if (which == GhosttyTerminal.SELECTION_START) {
                    canvas.drawRect(r, 0f, width.toFloat(), r, paint)
                } else {
                    canvas.drawRect(0f, 0f, r, r, paint)
                }
            }

            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(event: MotionEvent): Boolean {
                view.getLocationOnScreen(surfaceOnScreen)
                val x = event.rawX - surfaceOnScreen[0]
                val y = event.rawY - surfaceOnScreen[1]
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        // The tip's corner of this view, relative to the finger.
                        tipOffsetX = (if (which == GhosttyTerminal.SELECTION_START) width.toFloat() else 0f) - event.x
                        tipOffsetY = -event.y
                    }
                    MotionEvent.ACTION_MOVE -> dragTipTo(x + tipOffsetX, y + tipOffsetY)
                }
                return true
            }
        }
    }

    companion object {
        private const val HANDLE_SIZE_DP = 22
        private const val OPAQUE = 0xFF000000.toInt()

        /** CLIPBOARD_MAX_BYTES in motty_jni.c. */
        private const val MAX_HOST_CLIPBOARD_KB = 256
    }
}
