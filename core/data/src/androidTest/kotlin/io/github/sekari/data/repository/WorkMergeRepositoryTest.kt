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
            sql("CREATE TRIGGER stop_merge BEFORE DELETE ON works BEGIN SELECT RAISE(ABORT, 'merge failed'); END")
            expectFailure<SQLiteConstraintException> { merge.merge("retry", fresh, choice) }
            assertNull(merge.completedWorkId("retry"))
            assertEquals(fresh, merge.pair(original.firstId, original.secondId))
            sql("DROP TRIGGER stop_merge")
            assertEquals(fresh.secondId, merge.merge("retry", fresh, choice))
            assertEquals(fresh.merged(choice), merge.loadWork(fresh.secondId)?.snapshot)
        }

    @Test
    fun onlyUnreferencedCoversAreDeletedAfterCommit() =
        runBlocking {
            val original = seed()
            val files = List(3) { requireNotNull(covers.savedFileFor("${UUID.randomUUID()}.jpg")) }
            val (keptCover, sharedCover, discardedCover) = files
            try {
                for (file in files) {
                    file.parentFile?.mkdirs()
                    file.writeText("saved cover")
                }
                val kept = requireNotNull(dao.findWork(original.secondId))
                val moved = requireNotNull(dao.findWork(original.firstId))
                dao.updateWork(kept.copy(coverFileName = keptCover.name))
                dao.updateWork(moved.copy(coverFileName = sharedCover.name))
                dao.insertWork(Work(title = "같은 표지", kind = "COMIC", coverFileName = sharedCover.name))
                val choice = MergeChoice(kept.id, authorWorkId = kept.id, coverWorkId = kept.id)
                merge.merge("shared", merge.pair(moved.id, kept.id), choice)
                assertTrue(keptCover.isFile && sharedCover.isFile)

                val lastId = dao.insertWork(Work(title = "다른 표지", kind = "COMIC", coverFileName = discardedCover.name))
                val pair = merge.pair(lastId, kept.id)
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

    private fun sql(statement: String) = database.openHelper.writableDatabase.execSQL(statement)

    private suspend inline fun <reified T : Exception> expectFailure(crossinline action: suspend () -> Unit) {
        val failure = runCatching { action() }.exceptionOrNull()
        assertTrue("Expected ${T::class.java.simpleName}, was $failure", failure is T)
    }

    private companion object {
        const val SHARED_URL = "https://naver.me/shared"
    }
}
