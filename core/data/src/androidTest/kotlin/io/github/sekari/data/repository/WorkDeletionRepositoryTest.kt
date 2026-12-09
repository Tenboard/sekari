package io.github.sekari.data.repository

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.Work
import io.github.sekari.data.WorkMergeCommit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WorkDeletionRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
    private val covers = CoverStorage(context)
    private val repository = WorkDeletionRepositoryImpl(db, covers)
    private val dao = db.dao()
    private val history = ReadingHistoryRepositoryImpl(db)

    @After
    fun close() = db.close()

    @Test
    fun deleteRollsBackOnFailureAndRetryRemovesOnlySelectedWorksAndUnusedCovers() =
        runBlocking {
            val shared = requireNotNull(covers.savedFileFor("${UUID.randomUUID()}.jpg"))
            val exclusive = requireNotNull(covers.savedFileFor("${UUID.randomUUID()}.jpg"))
            val replaced = requireNotNull(covers.savedFileFor("${UUID.randomUUID()}.jpg"))
            try {
                shared.parentFile?.mkdirs()
                shared.writeText("shared")
                exclusive.writeText("exclusive")
                replaced.writeText("replaced")
                val keep = seed(shared.name)
                val first = seed(shared.name)
                val second = seed(replaced.name)
                val selected = setOf(first, second)
                val visits = listOf(keep, first, second).map { id ->
                    ReadingHistoryEntry(
                        id,
                        "같은 제목",
                        platform = "RIDI",
                        url = "https://ridibooks.com/books/$id",
                        selectionLabel = "1~5권",
                        openedAt = id,
                        openOrder = id,
                    )
                }
                visits.forEach { history.record(it) }
                dao.updateWork(requireNotNull(dao.findWork(second)).copy(coverFileName = exclusive.name))
                db.workMergeDao().insertCommit(WorkMergeCommit("previous", second, 10L))
                val before = listOf(keep, first, second).associateWith { dao.observeWorkDetail(it).first() }
                val sql = db.openHelper.writableDatabase
                sql.execSQL(
                    "CREATE TRIGGER stop_delete BEFORE DELETE ON works WHEN OLD.id = $second BEGIN SELECT RAISE(ABORT, 'stop'); END",
                )
                try {
                    repository.deleteWorks(selected, deleteHistory = true)
                    fail("Expected deletion to roll back")
                } catch (_: SQLiteConstraintException) {
                    for ((id, detail) in before) assertEquals(detail, dao.observeWorkDetail(id).first())
                    assertEquals(3, dao.observeLatestVisitPerWork().first().size)
                    assertTrue(replaced.exists())
                    assertTrue(exclusive.exists())
                    assertTrue(shared.exists())
                }
                sql.execSQL("DROP TRIGGER stop_delete")
                assertEquals(2, repository.deleteWorks(selected, deleteHistory = true))
                // A previously started launch finishing after deletion cannot resurrect the visit.
                history.record(visits.last().copy(openedAt = 100))
                assertEquals(listOf(keep), dao.observeLatestVisitPerWork().first().map { it.entry.workId })
                assertNull(dao.observeWorkDetail(first).first())
                assertNull(dao.observeWorkDetail(second).first())
                assertNull(db.workMergeDao().commit("previous"))
                assertEquals(before.getValue(keep), dao.observeWorkDetail(keep).first())
                assertFalse(exclusive.exists())
                assertFalse(replaced.exists())
                assertTrue(shared.exists())
                assertEquals(0, repository.deleteWorks(selected, deleteHistory = true))

                assertEquals(1, repository.deleteWorks(setOf(keep), deleteHistory = false))
                assertEquals(0, repository.deleteWorks(setOf(keep), deleteHistory = true))
                val retained = dao.observeLatestVisitPerWork().first().single()
                assertEquals(visits.first().copy(coverFileName = shared.name), retained.entry)
                assertTrue(retained.removedFromLibrary)
                assertTrue(shared.exists())
            } finally {
                shared.delete()
                exclusive.delete()
                replaced.delete()
            }
        }

    @Test
    fun deletingOneThousandWorksRollsBackTheFirstChunkWhenTheLastWorkFails() =
        runBlocking {
            val workIds = db.withTransaction {
                List(1_000) { index -> dao.insertWork(Work(title = "작품 $index", kind = "COMIC")) }
            }
            db.openHelper.writableDatabase.execSQL(
                """
                CREATE TRIGGER fail_last_work BEFORE DELETE ON works
                WHEN OLD.id = ${workIds.last()} AND (SELECT COUNT(*) FROM works) = 1
                BEGIN
                    SELECT RAISE(ABORT, 'last work deletion failed');
                END
                """.trimIndent(),
            )

            val selected = workIds.toSet()
            try {
                repository.deleteWorks(selected, deleteHistory = false)
                fail("Expected the last work deletion to fail")
            } catch (error: SQLiteConstraintException) {
                assertTrue(error.message.orEmpty().contains("last work deletion failed"))
            }
            val remainingWorks = dao.observeWorks().first()
            assertEquals(selected, remainingWorks.map { it.id }.toSet())
        }

    private suspend fun seed(cover: String): Long {
        val id = dao.insertWork(Work(title = "같은 제목", kind = "COMIC", coverFileName = cover))
        for (unit in listOf(EditionUnit.VOLUME, EditionUnit.EPISODE, null)) {
            val edition = dao.insertEdition(Edition(workId = id, unit = unit))
            val link = dao.insertLink(PlatformLink(editionId = edition, platform = "RIDI", url = "https://ridibooks.com/books/100"))
            dao.insertHoldingRange(HoldingRange(platformLinkId = link, startNumber = 1, endNumber = 5))
        }
        return id
    }
}
