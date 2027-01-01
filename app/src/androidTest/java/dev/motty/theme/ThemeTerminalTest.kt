package dev.motty.theme

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.MainActivity
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.TerminalSnapshot
import dev.motty.terminal.render.TerminalSurfaceView
import dev.motty.ui.Screenshots
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** A theme from the library, downloaded and chosen, reaches the terminal: its snapshot and the pixels on screen. */
@RunWith(AndroidJUnit4::class)
class ThemeTerminalTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Before
    fun libraryWithoutGitHub() {
        Themes.init(instrumentation.targetContext)
        Themes.useFetcher(FakeThemeLibrary.online)
    }

    @After
    fun backToTheBuiltInTheme() {
        instrumentation.runOnMainSync {
            Themes.select(ThemeSlot.SINGLE, BuiltInThemes.dark)
            Themes.followSystem = false
        }
        instrumentation.runOnMainSync { Themes.downloaded().forEach { Themes.removeDownload(it.id) } }
        Themes.useFetcher(HttpTextFetcher)
    }

    private fun choose(theme: ThemeTokens) = instrumentation.runOnMainSync { Themes.select(ThemeSlot.SINGLE, theme) }

    @Test
    fun aTerminalOpenedAfterChoosingTheThemeUsesItsColours() {
        choose(Themes.download("Catppuccin Mocha"))
        withTerminal("\u001b[?25l\u001b[31mred\u001b[0m text") { session, view ->
            val snapshot = TerminalSnapshot().also { session.terminal.snapshot(it) }
            assertEquals(FakeThemeLibrary.MOCHA_BACKGROUND, snapshot.defaultBackground)
            assertEquals(FakeThemeLibrary.MOCHA_FOREGROUND, snapshot.defaultForeground)
            assertTrue("the SGR red is the theme's red", snapshot.flags(0) and TerminalSnapshot.FLAG_HAS_FG != 0)
            assertEquals(FakeThemeLibrary.MOCHA_RED, snapshot.foreground(0))

            val bitmap = pixels(view)
            Screenshots.save("theme-terminal-catppuccin-mocha", bitmap)
            assertColour("empty cells", FakeThemeLibrary.MOCHA_BACKGROUND, bitmap.getPixel(bitmap.width - 2, bitmap.height - 2))
            assertTrue("the red word is drawn in the theme's pinkish red", bitmap.hasThemeRedPixel())
        }
    }

    @Test
    fun aTerminalThatIsOpenTakesTheNewThemeOnItsNextFrame() {
        withTerminal("\u001b[?25l\u001b[31mred\u001b[0m text") { session, view ->
            val before = pixels(view)
            assertColour("built-in dark terminal", BuiltInThemes.dark.terminal.background, before.getPixel(before.width - 2, before.height - 2))
            Screenshots.save("theme-terminal-before", before)

            choose(Themes.download("TokyoNight"))
            session.onScreenChanged?.invoke()
            Thread.sleep(RENDER_WAIT_MS)

            val after = pixels(view)
            Screenshots.save("theme-terminal-tokyonight", after)
            assertColour("Tokyo Night background", FakeThemeLibrary.TOKYO_NIGHT_BACKGROUND, after.getPixel(after.width - 2, after.height - 2))
            val snapshot = TerminalSnapshot().also { session.terminal.snapshot(it) }
            assertEquals(FakeThemeLibrary.TOKYO_NIGHT_BACKGROUND, snapshot.defaultBackground)
        }
    }

    private fun withTerminal(text: String, check: (TerminalSession, TerminalSurfaceView) -> Unit) {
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
            try {
                check(session, view)
            } finally {
                session.close()
            }
        }
    }

    private fun pixels(view: SurfaceView): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val done = CountDownLatch(1)
        var result = -1
        PixelCopy.request(view, bitmap, { code ->
            result = code
            done.countDown()
        }, Handler(Looper.getMainLooper()))
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(PixelCopy.SUCCESS, result)
        return bitmap
    }

    /**
     * Whether a glyph pixel has Catppuccin's red (243, 139, 168): strongly red but not the bluish
     * white of plain text (205, 214, 244), which is what the terminal's own red would not be either.
     */
    private fun Bitmap.hasThemeRedPixel(): Boolean {
        val all = IntArray(width * height)
        getPixels(all, 0, width, 0, 0, width, height)
        return all.any { pixel ->
            val red = pixel shr 16 and 0xFF
            val green = pixel shr 8 and 0xFF
            val blue = pixel and 0xFF
            red > 200 && green < 170 && blue < 200
        }
    }

    private fun assertColour(what: String, expectedRgb: Int, actualArgb: Int) {
        assertTrue("$what: expected #%06x, got #%06x".format(expectedRgb, actualArgb and 0xFFFFFF), distance(expectedRgb, actualArgb) <= 2)
    }

    private fun distance(rgb: Int, argb: Int) = maxOf(
        abs((rgb shr 16 and 0xFF) - (argb shr 16 and 0xFF)),
        abs((rgb shr 8 and 0xFF) - (argb shr 8 and 0xFF)),
        abs((rgb and 0xFF) - (argb and 0xFF)),
    )

    private companion object {
        const val RENDER_WAIT_MS = 1500L
    }
}
