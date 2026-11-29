package io.github.sekari.feature.library.registration

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedWorkPreviewScreen(
    state: RegistrationUiState,
    coverLoading: Boolean,
    validation: RegistrationValidation,
    shimmer: State<Float>?,
    commonExpanded: Boolean,
    requestedPlatformId: Long?,
    onToggleCommon: () -> Unit,
    actions: @Composable () -> Unit,
    saving: Boolean,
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
        bottomBar = actions,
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
            validation = validation,
            shimmer = shimmer,
            commonExpanded = commonExpanded,
            requestedPlatformId = requestedPlatformId,
            saving = saving,
        ) {
            RegistrationHero(
                state = state,
                emptyTitle = "제목 미입력",
                shimmer = shimmer,
                modifier = Modifier.padding(bottom = 12.dp),
                cover = cover,
            )
            RegistrationCommonHeader(
                expanded = commonExpanded,
                onToggle = onToggleCommon,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
