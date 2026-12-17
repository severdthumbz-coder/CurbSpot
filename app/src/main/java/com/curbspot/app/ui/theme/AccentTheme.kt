package com.curbspot.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The colours of [accent] for the theme in use. */
@Composable
fun accentSet(accent: TabAccent): AccentSet =
    if (LocalDarkTheme.current) AccentPalette.dark(accent) else AccentPalette.light(accent)

/** Gives everything inside the tab's colour for buttons, chips, switches and the header bar. */
@Composable
fun AccentTheme(accent: TabAccent, content: @Composable () -> Unit) {
    val set = accentSet(accent)
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = Color(set.primary),
            onPrimary = Color(set.onPrimary),
            primaryContainer = Color(set.container),
            onPrimaryContainer = Color(set.onContainer),
            // Selected chips and similar controls take the tab's tint too.
            secondaryContainer = Color(set.container),
            onSecondaryContainer = Color(set.onContainer),
        ),
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
        content = content,
    )
}
