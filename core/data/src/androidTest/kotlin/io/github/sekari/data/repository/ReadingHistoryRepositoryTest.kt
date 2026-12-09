package io.github.sekari.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.ReadingHistoryItem
import io.github.sekari.data.Work
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.hours

@RunWith(AndroidJUnit4::class)
class ReadingHistoryRepositoryTest {
    @Test
    fun firstReopenAfterRestartRejectsDeletionOfTheDisplayedVisit() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val name = "history-${UUID.randomUUID()}.db"

            fun openDatabase() = Room.databaseBuilder(context, LibraryDatabase::class.java, name).build()

            var db = openDatabase()
            try {
                val work = Work(title = "다시 연 작품", kind = "COMIC")
                val id = db.dao().insertWork(work)
                db.dao().upsertHistory(
                    ReadingHistoryEntry(
                        workId = id,
                        title = work.title,
                        platform = "RIDI",
                        url = "https://ridibooks.com/books/1",
                        selectionLabel = "1권",
                        openedAt = 10,
                        openOrder = 7,
                    ),
                )
                db.close()
                db = openDatabase()
                val history = ReadingHistoryRepositoryImpl(db)
                val displayed = history
                    .observeLatestVisitPerWork()
                    .first()
                    .single()
                    .entry

                // Let Room run, but deliver the result to the opening caller only after deletion.
                val allowReturn = CompletableDeferred<Unit>()
                val caller = object : CoroutineDispatcher() {
                    override fun dispatch(
                        context: CoroutineContext,
                        block: Runnable,
                    ) {
                        allowReturn.invokeOnCompletion { Dispatchers.Default.dispatch(context, block) }
                    }
                }
                val reopen = async(caller, start = CoroutineStart.UNDISPATCHED) {
                    history.recordNewVisit { order -> displayed.copy(openOrder = order) }
                }
                val deleted = try {
                    history.deleteVisitsIfUnchanged(listOf(displayed))
                } finally {
                    allowReturn.complete(Unit)
                }
                reopen.await()

                assertFalse("Reopening the link must invalidate the previous deletion confirmation", deleted)
                assertEquals(listOf(displayed.copy(openOrder = 8)), history.observeLatestVisitPerWork().first().map { it.entry })
            } finally {
                db.close()
                context.deleteDatabase(name)
            }
        }

    @Test
    fun concurrentLaunchesStoreDistinctOrdersInRoom() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
            try {
                val ids = List(8) { db.dao().insertWork(Work(title = "작품 $it", kind = "COMIC")) }
                ids
                    .map { id ->
                        async(Dispatchers.Default) {
                            ReadingHistoryRepositoryImpl(db).recordNewVisit { order ->
                                ReadingHistoryEntry(
                                    workId = id,
                                    title = "작품",
                                    platform = "RIDI",
                                    url = "https://ridibooks.com/books/$id",
                                    selectionLabel = "1권",
                                    openedAt = 100,
                                    openOrder = order,
                                )
                            }
                        }
                    }.awaitAll()
                val visits = db
                    .dao()
                    .observeLatestVisitPerWork()
                    .first()
                    .map { it.entry }
                assertEquals(ids.toSet(), visits.map { it.workId }.toSet())
                assertEquals((8L downTo 1L).toList(), visits.map { it.openOrder })
            } finally {
                db.close()
            }
        }

    @Test
    fun settingTheClockBackKeepsTheLastOpenedVolumeAndItsDisplayedTime() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
            try {
                val history = ReadingHistoryRepositoryImpl(db)
                val workId = db.dao().insertWork(Work(title = "시계 검증", kind = "COMIC"))
                val otherId = db.dao().insertWork(Work(title = "다른 작품", kind = "COMIC"))
                val first = ReadingHistoryEntry(
                    workId = workId,
                    title = "시계 검증",
                    platform = "RIDI",
                    url = "https://ridibooks.com/books/1",
                    selectionLabel = "1권",
                    openedAt = 10.hours.inWholeMilliseconds,
                    openOrder = 1,
                )
                history.recordNewVisit { order -> first.copy(openOrder = order) }
                val other = first.copy(workId = otherId, title = "다른 작품", openOrder = 2)
                history.recordNewVisit { order -> other.copy(openOrder = order) }
                val second = first.copy(
                    url = "https://ridibooks.com/books/2",
                    selectionLabel = "2권",
                    openedAt = 9.hours.inWholeMilliseconds,
                    openOrder = 3,
                )
                history.recordNewVisit { order -> second.copy(openOrder = order) }
                history.record(first)

                assertEquals(listOf(second, other), history.observeLatestVisitPerWork().first().map { it.entry })
                assertFalse(history.deleteVisitsIfUnchanged(listOf(first)))
            } finally {
                db.close()
            }
        }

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
                    openOrder = 1,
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
            openOrder = 1,
        )
        val episode = volume.copy(
            platform = "NAVER_SERIES",
            url = "https://series.naver.com/comic/detail.series?productNo=7",
            selectionLabel = "12화",
            openedAt = 2_000L,
            openOrder = 3,
        )
        val otherWork = volume.copy(workId = 18, selectionLabel = null, openedAt = 1_500L, openOrder = 2)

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
                val revisit = episode.copy(openedAt = 500L, openOrder = episode.openOrder + 1)
                reopened.recordNewVisit { order -> revisit.copy(openOrder = order) }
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
