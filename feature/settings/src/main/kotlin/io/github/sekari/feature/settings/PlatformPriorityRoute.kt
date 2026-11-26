package io.github.sekari.feature.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
internal fun PlatformPriorityRoute(
    padding: PaddingValues,
    activityOwner: ViewModelStoreOwner,
    onMessage: (String) -> Unit,
) {
    val model: SettingsViewModel = viewModel(viewModelStoreOwner = activityOwner)
    val state by model.platformPriority.collectAsStateWithLifecycle()
    SettingsMessageEffect(
        model = model,
        onMessage = onMessage,
    )
    PlatformPriorityScreen(
        state = state,
        padding = padding,
        onEnabledChange = model::setPlatformPriorityEnabled,
        onOrderChange = model::setPlatformPriorityOrder,
        onRetry = model::retryPlatformPriority,
    )
}
