package io.github.sekari.feature.library.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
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
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryUnitHoldings
import io.github.sekari.domain.model.editableRanges
import io.github.sekari.feature.library.DisplayedLinkAddress
import io.github.sekari.feature.library.numberedSourceRows
import io.github.sekari.feature.library.platformLinkLabel
import io.github.sekari.feature.library.rangeLabel

@Composable
internal fun EditHoldingRangeDialog(
    edition: LibraryUnitHoldings,
    unitLabel: String,
    recentRangeId: Long?,
    saving: Boolean,
    saveError: String?,
    onDismiss: () -> Unit,
    onClearSaveError: () -> Unit,
    shareNotice: @Composable () -> Unit = {},
    onSave: (linkId: Long, originals: List<LibraryHoldingRange>, range: LongRange) -> Unit,
    onSaveFirstRange: (linkId: Long, range: LongRange, unit: LibraryHoldingUnit?) -> Unit,
) {
    val choices = remember(edition, recentRangeId) { edition.editChoices(recentRangeId) }
    val numbered = remember(choices) {
        choices.numberedSourceRows(
            linkId = EditRangeChoice::linkId,
            platform = EditRangeChoice::platform,
            address = EditRangeChoice::address,
            ranges = EditRangeChoice::numbers,
        )
    }
    val initial = choices.firstOrNull { it.isRecent } ?: choices.singleOrNull()
    var snapshot by rememberSaveable(edition.id) { mutableStateOf(initial?.snapshot) }
    var selectedUnit by rememberSaveable(edition.id) { mutableStateOf<LibraryHoldingUnit?>(null) }
    val rangeInput = rememberDetailRangeInput(
        key = edition.id,
        initial = initial?.range?.numbers,
    )
    val selected = choices.firstOrNull { it.snapshot.contentEquals(snapshot) }
    val selectionChanged = snapshot != null && selected == null
    val range = rangeInput.numbers
    val requiresUnit = edition.unit == null
    val unit = selectedUnit
    val submit: (() -> Unit)? = if (!saving && selected != null && range != null && range != selected.range?.numbers &&
        (!requiresUnit || unit != null)
    ) {
        {
            val original = selected.range
            if (original == null) {
                onSaveFirstRange(selected.linkId, range, unit)
            } else {
                onSave(selected.linkId, original.originals, range)
            }
        }
    } else {
        null
    }

    DetailAddDialog(
        title = { Text(text = "보유 범위 수정") },
        saving = saving,
        canSave = submit != null,
        error = if (selectionChanged && !saving) "보유 범위가 변경됐어요. 수정할 범위를 다시 선택해 주세요." else rangeInput.error ?: saveError,
        onSubmit = { submit?.invoke() },
        shareNotice = shareNotice,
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
                        .testTag(choice.testTag)
                        .selectable(
                            selected = checked,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = {
                                if (!checked) {
                                    snapshot = choice.snapshot
                                    selectedUnit = null
                                    rangeInput.start.reset(
                                        choice.range
                                            ?.numbers
                                            ?.first
                                            ?.toString()
                                            .orEmpty(),
                                    )
                                    rangeInput.end.reset(
                                        choice.range
                                            ?.numbers
                                            ?.last
                                            ?.toString()
                                            .orEmpty(),
                                    )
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
                        val title = platformLinkLabel(choice.platform, choice.linkId, choice in numbered)
                        Text(text = "$title · ${choice.numbers.rangeLabel(unitLabel)}")
                        choice.address?.let { HoldingLinkAddress(address = it) }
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
            if (requiresUnit) {
                Text(text = "보유 단위를 선택해 주세요.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (unit in LibraryHoldingUnit.entries) {
                        FilterChip(
                            selected = selectedUnit == unit,
                            onClick = {
                                selectedUnit = unit
                                onClearSaveError()
                            },
                            label = { Text(text = if (unit == LibraryHoldingUnit.VOLUME) "단행본(권)" else "연재(화)") },
                            enabled = enabled && !selectionChanged,
                            modifier = Modifier.testTag("editRangeUnit-${unit.name}"),
                        )
                    }
                }
            }
            DetailRangeFields(
                range = rangeInput,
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
    val address: DisplayedLinkAddress?,
    val range: EditableHoldingRange?,
    val isRecent: Boolean,
) {
    val numbers = listOfNotNull(range?.numbers)
    val testTag = range?.originals?.first()?.let { "editRange-${it.rangeId}" } ?: "editRange-empty-$linkId"

    // A Room emission can change a grouped choice while the editor is open.
    val snapshot = buildList {
        add(linkId)
        for (original in range?.originals.orEmpty()) {
            add(original.rangeId)
            add(original.numbers.first)
            add(original.numbers.last)
        }
    }.toLongArray()
}

internal fun LibraryUnitHoldings.canEditRange(holding: LibraryPlatformHolding): Boolean = unit != null || holding.ranges.isEmpty()

private fun LibraryUnitHoldings.editChoices(recentRangeId: Long?): List<EditRangeChoice> =
    buildList {
        for ((platform, holdings) in holdingsByPlatform) {
            for (holding in holdings) {
                if (!canEditRange(holding)) continue
                val address = if (holdings.size > 1) holding.displayedAddress(showFinalUrl = true) else null
                val ranges = if (holding.ranges.isEmpty()) listOf(null) else holding.editableRanges(recentRangeId)
                for (range in ranges) {
                    add(
                        EditRangeChoice(
                            linkId = holding.linkId,
                            platform = platform,
                            address = address,
                            range = range,
                            isRecent = recentRangeId != null && range?.originals?.singleOrNull()?.rangeId == recentRangeId,
                        ),
                    )
                }
            }
        }
    }
