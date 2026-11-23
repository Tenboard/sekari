package io.github.sekari.feature.library.detail

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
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
import io.github.sekari.data.model.WorkFieldEdit
import io.github.sekari.data.model.WorkInfoEdit
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryWorkDetail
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

    private val saveState = mutableStateOf<DetailSaveState>(DetailSaveState.Idle)
    private var consumedSaves = 0

    @Composable
    private fun TestDetail(onSave: (WorkInfoEdit, Uri?) -> Unit) {
        DetailScreen(
            state = DetailState.Ready(detail.value),
            savedCoverFile = { null },
            onClose = {},
            saveState = saveState.value,
            onClearSaveResult = { result ->
                if (result == saveState.value) {
                    if (result is DetailSaveState.Saved) consumedSaves++
                    saveState.value = DetailSaveState.Idle
                }
            },
            onUpdateWorkInfo = onSave,
            onAddRange = { _, _, _ -> error("Unexpected range save") },
            onAddPlatform = { _, _, _, _ -> error("Unexpected platform save") },
            onOpenLink = { _, _ -> error("Unexpected link open") },
        )
    }

    private fun showDetail(onSave: (WorkInfoEdit, Uri?) -> Unit) {
        compose.setContent { TestDetail(onSave = onSave) }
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
                saving = false,
                saveError = null,
                onClearSaveError = {},
                onSave = { _, _ -> error("Unexpected work update") },
                onDismiss = {},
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
        showDetail { _, _ -> error("Unexpected work update") }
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
        val submitted = mutableListOf<WorkInfoEdit>()
        showDetail { edit, cover ->
            assertEquals(null, cover)
            submitted += edit
            if (submitted.size == 1) {
                saveState.value = DetailSaveState.Saving(DetailEdit.WORK_INFO)
            } else {
                detail.value = detail.value.copy(
                    summary = detail.value.summary.copy(
                        title = requireNotNull(edit.title).updated,
                        kind = requireNotNull(edit.kind).updated,
                    ),
                    authorDisplay = requireNotNull(edit.authorDisplay).updated,
                )
                saveState.value = DetailSaveState.Saved(DetailEdit.WORK_INFO)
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
        val expectedUpdate = WorkInfoEdit(
            title = WorkFieldEdit("달빛", "새 제목"),
            authorDisplay = WorkFieldEdit(null, "새 작가"),
            kind = WorkFieldEdit("UNKNOWN", "COMIC"),
        )
        compose.runOnIdle {
            assertEquals(listOf(expectedUpdate), submitted)
            saveState.value = DetailSaveState.Failed(DetailEdit.WORK_INFO, "테스트 저장 오류")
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
    fun restoredSheetLocksPendingSaveAndConsumesItsSuccessOnce() {
        val restoration = StateRestorationTester(compose)
        var submissions = 0
        restoration.setContent {
            TestDetail { edit, _ ->
                submissions++
                saveState.value = DetailSaveState.Saving(DetailEdit.WORK_INFO)
                detail.value = detail.value.copy(summary = detail.value.summary.copy(title = requireNotNull(edit.title).updated))
            }
        }
        openEditSheet()
        val title = compose.onNodeWithTag("editWorkTitle")
        title.performTextReplacement("수정한 제목")
        val save = compose.onNodeWithText("저장")
        save.performScrollTo().performClick()

        restoration.emulateSavedInstanceStateRestore()
        title.assertTextContains("수정한 제목")
        save.performScrollTo().assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, submissions)
            saveState.value = DetailSaveState.Saved(DetailEdit.WORK_INFO)
        }
        title.assertDoesNotExist()
        restoration.emulateSavedInstanceStateRestore()
        title.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, submissions)
            assertEquals(1, consumedSaves)
        }
    }

    @Test
    fun coverLabelAlignsWithBothPickerButtonTexts() {
        showDetail { _, _ -> }
        openEditSheet()
        val label = compose.onNodeWithText("대표 표지")

        fun assertAligned(buttonText: String) {
            val text = compose.onNodeWithText(buttonText, useUnmergedTree = true)
            assertEquals(label.getUnclippedBoundsInRoot().left, text.getUnclippedBoundsInRoot().left)
        }

        assertAligned("표지 선택")
        compose.runOnIdle {
            detail.value = detail.value.copy(summary = detail.value.summary.copy(coverFileName = "cover.jpg"))
        }
        assertAligned("표지 바꾸기")
    }

    @Test
    fun unreadableCoverCanBeResetWithoutDiscardingTextEdits() {
        val submitted = mutableListOf<Pair<String, Uri?>>()
        showDetail { edit, cover ->
            submitted += requireNotNull(edit.title).updated to cover
            saveState.value = DetailSaveState.Saved(DetailEdit.WORK_INFO)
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
