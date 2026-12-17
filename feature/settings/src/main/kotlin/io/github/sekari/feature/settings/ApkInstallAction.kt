package io.github.sekari.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateInfo
import kotlinx.coroutines.launch
import java.io.File

@Composable
internal fun rememberApkInstallAction(
    download: ApkDownloadUiState?,
    verify: suspend (AppUpdateInfo) -> File?,
): () -> Unit {
    if (download?.status != ApkDownloadState.ReadyToInstall) return {}
    val release = download.release
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var explain by rememberSaveable(release.apkSha256) { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    val installer = rememberLauncherForActivityResult(contract = ActivityResultContracts.StartActivityForResult()) {
        // Android에서 설치를 취소해도 다시 설치할 수 있도록 준비 상태를 유지합니다.
        checking = false
    }

    fun requestInstall(fromSettings: Boolean) {
        if (checking) return
        checking = true
        scope.launch {
            var opened = false
            try {
                val apk = verify(release) ?: return@launch
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
                if (context.packageManager.canRequestPackageInstalls()) {
                    opened = context.openSystemScreen(installer::launch) { context.apkInstallerIntent(apk) }
                } else if (fromSettings) {
                    Toast.makeText(context, "설치를 허용하지 않았습니다.", Toast.LENGTH_SHORT).show()
                } else {
                    explain = true
                }
            } catch (_: SecurityException) {
                context.showInstallError()
            } finally {
                if (!opened) checking = false
            }
        }
    }

    val settings = rememberLauncherForActivityResult(contract = ActivityResultContracts.StartActivityForResult()) {
        requestInstall(fromSettings = true)
    }
    if (explain) {
        AlertDialog(
            onDismissRequest = { explain = false },
            title = { Text(text = "설치 허용이 필요합니다") },
            text = { Text(text = "설정에서 ‘이 출처 허용’을 켜 주세요.\n돌아오면 설치 확인 화면이 열립니다.") },
            dismissButton = {
                TextButton(onClick = { explain = false }) { Text(text = "취소") }
            },
            confirmButton = {
                TextButton(onClick = {
                    explain = false
                    context.openSystemScreen(settings::launch) { context.installSettingsIntent() }
                }) {
                    Text(text = "설정 열기")
                }
            },
        )
    }
    return { requestInstall(fromSettings = false) }
}

private inline fun Context.openSystemScreen(
    launch: (Intent) -> Unit,
    intent: () -> Intent?,
): Boolean {
    val opened = try {
        intent()?.let(launch) != null
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
    if (!opened) showInstallError()
    return opened
}

private fun Context.showInstallError() {
    Toast.makeText(this, "설치 화면을 열 수 없습니다. 기기의 설치 설정을 확인해 주세요.", Toast.LENGTH_LONG).show()
}
