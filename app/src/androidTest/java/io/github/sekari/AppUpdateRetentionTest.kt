package io.github.sekari

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.core.content.pm.PackageInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

/** 전용 에뮬레이터에서 APK 교체 전후로 각각 실행합니다. 실행 방법은 releases/README.md에 있습니다. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AppUpdateRetentionTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val title = "별빛 도서관"
    private val timeout = 10.seconds

    @Test
    fun libraryAndUpdateChoicesSurvivePackageReplacement() {
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("upgradePhase")
        assumeNotNull(phase)
        val before = requireNotNull(args.getString("fromCode")).toLong()
        val after = requireNotNull(args.getString("toCode")).toLong()
        require(after > before)
        val expected = when (phase) {
            "prepare" -> before
            "verify" -> after
            else -> error("Unknown upgradePhase: $phase")
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installed = context.packageManager.getPackageInfo(context.packageName, 0)
        assertEquals(expected, PackageInfoCompat.getLongVersionCode(installed))
        ActivityScenario.launch(MainActivity::class.java).use {
            if (phase == "prepare") registerOnEmptyShelf()
            checkWork()
            checkUpdateSettings(requireNotNull(installed.versionName), prepare = phase == "prepare")
        }
    }

    private fun registerOnEmptyShelf() {
        awaitText("서재를 채워 보세요")
        compose.onNodeWithTag("addBook").performClick()
        compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
        compose.onNodeWithTag("registrationAuthor").performScrollTo().performTextReplacement("한서윤")
        compose.onNodeWithTag("kind-COMIC").performScrollTo().performClick()
        compose.onNodeWithTag("platform-1").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("platform-1-RIDI").performClick()
        compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement("https://ridibooks.com/books/1019109406")
        compose.onNodeWithTag("unit-volume-1").performScrollTo().performClick()
        compose.onNodeWithTag("range-start-2").performScrollTo().performTextReplacement("1")
        compose.onNodeWithTag("range-end-2").performScrollTo().performTextReplacement("3")
        compose.onNodeWithTag("registerBook").performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun checkWork() {
        val cards = compose.onAllNodesWithContentDescription(title, substring = true)
        compose.waitUntil(timeout.inWholeMilliseconds) { cards.fetchSemanticsNodes().isNotEmpty() }
        cards.assertCountEquals(1)
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        awaitText("총 3권 보유")
        compose.onNodeWithText("한서윤", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("detailList").performScrollToNode(hasText("1~3권"))
        compose.onNodeWithText("1~3권").assertIsDisplayed()
        compose.onNodeWithText("리디").assertIsDisplayed()
        compose.onNodeWithContentDescription("뒤로 가기").performClick()
        compose.waitUntil(timeout.inWholeMilliseconds) { compose.onAllNodesWithTag("tab-MORE").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun checkUpdateSettings(
        versionName: String,
        prepare: Boolean,
    ) {
        compose.onNodeWithTag("tab-MORE").performClick()
        compose.onNodeWithTag("settingsButton").performClick()
        compose
            .onNodeWithText("앱 업데이트")
            .performScrollTo()
            .assertTextContains("현재 버전 $versionName")
            .performClick()
        compose.onNodeWithText(versionName).assertIsDisplayed()
        val automatic = compose.onNodeWithText("업데이트 자동 다운로드")
        val wifi = compose.onNodeWithText("Wi-Fi에서만 자동 다운로드")

        if (prepare) {
            automatic.awaitChoice(ToggleableState.Off)
            automatic.performClick()
            wifi.awaitChoice(ToggleableState.On)
            wifi.performClick()
        }
        wifi.awaitChoice(ToggleableState.Off)
        automatic.assertIsOn()
        wifi.assertIsOff()
    }

    private fun SemanticsNodeInteraction.awaitChoice(expected: ToggleableState) {
        performScrollTo()
        compose.waitUntil(timeout.inWholeMilliseconds) {
            val config = fetchSemanticsNode().config
            !config.contains(SemanticsProperties.Disabled) && config[SemanticsProperties.ToggleableState] == expected
        }
    }

    private fun awaitText(text: String) {
        compose.waitUntil(timeout.inWholeMilliseconds) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}
