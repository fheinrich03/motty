package dev.motty.terminal.render

import android.content.ClipboardManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.ViewConfiguration
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.MainActivity
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.TerminalTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Draws real frames with OpenGL ES and reads the pixels back. */
@RunWith(AndroidJUnit4::class)
class TerminalSurfaceViewTest {
    @Test
    fun drawsGlyphs() {
        // Cursor hidden, so only the glyph pass can change pixels.
        val changed = renderAndCountChangedPixels("\u001b[?25lMMMMMMMMMMMMMMMM motty")
        assertTrue("glyph pixels: $changed", changed > 100)
    }

    @Test
    fun drawsCellBackgrounds() {
        // Spaces with a background color, cursor hidden: only the background pass draws.
        val changed = renderAndCountChangedPixels("\u001b[?25l\u001b[42m                \u001b[0m")
        assertTrue("background pixels: $changed", changed > 100)
    }

    @Test
    fun longPressSelectsTheWordUnderTheFinger() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val session = TerminalSession()
            lateinit var view: TerminalSurfaceView
            scenario.onActivity { activity ->
                view = TerminalSurfaceView(activity)
                activity.setContentView(view)
                view.attach(session)
                session.printLocal("hello motty")
            }
            Thread.sleep(RENDER_WAIT_MS)

            val x = view.cellWidth * 7.5f
            val y = view.cellHeight * 0.5f
            val downTime = SystemClock.uptimeMillis()
            scenario.onActivity {
                view.dispatchTouchEvent(MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0))
            }
            Thread.sleep(ViewConfiguration.getLongPressTimeout() * 3L)
            scenario.onActivity {
                view.dispatchTouchEvent(MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0))
            }
            assertEquals("motty", session.terminal.selectionText())

            // A tap ends the selection.
            val tapTime = SystemClock.uptimeMillis()
            scenario.onActivity {
                view.dispatchTouchEvent(MotionEvent.obtain(tapTime, tapTime, MotionEvent.ACTION_DOWN, x, y, 0))
                view.dispatchTouchEvent(MotionEvent.obtain(tapTime, tapTime + 50, MotionEvent.ACTION_UP, x, y, 0))
            }
            assertEquals(null, session.terminal.selectionText())
            session.close()
        }
    }

    @Test
    fun tapClicksWhenTheProgramTracksTheMouse() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val session = TerminalSession()
            val host = RecordingTransport()
            lateinit var view: TerminalSurfaceView
            scenario.onActivity { activity ->
                view = TerminalSurfaceView(activity)
                activity.setContentView(view)
                view.attach(session)
            }
            session.attach(host) {}
            Thread.sleep(RENDER_WAIT_MS)

            fun tap(x: Float, y: Float) {
                val tapTime = SystemClock.uptimeMillis()
                scenario.onActivity {
                    view.dispatchTouchEvent(MotionEvent.obtain(tapTime, tapTime, MotionEvent.ACTION_DOWN, x, y, 0))
                    view.dispatchTouchEvent(MotionEvent.obtain(tapTime, tapTime + 50, MotionEvent.ACTION_UP, x, y, 0))
                }
            }

            // A shell: the tap opens the keyboard and sends nothing.
            tap(view.cellWidth * 2.5f, view.cellHeight * 1.5f)
            Thread.sleep(500)
            assertEquals("", host.written())

            // herdr, tmux with mouse on: a left click on the cell under the finger (column 3, row 2).
            session.printLocal("\u001b[?1000h\u001b[?1006h")
            tap(view.cellWidth * 2.5f, view.cellHeight * 1.5f)
            host.await("\u001b[<0;3;2M\u001b[<0;3;2m")

            // The strip right of the last whole cell, where herdr's switch button ends: the last column.
            tap(view.width - 1f, view.cellHeight * 0.5f)
            host.await("\u001b[<0;3;2M\u001b[<0;3;2m\u001b[<0;${session.cols};1M\u001b[<0;${session.cols};1m")
            session.close()
        }
    }

    @Test
    fun hostClipboardReachesThePhoneClipboard() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val session = TerminalSession()
            scenario.onActivity { activity ->
                val view = TerminalSurfaceView(activity)
                activity.setContentView(view)
                view.attach(session)
            }
            val osc52 = "\u001b]52;c;${Base64.getEncoder().encodeToString("from the host".toByteArray())}\u0007"
            session.attach(OneShotTransport(osc52.toByteArray())) {}

            var clip: String? = null
            val deadline = SystemClock.uptimeMillis() + 5000
            while (clip != "from the host" && SystemClock.uptimeMillis() < deadline) {
                Thread.sleep(100)
                scenario.onActivity { activity ->
                    val clipboard = activity.getSystemService(ClipboardManager::class.java)
                    clip = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
                }
            }
            assertEquals("from the host", clip)
            session.close()
        }
    }

    /** A host that sends nothing and records what the terminal writes. */
    private class RecordingTransport : TerminalTransport {
        private val closed = CountDownLatch(1)
        private val received = ByteArrayOutputStream()

        override val input = object : InputStream() {
            override fun read(): Int {
                closed.await()
                return -1
            }
        }

        override fun write(bytes: ByteArray) = synchronized(received) { received.write(bytes) }

        override fun resize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) = Unit

        override fun close() = closed.countDown()

        fun written(): String = synchronized(received) { received.toString(Charsets.UTF_8.name()) }

        fun await(expected: String) {
            val deadline = SystemClock.uptimeMillis() + 5000
            while (written() != expected && SystemClock.uptimeMillis() < deadline) Thread.sleep(50)
            assertEquals(expected, written())
        }
    }

    /** A host that sends [bytes] and hangs up. */
    private class OneShotTransport(bytes: ByteArray) : TerminalTransport {
        override val input = ByteArrayInputStream(bytes)

        override fun write(bytes: ByteArray) = Unit

        override fun resize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) = Unit

        override fun close() = Unit
    }

    private fun renderAndCountChangedPixels(text: String): Int {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val session = TerminalSession()
            lateinit var view: TerminalSurfaceView
            scenario.onActivity { activity ->
                view = TerminalSurfaceView(activity)
                activity.setContentView(view)
                view.attach(session)
                session.printLocal(text)
            }
            Thread.sleep(RENDER_WAIT_MS)
            session.onScreenChanged?.invoke()
            Thread.sleep(RENDER_WAIT_MS)

            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val done = CountDownLatch(1)
            var result = -1
            PixelCopy.request(view, bitmap, { code ->
                result = code
                done.countDown()
            }, Handler(Looper.getMainLooper()))
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(PixelCopy.SUCCESS, result)
            session.close()

            // The last row is empty, so its corner shows the default background.
            val background = bitmap.getPixel(bitmap.width - 1, bitmap.height - 1)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return pixels.count { it != background }
        }
    }

    private companion object {
        const val RENDER_WAIT_MS = 1500L
    }
}
