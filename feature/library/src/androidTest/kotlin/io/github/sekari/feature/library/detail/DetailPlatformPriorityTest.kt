package io.github.sekari.feature.library.detail

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import io.github.sekari.settings.PlatformPrioritySettings
import io.github.sekari.settings.PlatformPrioritySettingsRepository
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class DetailPlatformPriorityTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val library = InMemoryLibrary(context)
    private val store = ViewModelStore()
    private lateinit var model: DetailViewModel
    private val ridiUrl = "https://ridibooks.com/books/10"
    private val otherRidiUrl = "https://ridibooks.com/books/11"
    private val seriesUrl = "https://series.naver.com/comic/detail.series?productNo=30"
    private val preferSeries = PlatformPrioritySettings(true, listOf(Platform.KAKAO_PAGE, Platform.NAVER_SERIES, Platform.RIDI))
    private val preferRidi = PlatformPrioritySettings(enabled = true)
    private val opened = mutableListOf<Pair<String, String>>()

    @After
    fun close() {
        instrumentation.runOnMainSync { store.clear() }
        library.close()
    }

    @Test
    fun waitsForSavedSettingsBeforeOfferingShortcuts() {
        val saved = MutableSharedFlow<PlatformPrioritySettings>(replay = 1)
        val repository = object : PlatformPrioritySettingsRepository {
            override val settings = saved

            override suspend fun save(settings: PlatformPrioritySettings) {
                saved.emit(settings)
            }
        }
        showDetail(repository)
        compose.onNodeWithText("1~5권").assertDoesNotExist()
        assertEquals(DetailState.Loading, model.uiState.value)
        runBlocking { repository.save(preferSeries) }
        awaitPriority(preferSeries)
        clickRange()
        compose.onNodeWithText("열 링크 선택").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("NAVER_SERIES" to seriesUrl), opened) }
    }

    @Test
    fun savedPriorityChangesApplyOnTheNextClickAndOffRestoresTheOriginalChooser() {
        val repository = TestPlatformPrioritySettingsRepository(preferSeries.copy(enabled = false))
        showDetail(repository)
        awaitPriority(preferSeries.copy(enabled = false))
        clickRange()
        dialogUrl(ridiUrl).assertIsDisplayed()
        dialogUrl(seriesUrl).assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
        assertTrue(runBlocking { library.history.observeLatestVisitPerWork().first() }.isEmpty())

        updatePriority(repository, preferSeries)
        clickRange()
        compose.onNodeWithText("열 링크 선택").assertDoesNotExist()
        updatePriority(repository, preferRidi)
        clickRange()
        compose.runOnIdle { assertEquals(listOf("NAVER_SERIES" to seriesUrl, "RIDI" to ridiUrl), opened) }

        updatePriority(repository, preferSeries.copy(enabled = false))
        clickRange()
        dialogUrl(ridiUrl).assertIsDisplayed()
        dialogUrl(seriesUrl).assertIsDisplayed()
    }

    @Test
    fun samePlatformChoicesRemainAvailableEvenWhenAnotherPlatformHasHigherPriority() {
        val repository = TestPlatformPrioritySettingsRepository(preferRidi)
        showDetail(repository, multipleRidiLinks = true, grouping = HoldingGrouping.PLATFORM)
        awaitPriority(preferRidi)
        clickRow("리디")
        dialogUrl(ridiUrl).assertIsDisplayed()
        dialogUrl(seriesUrl).assertDoesNotExist()
        dialogUrl(otherRidiUrl).performClick()
        compose.runOnIdle { assertEquals(listOf("RIDI" to otherRidiUrl), opened) }
        assertLatestVisit(Platform.RIDI, otherRidiUrl, "3~5권")

        updatePriority(repository, preferSeries)
        clickRow("리디")
        dialogUrl(ridiUrl).assertIsDisplayed()
        dialogUrl(otherRidiUrl).assertIsDisplayed()
        dialogUrl(seriesUrl).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("RIDI" to otherRidiUrl), opened) }
    }

    @Test
    fun changedCandidatesCloseTheOldChooserWithoutOpeningAnyLinkOrReopeningItLater() {
        val repository = TestPlatformPrioritySettingsRepository()
        showDetail(repository)
        awaitPriority(PlatformPrioritySettings())
        clickRange()
        compose.onNodeWithText("열 링크 선택").assertIsDisplayed()
        updatePriority(repository, preferSeries)
        compose.onNodeWithText("열 링크 선택").assertDoesNotExist()
        updatePriority(repository, preferSeries.copy(enabled = false))
        compose.onNodeWithText("열 링크 선택").assertDoesNotExist()
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
        clickRange()
        dialogUrl(ridiUrl).assertIsDisplayed()
        dialogUrl(seriesUrl).performClick()
        compose.runOnIdle { assertEquals(listOf("NAVER_SERIES" to seriesUrl), opened) }
    }

    @Test
    fun changingPriorityDoesNotRestartOrCancelTheLinkAlreadyOpening() {
        val repository = TestPlatformPrioritySettingsRepository(preferSeries)
        val firstLaunch = CompletableDeferred<Boolean>()
        showDetail(repository) { platform, url ->
            opened.add(platform to url)
            if (platform == "NAVER_SERIES") firstLaunch.await() else true
        }
        awaitPriority(preferSeries)
        clickRange()
        val progress = compose.onNodeWithContentDescription("링크를 여는 중", useUnmergedTree = true)
        progress.assertIsDisplayed()
        updatePriority(repository, preferRidi)
        progress.assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf("NAVER_SERIES" to seriesUrl), opened)
            assertTrue(firstLaunch.isActive)
            firstLaunch.complete(false)
        }
        compose.onNodeWithText("링크를 열 수 없습니다.").assertIsDisplayed()
        assertTrue(runBlocking { library.history.observeLatestVisitPerWork().first() }.isEmpty())
        clickRange()
        compose.runOnIdle { assertEquals(listOf("NAVER_SERIES" to seriesUrl, "RIDI" to ridiUrl), opened) }
    }

    @Test
    fun unreadablePrioritySettingsKeepTheOriginalManualChoiceAvailable() {
        val repository = object : PlatformPrioritySettingsRepository {
            override val settings = flow<PlatformPrioritySettings> { throw IOException("unreadable settings") }

            override suspend fun save(settings: PlatformPrioritySettings) = error("Unexpected settings write")
        }
        showDetail(repository)
        awaitPriority(PlatformPrioritySettings())
        clickRange()
        dialogUrl(ridiUrl).assertIsDisplayed()
        dialogUrl(seriesUrl).performClick()
        compose.runOnIdle { assertEquals(listOf("NAVER_SERIES" to seriesUrl), opened) }
    }

    @Test
    fun individualEpisodeAndUnnumberedLinkKeepExactlyTheirSelectedLabels() {
        val unnumbered = "https://page.kakao.com/content/27"
        showDetail(
            priorityRepository = TestPlatformPrioritySettingsRepository(),
            grouping = HoldingGrouping.INDIVIDUAL,
            extraItems = listOf(
                NewWorkItem(Platform.NAVER_SERIES, EditionUnit.EPISODE, seriesUrl, ranges = listOf(1L..12L)),
                NewWorkItem(Platform.KAKAO_PAGE, EditionUnit.VOLUME, unnumbered),
            ),
        )
        awaitPriority(PlatformPrioritySettings())
        clickRow("3권")
        dialogUrl(ridiUrl).performClick()
        assertLatestVisit(Platform.RIDI, ridiUrl, "3권")
        clickRow("범위 미입력")
        assertLatestVisit(Platform.KAKAO_PAGE, unnumbered, null)
        clickRow("연재")
        clickRow("12화")
        assertLatestVisit(Platform.NAVER_SERIES, seriesUrl, "12화")
    }

    private fun assertLatestVisit(
        platform: Platform,
        url: String,
        selection: String?,
    ) {
        val visit = runBlocking {
            val stored = async(Dispatchers.IO) {
                library.history
                    .observeLatestVisitPerWork()
                    .first { it.singleOrNull()?.entry?.url == url }
                    .single()
                    .entry
            }
            compose.waitUntil(5.seconds.inWholeMilliseconds) { stored.isCompleted }
            stored.await()
        }
        assertEquals(platform.name, visit.platform)
        assertEquals(selection, visit.selectionLabel)
    }

    private fun showDetail(
        priorityRepository: PlatformPrioritySettingsRepository,
        multipleRidiLinks: Boolean = false,
        grouping: HoldingGrouping = HoldingGrouping.RANGE,
        extraItems: List<NewWorkItem> = emptyList(),
        openLink: suspend (String, String) -> Boolean = { platform, url ->
            opened.add(platform to url)
            true
        },
    ) {
        val workId = runBlocking {
            library.repository.saveNewWork(
                NewWorkRequest(
                    title = "우선순위 작품",
                    kind = "COMIC",
                    items = buildList {
                        add(
                            NewWorkItem(
                                Platform.RIDI,
                                EditionUnit.VOLUME,
                                ridiUrl,
                                ranges = listOf(
                                    if (multipleRidiLinks) {
                                        1L..2L
                                    } else {
                                        1L..5L
                                    },
                                ),
                            ),
                        )
                        add(NewWorkItem(Platform.NAVER_SERIES, EditionUnit.VOLUME, seriesUrl, ranges = listOf(1L..5L)))
                        if (multipleRidiLinks) add(NewWorkItem(Platform.RIDI, EditionUnit.VOLUME, otherRidiUrl, ranges = listOf(3L..5L)))
                        addAll(extraItems)
                    },
                ),
            )
        }
        instrumentation.runOnMainSync {
            model = DetailViewModel(
                workId = workId,
                observeWorkDetail = ObserveWorkDetailUseCase(library.repository),
                library = library.repository,
                history = library.history,
                covers = TestCoverRepository(CoverStorage(context)),
                naverSeriesLinks = NaverSeriesLinkRepository(MetadataModule.provideHtmlFetcher()),
                groupingSettings = HoldingGroupingSettingsRepository(context),
                prioritySettings = priorityRepository,
            )
            store.put("detail", model)
        }
        compose.setContent {
            val state by model.uiState.collectAsStateWithLifecycle()
            SekariTheme(darkTheme = false) {
                DetailScreen(
                    state = state,
                    grouping = grouping,
                    savedCoverFile = { null },
                    onClose = {},
                    onAddRange = { _, _, _ -> error("Unexpected range write") },
                    onAddPlatform = { _, _, _, _ -> error("Unexpected platform write") },
                    onUpdateWorkInfo = { _, _ -> error("Unexpected work write") },
                    onOpenLink = openLink,
                    onLinkOpened = model::recordLinkOpened,
                )
            }
        }
    }

    private fun updatePriority(
        repository: PlatformPrioritySettingsRepository,
        priority: PlatformPrioritySettings,
    ) {
        runBlocking { repository.save(priority) }
        awaitPriority(priority)
    }

    private fun awaitPriority(priority: PlatformPrioritySettings) {
        runBlocking { withTimeout(5_000) { model.uiState.first { it is DetailState.Ready && it.platformPriority == priority } } }
        compose.waitForIdle()
    }

    private fun clickRange() {
        clickRow("1~5권")
    }

    private fun clickRow(label: String) {
        compose.onNodeWithTag("detailList").performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performClick()
    }

    private fun dialogUrl(url: String) = compose.onNode(hasText(url) and hasAnyAncestor(isDialog()))
}
