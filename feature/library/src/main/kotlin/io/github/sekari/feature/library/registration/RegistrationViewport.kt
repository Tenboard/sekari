package io.github.sekari.feature.library.registration

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

@Composable
internal fun RegistrationViewport(content: @Composable (Dp) -> Unit) {
    val view = LocalView.current
    val lastKeyboardVisible by rememberUpdatedState(newValue = WindowInsets.isImeVisible)
    val focusSaver = remember(key1 = view) {
        RegistrationFieldFocus.saver {
            // Saving can precede the next composition after the user opens or dismisses the IME.
            ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) ?: lastKeyboardVisible
        }
    }
    val fieldFocus = rememberSaveable(saver = focusSaver) { RegistrationFieldFocus() }
    CompositionLocalProvider(LocalRegistrationFieldFocus provides fieldFocus) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            content(maxWidth)
        }
    }
}
