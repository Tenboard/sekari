package io.github.sekari.feature.settings.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal fun SettingItem(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    trailingContent: @Composable (() -> Unit)? = null,
) {
    ListItem(
        modifier = modifier
            .fillMaxWidth(),
        supportingContent = description?.let { { Text(text = it) } },
        trailingContent = trailingContent,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
