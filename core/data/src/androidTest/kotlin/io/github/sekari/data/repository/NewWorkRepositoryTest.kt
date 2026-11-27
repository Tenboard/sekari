package io.github.sekari.data.repository

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.Work
import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.SaveRequest
import io.github.sekari.data.model.SaveResult
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.model.WorkFieldEdit
import io.github.sekari.data.model.WorkInfoEdit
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
    fun rejectsUnspecifiedNewWorksWhileLegacyWorksRemainEditable() =
        runBlocking {
            val title = "기존 미지정 작품"
            val workId = database.dao().insertWork(Work(title = title, kind = "UNKNOWN"))
            val editionId = database.dao().insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val before = repository.works.first()
            try {
                repository.saveNewWork(NewWorkRequest(title = "새 미지정 작품", kind = "UNKNOWN"))
                fail("미지정 새 작품이 저장됐습니다.")
            } catch (error: IllegalArgumentException) {
                assertEquals("작품 종류를 선택해 주세요.", error.message)
            }
            val request = SaveRequest(
                title = "새 미지정 작품",
                kind = "UNKNOWN",
                url = "https://ridibooks.com/books/123",
                platform = Platform.RIDI.name,
                rawInput = "https://ridibooks.com/books/123",
            )
            try {
                repository.save(request)
                fail("미지정 새 작품이 저장됐습니다.")
            } catch (error: IllegalArgumentException) {
                assertEquals("작품 종류를 선택해 주세요.", error.message)
            }
            assertEquals(before, repository.works.first())

            assertEquals(SaveResult.Saved(editionId), repository.save(request.copy(existingEditionId = editionId)))
            repository.addToWork(
                workId,
                NewWorkRequest(
                    title,
                    "UNKNOWN",
                    items = listOf(NewWorkItem(Platform.NAVER_SERIES, EditionUnit.EPISODE, ranges = listOf(1L..3L))),
                ),
            )
            repository.updateWorkInfo(workId, WorkInfoEdit(authorDisplay = WorkFieldEdit(null, "수정 작가")))
            val updated = requireNotNull(repository.observeWorkDetail(workId).first())
            assertEquals(Work(workId, title, "UNKNOWN", "수정 작가"), updated.work)
            assertEquals(2, updated.editions.size)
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
                    kind = "COMIC",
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
            val work = Work(id, "사용자가 정한 제목", "COMIC", "작가 표시")
            assertEquals(listOf(work), entries.map { it.work }.distinct())
            assertEquals(listOf(work), repository.works.first())
            val detail = requireNotNull(repository.observeWorkDetail(id).first())
            assertEquals(entries.map { it.edition }.toSet(), detail.editions.map { it.edition }.toSet())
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
            assertInvalid(NewWorkRequest(title = "플랫폼 불일치", kind = "COMIC", items = listOf(wrongSelection)))
            val stale = verified.copy(rawInput = "https://naver.me/edited")
            val otherUrl = "https://naver.me/other"
            val wrongPlatform = verified.copy(
                rawInput = otherUrl,
                metadata = metadata.copy(originalUrl = otherUrl, resolvedPlatform = Platform.RIDI),
            )
            val manualUrl = "https://example.org/my-book?from=library#volume"
            val manual = verified.copy(rawInput = manualUrl, metadata = metadata.copy(originalUrl = manualUrl))
            val inputs = listOf(verified, stale, wrongPlatform, manual)
            repository.saveNewWork(NewWorkRequest(title = "입력 링크", kind = "COMIC", items = inputs))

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
            val request = NewWorkRequest(title = "같은 제목", kind = "COMIC")
            val coverFileName = "bb1dd9ef-9c12-4c1e-bf1d-e61e305d71cb.png"
            assertInvalid(request.copy(coverFileName = "../$coverFileName"))
            val first = repository.saveNewWork(request.copy(coverFileName = coverFileName))
            val second = repository.saveNewWork(request)

            assertNotEquals(first, second)
            assertEquals(listOf(first, second), savedWorkIds())
            val works = repository.works.first()
            assertEquals(
                listOf(
                    Work(second, request.title, request.kind),
                    Work(first, request.title, request.kind, coverFileName = coverFileName),
                ),
                works,
            )
            assertTrue(repository.entries.first().isEmpty())
        }

    @Test
    fun findsExactTitlesOfTheSameKindWithTheirPlatformHoldings() =
        runBlocking {
            val request = NewWorkRequest(title = "같은 제목", kind = "COMIC")
            val first = repository.saveNewWork(request)
            val ridi = NewWorkItem(platform = Platform.RIDI, unit = EditionUnit.VOLUME, ranges = listOf(1L..3L, 7L..7L))
            val withHoldings = request.copy(items = listOf(ridi))
            val second = repository.saveNewWork(withHoldings)
            val otherKind = repository.saveNewWork(request.copy(kind = "LIGHT_NOVEL"))
            val otherTitle = repository.saveNewWork(request.copy(title = "같은 제목 외전"))

            val matches = repository.findMatchingWorks(title = "  같은 제목  ", kind = "COMIC")
            assertEquals(listOf(second, first), matches.map { it.work.id })
            val edition = matches.first().editions.single()
            val holding = edition.holdings.single()
            assertEquals(EditionUnit.VOLUME, edition.edition.unit)
            assertEquals(Platform.RIDI.name, holding.platform)
            assertEquals(ridi.ranges, holding.ranges.map { it.startNumber..it.endNumber }.sortedBy(LongRange::first))
            assertTrue(matches.last().editions.isEmpty())
            assertAddRejected(otherTitle, withHoldings, "선택한 작품")
            assertAddRejected(otherKind, withHoldings, "선택한 작품")
            assertAddRejected(0, withHoldings, "선택한 작품")
            assertEquals(listOf(first, second, otherKind, otherTitle), savedWorkIds())
            assertEquals(
                second,
                repository.entries
                    .first()
                    .single()
                    .work.id,
            )
        }

    @Test
    fun rejectsAddingWithoutItemsOrWhenAnyItemLacksAnEditionUnit() =
        runBlocking {
            val linkOnly = NewWorkItem(platform = Platform.RIDI, rawInput = "https://ridibooks.com/books/42")
            val request = NewWorkRequest(title = "작품 제목", kind = "COMIC", items = listOf(linkOnly))
            val workId = repository.saveNewWork(request)
            val original = requireNotNull(repository.observeWorkDetail(workId).first())
            val validItem = NewWorkItem(platform = Platform.NAVER_SERIES, unit = EditionUnit.EPISODE, ranges = listOf(1L..3L))

            assertAddRejected(workId, request.copy(items = emptyList()), "항목을 입력")
            assertAddRejected(workId, request, "권 또는 화를 선택")
            assertAddRejected(workId, request.copy(items = listOf(validItem, linkOnly)), "권 또는 화를 선택")
            assertEquals(original, repository.observeWorkDetail(workId).first())
        }

    @Test
    fun addsToAnExistingWorkAndKeepsItsMetadataAndOriginalPlatformLinks() =
        runBlocking {
            val ridi = NewWorkItem(
                platform = Platform.RIDI,
                unit = EditionUnit.VOLUME,
                rawInput = "원래 공유 제목\nhttps://ridibooks.com/books/42",
                ranges = listOf(1L..3L),
            )
            val request = NewWorkRequest(
                title = "작품 제목",
                kind = "COMIC",
                authorDisplay = "기존 작가",
                coverFileName = "bb1dd9ef-9c12-4c1e-bf1d-e61e305d71cb.png",
                items = listOf(ridi),
            )
            val workId = repository.saveNewWork(request)
            val original = repository.entries.first().single()
            val originalLink = original.links.single()
            val series = NewWorkItem(platform = Platform.NAVER_SERIES, unit = EditionUnit.VOLUME, ranges = listOf(1L..2L))
            val episodes = ridi.copy(unit = EditionUnit.EPISODE)
            val additionalVolumes = ridi.copy(rawInput = "다른 공유 제목\n${originalLink.url}", ranges = listOf(7L..8L))
            val addedTo = repository.addToWork(
                workId,
                request.copy(authorDisplay = "다른 작가", coverFileName = null, items = listOf(additionalVolumes, series, episodes)),
            )

            assertEquals(workId, addedTo)
            assertEquals(listOf(original.work), repository.works.first())
            val entries = repository.entries.first().associateBy { it.edition.unit }
            val volumes = entries.getValue(EditionUnit.VOLUME)
            val episodeLink = entries.getValue(EditionUnit.EPISODE).links.single()
            assertEquals(original.edition, volumes.edition)
            assertEquals(originalLink, volumes.links.single { it.platform == Platform.RIDI.name })
            assertEquals(listOf(1L..3L, 7L..8L), rangesFor(originalLink.id))
            assertEquals(listOf(1L..2L), rangesFor(volumes.links.single { it.platform == Platform.NAVER_SERIES.name }.id))
            assertEquals(listOf(1L..3L), rangesFor(episodeLink.id))
        }

    @Test
    fun rejectsExistingRangeAndLinkConflictsWithoutChangingTheLibrary() =
        runBlocking {
            val ridi = NewWorkItem(
                platform = Platform.RIDI,
                unit = EditionUnit.VOLUME,
                rawInput = "https://ridibooks.com/books/42",
                ranges = listOf(1L..3L),
            )
            val request = NewWorkRequest(title = "작품 제목", kind = "COMIC", items = listOf(ridi))
            val workId = repository.saveNewWork(request)
            val original = repository.observeWorkDetail(workId).first()
            val validFirst = ridi.copy(unit = EditionUnit.EPISODE)
            val overlapping = ridi.copy(rawInput = "https://ridibooks.com/books/43", ranges = listOf(3L..4L))
            assertAddRejected(workId, request.copy(items = listOf(validFirst, overlapping)), "기존 보유 범위")
            assertAddRejected(workId, request.copy(items = listOf(ridi.copy(ranges = emptyList()))), "이미 등록된 링크")
            assertEquals(original, repository.observeWorkDetail(workId).first())
        }

    @Test
    fun addsToTheExistingVolumeGroupAndKeepsUnspecifiedLinksSeparate() =
        runBlocking {
            val request = NewWorkRequest(title = "작품 제목", kind = "COMIC")
            val unspecifiedUrl = "https://ridibooks.com/books/42"
            val workId = repository.saveNewWork(
                request.copy(items = listOf(NewWorkItem(platform = Platform.RIDI, rawInput = unspecifiedUrl))),
            )
            val volume = database.dao().insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val ridi = NewWorkItem(platform = Platform.RIDI, unit = EditionUnit.VOLUME, ranges = listOf(1L..3L))
            val addition = request.copy(items = listOf(ridi))
            repository.addToWork(workId, addition)

            val entries = repository.entries.first().associateBy { it.edition.unit }
            assertEquals(setOf(EditionUnit.VOLUME, null), entries.keys)
            val entry = entries.getValue(EditionUnit.VOLUME)
            assertEquals(volume, entry.edition.id)
            assertEquals(listOf(1L..3L), rangesFor(entry.links.single().id))
            val linkOnlyEntry = entries.getValue(null)
            assertEquals(unspecifiedUrl, linkOnlyEntry.links.single().url)
        }

    @Test
    fun sameUrlFromMergedGroupsOnlyReceivesRangesWithOneMatchingPlatformLink() =
        runBlocking {
            val url = "https://example.org/shared"
            val request = NewWorkRequest(title = "작품 제목", kind = "COMIC")
            val workId = repository.saveNewWork(request)
            val dao = database.dao()
            val volume = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val link = PlatformLink(editionId = volume, platform = Platform.RIDI.name, url = url)
            val series = dao.insertLink(link.copy(platform = Platform.NAVER_SERIES.name))
            val ridi = dao.insertLink(link.copy(finalUrl = "https://ridibooks.com/books/11"))
            val item = NewWorkItem(platform = Platform.RIDI, unit = EditionUnit.VOLUME, rawInput = url, ranges = listOf(1L..3L))
            repository.addToWork(workId, request.copy(items = listOf(item)))
            assertEquals(listOf(1L..3L), rangesFor(ridi))
            assertTrue(rangesFor(series).isEmpty())

            val otherRidi = dao.insertLink(link.copy(finalUrl = "https://ridibooks.com/books/12"))
            val more = request.copy(items = listOf(item.copy(ranges = listOf(4L..6L))))
            val before = repository.observeWorkDetail(workId).first()
            assertAddRejected(workId, more, "작품 상세에서 항목을 골라")
            assertEquals(before, repository.observeWorkDetail(workId).first())
            repository.addHoldingRange(workId, volume, otherRidi, 4L..6L)
            assertEquals(listOf(4L..6L), rangesFor(otherRidi))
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

    private suspend fun assertAddRejected(
        workId: Long,
        request: NewWorkRequest,
        message: String,
    ) {
        try {
            repository.addToWork(workId, request)
            fail("유효하지 않은 기존 작품 추가 요청을 거부해야 합니다.")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains(message))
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
