package io.github.sekari.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.component.EmptyState
import io.github.sekari.ui.component.SearchableTopAppBar
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme
import java.io.File

@Composable
internal fun LibraryScreen(
    shelf: LibraryShelfState,
    search: String,
    padding: PaddingValues,
    savedCoverFile: (String) -> File?,
    onSearch: (String) -> Unit,
    onRefresh: () -> Unit,
    onAdd: () -> Unit,
    onOpenWork: (Long) -> Unit,
) {
    var searching by rememberSaveable { mutableStateOf(search.isNotEmpty()) }
    var menuExpanded by remember { mutableStateOf(false) }
    val closeSearch: () -> Unit = {
        onSearch("")
        searching = false
    }
    BackHandler(
        enabled = searching,
        onBack = closeSearch,
    )
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .consumeWindowInsets(padding),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            SearchableTopAppBar(
                title = "서재",
                query = search,
                searching = searching,
                onQueryChange = onSearch,
                onStartSearch = { searching = true },
                onCloseSearch = closeSearch,
            ) {
                IconButton(
                    onClick = onAdd,
                    modifier = Modifier.testTag("addBook"),
                ) {
                    AppIcon(
                        symbol = AppSymbol.ADD,
                        description = "작품 추가",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        AppIcon(
                            symbol = AppSymbol.MORE_VERTICAL,
                            description = "서재 더보기",
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(text = "정렬 (준비 중)") },
                            onClick = {},
                            enabled = false,
                        )
                    }
                }
            }
        },
    ) { contentPadding ->
        PullToRefreshBox(
            isRefreshing = shelf is LibraryShelfState.Loading && shelf.items != null,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .consumeWindowInsets(contentPadding),
            enabled = shelf !is LibraryShelfState.Loading,
        ) {
            LibraryGrid(
                shelf = shelf,
                search = search,
                savedCoverFile = savedCoverFile,
                onSearch = onSearch,
                onRefresh = onRefresh,
                onAdd = onAdd,
                onOpenWork = onOpenWork,
            )
        }
    }
}

@Composable
private fun LibraryGrid(
    shelf: LibraryShelfState,
    search: String,
    savedCoverFile: (String) -> File?,
    onSearch: (String) -> Unit,
    onRefresh: () -> Unit,
    onAdd: () -> Unit,
    onOpenWork: (Long) -> Unit,
) {
    val items = shelf.items
    val visible = remember(
        key1 = items,
        key2 = search,
    ) { items.orEmpty().filter { it.title.contains(search, ignoreCase = true) } }
    val titleLines = if (LocalDensity.current.fontScale >= 1.5f) 3 else 2
    val shimmer = if (shelf is LibraryShelfState.Loading && items == null) rememberShelfShimmer() else null
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier
            .fillMaxSize()
            .background(color = MaterialTheme.colorScheme.background)
            .testTag("libraryGrid"),
        contentPadding = PaddingValues(start = 8.dp, top = 12.dp, end = 8.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (shimmer != null || items != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (search.isEmpty()) "전체 작품" else "검색 결과",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (shimmer != null) {
                        ShelfSkeletonBlock(
                            progress = shimmer,
                            modifier = Modifier
                                .size(width = 36.dp, height = 18.dp)
                                .progressSemantics()
                                .semantics { contentDescription = "서재 불러오는 중" },
                        )
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = CircleShape,
                        ) {
                            Text(
                                text = "${visible.size}작품",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        }
        if (shelf is LibraryShelfState.Failed) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.error,
                ) {
                    EmptyState(
                        symbol = AppSymbol.LIBRARY,
                        title = if (items == null) "서재를 불러오지 못했어요" else "서재를 새로고침하지 못했어요",
                        description = if (items == null) "목록 맨 위에서 아래로 당겨 다시 불러오세요." else "이전에 불러온 목록입니다.\n맨 위에서 아래로 당겨 주세요.",
                    ) {
                        TextButton(onClick = onRefresh) { Text(text = "다시 불러오기") }
                    }
                }
            }
            if (visible.isEmpty()) return@LazyVerticalGrid
        }

        when {
            shimmer != null -> {
                items(count = 6) { index ->
                    ShelfSkeletonBook(
                        progress = shimmer,
                        index = index,
                    )
                }
            }

            visible.isEmpty() -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        EmptyState(
                            symbol = if (search.isEmpty()) AppSymbol.LIBRARY else AppSymbol.SEARCH,
                            title = if (search.isEmpty()) "서재를 채워 보세요" else "검색 결과가 없어요",
                            description = if (search.isEmpty()) "좋아하는 작품을 추가하면 여기에 표지가 모여요." else "제목의 일부나 다른 제목으로 검색해 보세요.",
                        ) {
                            if (search.isEmpty()) {
                                TextButton(onClick = onAdd) { Text(text = "작품 추가") }
                            } else {
                                TextButton(onClick = { onSearch("") }) { Text(text = "검색어 지우기") }
                            }
                        }
                    }
                }
            }

            else -> {
                items(
                    items = visible,
                    key = LibraryCardSummary::workId,
                ) { card ->
                    val kind = kindLabel(card.kind)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClickLabel = "작품 정보 열기") { onOpenWork(card.workId) }
                            .semantics {
                                contentDescription = "${card.title}, $kind"
                            }.testTag("book-${card.workId}"),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        BookCover(
                            file = card.coverFileName?.let(savedCoverFile),
                            title = card.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                        )
                        Text(
                            text = card.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = titleLines,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clearAndSetSemantics {},
                        )

                        Text(
                            text = kind,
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

@Preview(name = "서재 · 라이트", showBackground = true, widthDp = 360, heightDp = 800)
@Preview(name = "서재 · 큰 글꼴", showBackground = true, widthDp = 360, heightDp = 800, fontScale = 2f)
@Preview(
    name = "서재 · 다크",
    showBackground = true,
    widthDp = 360,
    heightDp = 800,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Preview(name = "서재 · 태블릿", showBackground = true, widthDp = 840, heightDp = 900)
@Composable
private fun LibraryScreenPreview() {
    val items =
        listOf("책장 속 작은 모험", "별을 따라 걷는 밤", "어느 여름의 도서관", "이야기의 다음 장").mapIndexed { index, title ->
            val id = index.toLong() + 1
            LibraryCardSummary(
                workId = id,
                title = title,
                kind = if (index % 2 == 0) "COMIC" else "LIGHT_NOVEL",
            )
        }
    SekariTheme(darkTheme = isSystemInDarkTheme()) {
        Surface {
            LibraryScreen(
                shelf = LibraryShelfState.Ready(items),
                search = "",
                padding = PaddingValues(),
                savedCoverFile = { null },
                onSearch = {},
                onRefresh = {},
                onAdd = {},
                onOpenWork = {},
            )
        }
    }
}
