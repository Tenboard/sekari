package io.github.sekari.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sekari.data.model.Platform
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryEditionUnit
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.component.EmptyState
import io.github.sekari.ui.component.ErrorState
import io.github.sekari.ui.component.LoadingState
import io.github.sekari.ui.component.SearchableTopAppBar
import io.github.sekari.ui.component.screenPadding
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme
import java.io.File

internal fun kindLabel(kind: String) =
    when (kind) {
        "COMIC" -> "만화"
        "LIGHT_NOVEL" -> "라이트노벨"
        else -> "작품"
    }

internal fun platformLabel(value: String) = Platform.entries.firstOrNull { it.name == value }?.label ?: "링크"

private val LibraryCardSummary.key: String
    get() = editionId?.let { "edition-$it" } ?: "book-$workId"

@Composable
internal fun LibraryScreen(
    items: List<LibraryCardSummary>,
    search: String,
    loading: Boolean,
    error: String?,
    padding: PaddingValues,
    savedCoverFile: (String) -> File?,
    onSearch: (String) -> Unit,
    onAdd: () -> Unit,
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
        LibraryGrid(
            libraryItems = items,
            search = search,
            loading = loading,
            error = error,
            padding = contentPadding,
            savedCoverFile = savedCoverFile,
            onSearch = onSearch,
            onAdd = onAdd,
        )
    }
}

@Composable
private fun LibraryGrid(
    libraryItems: List<LibraryCardSummary>,
    search: String,
    loading: Boolean,
    error: String?,
    padding: PaddingValues,
    savedCoverFile: (String) -> File?,
    onSearch: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val visible = remember(
        key1 = libraryItems,
        key2 = search,
    ) { libraryItems.filter { it.title.contains(search, ignoreCase = true) } }
    val fontScale = LocalDensity.current.fontScale
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (fontScale > 1.5f) 160.dp else 128.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(color = MaterialTheme.colorScheme.background)
            .consumeWindowInsets(padding)
            .testTag("libraryGrid"),
        contentPadding = screenPadding(
            padding = padding,
            horizontal = 8,
        ),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (search.isEmpty()) "전체" else "검색 결과",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = "${visible.size}",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        when {
            loading -> {
                item(span = { GridItemSpan(maxLineSpan) }) { LoadingState(label = "서재 불러오는 중") }
            }

            error != null -> {
                item(span = { GridItemSpan(maxLineSpan) }) { ErrorState(message = error) }
            }

            visible.isEmpty() -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        symbol = AppSymbol.LIBRARY,
                        title = if (search.isEmpty()) "서재를 채워 보세요" else "검색 결과가 없어요",
                        description = if (search.isEmpty()) "좋아하는 작품을 추가하면 여기에 표지로 모아 볼 수 있어요." else "다른 제목으로 검색해 주세요.",
                    ) {
                        if (search.isEmpty()) {
                            TextButton(onClick = onAdd) { Text(text = "작품 추가") }
                        } else {
                            TextButton(onClick = { onSearch("") }) { Text(text = "검색어 지우기") }
                        }
                    }
                }
            }

            else -> {
                items(
                    items = visible,
                    key = LibraryCardSummary::key,
                ) { card ->
                    val kind = kindLabel(card.kind)
                    val unitLabel = when (card.editionUnit) {
                        LibraryEditionUnit.VOLUME -> "단행본"
                        LibraryEditionUnit.EPISODE -> "연재"
                        null -> null
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {
                                val editionDescription = unitLabel ?: card.editionId?.let {
                                    card.editionLabel.orEmpty().ifBlank { "판본 미지정" }
                                }
                                contentDescription = listOfNotNull(card.title, kind, editionDescription).joinToString(", ")
                            }.testTag(card.key),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BookCover(
                            file = card.coverFileName?.let(savedCoverFile),
                            title = card.title,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = card.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clearAndSetSemantics {},
                        )

                        Row {
                            Text(
                                text = kind,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clearAndSetSemantics {},
                            )

                            if (unitLabel != null) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "·",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.clearAndSetSemantics {},
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = unitLabel,
                                    maxLines = 1,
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
            val unit = LibraryEditionUnit.entries.getOrNull(index)
            LibraryCardSummary(
                workId = id,
                title = title,
                kind = if (index % 2 == 0) "COMIC" else "LIGHT_NOVEL",
                editionId = if (unit != null) id else null,
                editionUnit = unit,
            )
        }
    SekariTheme(darkTheme = isSystemInDarkTheme()) {
        Surface {
            LibraryScreen(
                items = items,
                search = "",
                loading = false,
                error = null,
                padding = PaddingValues(),
                savedCoverFile = { null },
                onSearch = {
                },
                onAdd = {},
            )
        }
    }
}
