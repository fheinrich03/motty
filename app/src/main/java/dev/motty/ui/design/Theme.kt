package dev.motty.ui.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.motty.theme.Colors
import dev.motty.theme.ThemeTokens
import dev.motty.theme.Themes

/**
 * The colours of the running theme ([Themes]): reading one in a composable redraws it when the
 * theme changes. The built-in dark theme is motty's own look, near-black with dark grey cards and
 * one neon-green accent; a downloaded theme derives all of these from its terminal colours.
 * The colours below the surfaces (header buttons, hosts, agent kinds) mark things apart and stay
 * the same in every theme.
 */
object MottyColors {
    private val ui get() = Themes.current.ui

    private fun Int.opaque() = Color(this or OPAQUE)

    val background: Color get() = ui.background.opaque()

    /** Cards and grouped rows. */
    val card: Color get() = ui.card.opaque()

    /** Sheets, popover menus and dialogs, one step above the cards. */
    val raised: Color get() = ui.raised.opaque()

    /** Pressed rows, text fields and the selected option of a segment pill. */
    val high: Color get() = ui.high.opaque()

    val separator: Color get() = ui.separator.opaque()

    val text: Color get() = ui.text.opaque()
    val textSecondary: Color get() = ui.textSecondary.opaque()
    val textTertiary: Color get() = ui.textTertiary.opaque()

    val accent: Color get() = ui.accent.opaque()
    val onAccent: Color get() = ui.onAccent.opaque()

    /** Accent tint behind selected rows and small "in use" badges. */
    val accentContainer: Color get() = ui.accentContainer.opaque()

    val destructive: Color get() = ui.destructive.opaque()
    val destructiveContainer: Color get() = ui.destructiveContainer.opaque()

    /** An agent that waits for you, or a host that needs attention. */
    val attention: Color get() = ui.attention.opaque()

    /** Finished, or a connection that is up. */
    val ok: Color get() = ui.ok.opaque()

    /** Busy, e.g. an agent working. */
    val busy: Color get() = accent

    val idle: Color get() = ui.idle.opaque()

    /** Behind the terminal and its previews. */
    val terminal: Color get() = ui.terminalBackdrop.opaque()

    /** The round buttons in the terminal header, left to right. */
    val minimize = Color(0xFFE5B567)
    val sidebar = Color(0xFF3CCB8A)
    val diff = Color(0xFFE8846A)
    val folder = Color(0xFFF0A04B)
    val compass = Color(0xFF7DA2F0)
    val transport = Color(0xFF0F3B2E)
    val onTransport = Color(0xFF19E39A)

    /** Hosts get a colour each, in the order they are listed. */
    private val hostPalette = listOf(
        Color(0xFF37AFD5),
        Color(0xFF9784EF),
        Color(0xFFF2A65A),
        Color(0xFF5CD69A),
        Color(0xFFEF7DA8),
    )

    /** Agent kinds: a colour each instead of a vendor logo. */
    val agentClaude = Color(0xFFE8825A)
    val agentCodex = Color(0xFF5CC8B4)
    val agentOpencode = Color(0xFFA78BFA)

    private const val OPAQUE = 0xFF000000.toInt()

    fun host(index: Int): Color = hostPalette[Math.floorMod(index, hostPalette.size)]

    /** A host's colour from its name, so it stays the same on every screen. */
    fun host(name: String): Color = host(name.hashCode())
}

/** Corner radii shared by every component. */
object MottyShapes {
    val card = RoundedCornerShape(16.dp)
    val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val small = RoundedCornerShape(8.dp)
    val pill = RoundedCornerShape(50)
}

/** Text styles beyond Material's: metadata in monospace and the big page titles. */
object MottyType {
    val mono = FontFamily.Monospace

    val pageTitle = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
    val sectionLabel = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp)
    val rowTitle = TextStyle(fontSize = 17.sp, lineHeight = 22.sp)
    val rowSubtitle = TextStyle(fontSize = 14.sp, lineHeight = 18.sp)
    val meta = TextStyle(fontSize = 13.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace)
}

/** Material's scheme for [theme]: light or dark underneath, every colour the theme's own. */
private fun colorSchemeOf(theme: ThemeTokens): ColorScheme {
    val ui = theme.ui
    fun Int.opaque() = Color(this or 0xFF000000.toInt())
    val base = if (theme.isLight) lightColorScheme() else darkColorScheme()
    return base.copy(
        primary = ui.accent.opaque(),
        onPrimary = ui.onAccent.opaque(),
        primaryContainer = ui.accentContainer.opaque(),
        onPrimaryContainer = ui.accent.opaque(),
        secondary = ui.textSecondary.opaque(),
        onSecondary = ui.background.opaque(),
        secondaryContainer = ui.high.opaque(),
        onSecondaryContainer = ui.text.opaque(),
        tertiary = ui.attention.opaque(),
        tertiaryContainer = ui.high.opaque(),
        onTertiaryContainer = ui.text.opaque(),
        background = ui.background.opaque(),
        onBackground = ui.text.opaque(),
        surface = ui.background.opaque(),
        onSurface = ui.text.opaque(),
        surfaceVariant = ui.card.opaque(),
        onSurfaceVariant = ui.textSecondary.opaque(),
        surfaceTint = Color.Transparent,
        surfaceDim = ui.background.opaque(),
        surfaceBright = ui.high.opaque(),
        surfaceContainerLowest = ui.background.opaque(),
        surfaceContainerLow = ui.card.opaque(),
        surfaceContainer = ui.card.opaque(),
        surfaceContainerHigh = ui.raised.opaque(),
        surfaceContainerHighest = ui.high.opaque(),
        inverseSurface = ui.text.opaque(),
        inverseOnSurface = ui.background.opaque(),
        outline = ui.textTertiary.opaque(),
        outlineVariant = ui.separator.opaque(),
        error = ui.destructive.opaque(),
        onError = Colors.onColor(ui.destructive).opaque(),
        errorContainer = ui.destructiveContainer.opaque(),
        onErrorContainer = ui.destructive.opaque(),
        scrim = Color.Black,
    )
}

private val Base = Typography()

private val MottyTypography = Base.copy(
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Base.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium),
    bodyLarge = Base.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp),
)

private val MottyMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = MottyShapes.small,
    medium = RoundedCornerShape(12.dp),
    large = MottyShapes.card,
    extraLarge = RoundedCornerShape(28.dp),
)

/** The app theme: Material 3 underneath, set to the colours of the running theme, motty's type and shapes. */
@Composable
fun MottyTheme(content: @Composable () -> Unit) {
    val theme = Themes.current
    val colorScheme = remember(theme) { colorSchemeOf(theme) }
    MottySystemBars(theme)
    MaterialTheme(colorScheme = colorScheme, typography = MottyTypography, shapes = MottyMaterialShapes, content = content)
}
