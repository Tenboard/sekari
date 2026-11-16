package io.github.sekari.feature.library

import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.Edition
import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.Work
import io.github.sekari.ui.theme.SekariTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun searchingFiltersTitlesAndKeepsAddAndMoreActions() {
        var additions = 0
        compose.setContent { TestLibrary(onAdd = { additions++ }) }

        compose.onNodeWithContentDescription("서재 검색").performClick()
        searchInput().performTextInput("별")

        compose.onNodeWithContentDescription("별을 따라 걷는 밤", substring = true).assertIsDisplayed()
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

    private fun searchInput() = compose.onNode(hasSetTextAction() and hasContentDescription("서재 검색"))

    @Composable
    private fun TestLibrary(onAdd: () -> Unit = {}) {
        var query by rememberSaveable { mutableStateOf("") }
        SekariTheme(darkTheme = false) {
            LibraryScreen(
                entries = entries,
                search = query,
                loading = false,
                error = null,
                padding = PaddingValues(),
                onSearch = { query = it },
                onEntry = {},
                onAdd = onAdd,
            )
        }
    }

    private val entries =
        listOf("별을 따라 걷는 밤", "책장 속 작은 모험").mapIndexed { index, title ->
            val id = index.toLong() + 1
            LibraryEntry(Edition(id, id), Work(id, title, "COMIC"), emptyList())
        }
}
