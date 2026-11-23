package io.github.sekari.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HoldingRowsBoundaryTest {
    private val edition = LibraryUnitHoldings(1, LibraryHoldingUnit.EPISODE, emptyMap())

    @Test
    fun emptyEditionHasNoRowsInAnyGrouping() {
        for (mode in HoldingGrouping.entries) {
            assertFalse(edition.holdingRows(mode).any())
        }
    }

    @Test
    fun linksWithoutNumbersStayBelowNumberedRowsEvenOnTheSamePlatform() {
        val ridiShare = "https://link.ridi.com/unassigned"
        val ridiPage = "https://ridibooks.com/books/22"
        val seriesPage = "https://series.naver.com/comic/detail.series?productNo=33"
        val numbered = LibraryPlatformHolding(1, null, null, listOf(LibraryHoldingRange(11, 2L..2L)))
        val ridiLink = LibraryPlatformHolding(2, ridiShare, ridiPage, emptyList())
        val seriesLink = LibraryPlatformHolding(3, seriesPage, null, emptyList())
        val detail = edition.copy(
            holdingsByPlatform = mapOf(
                "RIDI" to listOf(numbered, ridiLink),
                "NAVER_SERIES" to listOf(seriesLink),
            ),
        )

        for (mode in listOf(HoldingGrouping.RANGE, HoldingGrouping.INDIVIDUAL)) {
            val rows = detail.holdingRows(mode).toList()
            assertEquals(listOf(listOf(2L..2L), emptyList(), emptyList()), rows.map { it.ranges })
            assertEquals(listOf(HoldingSource("RIDI", numbered)), rows.first().sources)
            assertEquals(
                setOf(
                    listOf(HoldingSource("RIDI", ridiLink)),
                    listOf(HoldingSource("NAVER_SERIES", seriesLink)),
                ),
                rows.drop(1).map { it.sources }.toSet(),
            )
        }
    }

    @Test
    fun overlappingAndAdjacentRangesWithTheSameSourceMergeButSkipUnownedNumbers() {
        val ranges = listOf(
            LibraryHoldingRange(11, 9L..9L),
            LibraryHoldingRange(12, 2L..4L),
            LibraryHoldingRange(13, 1L..2L),
            LibraryHoldingRange(14, 5L..6L),
            LibraryHoldingRange(15, 2L..4L),
        )
        val detail = edition.copy(holdingsByPlatform = mapOf("RIDI" to listOf(LibraryPlatformHolding(1, null, null, ranges))))

        val groups = detail.holdingRows(HoldingGrouping.RANGE).toList()
        assertEquals(listOf(9L..9L, 1L..6L), groups.map { it.ranges.single() })
        assertEquals(
            listOf(1L, 1L),
            groups.map {
                it.sources
                    .single()
                    .holding.linkId
            },
        )
        assertEquals(
            listOf(9L, 6L, 5L, 4L, 3L, 2L, 1L),
            detail.holdingRows(HoldingGrouping.INDIVIDUAL).map { it.ranges.single().first }.toList(),
        )
    }

    @Test
    fun largestNumberCanBeASegmentOnItsOwnAndIndividualRowsStartAtTheTop() {
        val last = Long.MAX_VALUE
        val detail = edition.copy(
            holdingsByPlatform = mapOf(
                "RIDI" to listOf(LibraryPlatformHolding(1, null, null, listOf(LibraryHoldingRange(11, 1L..last)))),
                "NAVER_SERIES" to listOf(LibraryPlatformHolding(2, null, null, listOf(LibraryHoldingRange(12, last..last)))),
            ),
        )

        val groups = detail.holdingRows(HoldingGrouping.RANGE).toList()
        assertEquals(listOf(last..last, 1L..(last - 1)), groups.map { it.ranges.single() })
        assertEquals(
            setOf(1L, 2L),
            groups
                .first()
                .sources
                .map { it.holding.linkId }
                .toSet(),
        )
        assertEquals(
            1L,
            groups
                .last()
                .sources
                .single()
                .holding.linkId,
        )

        val firstThree = detail.holdingRows(HoldingGrouping.INDIVIDUAL).take(3).toList()
        assertEquals(
            listOf(last..last, (last - 1)..(last - 1), (last - 2)..(last - 2)),
            firstThree.map { it.ranges.single() },
        )
    }
}
