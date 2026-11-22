package io.github.sekari.feature.library.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sekari.domain.model.LibraryEditionDetail
import io.github.sekari.feature.library.holdingRangeError
import io.github.sekari.feature.library.platformLabel
import kotlinx.coroutines.launch

@Composable
internal fun AddHoldingRangeDialog(
    edition: LibraryEditionDetail,
    unitLabel: String,
    onSave: suspend (linkId: Long, range: LongRange) -> String?,
    onDismiss: () -> Unit,
) {
    var linkId by rememberSaveable(edition.id) {
        mutableStateOf(
            edition.holdingsByPlatform.values
                .singleOrNull()
                ?.singleOrNull()
                ?.linkId,
        )
    }
    var start by rememberSaveable { mutableStateOf("") }
    var end by rememberSaveable { mutableStateOf("") }
    var saveError by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val inputError = holdingRangeError(start, end)
    val selected = linkId?.takeIf { id -> edition.holdingsByPlatform.values.any { holdings -> holdings.any { it.linkId == id } } }
    val range = if (start.isNotBlank() && end.isNotBlank() && inputError == null) start.trim().toLong()..end.trim().toLong() else null

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(text = "보유 범위 추가") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.selectableGroup()) {
                    edition.holdingsByPlatform.forEach { (platform, holdings) ->
                        holdings.forEach { holding ->
                            val isSelected = selected == holding.linkId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("detailHolding-${holding.linkId}")
                                    .selectable(
                                        selected = isSelected,
                                        enabled = !saving,
                                        role = Role.RadioButton,
                                        onClick = {
                                            linkId = holding.linkId
                                            saveError = null
                                        },
                                    ).padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = null,
                                    enabled = !saving,
                                )
                                Column {
                                    Text(text = platformLabel(platform))
                                    Text(
                                        text = holding.rangeLabel(unitLabel),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = holding.originalUrl ?: "링크 없음",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = start,
                        onValueChange = {
                            start = it
                            saveError = null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("detailRangeStart"),
                        enabled = !saving,
                        label = { Text(text = "시작 번호") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        value = end,
                        onValueChange = {
                            end = it
                            saveError = null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("detailRangeEnd"),
                        enabled = !saving,
                        label = { Text(text = "끝 번호") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                (inputError ?: saveError)?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && selected != null && range != null,
                onClick = {
                    if (!saving && selected != null && range != null) {
                        saving = true
                        scope.launch {
                            try {
                                saveError = onSave(selected, range)
                                if (saveError == null) onDismiss()
                            } finally {
                                saving = false
                            }
                        }
                    }
                },
            ) { Text(text = if (saving) "저장 중" else "추가") }
        },
        dismissButton = {
            TextButton(
                enabled = !saving,
                onClick = onDismiss,
            ) { Text(text = "취소") }
        },
    )
}
