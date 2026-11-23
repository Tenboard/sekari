package io.github.sekari.feature.settings

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sekari.settings.ThemeMode
import io.github.sekari.ui.theme.SekariTheme
import kotlin.math.exp

@Composable
internal fun SettingsScreen(
    mode: ThemeMode,
    padding: PaddingValues,
    onTheme: (ThemeMode) -> Unit,
) {
    var dropdownExpended by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .consumeWindowInsets(padding),
        contentPadding = screenPadding(padding = padding),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .clickable {
                        dropdownExpended = true
                    }.semantics {
                        contentDescription = "테마 선택"
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "테마",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .padding(16.dp)
                        .semantics { heading() },
                )

                Box(modifier = Modifier.padding(16.dp)) {
                    Text(text = mode.label)

                    Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                        ThemeDropdown(
                            expended = dropdownExpended,
                            onDismissRequest = { dropdownExpended = false },
                            onTheme = { theme ->
                                onTheme(theme)
                                dropdownExpended = false
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeDropdown(
    expended: Boolean,
    onDismissRequest: (Boolean) -> Unit,
    onTheme: (ThemeMode) -> Unit,
) {
    DropdownMenu(
        expanded = expended,
        onDismissRequest = { onDismissRequest(false) },
    ) {
        ThemeMode.entries.forEach { choice ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = choice.label,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                },
                onClick = { onTheme(choice) },
            )
        }
    }
}

@Composable
private fun screenPadding(
    padding: PaddingValues,
    bottom: Int = 24,
): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        padding.calculateStartPadding(direction) + 16.dp,
        padding.calculateTopPadding() + 12.dp,
        padding.calculateEndPadding(direction) + 16.dp,
        padding.calculateBottomPadding() + bottom.dp,
    )
}

@Preview(name = "Light", showBackground = true, widthDp = 360, heightDp = 640)
@Preview(name = "Dark", showBackground = true, widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Large font", showBackground = true, widthDp = 320, heightDp = 640, fontScale = 2f)
@Composable
private fun SettingsScreenPreview() {
    SekariTheme(darkTheme = isSystemInDarkTheme()) {
        Surface(modifier = Modifier.fillMaxSize()) {
            SettingsScreen(
                mode = ThemeMode.SYSTEM,
                padding = PaddingValues(),
                onTheme = {},
            )
        }
    }
}
