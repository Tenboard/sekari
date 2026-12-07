package io.github.sekari.feature.library

import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.Work
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.usecase.ObserveLibraryCardsUseCase
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun shelfFitsCoversToTheAvailableWidthAtBothFontSizes() {
        var width by mutableStateOf(320.dp)
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(width, 760.dp))) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    TestLibrary(shelf = LibraryShelfState.Ready(manyBooks))
                }
            }
        }
        // Widths at and above 600dp have already given 80dp to the root navigation rail.
        val widths = listOf(320.dp, 360.dp, 520.dp, 640.dp, 650.dp, 820.dp, 880.dp)
        for (scale in listOf(1f, 2f)) {
            for (contentWidth in widths) {
                compose.runOnIdle {
                    width = contentWidth
                    fontScale = scale
                }
                val grid = compose.onNodeWithTag("libraryGrid").fetchSemanticsNode()
                val density = grid.layoutInfo.density
                val first = bookBounds(1)
                var columns = 1
                while (bookBounds(columns + 1).top == first.top) columns++
                val last = bookBounds(columns)
                val next = bookBounds(columns + 1)
                assertEquals(first.left, next.left, 1f)
                assertTrue(next.top > first.bottom)
                with(density) {
                    val minWidth = 100.dp.roundToPx()
                    val gap = 4.dp.roundToPx()
                    val available = grid.size.width - 2 * 8.dp.roundToPx()
                    // Cell widths and gaps are rounded independently on fractional densities.
                    assertTrue(last.width >= minWidth)
                    assertTrue((columns + 1) * minWidth + columns * gap > available)
                    if (contentWidth == 650.dp) assertEquals(6, columns)
                    assertEquals(8.dp.roundToPx().toFloat(), first.left - grid.boundsInWindow.left, 1f)
                    assertEquals(8.dp.roundToPx().toFloat(), grid.boundsInWindow.right - last.right, 1f)
                    assertEquals(gap.toFloat(), bookBounds(2).left - first.right, 1f)
                }
            }
        }
    }

    @Test
    fun wideSearchKeepsOneMatchInItsColumnAndOpensThatWork() {
        var opened = 0L
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(640.dp, 700.dp))) {
                TestLibrary(
                    shelf = LibraryShelfState.Ready(manyBooks),
                    onOpenWork = { opened = it },
                )
            }
        }
        val firstColumn = bookBounds(1)
        compose.onNodeWithContentDescription("서재 검색").performClick()

        searchInput().performTextInput("작품 72")
        compose.onNodeWithText("1작품").assertIsDisplayed()
        val onlyMatch = bookBounds(72)
        assertEquals(firstColumn.left, onlyMatch.left, 1f)
        assertEquals(firstColumn.right, onlyMatch.right, 1f)
        compose.onNodeWithTag("book-72").performClick()
        compose.runOnIdle { assertEquals(72L, opened) }
        compose.onNodeWithContentDescription("검색어 지우기").performClick()
        searchInput().performTextInput("없는 작품")
        searchInput().performImeAction()
        compose.onNodeWithText("검색 결과가 없어요").assertIsDisplayed()
        compose.onNodeWithTag("book-72").assertDoesNotExist()
        compose.onNodeWithText("검색어 지우기").performClick()
        compose.onNodeWithText("72작품").assertIsDisplayed()
    }

    private fun bookBounds(id: Int) = compose.onNodeWithTag("book-$id").fetchSemanticsNode().boundsInWindow

    private fun bookTop(id: Int) =
        compose.onNodeWithTag("book-$id").getUnclippedBoundsInRoot().top -
            compose.onNodeWithTag("libraryGrid").getUnclippedBoundsInRoot().top

    @Test
    fun resizingAndRecreatingTheGridKeepsTheScrolledWorkAndOffset() {
        var width by mutableStateOf(360.dp)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(720.dp, 700.dp))) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.width(width)) { TestLibrary(shelf = LibraryShelfState.Ready(manyBooks)) }
                }
            }
        }
        val grid = compose.onNodeWithTag("libraryGrid")
        // Book 22 starts a three-column row but is in the middle of a six-column row.
        grid.performScrollToIndex(22)
        grid.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 72f) }
        val narrowTop = bookTop(22)
        assertTrue(narrowTop < 0.dp)
        assertTrue(bookBounds(25).top > bookBounds(22).top)
        compose.runOnIdle { width = 640.dp }
        assertEquals(narrowTop.value, bookTop(22).value, 1f)
        assertEquals(bookBounds(19).top, bookBounds(22).top, 1f)

        grid.performScrollToIndex(31)
        grid.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 90f) }
        val wideTop = bookTop(31)
        assertTrue(wideTop < 0.dp)
        compose.runOnIdle { width = 360.dp }
        assertEquals(wideTop.value, bookTop(31).value, 1f)
        restoration.emulateSavedInstanceStateRestore()
        assertEquals(wideTop.value, bookTop(31).value, 1f)
    }

    @Test
    fun returningToAReloadedShelfRestoresTheWorkByIdAndOffset() {
        var showingShelf by mutableStateOf(true)
        var shelf by mutableStateOf<LibraryShelfState>(LibraryShelfState.Ready(manyBooks))
        compose.setContent {
            RestorableShelf(
                showing = showingShelf,
                shelf = shelf,
            )
        }
        val grid = compose.onNodeWithTag("libraryGrid")
        grid.performScrollToIndex(31)
        grid.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 72f) }
        val previousTop = bookTop(31)
        compose.runOnIdle { showingShelf = false }
        grid.assertDoesNotExist()
        compose.runOnIdle {
            shelf = LibraryShelfState.Loading()
            showingShelf = true
        }
        compose.onNodeWithContentDescription("서재 불러오는 중").assertIsDisplayed()
        compose.runOnIdle { shelf = LibraryShelfState.Failed(null) }
        compose.onNodeWithText("다시 불러오기").assertIsDisplayed()
        compose.runOnIdle { shelf = LibraryShelfState.Ready(manyBooks.drop(5)) }
        assertEquals(previousTop.value, bookTop(31).value, 1f)
    }

    @Test
    fun returningAfterAMergeKeepsTheNextSearchResultAtTheSameOffset() {
        val works = manyBooks.map { if (it.workId <= 3) it.copy(title = "다른 제목") else it }
        var showingShelf by mutableStateOf(true)
        var shelf by mutableStateOf<LibraryShelfState>(LibraryShelfState.Ready(works))
        compose.setContent {
            RestorableShelf(
                showing = showingShelf,
                shelf = shelf,
            )
        }
        compose.onNodeWithContentDescription("서재 검색").performClick()
        searchInput().performTextInput("작품")
        searchInput().performImeAction()
        val grid = compose.onNodeWithTag("libraryGrid")
        grid.performScrollToIndex(28)
        grid.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 72f) }
        val previousTop = bookTop(31)
        assertTrue(previousTop < 0.dp)

        compose.runOnIdle { showingShelf = false }
        grid.assertDoesNotExist()
        compose.runOnIdle {
            // The cached results now have a refresh-error banner above the first work.
            shelf = LibraryShelfState.Failed(works.filterNot { it.workId == 31L })
            showingShelf = true
        }
        assertEquals(previousTop.value, bookTop(32).value, 1f)
    }

    @Test
    fun missingWorkBeyondTheNewEndShowsTheLastRowAndAnEmptyShelfClearsThePosition() {
        var showingShelf by mutableStateOf(true)
        var shelf by mutableStateOf<LibraryShelfState>(LibraryShelfState.Ready(manyBooks))
        compose.setContent {
            RestorableShelf(
                showing = showingShelf,
                shelf = shelf,
            )
        }
        val grid = compose.onNodeWithTag("libraryGrid")
        grid.performScrollToIndex(31)
        compose.onNodeWithTag("book-31").assertIsDisplayed()

        fun returnWith(works: List<LibraryCardSummary>) {
            compose.runOnIdle { showingShelf = false }
            grid.assertDoesNotExist()
            compose.runOnIdle {
                shelf = LibraryShelfState.Ready(works)
                showingShelf = true
            }
        }

        returnWith(manyBooks.take(18))
        compose.onNodeWithTag("book-18").assertIsDisplayed()
        returnWith(emptyList())
        compose.onNodeWithText("서재를 채워 보세요").assertIsDisplayed()
        compose.runOnIdle { shelf = LibraryShelfState.Ready(manyBooks) }
        compose.onNodeWithTag("book-1").assertIsDisplayed()
    }

    @Composable
    private fun RestorableShelf(
        showing: Boolean,
        shelf: LibraryShelfState,
    ) {
        DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 700.dp))) {
            val pages = rememberSaveableStateHolder()
            if (showing) pages.SaveableStateProvider(key = "shelf") { TestLibrary(shelf = shelf) }
        }
    }

    @Test
    fun loadingAndFailureNeverReportAnEmptyShelfOrAnInventedCount() {
        var shelf by mutableStateOf<LibraryShelfState>(LibraryShelfState.Loading())
        var added = false
        compose.setContent {
            TestLibrary(shelf = shelf, onAdd = { added = true })
        }

        compose.onAllNodesWithContentDescription("서재 불러오는 중").assertCountEquals(1)
        compose.onNodeWithText("0작품").assertDoesNotExist()
        compose.onNodeWithText("서재를 채워 보세요").assertDoesNotExist()

        compose.runOnIdle { shelf = LibraryShelfState.Failed(null) }
        compose.onNodeWithText("서재를 불러오지 못했어요").assertIsDisplayed()
        compose.onNodeWithText("다시 불러오기").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithContentDescription("서재 불러오는 중").assertDoesNotExist()
        compose.onNodeWithText("0작품").assertDoesNotExist()
        compose.onNodeWithText("서재를 채워 보세요").assertDoesNotExist()

        compose.runOnIdle { shelf = LibraryShelfState.Ready(emptyList()) }
        compose.onNodeWithText("0작품").assertIsDisplayed()
        compose.onNodeWithText("서재를 채워 보세요").assertIsDisplayed()
        compose.onNodeWithText("작품 추가").performClick()
        compose.runOnIdle { assertTrue(added) }
        compose.runOnIdle { shelf = LibraryShelfState.Loading(emptyList()) }
        compose.onNodeWithText("0작품").assertIsDisplayed()
        compose.onNodeWithContentDescription("서재 불러오는 중").assertDoesNotExist()
    }

    @Test
    fun onlyPullingPastTheThresholdAtTheTopRefreshesTheShelf() {
        val manyCards = (1L..90L).map { cards.first().copy(workId = it) }
        var requests = 0
        compose.setContent { TestLibrary(shelf = LibraryShelfState.Ready(manyCards), onRefresh = { requests++ }) }
        val grid = compose.onNodeWithTag("libraryGrid")

        grid.performScrollToIndex(64)
        grid.performTouchInput { swipeDown() }
        compose.runOnIdle { assertEquals(0, requests) }

        grid.performScrollToIndex(0)
        grid.performTouchInput { swipeDown(startY = centerY, endY = centerY + 32.dp.toPx()) }
        compose.runOnIdle { assertEquals(0, requests) }
        grid.performTouchInput { swipeDown() }
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test
    fun clearingAnEmptySearchShowsAllWorksInPlace() {
        compose.setContent { TestLibrary() }
        compose.onNodeWithContentDescription("서재 검색").performClick()
        searchInput().performTextInput("없는 작품")
        compose.onNodeWithText("검색 결과가 없어요").assertIsDisplayed()
        compose.onNodeWithText("0작품").assertIsDisplayed()
        compose.onNodeWithText("검색어 지우기").performClick()
        compose.onNodeWithText("2작품").assertIsDisplayed()
        compose.onNodeWithTag("book-1").assertIsDisplayed()
        searchInput().assertIsDisplayed()
    }

    @Test
    fun searchingFiltersTitlesAndKeepsAddAndMoreActions() {
        var additions = 0
        compose.setContent { TestLibrary(onAdd = { additions++ }) }

        compose.onNodeWithContentDescription("서재 검색").performClick()
        searchInput().performTextInput("별")

        compose.onNodeWithContentDescription("별을 따라 걷는 밤", substring = true).assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithContentDescription("책장 속 작은 모험", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("작품 추가").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, additions) }
        searchInput().assertTextEquals("별")
        compose.onNodeWithContentDescription("서재 더보기").assertIsDisplayed().performClick()
        compose.onNodeWithText("작품 선택").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("정렬 (준비 중)").assertDoesNotExist()
    }

    @Test
    fun closingSearchRestoresAllBooksAndClearsTheNextSearch() {
        compose.setContent { TestLibrary() }

        compose.onNodeWithContentDescription("서재 검색").performClick()
        searchInput().performTextInput("별")
        compose.onNodeWithContentDescription("검색 종료").performClick()

        searchInput().assertDoesNotExist()
        compose.onNodeWithText("서재").assertIsDisplayed()
        compose.onNodeWithContentDescription("별을 따라 걷는 밤", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("책장 속 작은 모험", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("서재 검색").performClick()
        searchInput().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test
    fun systemBackClosesSearchAndClearsItsQuery() {
        compose.setContent { TestLibrary() }

        compose.onNodeWithContentDescription("서재 검색").performClick()
        searchInput().performTextInput("별")
        compose.runOnIdle {
            compose.activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(
                compose.activity.window.decorView.windowToken,
                0,
            )
        }
        compose.waitForIdle()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

        searchInput().assertDoesNotExist()
        compose.onNodeWithContentDescription("책장 속 작은 모험", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("서재 검색").performClick()
        searchInput().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test
    fun restorationKeepsEmptySearchModeAndEnteredQuery() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { TestLibrary() }

        compose.onNodeWithContentDescription("서재 검색").performClick()
        restoration.emulateSavedInstanceStateRestore()
        searchInput().assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.onNodeWithContentDescription("검색 종료").assertIsDisplayed()

        searchInput().performTextInput("별")
        restoration.emulateSavedInstanceStateRestore()
        searchInput().assertIsDisplayed().assertTextEquals("별")
        compose.onNodeWithContentDescription("별을 따라 걷는 밤", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("책장 속 작은 모험", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("작품 추가").assertIsDisplayed()
        compose.onNodeWithContentDescription("서재 더보기").assertIsDisplayed()
    }

    @Test
    fun aWorkWithVolumesAndEpisodesGetsOneCardAndASameTitleWorkGetsItsOwn() =
        runBlocking {
            InMemoryLibrary(compose.activity).use { library ->
                val request = NewWorkRequest(title = "동명 만화", kind = "COMIC")
                val volume = NewWorkItem(platform = Platform.RIDI, unit = EditionUnit.VOLUME, ranges = listOf(1L..3L))
                val episode = NewWorkItem(platform = Platform.NAVER_SERIES, unit = EditionUnit.EPISODE, ranges = listOf(1L..10L))
                val withEditionsId = library.repository.saveNewWork(request.copy(items = listOf(volume, episode)))
                val titleOnlyId = library.repository.saveNewWork(request)
                val items = ObserveLibraryCardsUseCase(library.repository)().first()
                val opened = mutableListOf<Long>()
                compose.setContent {
                    TestLibrary(
                        shelf = LibraryShelfState.Ready(items),
                        onOpenWork = { opened.add(it) },
                    )
                }

                val description = "${request.title}, 만화"
                compose.onNodeWithText("2작품").assertIsDisplayed()
                compose.onAllNodesWithContentDescription(description).assertCountEquals(2)
                for (workId in listOf(withEditionsId, titleOnlyId)) {
                    compose
                        .onNodeWithTag("book-$workId")
                        .assert(hasContentDescription(description))
                        .assertIsDisplayed()
                        .performClick()
                }
                compose.runOnIdle { assertEquals(listOf(withEditionsId, titleOnlyId), opened) }
            }
        }

    @Test
    fun entrySheetOnlyNumbersAndOpensAvailableLinks() {
        val work = Work(id = 1, title = "별을 따라 걷는 밤", kind = "COMIC")
        val entry = LibraryEntry(edition = Edition(id = 1, workId = work.id), work = work, links = emptyList())
        val holding = PlatformLink(editionId = entry.edition.id, platform = "NAVER_SERIES")
        val url = "https://link.ridi.com/example?from=share"
        val link =
            PlatformLink(
                editionId = entry.edition.id,
                platform = "RIDI",
                url = url,
                finalUrl = "https://ridibooks.com/books/1",
            )
        var links by mutableStateOf(listOf(holding))
        var openedUrl: String? = null
        compose.setContent {
            SekariTheme(darkTheme = false) {
                LibraryEntrySheet(
                    entry = entry.copy(links = links),
                    onDismiss = {},
                    openUrl = { openedUrl = it },
                )
            }
        }

        compose.onNodeWithText("저장된 링크가 없어요.").assertIsDisplayed()
        compose.onNodeWithText("네이버 시리즈 열기").assertDoesNotExist()

        compose.runOnIdle { links = listOf(holding, link) }
        compose.onNodeWithText("저장된 링크가 없어요.").assertDoesNotExist()
        compose.onNodeWithText("네이버 시리즈 열기").assertDoesNotExist()
        compose.onNodeWithContentDescription("${entry.work.title}, 리디 링크 1 열기").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(url, openedUrl) }
    }

    private fun searchInput() = compose.onNode(hasSetTextAction() and hasContentDescription("서재 검색"))

    @Composable
    private fun TestLibrary(
        shelf: LibraryShelfState = LibraryShelfState.Ready(cards),
        padding: PaddingValues = PaddingValues(),
        onRefresh: () -> Unit = {},
        onAdd: () -> Unit = {},
        onOpenWork: (Long) -> Unit = {},
    ) {
        var query by rememberSaveable { mutableStateOf("") }
        SekariTheme(darkTheme = false) {
            LibraryScreen(
                shelf = shelf,
                search = query,
                padding = padding,
                onSearch = { query = it },
                savedCoverFile = { null },
                onRefresh = onRefresh,
                onAdd = onAdd,
                onOpenWork = onOpenWork,
            )
        }
    }

    private val manyBooks = (1L..72L).map { LibraryCardSummary(workId = it, title = "작품 $it", kind = "COMIC") }

    private val cards =
        listOf(
            LibraryCardSummary(workId = 1, title = "별을 따라 걷는 밤", kind = "COMIC"),
            LibraryCardSummary(workId = 2, title = "책장 속 작은 모험", kind = "COMIC"),
        )
}
