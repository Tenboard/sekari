package io.github.sekari

import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.feature.library.ShareRejectionQueue
import io.github.sekari.ui.navigation.SekariNavHost
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdaptiveHomeNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun resizingAt600dpKeepsTheSearchAndSelectedTab() {
        var width by mutableStateOf(599.dp)
        launchHome { width }
        val library = compose.onNodeWithTag("tab-LIBRARY")
        val history = compose.onNodeWithTag("tab-HISTORY")
        val more = compose.onNodeWithTag("tab-MORE")
        val grid = compose.onNodeWithTag("libraryGrid")
        library.assertIsSelected()
        assertTrue(library.fetchSemanticsNode().boundsInRoot.left < more.fetchSemanticsNode().boundsInRoot.left)
        assertTrue(grid.fetchSemanticsNode().boundsInRoot.bottom <= library.fetchSemanticsNode().boundsInRoot.top)

        compose.onNodeWithContentDescription("서재 검색").performClick()
        val input = compose.onNode(hasSetTextAction())
        input.performImeAction()
        compose.runOnIdle { width = 600.dp }
        input.assertIsDisplayed().performTextInput("달빛")
        input.performImeAction()
        library.assertIsSelected()
        val first = library.fetchSemanticsNode().boundsInRoot
        val last = more.fetchSemanticsNode().boundsInRoot
        assertEquals(first.left, last.left, 1f)
        assertTrue(first.bottom <= last.top)
        assertTrue(first.right <= grid.fetchSemanticsNode().boundsInRoot.left + 1f)

        compose.runOnIdle { width = 599.dp }
        input.assertTextContains("달빛")
        compose.onNodeWithContentDescription("검색 종료").performClick()
        history.performClick().assertIsSelected()
        compose.runOnIdle { width = 720.dp }
        history.assertIsSelected()
        more.performClick().assertIsSelected()
        compose.onNodeWithTag("settingsButton").performClick()
        more.assertDoesNotExist()
        compose.onNodeWithContentDescription("더보기로 돌아가기").performClick()
        more.assertIsSelected()
    }

    @Test
    fun unfoldedTabsAreVerticallyCenteredInTheRail() {
        launchHome { 720.dp }
        val tabGroup = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)
        val rail = compose.onNode(tabGroup and hasAnyDescendant(hasTestTag("tab-LIBRARY"))).fetchSemanticsNode().boundsInRoot
        val first = compose.onNodeWithTag("tab-LIBRARY").fetchSemanticsNode().boundsInRoot
        val last = compose.onNodeWithTag("tab-MORE").fetchSemanticsNode().boundsInRoot
        assertEquals(rail.center.y, (first.top + last.bottom) / 2, 1f)
    }

    @Test
    fun visibleSnackbarStaysInsideTheShelfAfterUnfolding() {
        val host = SnackbarHostState()
        var width by mutableStateOf(360.dp)
        launchHome(snackbar = host) { width }
        val message = "새 작품을 등록했어요."
        compose.activity.lifecycleScope.launch {
            host.showSnackbar(message = message, duration = SnackbarDuration.Indefinite)
        }
        val notice = compose.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion) and hasAnyDescendant(hasText(message)),
            useUnmergedTree = true,
        )
        for (size in listOf(360.dp, 720.dp)) {
            compose.runOnIdle { width = size }
            val shelf = compose.onNodeWithTag("libraryGrid").fetchSemanticsNode().boundsInRoot
            val bounds = notice.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.left >= shelf.left && bounds.right <= shelf.right)
            assertTrue(bounds.bottom <= shelf.bottom)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    private fun launchHome(
        snackbar: SnackbarHostState = SnackbarHostState(),
        windowWidth: () -> Dp,
    ) {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                DeviceConfigurationOverride(override = DeviceConfigurationOverride.WindowSize(DpSize(windowWidth(), 720.dp))) {
                    SekariTheme(darkTheme = false) {
                        SekariNavHost(
                            snackbar = snackbar,
                            onMessage = {},
                            pendingShare = null,
                            shareRejections = remember { ShareRejectionQueue() },
                            onShareHandled = {},
                        )
                    }
                }
            }
        }
    }
}
