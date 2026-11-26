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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import io.github.sekari.data.model.Platform
import io.github.sekari.feature.settings.component.PlatformPrioritySetting
import io.github.sekari.ui.component.screenPadding
import io.github.sekari.ui.theme.SekariTheme

@Composable
internal fun PlatformPriorityScreen(
    state: PlatformPriorityUiState,
    padding: PaddingValues,
    onEnabledChange: (Boolean) -> Unit,
    onOrderChange: (List<Platform>) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .consumeWindowInsets(padding),
        contentPadding = screenPadding(padding = padding),
    ) {
        item {
            PlatformPrioritySetting(
                enabled = state.enabled,
                platforms = state.platforms,
                onEnabledChange = onEnabledChange,
                onOrderChange = onOrderChange,
            )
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
                state = PlatformPriorityUiState(enabled = true),
                padding = PaddingValues(),
                onEnabledChange = {},
                onOrderChange = {},
            )
        }
    }
}
