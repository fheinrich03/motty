package dev.motty.ui.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * motty's one colour scheme: near-black background, dark grey cards and a single neon-green
 * accent. Fixed on purpose: no dynamic colour and no light variant, so every screen looks the same
 * on every phone.
 */
object MottyColors {
    val background = Color(0xFF010102)

    /** Cards and grouped rows. */
    val card = Color(0xFF121416)

    /** Sheets, popover menus and dialogs, one step above the cards. */
    val raised = Color(0xFF1C1E21)

    /** Pressed rows, text fields and the selected option of a segment pill. */
    val high = Color(0xFF26292D)

    val separator = Color(0xFF24272B)

    val text = Color(0xFFF2F3F5)
    val textSecondary = Color(0xFF8C9196)
    val textTertiary = Color(0xFF5E6369)

    val accent = Color(0xFF00FF00)
    val onAccent = Color(0xFF000000)

    /** Accent tint behind selected rows and small "in use" badges. */
    val accentContainer = Color(0xFF0F3A16)

    val destructive = Color(0xFFFF4D4F)
    val destructiveContainer = Color(0xFF3A1416)

    /** An agent that waits for you, or a host that needs attention. */
    val attention = Color(0xFFF5A623)

    /** Finished, or a connection that is up. */
    val ok = Color(0xFF34D058)

    /** Busy, e.g. an agent working. */
    val busy = accent

    val idle = Color(0xFF6B7076)

    /** Behind the terminal and its previews. */
    val terminal = Color(0xFF1B1C1E)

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

private val ColorScheme = darkColorScheme(
    primary = MottyColors.accent,
    onPrimary = MottyColors.onAccent,
    primaryContainer = MottyColors.accentContainer,
    onPrimaryContainer = MottyColors.accent,
    secondary = MottyColors.textSecondary,
    onSecondary = MottyColors.background,
    secondaryContainer = MottyColors.high,
    onSecondaryContainer = MottyColors.text,
    tertiary = MottyColors.attention,
    tertiaryContainer = MottyColors.high,
    onTertiaryContainer = MottyColors.text,
    background = MottyColors.background,
    onBackground = MottyColors.text,
    surface = MottyColors.background,
    onSurface = MottyColors.text,
    surfaceVariant = MottyColors.card,
    onSurfaceVariant = MottyColors.textSecondary,
    surfaceTint = Color.Transparent,
    surfaceDim = MottyColors.background,
    surfaceBright = MottyColors.high,
    surfaceContainerLowest = MottyColors.background,
    surfaceContainerLow = MottyColors.card,
    surfaceContainer = MottyColors.card,
    surfaceContainerHigh = MottyColors.raised,
    surfaceContainerHighest = MottyColors.high,
    inverseSurface = MottyColors.text,
    inverseOnSurface = MottyColors.background,
    outline = MottyColors.textTertiary,
    outlineVariant = MottyColors.separator,
    error = MottyColors.destructive,
    onError = Color.White,
    errorContainer = MottyColors.destructiveContainer,
    onErrorContainer = MottyColors.destructive,
    scrim = Color.Black,
)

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

/** The app theme: Material 3 underneath, set to motty's fixed colours, type and shapes. */
@Composable
fun MottyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ColorScheme, typography = MottyTypography, shapes = MottyMaterialShapes, content = content)
}
