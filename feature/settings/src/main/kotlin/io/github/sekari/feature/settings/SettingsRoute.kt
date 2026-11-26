package io.github.sekari.feature.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
internal fun SettingsRoute(
    padding: PaddingValues,
    onMessage: (String) -> Unit,
    activityOwner: ViewModelStoreOwner,
    onOpenPlatformPriority: () -> Unit,
) {
    // Keep pending settings writes alive when this navigation entry is removed.
    val model: SettingsViewModel = viewModel(viewModelStoreOwner = activityOwner)
    val mode by model.theme.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val priority by model.platformPriority.collectAsStateWithLifecycle()
    LaunchedEffect(key1 = message) {
        message?.let {
            onMessage(it)
            model.clearMessage()
        }
    }
    SettingsScreen(
        mode = mode,
        padding = padding,
        onTheme = model::setTheme,
        priorityEnabled = priority.enabled,
        onOpenPlatformPriority = onOpenPlatformPriority,
    )
}
