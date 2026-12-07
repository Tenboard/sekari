package io.github.sekari.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.sekari.ui.component.BookCover
import java.io.File

private const val PREVIEW_WORK_COUNT = 3

@Composable
internal fun WorkDeletionDialog(
    state: WorkDeletionState,
    model: WorkDeletionViewModel,
    savedCoverFile: (String) -> File?,
    onDeleted: (String) -> Unit,
) {
    if (state is WorkDeletionState.Deleted) {
        LaunchedEffect(key1 = state) {
            if (model.consume(state)) {
                onDeleted(if (state.count == 0) "이미 서재에서 삭제된 작품이에요." else "작품 ${state.count}개를 서재에서 삭제했어요.")
            }
        }
    }
    if (state !is WorkDeletionState.Confirming) return
    val count = state.targets.size
    var expanded by rememberSaveable { mutableStateOf(false) }
    val visibleTargets = if (expanded) state.targets else state.targets.take(PREVIEW_WORK_COUNT)
    val remainingCount = count - visibleTargets.size
    AlertDialog(
        onDismissRequest = model::dismiss,
        title = { Text(text = if (count == 1) "이 작품을 삭제할까요?" else "작품 ${count}개를 삭제할까요?") },
        text = {
            val listState = rememberLazyListState()
            if (state.failed) {
                LaunchedEffect(key1 = listState) { listState.scrollToItem(0) }
            }
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.failed) {
                    item {
                        Text(
                            text = if (state.deleteHistory == null) {
                                "기록 설정을 불러오지 못했어요. 창을 닫고 다시 시도해 주세요."
                            } else {
                                "삭제하지 못했어요. 다시 시도해 주세요."
                            },
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                item {
                    Text(text = "서재에 저장한 플랫폼 링크와 보유 범위도 함께 삭제됩니다. 삭제 후에는 복구할 수 없습니다.")
                }
                state.deleteHistory?.let { deleteHistory ->
                    item {
                        Text(text = if (deleteHistory) "선택한 작품의 열람 기록도 함께 삭제됩니다." else "열람 기록은 남고 ‘서재에서 삭제됨’으로 표시됩니다.")
                    }
                }
                items(
                    items = visibleTargets,
                    key = { it.workId },
                ) { work ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BookCover(
                            file = work.coverFileName?.let(savedCoverFile),
                            title = work.title,
                            modifier = Modifier.width(28.dp),
                        )
                        Column {
                            Text(
                                text = work.title,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = kindLabel(work.kind),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
                if (remainingCount > 0) {
                    item {
                        TextButton(
                            onClick = { expanded = true },
                            enabled = !state.deleting,
                        ) { Text(text = "나머지 ${remainingCount}개 보기") }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = model::dismiss,
                enabled = !state.deleting,
            ) { Text(text = "취소") }
        },
        confirmButton = {
            TextButton(
                onClick = model::confirm,
                enabled = !state.deleting && state.deleteHistory != null,
            ) {
                Text(
                    text = when {
                        state.deleting -> "삭제 중…"
                        count == 1 -> "작품 삭제"
                        else -> "${count}개 삭제"
                    },
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
    )
}
