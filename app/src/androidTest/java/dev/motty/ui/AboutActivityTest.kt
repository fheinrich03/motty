package dev.motty.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AboutActivityTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun apkContainsTheLicenseTexts() {
        val license = AboutActivity.readAsset(context, AboutActivity.LICENSE_ASSET)
        assertTrue(license.trimStart().startsWith("GNU GENERAL PUBLIC LICENSE"))
        val notices = AboutActivity.readAsset(context, AboutActivity.NOTICES_ASSET)
        assertTrue(notices.startsWith("# Third-party notices"))
        assertTrue("libghostty-vt" in notices)
    }
}
