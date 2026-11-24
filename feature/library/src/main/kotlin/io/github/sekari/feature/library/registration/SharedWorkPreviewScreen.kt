package io.github.sekari.feature.library.registration

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sekari.feature.library.WorkDetailHeader

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedWorkPreviewScreen(
    state: RegistrationUiState,
    coverLoading: Boolean,
    coverReadyForSave: Boolean,
    saving: Boolean,
    snackbar: SnackbarHostState,
    onRegister: () -> Unit,
    onAction: (RegistrationAction) -> Unit,
    onClose: () -> Unit,
    cover: @Composable (Modifier) -> Unit,
) {
    BackHandler { if (!saving) onClose() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "공유한 작품") },
                actions = {
                    TextButton(
                        onClick = onClose,
                        enabled = !saving,
                        modifier = Modifier.testTag("cancelSharedDraft"),
                    ) { Text(text = "취소") }
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbar) },
    ) { padding ->
        RegistrationForm(
            state = state,
            onAction = onAction,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .padding(horizontal = 20.dp),
            fetchEnabled = !coverLoading,
            coverReadyForSave = coverReadyForSave && !coverLoading,
            saving = saving,
            onRegister = onRegister,
        ) {
            WorkDetailHeader(cover = { modifier -> cover(modifier.aspectRatio(2f / 3f)) }) {
                if (state.metadata is RegistrationMetadataState.Loading) {
                    RegistrationSkeleton(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp),
                    )
                    RegistrationSkeleton(
                        modifier = Modifier
                            .fillMaxWidth(0.65f)
                            .height(18.dp),
                    )
                } else {
                    Text(
                        text = state.title.ifBlank { "제목 미입력" },
                        modifier = Modifier
                            .testTag("sharedWorkTitle")
                            .semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.author.ifBlank { "작가 미입력" },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val summary = registrationPlatformSummary(state.items)
                    if (summary.isNotBlank()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
        }
    }
}
