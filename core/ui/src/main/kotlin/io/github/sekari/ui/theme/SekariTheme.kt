package io.github.sekari.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val lightSurface = Color(0xFFF6FAF8)
private val lightInk = Color(0xFF172B24)
private val lightSelection = Color(0xFFC7F1E1)
private val lightSelectionInk = Color(0xFF154735)

private val darkSurface = Color(0xFF121212)
private val darkInk = Color(0xFFE8E8E8)
private val darkSelection = Color(0xFF383838)
private val darkSelectionInk = Color(0xFFC7F3E2)

private val lightColors =
    lightColorScheme(
        primary = Color(0xFF17634F),
        onPrimary = Color.White,
        primaryContainer = lightSelection,
        onPrimaryContainer = lightSelectionInk,
        inversePrimary = Color(0xFF8DDEC3),
        secondary = lightInk,
        onSecondary = Color.White,
        secondaryContainer = lightSelection,
        onSecondaryContainer = lightSelectionInk,
        tertiary = Color(0xFF3E6473),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFD1EDF8),
        onTertiaryContainer = Color(0xFF214955),
        background = lightSurface,
        onBackground = lightInk,
        surface = lightSurface,
        onSurface = lightInk,
        surfaceVariant = Color(0xFFD4E5DD),
        onSurfaceVariant = Color(0xFF496057),
        inverseSurface = Color(0xFF24382F),
        inverseOnSurface = Color(0xFFEBF6F0),
        outline = Color(0xFF688075),
        outlineVariant = Color(0xFFB9CEC3),
        surfaceBright = lightSurface,
        surfaceDim = Color(0xFFD8E7DF),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFEDF7F2),
        surfaceContainer = Color(0xFFE7F4EE),
        surfaceContainerHigh = Color(0xFFDFEEE6),
        surfaceContainerHighest = Color(0xFFD4E5DD),
    )

private val darkColors =
    darkColorScheme(
        primary = Color(0xFF8DDEC3),
        onPrimary = Color(0xFF103A2E),
        primaryContainer = darkSelection,
        onPrimaryContainer = darkSelectionInk,
        inversePrimary = Color(0xFF17634F),
        secondary = darkInk,
        onSecondary = darkSurface,
        secondaryContainer = darkSelection,
        onSecondaryContainer = darkSelectionInk,
        tertiary = Color(0xFFC5C5C5),
        onTertiary = darkSurface,
        tertiaryContainer = darkSelection,
        onTertiaryContainer = darkInk,
        background = darkSurface,
        onBackground = darkInk,
        surface = darkSurface,
        onSurface = darkInk,
        surfaceVariant = Color(0xFF343434),
        onSurfaceVariant = Color(0xFFBDBDBD),
        inverseSurface = darkInk,
        inverseOnSurface = Color(0xFF242424),
        outline = Color(0xFF888888),
        outlineVariant = Color(0xFF4A4A4A),
        surfaceTint = darkInk,
        surfaceBright = darkSelection,
        surfaceDim = darkSurface,
        surfaceContainerLowest = Color(0xFF0E0E0E),
        surfaceContainerLow = Color(0xFF181818),
        surfaceContainer = Color(0xFF202020),
        surfaceContainerHigh = Color(0xFF292929),
        surfaceContainerHighest = Color(0xFF323232),
    )

@Composable
fun SekariTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) darkColors else lightColors,
        content = content,
    )
}
