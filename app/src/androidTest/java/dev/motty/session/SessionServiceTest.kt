package dev.motty.session

import android.app.ActivityManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The live-session service starts in the foreground with its declared type while the app is open. */
@RunWith(AndroidJUnit4::class)
class SessionServiceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun runsAsForegroundServiceWhileAppIsOpen() {
        ActivityScenario.launch(MainActivity::class.java).use {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { SessionService.start(context) }
            val deadline = System.currentTimeMillis() + 10_000
            while (!isForeground() && System.currentTimeMillis() < deadline) Thread.sleep(200)
            assertTrue("SessionService did not reach the foreground", isForeground())
            InstrumentationRegistry.getInstrumentation().runOnMainSync { SessionService.stop(context) }
        }
    }

    @Suppress("DEPRECATION") // Still returns the caller's own services.
    private fun isForeground(): Boolean = context.getSystemService(ActivityManager::class.java)
        .getRunningServices(Int.MAX_VALUE)
        .any { it.service.className == SessionService::class.java.name && it.foreground }
}
