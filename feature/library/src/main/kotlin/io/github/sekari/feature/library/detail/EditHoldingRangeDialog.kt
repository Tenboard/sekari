package io.github.sekari.feature.library.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.sekari.domain.model.EditableHoldingRange
import io.github.sekari.domain.model.LibraryHoldingRange
import io.github.sekari.domain.model.LibraryUnitHoldings
import io.github.sekari.domain.model.editableRanges
import io.github.sekari.feature.library.holdingRangeError
import io.github.sekari.feature.library.platformLabel

@Composable
internal fun EditHoldingRangeDialog(
    edition: LibraryUnitHoldings,
    unitLabel: String,
    recentRangeId: Long?,
    saving: Boolean,
    saveError: String?,
    onDismiss: () -> Unit,
    onClearSaveError: () -> Unit,
    onSave: (linkId: Long, originals: List<LibraryHoldingRange>, range: LongRange) -> Unit,
) {
    val choices = remember(edition, recentRangeId) { edition.editChoices(recentRangeId) }
    val initial = choices.firstOrNull { it.isRecent } ?: choices.singleOrNull()
    var snapshot by rememberSaveable(edition.id) { mutableStateOf(initial?.snapshot) }
    var start by rememberSaveable(edition.id) {
        mutableStateOf(
            initial
                ?.range
                ?.numbers
                ?.first
                ?.toString()
                .orEmpty(),
        )
    }
    var end by rememberSaveable(edition.id) {
        mutableStateOf(
            initial
                ?.range
                ?.numbers
                ?.last
                ?.toString()
                .orEmpty(),
        )
    }
    val selected = choices.firstOrNull { it.snapshot.contentEquals(snapshot) }
    val selectionChanged = snapshot != null && selected == null
    val inputError = holdingRangeError(start, end)
    val range = if (inputError == null && start.isNotBlank() && end.isNotBlank()) start.trim().toLong()..end.trim().toLong() else null

    DetailAddDialog(
        title = "보유 범위 수정",
        saving = saving,
        canSave = selected != null && range != null && range != selected.range.numbers,
        error = if (selectionChanged && !saving) "보유 범위가 변경됐어요. 수정할 범위를 다시 선택해 주세요." else inputError ?: saveError,
        onSubmit = { if (selected != null && range != null) onSave(selected.linkId, selected.range.originals, range) },
        onDismiss = onDismiss,
        confirmLabel = "저장",
    ) { enabled ->
        Column(modifier = Modifier.selectableGroup()) {
            choices.forEach { choice ->
                val checked = selected == choice
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("editRange-${choice.range.originals.first().rangeId}")
                        .selectable(
                            selected = checked,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = {
                                if (!checked) {
                                    snapshot = choice.snapshot
                                    start = choice.range.numbers.first
                                        .toString()
                                    end = choice.range.numbers.last
                                        .toString()
                                    onClearSaveError()
                                }
                            },
                        ).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = checked,
                        enabled = enabled,
                        onClick = null,
                    )
                    Column {
                        val numbers = choice.range.numbers
                        val label = if (numbers.first == numbers.last) "${numbers.first}" else "${numbers.first}~${numbers.last}"
                        Text(text = "${choice.platform} · $label$unitLabel")
                        choice.linkLabel?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (choice.isRecent) {
                            Text(
                                text = "방금 추가한 범위예요",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
        if (snapshot != null) {
            DetailRangeFields(
                start = start,
                end = end,
                onStartChange = { start = it },
                onEndChange = { end = it },
                onClearSaveError = onClearSaveError,
                enabled = enabled && !selectionChanged,
                tagPrefix = "editRange",
            )
        }
    }
}

private class EditRangeChoice(
    val linkId: Long,
    val platform: String,
    val linkLabel: String?,
    val range: EditableHoldingRange,
    val isRecent: Boolean,
) {
    // A Room emission can change a grouped choice while the editor is open.
    val snapshot = buildList {
        add(linkId)
        for (original in range.originals) {
            add(original.rangeId)
            add(original.numbers.first)
            add(original.numbers.last)
        }
    }.toLongArray()
}

private fun LibraryUnitHoldings.editChoices(recentRangeId: Long?): List<EditRangeChoice> =
    buildList {
        for ((platform, holdings) in holdingsByPlatform) {
            val name = platformLabel(platform)
            for ((index, holding) in holdings.withIndex()) {
                val multipleLinks = holdings.size > 1
                for (range in holding.editableRanges(recentRangeId)) {
                    add(
                        EditRangeChoice(
                            linkId = holding.linkId,
                            platform = if (multipleLinks) "$name · 항목 ${index + 1}" else name,
                            linkLabel = if (multipleLinks) holding.finalUrl ?: holding.originalUrl ?: "링크 없음" else null,
                            range = range,
                            isRecent = recentRangeId != null && range.originals.singleOrNull()?.rangeId == recentRangeId,
                        ),
                    )
                }
            }
        }
    }
