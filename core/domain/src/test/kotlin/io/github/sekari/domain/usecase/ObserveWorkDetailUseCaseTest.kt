package io.github.sekari.domain.usecase

import io.github.sekari.data.Edition
import io.github.sekari.data.EditionDetailRecord
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.PlatformLinkWithRanges
import io.github.sekari.data.Work
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryHoldingRange
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryUnitHoldings
import io.github.sekari.domain.model.LibraryWorkDetail
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ObserveWorkDetailUseCaseTest {
    @Test
    fun keepsLinksUrlsAndStoredRangeIdsWithTheirHoldingUnit() =
        runBlocking {
            val work = Work(8, "같은 제목", "COMIC", "글 · 그림", "cover.jpg")
            val volume = Edition(3, work.id, unit = EditionUnit.VOLUME)
            val episode = Edition(7, work.id, unit = EditionUnit.EPISODE)
            val legacy = Edition(10, work.id)
            val original = "https://link.ridi.com/sample?from=share"
            val resolved = "https://ridibooks.com/books/123"
            val ridi = PlatformLinkWithRanges(1, "RIDI", original, resolved, listOf(HoldingRange(17, 1, 8, 10), HoldingRange(92, 1, 1, 5)))
            val series = PlatformLinkWithRanges(2, "NAVER_SERIES", null, null, listOf(HoldingRange(38, 2, 1, 3)))
            val secondRidi = PlatformLinkWithRanges(3, "RIDI", "https://ridibooks.com/books/456", null, emptyList())
            val episodeRidi = PlatformLinkWithRanges(4, "RIDI", original, null, listOf(HoldingRange(54, 4, 1, 30)))
            val workOnly = WorkDetailRecord(work, emptyList())
            val updated = workOnly.copy(
                editions = listOf(
                    EditionDetailRecord(legacy, emptyList()),
                    EditionDetailRecord(episode, listOf(episodeRidi)),
                    EditionDetailRecord(volume, listOf(secondRidi, series, ridi)),
                ),
            )
            val repository = object : ReadOnlyLibraryRepository() {
                override fun observeWorkDetail(workId: Long): Flow<WorkDetailRecord?> {
                    assertEquals(work.id, workId)
                    return flowOf(workOnly, updated, null)
                }
            }

            val expectedWork = LibraryWorkDetail(
                summary = LibraryCardSummary(workId = work.id, title = work.title, kind = work.kind, coverFileName = "cover.jpg"),
                authorDisplay = "글 · 그림",
                unitHoldings = emptyList(),
            )
            val expectedVolume = LibraryUnitHoldings(
                id = volume.id,
                unit = LibraryHoldingUnit.VOLUME,
                holdingsByPlatform = mapOf(
                    "RIDI" to listOf(
                        LibraryPlatformHolding(
                            ridi.id,
                            original,
                            resolved,
                            listOf(LibraryHoldingRange(92, 1L..5L), LibraryHoldingRange(17, 8L..10L)),
                        ),
                        LibraryPlatformHolding(secondRidi.id, secondRidi.url, null, emptyList()),
                    ),
                    "NAVER_SERIES" to listOf(LibraryPlatformHolding(series.id, null, null, listOf(LibraryHoldingRange(38, 1L..3L)))),
                ),
            )
            val expectedEpisode = LibraryUnitHoldings(
                id = episode.id,
                unit = LibraryHoldingUnit.EPISODE,
                holdingsByPlatform = mapOf(
                    "RIDI" to listOf(LibraryPlatformHolding(episodeRidi.id, original, null, listOf(LibraryHoldingRange(54, 1L..30L)))),
                ),
            )
            val expectedUnits = listOf(
                expectedVolume,
                expectedEpisode,
                LibraryUnitHoldings(legacy.id, null, emptyMap()),
            )
            val results = ObserveWorkDetailUseCase(repository)(work.id).toList()
            assertEquals(listOf(expectedWork, expectedWork.copy(unitHoldings = expectedUnits), null), results)
            assertEquals(listOf(8L, 30L, 0L), requireNotNull(results[1]).unitHoldings.map { it.ownedCount })
        }
}
