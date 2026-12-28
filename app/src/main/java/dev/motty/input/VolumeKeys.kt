package dev.motty.input

import android.view.KeyEvent
import dev.motty.terminal.TerminalSession

/** The volume buttons as terminal keys, while the terminal has focus. */
object VolumeKeys {
    /** Handles a volume key event for [session]; false leaves it to the system volume. */
    fun handle(event: KeyEvent, settings: InputSettings, session: TerminalSession): Boolean {
        if (!settings.volumeKeys) return false
        val key = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> settings.volumeUp
            KeyEvent.KEYCODE_VOLUME_DOWN -> settings.volumeDown
            else -> null
        } ?: return false
        // The release is consumed too, or the system would still react to it.
        if (event.action != KeyEvent.ACTION_DOWN) return true
        if (event.repeatCount > 0 && !key.repeats) return true
        key.press(session, settings.prefixSteps)
        return true
    }
}
