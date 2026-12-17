package com.curbspot.app.ui.theme

/** The five tabs, each with its own colour. Kept free of Compose so the contrast can be tested. */
enum class TabAccent { SEARCH, PARKING, HISTORY, FAVORITES, VEHICLE }

/** [primary] carries [onPrimary]; [container] is the soft tint that carries [onContainer]. */
class AccentSet(val primary: Long, val onPrimary: Long, val container: Long, val onContainer: Long)

/**
 * Colours taken from the app icon: its blue, teal, navy, orange and cyan. None is green, amber or
 * red, which the parking status colours use. Each pair is checked in AccentPaletteTest.
 */
object AccentPalette {
    private const val WHITE = 0xFFFFFFFFL

    fun light(accent: TabAccent): AccentSet = when (accent) {
        TabAccent.SEARCH -> AccentSet(0xFF0B6BB5, WHITE, 0xFFD3E8FA, 0xFF06324F)
        TabAccent.PARKING -> AccentSet(0xFF00796B, WHITE, 0xFFCDEFE9, 0xFF00302A)
        TabAccent.HISTORY -> AccentSet(0xFF34507F, WHITE, 0xFFDAE3F5, 0xFF0F1D38)
        TabAccent.FAVORITES -> AccentSet(0xFFB84A00, WHITE, 0xFFFFE0CC, 0xFF3A1600)
        TabAccent.VEHICLE -> AccentSet(0xFF00748C, WHITE, 0xFFCBEEF7, 0xFF00303B)
    }

    fun dark(accent: TabAccent): AccentSet = when (accent) {
        TabAccent.SEARCH -> AccentSet(0xFF8CC8F5, 0xFF04304F, 0xFF0B4F86, 0xFFD3E8FA)
        TabAccent.PARKING -> AccentSet(0xFF6FDAC9, 0xFF00382F, 0xFF00574B, 0xFFCDEFE9)
        TabAccent.HISTORY -> AccentSet(0xFFA9C0EE, 0xFF112A55, 0xFF2E4A7D, 0xFFDAE3F5)
        TabAccent.FAVORITES -> AccentSet(0xFFFFB27A, 0xFF4E2000, 0xFF8A3A00, 0xFFFFE0CC)
        TabAccent.VEHICLE -> AccentSet(0xFF6FD3EA, 0xFF00333F, 0xFF00566A, 0xFFCBEEF7)
    }

    /** WCAG contrast ratio of two opaque colours, 1 (none) to 21. */
    fun contrast(a: Long, b: Long): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    private fun luminance(argb: Long): Double {
        fun channel(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
}
