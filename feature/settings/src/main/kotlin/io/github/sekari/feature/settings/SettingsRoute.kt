package io.github.sekari.feature.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun SettingsRoute(
    padding: PaddingValues,
    onMessage: (String) -> Unit,
) {
    val model: SettingsViewModel = viewModel()
    val mode by model.theme.collectAsStateWithLifecycle()
    LaunchedEffect(model.message) {
        model.message?.let {
            onMessage(it)
            model.clearMessage()
        }
    }
    SettingsScreen(mode, padding, model::setTheme)
}
