package io.github.sekari.feature.library.detail

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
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
class EditHoldingRangeDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val first = LibraryHoldingRange(91, 1L..3L)
    private val last = LibraryHoldingRange(42, 4L..8L)
    private val link = LibraryPlatformHolding(7, "https://ridibooks.com/books/7", null, listOf(first, last))
    private val other = LibraryPlatformHolding(9, "https://ridibooks.com/books/9", null, listOf(LibraryHoldingRange(35, 11L..12L)))
    private val edition = LibraryUnitHoldings(1, LibraryHoldingUnit.VOLUME, mapOf("RIDI" to listOf(link, other)))

    @Test
    fun recentRangeIsSelectedAndFailedDraftSurvivesRestoration() {
        val error = mutableStateOf<String?>(null)
        val saving = mutableStateOf(false)
        val submitted = mutableListOf<Triple<Long, List<LibraryHoldingRange>, LongRange>>()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            EditHoldingRangeDialog(
                edition = edition,
                unitLabel = "권",
                recentRangeId = last.rangeId,
                saving = saving.value,
                saveError = error.value,
                onDismiss = {},
                onClearSaveError = { error.value = null },
                onSave = { linkId, originals, range ->
                    submitted += Triple(linkId, originals, range)
                    saving.value = true
                },
            )
        }
        compose.onNodeWithTag("editRange-42").assertIsSelected()
        compose.onNodeWithText("방금 추가한 범위예요", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("저장").assertIsNotEnabled()
        val end = compose.onNodeWithTag("editRangeEnd")
        end.performScrollTo().performTextReplacement("12")
        compose.onNodeWithText("저장").performClick()
        compose.onNodeWithText("저장 중").assertIsNotEnabled()
        end.assertIsNotEnabled()
        compose.runOnIdle {
            saving.value = false
            error.value = "다른 보유 범위와 겹쳐요."
        }
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("다른 보유 범위와 겹쳐요.").assertExists()
        end.assertTextContains("12").performScrollTo().performTextReplacement("6")
        compose.onNodeWithText("다른 보유 범위와 겹쳐요.").assertDoesNotExist()
        compose.onNodeWithText("저장").performClick()
        compose.runOnIdle {
            assertEquals(listOf(Triple(7L, listOf(last), 4L..12L), Triple(7L, listOf(last), 4L..6L)), submitted)
        }
    }

    @Test
    fun requiresReselectionIfStoredRangesChangeWhileEditingAGroup() {
        val current = mutableStateOf(edition)
        val updated = listOf(first.copy(numbers = 1L..4L), last.copy(numbers = 5L..8L))
        val submitted = mutableListOf<Triple<Long, List<LibraryHoldingRange>, LongRange>>()
        compose.setContent {
            EditHoldingRangeDialog(
                edition = current.value,
                unitLabel = "권",
                recentRangeId = null,
                saving = false,
                saveError = null,
                onDismiss = {},
                onClearSaveError = {},
                onSave = { linkId, originals, range -> submitted += Triple(linkId, originals, range) },
            )
        }
        compose.onNodeWithTag("editRange-42").assertDoesNotExist()
        compose.onNodeWithText("방금 추가한 범위예요", useUnmergedTree = true).assertDoesNotExist()
        val group = compose.onNodeWithTag("editRange-91")
        group.assertTextContains("리디 · 항목 1 · 1~8권").performScrollTo().performClick()
        val end = compose.onNodeWithTag("editRangeEnd")
        end.performScrollTo().performTextReplacement("7")
        compose.runOnIdle {
            current.value = edition.copy(holdingsByPlatform = mapOf("RIDI" to listOf(link.copy(ranges = updated), other)))
        }
        end.assertTextContains("7")
        compose.onNodeWithText("보유 범위가 변경됐어요. 수정할 범위를 다시 선택해 주세요.").assertExists()
        compose.onNodeWithText("저장").assertIsNotEnabled()
        group.performScrollTo().performClick()
        end.assertTextContains("8").performScrollTo().performTextReplacement("6")
        compose.onNodeWithText("저장").performClick()
        compose.runOnIdle { assertEquals(listOf(Triple(7L, updated, 1L..6L)), submitted) }
    }
}
