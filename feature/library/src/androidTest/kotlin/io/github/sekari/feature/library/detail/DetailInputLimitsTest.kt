package io.github.sekari.feature.library.detail

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryUnitHoldings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DetailInputLimitsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun addPlatformRetainsAcceptedValuesAndRequiresEachRejectedFieldToBeCorrectedAfterRestore() {
        val saved = mutableListOf<Pair<String, LongRange?>>()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            AddPlatformDialog(
                initialUnit = LibraryHoldingUnit.VOLUME,
                saving = false,
                saveError = null,
                onSave = { _, _, url, range -> saved += url to range },
                onClearSaveError = {},
                onDismiss = {},
            )
        }
        val link = compose.onNodeWithTag("detailPlatformLink")
        val start = compose.onNodeWithTag("detailPlatformStart")
        val end = compose.onNodeWithTag("detailPlatformEnd")
        val save = compose.onNodeWithText("추가")
        val url = "https://ridibooks.com/books/1"
        link.performScrollTo().performTextReplacement(url)
        start.performScrollTo().performTextReplacement("1")
        end.performScrollTo().performTextReplacement("3")
        link.performScrollTo().performTextReplacement("a".repeat(MAX_SHARE_LENGTH + 1))
        compose.onNodeWithText(SHARE_LENGTH_ERROR).assertExists()
        save.assertIsNotEnabled()
        val oversizedNumber = "9".repeat(20)
        start.performScrollTo().performTextReplacement(oversizedNumber)
        end.performScrollTo().performTextReplacement(oversizedNumber)
        compose.onNodeWithText(SHARE_LENGTH_ERROR).assertExists()
        restoration.emulateSavedInstanceStateRestore()

        link.assertTextContains(url)
        start.assertTextContains("1")
        end.assertTextContains("3")
        compose.onNodeWithText(SHARE_LENGTH_ERROR).assertExists()
        save.assertIsNotEnabled()
        val revisedUrl = "https://ridibooks.com/books/2"
        link.performScrollTo().performTextReplacement(revisedUrl)
        compose.onNodeWithText("시작 번호는 19자리 이내로 입력해 주세요.").assertExists()
        save.assertIsNotEnabled()
        start.performScrollTo().performTextReplacement("2")
        compose.onNodeWithText("끝 번호는 19자리 이내로 입력해 주세요.").assertExists()
        save.assertIsNotEnabled()
        end.performScrollTo().performTextReplacement(Long.MAX_VALUE.toString())
        save.performClick()
        compose.runOnIdle { assertEquals(listOf(revisedUrl to (2L..Long.MAX_VALUE)), saved) }
    }

    @Test
    fun editLinkRejectsOversizedReplacementAndAcceptsTheExactLimit() {
        val saved = mutableListOf<String>()
        val original = "https://ridibooks.com/books/1"
        val draft = "https://ridibooks.com/books/2"
        val holding = LibraryPlatformHolding(10, original, null, emptyList())
        val edition = LibraryUnitHoldings(1, LibraryHoldingUnit.VOLUME, mapOf("RIDI" to listOf(holding)))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            EditPlatformLinkDialog(
                edition = edition,
                unitLabel = "권",
                saving = false,
                saveError = null,
                onSave = { _, _, text -> saved += text },
                onClearSaveError = {},
                onDismiss = {},
            )
        }
        val input = compose.onNodeWithTag("editPlatformLinkInput")
        input.performScrollTo().performTextReplacement(draft)
        input.performScrollTo().performTextReplacement("a".repeat(MAX_SHARE_LENGTH + 1))
        restoration.emulateSavedInstanceStateRestore()
        input.assertTextContains(draft)
        compose.onNodeWithText(SHARE_LENGTH_ERROR).assertExists()
        compose.onNodeWithText("저장").assertIsNotEnabled()
        val share = draft.padEnd(MAX_SHARE_LENGTH)
        input.performScrollTo().performTextReplacement(share)
        compose.onNodeWithText("저장").performClick()
        compose.runOnIdle { assertEquals(listOf(share), saved) }
    }
}
