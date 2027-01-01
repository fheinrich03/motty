package dev.motty.voice

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Loads libmotty-asr through the JNI bridge on a device, to catch link and registration errors. */
@RunWith(AndroidJUnit4::class)
class TinyAsrNativeTest {
    @Test
    fun reportsTheModelVersionThePinnedModelsNeed() {
        assertEquals(AsrModels.LIBRARY_VERSION, TinyAsrNative.version())
    }
}
