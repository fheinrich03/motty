package dev.motty.terminal.render

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.MainActivity
import dev.motty.terminal.TerminalSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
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
