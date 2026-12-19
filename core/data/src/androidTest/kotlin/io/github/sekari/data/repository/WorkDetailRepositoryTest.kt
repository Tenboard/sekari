package io.github.sekari.data.repository

import android.database.sqlite.SQLiteConstraintException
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
import io.github.sekari.data.model.WorkInfoEdit
import io.github.sekari.data.model.changedWorkField
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.zip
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
    fun editingByIdUpdatesShelfAndDetailWhilePreservingBothUnitsAndNamesakes() =
        runBlocking {
            val work = Work(1, "원제", "COMIC", "기존 작가", "00000000-0000-4000-8000-000000000001.jpg")
            val namesake = work.copy(id = 2, authorDisplay = "다른 작가")
            val destinationNamesake = Work(3, "수정 제목", "LIGHT_NOVEL")
            listOf(work, namesake, destinationNamesake).forEach { dao.insertWork(it) }
            repository.addPlatform(work.id, EditionUnit.VOLUME, Platform.RIDI, "https://ridibooks.com/books/42", 1L..3L)
            repository.addPlatform(work.id, EditionUnit.EPISODE, Platform.NAVER_SERIES, "https://naver.me/example", 1L..12L)
            val before = requireNotNull(repository.observeWorkDetail(work.id).first())
            val updated = work.copy(title = destinationNamesake.title, authorDisplay = "수정 작가", kind = destinationNamesake.kind)

            val emissions = withTimeout(10_000) {
                repository.works
                    .distinctUntilChanged()
                    .zip(repository.observeWorkDetail(work.id).distinctUntilChanged()) { shelf, detail -> shelf to detail }
                    .onEach { (_, detail) ->
                        if (detail == before) {
                            repository.updateWorkInfo(
                                work.id,
                                work.edit(title = "  수정 제목  ", author = updated.authorDisplay, kind = updated.kind),
                            )
                        }
                    }.take(2)
                    .toList()
            }

            assertEquals(
                listOf(
                    listOf(destinationNamesake, namesake, work) to before,
                    listOf(destinationNamesake, namesake, updated) to before.copy(work = updated),
                ),
                emissions,
            )
        }

    @Test
    fun editsTitleOnlyWorkAtLengthLimitsAndClearsAnAuthor() =
        runBlocking {
            val work = Work(5, "제목만 등록", "UNKNOWN")
            dao.insertWork(work)
            val title = "가".repeat(500)
            val author = "나".repeat(16_000)

            val edited = work.copy(title = title, authorDisplay = author, kind = "COMIC")
            repository.updateWorkInfo(work.id, work.edit(title = title, author = author, kind = "COMIC"))
            assertEquals(edited, dao.findWork(work.id))

            repository.updateWorkInfo(work.id, edited.edit(author = "  ", kind = "UNKNOWN"))
            assertEquals(WorkDetailRecord(work.copy(title = title), emptyList()), repository.observeWorkDetail(work.id).first())
        }

    @Test
    fun rejectsInvalidWorkInfoAndMissingWorkWithoutModifyingTheLibrary() =
        runBlocking {
            val original = Work(1, "이전 제목", "COMIC", "기존 작가")
            dao.insertWork(original)
            val requested = original.copy(title = "새 제목", authorDisplay = "새 작가", kind = "LIGHT_NOVEL")
            val invalidRequests = listOf(
                requested.copy(title = "   "),
                requested.copy(title = "가".repeat(501)),
                requested.copy(authorDisplay = "가".repeat(16_001)),
                requested.copy(kind = "INVALID"),
                requested.copy(id = 99),
            )
            for (invalid in invalidRequests) {
                assertInputRejected {
                    repository.updateWorkInfo(
                        invalid.id,
                        original.edit(invalid.title, invalid.authorDisplay, invalid.kind),
                    )
                }
                assertEquals(listOf(original), repository.works.first())
            }
        }

    @Test
    fun replacingCoverReleasesItOnlyAfterTheLastWorkStopsUsingIt() =
        runBlocking {
            val sharedCover = "00000000-0000-4000-8000-000000000001.jpg"
            val newCover = "00000000-0000-4000-8000-000000000002.jpg"
            val work = Work(1, "동명 작품", "COMIC", coverFileName = sharedCover)
            val namesake = work.copy(id = 2)
            dao.insertWork(work)
            dao.insertWork(namesake)

            assertInputRejected { repository.updateWorkInfo(work.id, work.edit(title = "잘못된 변경", kind = "UNKNOWN"), "../cover.jpg") }
            assertEquals(work, dao.findWork(work.id))
            val edited = work.copy(title = "수정 제목", authorDisplay = "수정 작가", kind = "LIGHT_NOVEL", coverFileName = newCover)
            assertNull(repository.updateWorkInfo(work.id, work.edit(edited.title, edited.authorDisplay, edited.kind), newCover))
            assertEquals(edited, dao.findWork(work.id))
            assertEquals(namesake, dao.findWork(namesake.id))

            assertNull(repository.updateWorkInfo(namesake.id, namesake.edit()))
            assertEquals(namesake, dao.findWork(namesake.id))
            assertNull(repository.updateWorkInfo(namesake.id, namesake.edit(), sharedCover))
            assertEquals(sharedCover, repository.updateWorkInfo(namesake.id, namesake.edit(), newCover))
            assertEquals(newCover, dao.findWork(namesake.id)?.coverFileName)
        }

    @Test
    fun independentEditsMergeAndClearingAnAuthorDoesNotRevertTheNewTitle() =
        runBlocking {
            val original = Work(1, "원제", "COMIC", "작가")
            dao.insertWork(original)
            repository.updateWorkInfo(original.id, original.edit(author = "새 작가"))
            repository.updateWorkInfo(original.id, original.edit(title = "새 제목"))
            val edited = original.copy(title = "새 제목", authorDisplay = "새 작가")
            assertEquals(edited, dao.findWork(original.id))

            repository.updateWorkInfo(original.id, original.edit(author = "새 작가"))
            assertInputRejected { repository.updateWorkInfo(original.id, original.edit(author = "다른 작가", kind = "LIGHT_NOVEL")) }
            assertEquals(edited, dao.findWork(original.id))
            repository.updateWorkInfo(original.id, original.copy(authorDisplay = "새 작가").edit(author = null))
            assertEquals(edited.copy(authorDisplay = null), dao.findWork(original.id))
        }

    @Test
    fun concurrentReplacementsReleaseOnlyTheOriginalCoverAndPreserveTheWinningEdit() =
        runBlocking {
            val oldCover = "00000000-0000-4000-8000-000000000001.jpg"
            val work = Work(1, "동시 수정", "COMIC", coverFileName = oldCover)
            dao.insertWork(work)
            val edits = mapOf(
                "첫 번째 편집" to "00000000-0000-4000-8000-000000000002.jpg",
                "두 번째 편집" to "00000000-0000-4000-8000-000000000003.jpg",
            )
            val results = edits
                .map { (title, cover) ->
                    async { runCatching { repository.updateWorkInfo(work.id, work.edit(title = title), cover) } }
                }.awaitAll()

            val saved = requireNotNull(dao.findWork(work.id))
            assertEquals(edits.getValue(saved.title), saved.coverFileName)
            assertEquals(oldCover, results.single { it.isSuccess }.getOrThrow())
            assertTrue(results.single { it.isFailure }.exceptionOrNull() is IllegalArgumentException)
            val losingCover = edits.values.single { it != saved.coverFileName }
            assertInputRejected { repository.updateWorkInfo(work.id, work.edit(kind = "LIGHT_NOVEL"), losingCover) }
            assertEquals(saved, dao.findWork(work.id))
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
            val otherEditionId = dao.insertEdition(Edition(workId = otherWorkId, unit = EditionUnit.VOLUME))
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

            val legacy = Edition(id = 5, workId = work.id)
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
    fun nextHoldingRejectsStaleNumbersAcrossPlatformsAndUndoChecksTheExactRow() =
        runBlocking {
            val work = dao.insertWork(Work(title = "다음 화", kind = "COMIC"))
            val edition = dao.insertEdition(Edition(workId = work, unit = EditionUnit.EPISODE))
            val volume = dao.insertEdition(Edition(workId = work, unit = EditionUnit.VOLUME))
            val ridi = dao.insertLink(PlatformLink(editionId = edition, platform = "RIDI"))
            val series = dao.insertLink(PlatformLink(editionId = edition, platform = "NAVER_SERIES"))
            val book = dao.insertLink(PlatformLink(editionId = volume, platform = "RIDI"))
            repository.addHoldingRange(work, edition, ridi, 42L..42L)
            repository.addHoldingRange(work, edition, series, 1L..28L)
            repository.addNextHolding(work, volume, book, 1)
            val first = repository.addNextHolding(work, edition, series, 43)
            val stale = runCatching { repository.addNextHolding(work, edition, ridi, 43) }
            assertTrue(stale.exceptionOrNull() is IllegalArgumentException)
            assertEquals(listOf(42L), dao.findHoldingRanges(edition, "RIDI").map { it.endNumber })
            repository.undoNextHolding(work, edition, series, first, 43)
            assertEquals(listOf(28L), dao.findHoldingRanges(edition, "NAVER_SERIES").map { it.endNumber })

            val added = repository.addNextHolding(work, edition, series, 43)
            repository.updateHoldingRange(work, edition, series, mapOf(added to 43L..43L), 43L..44L)
            val edited = runCatching { repository.undoNextHolding(work, edition, series, added, 43) }
            assertTrue(edited.exceptionOrNull() is IllegalArgumentException)
            assertEquals(44L, dao.findHoldingRanges(edition, "NAVER_SERIES").single { it.id == added }.endNumber)
        }

    @Test
    fun correctsTheLatestRangeAloneAndThenEditsAdjacentRangesAsOne() =
        runBlocking {
            val work = dao.insertWork(Work(title = "범위 정정", kind = "COMIC"))
            val edition = dao.insertEdition(Edition(workId = work, unit = EditionUnit.VOLUME))
            val url = "https://ridibooks.com/books/42"
            val firstId = requireNotNull(repository.addPlatform(work, EditionUnit.VOLUME, Platform.RIDI, url, 1L..3L))
            val link = requireNotNull(dao.findLink(edition, url)).id
            val recentId = repository.addHoldingRange(work, edition, link, 4L..8L)
            val seriesId = requireNotNull(repository.addPlatform(work, EditionUnit.VOLUME, Platform.NAVER_SERIES, "", 1L..12L))
            val episodeId = requireNotNull(repository.addPlatform(work, EditionUnit.EPISODE, Platform.RIDI, "", 1L..12L))
            assertNull(repository.addPlatform(work, EditionUnit.VOLUME, Platform.KAKAO_PAGE, "https://page.kakao.com/content/42", null))

            suspend fun ridiRanges() = dao.findHoldingRanges(edition, "RIDI").associate { it.id to it.startNumber..it.endNumber }
            val originals = mapOf(firstId to 1L..3L, recentId to 4L..8L)
            assertEquals(originals, ridiRanges())
            repository.updateHoldingRange(work, edition, link, originals, 1L..8L)
            assertEquals(originals, ridiRanges())
            repository.updateHoldingRange(work, edition, link, mapOf(recentId to 4L..8L), 4L..6L, recentRangeId = recentId)
            assertEquals(mapOf(firstId to 1L..3L, recentId to 4L..6L), ridiRanges())
            repository.updateHoldingRange(work, edition, link, ridiRanges(), 2L..9L)
            assertEquals(mapOf(firstId to 2L..9L), ridiRanges())
            assertEquals(link, dao.findLink(edition, url)?.id)
            val episode = requireNotNull(dao.findEditionId(work, EditionUnit.EPISODE))
            val seriesRange = dao.findHoldingRanges(edition, "NAVER_SERIES").single()
            val episodeRange = dao.findHoldingRanges(episode, "RIDI").single()
            assertEquals(seriesId to 1L..12L, seriesRange.id to seriesRange.startNumber..seriesRange.endNumber)
            assertEquals(episodeId to 1L..12L, episodeRange.id to episodeRange.startNumber..episodeRange.endNumber)
        }

    @Test
    fun rejectsAGroupsOldSnapshotWhenAnotherWriterAddsAnAdjacentRange() =
        runBlocking {
            val work = dao.insertWork(Work(title = "묶음 갱신", kind = "COMIC"))
            val edition = dao.insertEdition(Edition(workId = work, unit = EditionUnit.VOLUME))
            val link = dao.insertLink(PlatformLink(editionId = edition, platform = "RIDI"))
            val first = repository.addHoldingRange(work, edition, link, 1L..3L)
            val second = repository.addHoldingRange(work, edition, link, 4L..8L)
            val originals = mapOf(first to 1L..3L, second to 4L..8L)
            val otherWriter = LibraryRepositoryImpl(database)
            val added = otherWriter.addHoldingRange(work, edition, link, 9L..10L)
            val updated = originals + (added to 9L..10L)

            suspend fun storedRanges() = dao.findHoldingRanges(edition, "RIDI").associate { it.id to it.startNumber..it.endNumber }
            assertEquals(updated, storedRanges())

            assertInputRejected { repository.updateHoldingRange(work, edition, link, originals, 1L..6L) }
            assertInputRejected { repository.updateHoldingRange(work, edition, link, updated, 1L..6L, recentRangeId = added) }
            assertEquals(updated, storedRanges())

            repository.updateHoldingRange(work, edition, link, originals, 1L..6L, recentRangeId = added)
            assertEquals(mapOf(first to 1L..6L, added to 9L..10L), storedRanges())
        }

    @Test
    fun rejectsStaleDisconnectedAndForeignRangeSelectionsAndOverlapsWithoutWriting() =
        runBlocking {
            val work = dao.insertWork(Work(title = "범위 검증", kind = "COMIC"))
            val edition = dao.insertEdition(Edition(workId = work, unit = EditionUnit.VOLUME))
            val link = dao.insertLink(PlatformLink(editionId = edition, platform = "RIDI"))
            val otherLink = dao.insertLink(PlatformLink(editionId = edition, platform = "RIDI"))
            val first = repository.addHoldingRange(work, edition, link, 1L..3L)
            val recent = repository.addHoldingRange(work, edition, link, 4L..8L)
            val distant = repository.addHoldingRange(work, edition, link, 11L..12L)
            val other = repository.addHoldingRange(work, edition, otherLink, 9L..10L)
            val before = repository.observeWorkDetail(work).first()
            val invalidEdits = listOf(
                emptyMap<Long, LongRange>() to 2L..3L,
                mapOf(first to 1L..2L) to 2L..3L,
                mapOf(first to 1L..3L, -1L to 4L..8L) to 2L..3L,
                mapOf(first to 1L..3L, distant to 11L..12L) to 2L..3L,
                mapOf(other to 9L..10L) to 13L..14L,
                mapOf(recent to 4L..8L) to 3L..7L,
                mapOf(recent to 4L..8L) to 7L..9L,
                mapOf(recent to 4L..8L) to 0L..3L,
                mapOf(recent to 4L..8L) to 8L..5L,
            )
            for ((originals, replacement) in invalidEdits) {
                assertInputRejected { repository.updateHoldingRange(work, edition, link, originals, replacement, recentRangeId = recent) }
            }
            assertInputRejected { repository.updateHoldingRange(-1, edition, link, mapOf(first to 1L..3L), 2L..3L) }
            assertEquals(before, repository.observeWorkDetail(work).first())
        }

    @Test
    fun rollsBackTheWholeGroupedCorrectionWhenAnOriginalCannotBeRemoved() =
        runBlocking {
            val work = dao.insertWork(Work(title = "수정 롤백", kind = "COMIC"))
            val edition = dao.insertEdition(Edition(workId = work, unit = EditionUnit.VOLUME))
            val link = dao.insertLink(PlatformLink(editionId = edition, platform = "RIDI"))
            val first = repository.addHoldingRange(work, edition, link, 1L..3L)
            val recent = repository.addHoldingRange(work, edition, link, 4L..8L)
            val originals = mapOf(first to 1L..3L, recent to 4L..8L)
            val before = repository.observeWorkDetail(work).first()
            database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER reject_range_delete BEFORE DELETE ON holding_ranges BEGIN SELECT RAISE(ABORT, 'delete failed'); END",
            )

            val failed = runCatching { repository.updateHoldingRange(work, edition, link, originals, 1L..6L) }

            assertTrue(failed.exceptionOrNull() is SQLiteConstraintException)
            assertEquals(before, repository.observeWorkDetail(work).first())
        }

    @Test
    fun checksRangesAcrossLinksOfTheSamePlatformAndAddsToTheSelectedUrlLessLink() =
        runBlocking {
            val workId = dao.insertWork(Work(title = "플랫폼 선택", kind = "COMIC"))
            val editionId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.EPISODE))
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
    fun savesOnlyTheFirstRangeOnTheExistingLink() =
        runBlocking {
            val workId = dao.insertWork(Work(title = "첫 범위", kind = "COMIC"))
            val editionId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val link = PlatformLink(editionId = editionId, platform = "RIDI", url = "https://ridibooks.com/books/11")
            val linkId = dao.insertLink(link)

            val saved = repository.addFirstHoldingRange(workId, editionId, linkId, 2L..4L, unit = null)
            assertEquals(editionId, saved.editionId)
            assertEquals(link.copy(id = linkId), dao.findWorkLink(workId, editionId, linkId))
            assertInputRejected { repository.addFirstHoldingRange(workId, editionId, linkId, 6L..7L, unit = null) }
            assertEquals(listOf(HoldingRange(saved.rangeId, linkId, 2L, 4L)), dao.findHoldingRanges(editionId, "RIDI"))
        }

    @Test
    fun movesOnlyTheSelectedUnspecifiedLinkAndAddsItsFirstRangeAtomically() =
        runBlocking {
            val workId = dao.insertWork(Work(title = "단위 선택", kind = "COMIC"))
            val unspecifiedId = dao.insertEdition(Edition(workId = workId))
            val volumeId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val link = PlatformLink(
                editionId = unspecifiedId,
                platform = "RIDI",
                url = "https://link.ridi.com/work",
                rawInput = "공유 원문",
                finalUrl = "https://ridibooks.com/books/12",
            )
            val linkId = dao.insertLink(link)
            val otherId = dao.insertLink(link.copy(url = "https://ridibooks.com/books/13"))
            val volumeLinkId = dao.insertLink(PlatformLink(editionId = volumeId, platform = "RIDI"))
            dao.insertHoldingRange(HoldingRange(platformLinkId = volumeLinkId, startNumber = 1L, endNumber = 3L))
            val before = repository.observeWorkDetail(workId).first()
            assertInputRejected { repository.addFirstHoldingRange(workId, unspecifiedId, linkId, 4L..5L, unit = null) }
            assertInputRejected { repository.addFirstHoldingRange(workId, unspecifiedId, linkId, 3L..5L, unit = EditionUnit.VOLUME) }
            assertEquals(before, repository.observeWorkDetail(workId).first())

            val saved = repository.addFirstHoldingRange(workId, unspecifiedId, linkId, 4L..5L, unit = EditionUnit.VOLUME)
            assertEquals(volumeId, saved.editionId)
            assertEquals(link.copy(id = linkId, editionId = volumeId), dao.findWorkLink(workId, volumeId, linkId))
            assertTrue(dao.findWorkLink(workId, unspecifiedId, otherId) != null)
            val savedRange = dao.findHoldingRanges(volumeId, "RIDI").single { it.id == saved.rangeId }
            assertEquals(HoldingRange(saved.rangeId, linkId, 4L, 5L), savedRange)

            val episode = repository.addFirstHoldingRange(workId, unspecifiedId, otherId, 1L..2L, unit = EditionUnit.EPISODE)
            assertEquals(episode.editionId, dao.findEditionId(workId, EditionUnit.EPISODE))
            assertNull(dao.findEdition(unspecifiedId))
        }

    @Test
    fun firstRangeWriteFailureRestoresTheUnspecifiedLinkAndItsOriginalEdition() =
        runBlocking {
            val work = dao.insertWork(Work(title = "첫 범위 실패", kind = "COMIC"))
            val unknown = dao.insertEdition(Edition(workId = work))
            val link = dao.insertLink(PlatformLink(editionId = unknown, platform = "RIDI"))
            val before = repository.observeWorkDetail(work).first()
            val sql = database.openHelper.writableDatabase
            sql.execSQL("CREATE TRIGGER reject_range BEFORE INSERT ON holding_ranges BEGIN SELECT RAISE(ABORT, 'range failed'); END")
            val failure = runCatching {
                repository.addFirstHoldingRange(
                    work,
                    unknown,
                    link,
                    7L..9L,
                    EditionUnit.EPISODE,
                )
            }.exceptionOrNull()
            assertTrue(failure is SQLiteConstraintException)
            assertEquals(before, repository.observeWorkDetail(work).first())

            sql.execSQL("DROP TRIGGER reject_range")
            val saved = repository.addFirstHoldingRange(work, unknown, link, 7L..9L, EditionUnit.EPISODE)
            assertEquals(listOf(HoldingRange(saved.rangeId, link, 7, 9)), dao.findHoldingRanges(saved.editionId, "RIDI"))
        }

    @Test
    fun rejectsInvalidRangesMismatchedIdsAndUnspecifiedEditionUnits() =
        runBlocking {
            val workId = dao.insertWork(Work(title = "단위 검증", kind = "COMIC"))
            val editionId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val linkId = dao.insertLink(PlatformLink(editionId = editionId, platform = "RIDI"))
            val otherWork = dao.insertWork(Work(title = "다른 작품", kind = "COMIC"))
            val otherEdition = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.EPISODE))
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
    fun addsPlatformsToTheirUnitAndPreservesExistingLinksAndRangesOnFailure() =
        runBlocking {
            val work = Work(id = 1, title = "작품", kind = "COMIC", authorDisplay = "작가")
            val workId = dao.insertWork(work)
            val volume = EditionUnit.VOLUME
            val episode = EditionUnit.EPISODE
            dao.insertEdition(Edition(workId = workId))
            val url = "https://ridibooks.com/books/100?from=share"
            val input = "공유 제목\n$url"
            repository.addPlatform(workId, volume, Platform.RIDI, url, 1L..10L)
            repository.addPlatform(workId, episode, Platform.RIDI, input, 1L..3L)
            repository.addPlatform(workId, episode, Platform.NAVER_SERIES, "", 1L..3L)
            repository.addPlatform(workId, episode, Platform.RIDI, "https://ridibooks.com/books/101", null)
            repository.addPlatform(workId, null, Platform.RIDI, url, null)

            val before = requireNotNull(repository.observeWorkDetail(workId).first())
            val editions = before.editions.associateBy { it.edition.unit }
            assertEquals(work, before.work)
            assertEquals(
                10L,
                editions
                    .getValue(volume)
                    .holdings
                    .single()
                    .ranges
                    .single()
                    .endNumber,
            )
            val holdings = editions.getValue(episode).holdings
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
            assertEquals(input, dao.findLink(editions.getValue(episode).edition.id, url)?.rawInput)
            assertTrue(
                editions
                    .getValue(null)
                    .holdings
                    .single()
                    .ranges
                    .isEmpty(),
            )

            assertInputRejected { repository.addPlatform(workId, episode, Platform.RIDI, url, 4L..6L) }
            assertInputRejected { repository.addPlatform(workId, episode, Platform.RIDI, "", 3L..4L) }
            assertInputRejected { repository.addPlatform(workId, episode, Platform.KAKAO_PAGE, url, null) }
            assertInputRejected { repository.addPlatform(workId, episode, Platform.NAVER_SERIES, "", null) }
            assertInputRejected { repository.addPlatform(workId, episode, Platform.NAVER_SERIES, "", 0L..1L) }
            assertInputRejected { repository.addPlatform(workId, null, Platform.RIDI, "", 1L..1L) }
            assertInputRejected { repository.addPlatform(0L, episode, Platform.RIDI, "", 4L..6L) }
            assertEquals(before, repository.observeWorkDetail(workId).first())
        }

    @Test
    fun addsPlatformToTheOnlyExistingEditionOfTheSelectedUnit() =
        runBlocking {
            val workId = dao.insertWork(Work(title = "작품", kind = "COMIC"))
            val volumeId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
            val episodeId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.EPISODE))
            val url = "https://ridibooks.com/books/100"
            repository.addPlatform(workId, EditionUnit.VOLUME, Platform.RIDI, url, 1L..3L)
            val before = requireNotNull(repository.observeWorkDetail(workId).first())

            repository.addPlatform(workId, EditionUnit.EPISODE, Platform.RIDI, url, 1L..3L)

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
                repository.addPlatform(workId, EditionUnit.EPISODE, Platform.KAKAO_PAGE, url, 1L..3L)
            }
            assertInputRejected { repository.addPlatform(workId, null, Platform.RIDI, url, null) }
            assertEquals(before, details.first())

            repository.addPlatform(workId, EditionUnit.EPISODE, Platform.RIDI, url, 1L..3L)
            assertInputRejected {
                repository.addPlatform(workId, EditionUnit.EPISODE, Platform.RIDI, url, 4L..6L)
            }
            repository.addPlatform(workId, EditionUnit.EPISODE, Platform.RIDI, "", 4L..6L)

            val editions = requireNotNull(details.first()).editions
            assertEquals(2, editions.size)
            assertEquals(before.editions.single(), editions.single { it.edition.id == volumeId })
            val episode = editions.single { it.edition.unit == EditionUnit.EPISODE }
            assertEquals(
                mapOf(url to listOf(1L..3L), null to listOf(4L..6L)),
                episode.holdings.associate { link -> link.url to link.ranges.map { it.startNumber..it.endNumber } },
            )
        }

    private fun Work.edit(
        title: String = this.title,
        author: String? = authorDisplay,
        kind: String = this.kind,
    ) = WorkInfoEdit(
        title = changedWorkField(this.title, title),
        authorDisplay = changedWorkField(authorDisplay, author),
        kind = changedWorkField(this.kind, kind),
        originalCoverFileName = coverFileName,
    )

    private suspend fun assertInputRejected(write: suspend () -> Unit) {
        assertTrue(runCatching { write() }.exceptionOrNull() is IllegalArgumentException)
    }
}
