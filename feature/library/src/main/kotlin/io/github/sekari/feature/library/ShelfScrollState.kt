package io.github.sekari.feature.library

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.saveable.listSaver
import io.github.sekari.domain.model.LibraryCardSummary

internal const val SHELF_HEADING_KEY = "heading"
internal const val SHELF_MESSAGE_KEY = "message"

private data class ShelfScrollAnchor(
    val key: Any,
    val offset: Int,
    val workIndex: Int? = null,
)

internal class ShelfScrollState private constructor(
    private var pending: ShelfScrollAnchor?,
) {
    constructor() : this(null)

    val grid = LazyGridState()
    private var firstWorkGridIndex = 0

    fun updateLayout(
        works: List<LibraryCardSummary>?,
        hasHeading: Boolean,
        hasMessage: Boolean,
    ) {
        val headingCount = if (hasHeading) 1 else 0
        firstWorkGridIndex = headingCount + if (hasMessage) 1 else 0
        val anchor = pending ?: return
        val index = when (anchor.key) {
            SHELF_HEADING_KEY -> {
                0.takeIf { hasHeading }
            }

            SHELF_MESSAGE_KEY -> {
                headingCount.takeIf { hasMessage }
            }

            else -> {
                // The first load can still be showing placeholders or a retry action.
                if (works == null) return
                val indexById = works.indexOfFirst { it.workId == anchor.key }
                when {
                    indexById >= 0 -> firstWorkGridIndex + indexById
                    anchor.workIndex != null && works.isNotEmpty() -> firstWorkGridIndex + anchor.workIndex.coerceIn(works.indices)
                    else -> null
                }
            }
        }
        pending = null
        if (index != null) grid.requestScrollToItem(index, anchor.offset)
    }

    private fun currentAnchor(): ShelfScrollAnchor? {
        pending?.let { return it }
        val index = grid.firstVisibleItemIndex
        val offset = grid.firstVisibleItemScrollOffset
        if (index == 0 && offset == 0) return null
        val key = grid.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index == index }
            ?.key ?: return null
        return when (key) {
            is Long -> ShelfScrollAnchor(key, offset, workIndex = index - firstWorkGridIndex)
            SHELF_HEADING_KEY, SHELF_MESSAGE_KEY -> ShelfScrollAnchor(key, offset)
            else -> null
        }
    }

    companion object {
        val Saver = listSaver<ShelfScrollState, Any>(
            save = { scroll -> scroll.currentAnchor()?.let { listOfNotNull(it.key, it.offset, it.workIndex) }.orEmpty() },
            restore = { saved ->
                val anchor = ShelfScrollAnchor(
                    key = saved[0],
                    offset = saved[1] as Int,
                    workIndex = saved.getOrNull(2) as Int?,
                )
                ShelfScrollState(anchor)
            },
        )
    }
}
