package io.github.sekari.feature.library.registration

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.PlatformLinkWithRanges
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.feature.library.platformLabel
import io.github.sekari.feature.library.rangeLabel
import io.github.sekari.ui.component.BookCover
import java.io.File

@Composable
internal fun RegistrationWorkChoiceDialog(
    choice: RegistrationWorkChoice,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSaveAsNew: () -> Unit,
    onAdd: (Long) -> Unit,
) {
    val works = choice.works
    val canAddToExistingWork = choice.request.canAddToExistingWork
    val multipleWorks = works.size > 1
    var selectedWorkId by rememberSaveable { mutableStateOf<Long?>(null) }
    val targetWorkId = works.singleOrNull()?.work?.id ?: selectedWorkId?.takeIf { id -> works.any { it.work.id == id } }
    val labelsById = remember(works) {
        works.registrationLabelsByWorkId { it.holdingLabels().ifEmpty { listOf("등록된 플랫폼 없음") } }
    }
    val canSelect = !saving && canAddToExistingWork

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .widthIn(max = 388.dp)
                .fillMaxWidth()
                .testTag("matchingWorkDialog"),
            shape = MaterialTheme.shapes.extraLarge,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "작품 등록",
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge,
                            )
                            TextButton(
                                onClick = onDismiss,
                                enabled = !saving,
                            ) { Text(text = "취소") }
                        }
                        Text(
                            text = "같은 제목의 작품이 있어요",
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (canAddToExistingWork) {
                                "기존 작품에는 입력한 항목만 추가돼요. 제목·작가·표지는 유지돼요."
                            } else {
                                "기존 작품에 추가하려면 항목을 입력하고 각 항목에서 권 또는 화를 선택해 주세요."
                            },
                            modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        IncomingHoldings(items = choice.request.items)
                        Text(
                            text = if (multipleWorks && canAddToExistingWork) "추가할 작품을 선택해 주세요" else "내 서재의 작품",
                            modifier = Modifier
                                .padding(top = 16.dp)
                                .semantics { heading() },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    items(
                        items = works,
                        key = { it.work.id },
                    ) { record ->
                        val id = record.work.id
                        WorkChoiceRow(
                            workId = id,
                            labels = labelsById.getValue(id),
                            coverFile = choice.coverFiles[id],
                            selected = selectedWorkId == id,
                            enabled = canSelect,
                            onSelect = if (multipleWorks) ({ selectedWorkId = id }) else null,
                        )
                    }
                }
                Button(
                    onClick = { targetWorkId?.let(onAdd) },
                    enabled = canSelect && targetWorkId != null,
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("addToExistingWork"),
                ) { Text(text = if (multipleWorks) "선택한 작품에 추가" else "이 작품에 추가") }
                OutlinedButton(
                    onClick = onSaveAsNew,
                    enabled = !saving,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("saveAsNewWork"),
                ) { Text(text = "새 작품으로 등록") }
            }
        }
    }
}

@Composable
private fun IncomingHoldings(items: List<NewWorkItem>) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "이번에 입력한 항목",
                modifier = Modifier.padding(end = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column {
                if (items.isEmpty()) Text(text = "입력한 항목 없음")
                items.forEach { item ->
                    val holding = if (item.unit == null) "권·화 미선택" else holdingLabel(item.unit, item.ranges)
                    Text(
                        text = "${item.platform.label} · $holding",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkChoiceRow(
    workId: Long,
    labels: RegistrationWorkLabels,
    coverFile: File?,
    selected: Boolean,
    enabled: Boolean,
    onSelect: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val selection = if (onSelect == null) {
        Modifier
    } else {
        Modifier.selectable(
            selected = selected,
            enabled = enabled,
            role = Role.RadioButton,
            onClick = onSelect,
        )
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 80.dp)
                .then(selection)
                .testTag("matchingWork-$workId")
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (coverFile != null) {
                BookCover(
                    file = coverFile,
                    title = labels.title,
                    modifier = Modifier
                        .width(42.dp)
                        .testTag("matchingWorkCover-$workId"),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = labels.title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = labels.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                )
                labels.holdings.forEach { holding ->
                    Text(
                        text = holding,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (onSelect != null) {
                RadioButton(
                    selected = selected,
                    onClick = null,
                    enabled = enabled,
                )
            }
        }
    }
}

private fun WorkDetailRecord.holdingLabels(): List<String> =
    editions.sortedWith(compareBy({ it.edition.unit?.ordinal ?: Int.MAX_VALUE }, { it.edition.id })).flatMap { (edition, holdings) ->
        holdings.groupBy(PlatformLinkWithRanges::platform).toSortedMap().map { (platform, links) ->
            val ranges = links
                .flatMap(PlatformLinkWithRanges::ranges)
                .map { it.startNumber..it.endNumber }
                .sortedWith(compareBy(LongRange::first, LongRange::last))
            "${platformLabel(platform)} · ${holdingLabel(edition.unit, ranges)}"
        }
    }

private fun holdingLabel(
    unit: EditionUnit?,
    ranges: List<LongRange>,
): String =
    when (unit) {
        EditionUnit.VOLUME -> if (ranges.isEmpty()) "단행본(권) · 보유 범위 없음" else ranges.rangeLabel("권")
        EditionUnit.EPISODE -> if (ranges.isEmpty()) "연재(화) · 보유 범위 없음" else ranges.rangeLabel("화")
        null -> if (ranges.isEmpty()) "보유 범위 없음" else ranges.rangeLabel("")
    }
