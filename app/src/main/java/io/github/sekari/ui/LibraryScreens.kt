package io.github.sekari.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.model.Platform
import io.github.sekari.settings.ThemeMode
import io.github.sekari.ui.component.BookCover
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

internal fun kindLabel(kind: String) =
    when (kind) {
        "COMIC" -> "만화"
        "LIGHT_NOVEL" -> "라이트노벨"
        else -> "작품"
    }

internal fun platformLabel(value: String) = Platform.entries.firstOrNull { it.name == value }?.label ?: "링크"

@Composable
internal fun LibraryGrid(
    entries: List<LibraryEntry>,
    search: String,
    loading: Boolean,
    error: String?,
    padding: PaddingValues,
    onSearch: (String) -> Unit,
    onEntry: (Long) -> Unit,
    onAdd: () -> Unit,
) {
    val visible = remember(entries, search) { entries.filter { it.work.title.contains(search, ignoreCase = true) } }
    val focus = LocalFocusManager.current
    val fontScale = LocalDensity.current.fontScale
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (fontScale > 1.5f) 160.dp else 128.dp),
        modifier = Modifier.fillMaxSize().consumeWindowInsets(padding).testTag("libraryGrid"),
        contentPadding = screenPadding(padding, bottom = 96),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            OutlinedTextField(
                value = search,
                onValueChange = onSearch,
                label = { Text("서재 검색") },
                singleLine = true,
                leadingIcon = { AppIcon(AppSymbol.SEARCH) },
                trailingIcon =
                    if (search.isNotEmpty()) {
                        {
                            IconButton(onClick = { onSearch("") }) { AppIcon(AppSymbol.CLOSE, description = "검색어 지우기") }
                        }
                    } else {
                        null
                    },
                shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().testTag("librarySearch"),
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (search.isEmpty()) "전체" else "검색 결과",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.width(8.dp))
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
                    Text(
                        "${visible.size}",
                        Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        when {
            loading -> {
                item(span = { GridItemSpan(maxLineSpan) }) { LoadingState("서재 불러오는 중") }
            }

            error != null -> {
                item(span = { GridItemSpan(maxLineSpan) }) { ErrorState(error) }
            }

            visible.isEmpty() -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        AppSymbol.LIBRARY,
                        if (search.isEmpty()) "서재를 채워 보세요" else "검색 결과가 없어요",
                        if (search.isEmpty()) "좋아하는 작품을 추가하면 여기에 표지로 모아 볼 수 있어요." else "다른 제목으로 검색해 주세요.",
                    ) {
                        if (search.isEmpty()) {
                            TextButton(onClick = onAdd) { Text("작품 추가") }
                        } else {
                            TextButton(onClick = { onSearch("") }) { Text("검색어 지우기") }
                        }
                    }
                }
            }

            else -> {
                items(visible, key = { it.edition.id }) { entry ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = "작품 정보 보기") { onEntry(entry.edition.id) }
                            .semantics(mergeDescendants = true) {
                                contentDescription =
                                    "${entry.work.title}, ${kindLabel(entry.work.kind)}, ${entry.edition.label.ifBlank { "판본 미지정" }}"
                            }.testTag("book-${entry.edition.id}"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BookCover(null, entry.work.title, Modifier.fillMaxWidth())
                        Text(
                            entry.work.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                        Text(
                            kindLabel(entry.work.kind),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                }
            }
        }
    }
}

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
        remember(history, zone) {
            history.groupBy { Instant.ofEpochMilli(it.openedAt).atZone(zone).toLocalDate() }
        }
    LazyColumn(
        Modifier.fillMaxSize().consumeWindowInsets(padding).testTag("historyList"),
        contentPadding = screenPadding(padding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                "앱에서 열어 본 작품",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        when {
            loading -> {
                item { LoadingState("기록 불러오는 중") }
            }

            error != null -> {
                item { ErrorState(error) }
            }

            history.isEmpty() -> {
                item { EmptyState(AppSymbol.HISTORY, "아직 기록이 없어요", "열람 기록을 모아 볼 수 있는 공간이에요.") }
            }

            else -> {
                grouped.forEach { (date, visits) ->
                    item(key = "date-$date") {
                        Text(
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
                            Modifier
                                .fillMaxWidth()
                                .clickable(onClickLabel = "작품 링크 다시 열기") { onOpen(visit) }
                                .padding(vertical = 6.dp)
                                .testTag("history-${visit.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            BookCover(visit.coverFile, visit.title, Modifier.width(56.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    visit.title,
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
                                    "${visit.source} · $time",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            AppIcon(AppSymbol.NEXT)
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
    LazyColumn(Modifier.fillMaxSize().consumeWindowInsets(padding), contentPadding = screenPadding(padding)) {
        item {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIcon(AppSymbol.LIBRARY, modifier = Modifier.size(48.dp))
                Text("세카리", style = MaterialTheme.typography.headlineSmall)
                Text("나의 만화와 라이트노벨 서재", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            ListItem(
                headlineContent = { Text("설정") },
                supportingContent = { Text("앱 테마") },
                leadingContent = { AppIcon(AppSymbol.SETTINGS) },
                trailingContent = { AppIcon(AppSymbol.NEXT) },
                modifier = Modifier.clickable(onClick = onSettings).testTag("settingsButton"),
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            )
        }
    }
}

@Composable
internal fun SettingsScreen(
    mode: ThemeMode,
    padding: PaddingValues,
    onTheme: (ThemeMode) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().consumeWindowInsets(padding), contentPadding = screenPadding(padding)) {
        item {
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                Text(
                    "테마",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(16.dp).semantics { heading() },
                )
                ThemeMode.entries.forEach { choice ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .selectable(selected = mode == choice, role = Role.RadioButton, onClick = { onTheme(choice) })
                            .padding(horizontal = 16.dp)
                            .testTag("theme-${choice.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        RadioButton(selected = mode == choice, onClick = null)
                        Text(choice.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun screenPadding(
    padding: PaddingValues,
    bottom: Int = 24,
): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        padding.calculateStartPadding(direction) + 16.dp,
        padding.calculateTopPadding() + 12.dp,
        padding.calculateEndPadding(direction) + 16.dp,
        padding.calculateBottomPadding() + bottom.dp,
    )
}

@Composable
private fun LoadingState(label: String) {
    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun ErrorState(message: String) {
    Text(
        message,
        Modifier.fillMaxWidth().padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun EmptyState(
    symbol: AppSymbol,
    title: String,
    description: String,
    action: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(symbol, modifier = Modifier.size(48.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(
            description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        action()
    }
}
