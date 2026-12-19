package io.github.sekari.feature.library.detail

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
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
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.domain.model.HoldingGrouping
import io.github.sekari.domain.usecase.ObserveWorkDetailUseCase
import io.github.sekari.feature.library.registration.TestCoverRepository
import io.github.sekari.settings.HoldingGroupingSettingsRepository
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class NextHoldingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = InMemoryLibrary(context)
    private val workId = runBlocking {
        library.repository.saveNewWork(
            NewWorkRequest(
                title = "별이 내리는 역",
                kind = "LIGHT_NOVEL",
                authorDisplay = "서이안",
                items = listOf(
                    NewWorkItem(Platform.RIDI, EditionUnit.VOLUME, ranges = listOf(1L..4L)),
                    NewWorkItem(Platform.RIDI, EditionUnit.EPISODE, "https://ridibooks.com/books/42", ranges = listOf(1L..42L)),
                    NewWorkItem(
                        Platform.NAVER_SERIES,
                        EditionUnit.EPISODE,
                        "https://series.naver.com/novel/detail.series?productNo=28",
                        ranges = listOf(1L..28L),
                    ),
                    NewWorkItem(Platform.KAKAO_PAGE, EditionUnit.EPISODE, "https://page.kakao.com/content/16", ranges = listOf(1L..16L)),
                ),
            ),
        )
    }
    private val model = DetailViewModel(
        workId = workId,
        observeWorkDetail = ObserveWorkDetailUseCase(library.repository),
        library = library.repository,
        history = library.history,
        covers = TestCoverRepository(CoverStorage(context)),
        naverSeriesLinks = NaverSeriesLinkRepository(MetadataModule.provideHtmlFetcher()),
        groupingSettings = HoldingGroupingSettingsRepository(context),
        prioritySettings = TestPlatformPrioritySettingsRepository(),
    )

    @After
    fun close() {
        model.viewModelScope.cancel()
        library.close()
    }

    @Test
    fun longPressPreviewsGlobalNextEpisodeAndOnlyAddsItOnConfirmation() {
        val restoration = show(HoldingGrouping.PLATFORM)
        compose.onNodeWithText("연재").performClick()
        hold("네이버 시리즈")
        awaitText("1~28화, 43화")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("네이버 시리즈에\n43화를 추가할까요?").assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
        assertEquals(listOf(1L..28L), seriesRanges())

        val series = compose.onNodeWithText("네이버 시리즈")
        val heightBefore = series.fetchSemanticsNode().boundsInRoot.height
        hold("네이버 시리즈")
        compose.onNodeWithText("추가").performClick()
        awaitText("총 43화 보유")
        compose.onNodeWithText("+1화").assertIsDisplayed()
        val row = series.fetchSemanticsNode().boundsInRoot
        val arrow = compose.onNode(
            hasTestTag("holdingChevron") and hasAnySibling(hasText("네이버 시리즈")),
            useUnmergedTree = true,
        )
        val arrowBounds = arrow.fetchSemanticsNode().boundsInRoot
        assertEquals(heightBefore, row.height, 0f)
        assertEquals(row.center.y, arrowBounds.center.y, 0.5f)
        assertEquals(listOf(1L..28L, 43L..43L), seriesRanges())
        compose.onNodeWithText("실행 취소").performClick()
        awaitText("총 42화 보유")
        assertEquals(listOf(1L..28L), seriesRanges())
    }

    @Test
    fun unlinkedVolumeUsesOnlyVolumeNumbers() {
        show(HoldingGrouping.PLATFORM)
        hold("1~4권")
        compose.onNodeWithText("리디에\n5권을 추가할까요?").assertIsDisplayed()
        compose.onNodeWithText("추가").performClick()
        awaitText("총 5권 보유")
        compose.onNodeWithText("연재").performClick()
        awaitText("총 42화 보유")
        hold("리디")
        compose.onNodeWithText("리디에\n43화를 추가할까요?").assertIsDisplayed()
    }

    @Test
    fun overlappingRowRequiresChoosingASourceBeforeSaving() {
        show(HoldingGrouping.RANGE)
        compose.onNodeWithText("연재").performClick()
        hold("17~28화")
        compose.onNodeWithText("추가").assertIsNotEnabled()
        compose.onNode(hasText("네이버 시리즈") and hasAnyAncestor(isDialog())).performScrollTo().performClick()
        compose.onNodeWithText("1~28화, 43화").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("추가").performClick()
        awaitText("총 43화 보유")
        assertEquals(listOf(1L..28L, 43L..43L), seriesRanges())
    }

    private fun show(grouping: HoldingGrouping): StateRestorationTester {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            val state by model.uiState.collectAsStateWithLifecycle()
            val saveState by model.saveState.collectAsStateWithLifecycle()
            val recent by model.recentRangeId.collectAsStateWithLifecycle()
            SekariTheme(darkTheme = false) {
                DetailScreen(
                    state = state,
                    grouping = grouping,
                    savedCoverFile = { null },
                    onClose = {},
                    onAddRange = model::addHoldingRange,
                    onAddNext = model::addNextHolding,
                    onUndoNext = model::undoNextHolding,
                    onAddPlatform = model::addPlatform,
                    onUpdateWorkInfo = model::updateWorkInfo,
                    saveState = saveState,
                    recentRangeId = recent,
                    onClearSaveResult = model::clearSaveResult,
                    onOpenLink = { _, _ -> error("길게 누르면 링크를 열면 안 됩니다.") },
                )
            }
        }
        awaitText("총 4권 보유")
        return restoration
    }

    private fun hold(text: String) {
        compose.onNodeWithTag("detailList").performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performTouchInput { longClick() }
    }

    private fun awaitText(text: String) {
        compose.waitUntil(10.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun seriesRanges() =
        runBlocking {
            val work = requireNotNull(library.repository.observeWorkDetail(workId).first())
            work.editions
                .single { it.edition.unit == EditionUnit.EPISODE }
                .holdings
                .single { it.platform == Platform.NAVER_SERIES.name }
                .ranges
                .map { it.startNumber..it.endNumber }
                .sortedBy { it.first }
        }
}
