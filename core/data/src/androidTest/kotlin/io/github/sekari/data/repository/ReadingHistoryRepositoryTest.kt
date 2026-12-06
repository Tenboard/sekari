package io.github.sekari.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.ReadingHistoryItem
import io.github.sekari.data.Work
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReadingHistoryRepositoryTest {
    @Test
    fun aMissingVisitPreventsDeletionOfTheOtherConfirmedVisits() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
            try {
                val retained = ReadingHistoryEntry(
                    workId = 11,
                    title = "서재에서 삭제한 작품",
                    platform = "RIDI",
                    url = "https://ridibooks.com/books/1",
                    selectionLabel = null,
                    openedAt = 100L,
                )
                val removed = retained.copy(workId = 12, title = "이미 지운 기록")
                val confirmed = listOf(retained, removed)
                val dao = db.dao()
                confirmed.forEach { dao.upsertHistory(it) }
                dao.deleteVisits(listOf(removed))

                val history = ReadingHistoryRepositoryImpl(db)
                assertFalse(history.deleteVisitsIfUnchanged(confirmed))
                assertEquals(listOf(retained), history.observeLatestVisitPerWork().first().map { it.entry })
                assertTrue(history.deleteVisitsIfUnchanged(listOf(retained)))
                assertTrue(history.observeLatestVisitPerWork().first().isEmpty())
            } finally {
                db.close()
            }
        }

    @Test
    fun reopeningDatabaseKeepsOnlyTheLatestVisitPerWorkAndItsCover() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "history-${UUID.randomUUID()}.db"
        val oldCover = "${UUID.randomUUID()}.jpg"
        val newCover = "${UUID.randomUUID()}.jpg"
        val volume = ReadingHistoryEntry(
            workId = 17,
            title = "같은 작품",
            platform = "RIDI",
            url = "https://ridibooks.com/books/123",
            selectionLabel = "3권",
            openedAt = 1_000L,
        )
        val episode = volume.copy(
            platform = "NAVER_SERIES",
            url = "https://series.naver.com/comic/detail.series?productNo=7",
            selectionLabel = "12화",
            openedAt = 2_000L,
        )
        val otherWork = volume.copy(workId = 18, selectionLabel = null, openedAt = 1_500L)

        fun openDatabase() = Room.databaseBuilder(context, LibraryDatabase::class.java, name).build()
        var db = openDatabase()
        try {
            runBlocking {
                val repository = ReadingHistoryRepositoryImpl(db)
                val work = Work(id = volume.workId, title = volume.title, kind = "COMIC", coverFileName = oldCover)
                db.dao().insertWork(work)
                db.dao().insertWork(work.copy(id = otherWork.workId, coverFileName = null))
                repository.record(volume)
                repository.record(otherWork)
                assertEquals(oldCover, db.dao().findHistory(work.id)?.coverFileName)
                db.dao().updateWork(work.copy(coverFileName = newCover))
                repository.record(episode)
                repository.record(volume)
                assertFalse(db.dao().isCoverInUse(oldCover))
                db.dao().deleteWorks(listOf(volume.workId))
                db.close()
                db = openDatabase()
                val reopened = ReadingHistoryRepositoryImpl(db)
                val retained = ReadingHistoryItem(episode.copy(coverFileName = newCover), removedFromLibrary = true)
                val present = ReadingHistoryItem(otherWork, removedFromLibrary = false)
                assertEquals(listOf(retained, present), reopened.observeLatestVisitPerWork().first())
                val revisit = episode.copy(openedAt = 3_000L)
                reopened.record(revisit)
                assertEquals(
                    listOf(retained.copy(entry = revisit.copy(coverFileName = newCover)), present),
                    reopened.observeLatestVisitPerWork().first(),
                )
                assertTrue(db.dao().isCoverInUse(newCover))
                assertEquals(listOf(newCover), db.dao().referencedCoverNames())
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
