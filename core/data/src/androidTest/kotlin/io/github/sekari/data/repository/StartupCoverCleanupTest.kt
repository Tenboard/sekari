package io.github.sekari.data.repository

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.Work
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class StartupCoverCleanupTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val root = File(app.cacheDir, "startup-covers-${UUID.randomUUID()}")
    private val context = object : ContextWrapper(app) {
        override fun getCacheDir() = File(root, "cache")

        override fun getFilesDir() = File(root, "files")
    }
    private val storage = CoverStorage(context)
    private val builder = Room.inMemoryDatabaseBuilder(app, LibraryDatabase::class.java)
    private val db by lazy { builder.build() }

    @After
    fun tearDown() {
        db.close()
        root.deleteRecursively()
    }

    @Test
    fun afterCommittedDeletionOnlyTheOldUnreferencedSavedCoverIsRemoved() =
        runBlocking {
            val orphan = oldCover()
            val shared = oldCover()
            val remaining = addWork(shared.name)
            db.dao().deleteWorks(listOf(addWork(shared.name), addWork(orphan.name)))
            val unmanaged = File(orphan.parentFile, "other.jpg").apply { writeText("other") }
            val directory = File(orphan.parentFile, "${UUID.randomUUID()}.png").apply { mkdir() }
            val draft = preview()

            StartupCoverCleanup(storage, db).run()

            assertFalse(orphan.exists())
            assertEquals(shared.name, db.dao().findWork(remaining)?.coverFileName)
            assertEquals("previous cover", shared.readText())
            assertEquals("other", unmanaged.readText())
            assertTrue(directory.isDirectory)
            assertEquals("new cover", draft.readText())
        }

    @Test
    fun saveBeforeStartupCleanupSurvivesUntilTheNextProcessChecksOwnership() =
        runBlocking {
            val orphan = oldCover()
            val draft = preview()
            val kept = saved(storage.persistCover(draft))
            val abandoned = saved(storage.persistCover(draft))

            StartupCoverCleanup(storage, db).run()
            assertFalse(orphan.exists())
            assertEquals("new cover", kept.readText())
            assertEquals("new cover", abandoned.readText())

            addWork(kept.name)
            StartupCoverCleanup(CoverStorage(context), db).run()
            assertEquals("new cover", kept.readText())
            assertFalse(abandoned.exists())
        }

    @Test
    fun newCoverCanBeSavedWhileStartupCleanupIsCheckingTheDatabase() =
        runBlocking {
            val opening = CompletableDeferred<Unit>()
            val resume = CountDownLatch(1)
            builder.addCallback(
                object : RoomDatabase.Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        opening.complete(Unit)
                        check(resume.await(10.seconds.inWholeMilliseconds, TimeUnit.MILLISECONDS))
                    }
                },
            )
            val orphan = oldCover()
            val draft = preview()
            val cleanup = launch { StartupCoverCleanup(storage, db).run() }
            val fresh = try {
                withTimeout(5.seconds) {
                    opening.await()
                    saved(storage.persistCover(draft))
                }
            } finally {
                resume.countDown()
            }
            cleanup.join()

            assertFalse(orphan.exists())
            assertEquals("new cover", fresh.readText())
        }

    private fun saved(name: String) = requireNotNull(storage.savedFileFor(name))

    private fun oldCover() =
        saved("${UUID.randomUUID()}.jpg").apply {
            parentFile?.mkdirs()
            writeText("previous cover")
        }

    private fun preview() =
        requireNotNull(storage.fileFor("${UUID.randomUUID()}.png")).apply {
            parentFile?.mkdirs()
            writeText("new cover")
        }

    private suspend fun addWork(coverName: String) = db.dao().insertWork(Work(title = "작품", kind = "COMIC", coverFileName = coverName))
}
