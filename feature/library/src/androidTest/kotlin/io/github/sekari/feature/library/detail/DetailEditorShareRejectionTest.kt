package io.github.sekari.feature.library.detail

import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryHoldingRange
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryUnitHoldings
import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.feature.library.ShareRejectionQueue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class DetailEditorShareRejectionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val incoming = ShareRejectionQueue()

    @Test
    fun pendingReasonsFollowTheFocusedWindowAndOnlyTheUnseenReasonReturnsToDetail() {
        val groupingError = "묶음 정렬을 저장하지 못했어요."
        val blank = "공유한 내용이 비어 있어요."
        val tooLong = "공유 내용이 너무 길어요."
        showDetail(groupingError)
        compose.onNodeWithText(groupingError).assertIsDisplayed()
        compose.runOnIdle {
            incoming.add(blank)
            incoming.add(tooLong)
        }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.runOnUiThread { incoming.pendingReasons().isEmpty() } }
        compose.onNodeWithText(blank).assertDoesNotExist()
        openEditor("플랫폼 추가")

        assertNoticeInEditor(blank)
        compose.onNodeWithText(tooLong).assertDoesNotExist()
        compose.onNodeWithText("취소").performClick()
        val detailNotice = hasText(tooLong) and !hasAnyAncestor(isDialog())
        compose.waitUntil(10.seconds.inWholeMilliseconds) {
            compose.mainClock.advanceTimeBy(1.seconds.inWholeMilliseconds)
            compose.onAllNodes(detailNotice).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(detailNotice).assertIsDisplayed()
        compose.onNodeWithText(blank).assertDoesNotExist()
    }

    @Test
    fun pendingReasonReturnsToDetailIfTheEditedHoldingUnitDisappears() {
        val work = showDetail()
        openEditor("보유 범위 수정")
        val first = "공유한 내용이 비어 있어요."
        val next = "공유 내용이 너무 길어요."
        compose.runOnIdle {
            incoming.add(first)
            incoming.add(next)
        }
        assertNoticeInEditor(first)
        compose.onNodeWithText(next).assertDoesNotExist()

        compose.runOnIdle { work.value = work.value.copy(unitHoldings = emptyList()) }
        compose.onNodeWithTag("editRangeEnd").assertDoesNotExist()
        val bodyNotice = hasText(next) and !hasAnyAncestor(isDialog())
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(bodyNotice).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(bodyNotice).assertIsDisplayed()
        compose.onNodeWithText(first).assertDoesNotExist()
    }

    @Test
    fun editingExistingRangesAndLinksKeepsTheUnsavedValueWhenAShareIsRejected() {
        showDetail()

        fun verifyEditor(
            menu: String,
            tag: String,
            draft: String,
        ) {
            openEditor(menu)
            val field = compose.onNodeWithTag(tag)
            field.performTextReplacement(draft)
            val reason = "공유한 내용이 비어 있어요."
            compose.runOnIdle { incoming.add(reason) }
            assertNoticeInEditor(reason)
            field.assertTextContains(draft)
            compose.onNodeWithText("저장").assertIsEnabled()
            compose.onNodeWithText("취소").performClick()
            compose.onNodeWithText(reason).assertDoesNotExist()
        }
        verifyEditor("보유 범위 수정", "editRangeEnd", "6")
        verifyEditor("플랫폼 링크 수정", "editPlatformLinkInput", "https://ridibooks.com/books/22")
    }

    private fun showDetail(initialError: String? = null): MutableState<LibraryWorkDetail> {
        val holding = LibraryPlatformHolding(11, "https://ridibooks.com/books/11", null, listOf(LibraryHoldingRange(21, 1L..3L)))
        val volumes = LibraryUnitHoldings(2, LibraryHoldingUnit.VOLUME, mapOf("RIDI" to listOf(holding)))
        val work = mutableStateOf(LibraryWorkDetail(LibraryCardSummary(1, "달빛", "COMIC"), null, listOf(volumes)))
        var groupingError by mutableStateOf(initialError)
        compose.setContent {
            DetailScreen(
                state = DetailState.Ready(work.value),
                savedCoverFile = { null },
                onClose = { error("Unexpected navigation") },
                onUpdateWorkInfo = { _, _ -> error("Unexpected work edit") },
                onAddPlatform = { _, _, _, _ -> error("Unexpected platform save") },
                onAddRange = { _, _, _ -> error("Unexpected range save") },
                onOpenLink = { _, _ -> error("Unexpected link launch") },
                groupingError = groupingError,
                onClearGroupingError = { groupingError = null },
                shareRejections = incoming,
            )
        }
        return work
    }

    private fun openEditor(menu: String) {
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText(menu).performClick()
    }

    private fun assertNoticeInEditor(message: String) {
        val notice = hasText(message) and hasAnyAncestor(isDialog())
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(notice).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(notice).assertIsDisplayed()
    }
}
