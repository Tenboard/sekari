package io.github.sekari.domain.model

import io.github.sekari.data.model.Platform
import io.github.sekari.settings.PlatformPrioritySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformLinkOptionTest {
    private val ridiUrl = "https://ridibooks.com/books/1?keep=a%2Fb+Z#Part"
    private val seriesUrl = "https://series.naver.com/comic/detail.series?productNo=2"
    private val kakaoUrl = "https://page.kakao.com/content/3"
    private val priority = PlatformPrioritySettings(true, listOf(Platform.KAKAO_PAGE, Platform.NAVER_SERIES, Platform.RIDI))

    @Test
    fun disabledKeepsTheOriginalOrderAndUrlsWhileRemovingOnlyDuplicatesAndMissingLinks() {
        val row = row(
            source(1, "RIDI", ridiUrl),
            source(2, "NAVER_SERIES", seriesUrl),
            source(3, "RIDI", ridiUrl),
            source(4, "KAKAO_PAGE", " "),
            source(5, "UNKNOWN", "https://example.com/original"),
        )
        assertEquals(
            listOf(
                PlatformLinkOption(1, "RIDI", ridiUrl),
                PlatformLinkOption(2, "NAVER_SERIES", seriesUrl),
                PlatformLinkOption(5, "UNKNOWN", "https://example.com/original"),
            ),
            row.platformLinkOptions(priority.copy(enabled = false)),
        )
    }

    @Test
    fun enabledFollowsTheSavedOrderInsteadOfTheLinkOrder() {
        val row = row(source(1, "RIDI", ridiUrl), source(2, "NAVER_SERIES", seriesUrl), source(3, "KAKAO_PAGE", kakaoUrl))
        for (first in PlatformPrioritySettings.DEFAULT_ORDER) {
            val order = listOf(first) + PlatformPrioritySettings.DEFAULT_ORDER.filter { it != first }
            assertEquals(listOf(first.name), row.platformLinkOptions(PlatformPrioritySettings(true, order)).map { it.platform })
        }
    }

    @Test
    fun skipsHigherPriorityPlatformsWithoutAnOriginalLink() {
        val row = row(source(1, "KAKAO_PAGE", null), source(2, "RIDI", ridiUrl), source(3, "NAVER_SERIES", seriesUrl))
        assertEquals(listOf(PlatformLinkOption(3, "NAVER_SERIES", seriesUrl)), row.platformLinkOptions(priority))
    }

    @Test
    fun differentLinksOnThePreferredPlatformRemainChoicesInTheirOriginalOrder() {
        val row = row(
            source(1, "RIDI", ridiUrl),
            source(2, "NAVER_SERIES", seriesUrl),
            source(3, "NAVER_SERIES", "$seriesUrl&other=1"),
            source(4, "NAVER_SERIES", seriesUrl),
        )
        assertEquals(
            listOf(PlatformLinkOption(2, "NAVER_SERIES", seriesUrl), PlatformLinkOption(3, "NAVER_SERIES", "$seriesUrl&other=1")),
            row.platformLinkOptions(priority),
        )
    }

    @Test
    fun unknownPlatformsKeepTheExistingChoicesAndFinalUrlsAloneAreNotShortcuts() {
        val unknown = row(source(1, "LEGACY", "https://example.com/1"), source(2, "UNKNOWN", "https://example.com/2"))
        assertEquals(unknown.platformLinkOptions(priority.copy(enabled = false)), unknown.platformLinkOptions(priority))
        val resolvedOnly = HoldingSource("KAKAO_PAGE", LibraryPlatformHolding(3, null, kakaoUrl, emptyList()))
        assertTrue(row(resolvedOnly).platformLinkOptions(priority).isEmpty())
    }

    @Test
    fun usesOnlyLinksThatOwnTheSelectedRangeInTheSelectedUnitForEveryGrouping() {
        val ridi = source(1, "RIDI", ridiUrl, 1L..5L)
        val series = source(2, "NAVER_SERIES", seriesUrl, 4L..10L)
        val volume = LibraryUnitHoldings(
            1,
            LibraryHoldingUnit.VOLUME,
            mapOf(
                "RIDI" to listOf(ridi.holding),
                "NAVER_SERIES" to listOf(series.holding),
            ),
        )
        val episode =
            LibraryUnitHoldings(2, LibraryHoldingUnit.EPISODE, mapOf("KAKAO_PAGE" to listOf(source(3, "KAKAO_PAGE", kakaoUrl).holding)))
        for (grouping in HoldingGrouping.entries) {
            for (selected in volume.holdingRows(grouping)) {
                val options = selected.platformLinkOptions(priority)
                assertTrue(options.none { it.platform == "KAKAO_PAGE" })
                assertTrue(options.all { option -> selected.sources.any { it.holding.linkId == option.id } })
            }
        }
        val overlap = volume.holdingRows(HoldingGrouping.RANGE).first { it.ranges == listOf(4L..5L) }
        assertEquals(listOf(PlatformLinkOption(2, "NAVER_SERIES", seriesUrl)), overlap.platformLinkOptions(priority))
        assertEquals(
            listOf(PlatformLinkOption(3, "KAKAO_PAGE", kakaoUrl)),
            episode.holdingRows(HoldingGrouping.RANGE).single().platformLinkOptions(priority),
        )
    }

    private fun source(
        id: Long,
        platform: String,
        url: String?,
        numbers: LongRange = 1L..10L,
    ) = HoldingSource(platform, LibraryPlatformHolding(id, url, null, listOf(LibraryHoldingRange(id, numbers))))

    private fun row(vararg sources: HoldingSource) = HoldingRow(listOf(1L..10L), sources.toList())
}
