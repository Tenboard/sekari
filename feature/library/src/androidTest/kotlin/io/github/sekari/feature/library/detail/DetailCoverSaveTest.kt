package io.github.sekari.feature.library.detail

import android.content.ContextWrapper
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.di.MetadataModule
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.WorkFieldEdit
import io.github.sekari.data.model.WorkInfoEdit
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.domain.usecase.ObserveWorkDetailUseCase
import io.github.sekari.feature.library.registration.TestCoverRepository
import io.github.sekari.settings.HoldingGroupingSettingsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
import kotlin.time.Duration.Companion.seconds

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
    private var coverCopies = 0
    private var roomUpdates = 0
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
            save()
            val failure = withTimeout(10_000) { model.saveState.filterIsInstance<DetailSaveState.Failed>().first() }
            assertEquals(DetailSaveState.Failed(DetailEdit.WORK_INFO, "표지 파일이 비어 있습니다."), failure)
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
            save()
            val failure = withTimeout(10_000) { model.saveState.filterIsInstance<DetailSaveState.Failed>().first() }
            assertEquals(DetailSaveState.Failed(DetailEdit.WORK_INFO, "작품 정보를 저장하지 못했어요. 다시 시도해 주세요."), failure)
            assertOriginalPreserved()
        }

    @Test
    fun staleCoverReplacementKeepsOtherEditorsCoverAndDiscardsUncommittedChanges() =
        runBlocking {
            val otherCover = storage.persistCover(preview)
            val retired = library.repository.updateWorkInfo(workId, WorkInfoEdit(originalCoverFileName = original.name), otherCover)
            storage.deleteSavedCover(requireNotNull(retired))

            createModel { write -> write() }
            save()
            val failure = withTimeout(10_000) { model.saveState.filterIsInstance<DetailSaveState.Failed>().first() }
            assertEquals(DetailSaveState.Failed(DetailEdit.WORK_INFO, "대표 표지가 다른 곳에서 변경됐어요. 수정 창을 다시 열어 확인해 주세요."), failure)
            assertEquals(listOf(otherCover), library.coverNames("이전 제목"))
            assertEquals(listOf(otherCover), savedFiles().map(File::getName))
            assertFalse(preview.exists())
        }

    @Test
    fun duplicateSubmissionsBeforeAndAfterSuccessCopyAndUpdateOnlyOnce() =
        runBlocking {
            val committed = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            createModel { write ->
                val retired = write()
                committed.complete(Unit)
                release.await()
                retired
            }
            save()
            try {
                withTimeout(10_000) { committed.await() }
                save()
                assertEquals(DetailSaveState.Saving(DetailEdit.WORK_INFO), model.saveState.value)
            } finally {
                release.complete(Unit)
            }
            val saved = withTimeout(10_000) { model.saveState.filterIsInstance<DetailSaveState.Saved>().first() }
            save()
            assertEquals(DetailSaveState.Saved(DetailEdit.WORK_INFO), saved)
            assertEquals(saved, model.saveState.value)
            assertEquals(1, coverCopies)
            assertEquals(1, roomUpdates)
            val remaining = savedFiles().single()
            assertEquals(remaining.name, library.coverNames("수정 제목").single())
            assertArrayEquals(replacementBytes, remaining.readBytes())
            assertFalse(preview.exists())
            withContext(Dispatchers.Main.immediate) {
                model.clearSaveResult(DetailSaveState.Failed(DetailEdit.WORK_INFO, "이전 오류"))
                assertEquals(saved, model.saveState.value)
                model.clearSaveResult(saved)
            }
            assertEquals(DetailSaveState.Idle, model.saveState.value)
        }

    @Test
    fun clearingViewModelBetweenRoomCommitAndReturnKeepsCommittedCoverAndRemovesOldFile() =
        runBlocking {
            val committed = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            createModel { write ->
                val retired = write()
                committed.complete(Unit)
                release.await()
                retired
            }
            val modelJob = model.viewModelScope.coroutineContext.job
            save()
            try {
                withTimeout(10_000) { committed.await() }
                assertTrue(original.isFile)
                assertTrue(preview.isFile)
                modelJob.cancel()
            } finally {
                release.complete(Unit)
                modelJob.cancelAndJoin()
            }
            assertFalse(model.saveState.value is DetailSaveState.Saved)
            val committedName = requireNotNull(library.coverNames("수정 제목").single())
            assertNotEquals(original.name, committedName)
            val remaining = savedFiles().single()
            assertEquals(committedName, remaining.name)
            assertArrayEquals(replacementBytes, remaining.readBytes())
            assertFalse(preview.exists())
        }

    @Test
    fun recordsOneVisitWithTheNewCoverWhenCoverChangesWhileOpeningLink() =
        runAndroidComposeUiTest<ComponentActivity> {
            val seriesUrl = "https://series.naver.com/comic/detail.series?productNo=30"
            library.repository.addToWork(
                workId,
                NewWorkRequest(
                    title = "이전 제목",
                    kind = "COMIC",
                    items = listOf(NewWorkItem(Platform.NAVER_SERIES, EditionUnit.VOLUME, seriesUrl, ranges = listOf(1L..3L))),
                ),
            )
            createModel { write -> write() }
            val linkResult = CompletableDeferred<Boolean>()
            setContent {
                val state by model.uiState.collectAsStateWithLifecycle()
                DetailScreen(
                    state = state,
                    savedCoverFile = model::savedCoverFile,
                    onClose = {},
                    onAddRange = { _, _, _ -> },
                    onAddPlatform = { _, _, _, _ -> },
                    onUpdateWorkInfo = model::updateWorkInfo,
                    onOpenLink = { platform, url ->
                        assertEquals(Platform.NAVER_SERIES.name, platform)
                        assertEquals(seriesUrl, url)
                        linkResult.await()
                    },
                    onLinkOpened = model::recordLinkOpened,
                )
            }
            waitUntil(timeoutMillis = 5.seconds.inWholeMilliseconds) { onAllNodesWithText("1~3권").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText("1~3권").performClick()
            onNodeWithContentDescription("링크를 여는 중", useUnmergedTree = true).assertIsDisplayed()
            save()
            waitUntil(timeoutMillis = 5.seconds.inWholeMilliseconds) { model.saveState.value !is DetailSaveState.Saving }
            assertTrue(model.saveState.value.toString(), model.saveState.value is DetailSaveState.Saved)
            assertFalse(original.exists())
            val newCover = savedFiles().single()
            assertTrue(
                library.history
                    .observeLatestVisitPerWork()
                    .first()
                    .isEmpty(),
            )
            linkResult.complete(true)
            waitUntil(timeoutMillis = 5.seconds.inWholeMilliseconds) {
                onAllNodesWithContentDescription("링크를 여는 중", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
            }
            val visit = library.history
                .observeLatestVisitPerWork()
                .first()
                .single()
                .entry
            assertEquals(workId, visit.workId)
            assertEquals(Platform.NAVER_SERIES.name, visit.platform)
            assertEquals(seriesUrl, visit.url)
            assertEquals("1~3권", visit.selectionLabel)
            assertEquals(newCover.name, visit.coverFileName)
            assertArrayEquals(replacementBytes, newCover.readBytes())
        }

    private fun createModel(aroundWrite: suspend (suspend () -> String?) -> String?) {
        val repository = object : LibraryRepository by library.repository {
            override suspend fun updateWorkInfo(
                workId: Long,
                edit: WorkInfoEdit,
                replacementCoverFileName: String?,
            ): String? =
                aroundWrite {
                    roomUpdates++
                    library.repository.updateWorkInfo(workId, edit, replacementCoverFileName)
                }
        }
        val covers = object : CoverRepository by TestCoverRepository(storage) {
            override suspend fun importCover(uri: Uri): String {
                assertEquals(selectedUri, uri)
                return preview.name
            }

            override suspend fun persistCover(preview: File): String {
                coverCopies++
                return storage.persistCover(preview)
            }
        }
        model = DetailViewModel(
            workId = workId,
            observeWorkDetail = ObserveWorkDetailUseCase(repository),
            library = repository,
            history = library.history,
            covers = covers,
            naverSeriesLinks = NaverSeriesLinkRepository(MetadataModule.provideHtmlFetcher()),
            groupingSettings = HoldingGroupingSettingsRepository(context),
            prioritySettings = TestPlatformPrioritySettingsRepository(),
        )
    }

    private suspend fun save() =
        withContext(Dispatchers.Main.immediate) {
            model.updateWorkInfo(
                WorkInfoEdit(
                    title = WorkFieldEdit("이전 제목", "수정 제목"),
                    authorDisplay = WorkFieldEdit(null, "수정 작가"),
                    kind = WorkFieldEdit("COMIC", "LIGHT_NOVEL"),
                    originalCoverFileName = original.name,
                ),
                selectedUri,
            )
        }

    private fun savedFiles() = requireNotNull(original.parentFile?.listFiles()).toList()

    private fun assertOriginalPreserved() {
        assertEquals(listOf(original.name), library.coverNames("이전 제목"))
        assertTrue(library.coverNames("수정 제목").isEmpty())
        assertEquals(listOf(original), savedFiles())
        assertArrayEquals(originalBytes, original.readBytes())
        assertFalse(preview.exists())
    }
}
