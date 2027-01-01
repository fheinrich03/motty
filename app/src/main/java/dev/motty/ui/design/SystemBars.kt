package dev.motty.ui.design

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import dev.motty.theme.ThemeTokens
import dev.motty.theme.Themes

/** Edge to edge, with light or dark status and navigation bar icons to match the theme that is on. */
fun ComponentActivity.enableMottyEdgeToEdge() {
    Themes.syncSystem(resources.configuration)
    setSystemBars(Themes.current)
}

private fun ComponentActivity.setSystemBars(theme: ThemeTokens) {
    val style = if (theme.isLight) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    // Behind the first frame and the bars: the window colour, so a light theme does not flash dark.
    window.setBackgroundDrawable(ColorDrawable(theme.ui.background or OPAQUE))
}

/** Keeps the system bars in step with [theme] while its activity shows the UI. */
@Composable
internal fun MottySystemBars(theme: ThemeTokens) {
    val activity = LocalContext.current.findComponentActivity() ?: return
    LaunchedEffect(theme) { activity.setSystemBars(theme) }
}

private fun Context.findComponentActivity(): ComponentActivity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is ComponentActivity) return context
        context = context.baseContext
    }
    return null
}

private const val OPAQUE = 0xFF000000.toInt()
