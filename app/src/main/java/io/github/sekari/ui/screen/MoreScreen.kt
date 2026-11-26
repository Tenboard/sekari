package io.github.sekari.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import io.github.sekari.feature.settings.navigation.SettingsDestination
import io.github.sekari.ui.component.screenPadding
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol

@Composable
internal fun MoreScreen(
    padding: PaddingValues,
    onSettings: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).consumeWindowInsets(padding),
        contentPadding = screenPadding(padding = padding),
    ) {
        item {
            ListItem(
                modifier = Modifier.clickable(onClick = onSettings).testTag("settingsButton"),
                leadingContent = { AppIcon(symbol = AppSymbol.SETTINGS) },
                trailingContent = { AppIcon(symbol = AppSymbol.NEXT) },
                supportingContent = { Text(text = "앱 테마") },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                content = { Text(text = SettingsDestination.Home.title) },
            )
        }
    }
}
