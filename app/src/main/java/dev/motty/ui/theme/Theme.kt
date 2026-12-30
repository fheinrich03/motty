package dev.motty.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FE0B4),
    onPrimary = Color(0xFF00382A),
    background = Color(0xFF101418),
    surface = Color(0xFF101418),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF006C51),
    onPrimary = Color(0xFFFFFFFF),
)

@Composable
fun MottyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(colorScheme = colorScheme, content = content)
}

/** Fixed status colours, readable on light and dark surfaces and independent of dynamic colour. */
object StatusColors {
    /** An agent waits for you: approval or question. */
    val attention = Color(0xFFF0A847)

    /** Finished, or a connection that is up. */
    val ok = Color(0xFF4CC38A)

    /** Busy, e.g. an agent working. */
    val busy = Color(0xFF5B9DF0)

    val idle = Color(0xFF8A9099)

    /** Terminal background behind previews, matching the terminal screen. */
    val terminal = Color(0xFF101418)
}
