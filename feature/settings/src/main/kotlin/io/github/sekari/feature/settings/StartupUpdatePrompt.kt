package io.github.sekari.feature.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateInfo

@Composable
fun StartupUpdatePrompt(
    eligible: Boolean,
    installedVersionName: String,
    onOpenDetails: () -> Unit,
) {
    val model: StartupUpdateViewModel = viewModel()
    val update by model.update.collectAsStateWithLifecycle()
    LaunchedEffect(key1 = eligible) {
        model.onLibraryVisibilityChanged(eligible)
    }
    val prompt = update?.takeIf { eligible && it.showDialog } ?: return
    val downloads: ApkDownloadViewModel = viewModel()
    val download by downloads.state.collectAsStateWithLifecycle()
    val release = prompt.release.info
    LaunchedEffect(key1 = release) {
        downloads.onStartupUpdate(release)
    }
    StartupUpdateDialog(
        installedVersionName = installedVersionName,
        release = release,
        status = download?.takeIf { it.release == release }?.status,
        onDownload = { downloads.download(release) },
        onInstall = rememberApkInstallAction(
            download = download,
            verify = downloads::verifiedApk,
        ),
        onCancel = downloads::cancel,
        onDismiss = {
            downloads.postpone()
            model.dismiss()
        },
        onOpenDetails = {
            model.requestDetails()
            onOpenDetails()
        },
    )
}

@Composable
internal fun StartupUpdateDialog(
    installedVersionName: String,
    release: AppUpdateInfo,
    status: ApkDownloadState?,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onOpenDetails: () -> Unit,
) {
    val canDownload = status == null || status is ApkDownloadState.Failure || status == ApkDownloadState.WaitingForWifi
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "새 버전이 있습니다",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppUpdateVersionText(
                    installedVersionName = installedVersionName,
                    latestVersionName = release.versionName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (status == null) {
                    Text(
                        text = release.changes.take(3).joinToString("\n") { "•  $it" },
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    ApkDownloadStatus(
                        status = status,
                        totalBytes = release.apkSizeBytes,
                    )
                }
                if (canDownload) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = Formatter.formatFileSize(LocalContext.current, release.apkSizeBytes),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = onOpenDetails) { Text(text = "자세히 보기") }
                    }
                }
            }
        },
        dismissButton = {
            if (canDownload) {
                TextButton(onClick = onDismiss) { Text(text = "나중에") }
            } else {
                TextButton(onClick = onOpenDetails) { Text(text = "자세히 보기") }
            }
        },
        confirmButton = {
            when (status) {
                is ApkDownloadState.Downloading -> TextButton(onClick = onCancel) { Text(text = "다운로드 취소") }

                ApkDownloadState.ReadyToInstall -> TextButton(onClick = onInstall) { Text(text = "설치하기") }

                else -> TextButton(onClick = onDownload) {
                    Text(text = downloadButtonLabel(status))
                }
            }
        },
    )
}
