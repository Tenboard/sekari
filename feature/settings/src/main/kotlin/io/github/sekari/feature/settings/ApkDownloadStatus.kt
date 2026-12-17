package io.github.sekari.feature.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol

@Composable
internal fun ApkDownloadStatus(
    status: ApkDownloadState,
    totalBytes: Long,
) {
    when (status) {
        ApkDownloadState.WaitingForWifi -> {
            Text(
                text = "Wi-Fi에 연결되면 자동으로 받습니다.",
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        is ApkDownloadState.Downloading -> {
            if (status.receivedBytes == totalBytes) {
                Text(
                    text = "업데이트 파일 확인 중…",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleMedium,
                )
                return
            }
            val context = LocalContext.current
            val received = Formatter.formatFileSize(context, status.receivedBytes)
            val total = Formatter.formatFileSize(context, totalBytes)
            val progress = status.receivedBytes.toDouble() / totalBytes
            val percent = (progress * 100).toInt().coerceIn(0, 99)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "다운로드 중",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "$percent%",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                LinearProgressIndicator(
                    progress = { progress.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "$received / $total",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        ApkDownloadState.ReadyToInstall -> {
            FlowRow(
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(
                    symbol = AppSymbol.CHECK_CIRCLE,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "설치 준비 완료",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        is ApkDownloadState.Failure -> {
            Text(
                text = when (status) {
                    ApkDownloadState.Failure.NETWORK -> "다운로드하지 못했습니다. 인터넷 연결을 확인해 주세요."
                    ApkDownloadState.Failure.TIMEOUT -> "다운로드 시간이 초과됐습니다. 다시 시도해 주세요."
                    ApkDownloadState.Failure.INVALID_RESPONSE -> "업데이트 파일을 받을 수 없습니다. 새 버전을 다시 확인해 주세요."
                    ApkDownloadState.Failure.STORAGE -> "파일을 저장하지 못했습니다. 기기의 저장 공간을 확인해 주세요."
                    ApkDownloadState.Failure.VERIFICATION -> "업데이트 파일을 검증하지 못했습니다."
                },
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

internal fun downloadButtonLabel(status: ApkDownloadState?) =
    when (status) {
        ApkDownloadState.WaitingForWifi -> "지금 다운로드"
        ApkDownloadState.Failure.VERIFICATION -> "다시 다운로드"
        is ApkDownloadState.Failure -> "다시 시도"
        else -> "다운로드"
    }
