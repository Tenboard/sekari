package io.github.sekari

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class SharedBookIntentTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun blankShareOnLaunchShowsItsReasonOnTheLibrary() {
        val reason = "공유한 내용이 비어 있어요. 링크나 공유 문구를 확인해 주세요."
        launchShare(" \n").use {
            compose.waitUntil(5.seconds.inWholeMilliseconds) {
                compose.onAllNodesWithText(reason).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
            }
            compose.onNodeWithText(reason).assertIsDisplayed()
            compose.onNodeWithTag("tab-LIBRARY").assertIsDisplayed()
            compose.onNodeWithTag("cancelSharedDraft").assertDoesNotExist()
        }
    }

    @Test
    fun sharedTextOpensFromAndroidAndRecreationKeepsTheEditedDraft() {
        val raw = "공유한 제목\nhttps://example.org/books/a?from=share"
        launchShare(raw).use { scenario ->
            compose.onNodeWithTag("link-1").performScrollTo().assertTextContains(raw)
            compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement("직접 고친 제목")
            scenario.recreate()
            compose.onNodeWithTag("registrationTitle").performScrollTo().assertTextContains("직접 고친 제목")
            compose.onNodeWithTag("link-1").performScrollTo().assertTextContains(raw)
            compose.onNodeWithTag("cancelSharedDraft").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("tab-LIBRARY").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("tab-LIBRARY").assertIsDisplayed()
            scenario.recreate()
            compose.onNodeWithTag("tab-LIBRARY").assertIsDisplayed()
            compose.onNodeWithTag("cancelSharedDraft").assertDoesNotExist()
        }
    }

    @Test
    fun systemBackFromAnOpenedShareReturnsToTheLibrary() {
        launchShare("https://example.org/books/b").use {
            compose.onNodeWithTag("cancelSharedDraft").assertIsDisplayed()
            pressBack()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("tab-LIBRARY").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("tab-LIBRARY").assertIsDisplayed()
        }
    }

    private fun launchShare(raw: String): ActivityScenario<MainActivity> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            setPackage(context.packageName)
            putExtra(Intent.EXTRA_TEXT, raw)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        assertEquals(MainActivity::class.java.name, intent.resolveActivity(context.packageManager)?.className)
        return ActivityScenario.launch(intent)
    }
}
