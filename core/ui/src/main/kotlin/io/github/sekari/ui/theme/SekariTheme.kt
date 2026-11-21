package io.github.sekari.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun SekariTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    val colors =
        if (darkTheme) {
            darkColorScheme(primary = Color(0xFF9DD2BB))
        } else {
            lightColorScheme(primary = Color(0xFF315E50), background = Color(0xFFFAF8F4), surface = Color(0xFFFAF8F4))
        }
    MaterialTheme(
        colorScheme = colors,
        content = content,
    )
}
