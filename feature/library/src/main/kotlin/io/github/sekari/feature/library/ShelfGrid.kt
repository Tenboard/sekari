package io.github.sekari.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.sekari.domain.model.LibraryCardSummary

private val CoverMinimum = 100.dp
private val ShelfMargin = 8.dp
private val ColumnGap = 4.dp
private val RowGap = 16.dp
private val TopPadding = 12.dp
private val ShelfCells = GridCells.Adaptive(minSize = CoverMinimum)

@Composable
internal fun ShelfGrid(
    works: List<LibraryCardSummary>?,
    shimmer: State<Float>?,
    heading: (@Composable () -> Unit)?,
    message: (@Composable () -> Unit)?,
    book: @Composable (LibraryCardSummary) -> Unit,
) {
    val scroll = rememberSaveable(saver = ShelfScrollState.Saver) { ShelfScrollState() }

    SideEffect {
        scroll.updateLayout(
            works = works,
            hasHeading = heading != null,
            hasMessage = message != null,
        )
    }

    LazyVerticalGrid(
        columns = ShelfCells,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("libraryGrid"),
        state = scroll.grid,
        contentPadding = PaddingValues(start = ShelfMargin, top = TopPadding, end = ShelfMargin, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(ColumnGap),
        verticalArrangement = Arrangement.spacedBy(RowGap),
    ) {
        if (heading != null) {
            item(key = SHELF_HEADING_KEY, span = { GridItemSpan(maxLineSpan) }) { heading() }
        }
        if (message != null) {
            item(key = SHELF_MESSAGE_KEY, span = { GridItemSpan(maxLineSpan) }) {
                message()
            }
        }
        if (shimmer != null) {
            items(count = 6, key = { "loading-$it" }) { index ->
                ShelfSkeletonBook(
                    progress = shimmer,
                    index = index,
                )
            }
        } else {
            items(items = works.orEmpty(), key = LibraryCardSummary::workId) { card -> book(card) }
        }
    }
}
