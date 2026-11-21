package io.github.sekari.data.repository

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.Work
import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NewWorkRepositoryTest {
    private val database = Room
        .inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            LibraryDatabase::class.java,
        ).build()
    private val repository = LibraryRepositoryImpl(database)

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun savesEditionsPlatformLinksAndOriginalRangesTogether() =
        runBlocking {
            val url = "https://link.ridi.com/example?src=share#detail"
            val rawInput = "공유 제목\n$url"
            val metadata = WorkMetadataResult(
                originalUrl = url,
                finalUrl = "https://ridibooks.com/books/123",
                resolvedPlatform = Platform.RIDI,
                metadata = WorkMetadata(
                    title = MetadataCandidate("페이지 제목", ValueSource.HTML),
                    contentId = MetadataCandidate("123", ValueSource.HTML),
                ),
            )
            val linkOnlyUrl = "https://link-page.kakao.com/open/content?series_id=123"
            val id = repository.saveNewWork(
                NewWorkRequest(
                    title = "사용자가 정한 제목",
                    kind = "UNKNOWN",
                    authorDisplay = "작가 표시",
                    items = listOf(
                        NewWorkItem(
                            platform = Platform.RIDI,
                            unit = EditionUnit.VOLUME,
                            rawInput = rawInput,
                            metadata = metadata,
                            ranges = listOf(1L..3L, 7L..10L),
                        ),
                        NewWorkItem(platform = Platform.NAVER_SERIES, unit = EditionUnit.VOLUME, ranges = listOf(1L..3L)),
                        NewWorkItem(platform = Platform.NAVER_SERIES, unit = EditionUnit.VOLUME, ranges = listOf(5L..5L)),
                        NewWorkItem(platform = Platform.RIDI, unit = EditionUnit.EPISODE, rawInput = url, ranges = listOf(1L..3L)),
                        NewWorkItem(
                            platform = Platform.KAKAO_PAGE,
                            rawInput = "$linkOnlyUrl [카카오페이지] 공유 작품 | 공유 작가",
                            metadata = WorkMetadataResult(
                                originalUrl = linkOnlyUrl,
                                finalUrl = "https://page.kakao.com/content/123",
                                resolvedPlatform = Platform.KAKAO_PAGE,
                                metadata = WorkMetadata(authorDisplay = MetadataCandidate("웹 작가", ValueSource.HTML)),
                            ),
                        ),
                    ),
                ),
            )

            val entries = repository.entries.first()
            assertEquals(3, entries.size)
            assertEquals(listOf(Work(id, "사용자가 정한 제목", "UNKNOWN", "작가 표시")), entries.map { it.work }.distinct())
            val workWithEditions = repository.works.first().single()
            assertEquals(id, workWithEditions.work.id)
            assertEquals(entries.map { it.edition }.toSet(), workWithEditions.editions.toSet())
            val editions = entries.associateBy { it.edition.unit }
            val volumes = editions.getValue(EditionUnit.VOLUME).links
            val ridi = volumes.single { it.platform == "RIDI" }
            assertEquals(rawInput, ridi.rawInput)
            assertEquals(url, ridi.url)
            assertEquals("SHARED_TEXT", ridi.urlSource)
            assertEquals("URL", ridi.platformSource)
            assertEquals("공유 제목", ridi.titleCandidate)
            assertEquals(metadata.finalUrl, ridi.finalUrl)
            assertEquals("123", ridi.externalId)
            assertEquals(listOf(1L..3L, 7L..10L), rangesFor(ridi.id))
            val series = volumes.filter { it.platform == "NAVER_SERIES" }
            assertEquals(2, series.size)
            assertTrue(series.all { it.url == null && it.urlSource == null && it.platformSource == "USER" })
            assertEquals(setOf(listOf(1L..3L), listOf(5L..5L)), series.map { rangesFor(it.id) }.toSet())
            val episodes = editions.getValue(EditionUnit.EPISODE).links.single()
            assertEquals(url, episodes.url)
            assertNull(episodes.finalUrl)
            assertNull(episodes.externalId)
            assertEquals(listOf(1L..3L), rangesFor(episodes.id))
            val linkOnly = editions.getValue(null).links.single()
            assertEquals(linkOnlyUrl, linkOnly.url)
            assertEquals("공유 작품", linkOnly.titleCandidate)
            assertEquals("공유 작가", linkOnly.contributors)
            assertEquals(emptyList<LongRange>(), rangesFor(linkOnly.id))
        }

    @Test
    fun rejectsDuplicateEditionUrlsAndSamePlatformRangeOverlap() =
        runBlocking {
            val first = NewWorkItem(
                platform = Platform.RIDI,
                unit = EditionUnit.VOLUME,
                rawInput = "https://ridibooks.com/books/42",
                ranges = listOf(1L..3L),
            )
            val sameUrl = first.copy(ranges = listOf(7L..10L))
            val overlapping = first.copy(rawInput = "", ranges = listOf(3L..4L))
            for (conflict in listOf(sameUrl, overlapping)) {
                assertInvalid(NewWorkRequest(title = "중복 입력", kind = "COMIC", items = listOf(first, conflict)))
            }
        }

    @Test
    fun onlyVerifiedMetadataCanSupplyTheFinalUrlAndPlatformOfAShortLink() =
        runBlocking {
            val shortUrl = "https://naver.me/short"
            val metadata = WorkMetadataResult(
                originalUrl = shortUrl,
                finalUrl = "https://series.naver.com/comic/detail.series?productNo=123",
                resolvedPlatform = Platform.NAVER_SERIES,
                metadata = WorkMetadata(contentId = MetadataCandidate("123", ValueSource.HTML)),
            )
            val verified = NewWorkItem(platform = Platform.NAVER_SERIES, rawInput = shortUrl, metadata = metadata)
            val wrongSelection = verified.copy(platform = Platform.RIDI)
            assertInvalid(NewWorkRequest(title = "플랫폼 불일치", kind = "UNKNOWN", items = listOf(wrongSelection)))
            val stale = verified.copy(rawInput = "https://naver.me/edited")
            val otherUrl = "https://naver.me/other"
            val wrongPlatform = verified.copy(
                rawInput = otherUrl,
                metadata = metadata.copy(originalUrl = otherUrl, resolvedPlatform = Platform.RIDI),
            )
            val manualUrl = "https://example.org/my-book?from=library#volume"
            val manual = verified.copy(rawInput = manualUrl, metadata = metadata.copy(originalUrl = manualUrl))
            val inputs = listOf(verified, stale, wrongPlatform, manual)
            repository.saveNewWork(NewWorkRequest(title = "입력 링크", kind = "UNKNOWN", items = inputs))

            val links = repository.entries
                .first()
                .single()
                .links
                .associateBy { it.url }
            val confirmed = links.getValue(shortUrl)
            assertEquals("HTML", confirmed.platformSource)
            assertEquals(metadata.finalUrl, confirmed.finalUrl)
            assertEquals("123", confirmed.externalId)
            for (input in listOf(stale, wrongPlatform, manual)) {
                val link = links.getValue(input.rawInput)
                assertEquals("USER", link.platformSource)
                assertEquals("USER", link.urlSource)
                assertNull(link.finalUrl)
                assertNull(link.externalId)
            }
        }

    @Test
    fun titleOnlyCreatesIndependentWorksWithNoInventedEdition() =
        runBlocking {
            val request = NewWorkRequest(title = "같은 제목", kind = "UNKNOWN")
            val coverFileName = "bb1dd9ef-9c12-4c1e-bf1d-e61e305d71cb.png"
            assertInvalid(request.copy(coverFileName = "../$coverFileName"))
            val first = repository.saveNewWork(request.copy(coverFileName = coverFileName))
            val second = repository.saveNewWork(request)

            assertNotEquals(first, second)
            assertEquals(listOf(first, second), savedWorkIds())
            database.openHelper.readableDatabase.query("SELECT coverFileName FROM works ORDER BY id").use { rows ->
                assertTrue(rows.moveToNext())
                assertEquals(coverFileName, rows.getString(0))
                assertTrue(rows.moveToNext())
                assertTrue(rows.isNull(0))
            }
            val works = repository.works.first()
            assertEquals(listOf(second, first), works.map { it.work.id })
            assertTrue(works.all { it.editions.isEmpty() })
            assertTrue(repository.entries.first().isEmpty())
        }

    @Test
    fun aFailureWritingTheSecondRangeRollsBackOnlyTheNewRegistration() =
        runBlocking {
            val existingId = repository.saveNewWork(NewWorkRequest(title = "기존 작품", kind = "COMIC"))
            val request = NewWorkRequest(
                title = "새 작품",
                kind = "LIGHT_NOVEL",
                items = listOf(NewWorkItem(platform = Platform.RIDI, unit = EditionUnit.VOLUME, ranges = listOf(1L..1L, 3L..3L))),
            )
            val sql = database.openHelper.writableDatabase
            sql.execSQL(
                """
                CREATE TRIGGER fail_second_range BEFORE INSERT ON holding_ranges WHEN NEW.startNumber = 3
                BEGIN SELECT RAISE(ABORT, 'forced range failure'); END
                """.trimIndent(),
            )
            try {
                repository.saveNewWork(request)
                fail("두 번째 범위 쓰기가 실패해야 합니다.")
            } catch (error: SQLiteConstraintException) {
                assertTrue(error.message.orEmpty().contains("forced range failure"))
            }
            assertEquals(listOf(existingId), savedWorkIds())
            assertTrue(repository.entries.first().isEmpty())
            sql.execSQL("DROP TRIGGER fail_second_range")
            val retriedId = repository.saveNewWork(request)
            assertEquals(listOf(existingId, retriedId), savedWorkIds())
            val savedLink = repository.entries
                .first()
                .single()
                .links
                .single()
            assertEquals(listOf(1L..1L, 3L..3L), rangesFor(savedLink.id))
        }

    private fun savedWorkIds(): List<Long> =
        database.openHelper.readableDatabase.query("SELECT id FROM works ORDER BY id").use { rows ->
            buildList { while (rows.moveToNext()) add(rows.getLong(0)) }
        }

    private suspend fun assertInvalid(request: NewWorkRequest) {
        try {
            repository.saveNewWork(request)
            fail("유효하지 않은 등록 요청을 거부해야 합니다.")
        } catch (_: IllegalArgumentException) {
            assertTrue(savedWorkIds().isEmpty())
        }
    }

    private fun rangesFor(platformLinkId: Long): List<LongRange> =
        database.openHelper.readableDatabase
            .query(
                "SELECT startNumber, endNumber FROM holding_ranges WHERE platformLinkId = ? ORDER BY startNumber",
                arrayOf(platformLinkId),
            ).use { rows ->
                buildList { while (rows.moveToNext()) add(rows.getLong(0)..rows.getLong(1)) }
            }
}
