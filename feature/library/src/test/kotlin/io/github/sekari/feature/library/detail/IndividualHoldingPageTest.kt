package io.github.sekari.feature.library.detail

import io.github.sekari.domain.model.HoldingRow
import io.github.sekari.domain.model.HoldingSource
import io.github.sekari.domain.model.LibraryHoldingRange
import io.github.sekari.domain.model.LibraryPlatformHolding
import org.junit.Assert.assertEquals
import org.junit.Test

class IndividualHoldingPageTest {
    private fun row(
        platform: String,
        linkId: Long,
        vararg ranges: LibraryHoldingRange,
    ): HoldingRow {
        val holding = LibraryPlatformHolding(linkId, null, null, ranges.toList())
        return HoldingRow(holding.numberRanges, listOf(HoldingSource(platform, holding)))
    }

    @Test
    fun splitsOnlyTheVisibleNumbersAndPreservesTheRightSourcesAcrossPages() {
        val ridi = row("RIDI", 1, LibraryHoldingRange(11, 2_000L..3_000L))
        val series = row("NAVER_SERIES", 2, LibraryHoldingRange(12, 1L..2L))
        val unnumbered = row("KAKAO_PAGE", 3)
        val rows = listOf(ridi, series, unnumbered)

        val first = rows.individualPage(1_003, 0)
        assertEquals(1L, first.lastPage)
        assertEquals(listOf(ridi.copy(ranges = listOf(2_001L..3_000L))), first.rows)
        val next = rows.individualPage(1_003, 1)
        assertEquals(listOf(ridi.copy(ranges = listOf(2_000L..2_000L)), series, unnumbered), next.rows)
    }

    @Test
    fun reachesBothEndsOfTheLargestRangeAndClampsThePageAfterHoldingsChange() {
        val allNumbers = row("RIDI", 1, LibraryHoldingRange(11, 1L..Long.MAX_VALUE))
        val rows = listOf(allNumbers)
        val first = rows.individualPage(Long.MAX_VALUE, 0)
        assertEquals(listOf((Long.MAX_VALUE - 999)..Long.MAX_VALUE), first.rows.single().ranges)
        val last = rows.individualPage(Long.MAX_VALUE, Long.MAX_VALUE)
        assertEquals(last.lastPage, last.page)
        assertEquals(listOf(1L..807L), last.rows.single().ranges)

        val unnumbered = row("KAKAO_PAGE", 2)
        val reduced = listOf(unnumbered).individualPage(0, last.page)
        assertEquals(0L, reduced.page)
        assertEquals(listOf(unnumbered), reduced.rows)
    }
}
