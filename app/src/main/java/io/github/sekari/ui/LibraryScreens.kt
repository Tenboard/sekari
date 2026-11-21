package io.github.sekari.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.component.EmptyState
import io.github.sekari.ui.component.ErrorState
import io.github.sekari.ui.component.LoadingState
import io.github.sekari.ui.component.screenPadding
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class HistoryItem(
    val id: Long,
    val title: String,
    val source: String,
    val openedAt: Long,
    val coverFile: File? = null,
)

@Composable
internal fun HistoryScreen(
    history: List<HistoryItem>,
    loading: Boolean,
    error: String?,
    padding: PaddingValues,
    onOpen: (HistoryItem) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val grouped =
        remember(
            key1 = history,
            key2 = zone,
        ) {
            history.groupBy { Instant.ofEpochMilli(it.openedAt).atZone(zone).toLocalDate() }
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
            loading -> {
                item { LoadingState(label = "기록 불러오는 중") }
            }

            error != null -> {
                item { ErrorState(message = error) }
            }

            history.isEmpty() -> {
                item {
                    EmptyState(
                        symbol = AppSymbol.HISTORY,
                        title = "아직 기록이 없어요",
                        description = "열람 기록을 모아 볼 수 있는 공간이에요.",
                    )
                }
            }

            else -> {
                grouped.forEach { (date, visits) ->
                    item(key = "date-$date") {
                        Text(
                            text =
                                when (date) {
                                    today -> "오늘"
                                    today.minusDays(1) -> "어제"
                                    else -> date.format(DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN))
                                },
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
                        )
                    }
                    items(visits, key = { "visit-${it.id}" }) { visit ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClickLabel = "작품 링크 다시 열기") { onOpen(visit) }
                                .padding(vertical = 6.dp)
                                .testTag("history-${visit.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            BookCover(
                                file = visit.coverFile,
                                title = visit.title,
                                modifier = Modifier.width(56.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = visit.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val time =
                                    Instant
                                        .ofEpochMilli(visit.openedAt)
                                        .atZone(zone)
                                        .format(DateTimeFormatter.ofPattern("a h:mm", Locale.KOREAN))
                                Text(
                                    text = "${visit.source} · $time",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            AppIcon(symbol = AppSymbol.NEXT)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MoreScreen(
    padding: PaddingValues,
    onSettings: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).consumeWindowInsets(padding),
        contentPadding = screenPadding(padding = padding),
    ) {
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIcon(
                    symbol = AppSymbol.LIBRARY,
                    modifier = Modifier.size(48.dp),
                )
                Text(
                    text = "세카리",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = "나의 만화와 라이트노벨 서재",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            ListItem(
                headlineContent = { Text(text = "설정") },
                supportingContent = { Text(text = "앱 테마") },
                leadingContent = { AppIcon(symbol = AppSymbol.SETTINGS) },
                trailingContent = { AppIcon(symbol = AppSymbol.NEXT) },
                modifier = Modifier.clickable(onClick = onSettings).testTag("settingsButton"),
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            )
        }
    }
}
