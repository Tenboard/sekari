package io.github.sekari.feature.library.detail

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.di.MetadataModule
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.domain.usecase.ObserveWorkDetailUseCase
import io.github.sekari.feature.library.registration.TestCoverRepository
import io.github.sekari.settings.HoldingGroupingSettingsRepository
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkInfoConcurrentEditTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = InMemoryLibrary(context)
    private val workId = runBlocking { library.repository.saveNewWork(NewWorkRequest("처음 제목", "COMIC", "처음 작가")) }
    private val sessions = List(2) {
        DetailViewModel(
            workId = workId,
            observeWorkDetail = ObserveWorkDetailUseCase(library.repository),
            library = library.repository,
            history = library.history,
            covers = TestCoverRepository(CoverStorage(context)),
            naverSeriesLinks = NaverSeriesLinkRepository(MetadataModule.provideHtmlFetcher()),
            groupingSettings = HoldingGroupingSettingsRepository(context),
            prioritySettings = TestPlatformPrioritySettingsRepository(),
        )
    }
    private val activeSession = mutableIntStateOf(0)

    @Before
    fun showDetail() {
        compose.setContent {
            val index = activeSession.intValue
            val model = sessions[index]
            rememberSaveableStateHolder().SaveableStateProvider(key = index) {
                val state by model.uiState.collectAsStateWithLifecycle()
                val saveState by model.saveState.collectAsStateWithLifecycle()
                DetailScreen(
                    state = state,
                    savedCoverFile = model::savedCoverFile,
                    onClose = {},
                    onAddRange = model::addHoldingRange,
                    onAddPlatform = model::addPlatform,
                    onUpdateWorkInfo = model::updateWorkInfo,
                    saveState = saveState,
                    onClearSaveResult = model::clearSaveResult,
                    onOpenLink = { _, _ -> false },
                )
            }
        }
        openEditor()
        editField("editWorkTitle", "내 초안 제목")
    }

    @After
    fun close() {
        sessions.forEach { it.viewModelScope.cancel() }
        library.close()
    }

    @Test
    fun savingTitleKeepsAuthorCommittedByAnotherEditor() {
        saveInSecondEditor("editWorkAuthor", "먼저 저장한 작가")
        assertEquals("먼저 저장한 작가", savedWork().authorDisplay)
        save()
        waitForEditorToClose()

        val work = savedWork()
        assertEquals("내 초안 제목", work.title)
        assertEquals("먼저 저장한 작가", work.authorDisplay)
    }

    @Test
    fun conflictingTitleKeepsDraftAndPreviouslyCommittedTitle() {
        saveInSecondEditor("editWorkTitle", "먼저 저장한 제목")
        save()

        val conflict = "제목이 다른 곳에서 변경됐어요. 수정 창을 다시 열어 확인해 주세요."
        compose.waitUntil(10_000) { compose.onAllNodesWithText(conflict).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(conflict).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("editWorkTitle").assertTextContains("내 초안 제목")
        assertEquals("먼저 저장한 제목", savedWork().title)
    }

    private fun saveInSecondEditor(
        tag: String,
        value: String,
    ) {
        compose.runOnIdle { activeSession.intValue = 1 }
        openEditor()
        editField(tag, value)
        save()
        waitForEditorToClose()
        compose.runOnIdle { activeSession.intValue = 0 }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("editWorkTitle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("editWorkTitle").assertTextContains("내 초안 제목")
    }

    private fun openEditor() {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("detailHeaderTitle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("작품 정보 수정").performClick()
    }

    private fun editField(
        tag: String,
        value: String,
    ) {
        compose.onNodeWithTag(tag).performScrollTo().performTextReplacement(value)
    }

    private fun save() {
        compose.onNodeWithText("저장").performScrollTo().performClick()
    }

    private fun waitForEditorToClose() {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("editWorkTitle").fetchSemanticsNodes().isEmpty() }
    }

    private fun savedWork() = runBlocking { requireNotNull(library.repository.observeWorkDetail(workId).first()).work }
}
