package io.github.sekari.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sekari.feature.settings.component.SettingItem
import io.github.sekari.ui.component.screenPadding

internal fun workDeletionHistoryLabel(deleteHistory: Boolean): String = if (deleteHistory) "기록도 함께 삭제" else "기록 남기기"

@Composable
internal fun WorkDeletionHistoryRoute(
    padding: PaddingValues,
    activityOwner: ViewModelStoreOwner,
    onMessage: (String) -> Unit,
) {
    val model: SettingsViewModel = viewModel(viewModelStoreOwner = activityOwner)
    val deleteHistoryWithWork by model.deleteHistoryWithWork.collectAsStateWithLifecycle()
    SettingsMessageEffect(
        model = model,
        onMessage = onMessage,
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(padding)
            .verticalScroll(rememberScrollState())
            .padding(screenPadding(padding = padding)),
    ) {
        Text(
            text = "이후 삭제하는 작품의 열람 기록에 적용됩니다.",
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(modifier = Modifier.selectableGroup()) {
            for (delete in listOf(false, true)) {
                val selected = deleteHistoryWithWork == delete
                SettingItem(
                    title = workDeletionHistoryLabel(delete),
                    modifier = Modifier
                        .selectable(
                            selected = selected,
                            enabled = deleteHistoryWithWork != null,
                            role = Role.RadioButton,
                            onClick = { model.setDeleteHistoryWithWork(delete) },
                        ),
                    trailingContent = {
                        RadioButton(
                            selected = selected,
                            onClick = null,
                            enabled = deleteHistoryWithWork != null,
                        )
                    },
                )
            }
        }
    }
}
