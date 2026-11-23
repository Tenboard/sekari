package io.github.sekari.feature.library.detail

import android.content.ContextWrapper
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.di.MetadataModule
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.domain.usecase.ObserveWorkDetailUseCase
import io.github.sekari.feature.library.registration.TestCoverRepository
import io.github.sekari.settings.HoldingGroupingSettingsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DetailCoverSaveTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val directory = TemporaryFolder(context.cacheDir)

    private val library = InMemoryLibrary(context)
    private val storage by lazy {
        CoverStorage(
            object : ContextWrapper(context) {
                override fun getFilesDir() = File(directory.root, "files")

                override fun getCacheDir() = File(directory.root, "cache")
            },
        )
    }
    private val original by lazy { requireNotNull(storage.savedFileFor("00000000-0000-4000-8000-000000000001.jpg")) }
    private val preview by lazy { requireNotNull(storage.fileFor("00000000-0000-4000-8000-000000000002.jpg")) }
    private val originalBytes = byteArrayOf(1, 2, 3)
    private val replacementBytes = byteArrayOf(4, 5, 6)
    private val selectedUri = Uri.parse("content://fixture/selected-cover")
    private var workId = 0L
    private lateinit var model: DetailViewModel

    @Before
    fun prepare() =
        runBlocking {
            requireNotNull(original.parentFile).mkdirs()
            original.writeBytes(originalBytes)
            requireNotNull(preview.parentFile).mkdirs()
            preview.writeBytes(replacementBytes)
            workId = library.repository.saveNewWork(NewWorkRequest("이전 제목", "COMIC", coverFileName = original.name))
        }

    @After
    fun close() {
        if (::model.isInitialized) model.viewModelScope.cancel()
        library.close()
    }

    @Test
    fun failedCopyRemovesPartialFileAndKeepsOriginal() =
        runBlocking {
            preview.writeBytes(byteArrayOf())
            createModel { error("복사 실패 후 저장이 호출됐습니다.") }
            val result = save()
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            assertOriginalPreserved()
        }

    @Test
    fun failedDatabaseWriteDiscardsCompletedCopyAndKeepsOriginal() =
        runBlocking {
            createModel {
                val replacement = savedFiles().single { it != original }
                assertArrayEquals(replacementBytes, replacement.readBytes())
                assertTrue(original.isFile)
                throw SQLiteException("테스트 DB 쓰기 실패")
            }
            val result = save()
            assertTrue(result.exceptionOrNull()?.cause is SQLiteException)
            assertOriginalPreserved()
        }

    @Test
    fun cancellationBetweenRoomCommitAndReturnKeepsCommittedCoverAndRemovesOldFile() =
        runBlocking {
            val committed = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            createModel { write ->
                val retired = write()
                committed.complete(Unit)
                release.await()
                retired
            }
            val successDelivered = CompletableDeferred<Unit>()
            val saving = launch {
                save().getOrThrow()
                successDelivered.complete(Unit)
            }
            try {
                withTimeout(10_000) { committed.await() }
                assertTrue(original.isFile)
                assertTrue(preview.isFile)
                saving.cancel()
            } finally {
                release.complete(Unit)
                saving.cancelAndJoin()
            }
            assertFalse(successDelivered.isCompleted)
            val committedName = requireNotNull(library.coverNames("수정 제목").single())
            assertNotEquals(original.name, committedName)
            val remaining = savedFiles().single()
            assertEquals(committedName, remaining.name)
            assertArrayEquals(replacementBytes, remaining.readBytes())
            assertFalse(preview.exists())
        }

    private fun createModel(aroundWrite: suspend (suspend () -> String?) -> String?) {
        val repository = object : LibraryRepository by library.repository {
            override suspend fun updateWorkInfo(
                workId: Long,
                title: String,
                authorDisplay: String?,
                kind: String,
                replacementCoverFileName: String?,
            ): String? = aroundWrite { library.repository.updateWorkInfo(workId, title, authorDisplay, kind, replacementCoverFileName) }
        }
        val covers = object : CoverRepository by TestCoverRepository(storage) {
            override suspend fun importCover(uri: Uri): String {
                assertEquals(selectedUri, uri)
                return preview.name
            }
        }
        model = DetailViewModel(
            workId = workId,
            observeWorkDetail = ObserveWorkDetailUseCase(repository),
            library = repository,
            covers = covers,
            naverSeriesLinks = NaverSeriesLinkRepository(MetadataModule.provideHtmlFetcher()),
            groupingSettings = HoldingGroupingSettingsRepository(context),
        )
    }

    private suspend fun save() = model.updateWorkInfo("수정 제목", "수정 작가", "LIGHT_NOVEL", selectedUri)

    private fun savedFiles() = requireNotNull(original.parentFile?.listFiles()).toList()

    private fun assertOriginalPreserved() {
        assertEquals(listOf(original.name), library.coverNames("이전 제목"))
        assertTrue(library.coverNames("수정 제목").isEmpty())
        assertEquals(listOf(original), savedFiles())
        assertArrayEquals(originalBytes, original.readBytes())
        assertFalse(preview.exists())
    }
}
