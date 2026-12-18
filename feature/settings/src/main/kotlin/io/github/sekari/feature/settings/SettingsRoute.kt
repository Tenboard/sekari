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
    onOpenWorkDeletionHistory: () -> Unit,
    installedVersionName: String,
    onOpenAppUpdate: () -> Unit,
) {
    // Keep pending settings writes alive when this navigation entry is removed.
    val model: SettingsViewModel = viewModel(viewModelStoreOwner = activityOwner)
    val mode by model.theme.collectAsStateWithLifecycle()
    val priority by model.platformPriority.collectAsStateWithLifecycle()
    val deleteHistoryWithWork by model.deleteHistoryWithWork.collectAsStateWithLifecycle()
    SettingsMessageEffect(
        model = model,
        onMessage = onMessage,
    )
    SettingsScreen(
        mode = mode,
        padding = padding,
        onTheme = model::setTheme,
        priority = priority,
        deleteHistoryWithWork = deleteHistoryWithWork,
        onOpenWorkDeletionHistory = onOpenWorkDeletionHistory,
        onOpenPlatformPriority = onOpenPlatformPriority,
        installedVersionName = installedVersionName,
        onOpenAppUpdate = onOpenAppUpdate,
    )
}

@Composable
internal fun SettingsMessageEffect(
    model: SettingsViewModel,
    onMessage: (String) -> Unit,
) {
    val message by model.message.collectAsStateWithLifecycle()
    LaunchedEffect(key1 = message) {
        model.consumeMessage()?.let(onMessage)
    }
}
