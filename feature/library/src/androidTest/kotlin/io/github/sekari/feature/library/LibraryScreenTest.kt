package io.github.sekari.feature.library

import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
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
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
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
    fun narrowShelfKeepsThreeFullWidthCoversAtNormalAndLargeFontSizes() {
        var fontScale by mutableStateOf(1f)
        val fourCards = cards + cards.map { it.copy(workId = it.workId + 2) }
        compose.setContent {
            val density = Density(LocalDensity.current.density, fontScale)
            CompositionLocalProvider(LocalDensity provides density) {
                Box(modifier = Modifier.width(320.dp)) {
                    TestLibrary(shelf = LibraryShelfState.Ready(fourCards))
                }
            }
        }

        for (scale in listOf(1f, 2f)) {
            compose.runOnIdle { fontScale = scale }
            val grid = compose.onNodeWithTag("libraryGrid").getUnclippedBoundsInRoot()
            val (first, second, third, fourth) = fourCards.map {
                compose.onNodeWithTag("book-${it.workId}").getUnclippedBoundsInRoot()
            }
            assertEquals(first.top, second.top)
            assertEquals(first.top, third.top)
            assertEquals(first.left, fourth.left)
            assertTrue(fourth.top > first.bottom)
            assertEquals(8f, (first.left - grid.left).value, 1f)
            assertEquals(4f, (second.left - first.right).value, 1f)
            assertEquals(4f, (third.left - second.right).value, 1f)
            assertEquals(8f, (grid.right - third.right).value, 1f)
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
        compose.onNodeWithText("정렬 (준비 중)").assertIsDisplayed().assertIsNotEnabled()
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
        onRefresh: () -> Unit = {},
        onAdd: () -> Unit = {},
        onOpenWork: (Long) -> Unit = {},
    ) {
        var query by rememberSaveable { mutableStateOf("") }
        SekariTheme(darkTheme = false) {
            LibraryScreen(
                shelf = shelf,
                search = query,
                padding = PaddingValues(),
                onSearch = { query = it },
                savedCoverFile = { null },
                onRefresh = onRefresh,
                onAdd = onAdd,
                onOpenWork = onOpenWork,
            )
        }
    }

    private val cards =
        listOf(
            LibraryCardSummary(workId = 1, title = "별을 따라 걷는 밤", kind = "COMIC"),
            LibraryCardSummary(workId = 2, title = "책장 속 작은 모험", kind = "COMIC"),
        )
}
