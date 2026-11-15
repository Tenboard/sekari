package io.github.sekari.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sekari.data.Edition
import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.Work
import io.github.sekari.data.model.Platform
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.component.EmptyState
import io.github.sekari.ui.component.ErrorState
import io.github.sekari.ui.component.LoadingState
import io.github.sekari.ui.component.screenPadding
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme

internal fun kindLabel(kind: String) =
    when (kind) {
        "COMIC" -> "만화"
        "LIGHT_NOVEL" -> "라이트노벨"
        else -> "작품"
    }

internal fun platformLabel(value: String) = Platform.entries.firstOrNull { it.name == value }?.label ?: "링크"

@Composable
internal fun LibraryScreen(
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
        modifier =
            Modifier
                .fillMaxSize()
                .background(
                    MaterialTheme.colorScheme.background,
                ).consumeWindowInsets(padding)
                .testTag("libraryGrid"),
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
    val entries =
        listOf("책장 속 작은 모험", "별을 따라 걷는 밤", "어느 여름의 도서관", "이야기의 다음 장").mapIndexed { index, title ->
            val id = index.toLong() + 1
            LibraryEntry(
                Edition(id = id, workId = id),
                Work(id, title, if (index % 2 == 0) "COMIC" else "LIGHT_NOVEL"),
                emptyList(),
            )
        }
    SekariTheme(isSystemInDarkTheme()) {
        Surface {
            LibraryScreen(entries, "", false, null, PaddingValues(), {}, {}, {})
        }
    }
}
