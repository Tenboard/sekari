package io.github.sekari.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryWorkDetailTest {
    private val edition = LibraryUnitHoldings(
        id = 1,
        unit = LibraryHoldingUnit.VOLUME,
        holdingsByPlatform = emptyMap(),
    )

    private fun holding(
        linkId: Long,
        vararg ranges: LibraryHoldingRange,
    ) = LibraryPlatformHolding(linkId, null, null, ranges.toList())

    @Test
    fun nextNumberUsesHighestEndAcrossAllLinksAndPreservesGapsOnTargetPlatform() {
        val episodes = edition.copy(
            unit = LibraryHoldingUnit.EPISODE,
            holdingsByPlatform = mapOf(
                "RIDI" to listOf(
                    holding(1, LibraryHoldingRange(11, 40L..42L), LibraryHoldingRange(12, 1L..3L)),
                    holding(2, LibraryHoldingRange(13, 4L..10L)),
                ),
                "NAVER_SERIES" to listOf(holding(3, LibraryHoldingRange(14, 1L..28L)), holding(4)),
            ),
        )

        val next = requireNotNull(episodes.nextHolding())
        assertEquals(NextHolding(43, "RIDI"), next)
        assertEquals(listOf(1L..28L, 43L..43L), episodes.rangesAfterAdding("NAVER_SERIES", next.number))
        assertEquals(listOf(1L..10L, 40L..43L), episodes.rangesAfterAdding("RIDI", next.number))
    }

    @Test
    fun firstNumberIsOneButUnknownUnitsAndOverflowHaveNoNextNumber() {
        val volume = edition.copy(holdingsByPlatform = mapOf("RIDI" to listOf(holding(1))))
        assertEquals(NextHolding(1, null), volume.nextHolding())
        assertEquals(null, volume.copy(unit = null).nextHolding())
        val full = holding(1, LibraryHoldingRange(1, 1L..Long.MAX_VALUE))
        assertEquals(null, volume.copy(holdingsByPlatform = mapOf("RIDI" to listOf(full))).nextHolding())
    }

    @Test
    fun countsOnlyOwnedNumbersAcrossAllPlatformsAndLinks() {
        val holdings = mapOf(
            "RIDI" to listOf(
                holding(1, LibraryHoldingRange(11, 12L..12L), LibraryHoldingRange(12, 1L..6L)),
                holding(2, LibraryHoldingRange(13, 5L..8L)),
            ),
            "NAVER_SERIES" to listOf(holding(3, LibraryHoldingRange(14, 1L..3L), LibraryHoldingRange(15, 8L..9L))),
        )

        assertEquals(10L, edition.copy(holdingsByPlatform = holdings).ownedCount)
    }

    @Test
    fun ownershipSummaryJoinsOverlapsAndNeighboursButKeepsGapsUpToTheLargestNumber() {
        val last = Long.MAX_VALUE
        val ranges = listOf(last..last, 9L..9L, 3L..5L, 1L..3L, 6L..6L, 3L..5L, (last - 1)..(last - 1))

        val summary = ranges.summarizeOwnedRanges()

        assertEquals(listOf(1L..6L, 9L..9L, (last - 1)..last), summary.ranges)
        assertEquals(9L, summary.count)
    }

    @Test
    fun noRecordedRangesContributeNothing() {
        assertEquals(0L, edition.ownedCount)
        assertEquals(0L, edition.copy(holdingsByPlatform = mapOf("RIDI" to listOf(holding(1)))).ownedCount)
    }

    @Test
    fun countsThroughTheLargestSupportedNumber() {
        val last = Long.MAX_VALUE
        val holdings = mapOf(
            "RIDI" to listOf(holding(1, LibraryHoldingRange(11, last..last), LibraryHoldingRange(12, 1L..last))),
        )

        assertEquals(Long.MAX_VALUE, edition.copy(holdingsByPlatform = holdings).ownedCount)
    }

    @Test
    fun editableRangesKeepOriginalsForEachContinuousRunExceptTheLatestAddition() {
        val first = LibraryHoldingRange(42, 1L..3L)
        val second = LibraryHoldingRange(19, 4L..8L)
        val third = LibraryHoldingRange(65, 9L..10L)
        val last = LibraryHoldingRange(17, Long.MAX_VALUE..Long.MAX_VALUE)
        val link = holding(1, last, second, third, first)
        val separate = EditableHoldingRange(last.numbers, listOf(last))

        assertEquals(
            listOf(EditableHoldingRange(1L..8L, listOf(first, second)), EditableHoldingRange(third.numbers, listOf(third)), separate),
            link.editableRanges(third.rangeId),
        )
        assertEquals(
            listOf(EditableHoldingRange(1L..10L, listOf(first, second, third)), separate),
            link.editableRanges(null),
        )
    }
}
