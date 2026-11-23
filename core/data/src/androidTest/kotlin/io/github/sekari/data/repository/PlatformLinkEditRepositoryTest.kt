package io.github.sekari.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.PlatformLinkWithRanges
import io.github.sekari.data.Work
import io.github.sekari.data.WorkDetailRecord
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlatformLinkEditRepositoryTest {
    private val database = Room
        .inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java)
        .build()
    private val dao = database.dao()
    private val repository = LibraryRepositoryImpl(database)
    private val work = Work(1, "서재 제목", "COMIC", "서재 작가", "cover.jpg")
    private val volume = Edition(11, work.id, EditionUnit.VOLUME)
    private val oldUrl = "https://link.ridi.com/old"
    private val oldLink = PlatformLink(
        id = 21,
        editionId = volume.id,
        platform = "RIDI",
        url = oldUrl,
        rawInput = "이전 공유 제목\n$oldUrl",
        titleCandidate = "이전 공유 제목",
        platformSource = "URL",
        externalId = "100",
        contributors = "이전 공유 작가",
        urlSource = "SHARED_TEXT",
        finalUrl = "https://ridibooks.com/books/100",
    )

    @Before
    fun insertWorkAndVolume() {
        runBlocking {
            dao.insertWork(work)
            dao.insertEdition(volume)
        }
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun replacingALinkUpdatesObservedDetailAndPreservesItsHoldingRanges() =
        runBlocking {
            dao.insertLink(oldLink)
            val ranges = listOf(HoldingRange(31, oldLink.id, 1, 3), HoldingRange(32, oldLink.id, 4, 6))
            for (range in ranges) dao.insertHoldingRange(range)
            val episode = dao.insertEdition(Edition(workId = work.id, unit = EditionUnit.EPISODE))
            val series = PlatformLink(22, episode, "NAVER_SERIES", "https://naver.me/episode")
            dao.insertLink(series)
            val episodes = HoldingRange(33, series.id, 1, 12)
            dao.insertHoldingRange(episodes)
            val newUrl = "https://ridibooks.com/books/200?from=share&tag=a%2Fb"
            val rawInput = "새 공유 제목\n$newUrl"

            fun WorkDetailRecord.volumeLink() = editions.single { it.edition.id == volume.id }.holdings.single()

            val (before, after) = withTimeout(10_000) {
                repository
                    .observeWorkDetail(work.id)
                    .filterNotNull()
                    .distinctUntilChanged()
                    .onEach { detail ->
                        if (detail.volumeLink().url == oldUrl) {
                            repository.updatePlatformLink(work.id, volume.id, oldLink.id, oldUrl, rawInput)
                        }
                    }.take(2)
                    .toList()
            }

            val original = before.volumeLink()
            val updated = after.volumeLink()
            val expected = PlatformLinkWithRanges(oldLink.id, "RIDI", oldUrl, oldLink.finalUrl, ranges)
            assertEquals(expected, original.copy(ranges = original.ranges.sortedBy { it.id }))
            assertEquals(expected.copy(url = newUrl, finalUrl = null), updated.copy(ranges = updated.ranges.sortedBy { it.id }))
            assertEquals(work, after.work)
            assertEquals(before.editions.single { it.edition.id == episode }, after.editions.single { it.edition.id == episode })
            assertEquals(listOf(episodes), dao.findHoldingRanges(episode, "NAVER_SERIES"))
            assertNull(dao.findLink(volume.id, oldUrl))
            assertEquals(
                oldLink.copy(
                    url = newUrl,
                    rawInput = rawInput,
                    titleCandidate = "새 공유 제목",
                    contributors = null,
                    externalId = null,
                    finalUrl = null,
                ),
                dao.findLink(volume.id, newUrl),
            )
        }

    @Test
    fun sameUrlRetainsVerifiedMetadataEvenWhenLegacyLinksShareIt() =
        runBlocking {
            val other = oldLink.copy(id = 22, externalId = "another", finalUrl = "https://ridibooks.com/books/300")
            dao.insertLink(oldLink)
            dao.insertLink(other)

            repository.updatePlatformLink(work.id, volume.id, oldLink.id, oldUrl, oldUrl)
            assertEquals(listOf(oldLink, other), dao.findLinks(volume.id, oldUrl))

            val newUrl = "https://ridibooks.com/books/200"
            repository.updatePlatformLink(work.id, volume.id, oldLink.id, oldUrl, newUrl)
            assertEquals(oldLink.id, dao.findLink(volume.id, newUrl)?.id)
            assertEquals(listOf(other), dao.findLinks(volume.id, oldUrl))
        }

    @Test
    fun aBareNaverShortUrlFillsAManualHoldingWithoutClaimingAResolvedPlatform() =
        runBlocking {
            val link = PlatformLink(21, volume.id, "RIDI")
            dao.insertLink(link)
            val range = HoldingRange(31, link.id, 1, 6)
            dao.insertHoldingRange(range)
            val url = "https://naver.me/sample?share=1"

            repository.updatePlatformLink(work.id, volume.id, link.id, null, url)

            assertEquals(link.copy(url = url, rawInput = url, platformSource = "USER", urlSource = "USER"), dao.findLink(volume.id, url))
            assertEquals(listOf(range), dao.findHoldingRanges(volume.id, "RIDI"))
        }

    @Test
    fun editsALegacyLinkWithoutAHoldingUnitOrPlatform() =
        runBlocking {
            val unit = dao.insertEdition(Edition(workId = work.id))
            val link = PlatformLink(23, unit, "UNKNOWN", oldUrl)
            dao.insertLink(link)
            val url = "https://ridibooks.com/books/200"

            repository.updatePlatformLink(work.id, unit, link.id, oldUrl, url)

            assertEquals(link.copy(url = url, rawInput = url), dao.findLink(unit, url))
        }

    @Test
    fun aKakaoShareOnAnotherUnitCanSupplyNewTitleAndAuthorCandidates() =
        runBlocking {
            val original = "https://page.kakao.com/content/100"
            val replacement = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=200"
            val link = PlatformLink(21, volume.id, "KAKAO_PAGE", original)
            dao.insertLink(link)
            val episode = dao.insertEdition(Edition(workId = work.id, unit = EditionUnit.EPISODE))
            val episodeLink = PlatformLink(22, episode, "KAKAO_PAGE", replacement)
            dao.insertLink(episodeLink)
            val shared = "$replacement [카카오페이지] 새 공유 제목 | 새 공유 작가"

            repository.updatePlatformLink(work.id, volume.id, link.id, original, shared)

            val updated = link.copy(
                url = replacement,
                rawInput = shared,
                titleCandidate = "새 공유 제목",
                contributors = "새 공유 작가",
                platformSource = "URL",
                urlSource = "SHARED_TEXT",
            )
            assertEquals(updated, dao.findLink(volume.id, replacement))
            assertEquals(episodeLink, dao.findLink(episode, replacement))
            assertEquals(work, dao.findWork(work.id))
        }

    @Test
    fun rejectsConflictsAndInvalidInputsWithoutChangingEitherLink() =
        runBlocking {
            dao.insertLink(oldLink)
            val otherUrl = "https://ridibooks.com/books/200"
            val other = PlatformLink(22, volume.id, "RIDI", otherUrl)
            dao.insertLink(other)
            val anotherWork = dao.insertWork(Work(title = work.title, kind = work.kind))
            val episode = dao.insertEdition(Edition(workId = work.id, unit = EditionUnit.EPISODE))
            val newUrl = "https://ridibooks.com/books/300"
            for (invalid in listOf("", "https://", "$oldUrl\n$newUrl", "https://page.kakao.com/content/42", otherUrl)) {
                assertRejected { repository.updatePlatformLink(work.id, volume.id, oldLink.id, oldUrl, invalid) }
            }
            assertRejected { repository.updatePlatformLink(anotherWork, volume.id, oldLink.id, oldUrl, newUrl) }
            assertRejected { repository.updatePlatformLink(work.id, episode, oldLink.id, oldUrl, newUrl) }
            assertRejected { repository.updatePlatformLink(work.id, volume.id, -1L, oldUrl, newUrl) }
            assertEquals(oldLink, dao.findLink(volume.id, oldUrl))
            assertEquals(other, dao.findLink(volume.id, otherUrl))

            repository.updatePlatformLink(work.id, volume.id, oldLink.id, oldUrl, newUrl)
            val saved = requireNotNull(dao.findLink(volume.id, newUrl))
            assertRejected { repository.updatePlatformLink(work.id, volume.id, oldLink.id, oldUrl, oldUrl) }
            assertEquals(saved, dao.findLink(volume.id, newUrl))
            assertNull(dao.findLink(volume.id, oldUrl))
        }

    private suspend fun assertRejected(update: suspend () -> Unit) {
        assertTrue(runCatching { update() }.exceptionOrNull() is IllegalArgumentException)
    }
}
