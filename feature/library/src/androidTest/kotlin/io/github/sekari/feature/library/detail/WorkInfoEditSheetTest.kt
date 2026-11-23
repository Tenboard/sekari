package io.github.sekari.feature.library.detail

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.intent.IntentStubberRegistry
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryWorkDetail
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkInfoEditSheetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val detail = mutableStateOf(
        LibraryWorkDetail(
            summary = LibraryCardSummary(workId = 7, title = "달빛", kind = "UNKNOWN"),
            authorDisplay = null,
            unitHoldings = emptyList(),
        ),
    )

    private fun showDetail(onSave: suspend (String, String?, String, Uri?) -> Result<Unit>) {
        compose.setContent {
            DetailScreen(
                state = DetailState.Ready(detail.value),
                savedCoverFile = { null },
                onClose = {},
                onUpdateWorkInfo = onSave,
                onAddRange = { _, _, _ -> error("Unexpected range save") },
                onAddPlatform = { _, _, _, _ -> error("Unexpected platform save") },
                onOpenLink = { _, _ -> error("Unexpected link open") },
            )
        }
    }

    private fun openEditSheet() {
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("작품 정보 수정").performClick()
    }

    @Test
    fun rejectsOversizedEditsAndRestoresLastAcceptedTitleAndAuthor() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            WorkInfoEditSheet(
                detail = detail.value,
                savedCoverFile = { null },
                onSave = { _, _, _, _ -> error("Unexpected work update") },
                onDismiss = {},
                onSaved = {},
            )
        }
        val title = compose.onNodeWithTag("editWorkTitle")
        val author = compose.onNodeWithTag("editWorkAuthor")
        val titleLimitMessage = compose.onNodeWithText("제목은 500자 이내로 입력해 주세요.")
        val authorLimitMessage = compose.onNodeWithText("작가 표시는 16000자 이내로 입력해 주세요.", useUnmergedTree = true)
        val acceptedTitle = "가".repeat(500)
        val acceptedAuthor = "나".repeat(16_000)

        title.performTextReplacement(acceptedTitle)
        title.performTextReplacement("다".repeat(501))
        title.assertTextContains(acceptedTitle)
        title.performTextReplacement(acceptedTitle)
        titleLimitMessage.assertExists()
        author.performScrollTo().performTextReplacement(acceptedAuthor)
        author.performTextReplacement("다".repeat(16_001))
        author.assertTextContains(acceptedAuthor)
        author.performTextReplacement(acceptedAuthor)
        authorLimitMessage.assertExists()
        author.performTextReplacement("라".repeat(600_000))
        author.assertTextContains(acceptedAuthor)

        restoration.emulateSavedInstanceStateRestore()
        title.assertTextContains(acceptedTitle)
        author.assertTextContains(acceptedAuthor)
        compose.onNodeWithText("저장").assertIsEnabled()
        title.performTextReplacement("다".repeat(501))
        title.performTextReplacement("새 제목")
        titleLimitMessage.assertDoesNotExist()
        author.performTextReplacement("다".repeat(16_001))
        author.performTextReplacement("")
        authorLimitMessage.assertDoesNotExist()
        compose.onNodeWithText("저장").assertIsEnabled()
    }

    @Test
    fun preservesDraftOnDetailUpdatesAndReopensWithLatestValuesAfterCancel() {
        showDetail { _, _, _, _ -> error("Unexpected work update") }
        openEditSheet()
        val title = compose.onNodeWithTag("editWorkTitle")
        val author = compose.onNodeWithTag("editWorkAuthor")
        val save = compose.onNodeWithText("저장")
        title.assertTextContains("달빛")
        compose.onNodeWithTag("editWorkKind-UNKNOWN").assertIsSelected()
        save.assertIsNotEnabled()
        title.performScrollTo().performTextReplacement("   ")
        save.assertIsNotEnabled()
        title.performTextReplacement("편집 중인 제목")
        author.performScrollTo().performTextReplacement("편집 중인 작가")
        compose.onNodeWithTag("editWorkKind-COMIC").performScrollTo().performClick()

        compose.runOnIdle {
            detail.value = detail.value.copy(
                summary = detail.value.summary.copy(title = "갱신된 제목", kind = "LIGHT_NOVEL"),
                authorDisplay = "갱신된 작가",
            )
        }
        title.assertTextContains("편집 중인 제목")
        author.assertTextContains("편집 중인 작가")
        compose.onNodeWithTag("editWorkKind-COMIC").assertIsSelected()
        save.assertIsEnabled()
        compose.onNodeWithText("취소").performScrollTo().performClick()
        title.assertDoesNotExist()

        openEditSheet()
        title.assertTextContains("갱신된 제목")
        author.assertTextContains("갱신된 작가")
        compose.onNodeWithTag("editWorkKind-LIGHT_NOVEL").assertIsSelected()
        save.assertIsNotEnabled()
    }

    @Test
    fun locksDuringSaveAndRetriesFailedUpdateWithTheSameDraft() {
        val firstSave = CompletableDeferred<Result<Unit>>()
        val submitted = mutableListOf<Triple<String, String?, String>>()
        showDetail { title, author, kind, cover ->
            assertEquals(null, cover)
            submitted += Triple(title, author, kind)
            if (submitted.size == 1) {
                firstSave.await()
            } else {
                detail.value = detail.value.copy(
                    summary = detail.value.summary.copy(title = title, kind = kind),
                    authorDisplay = author,
                )
                Result.success(Unit)
            }
        }
        openEditSheet()
        val title = compose.onNodeWithTag("editWorkTitle")
        val author = compose.onNodeWithTag("editWorkAuthor")
        val comic = compose.onNodeWithTag("editWorkKind-COMIC")
        val save = compose.onNodeWithText("저장")
        title.performScrollTo().performTextReplacement("새 제목")
        author.performScrollTo().performTextReplacement("새 작가")
        comic.performScrollTo().performClick()
        save.performScrollTo().performClick()

        title.assertIsNotEnabled()
        author.assertIsNotEnabled()
        comic.assertIsNotEnabled()
        compose.onNodeWithTag("editWorkPickCover").assertIsNotEnabled()
        compose.onNodeWithText("취소").assertIsNotEnabled()
        save.assertIsNotEnabled().performTouchInput { click() }
        val expectedUpdate = Triple("새 제목", "새 작가", "COMIC")
        compose.runOnIdle {
            assertEquals(listOf(expectedUpdate), submitted)
            firstSave.complete(Result.failure(IllegalStateException("테스트 저장 오류")))
        }

        compose.onNodeWithText("테스트 저장 오류").performScrollTo().assertIsDisplayed()
        title.assertTextContains("새 제목")
        author.assertTextContains("새 작가")
        comic.assertIsSelected()
        save.assertIsEnabled().performScrollTo().performClick()
        title.assertDoesNotExist()
        compose.onNodeWithTag("detailHeaderTitle").assertIsDisplayed().assertTextContains("새 제목")
        compose.runOnIdle { assertEquals(listOf(expectedUpdate, expectedUpdate), submitted) }
    }

    @Test
    fun unreadableCoverCanBeResetWithoutDiscardingTextEdits() {
        val submitted = mutableListOf<Pair<String, Uri?>>()
        showDetail { title, _, _, cover ->
            submitted += title to cover
            Result.success(Unit)
        }
        openEditSheet()
        compose.onNodeWithTag("editWorkTitle").performTextReplacement("수정한 제목")
        val missingImage = "content://io.github.sekari.missing/image".toUri()
        IntentStubberRegistry.load { intent ->
            if (intent.action == Intent.ACTION_OPEN_DOCUMENT) {
                Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(missingImage))
            } else {
                null
            }
        }
        try {
            compose.onNodeWithTag("editWorkPickCover").performScrollTo().performClick()
            val message = "선택한 이미지를 읽을 수 없어요. 다시 선택해 주세요."
            compose.waitUntil(5_000) { compose.onAllNodesWithText(message).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(message).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("저장").assertIsNotEnabled()
            compose.onNodeWithTag("editWorkResetCover").performScrollTo().performClick()
            compose.onNodeWithText(message).assertDoesNotExist()
            compose.onNodeWithText("저장").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(listOf("수정한 제목" to null), submitted) }
        } finally {
            IntentStubberRegistry.reset()
        }
    }
}
