package io.github.sekari.feature.settings

import android.content.res.Configuration
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateFetchResult
import io.github.sekari.data.update.AppUpdateInfo
import io.github.sekari.domain.model.AppUpdateCheckResult
import io.github.sekari.feature.settings.component.SettingItem
import io.github.sekari.settings.AppUpdateSetting
import io.github.sekari.settings.AppUpdateSettings
import io.github.sekari.ui.component.screenPadding
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val releaseDateFormat = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.KOREAN)
private val checkTimeFormat = DateTimeFormatter.ofPattern("a h:mm", Locale.KOREAN)

@Composable
internal fun AppUpdateRoute(
    padding: PaddingValues,
    installedVersionName: String,
    activityOwner: ViewModelStoreOwner,
    onMessage: (String) -> Unit,
) {
    val model: AppUpdateViewModel = hiltViewModel()
    val settings: SettingsViewModel = viewModel(viewModelStoreOwner = activityOwner)
    val startup: StartupUpdateViewModel = viewModel(viewModelStoreOwner = activityOwner)
    val downloads: ApkDownloadViewModel = viewModel(viewModelStoreOwner = activityOwner)
    val download by downloads.state.collectAsStateWithLifecycle()
    val state by model.state.collectAsStateWithLifecycle()
    val preferences by settings.updatePreferences.collectAsStateWithLifecycle()
    val update by startup.update.collectAsStateWithLifecycle()
    LaunchedEffect(key1 = state) {
        val result = (state as? AppUpdateUiState.Checked)?.result ?: return@LaunchedEffect
        if (result !is AppUpdateCheckResult.Failure) {
            downloads.discardOtherVersions((result as? AppUpdateCheckResult.Available)?.info)
        }
    }
    LaunchedEffect(key1 = update) {
        update?.takeUnless { it.showDialog }?.let {
            model.showStartupUpdate(it)
            startup.dismiss()
        }
    }
    SettingsMessageEffect(
        model = settings,
        onMessage = onMessage,
    )
    AppUpdateScreen(
        padding = padding,
        installedVersionName = installedVersionName,
        state = state,
        preferences = preferences,
        onPreferenceChange = settings::setUpdatePreference,
        download = download,
        onDownload = downloads::download,
        onInstall = rememberApkInstallAction(
            download = download,
            verify = downloads::verifiedApk,
        ),
        onCancel = downloads::cancel,
        onCheck = model::checkForUpdate,
    )
}

@Composable
internal fun AppUpdateScreen(
    padding: PaddingValues,
    installedVersionName: String,
    state: AppUpdateUiState,
    preferences: AppUpdateSettings?,
    onPreferenceChange: (AppUpdateSetting, Boolean) -> Unit,
    download: ApkDownloadUiState?,
    onDownload: (AppUpdateInfo) -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onCheck: () -> Unit,
) {
    val result = (state as? AppUpdateUiState.Checked)?.result
    val release = when (result) {
        is AppUpdateCheckResult.Available -> result.info
        is AppUpdateCheckResult.Incompatible -> result.info
        null -> download?.release?.takeIf { state == AppUpdateUiState.Idle }
        else -> null
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(padding)
            .padding(screenPadding(padding = padding)),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
        ) {
            if (release != null) {
                releaseCard(
                    installedVersionName = installedVersionName,
                    release = release,
                    incompatible = result is AppUpdateCheckResult.Incompatible,
                    status = download?.takeIf { it.release == release }?.status,
                    onDownload = { onDownload(release) },
                    onInstall = onInstall,
                    onCancel = onCancel,
                    onCheck = onCheck,
                )
            } else {
                item {
                    UpdateOverview(
                        installedVersionName = installedVersionName,
                        state = state,
                        onCheck = onCheck,
                    )
                }
            }
            item {
                Text(
                    text = "업데이트 설정",
                    modifier = Modifier
                        .padding(start = 16.dp, top = 24.dp, bottom = 8.dp)
                        .semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                UpdateSwitch(
                    title = "앱 실행 시 업데이트 확인",
                    checked = preferences?.checkOnLaunch == true,
                    enabled = preferences != null,
                ) { onPreferenceChange(AppUpdateSetting.CHECK_ON_LAUNCH, it) }
                UpdateSwitch(
                    title = "업데이트 자동 다운로드",
                    checked = preferences?.autoDownload == true,
                    enabled = preferences?.checkOnLaunch == true,
                    description = "새 버전이 있으면 설치 파일을 미리 받습니다.",
                ) { onPreferenceChange(AppUpdateSetting.AUTO_DOWNLOAD, it) }
                UpdateSwitch(
                    title = "Wi-Fi에서만 자동 다운로드",
                    checked = preferences?.wifiOnly == true,
                    enabled = preferences?.checkOnLaunch == true && preferences.autoDownload,
                ) { onPreferenceChange(AppUpdateSetting.WIFI_ONLY, it) }
            }
        }
    }
}

@Composable
private fun UpdateSwitch(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    description: String? = null,
    onChange: (Boolean) -> Unit,
) {
    SettingItem(
        title = title,
        description = description,
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.55f)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onChange,
            ),
        trailingContent = {
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = null,
            )
        },
    )
}

@Composable
private fun UpdateOverview(
    installedVersionName: String,
    state: AppUpdateUiState,
    onCheck: () -> Unit,
) {
    val checked = state as? AppUpdateUiState.Checked
    val failure = checked?.result as? AppUpdateCheckResult.Failure
    val checking = state == AppUpdateUiState.Checking
    Column {
        if (checked != null) {
            Surface(
                modifier = Modifier
                    .padding(bottom = 16.dp)
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (failure == null) {
                        AppIcon(
                            symbol = AppSymbol.CHECK_CIRCLE,
                            modifier = Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = failure?.reason?.message() ?: "최신 버전을 사용하고 있습니다.",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (failure == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "현재 버전",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = installedVersionName,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider()
        SettingItem(
            title = when {
                checking -> "확인 중"
                failure != null -> "다시 시도"
                else -> "업데이트 확인"
            },
            description = if (failure == null) checked?.checkedAt?.lastCheckLabel() else null,
            modifier = Modifier
                .clickable(
                    enabled = !checking,
                    role = Role.Button,
                    onClick = onCheck,
                ),
            trailingContent = {
                if (checking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    AppIcon(symbol = AppSymbol.NEXT)
                }
            },
        )
        HorizontalDivider()
    }
}

private fun LazyListScope.releaseCard(
    installedVersionName: String,
    release: AppUpdateInfo,
    incompatible: Boolean,
    status: ApkDownloadState?,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onCheck: () -> Unit,
) {
    item {
        val square = CornerSize(0.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large.copy(bottomStart = square, bottomEnd = square),
                ).padding(start = 20.dp, end = 20.dp, top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (incompatible) "이 기기에서는 업데이트할 수 없습니다" else "새로운 업데이트가 있습니다",
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            AppUpdateVersionText(
                installedVersionName = installedVersionName,
                latestVersionName = release.versionName,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                latestStyle = SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold),
            )
            val size = Formatter.formatFileSize(LocalContext.current, release.apkSizeBytes)
            Text(
                text = "${release.releaseDate.format(releaseDateFormat)} · $size",
                modifier = Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (incompatible) {
                Text(
                    text = "Android API ${release.minSdk} 이상이 필요합니다.",
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            Text(
                text = "변경 사항",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
    items(items = release.changes) { change ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(color = MaterialTheme.colorScheme.surfaceContainer)
                .padding(start = 20.dp, end = 20.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "•")
            Text(text = change)
        }
    }
    item {
        val square = CornerSize(0.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large.copy(topStart = square, topEnd = square),
                ).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val button = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
            if (!incompatible && status != null) {
                ApkDownloadStatus(
                    status = status,
                    totalBytes = release.apkSizeBytes,
                )
            }
            when {
                incompatible -> {
                    Button(
                        onClick = onCheck,
                        modifier = button,
                    ) {
                        Text(text = "다시 확인")
                    }
                }

                status == ApkDownloadState.ReadyToInstall -> {
                    Button(
                        onClick = onInstall,
                        modifier = button,
                    ) {
                        Text(text = "설치하기")
                    }
                }

                status is ApkDownloadState.Downloading -> {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = button,
                    ) {
                        Text(text = "다운로드 취소")
                    }
                }

                else -> {
                    Button(
                        onClick = onDownload,
                        modifier = button,
                    ) {
                        Text(text = downloadButtonLabel(status))
                    }
                    TextButton(
                        onClick = if (status == ApkDownloadState.WaitingForWifi) onCancel else onCheck,
                        modifier = button,
                    ) {
                        Text(
                            text = when (status) {
                                ApkDownloadState.WaitingForWifi -> "자동 다운로드 취소"
                                is ApkDownloadState.Failure -> "새 버전 다시 확인"
                                else -> "다시 확인"
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppUpdateVersionText(
    installedVersionName: String,
    latestVersionName: String,
    style: TextStyle,
    color: Color,
    latestStyle: SpanStyle = SpanStyle(),
) {
    val arrow = InlineTextContent(
        placeholder = Placeholder(
            width = 0.9.em,
            height = 0.9.em,
            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
        ),
    ) {
        AppIcon(
            symbol = AppSymbol.BACK,
            modifier = Modifier
                .fillMaxSize()
                .rotate(180f),
            tint = color,
        )
    }
    Text(
        text = buildAnnotatedString {
            append("$installedVersionName  ")
            appendInlineContent(id = "versionArrow", alternateText = "→")
            append("  ")
            withStyle(latestStyle) { append(latestVersionName) }
        },
        inlineContent = mapOf("versionArrow" to arrow),
        style = style,
        color = color,
    )
}

private fun LocalDateTime.lastCheckLabel(): String {
    val day = if (toLocalDate() == LocalDate.now()) "오늘" else format(releaseDateFormat)
    return "마지막 확인  $day ${format(checkTimeFormat)}"
}

private fun AppUpdateFetchResult.Failure.message(): String =
    when (this) {
        AppUpdateFetchResult.NetworkError -> "인터넷 연결을 확인한 뒤 다시 시도해 주세요."
        AppUpdateFetchResult.Timeout -> "서버 응답이 늦습니다. 잠시 후 다시 시도해 주세요."
        AppUpdateFetchResult.InvalidResponse -> "업데이트 정보를 읽을 수 없습니다."
        AppUpdateFetchResult.HttpError(404) -> "정식 배포 정보를 찾을 수 없습니다."
        AppUpdateFetchResult.HttpError(429) -> "요청이 많습니다. 잠시 후 다시 시도해 주세요."
        is AppUpdateFetchResult.HttpError -> "업데이트 정보를 가져오지 못했습니다."
    }

@Preview(name = "Light", showBackground = true, widthDp = 360, heightDp = 640)
@Preview(name = "Dark", showBackground = true, widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Large font", showBackground = true, widthDp = 320, heightDp = 480, fontScale = 2f)
@Composable
private fun AppUpdateScreenPreview() {
    SekariTheme(darkTheme = isSystemInDarkTheme()) {
        Surface {
            AppUpdateScreen(
                padding = PaddingValues(),
                installedVersionName = "0.1.0",
                state = AppUpdateUiState.Checked(AppUpdateCheckResult.UpToDate, LocalDateTime.now()),
                preferences = AppUpdateSettings(),
                onPreferenceChange = { _, _ -> },
                download = null,
                onDownload = {},
                onInstall = {},
                onCancel = {},
                onCheck = {},
            )
        }
    }
}
