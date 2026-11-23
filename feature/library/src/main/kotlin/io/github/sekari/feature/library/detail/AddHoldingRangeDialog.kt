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
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryUnitHoldings
import io.github.sekari.feature.library.holdingRangeError
import io.github.sekari.feature.library.platformLabel

@Composable
internal fun AddHoldingRangeDialog(
    edition: LibraryUnitHoldings,
    unitLabel: String,
    saving: Boolean,
    saveError: String?,
    onSave: (linkId: Long, range: LongRange) -> Unit,
    onClearSaveError: () -> Unit,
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
    val inputError = holdingRangeError(start, end)
    val selected = linkId?.takeIf { id -> edition.holdingsByPlatform.values.any { holdings -> holdings.any { it.linkId == id } } }
    val range = if (start.isNotBlank() && end.isNotBlank() && inputError == null) start.trim().toLong()..end.trim().toLong() else null

    DetailAddDialog(
        title = "보유 범위 추가",
        saving = saving,
        canSave = selected != null && range != null,
        error = inputError ?: saveError,
        onSubmit = { onSave(checkNotNull(selected), checkNotNull(range)) },
        onDismiss = onDismiss,
    ) { enabled ->
        HoldingLinkChoices(
            edition = edition,
            unitLabel = unitLabel,
            selectedId = selected,
            enabled = enabled,
            tagPrefix = "detailHolding",
        ) { holding ->
            if (linkId != holding.linkId) {
                linkId = holding.linkId
                onClearSaveError()
            }
        }
        DetailRangeFields(
            start = start,
            end = end,
            onStartChange = { start = it },
            onEndChange = { end = it },
            onClearSaveError = onClearSaveError,
            enabled = enabled,
            tagPrefix = "detailRange",
        )
    }
}

@Composable
internal fun HoldingLinkChoices(
    edition: LibraryUnitHoldings,
    unitLabel: String,
    selectedId: Long?,
    enabled: Boolean,
    tagPrefix: String,
    onSelect: (LibraryPlatformHolding) -> Unit,
) {
    Column(modifier = Modifier.selectableGroup()) {
        edition.holdingsByPlatform.forEach { (platform, holdings) ->
            val urlCounts = remember(holdings) { holdings.groupingBy { it.originalUrl }.eachCount() }
            holdings.forEachIndexed { index, holding ->
                val isSelected = selectedId == holding.linkId
                val repeatedUrl = urlCounts.getValue(holding.originalUrl) > 1
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("$tagPrefix-${holding.linkId}")
                        .selectable(
                            selected = isSelected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelect(holding) },
                        ).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null,
                        enabled = enabled,
                    )
                    Column {
                        val name = platformLabel(platform)
                        Text(text = if (repeatedUrl) "$name · 항목 ${index + 1}" else name)
                        Text(
                            text = holding.rangeLabel(unitLabel),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = holding.originalUrl ?: "링크 없음",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        val finalUrl = holding.finalUrl
                        if (repeatedUrl && !finalUrl.isNullOrBlank() && finalUrl != holding.originalUrl) {
                            Text(
                                text = "작품 주소 $finalUrl",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
