package io.github.sekari.feature.library.detail

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.domain.model.LibraryHoldingRange
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryUnitHoldings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditPlatformLinkDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun volumes(vararg holdings: LibraryPlatformHolding) =
        LibraryUnitHoldings(1, LibraryHoldingUnit.VOLUME, mapOf("RIDI" to holdings.toList()))

    @Test
    fun duplicateOriginalUrlsSubmitTheSelectedLinkAndRestoreItsDraft() {
        val original = "https://link.ridi.com/shared"
        val first = LibraryPlatformHolding(10, original, "https://ridibooks.com/books/10", listOf(LibraryHoldingRange(31, 1L..3L)))
        val second = LibraryPlatformHolding(20, original, "https://ridibooks.com/books/20", listOf(LibraryHoldingRange(32, 1L..3L)))
        val edition = volumes(first, second)
        val shared = "새 공유 제목\nhttps://ridibooks.com/books/200?from=share&tag=a%2Fb"
        val saving = mutableStateOf(false)
        val error = mutableStateOf<String?>(null)
        val submissions = mutableListOf<Triple<Long, String?, String>>()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            EditPlatformLinkDialog(
                edition = edition,
                unitLabel = "권",
                saving = saving.value,
                saveError = error.value,
                onSave = { id, expected, raw ->
                    submissions += Triple(id, expected, raw)
                    saving.value = true
                },
                onClearSaveError = { error.value = null },
                onDismiss = {},
            )
        }

        val firstChoice = compose.onNodeWithTag("editLinkTarget-10")
        val secondChoice = compose.onNodeWithTag("editLinkTarget-20")
        firstChoice.assertIsNotSelected().assertTextContains("리디").assertTextContains("1~3권")
        secondChoice.assertIsNotSelected().assertTextContains("리디").assertTextContains("1~3권")
        firstChoice.assertTextContains("작품 주소 ${first.finalUrl}")
        secondChoice.assertTextContains("작품 주소 ${second.finalUrl}")
        compose.onNodeWithText("원본 #", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("editPlatformLinkInput").assertDoesNotExist()
        secondChoice.performScrollTo().performClick()
        val input = compose.onNodeWithTag("editPlatformLinkInput")
        input.assertTextContains(original)
        compose.onNodeWithText("저장").assertIsNotEnabled()
        input.performScrollTo().performTextReplacement(shared)
        compose.onNodeWithText("저장").performClick()
        restoration.emulateSavedInstanceStateRestore()
        input.assertIsNotEnabled().assertTextContains(shared)
        secondChoice.assertIsSelected().assertIsNotEnabled()
        compose.onNodeWithText("저장 중").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(listOf(Triple(20L, original, shared)), submissions)
            saving.value = false
            error.value = "같은 단위에 이미 등록된 링크예요."
        }
        compose.onNodeWithText("같은 단위에 이미 등록된 링크예요.").assertExists()
        input.assertTextContains(shared)
        val revised = "https://ridibooks.com/books/201"
        input.performScrollTo().performTextReplacement(revised)
        compose.onNodeWithText("같은 단위에 이미 등록된 링크예요.").assertDoesNotExist()
        compose.onNodeWithText("저장").performClick()
        compose.runOnIdle { assertEquals(listOf(Triple(20L, original, shared), Triple(20L, original, revised)), submissions) }
    }

    @Test
    fun matchingOriginalsKeepTheSelectedLinkWhenAnotherLinksRangeChanges() {
        val url = "https://link.ridi.com/shared"
        val range = LibraryHoldingRange(31, 1L..3L)
        val first = LibraryPlatformHolding(10, url, null, listOf(range))
        val second = first.copy(linkId = 20, finalUrl = url, ranges = listOf(range.copy(rangeId = 32)))
        val current = mutableStateOf(volumes(first, second))
        val submissions = mutableListOf<Triple<Long, String?, String>>()
        compose.setContent {
            EditPlatformLinkDialog(
                edition = current.value,
                unitLabel = "권",
                saving = false,
                saveError = null,
                onSave = { id, expected, raw -> submissions += Triple(id, expected, raw) },
                onClearSaveError = {},
                onDismiss = {},
            )
        }

        compose.onNodeWithText("작품 주소 $url").assertDoesNotExist()
        compose.onNodeWithText("리디 · 원본 #10").assertExists()
        compose.onNodeWithText("리디 · 원본 #20").performScrollTo().performClick()
        val input = compose.onNodeWithTag("editPlatformLinkInput")
        val revised = "https://ridibooks.com/books/200"
        input.performScrollTo().performTextReplacement(revised)
        compose.onNodeWithText("저장").performClick()
        compose.runOnIdle {
            assertEquals(listOf(Triple(20L, url, revised)), submissions)
            current.value = volumes(first.copy(ranges = listOf(range.copy(numbers = 4L..6L))), second)
        }
        compose.onNodeWithText("원본 #", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("editLinkTarget-20").assertIsSelected()
        input.assertTextContains(revised).performScrollTo().performTextReplacement("$revised/updated")
        compose.onNodeWithText("저장").performClick()
        compose.runOnIdle { assertEquals(listOf(Triple(20L, url, revised), Triple(20L, url, "$revised/updated")), submissions) }
    }

    @Test
    fun aChangedLinkNeedsExplicitReselectionToAdvanceTheExpectedUrl() {
        val link = LibraryPlatformHolding(10, null, null, listOf(LibraryHoldingRange(31, 1L..3L)))
        val current = mutableStateOf(volumes(link))
        val draft = "https://naver.me/manually-selected"
        val external = "https://ridibooks.com/books/10"
        val submissions = mutableListOf<Triple<Long, String?, String>>()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            EditPlatformLinkDialog(
                edition = current.value,
                unitLabel = "권",
                saving = false,
                saveError = null,
                onSave = { id, expected, raw -> submissions += Triple(id, expected, raw) },
                onClearSaveError = {},
                onDismiss = {},
            )
        }

        val input = compose.onNodeWithTag("editPlatformLinkInput")
        val save = compose.onNodeWithText("저장")
        save.assertIsNotEnabled()
        input.performScrollTo().performTextReplacement(draft)
        save.performClick()
        compose.runOnIdle {
            assertEquals(listOf(Triple(10L, null, draft)), submissions)
            current.value = volumes(link.copy(originalUrl = external))
        }
        restoration.emulateSavedInstanceStateRestore()
        val choice = compose.onNodeWithTag("editLinkTarget-10")
        choice.assertIsNotSelected()
        input.assertTextContains(draft)
        save.assertIsNotEnabled()
        choice.performScrollTo().performClick()
        input.assertTextContains(draft)
        save.performClick()
        compose.runOnIdle { assertEquals(listOf(Triple(10L, null, draft), Triple(10L, external, draft)), submissions) }
    }
}
