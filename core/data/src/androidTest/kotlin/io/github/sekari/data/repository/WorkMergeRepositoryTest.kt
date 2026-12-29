package io.github.sekari.data.repository

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.ReadingHistoryItem
import io.github.sekari.data.Work
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WorkMergeRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "work-merge-${UUID.randomUUID()}.db"
    private val covers = CoverStorage(context)
    private var database = openDatabase()
    private val dao get() = database.dao()
    private val merge get() = WorkMergeRepositoryImpl(database, covers)

    @After
    fun closeDatabase() {
        database.close()
        context.deleteDatabase(name)
    }

    @Test
    fun finalWorkKeepsTheLatestLaunchEvenWhenHistoryChangesAfterThePreview() =
        runBlocking {
            suspend fun check(
                keptOrder: Long?,
                movedOrder: Long?,
                movedWins: Boolean,
            ) {
                val pair = seed()
                val kept = pair.snapshot.works.single { it.id == pair.secondId }
                val keptVisit = keptOrder?.let { volumeVisit(kept.id, openedAt = 200, openOrder = it) }
                val movedVisit = movedOrder?.let {
                    volumeVisit(pair.firstId, openedAt = 100, openOrder = it)
                        .copy(platform = "NAVER_SERIES", url = SERIES_URL, selectionLabel = null)
                }
                listOfNotNull(keptVisit, movedVisit).forEach { dao.upsertHistory(it) }
                val choice = MergeChoice(kept.id, authorWorkId = kept.id)
                merge.merge("history-${kept.id}", pair, choice)

                val winner = if (movedWins) movedVisit else keptVisit
                assertEquals(winner?.copy(workId = kept.id, title = kept.title), dao.findHistory(kept.id))
                assertNull(dao.findHistory(pair.firstId))
            }
            check(100, 200, movedWins = true)
            check(200, 100, movedWins = false)
            check(100, 100, movedWins = false)
            check(null, 100, movedWins = true)
            check(100, null, movedWins = false)
            check(null, null, movedWins = false)
        }

    @Test
    fun delayedLaunchFollowsTwoMergesAndOnlyANewerLaunchReplacesTheKeptVisit() =
        runBlocking {
            val pair = seed()
            val lastId = dao.insertWork(Work(title = "최종 작품", kind = "COMIC"))
            val keptVisit = volumeVisit(lastId, 200).copy(title = "최종 작품")
            val delayed = volumeVisit(pair.firstId, openedAt = 100, openOrder = 300)
                .copy(platform = "NAVER_SERIES", url = SERIES_URL, selectionLabel = "3~7권")
            dao.upsertHistory(keptVisit)
            merge.merge("first", pair, MergeChoice(pair.secondId, authorWorkId = pair.firstId))
            merge.merge("second", merge.pair(pair.secondId, lastId), MergeChoice(lastId))
            database.close()
            database = openDatabase()

            val history = ReadingHistoryRepositoryImpl(database)
            history.record(delayed.copy(openedAt = 300, openOrder = 100))
            history.record(delayed.copy(openOrder = keptVisit.openOrder))
            assertEquals(listOf(keptVisit), history.observeLatestVisitPerWork().first().map { it.entry })
            history.record(delayed)
            val finalVisit = delayed.copy(workId = lastId, title = "최종 작품")
            assertEquals(listOf(ReadingHistoryItem(finalVisit, removedFromLibrary = false)), history.observeLatestVisitPerWork().first())
        }

    @Test
    fun deletingTheFinalWorkRemovesOnlyItsMergeChain() =
        runBlocking {
            val pair = seed()
            val finalId = dao.insertWork(Work(title = "최종 작품", kind = "COMIC"))
            val other = seed()
            merge.merge("first", pair, MergeChoice(pair.secondId, authorWorkId = pair.firstId))
            merge.merge("second", merge.pair(pair.secondId, finalId), MergeChoice(finalId))
            merge.merge("other", other, MergeChoice(other.secondId, authorWorkId = other.firstId))

            val deletion = WorkDeletionRepositoryImpl(database, covers)
            assertEquals(1, deletion.deleteWorks(setOf(finalId), deleteHistory = false))

            assertNull(merge.completedWorkId("first"))
            assertNull(merge.completedWorkId("second"))
            assertEquals(other.secondId, merge.completedWorkId("other"))
            assertEquals(other.secondId, database.workMergeDao().findMergedWork(other.firstId)?.id)
        }

    @Test
    fun deletingAnAlreadyMergedWorkKeepsTheChainForDelayedVisits() =
        runBlocking {
            val pair = seed()
            val finalId = dao.insertWork(Work(title = "최종 작품", kind = "COMIC"))
            merge.merge("first", pair, MergeChoice(pair.secondId, authorWorkId = pair.firstId))
            merge.merge("second", merge.pair(pair.secondId, finalId), MergeChoice(finalId))

            val deletion = WorkDeletionRepositoryImpl(database, covers)
            assertEquals(0, deletion.deleteWorks(setOf(pair.secondId), deleteHistory = true))

            val delayed = volumeVisit(pair.firstId, openedAt = 100)
            ReadingHistoryRepositoryImpl(database).record(delayed)
            assertEquals(delayed.copy(workId = finalId, title = "최종 작품"), dao.findHistory(finalId))
        }

    @Test
    fun deletingTheMergedWorkAppliesThePolicyToItsSingleHistoryRow() =
        runBlocking {
            val history = ReadingHistoryRepositoryImpl(database)
            val deletion = WorkDeletionRepositoryImpl(database, covers)
            for (deleteHistory in listOf(false, true)) {
                val pair = seed()
                val kept = pair.snapshot.works.single { it.id == pair.secondId }
                val movedVisit = volumeVisit(pair.firstId, 200)
                history.record(volumeVisit(kept.id, 100))
                history.record(movedVisit)
                merge.merge("policy-$deleteHistory", pair, MergeChoice(kept.id, authorWorkId = kept.id))
                deletion.deleteWorks(setOf(kept.id), deleteHistory)

                val expected = movedVisit.copy(workId = kept.id, title = kept.title)
                val visits = history.observeLatestVisitPerWork().first().filter { it.entry.workId in setOf(kept.id, pair.firstId) }
                if (deleteHistory) {
                    history.record(movedVisit.copy(openedAt = 300))
                    assertTrue(visits.isEmpty())
                    assertNull(dao.findHistory(pair.firstId))
                    assertNull(dao.findHistory(kept.id))
                } else {
                    assertEquals(listOf(ReadingHistoryItem(expected, removedFromLibrary = true)), visits)
                }
            }
        }

    @Test
    fun loadWorkReturnsOnlyItsRecordsAndMissingCoversFromTheComparison() =
        runBlocking {
            val (source, target) = seed().snapshot.works
            val missingCover = "${UUID.randomUUID()}.jpg"
            dao.updateWork(source.copy(coverFileName = missingCover))
            val pair = merge.pair(source.id, target.id)

            val loadedSource = requireNotNull(merge.loadWork(source.id))
            assertEquals(pair.snapshot.forWork(source.id), loadedSource.snapshot)
            assertEquals(setOf(missingCover), pair.missingCovers)
            assertEquals(pair.missingCovers, loadedSource.missingCovers)

            val loadedTarget = requireNotNull(merge.loadWork(target.id))
            assertEquals(pair.snapshot.forWork(target.id), loadedTarget.snapshot)
            assertTrue(loadedTarget.missingCovers.isEmpty())
            assertNull(merge.loadWork(-1))
        }

    @Test
    fun duplicateRequestsPreserveOriginalLinksRangesAndReturnTheSameWorkAfterReopen() =
        runBlocking {
            val pair = seed()
            val other = dao.insertWork(Work(title = "다른 작품", kind = "COMIC"))
            val otherBefore = requireNotNull(merge.loadWork(other))
            val choice = MergeChoice(pair.secondId, authorWorkId = pair.firstId)
            val results = coroutineScope {
                val one = async { merge.merge("same", pair, choice) }
                val two = async { merge.merge("same", pair, choice) }
                listOf(one.await(), two.await())
            }
            assertEquals(results[0], results[1])
            val keptId = results.first()
            assertEquals(pair.secondId, keptId)
            val merged = pair.merged(choice)
            assertEquals(merged, merge.loadWork(keptId)?.snapshot)
            assertEquals(merged.works.single(), dao.findWork(keptId))
            assertNull(dao.findWork(pair.firstId))
            val originals = pair.snapshot.links.filter { it.url == SHARED_URL }
            val originalLinks = merged.links.filter { it.url == SHARED_URL }
            assertEquals(originals.map(PlatformLink::id), originalLinks.map(PlatformLink::id))
            assertEquals(originals.map(PlatformLink::finalUrl), originalLinks.map(PlatformLink::finalUrl))
            assertEquals(originals.map(PlatformLink::platformSource), originalLinks.map(PlatformLink::platformSource))
            assertEquals(pair.snapshot.ranges, merged.ranges)
            assertEquals(listOf("공유 첫 번째", "공유 두 번째"), originalLinks.map(PlatformLink::rawInput))
            assertEquals(listOf("HTML", "SHARED_TEXT"), originalLinks.map(PlatformLink::urlSource))
            assertEquals(listOf(EditionUnit.VOLUME, null, EditionUnit.EPISODE), merged.editions.map(Edition::unit))
            val observed = dao.observeWorkDetail(keptId).first()!!
            assertEquals(3, observed.editions.size)
            assertEquals(
                3,
                observed.editions
                    .single { it.edition.unit == EditionUnit.VOLUME }
                    .holdings.size,
            )

            database.close()
            database = openDatabase()
            assertEquals(keptId, merge.completedWorkId("same"))
            assertEquals(keptId, merge.merge("same", pair, choice))
            assertEquals(merged, merge.loadWork(keptId)?.snapshot)
            assertEquals(otherBefore, merge.loadWork(other))
            expectFailure<IllegalArgumentException> {
                merge.merge("same", merge.pair(other, keptId), MergeChoice(keptId))
            }
        }

    @Test
    fun firstRangeOnMergedUnspecifiedLinkPreservesBothMatchingLinksAndRejectsOverlap() =
        runBlocking {
            val movedWorkId = dao.insertWork(Work(title = "미지정 단위 작품", kind = "COMIC"))
            val keptWorkId = dao.insertWork(Work(title = "단행본 작품", kind = "COMIC"))
            val unspecifiedId = dao.insertEdition(Edition(workId = movedWorkId))
            val volumeId = dao.insertEdition(Edition(workId = keptWorkId, unit = EditionUnit.VOLUME))
            val unspecifiedLink = PlatformLink(
                editionId = unspecifiedId,
                platform = "RIDI",
                url = SHARED_URL,
                rawInput = "첫 번째 공유 $SHARED_URL",
            )
            val volumeLink = unspecifiedLink.copy(editionId = volumeId, rawInput = "두 번째 공유 $SHARED_URL", urlSource = "SHARED_TEXT")
            val unspecifiedLinkId = dao.insertLink(unspecifiedLink)
            val volumeLinkId = dao.insertLink(volumeLink)
            val originalRange = HoldingRange(platformLinkId = volumeLinkId, startNumber = 1, endNumber = 3)
            val originalRangeId = dao.insertHoldingRange(originalRange)

            merge.merge("first-range", merge.pair(movedWorkId, keptWorkId), MergeChoice(keptWorkId))
            val library = LibraryRepositoryImpl(database)
            val beforeEdit = library.observeWorkDetail(keptWorkId).first()
            expectFailure<IllegalArgumentException> {
                library.addFirstHoldingRange(keptWorkId, unspecifiedId, unspecifiedLinkId, 3L..5L, EditionUnit.VOLUME)
            }
            assertEquals(beforeEdit, library.observeWorkDetail(keptWorkId).first())

            val saved = library.addFirstHoldingRange(keptWorkId, unspecifiedId, unspecifiedLinkId, 4L..5L, EditionUnit.VOLUME)
            assertEquals(volumeId, saved.editionId)
            assertEquals(
                setOf(
                    unspecifiedLink.copy(id = unspecifiedLinkId, editionId = volumeId),
                    volumeLink.copy(id = volumeLinkId),
                ),
                dao.findLinks(volumeId, SHARED_URL).toSet(),
            )
            assertEquals(
                setOf(
                    originalRange.copy(id = originalRangeId),
                    HoldingRange(saved.rangeId, unspecifiedLinkId, 4L, 5L),
                ),
                dao.findHoldingRanges(volumeId, "RIDI").toSet(),
            )
        }

    @Test
    fun stalePreviewsAndWriteFailurePreserveBothWorksAndAllowRetry() =
        runBlocking {
            val original = seed()
            val range = original.snapshot.ranges.first()
            dao.updateHoldingRange(range.copy(endNumber = range.endNumber + 1))
            val choice = MergeChoice(original.secondId, authorWorkId = original.firstId)
            expectFailure<IllegalArgumentException> { merge.merge("retry", original, choice) }
            assertNull(merge.completedWorkId("retry"))

            val fresh = merge.pair(original.firstId, original.secondId)
            val movedVisit = volumeVisit(fresh.firstId, 200)
            val keptVisit = volumeVisit(fresh.secondId, 100)
            dao.upsertHistory(movedVisit)
            dao.upsertHistory(keptVisit)
            sql("CREATE TRIGGER stop_merge BEFORE DELETE ON works BEGIN SELECT RAISE(ABORT, 'merge failed'); END")
            expectFailure<SQLiteConstraintException> { merge.merge("retry", fresh, choice) }
            assertNull(merge.completedWorkId("retry"))
            assertEquals(fresh, merge.pair(original.firstId, original.secondId))
            assertEquals(movedVisit, dao.findHistory(fresh.firstId))
            assertEquals(keptVisit, dao.findHistory(fresh.secondId))
            sql("DROP TRIGGER stop_merge")
            assertEquals(fresh.secondId, merge.merge("retry", fresh, choice))
            assertEquals(fresh.merged(choice), merge.loadWork(fresh.secondId)?.snapshot)
            val newer = keptVisit.copy(
                title = fresh
                    .merged(choice)
                    .works
                    .single()
                    .title,
                openedAt = 300,
                openOrder = 300,
            )
            ReadingHistoryRepositoryImpl(database).record(newer)
            merge.merge("retry", fresh, choice)
            assertEquals(newer, dao.findHistory(fresh.secondId))
            assertNull(dao.findHistory(fresh.firstId))
        }

    @Test
    fun onlyUnreferencedCoversAreDeletedAfterCommit() =
        runBlocking {
            val original = seed()
            val files = List(4) { requireNotNull(covers.savedFileFor("${UUID.randomUUID()}.jpg")) }
            val (keptCover, sharedCover, discardedCover, oldHistoryCover) = files
            try {
                for (file in files) {
                    file.parentFile?.mkdirs()
                    file.writeText("saved cover")
                }
                val kept = requireNotNull(dao.findWork(original.secondId))
                val moved = requireNotNull(dao.findWork(original.firstId))
                dao.updateWork(kept.copy(coverFileName = sharedCover.name))
                dao.updateWork(moved.copy(coverFileName = keptCover.name))
                dao.insertWork(Work(title = "같은 표지", kind = "COMIC", coverFileName = sharedCover.name))
                val visit = volumeVisit(moved.id, 200).copy(coverFileName = oldHistoryCover.name)
                dao.upsertHistory(visit)
                val keepMovedCover = MergeChoice(kept.id, authorWorkId = kept.id, coverWorkId = moved.id)
                merge.merge("shared", merge.pair(moved.id, kept.id), keepMovedCover)
                assertTrue(keptCover.isFile && sharedCover.isFile)
                assertFalse(oldHistoryCover.exists())
                assertEquals(visit.copy(workId = kept.id, title = kept.title, coverFileName = keptCover.name), dao.findHistory(kept.id))

                val lastId = dao.insertWork(Work(title = "다른 표지", kind = "COMIC", coverFileName = discardedCover.name))
                val pair = merge.pair(lastId, kept.id)
                val choice = keepMovedCover.copy(coverWorkId = kept.id)
                sql("CREATE TRIGGER stop_commit BEFORE INSERT ON work_merge_commits BEGIN SELECT RAISE(ABORT, 'stop'); END")
                expectFailure<SQLiteConstraintException> { merge.merge("last", pair, choice) }
                assertTrue(discardedCover.isFile)
                assertEquals(pair, merge.pair(lastId, kept.id))
                sql("DROP TRIGGER stop_commit")
                merge.merge("last", pair, choice)
                assertTrue(keptCover.isFile && sharedCover.isFile)
                assertFalse(discardedCover.exists())
            } finally {
                files.forEach { it.delete() }
            }
        }

    private suspend fun seed(): MergePair {
        val first = dao.insertWork(Work(title = "처음 제목", kind = "COMIC", authorDisplay = "첫 작가"))
        val second = dao.insertWork(Work(title = "상대 제목", kind = "COMIC", authorDisplay = "다른 작가"))
        val volumeA = dao.insertEdition(Edition(workId = first, unit = EditionUnit.VOLUME))
        val volumeB = dao.insertEdition(Edition(workId = second, unit = EditionUnit.VOLUME))
        dao.insertEdition(Edition(workId = first, unit = null))
        val episodes = dao.insertEdition(Edition(workId = first, unit = EditionUnit.EPISODE))
        val firstLink = dao.insertLink(
            PlatformLink(
                editionId = volumeA,
                platform = "RIDI",
                url = SHARED_URL,
                rawInput = "공유 첫 번째",
                urlSource = "HTML",
                platformSource = "USER",
                finalUrl = "https://ridibooks.com/books/101",
            ),
        )
        val secondLink = dao.insertLink(
            PlatformLink(
                editionId = volumeB,
                platform = "RIDI",
                url = SHARED_URL,
                rawInput = "공유 두 번째",
                urlSource = "SHARED_TEXT",
                platformSource = "URL",
                finalUrl = "https://ridibooks.com/books/202",
            ),
        )
        val noLink = dao.insertLink(PlatformLink(editionId = volumeB, platform = "RIDI"))
        dao.insertLink(
            PlatformLink(editionId = episodes, platform = "NAVER_SERIES", url = "https://series.naver.com/comic/detail.series?productNo=1"),
        )
        dao.insertHoldingRange(HoldingRange(platformLinkId = firstLink, startNumber = 1, endNumber = 3))
        dao.insertHoldingRange(HoldingRange(platformLinkId = secondLink, startNumber = 3, endNumber = 6))
        dao.insertHoldingRange(HoldingRange(platformLinkId = noLink, startNumber = 8, endNumber = 8))
        return merge.pair(first, second)
    }

    private fun openDatabase() = Room.databaseBuilder(context, LibraryDatabase::class.java, name).build()

    private fun volumeVisit(
        workId: Long,
        openedAt: Long,
        openOrder: Long = openedAt,
    ) = ReadingHistoryEntry(
        workId = workId,
        title = "합치기 전 제목",
        platform = "RIDI",
        url = "https://ridibooks.com/books/202",
        selectionLabel = "4~10권",
        openedAt = openedAt,
        openOrder = openOrder,
    )

    private fun sql(statement: String) = database.openHelper.writableDatabase.execSQL(statement)

    private suspend inline fun <reified T : Exception> expectFailure(crossinline action: suspend () -> Unit) {
        val failure = runCatching { action() }.exceptionOrNull()
        assertTrue("Expected ${T::class.java.simpleName}, was $failure", failure is T)
    }

    private companion object {
        const val SHARED_URL = "https://naver.me/shared"
        const val SERIES_URL = "https://series.naver.com/comic/detail.series?productNo=1"
    }
}
