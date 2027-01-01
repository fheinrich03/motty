package dev.motty.theme

import kotlin.math.pow
import kotlin.math.roundToInt

/** Colour maths on opaque `0xRRGGBB` ints, in plain Kotlin so unit tests need no device. */
object Colors {
    private fun red(color: Int) = color shr 16 and 0xFF

    private fun green(color: Int) = color shr 8 and 0xFF

    private fun blue(color: Int) = color and 0xFF

    fun rgb(red: Int, green: Int, blue: Int) = (red shl 16) or (green shl 8) or blue

    /** [from] moved [amount] (0 to 1) of the way to [to], channel by channel. */
    fun blend(from: Int, to: Int, amount: Float): Int {
        fun mix(a: Int, b: Int) = (a + (b - a) * amount).roundToInt().coerceIn(0, 255)
        return rgb(mix(red(from), red(to)), mix(green(from), green(to)), mix(blue(from), blue(to)))
    }

    /** WCAG relative luminance, 0 (black) to 1 (white). */
    fun luminance(color: Int): Double {
        fun channel(value: Int): Double {
            val srgb = value / 255.0
            return if (srgb <= 0.03928) srgb / 12.92 else ((srgb + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(red(color)) + 0.7152 * channel(green(color)) + 0.0722 * channel(blue(color))
    }

    /** WCAG contrast ratio, 1 (identical) to 21 (black on white). */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** Black or white, whichever reads better on [background]. */
    fun onColor(background: Int): Int = if (contrast(background, BLACK) >= contrast(background, WHITE)) BLACK else WHITE

    /** `#rrggbb` as Ghostty's theme files write it. */
    fun hex(color: Int): String = "#%06x".format(color and 0xFFFFFF)

    const val BLACK = 0x000000
    const val WHITE = 0xFFFFFF
}
