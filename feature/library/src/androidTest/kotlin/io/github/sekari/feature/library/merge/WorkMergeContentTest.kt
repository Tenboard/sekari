package io.github.sekari.feature.library.merge

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.Work
import io.github.sekari.data.repository.MergeChoice
import io.github.sekari.data.repository.MergePair
import io.github.sekari.data.repository.MergeSnapshot
import io.github.sekari.data.repository.merged
import io.github.sekari.ui.theme.SekariTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkMergeContentTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val source = Work(1, "처음", "COMIC", "첫 작가", "a.jpg")
    private val target = Work(2, "상대", "COMIC", "상대 작가", "b.jpg")
    private val before = MergeSnapshot(listOf(source, target), emptyList(), emptyList(), emptyList())
    private val pair = MergePair(1, 2, before, emptySet())
    private val choice = MergeChoice(2, 1, 2)

    @Test
    fun failedResultOffersRetryAndOpensTheKeptWorkById() {
        var retries = 0
        var openedWorkId: Long? = null
        val state = MergeUiState(
            page = MergePage.Merged(keptWorkId = target.id),
            error = MergeFailure("결과 조회 실패") { retries++ },
        )
        compose.setContent {
            WorkMergeScreen(
                workId = source.id,
                state = state,
                snackbarHost = {},
                candidates = null,
                onRetryCandidates = {},
                savedCoverFile = { null },
                onBack = {},
                onCancel = {},
                onSelect = {},
                onChoice = {},
                onMerge = { error("완료된 합치기를 다시 실행했습니다.") },
                onOpenWork = { openedWorkId = it },
            )
        }

        compose.onNodeWithText("결과 조회 실패").assertIsDisplayed()
        compose.onNodeWithText("현재 내용 다시 확인").assertIsEnabled().performClick()
        compose
            .onNodeWithText("작품 정보 보기")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            assertEquals(target.id, openedWorkId)
        }
    }

    @Test
    fun pendingShareWaitsThroughReadFailureAndRetryUntilComparisonIsConfirmed() {
        var state by mutableStateOf(MergeUiState(error = MergeFailure("읽기 실패") {}))
        var opened = 0
        compose.setContent {
            MergeIncomingShare(
                shareId = "pending",
                state = state,
                onKeep = { error("Unexpected dismissal") },
                onOpen = { opened++ },
            )
        }
        val confirm = compose.onNodeWithText("확인")
        confirm.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, opened)
            state = MergeUiState(busy = true)
        }
        confirm.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, opened)
            state = MergeUiState(page = MergePage.Compare(pair, choice))
        }
        confirm.assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, opened) }
        confirm.performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun keepsTheTargetByDefaultButRequiresBothConflictingFields() {
        var submitted: MergeChoice? = null
        var selection by mutableStateOf(MergeChoice(target.id))
        compose.setContent {
            SekariTheme(darkTheme = false) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CompareWorks(
                        pair = pair,
                        enabled = true,
                        savedCoverFile = { null },
                        choice = selection,
                        onChoice = { selection = it },
                        onMerge = { submitted = selection },
                    )
                }
            }
        }
        compose.onNodeWithText("합치면 두 작품을 다시 분리할 수 없어요.").assertExists()
        val confirm = compose.onNodeWithText("이 내용으로 합치기")
        confirm.performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("첫 작가 · 처음 · 작품 #1").performScrollTo().performClick()
        confirm.performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("상대 · 작품 #2의 표지").performScrollTo().performClick()
        confirm.performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(choice, submitted) }
    }

    @Test
    fun showsNoFieldChoiceWhenOnlyOneWorkHasAnAvailableAuthorAndCover() {
        val oneValue = pair.copy(
            snapshot = before.copy(works = listOf(source, target.copy(authorDisplay = "  "))),
            missingCovers = setOf("b.jpg"),
        )
        compose.setContent {
            SekariTheme(darkTheme = false) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CompareWorks(
                        pair = oneValue,
                        enabled = true,
                        savedCoverFile = { null },
                        choice = MergeChoice(target.id),
                        onChoice = {},
                        onMerge = {},
                    )
                }
            }
        }
        compose.onNodeWithText("사용할 작가 표시").assertDoesNotExist()
        compose.onNodeWithText("사용할 표지").assertDoesNotExist()
        compose.onNodeWithText("이 내용으로 합치기").performScrollTo().assertIsEnabled()
    }

    @Test
    fun linkWithoutARangeShowsTheSameUnenteredOwnershipAsWorkDetail() {
        val summary = before.forWork(source.id).copy(
            editions = listOf(Edition(9, source.id, EditionUnit.VOLUME)),
            links = listOf(PlatformLink(id = 11, editionId = 9, platform = "RIDI", url = "https://example.org/book/1")),
        )
        compose.setContent {
            MergeSnapshotView(
                snapshot = summary,
                missingCovers = emptySet(),
                savedCoverFile = { null },
            )
        }
        compose.onNodeWithText("단행본(권) · 보유 범위 미입력").assertIsDisplayed()
        compose.onNodeWithText("리디 · 범위 미입력").assertIsDisplayed()
    }

    @Test
    fun previewAndResultNumberOnlyOriginalsWithTheSamePlatformAddressAndRanges() {
        val url = "https://link.ridi.com/shared"
        val finalUrl = "https://ridibooks.com/books/100"
        val differentFinal = "https://ridibooks.com/books/200"
        val first = PlatformLink(id = 2, editionId = 11, platform = "RIDI", url = url, finalUrl = finalUrl, rawInput = "처음 공유\n$url")
        val second = first.copy(id = 7, editionId = 12, rawInput = "상대 공유\n$url")
        val links = listOf(
            first,
            second,
            second.copy(id = 8),
            second.copy(id = 9, url = "$url/other"),
            second.copy(id = 10, platform = "NAVER_SERIES"),
            second.copy(id = 11, editionId = 13),
            second.copy(id = 12, finalUrl = differentFinal),
        )
        val snapshot = before.copy(
            editions = listOf(
                Edition(11, source.id, EditionUnit.VOLUME),
                Edition(12, target.id, EditionUnit.VOLUME),
                Edition(13, target.id, EditionUnit.EPISODE),
            ),
            links = links,
            ranges = links.flatMap { link ->
                val low = HoldingRange(link.id * 10, link.id, 1, 3)
                val highStart = if (link.id == 8L) 8L else 7L
                val high = HoldingRange(link.id * 10 + 1, link.id, highStart, highStart + 1)
                if (link.id == second.id) listOf(high, low) else listOf(low, high)
            },
        )
        val comparison = pair.copy(snapshot = snapshot)
        var merged by mutableStateOf(false)
        compose.setContent {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (merged) {
                    MergeSnapshotView(
                        snapshot = comparison.merged(choice),
                        missingCovers = emptySet(),
                        savedCoverFile = { null },
                    )
                } else {
                    CompareWorks(
                        pair = comparison,
                        enabled = true,
                        savedCoverFile = { null },
                        choice = choice,
                        onChoice = {},
                        onMerge = { merged = true },
                    )
                }
            }
        }

        fun assertOriginals(copies: Int) {
            val collapsed = compose.onAllNodesWithText("원래 링크·범위 보기")
            repeat(collapsed.fetchSemanticsNodes().size) { collapsed.onFirst().performScrollTo().performClick() }
            compose.onAllNodesWithText("리디 · 원본 #2").assertCountEquals(copies)
            compose.onAllNodesWithText("리디 · 원본 #7").assertCountEquals(copies)
            compose.onAllNodesWithText("원본 #", substring = true).assertCountEquals(2 * copies)
            compose.onAllNodesWithText("$url/other").assertCountEquals(copies)
            compose.onAllNodesWithText("최종 주소 · $differentFinal").assertCountEquals(copies)
            compose.onAllNodesWithText("1~3화, 7~8화").assertCountEquals(copies)
        }

        assertOriginals(copies = 2)
        compose.onNodeWithText("이 내용으로 합치기").performScrollTo().performClick()
        assertOriginals(copies = 1)
    }
}
