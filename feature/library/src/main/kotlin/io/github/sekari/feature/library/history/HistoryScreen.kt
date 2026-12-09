package io.github.sekari.feature.library.history

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.ReadingHistoryItem
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.component.EmptyState
import io.github.sekari.ui.component.ErrorState
import io.github.sekari.ui.component.screenPadding
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val fullDate = DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN)
private val visitTime = DateTimeFormatter.ofPattern("a h:mm", Locale.KOREAN)

private data class HistoryDay(
    val date: LocalDate,
    val visits: MutableList<ReadingHistoryItem>,
)

@Composable
internal fun HistoryScreen(
    state: HistoryState,
    padding: PaddingValues,
    savedCoverFile: (String) -> File?,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    onDelete: (ReadingHistoryEntry) -> Unit,
    onOpen: (ReadingHistoryEntry) -> Unit,
) {
    val now = rememberHistoryCalendar()
    val zone = now.zone
    val grouped = remember(
        key1 = state,
        key2 = zone,
    ) {
        buildList<HistoryDay> {
            for (visit in (state as? HistoryState.Ready)?.visits.orEmpty()) {
                val date = Instant.ofEpochMilli(visit.entry.openedAt).atZone(zone).toLocalDate()
                if (lastOrNull()?.date != date) add(HistoryDay(date, mutableListOf()))
                last().visits.add(visit)
            }
        }
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .consumeWindowInsets(padding)
            .testTag("historyList"),
        contentPadding = screenPadding(padding = padding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                text = "앱에서 열어 본 작품",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        when {
            state == HistoryState.Loading -> item(key = "loading") { HistorySkeleton() }

            state == HistoryState.Failed -> item { ErrorState(message = "기록을 불러오지 못했어요.") }

            grouped.isEmpty() -> item {
                EmptyState(
                    symbol = AppSymbol.HISTORY,
                    title = "아직 기록이 없어요",
                    description = "열람 기록을 모아 볼 수 있는 공간이에요.",
                )
            }

            else -> grouped.forEach { (date, visits) ->
                item(key = "date-${visits.first().entry.workId}") {
                    HistoryDateHeader {
                        Text(
                            text = date.historyLabel(now.toLocalDate()),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                }
                items(
                    items = visits,
                    key = { it.entry.workId },
                ) { (visit, removedFromLibrary) ->
                    HistoryRow(
                        visit = visit,
                        removedFromLibrary = removedFromLibrary,
                        cover = visit.coverFileName?.let(savedCoverFile),
                        zone = zone,
                        checked = if (selected.isEmpty()) null else visit.workId in selected,
                        onToggle = { onToggle(visit.workId) },
                        onDelete = { onDelete(visit) },
                        onOpen = { onOpen(visit) },
                    )
                }
            }
        }
    }
}

private fun LocalDate.historyLabel(today: LocalDate): String =
    when (this) {
        today -> "오늘"
        today.minusDays(1) -> "어제"
        else -> format(fullDate)
    }

@Composable
internal fun HistoryDateHeader(label: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        label()
        HorizontalDivider(modifier = Modifier.weight(1f))
    }
}

@Composable
private fun HistoryRow(
    visit: ReadingHistoryEntry,
    removedFromLibrary: Boolean,
    cover: File?,
    zone: ZoneId,
    checked: Boolean?,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit,
) {
    val action = if (checked == null) {
        Modifier.combinedClickable(
            role = Role.Button,
            onClickLabel = "플랫폼 링크 다시 열기",
            onClick = onOpen,
            onLongClickLabel = "기록 선택",
            onLongClick = onToggle,
        )
    } else {
        Modifier.toggleable(value = checked, role = Role.Checkbox) { onToggle() }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history-${visit.workId}")
            .then(action)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BookCover(
            file = cover,
            title = visit.title,
            modifier = Modifier.width(52.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = visit.title,
                textAlign = TextAlign.Start,
                style = MaterialTheme.typography.titleMedium,
                color = if (removedFromLibrary) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = visit.platformAndSelection(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = Instant.ofEpochMilli(visit.openedAt).atZone(zone).format(visitTime),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (removedFromLibrary) {
                Text(
                    text = "서재에서 삭제됨",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (checked == null) {
            IconButton(onClick = onDelete) {
                AppIcon(
                    symbol = AppSymbol.DELETE,
                    description = "${visit.title} 기록 삭제",
                )
            }
        } else {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.width(48.dp),
            )
        }
    }
}

@Composable
private fun rememberHistoryCalendar(): ZonedDateTime {
    val context = LocalContext.current
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    LifecycleResumeEffect(key1 = context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                now = ZonedDateTime.now()
            }
        }
        val changes = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, changes, ContextCompat.RECEIVER_NOT_EXPORTED)
        now = ZonedDateTime.now()
        onPauseOrDispose { context.unregisterReceiver(receiver) }
    }
    return now
}
