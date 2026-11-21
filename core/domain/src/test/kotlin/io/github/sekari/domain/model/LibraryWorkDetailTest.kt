package io.github.sekari.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryWorkDetailTest {
    private val edition = LibraryEditionDetail(
        id = 1,
        unit = LibraryEditionUnit.VOLUME,
        label = "",
        holdingsByPlatform = emptyMap(),
    )

    private fun holding(vararg ranges: LongRange) = LibraryPlatformHolding(1, null, null, ranges.toList())

    @Test
    fun countsOnlyOwnedNumbersAcrossAllPlatformsAndLinks() {
        val holdings = mapOf(
            "RIDI" to listOf(holding(12L..12L, 1L..6L), holding(5L..8L)),
            "NAVER_SERIES" to listOf(holding(1L..3L, 8L..9L)),
        )

        assertEquals(10L, edition.copy(holdingsByPlatform = holdings).ownedCount)
    }

    @Test
    fun noRecordedRangesContributeNothing() {
        assertEquals(0L, edition.ownedCount)
        assertEquals(0L, edition.copy(holdingsByPlatform = mapOf("RIDI" to listOf(holding()))).ownedCount)
    }

    @Test
    fun countsThroughTheLargestSupportedNumber() {
        val holdings = mapOf("RIDI" to listOf(holding(Long.MAX_VALUE..Long.MAX_VALUE, 1L..Long.MAX_VALUE)))

        assertEquals(Long.MAX_VALUE, edition.copy(holdingsByPlatform = holdings).ownedCount)
    }
}
