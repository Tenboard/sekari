package io.github.sekari.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
    StartupUpdateDialog(
        installedVersionName = installedVersionName,
        release = prompt.release.info,
        onDismiss = model::dismiss,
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
    onDismiss: () -> Unit,
    onOpenDetails: () -> Unit,
) {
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
                Text(
                    text = release.changes.take(3).joinToString("\n") { "•  $it" },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "나중에") }
        },
        confirmButton = {
            TextButton(onClick = onOpenDetails) { Text(text = "자세히 보기") }
        },
    )
}
