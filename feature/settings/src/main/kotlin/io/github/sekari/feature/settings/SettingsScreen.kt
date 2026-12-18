package io.github.sekari.feature.settings

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import io.github.sekari.feature.settings.component.SettingItem
import io.github.sekari.feature.settings.component.ThemeSettingItem
import io.github.sekari.feature.settings.navigation.SettingsDestination
import io.github.sekari.settings.ThemeMode
import io.github.sekari.ui.component.screenPadding
import io.github.sekari.ui.theme.SekariTheme

@Composable
internal fun SettingsScreen(
    mode: ThemeMode,
    padding: PaddingValues,
    onTheme: (ThemeMode) -> Unit,
    priority: PlatformPriorityUiState,
    onOpenPlatformPriority: () -> Unit,
    deleteHistoryWithWork: Boolean?,
    onOpenWorkDeletionHistory: () -> Unit,
    installedVersionName: String,
    onOpenAppUpdate: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .consumeWindowInsets(padding),
        contentPadding = screenPadding(padding = padding),
    ) {
        item {
            ThemeSettingItem(
                mode = mode,
                onTheme = onTheme,
            )
        }
        item {
            SettingItem(
                title = "플랫폼 바로가기",
                description = when {
                    priority.isLoading -> "불러오는 중"
                    priority.loadError != null -> "불러오기 실패"
                    priority.settings.enabled -> "사용"
                    else -> "미사용"
                },
                modifier = Modifier
                    .clickable(
                        onClickLabel = "플랫폼 바로가기 설정 열기",
                        onClick = onOpenPlatformPriority,
                    ),
            )
        }
        item {
            SettingItem(
                title = SettingsDestination.WorkDeletionHistory.title,
                description = deleteHistoryWithWork?.let(::workDeletionHistoryLabel),
                modifier = Modifier
                    .clickable(
                        onClickLabel = "작품 삭제 시 기록 설정 열기",
                        onClick = onOpenWorkDeletionHistory,
                    ),
            )
        }
        item {
            SettingItem(
                title = SettingsDestination.AppUpdate.title,
                description = "현재 버전 $installedVersionName",
                modifier = Modifier
                    .clickable(
                        onClickLabel = "앱 업데이트 화면 열기",
                        onClick = onOpenAppUpdate,
                    ),
            )
        }
    }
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
                priority = PlatformPriorityUiState(isLoading = false),
                onOpenPlatformPriority = {},
                deleteHistoryWithWork = false,
                onOpenWorkDeletionHistory = {},
                installedVersionName = "0.1.0",
                onOpenAppUpdate = {},
            )
        }
    }
}
