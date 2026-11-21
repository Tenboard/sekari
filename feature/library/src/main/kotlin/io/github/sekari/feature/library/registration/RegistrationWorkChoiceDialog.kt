package io.github.sekari.feature.library.registration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.PlatformLinkWithRanges
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.feature.library.kindLabel
import io.github.sekari.feature.library.platformLabel
import io.github.sekari.ui.component.BookCover
import java.io.File

@Composable
internal fun RegistrationWorkChoiceDialog(
    works: List<WorkDetailRecord>,
    coverFiles: Map<Long, File>,
    saving: Boolean,
    canAddToExistingWork: Boolean,
    onDismiss: () -> Unit,
    onSaveAsNew: () -> Unit,
    onAdd: (Long) -> Unit,
) {
    val multipleWorks = works.size > 1
    var selectedWorkId by rememberSaveable { mutableStateOf<Long?>(null) }
    val targetWorkId = works.singleOrNull()?.work?.id ?: selectedWorkId?.takeIf { id -> works.any { it.work.id == id } }
    val detailsById = remember(works) {
        val details = works.associate { record ->
            val work = record.work
            val author = work.authorDisplay
                ?.trim()
                .orEmpty()
                .ifBlank { "작가 미상" }
            work.id to WorkChoiceDetails(
                subtitle = "$author · ${kindLabel(work.kind)}",
                holdings = record.holdingLabels().ifEmpty { listOf("등록된 플랫폼 없음") },
            )
        }
        val counts = details.values.groupingBy { it }.eachCount()
        details.mapValues { (id, detail) ->
            if (counts.getValue(detail) > 1) detail.copy(subtitle = "${detail.subtitle} · 작품 번호 $id") else detail
        }
    }
    val canSelect = !saving && canAddToExistingWork

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("matchingWorkDialog"),
        title = { Text(text = "같은 제목의 작품이 있어요") },
        text = {
            LazyColumn(modifier = Modifier.selectableGroup()) {
                item {
                    Text(
                        text = if (canAddToExistingWork) {
                            "기존 작품에 추가하면 제목·작가·표지는 그대로 유지돼요."
                        } else {
                            "기존 작품에 추가하려면 항목을 입력하고 각 항목에서 권 또는 화를 선택해 주세요."
                        },
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                if (multipleWorks && canAddToExistingWork) {
                    item {
                        Text(
                            text = "추가할 작품을 선택해 주세요.",
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
                items(
                    items = works,
                    key = { it.work.id },
                ) { record ->
                    val work = record.work
                    val details = detailsById.getValue(work.id)
                    val isSelected = work.id == targetWorkId
                    val selection = if (multipleWorks) {
                        Modifier.selectable(
                            selected = isSelected,
                            enabled = canSelect,
                            role = Role.RadioButton,
                            onClick = { selectedWorkId = work.id },
                        )
                    } else {
                        Modifier
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .then(selection)
                            .padding(vertical = 8.dp)
                            .testTag("matchingWork-${work.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (multipleWorks) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                                enabled = canSelect,
                            )
                        }
                        coverFiles[work.id]?.let { coverFile ->
                            BookCover(
                                file = coverFile,
                                title = work.title,
                                modifier = Modifier
                                    .width(36.dp)
                                    .testTag("matchingWorkCover-${work.id}"),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = work.title,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = details.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            details.holdings.forEach { holding ->
                                Text(
                                    text = holding,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { targetWorkId?.let(onAdd) },
                enabled = canSelect && targetWorkId != null,
                modifier = Modifier.testTag("addToExistingWork"),
            ) { Text(text = "이 작품에 추가") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !saving,
            ) { Text(text = "취소") }
            TextButton(
                onClick = onSaveAsNew,
                enabled = !saving,
                modifier = Modifier.testTag("saveAsNewWork"),
            ) { Text(text = "새 작품으로 등록") }
        },
    )
}

private data class WorkChoiceDetails(
    val subtitle: String,
    val holdings: List<String>,
)

private fun WorkDetailRecord.holdingLabels(): List<String> =
    editions.sortedWith(compareBy({ it.edition.unit?.ordinal ?: Int.MAX_VALUE }, { it.edition.id })).flatMap { (edition, holdings) ->
        val unit = when (edition.unit) {
            EditionUnit.VOLUME -> "권"
            EditionUnit.EPISODE -> "화"
            null -> ""
        }
        holdings.groupBy(PlatformLinkWithRanges::platform).toSortedMap().map { (platform, links) ->
            val ranges = links
                .flatMap(PlatformLinkWithRanges::ranges)
                .sortedWith(compareBy(HoldingRange::startNumber, HoldingRange::endNumber))
                .joinToString(", ") { range ->
                    val number = if (range.startNumber ==
                        range.endNumber
                    ) {
                        "${range.startNumber}"
                    } else {
                        "${range.startNumber}~${range.endNumber}"
                    }
                    "$number$unit"
                }
            val rangeLabel = ranges.ifEmpty {
                when (edition.unit) {
                    EditionUnit.VOLUME -> "단행본(권) · 보유 범위 없음"
                    EditionUnit.EPISODE -> "연재(화) · 보유 범위 없음"
                    null -> "보유 범위 없음"
                }
            }
            listOf(platformLabel(platform), edition.label, rangeLabel)
                .filter(String::isNotBlank)
                .joinToString(" · ")
        }
    }
