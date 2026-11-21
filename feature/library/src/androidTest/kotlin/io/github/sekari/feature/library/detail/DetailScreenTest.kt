package io.github.sekari.feature.library.detail

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
                    holdingsByPlatform = mapOf("RIDI" to listOf(LibraryPlatformHolding(3, null, null, listOf(1L..30L)))),
                ),
                LibraryEditionDetail(
                    id = 9,
                    unit = LibraryEditionUnit.VOLUME,
                    label = "",
                    holdingsByPlatform = mapOf(
                        "RIDI" to listOf(LibraryPlatformHolding(1, null, null, listOf(1L..10L))),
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
                    detail = detail,
                    selectedEditionId = 9,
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
                    detail = detail,
                    selectedEditionId = 4,
                    savedCoverFile = { error("No saved cover") },
                    onClose = {},
                )
            }
        }

        compose.onNodeWithText("작가 미입력").assertIsDisplayed()
        compose.onNodeWithText("라이트노벨 · 소장판").assertIsDisplayed()
        compose.onNodeWithText("보유 범위 미입력").assertIsDisplayed()
    }
}
