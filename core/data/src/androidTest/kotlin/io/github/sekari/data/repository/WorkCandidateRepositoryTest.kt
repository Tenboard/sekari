package io.github.sekari.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.Work
import io.github.sekari.data.model.Platform
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkCandidateRepositoryTest {
    private val database = Room
        .inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java)
        .build()
    private val dao = database.dao()
    private val repository: LibraryRepository = LibraryRepositoryImpl(database)

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun linkMatchTakesPriorityOverTheTitleWithoutChangingStoredRecords() =
        runBlocking {
            val work = Work(title = "저장한 제목", kind = "COMIC", authorDisplay = "작가", coverFileName = "cover.png")
            val linked = dao.insertWork(work)
            val linkId = addLink(linked, Platform.RIDI, "https://ridibooks.com/books/123")
            dao.insertHoldingRange(HoldingRange(platformLinkId = linkId, startNumber = 1, endNumber = 3))
            dao.insertWork(Work(title = "새로 확인한 제목", kind = "LIGHT_NOVEL"))
            val before = requireNotNull(repository.observeWorkDetail(linked).first())
            val worksBefore = repository.works.first()
            val entriesBefore = repository.entries.first()

            val matches = repository.findWorkCandidates(
                title = "새로 확인한 제목",
                platform = Platform.RIDI,
                originalUrl = "https://ridibooks.com/books/123",
            )

            assertEquals(listOf(before), matches)
            assertEquals(work.copy(id = linked), matches.single().work)
            assertEquals(worksBefore, repository.works.first())
            assertEquals(entriesBefore, repository.entries.first())
        }

    @Test
    fun matchesOriginalAndVerifiedFinalUrlsInEitherDirection() =
        runBlocking {
            val shortUrl = "https://link.ridi.com/first"
            val detailUrl = "https://ridibooks.com/books/123?src=share#detail"
            val shortLinkWork = dao.insertWork(Work(title = "단축 링크", kind = "COMIC"))
            addLink(shortLinkWork, Platform.RIDI, shortUrl, detailUrl)
            val directLinkWork = dao.insertWork(Work(title = "상세 링크", kind = "COMIC"))
            addLink(directLinkWork, Platform.RIDI, detailUrl)
            val expected = listOf(directLinkWork, shortLinkWork)

            for ((incomingUrl, verifiedFinalUrl) in listOf(detailUrl to null, "https://link.ridi.com/second" to detailUrl)) {
                val matches = repository.findWorkCandidates(
                    title = "",
                    platform = Platform.RIDI,
                    originalUrl = incomingUrl,
                    verifiedFinalUrl = verifiedFinalUrl,
                )
                assertEquals(expected, matches.map { it.work.id })
            }
            assertEquals(
                listOf(shortLinkWork),
                repository.findWorkCandidates("", Platform.RIDI, shortUrl).map { it.work.id },
            )
        }

    @Test
    fun keepsEveryLinkMatchedWorkEvenWhenOnlyOneTitleMatches() =
        runBlocking {
            val url = "https://ridibooks.com/books/123"
            val comic = dao.insertWork(Work(title = "같은 제목", kind = "COMIC"))
            addLink(comic, Platform.RIDI, url, unit = EditionUnit.VOLUME)
            addLink(comic, Platform.RIDI, url, unit = EditionUnit.EPISODE)
            addLink(comic, Platform.RIDI, url, unit = EditionUnit.VOLUME)
            val novel = dao.insertWork(Work(title = "다른 제목", kind = "LIGHT_NOVEL"))
            addLink(novel, Platform.RIDI, url)
            dao.insertWork(Work(title = "같은 제목", kind = "UNKNOWN"))

            val matches = repository.findWorkCandidates("같은 제목", Platform.RIDI, url)

            assertEquals(listOf(novel, comic), matches.map { it.work.id })
            assertEquals(3, matches.last().editions.sumOf { it.holdings.size })
        }

    @Test
    fun fallsBackToExactTitlesAcrossEveryKindAndTrimsOnlyTheInputEdges() =
        runBlocking {
            val comic = dao.insertWork(Work(title = "같은 제목", kind = "COMIC"))
            addLink(comic, Platform.RIDI, "https://ridibooks.com/books/123")
            val novel = dao.insertWork(Work(title = "같은 제목", kind = "LIGHT_NOVEL"))
            val unknown = dao.insertWork(Work(title = "같은 제목", kind = "UNKNOWN"))
            for (title in listOf("같은  제목", "같은 제목 외전", "[만화] 같은 제목")) {
                dao.insertWork(Work(title = title, kind = "COMIC"))
            }

            val matches = repository.findWorkCandidates(
                title = "  같은 제목  ",
                platform = Platform.NAVER_SERIES,
                originalUrl = "https://series.naver.com/comic/detail.series?productNo=123",
            )

            assertEquals(listOf(unknown, novel, comic), matches.map { it.work.id })
            val comicEdition = matches.last().editions.single()
            assertEquals(Platform.RIDI.name, comicEdition.holdings.single().platform)
            assertEquals(listOf(comic), repository.findMatchingWorks("같은 제목", "COMIC").map { it.work.id })
        }

    @Test
    fun aLinkStoredUnderAnotherPlatformCannotOverrideTheTitleCandidates() =
        runBlocking {
            val url = "https://naver.me/shared"
            val otherPlatform = dao.insertWork(Work(title = "다른 작품", kind = "COMIC"))
            addLink(otherPlatform, Platform.RIDI, url)
            val sameTitle = dao.insertWork(Work(title = "제목 후보", kind = "LIGHT_NOVEL"))

            val matches = repository.findWorkCandidates("제목 후보", Platform.NAVER_SERIES, url)

            assertEquals(listOf(sameTitle), matches.map { it.work.id })
        }

    @Test
    fun anUnknownPlatformUsesTitleCandidatesEvenIfTheOriginalUrlMatches() =
        runBlocking {
            val url = "https://naver.me/shared"
            val linked = dao.insertWork(Work(title = "링크 후보", kind = "COMIC"))
            addLink(linked, Platform.NAVER_SERIES, url)
            val sameTitle = dao.insertWork(Work(title = "제목 후보", kind = "LIGHT_NOVEL"))

            val matches = repository.findWorkCandidates("제목 후보", Platform.UNKNOWN, url)

            assertEquals(listOf(sameTitle), matches.map { it.work.id })
        }

    @Test
    fun preservesQueryAndFragmentAndNeverResolvesAnUnverifiedShortLink() =
        runBlocking {
            val work = dao.insertWork(Work(title = "저장한 작품", kind = "COMIC"))
            val originalUrl = "https://link.ridi.com/first"
            val finalUrl = "https://ridibooks.com/books/123?src=share#detail"
            addLink(work, Platform.RIDI, originalUrl, finalUrl)

            val otherUrls = listOf(
                finalUrl.substringBefore('?'),
                finalUrl.replace("src=share", "src=other"),
                finalUrl.replace("#detail", "#other"),
                "https://link.ridi.com/second",
            )
            for (url in otherUrls) {
                assertTrue(repository.findWorkCandidates("", Platform.RIDI, url).isEmpty())
            }
        }

    @Test
    fun missingOrBlankInputsDoNotMatchLinklessWorks() =
        runBlocking {
            val work = dao.insertWork(Work(title = "링크 없음", kind = "UNKNOWN"))
            addLink(work, Platform.RIDI, null)

            assertTrue(repository.findWorkCandidates("").isEmpty())
            assertTrue(repository.findWorkCandidates("없는 제목", Platform.RIDI, "", "  ").isEmpty())
            assertEquals(listOf(work), repository.findWorkCandidates("링크 없음").map { it.work.id })
        }

    private suspend fun addLink(
        workId: Long,
        platform: Platform,
        url: String?,
        finalUrl: String? = null,
        unit: EditionUnit? = null,
    ): Long {
        val editionId = dao.findEditionId(workId, unit) ?: dao.insertEdition(Edition(workId = workId, unit = unit))
        return dao.insertLink(PlatformLink(editionId = editionId, platform = platform.name, url = url, finalUrl = finalUrl))
    }
}
