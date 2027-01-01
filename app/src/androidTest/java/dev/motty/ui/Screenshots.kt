package dev.motty.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/**
 * Saves what the screen shows as a PNG, for comparing motty's screens with the reference design.
 * The files land in the test run's additional output (AGP pulls them into
 * `app/build/outputs/connected_android_test_additional_output/`), which CI uploads as an artifact.
 */
object Screenshots {
    private val dir: File? by lazy {
        val path = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        Log.i("Screenshots", "additionalTestOutputDir=$path")
        path?.let { File(it, "screens").apply { mkdirs() } }
    }

    /** Saves [bitmap], for what the screenshot service cannot see, such as a GL surface. */
    fun save(name: String, bitmap: Bitmap) {
        val target = dir ?: return
        File(target, name.replace(Regex("[^A-Za-z0-9_-]+"), "_") + ".png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Saves [text] next to the screenshots, for what a test saw along the way. */
    fun saveText(name: String, text: String) {
        val target = dir ?: return
        File(target, name.replace(Regex("[^A-Za-z0-9_-]+"), "_") + ".txt").writeText(text)
    }

    fun take(name: String) {
        val target = dir ?: return
        // Lets the last frame reach the screen after Compose went idle.
        Thread.sleep(400)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val file = File(target, name.replace(Regex("[^A-Za-z0-9_-]+"), "_") + ".png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
