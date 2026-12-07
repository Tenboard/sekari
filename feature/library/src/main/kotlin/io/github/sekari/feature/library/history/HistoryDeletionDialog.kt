package io.github.sekari.feature.library.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.feature.library.platformLabel
import io.github.sekari.ui.component.BookCover
import java.io.File

internal fun ReadingHistoryEntry.platformAndSelection(): String = listOfNotNull(platformLabel(platform), selectionLabel).joinToString(" · ")

@Composable
internal fun HistoryDeletionDialog(
    request: HistoryDeletion.Confirming,
    savedCoverFile: (String) -> File?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val count = request.targets.size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = if (count == 1) "이 기록을 삭제할까요?" else "선택한 기록 ${count}건을 삭제할까요?") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(text = "서재의 작품과 플랫폼 링크, 보유 범위는 그대로 유지됩니다.")
                }
                if (request.failed) {
                    item {
                        Text(
                            text = "기록을 삭제하지 못했어요. 다시 시도해 주세요.",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                items(
                    items = request.targets,
                    key = { it.workId },
                ) { visit ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BookCover(
                            file = visit.coverFileName?.let(savedCoverFile),
                            title = visit.title,
                            modifier = Modifier
                                .width(42.dp)
                                .testTag("historyDeletionCover-${visit.workId}"),
                        )
                        Column {
                            Text(
                                text = visit.title,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = visit.platformAndSelection(),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !request.deleting,
            ) { Text(text = "취소") }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !request.deleting,
            ) {
                Text(
                    text = if (request.deleting) "삭제 중…" else "기록 삭제",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
    )
}
