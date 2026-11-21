package io.github.sekari.feature.library.detail

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryEditionDetail
import io.github.sekari.domain.model.LibraryEditionUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.ui.theme.SekariTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DetailScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun showsFourRowsBesideTheSavedCoverAndCountsOverlappingHoldingsOnce() {
        val summary = LibraryCardSummary(7, "별을 따라 걷는 밤", "COMIC", "cover.png")
        val detail = LibraryWorkDetail(
            summary = summary,
            authorDisplay = "한여름 글 · 은하 그림",
            editions = listOf(
                LibraryEditionDetail(
                    id = 8,
                    unit = LibraryEditionUnit.EPISODE,
                    label = "",
                    holdingsByPlatform = mapOf(
                        "RIDI" to listOf(LibraryPlatformHolding(3, "https://ridi.com/episodes", null, listOf(1L..30L))),
                    ),
                ),
                LibraryEditionDetail(
                    id = 9,
                    unit = LibraryEditionUnit.VOLUME,
                    label = "",
                    holdingsByPlatform = mapOf(
                        "RIDI" to listOf(LibraryPlatformHolding(1, "https://ridi.com/volumes", null, listOf(1L..10L))),
                        "NAVER_SERIES" to listOf(LibraryPlatformHolding(2, null, null, listOf(1L..3L))),
                    ),
                ),
            ),
        )
        var requestedFile: String? = null
        var closed = false
        compose.setContent {
            SekariTheme(darkTheme = false) {
                DetailScreen(
                    state = DetailState.Ready(detail),
                    savedCoverFile = {
                        requestedFile = it
                        null
                    },
                    onClose = { closed = true },
                )
            }
        }

        val rows = listOf(summary.title, "한여름 글 · 은하 그림", "만화 · 단행본", "총 10권 보유").map { text ->
            compose.onNodeWithText(text).assertIsDisplayed().getUnclippedBoundsInRoot()
        }
        assertTrue(rows.zipWithNext().all { (above, below) -> above.bottom <= below.top && above.left == below.left })
        compose.onNodeWithText("단행본").assertIsSelected()
        compose.onNodeWithText("1~3권").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1~10권").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("https://ridi.com/volumes").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("https://ridi.com/episodes").assertDoesNotExist()

        compose
            .onNodeWithText("연재")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("총 30화 보유").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1~30화").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("https://ridi.com/episodes").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("https://ridi.com/volumes").assertDoesNotExist()
        compose.onNodeWithText("1~10권").assertDoesNotExist()

        compose
            .onNodeWithText("단행본")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("총 10권 보유").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("뒤로 가기").performClick()
        compose.runOnIdle {
            assertEquals("cover.png", requestedFile)
            assertTrue(closed)
        }
    }

    @Test
    fun showsMissingAuthorAndUnknownCountForAnEditionWithOnlyALink() {
        val detail = LibraryWorkDetail(
            summary = LibraryCardSummary(workId = 3, title = "달빛", kind = "LIGHT_NOVEL"),
            authorDisplay = null,
            editions = listOf(
                LibraryEditionDetail(
                    id = 4,
                    unit = null,
                    label = "소장판",
                    holdingsByPlatform = mapOf(
                        "RIDI" to listOf(LibraryPlatformHolding(5, "https://ridibooks.com/books/1", null, emptyList())),
                    ),
                ),
            ),
        )
        compose.setContent {
            SekariTheme(darkTheme = true) {
                DetailScreen(
                    state = DetailState.Ready(detail),
                    savedCoverFile = { error("No saved cover") },
                    onClose = {},
                )
            }
        }

        compose.onNodeWithText("작가 미입력").assertIsDisplayed()
        compose.onNodeWithText("라이트노벨 · 소장판").assertIsDisplayed()
        compose.onNodeWithText("보유 범위 미입력").assertIsDisplayed()
        compose.onNodeWithText("https://ridibooks.com/books/1").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun selectsEditionsOfTheSameUnitWithoutCombiningTheirRanges() {
        val first = LibraryEditionDetail(
            id = 10,
            unit = LibraryEditionUnit.VOLUME,
            label = "초판",
            holdingsByPlatform = mapOf("RIDI" to listOf(LibraryPlatformHolding(1, null, null, listOf(1L..3L)))),
        )
        val revised = first.copy(
            id = 11,
            label = "개정판",
            holdingsByPlatform = mapOf("RIDI" to listOf(LibraryPlatformHolding(2, null, null, listOf(7L..7L)))),
        )
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "같은 작품", "COMIC"), null, listOf(first, revised))
        compose.setContent {
            DetailScreen(
                state = DetailState.Ready(detail),
                savedCoverFile = { null },
                onClose = {},
            )
        }

        compose.onNodeWithText("1~3권").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("7권").assertDoesNotExist()
        compose.onNodeWithText("개정판").performScrollTo().performClick()
        compose.onNodeWithText("총 1권 보유").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("7권").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1~3권").assertDoesNotExist()
    }
}
