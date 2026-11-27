package io.github.sekari.feature.settings

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import io.github.sekari.data.model.Platform
import io.github.sekari.feature.settings.component.PlatformPrioritySetting
import io.github.sekari.settings.PlatformPrioritySettings
import io.github.sekari.ui.component.ErrorState
import io.github.sekari.ui.component.LoadingState
import io.github.sekari.ui.component.screenPadding
import io.github.sekari.ui.theme.SekariTheme

@Composable
internal fun PlatformPriorityScreen(
    state: PlatformPriorityUiState,
    padding: PaddingValues,
    onEnabledChange: (Boolean) -> Unit,
    onOrderChange: (List<Platform>) -> Unit,
    onRetry: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .consumeWindowInsets(padding),
        contentPadding = screenPadding(padding = padding),
    ) {
        item {
            when {
                state.isLoading -> {
                    LoadingState(label = "플랫폼 설정 불러오는 중")
                }

                state.loadError != null -> {
                    ErrorState(message = state.loadError)
                    TextButton(onClick = onRetry) { Text(text = "다시 시도") }
                }

                else -> {
                    PlatformPrioritySetting(
                        enabled = state.settings.enabled,
                        platforms = state.settings.platforms,
                        onEnabledChange = onEnabledChange,
                        onOrderChange = onOrderChange,
                    )
                }
            }
        }
    }
}

@Preview(name = "Light", showBackground = true, widthDp = 360, heightDp = 640)
@Preview(name = "Dark", showBackground = true, widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Large font", showBackground = true, widthDp = 320, heightDp = 480, fontScale = 2f)
@Composable
private fun PlatformPriorityScreenPreview() {
    SekariTheme(darkTheme = isSystemInDarkTheme()) {
        Surface {
            PlatformPriorityScreen(
                state = PlatformPriorityUiState(settings = PlatformPrioritySettings(enabled = true), isLoading = false),
                padding = PaddingValues(),
                onEnabledChange = {},
                onOrderChange = {},
                onRetry = {},
            )
        }
    }
}
