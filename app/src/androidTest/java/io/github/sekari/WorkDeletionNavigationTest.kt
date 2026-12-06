package io.github.sekari

import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.core.database.sqlite.transaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class WorkDeletionNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()
    private val suffix = UUID.randomUUID().toString().take(8)
    private val first = "첫 작품 $suffix"
    private val second = "다음 작품 $suffix"
    private val third = "셋째 작품 $suffix"
    private val fourth = "넷째 작품 $suffix"
    private val kept = "남길 작품 $suffix"

    @Test
    fun cancelKeepsBothCheckedAndConfirmDeletesOnlyThoseWorks() {
        register(kept)
        register(first)
        register(second)
        card(first).performTouchInput { longClick() }
        card(first).assertIsOn()
        card(kept).assertIsOff()
        card(second).performClick()
        compose.onNodeWithText("2개 선택").assertIsDisplayed()
        compose.onNodeWithTag("tab-LIBRARY").assertDoesNotExist()
        compose.onNodeWithText("삭제").performClick()
        scrollToDialogText(first).assertIsDisplayed()
        scrollToDialogText(second).assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("작품 2개를 삭제할까요?").assertDoesNotExist()
        card(first).assertIsOn()
        card(second).assertIsOn()
        card(kept).assertIsOff()
        compose.onNodeWithText("2개 선택").assertIsDisplayed()

        compose.onNodeWithText("삭제").performClick()
        compose.onNodeWithText("2개 삭제").performClick()
        awaitText("작품 2개를 서재에서 삭제했어요.")
        compose.onNodeWithTag("tab-LIBRARY").assertIsDisplayed()
        card(first).assertDoesNotExist()
        card(second).assertDoesNotExist()
        card(kept).assertIsDisplayed()
    }

    @Test
    fun deletingOneWorkTwiceRestartsTheSnackbarTimeout() {
        register(first)
        register(second)
        val message = "작품 1개를 서재에서 삭제했어요."
        val timeout = shortSnackbarTimeout()

        fun deleteOne(title: String) {
            card(title).performSemanticsAction(SemanticsActions.OnLongClick)
            compose.onNodeWithText("삭제").performClick()
            dialogText("작품 삭제").performClick()
            compose.waitUntil(5.seconds.inWholeMilliseconds) {
                compose.onAllNodesWithContentDescription("$title, 만화").fetchSemanticsNodes().isEmpty()
            }
        }

        deleteOne(first)
        awaitText(message)
        compose.mainClock.advanceTimeBy((timeout / 2).inWholeMilliseconds)
        compose.onNodeWithText(message).assertIsDisplayed()
        deleteOne(second)

        // Past the first snackbar's deadline, still within the second one's display time.
        compose.mainClock.advanceTimeBy((timeout * 2 / 3).inWholeMilliseconds)
        compose.onNodeWithText(message).assertIsDisplayed()
        compose.mainClock.advanceTimeBy((timeout / 2).inWholeMilliseconds)
        compose.onNodeWithText(message).assertDoesNotExist()
    }

    @Test
    fun expandingFourWorksThenCancellingKeepsAllFourSelected() {
        val works = listOf(first, second, third, fourth)
        works.forEach(::register)
        compose.onNodeWithContentDescription("서재 더보기").performClick()
        compose.onNodeWithText("작품 선택").performClick()
        compose.onNodeWithText("0개 선택").assertIsDisplayed()
        card(first).performClick()
        card(second).performClick()
        card(third).performClick()
        compose.onNodeWithText("삭제").performClick()
        for (title in listOf(third, second, first)) scrollToDialogText(title).assertIsDisplayed()
        compose.onNodeWithText("나머지 ", substring = true).assertDoesNotExist()
        compose.onNodeWithText("취소").performClick()

        card(fourth).performClick()
        compose.onNodeWithText("삭제").performClick()
        compose.onNodeWithText("작품 4개를 삭제할까요?").assertIsDisplayed()
        compose.onNodeWithText("4개 삭제").assertIsDisplayed()
        scrollToDialogText("서재에 저장한 플랫폼 링크와 보유 범위도 함께 삭제됩니다. 삭제 후에는 복구할 수 없습니다.").assertIsDisplayed()
        // The shelf lists the most recently added works first.
        for (title in listOf(fourth, third, second)) scrollToDialogText(title).assertIsDisplayed()
        val expand = scrollToDialogText("나머지 1개 보기")
        dialogText(first).assertDoesNotExist()
        expand.performClick()
        scrollToDialogText(first).assertIsDisplayed()
        compose.onNodeWithText("작품 4개를 삭제할까요?").assertIsDisplayed()
        compose.onNodeWithText("4개 삭제").assertIsDisplayed()
        compose.onNodeWithText("취소").assertIsDisplayed().performClick()
        compose.onNodeWithText("4개 선택").assertIsDisplayed()
        for (title in works) card(title).assertIsOn()

        compose.onNodeWithText("삭제").performClick()
        scrollToDialogText("나머지 1개 보기").assertIsDisplayed()
        dialogText(first).assertDoesNotExist()
        compose.onNodeWithText("4개 삭제").performClick()
        awaitText("작품 4개를 서재에서 삭제했어요.")
        for (title in works) card(title).assertDoesNotExist()
    }

    @Test
    fun detailDeleteCanBeCancelledBeforeConfirmingAndReturningToShelf() {
        register(first)
        card(first).performClick()
        openDetailDelete()
        scrollToDialogText(first).assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithTag("detailHeaderTitle").performScrollTo().assertIsDisplayed()
        openDetailDelete()
        compose.onNode(hasText("작품 삭제") and hasAnyAncestor(isDialog())).performClick()
        awaitText("작품 1개를 서재에서 삭제했어요.")
        compose.onNodeWithTag("tab-LIBRARY").assertIsDisplayed()
        card(first).assertDoesNotExist()
    }

    private fun openDetailDelete() {
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("작품 삭제").performScrollTo().performClick()
    }

    private fun register(title: String) {
        compose.onNodeWithTag("addBook").performClick()
        compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
        compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        val save = hasTestTag("registerBook") and isEnabled()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(save).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(save).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            compose.onAllNodesWithContentDescription("$title, 만화").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun card(title: String) = compose.onNodeWithContentDescription("$title, 만화")

    private fun dialogText(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun scrollToDialogText(text: String) =
        compose.onNode(hasScrollAction() and hasAnyAncestor(isDialog())).let { list ->
            list.performScrollToNode(hasText(text))
            dialogText(text).performScrollTo()
        }

    private fun awaitText(text: String) {
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun shortSnackbarTimeout(): Duration {
        val shortDuration = 4.seconds
        if (Build.VERSION.SDK_INT < 29) return shortDuration
        val accessibility = compose.activity.getSystemService(AccessibilityManager::class.java)
        return accessibility
            .getRecommendedTimeoutMillis(
                shortDuration.inWholeMilliseconds.toInt(),
                AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_ICONS,
            ).milliseconds
    }

    @After
    fun removeTestWorks() {
        val file = InstrumentationRegistry.getInstrumentation().targetContext.getDatabasePath("sekari.db")
        if (file.isFile) {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.transaction { deleteTestWorks(first, second, third, fourth, kept) }
            }
        }
    }
}
