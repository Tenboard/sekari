package io.github.sekari.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.Edition
import io.github.sekari.data.EditionDetailRecord
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.PlatformLinkWithRanges
import io.github.sekari.data.Work
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.model.Platform
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkDetailRepositoryTest {
    private val database = Room
        .inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java)
        .build()
    private val dao = database.dao()
    private val repository = LibraryRepositoryImpl(database)

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun returnsAllEditionsOfOneWorkAndKeepsEachLinksRangesTogether() =
        runBlocking {
            val work = Work(id = 1, title = "같은 제목", kind = "COMIC", authorDisplay = "작가", coverFileName = "cover.png")
            dao.insertWork(work)
            val otherWorkId = dao.insertWork(work.copy(id = 0, kind = "LIGHT_NOVEL"))
            val volume = Edition(id = 1, workId = work.id, unit = EditionUnit.VOLUME)
            dao.insertEdition(volume)
            val episode = Edition(id = 2, workId = work.id, unit = EditionUnit.EPISODE)
            dao.insertEdition(episode)
            val revisedVolume = volume.copy(id = 3, label = "개정판")
            dao.insertEdition(revisedVolume)
            val otherEditionId = dao.insertEdition(Edition(workId = otherWorkId, label = "소장판"))
            val ridi = PlatformLink(
                id = 1,
                editionId = volume.id,
                platform = "RIDI",
                url = "https://link.ridi.com/book?from=share",
                finalUrl = "https://ridibooks.com/books/42",
            )
            val series = PlatformLink(id = 2, editionId = volume.id, platform = "NAVER_SERIES")
            val linkOnly = ridi.copy(id = 3, url = "https://ridibooks.com/books/43", finalUrl = null)
            for (link in listOf(ridi, series, linkOnly)) {
                dao.insertLink(link)
            }
            val episodeLink = ridi.copy(id = 4, editionId = episode.id)
            dao.insertLink(episodeLink)
            dao.insertLink(series.copy(id = 0, editionId = otherEditionId))
            val ridiRanges = listOf(HoldingRange(1, ridi.id, 7, 10), HoldingRange(2, ridi.id, 1, 3))
            val seriesRanges = listOf(HoldingRange(3, series.id, 1, 3))
            val episodeRanges = listOf(HoldingRange(4, episodeLink.id, 1, 30))
            for (range in ridiRanges + seriesRanges + episodeRanges) {
                dao.insertHoldingRange(range)
            }

            val detail = requireNotNull(repository.observeWorkDetail(work.id).first())
            assertEquals(work, detail.work)
            val byEdition = detail.editions.associate { (edition, holdings) ->
                edition to holdings.map { it.copy(ranges = it.ranges.sortedBy(HoldingRange::id)) }.toSet()
            }
            assertEquals(
                mapOf(
                    volume to setOf(
                        PlatformLinkWithRanges(ridi.id, ridi.platform, ridi.url, ridi.finalUrl, ridiRanges),
                        PlatformLinkWithRanges(series.id, series.platform, null, null, seriesRanges),
                        PlatformLinkWithRanges(linkOnly.id, linkOnly.platform, linkOnly.url, null, emptyList()),
                    ),
                    episode to setOf(PlatformLinkWithRanges(episodeLink.id, ridi.platform, ridi.url, ridi.finalUrl, episodeRanges)),
                    revisedVolume to emptySet(),
                ),
                byEdition,
            )
        }

    @Test
    fun returnsAnEmptyListForAWorkWithNoEditionsAndNullForAMissingWork() =
        runBlocking {
            val work = Work(id = 3, title = "제목만 등록", kind = "UNKNOWN")
            dao.insertWork(work)
            val titleOnly = WorkDetailRecord(work, emptyList())
            val details = repository.observeWorkDetail(work.id)
            assertEquals(titleOnly, details.first())

            val legacy = Edition(id = 5, workId = work.id, label = "소장판")
            dao.insertEdition(legacy)
            assertEquals(WorkDetailRecord(work, listOf(EditionDetailRecord(legacy, emptyList()))), details.first())

            database.openHelper.writableDatabase.execSQL("DELETE FROM editions WHERE id = ?", arrayOf(legacy.id))
            assertEquals(titleOnly, details.first())
            database.openHelper.writableDatabase.execSQL("DELETE FROM works WHERE id = ?", arrayOf(work.id))
            assertNull(details.first())
        }

    @Test
    fun addingVolumesUpdatesTheOriginalLinkAndLeavesEpisodesUntouched() =
        runBlocking {
            val workId = dao.insertWork(Work(title = "갱신", kind = "COMIC"))
            val editionId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val url = "https://ridibooks.com/books/42"
            val linkId = dao.insertLink(PlatformLink(editionId = editionId, platform = "RIDI", url = url))
            dao.insertHoldingRange(HoldingRange(platformLinkId = linkId, startNumber = 1, endNumber = 3))
            val episodeId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.EPISODE))
            val episodeLinkId = dao.insertLink(PlatformLink(editionId = episodeId, platform = "NAVER_SERIES"))
            dao.insertHoldingRange(HoldingRange(platformLinkId = episodeLinkId, startNumber = 1, endNumber = 12))

            val emissions = withTimeout(10_000) {
                repository
                    .observeWorkDetail(workId)
                    .map { detail ->
                        requireNotNull(detail).editions.associate { edition ->
                            val link = edition.holdings.single()
                            link.id to link.ranges.map { it.startNumber..it.endNumber }.sortedBy(LongRange::first)
                        }
                    }.distinctUntilChanged()
                    .onEach { if (it.getValue(linkId).size == 1) repository.addHoldingRange(workId, editionId, linkId, 4L..6L) }
                    .take(2)
                    .toList()
            }
            val before = mapOf(linkId to listOf(1L..3L), episodeLinkId to listOf(1L..12L))
            assertEquals(listOf(before, before + (linkId to listOf(1L..3L, 4L..6L))), emissions)
            assertEquals(linkId, dao.findLink(editionId, url)?.id)
        }

    @Test
    fun checksRangesAcrossLinksOfTheSamePlatformAndAddsToTheSelectedUrlLessLink() =
        runBlocking {
            val workId = dao.insertWork(Work(title = "판본 선택", kind = "COMIC"))
            val editionId = dao.insertEdition(Edition(workId = workId, label = "개정판", unit = EditionUnit.EPISODE))
            val ridi = PlatformLink(editionId = editionId, platform = "RIDI")
            val targetId = dao.insertLink(ridi)
            val otherRidi = dao.insertLink(ridi.copy(url = "https://ridibooks.com/books/42"))
            val series = dao.insertLink(PlatformLink(editionId = editionId, platform = "NAVER_SERIES"))
            dao.insertHoldingRange(HoldingRange(platformLinkId = otherRidi, startNumber = 1, endNumber = 3))
            dao.insertHoldingRange(HoldingRange(platformLinkId = series, startNumber = 1, endNumber = 12))

            val overlap = runCatching { repository.addHoldingRange(workId, editionId, targetId, 3L..6L) }.exceptionOrNull()
            assertTrue(overlap is IllegalArgumentException)
            repository.addHoldingRange(workId, editionId, targetId, 4L..6L)

            val links = requireNotNull(repository.observeWorkDetail(workId).first())
                .editions
                .single()
                .holdings
                .associateBy { it.id }
            assertEquals(setOf(targetId, otherRidi, series), links.keys)
            assertNull(links.getValue(targetId).url)
            assertEquals(listOf(4L..6L), links.getValue(targetId).ranges.map { it.startNumber..it.endNumber })
        }

    @Test
    fun rejectsInvalidRangesMismatchedIdsAndUnspecifiedEditionUnits() =
        runBlocking {
            val workId = dao.insertWork(Work(title = "판본 검증", kind = "COMIC"))
            val editionId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val linkId = dao.insertLink(PlatformLink(editionId = editionId, platform = "RIDI"))
            val otherWork = dao.insertWork(Work(title = "다른 작품", kind = "COMIC"))
            val otherEdition = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME, label = "초판"))
            val unspecified = dao.insertEdition(Edition(workId = workId))
            val unspecifiedLink = dao.insertLink(PlatformLink(editionId = unspecified, platform = "RIDI"))
            val before = repository.observeWorkDetail(workId).first()

            suspend fun assertRejected(
                work: Long,
                edition: Long,
                link: Long,
                range: LongRange,
            ) {
                val error = runCatching { repository.addHoldingRange(work, edition, link, range) }.exceptionOrNull()
                assertTrue("범위 추가를 거부해야 합니다 ($work, $edition, $link, $range).", error is IllegalArgumentException)
            }

            assertRejected(workId, editionId, linkId, 0L..1L)
            assertRejected(workId, editionId, linkId, 4L..3L)
            assertRejected(otherWork, editionId, linkId, 1L..1L)
            assertRejected(workId, otherEdition, linkId, 1L..1L)
            assertRejected(workId, unspecified, unspecifiedLink, 1L..1L)
            assertEquals(before, repository.observeWorkDetail(workId).first())
        }

    @Test
    fun addsPlatformsToExactEditionsAndPreservesExistingLinksAndRangesOnFailure() =
        runBlocking {
            val work = Work(id = 1, title = "작품", kind = "COMIC", authorDisplay = "작가")
            val workId = dao.insertWork(work)
            val otherWork = dao.insertWork(work.copy(id = 0))
            val first = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val revised = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME, label = "개정판"))
            val legacy = dao.insertEdition(Edition(workId = workId, label = "기존 판본"))
            val url = "https://ridibooks.com/books/100?from=share"
            val input = "공유 제목\n$url"
            repository.addPlatform(workId, first, Platform.RIDI, url, 1L..10L)
            repository.addPlatform(workId, revised, Platform.RIDI, input, 1L..3L)
            repository.addPlatform(workId, revised, Platform.NAVER_SERIES, "", 1L..3L)
            repository.addPlatform(workId, revised, Platform.RIDI, "https://ridibooks.com/books/101", null)
            repository.addPlatform(workId, legacy, Platform.RIDI, url, null)

            val before = requireNotNull(repository.observeWorkDetail(workId).first())
            val editions = before.editions.associateBy { it.edition.id }
            assertEquals(work, before.work)
            assertEquals(
                10L,
                editions
                    .getValue(first)
                    .holdings
                    .single()
                    .ranges
                    .single()
                    .endNumber,
            )
            val holdings = editions.getValue(revised).holdings
            assertEquals(3, holdings.size)
            assertEquals(
                3L,
                holdings
                    .single { it.url == url }
                    .ranges
                    .single()
                    .endNumber,
            )
            assertEquals("NAVER_SERIES", holdings.single { it.url == null }.platform)
            assertEquals(input, dao.findLink(revised, url)?.rawInput)
            assertTrue(
                editions
                    .getValue(legacy)
                    .holdings
                    .single()
                    .ranges
                    .isEmpty(),
            )

            assertInputRejected { repository.addPlatform(workId, revised, Platform.RIDI, url, 4L..6L) }
            assertInputRejected { repository.addPlatform(workId, revised, Platform.RIDI, "", 3L..4L) }
            assertInputRejected { repository.addPlatform(workId, revised, Platform.KAKAO_PAGE, url, null) }
            assertInputRejected { repository.addPlatform(workId, revised, Platform.NAVER_SERIES, "", null) }
            assertInputRejected { repository.addPlatform(workId, revised, Platform.NAVER_SERIES, "", 0L..1L) }
            assertInputRejected { repository.addPlatform(workId, legacy, Platform.RIDI, "", 1L..1L) }
            assertInputRejected { repository.addPlatform(otherWork, revised, Platform.RIDI, "", 4L..6L) }
            assertInputRejected {
                repository.addPlatform(workId, revised, Platform.RIDI, "", 4L..6L, unit = EditionUnit.EPISODE)
            }
            assertInputRejected {
                repository.addPlatform(workId, null, Platform.RIDI, "", 4L..6L, unit = EditionUnit.VOLUME)
            }
            assertEquals(before, repository.observeWorkDetail(workId).first())
        }

    @Test
    fun addsPlatformToTheOnlyExistingEditionOfTheSelectedUnit() =
        runBlocking {
            val workId = dao.insertWork(Work(title = "작품", kind = "COMIC"))
            val volumeId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val episodeId = dao.insertEdition(Edition(workId = workId, label = "개정판", unit = EditionUnit.EPISODE))
            val url = "https://ridibooks.com/books/100"
            repository.addPlatform(workId, volumeId, Platform.RIDI, url, 1L..3L)
            val before = requireNotNull(repository.observeWorkDetail(workId).first())

            repository.addPlatform(workId, null, Platform.RIDI, url, 1L..3L, unit = EditionUnit.EPISODE)

            val editions = requireNotNull(repository.observeWorkDetail(workId).first()).editions.associateBy { it.edition.id }
            assertEquals(setOf(volumeId, episodeId), editions.keys)
            assertEquals(before.editions.single { it.edition.id == volumeId }, editions.getValue(volumeId))
            val episodeLink = editions.getValue(episodeId).holdings.single()
            assertEquals(url, episodeLink.url)
            assertEquals(listOf(1L..3L), episodeLink.ranges.map { it.startNumber..it.endNumber })
        }

    @Test
    fun createsTheMissingEditionAndRollsBackTheCreationIfSavingThePlatformFails() =
        runBlocking {
            val workId = dao.insertWork(Work(title = "작품", kind = "COMIC"))
            val volumeId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val url = "https://ridibooks.com/books/100"
            val details = repository.observeWorkDetail(workId)
            val before = requireNotNull(details.first())

            assertInputRejected {
                repository.addPlatform(workId, null, Platform.KAKAO_PAGE, url, 1L..3L, unit = EditionUnit.EPISODE)
            }
            assertEquals(before, details.first())

            repository.addPlatform(workId, null, Platform.RIDI, url, 1L..3L, unit = EditionUnit.EPISODE)
            assertInputRejected {
                repository.addPlatform(workId, null, Platform.RIDI, url, 4L..6L, unit = EditionUnit.EPISODE)
            }
            repository.addPlatform(workId, null, Platform.RIDI, "", 4L..6L, unit = EditionUnit.EPISODE)

            val editions = requireNotNull(details.first()).editions
            assertEquals(2, editions.size)
            assertEquals(before.editions.single(), editions.single { it.edition.id == volumeId })
            val episode = editions.single { it.edition.unit == EditionUnit.EPISODE }
            assertEquals(
                mapOf(url to listOf(1L..3L), null to listOf(4L..6L)),
                episode.holdings.associate { link -> link.url to link.ranges.map { it.startNumber..it.endNumber } },
            )
        }

    private suspend fun assertInputRejected(write: suspend () -> Unit) {
        assertTrue(runCatching { write() }.exceptionOrNull() is IllegalArgumentException)
    }
}
