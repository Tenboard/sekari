package io.github.sekari.feature.library.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryUnitHoldings
import io.github.sekari.feature.library.platformLabel
import io.github.sekari.feature.library.rangeLabel

@Composable
internal fun NextHoldingDialog(
    edition: LibraryUnitHoldings,
    linkIds: LongArray,
    unitLabel: String,
    saving: Boolean,
    saveError: String?,
    onClearSaveError: () -> Unit,
    onSave: (NextHoldingRequest) -> Unit,
    shareNotice: @Composable () -> Unit,
    onDismiss: () -> Unit,
) {
    val next = remember(edition) { edition.nextHolding() }
    val choices = remember(edition, linkIds) {
        val ids = linkIds.toSet()
        edition.holdingsByPlatform
            .mapValues { (_, holdings) -> holdings.filter { it.linkId in ids } }
            .filterValues { it.isNotEmpty() }
    }
    var selectedId by rememberSaveable { mutableStateOf(linkIds.singleOrNull()) }
    val platform = choices.entries.firstOrNull { (_, holdings) -> holdings.any { it.linkId == selectedId } }?.key
    val isEpisode = edition.unit == LibraryHoldingUnit.EPISODE
    val request = if (platform != null && next != null) {
        NextHoldingRequest(edition.id, checkNotNull(selectedId), platform, next.number, unitLabel)
    } else {
        null
    }
    DetailAddDialog(
        title = {
            if (request == null) {
                Text(text = "다음 $unitLabel 추가")
            } else {
                val highlight = SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text(
                    text = buildAnnotatedString {
                        append("${platformLabel(request.platform)}에\n")
                        withStyle(highlight) { append("${request.number}$unitLabel") }
                        append(if (isEpisode) "를 추가할까요?" else "을 추가할까요?")
                    },
                )
            }
        },
        saving = saving,
        canSave = request != null,
        error = saveError,
        shareNotice = shareNotice,
        onSubmit = { if (request != null) onSave(request) },
        onDismiss = onDismiss,
    ) { enabled ->
        when {
            next == null -> {
                Text(text = "추가할 수 있는 최대 번호에 도달했어요.")
            }

            choices.isEmpty() -> {
                Text(text = "플랫폼 항목이 바뀌었어요. 다시 선택해 주세요.")
            }

            else -> {
                val previous = next.previousPlatform
                Text(
                    text = when {
                        previous == null -> "아직 보유 범위가 없어 1${unitLabel}부터 시작해요."
                        isEpisode -> "전체 플랫폼 중 가장 높은 회차는\n${platformLabel(previous)}의 ${next.number - 1}화예요."
                        else -> "전체 플랫폼 중 가장 높은 권수는\n${platformLabel(previous)}의 ${next.number - 1}권이에요."
                    },
                )
                if (linkIds.size > 1) {
                    Text(text = "추가할 항목을 선택해 주세요.")
                    HoldingLinkChoices(
                        holdingsByPlatform = choices,
                        unitLabel = unitLabel,
                        selectedId = selectedId,
                        enabled = enabled,
                        tagPrefix = "nextHolding",
                    ) {
                        selectedId = it.linkId
                        onClearSaveError()
                    }
                }
                if (platform != null) {
                    val ranges = remember(edition, platform) { edition.rangesAfterAdding(platform, next.number) }
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "추가 후 보유 범위",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = ranges.rangeLabel(unitLabel),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}
