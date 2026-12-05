package io.github.sekari.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.Work
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReadingHistoryRepositoryTest {
    @Test
    fun reopensSnapshotsNewestFirstAndRetainsTheirCoverReference() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "history-${UUID.randomUUID()}.db"
        val cover = "${UUID.randomUUID()}.jpg"
        val volume = ReadingHistoryEntry(
            workId = 17,
            title = "같은 작품",
            coverFileName = cover,
            platform = "RIDI",
            url = "https://ridibooks.com/books/123",
            selectionLabel = "3권",
            openedAt = 2_000L,
        )
        val episode = volume.copy(
            platform = "NAVER_SERIES",
            url = "https://series.naver.com/comic/detail.series?productNo=7",
            selectionLabel = "12화",
        )
        val earlier = volume.copy(selectionLabel = null, openedAt = 1_000L)

        fun openDatabase() = Room.databaseBuilder(context, LibraryDatabase::class.java, name).build()
        var db = openDatabase()
        try {
            runBlocking {
                val repository = ReadingHistoryRepositoryImpl(db)
                db.dao().insertWork(Work(id = volume.workId, title = volume.title, kind = "COMIC", coverFileName = cover))
                for (visit in listOf(volume, episode, volume, earlier)) repository.record(visit.copy(coverFileName = null))
                db.dao().deleteWorks(listOf(volume.workId))
                db.close()
                db = openDatabase()
                val visits = ReadingHistoryRepositoryImpl(db).observeHistory().first()
                assertEquals(listOf(volume, episode, volume, earlier), visits.map { it.copy(id = 0) })
                assertEquals(4, visits.map { it.id }.distinct().size)
                assertTrue(visits[0].id > visits[1].id && visits[1].id > visits[2].id)
                assertTrue(db.dao().isCoverInUse(cover))
                assertEquals(listOf(cover), db.dao().referencedCoverNames())
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
