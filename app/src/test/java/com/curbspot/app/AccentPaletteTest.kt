package com.curbspot.app

import com.curbspot.app.ui.theme.AccentPalette
import com.curbspot.app.ui.theme.TabAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentPaletteTest {

    @Test
    fun `text is readable on every accent, light and dark`() {
        for (accent in TabAccent.values()) {
            for ((name, set) in listOf("light" to AccentPalette.light(accent), "dark" to AccentPalette.dark(accent))) {
                val onPrimary = AccentPalette.contrast(set.primary, set.onPrimary)
                val onContainer = AccentPalette.contrast(set.container, set.onContainer)
                assertTrue("$accent $name button text $onPrimary", onPrimary >= 4.5)
                assertTrue("$accent $name tint text $onContainer", onContainer >= 4.5)
            }
        }
    }

    @Test
    fun `each tab has its own colour`() {
        val light = TabAccent.values().map { AccentPalette.light(it).primary }
        assertEquals(light.size, light.toSet().size)
    }

    @Test
    fun `contrast of black and white is the maximum`() {
        assertEquals(21.0, AccentPalette.contrast(0xFF000000, 0xFFFFFFFF), 0.01)
    }
}
