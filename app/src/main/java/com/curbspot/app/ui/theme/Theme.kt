package com.curbspot.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** The app theme can differ from the system theme, so the map reads this instead. */
val LocalDarkTheme = staticCompositionLocalOf { false }

private val Day = lightColorScheme(
    primary = Color(0xFF0B57D0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E3FF),
    onPrimaryContainer = Color(0xFF001B3E),
    secondary = Color(0xFF00695C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCDEBE5),
    onSecondaryContainer = Color(0xFF00201B),
    tertiary = Color(0xFF8A5300),
    tertiaryContainer = Color(0xFFFFE7C2),
    onTertiaryContainer = Color(0xFF2C1A00),
    background = Color(0xFFF4F6FA),
    onBackground = Color(0xFF171C24),
    surface = Color(0xFFF4F6FA),
    onSurface = Color(0xFF171C24),
    surfaceVariant = Color(0xFFE3E8F0),
    onSurfaceVariant = Color(0xFF4A5362),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEEF1F7),
    surfaceContainerHighest = Color(0xFFE8ECF3),
    outline = Color(0xFF737D8C),
    outlineVariant = Color(0xFFD5DBE5),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val Night = darkColorScheme(
    primary = Color(0xFFA8C7FA),
    onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0),
    onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFF80CBC4),
    onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF1F4E48),
    onSecondaryContainer = Color(0xFFCDEBE5),
    tertiary = Color(0xFFFFB95C),
    tertiaryContainer = Color(0xFF4A3000),
    onTertiaryContainer = Color(0xFFFFE7C2),
    background = Color(0xFF0F131A),
    onBackground = Color(0xFFE2E6EE),
    surface = Color(0xFF0F131A),
    onSurface = Color(0xFFE2E6EE),
    surfaceVariant = Color(0xFF2A303B),
    onSurfaceVariant = Color(0xFFBFC6D4),
    surfaceContainerLowest = Color(0xFF0B0E14),
    surfaceContainerLow = Color(0xFF181D26),
    surfaceContainer = Color(0xFF1B212B),
    surfaceContainerHigh = Color(0xFF232A35),
    surfaceContainerHighest = Color(0xFF2C3441),
    outline = Color(0xFF8B93A3),
    outlineVariant = Color(0xFF3A4250),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF7A0B12),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

private val AppType = Typography().let {
    it.copy(
        headlineMedium = it.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
        // Digits of equal width, so a countdown or a time of day does not jitter as it changes.
        headlineSmall = it.headlineSmall.copy(fontFeatureSettings = "tnum"),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        titleSmall = it.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun CurbSpotTheme(dark: Boolean, content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        MaterialTheme(
            colorScheme = if (dark) Night else Day,
            shapes = AppShapes,
            typography = AppType,
            content = content,
        )
    }
}
