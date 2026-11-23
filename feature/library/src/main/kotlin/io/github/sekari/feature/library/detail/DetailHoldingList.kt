package io.github.sekari.feature.library.detail

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sekari.domain.model.HoldingGrouping
import io.github.sekari.domain.model.HoldingRow

private const val NUMBERS_PER_PAGE = 1_000L
internal val DetailSectionSpacing = 16.dp

internal fun LazyListScope.holdingItems(
    editionId: Long,
    grouping: HoldingGrouping,
    rows: List<HoldingRow>,
    ownedCount: Long,
    page: Long,
    rowSpacing: Dp,
    onPageChange: (Long) -> Unit,
    itemContent: @Composable (HoldingRow) -> Unit,
) {
    @Composable
    fun RowContent(
        row: HoldingRow,
        first: Boolean,
    ) {
        Spacer(modifier = Modifier.height(if (first) DetailSectionSpacing else rowSpacing))
        itemContent(row)
    }

    val prefix = "holdings-$editionId-$grouping"
    if (grouping != HoldingGrouping.INDIVIDUAL) {
        itemsIndexed(
            items = rows,
            key = { _, row ->
                when {
                    row.ranges.isEmpty() -> "$prefix-unnumbered-${row.sources.first().platform}"
                    grouping == HoldingGrouping.PLATFORM -> "$prefix-${row.sources.first().platform}"
                    else -> "$prefix-${row.ranges.single().last}"
                }
            },
        ) { index, row ->
            RowContent(
                row = row,
                first = index == 0,
            )
        }
        return
    }

    val window = rows.individualPage(ownedCount, page)
    if (window.lastPage > 0) {
        item(key = "$prefix-navigation-top") {
            Spacer(modifier = Modifier.height(DetailSectionSpacing))
            HoldingPageNavigation(
                window = window,
                onPageChange = onPageChange,
            )
        }
    }
    for ((rangeIndex, row) in window.rows.withIndex()) {
        val range = row.ranges.singleOrNull()
        if (range == null) {
            item(key = "$prefix-unnumbered-${row.sources.first().platform}") {
                RowContent(
                    row = row,
                    first = rangeIndex == 0,
                )
            }
        } else {
            items(
                count = (range.last - range.first + 1).toInt(),
                key = { offset -> "$prefix-${range.last - offset}" },
            ) { offset ->
                val number = range.last - offset
                RowContent(
                    row = row.copy(ranges = listOf(number..number)),
                    first = rangeIndex == 0 && offset == 0,
                )
            }
        }
    }
    if (window.lastPage > 0) {
        item(key = "$prefix-navigation-bottom") {
            Spacer(modifier = Modifier.height(DetailSectionSpacing))
            HoldingPageNavigation(
                window = window,
                onPageChange = onPageChange,
            )
        }
    }
}

internal data class IndividualHoldingPage(
    val page: Long,
    val lastPage: Long,
    val rows: List<HoldingRow>,
)

/** Takes a window of owned numbers from descending range rows, keeping the ranges compact. */
internal fun List<HoldingRow>.individualPage(
    ownedCount: Long,
    requestedPage: Long,
): IndividualHoldingPage {
    val lastPage = (ownedCount - 1).coerceAtLeast(0) / NUMBERS_PER_PAGE
    val page = requestedPage.coerceIn(0, lastPage)
    var skip = page * NUMBERS_PER_PAGE
    var remaining = NUMBERS_PER_PAGE
    val slices = mutableListOf<HoldingRow>()
    for (row in this) {
        val range = row.ranges.singleOrNull()
        if (range == null) {
            if (page == lastPage) slices.add(row)
            continue
        }
        val length = range.last - range.first + 1
        if (skip >= length) {
            skip -= length
            continue
        }
        val top = range.last - skip
        val take = minOf(length - skip, remaining)
        slices.add(row.copy(ranges = listOf((top - take + 1)..top)))
        skip = 0
        remaining -= take
        if (remaining == 0L && page < lastPage) break
    }
    return IndividualHoldingPage(page, lastPage, slices)
}

@Composable
private fun HoldingPageNavigation(
    window: IndividualHoldingPage,
    onPageChange: (Long) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = { onPageChange(window.page - 1) },
            enabled = window.page > 0,
        ) { Text(text = "이전") }
        Text(
            text = "${window.page + 1} / ${window.lastPage + 1}쪽",
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
        )
        TextButton(
            onClick = { onPageChange(window.page + 1) },
            enabled = window.page < window.lastPage,
        ) { Text(text = "다음") }
    }
}
