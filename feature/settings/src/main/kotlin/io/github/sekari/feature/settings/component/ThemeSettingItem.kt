package io.github.sekari.feature.settings.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.sekari.settings.ThemeMode

@Composable
internal fun ThemeSettingItem(
    mode: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    SettingItem(
        title = "테마",
        modifier = modifier
            .clickable(onClickLabel = "테마 선택") { expanded = true },
        trailingContent = {
            Box {
                Text(text = mode.label)
                Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                    ) {
                        ThemeMode.entries.forEach { choice ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = choice.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                },
                                onClick = {
                                    onTheme(choice)
                                    expanded = false
                                },
                            )
                        }
                    }
                }
            }
        },
    )
}
