package io.github.sekari.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class HoldingRowsTest {
    private val ridi = HoldingSource(
        "RIDI",
        LibraryPlatformHolding(1, "https://link.ridi.com/first", "https://ridibooks.com/books/1", listOf(12L..15L, 1L..10L)),
    )
    private val series = HoldingSource(
        "NAVER_SERIES",
        LibraryPlatformHolding(2, "https://naver.me/series", "https://series.naver.com/comic/detail.series?productNo=2", listOf(11L..11L)),
    )
    private val volumes = LibraryUnitHoldings(
        id = 10,
        unit = LibraryHoldingUnit.VOLUME,
        holdingsByPlatform = mapOf(
            ridi.platform to listOf(ridi.holding),
            series.platform to listOf(series.holding),
        ),
    )

    @Test
    fun platformRowsShowEachPlatformsRangesInAscendingOrder() {
        val rows = volumes.holdingRows(HoldingGrouping.PLATFORM).toList()

        assertEquals(listOf(listOf(1L..10L, 12L..15L), listOf(11L..11L)), rows.map { it.ranges })
        assertEquals(listOf(listOf(ridi), listOf(series)), rows.map { it.sources })
    }

    @Test
    fun rangeRowsInterleavePlatformsFromHighestToLowest() {
        val rows = volumes.holdingRows(HoldingGrouping.RANGE).toList()

        assertEquals(listOf(12L..15L, 11L..11L, 1L..10L), rows.map { it.ranges.single() })
        assertEquals(listOf(ridi, series, ridi), rows.map { it.sources.single() })
    }

    @Test
    fun individualRowsShowEveryOwnedNumberOnceInDescendingOrder() {
        val rows = volumes.holdingRows(HoldingGrouping.INDIVIDUAL).toList()
        val numbers = 15L downTo 1L

        assertEquals(numbers.map { it..it }, rows.map { it.ranges.single() })
        assertEquals(numbers.map { if (it == 11L) series else ridi }, rows.map { it.sources.single() })
    }

    @Test
    fun overlappingRowsKeepExactlyTheLinksCoveringEachNumber() {
        val ridiEpisodes = ridi.copy(holding = ridi.holding.copy(ranges = listOf(1L..5L)))
        val seriesEpisodes = series.copy(holding = series.holding.copy(ranges = listOf(2L..6L)))
        val otherRidi = HoldingSource("RIDI", LibraryPlatformHolding(3, "https://ridibooks.com/books/3", null, listOf(4L..7L)))
        val episodes = volumes.copy(
            id = 20,
            unit = LibraryHoldingUnit.EPISODE,
            holdingsByPlatform = mapOf(
                ridi.platform to listOf(ridiEpisodes.holding, otherRidi.holding),
                series.platform to listOf(seriesEpisodes.holding),
            ),
        )
        val expected = listOf(
            7L..7L to listOf(otherRidi),
            6L..6L to listOf(seriesEpisodes, otherRidi),
            4L..5L to listOf(ridiEpisodes, seriesEpisodes, otherRidi),
            2L..3L to listOf(ridiEpisodes, seriesEpisodes),
            1L..1L to listOf(ridiEpisodes),
        )
        val ridiPlatformRow = episodes.holdingRows(HoldingGrouping.PLATFORM).single { it.sources.first().platform == ridi.platform }
        assertEquals(listOf(ridiEpisodes, otherRidi), ridiPlatformRow.sources)
        val ranges = episodes.holdingRows(HoldingGrouping.RANGE)
        val numbers = episodes.holdingRows(HoldingGrouping.INDIVIDUAL)

        assertEquals(expected, ranges.map { row -> row.ranges.single() to row.sources.sortedBy { it.holding.linkId } }.toList())
        assertEquals(
            expected.flatMap { (range, sources) -> (range.last downTo range.first).map { it..it to sources } },
            numbers.map { row -> row.ranges.single() to row.sources.sortedBy { it.holding.linkId } }.toList(),
        )
    }

    @Test
    fun theSameNumberInTwoEditionsUsesOnlyTheSelectedEditionsSource() {
        val seriesEpisode = series.copy(holding = series.holding.copy(ranges = listOf(1L..1L)))
        val episodes = volumes.copy(
            id = 20,
            unit = LibraryHoldingUnit.EPISODE,
            holdingsByPlatform = mapOf(series.platform to listOf(seriesEpisode.holding)),
        )
        val work = LibraryWorkDetail(LibraryCardSummary(1, "작품", "COMIC"), null, listOf(volumes, episodes))

        for (mode in HoldingGrouping.entries) {
            val sources = work.unitHoldings.map { edition ->
                edition.holdingRows(mode).single { row -> row.ranges.any { 1L in it } }.sources
            }
            assertEquals(listOf(listOf(ridi), listOf(seriesEpisode)), sources)
        }
    }
}
