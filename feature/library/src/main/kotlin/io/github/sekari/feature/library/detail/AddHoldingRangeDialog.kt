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
import io.github.sekari.feature.library.DisplayedLinkAddress
import io.github.sekari.feature.library.numberedSourceRows
import io.github.sekari.feature.library.platformLinkLabel

@Composable
internal fun AddHoldingRangeDialog(
    edition: LibraryUnitHoldings,
    unitLabel: String,
    saving: Boolean,
    saveError: String?,
    onSave: (linkId: Long, range: LongRange) -> Unit,
    onClearSaveError: () -> Unit,
    shareNotice: @Composable () -> Unit = {},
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
    val rangeInput = rememberDetailRangeInput(key = edition.id)
    val selected = linkId?.takeIf { id -> edition.holdingsByPlatform.values.any { holdings -> holdings.any { it.linkId == id } } }
    val range = rangeInput.numbers

    DetailAddDialog(
        title = { Text(text = "보유 범위 추가") },
        saving = saving,
        canSave = selected != null && range != null,
        error = rangeInput.error ?: saveError,
        shareNotice = shareNotice,
        onSubmit = { onSave(checkNotNull(selected), checkNotNull(range)) },
        onDismiss = onDismiss,
    ) { enabled ->
        HoldingLinkChoices(
            holdingsByPlatform = edition.holdingsByPlatform,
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
            range = rangeInput,
            onClearSaveError = onClearSaveError,
            enabled = enabled,
            tagPrefix = "detailRange",
        )
    }
}

@Composable
internal fun HoldingLinkChoices(
    holdingsByPlatform: Map<String, List<LibraryPlatformHolding>>,
    unitLabel: String,
    selectedId: Long?,
    enabled: Boolean,
    tagPrefix: String,
    onSelect: (LibraryPlatformHolding) -> Unit,
) {
    Column(modifier = Modifier.selectableGroup()) {
        holdingsByPlatform.forEach { (platform, holdings) ->
            val originalUrlCounts = remember(holdings) { holdings.groupingBy { it.originalUrl }.eachCount() }

            fun addressFor(holding: LibraryPlatformHolding): DisplayedLinkAddress {
                val repeatedUrl = originalUrlCounts.getValue(holding.originalUrl) > 1
                return holding.displayedAddress(showFinalUrl = repeatedUrl)
            }

            val numbered = remember(platform, holdings) {
                holdings.numberedSourceRows(
                    linkId = LibraryPlatformHolding::linkId,
                    platform = { platform },
                    address = ::addressFor,
                    ranges = LibraryPlatformHolding::numberRanges,
                )
            }
            holdings.forEach { holding ->
                val isSelected = selectedId == holding.linkId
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
                        Text(text = platformLinkLabel(platform, holding.linkId, holding in numbered))
                        Text(
                            text = holding.rangeLabel(unitLabel),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        HoldingLinkAddress(address = addressFor(holding))
                    }
                }
            }
        }
    }
}

internal fun LibraryPlatformHolding.displayedAddress(showFinalUrl: Boolean): DisplayedLinkAddress {
    val visibleFinalUrl = finalUrl?.takeIf { it.isNotBlank() && it != originalUrl && (showFinalUrl || originalUrl == null) }
    return DisplayedLinkAddress(originalUrl, visibleFinalUrl)
}

@Composable
internal fun HoldingLinkAddress(address: DisplayedLinkAddress) {
    Text(
        text = address.originalUrl ?: "링크 없음",
        style = MaterialTheme.typography.bodySmall,
    )
    address.finalUrl?.let { finalUrl ->
        Text(
            text = "작품 주소 $finalUrl",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
