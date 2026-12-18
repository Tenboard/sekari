package io.github.sekari

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class SettingsNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun appUpdateShowsInstalledVersionAndBothBackActionsReturnToSettings() {
        compose.onNodeWithTag("tab-MORE").performClick()
        compose.onNodeWithText("설정").performClick()
        val setting = compose.onNodeWithText("앱 업데이트")
        val summary = "현재 버전 ${BuildConfig.VERSION_NAME}"
        setting.performScrollTo().assertTextContains(summary).performClick()
        compose.onNodeWithText(BuildConfig.VERSION_NAME).assertIsDisplayed()
        compose.onNodeWithText("업데이트 확인").assertIsDisplayed()
        val preference = compose.onNodeWithText("앱 실행 시 업데이트 확인")

        preference.performScrollTo()
        preference.waitForChoice()
        val original = preference.fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
        val changed = if (original == ToggleableState.On) ToggleableState.Off else ToggleableState.On
        preference.performClick()
        preference.waitForChoice(changed)
        compose.activityRule.scenario.recreate()
        preference.waitForChoice(changed)
        compose.onNodeWithText("업데이트 확인").assertIsDisplayed()
        compose.onNodeWithContentDescription("설정으로 돌아가기").performClick()
        setting.assertTextContains(summary).performClick()
        preference.waitForChoice(changed)
        preference.performClick()
        preference.waitForChoice(original)
        compose.onNodeWithText("업데이트 확인").assertIsDisplayed()
        pressBack()
        setting.assertTextContains(summary)
        compose.onNodeWithContentDescription("더보기로 돌아가기").assertIsDisplayed()
    }

    @Test
    fun wifiChoiceSurvivesDisablingAutomaticDownloadsAndReopeningTheDetail() {
        compose.onNodeWithTag("tab-MORE").performClick()
        compose.onNodeWithText("설정").performClick()
        val updates = compose.onNodeWithText("앱 업데이트")
        updates.performScrollTo().performClick()
        val startup = compose.onNodeWithText("앱 실행 시 업데이트 확인")
        val automatic = compose.onNodeWithText("업데이트 자동 다운로드")
        val wifi = compose.onNodeWithText("Wi-Fi에서만 자동 다운로드")

        fun SemanticsNodeInteraction.choose(value: ToggleableState): ToggleableState {
            performScrollTo()
            waitForChoice()
            val original = fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
            if (original != value) {
                performClick()
                waitForChoice(value)
            }
            return original
        }

        val originalStartup = startup.choose(ToggleableState.On)
        val originalAuto = automatic.choose(ToggleableState.On)
        val originalWifi = wifi.choose(ToggleableState.Off)
        automatic.choose(ToggleableState.Off)
        wifi.assertIsNotEnabled().assertIsOff()
        automatic.choose(ToggleableState.On)
        startup.choose(ToggleableState.Off)
        automatic.assertIsNotEnabled().assertIsOn()
        wifi.assertIsNotEnabled()
        pressBack()
        updates.assertTextContains("현재 버전 ${BuildConfig.VERSION_NAME}").performClick()
        startup.choose(ToggleableState.On)
        automatic.waitForChoice(ToggleableState.On)
        wifi.waitForChoice(ToggleableState.Off)
        wifi.choose(originalWifi)
        automatic.choose(originalAuto)
        startup.choose(originalStartup)
    }

    private fun SemanticsNodeInteraction.waitForChoice(expected: ToggleableState? = null) {
        compose.waitUntil(timeoutMillis = 5.seconds.inWholeMilliseconds) {
            val config = fetchSemanticsNode().config
            !config.contains(SemanticsProperties.Disabled) &&
                (expected == null || config[SemanticsProperties.ToggleableState] == expected)
        }
    }

    @Test
    fun priorityDetailSharesTheSummaryAndRetainsItsOrderAcrossBackAndRecreation() {
        compose.onNodeWithTag("tab-MORE").performClick()
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithTag("tab-MORE").assertDoesNotExist()
        compose.onNodeWithText("플랫폼 바로가기").performClick()
        waitForPriority()
        compose.onNodeWithTag("tab-MORE").assertDoesNotExist()
        compose.onNodeWithTag("tab-HISTORY").assertDoesNotExist()
        compose.onNodeWithTag("tab-LIBRARY").assertDoesNotExist()
        val toggle = compose.onNodeWithTag("platformPriorityEnabled")
        if (toggle.fetchSemanticsNode().config[SemanticsProperties.ToggleableState] == ToggleableState.On) {
            toggle.performClick()
        }
        toggle
            .assertIsOff()
            .performClick()
            .assertIsOn()
        val handles = listOf("RIDI", "NAVER_SERIES", "KAKAO_PAGE").associateWith { name ->
            compose.onNodeWithTag("platformPriorityHandle-$name", useUnmergedTree = true)
        }
        val positions = handles.mapValues { (_, handle) ->
            handle
                .fetchSemanticsNode()
                .boundsInRoot.center.y
        }
        val moved = positions.maxBy { it.value }.key
        val last = handles.getValue(moved)
        val distance = positions.values.min() - positions.getValue(moved)
        last.performTouchInput {
            down(center)
            moveBy(Offset(0f, distance / 2))
            moveBy(Offset(0f, distance / 2))
            up()
        }
        compose.onNodeWithTag("platformPriority-$moved").assertTextContains("1순위")
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("tab-MORE").assertDoesNotExist()
        compose.onNodeWithTag("platformPriorityEnabled").assertIsOn()
        compose.onNodeWithTag("platformPriority-$moved").assertTextContains("1순위")
        compose.onNodeWithContentDescription("설정으로 돌아가기").performClick()
        compose.onNodeWithTag("tab-MORE").assertDoesNotExist()
        compose.onNodeWithTag("platformPriorityEnabled").assertDoesNotExist()
        compose.onNodeWithText("사용").assertIsDisplayed().performClick()
        compose.onNodeWithTag("platformPriorityEnabled").assertIsOn()
        compose.onNodeWithTag("platformPriority-$moved").assertTextContains("1순위")
        compose.onNodeWithTag("platformPriorityEnabled").performClick().assertIsOff()
        pressBack()
        compose.onNodeWithText("미사용").assertIsDisplayed().performClick()
        compose.onNodeWithTag("platformPriorityEnabled").assertIsOff()
        compose.onNodeWithTag("platformPriority-$moved").assertTextContains("1순위")
        pressBack()
        compose.onNodeWithTag("tab-MORE").assertDoesNotExist()
        compose.onNodeWithContentDescription("더보기로 돌아가기").performClick()
        compose.onNodeWithTag("tab-MORE").assertIsSelected()
        compose.onNodeWithTag("tab-HISTORY").performClick().assertIsSelected()
        compose.onNodeWithTag("platformPriorityEnabled").assertDoesNotExist()
    }

    @Test
    fun aReleasedDropSurvivesImmediateBackAndReopeningTheDetail() {
        compose.onNodeWithTag("tab-MORE").performClick()
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("플랫폼 바로가기").performClick()
        waitForPriority()
        val toggle = compose.onNodeWithTag("platformPriorityEnabled")
        if (toggle.fetchSemanticsNode().config[SemanticsProperties.ToggleableState] == ToggleableState.Off) toggle.performClick()
        val positions = listOf("RIDI", "NAVER_SERIES", "KAKAO_PAGE").associateWith { name ->
            compose
                .onNodeWithTag("platformPriorityHandle-$name", useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot.center
        }
        val moved = positions.maxBy { it.value.y }.key
        compose.mainClock.autoAdvance = false
        try {
            val source = compose.onNodeWithTag("platformPriorityHandle-$moved", useUnmergedTree = true)
            val distance = positions.values.minOf { it.y } - positions.getValue(moved).y
            source.performTouchInput {
                down(center)
                moveBy(Offset(0f, distance / 2))
                moveBy(Offset(0f, distance / 2))
                up()
            }
            compose.mainClock.advanceTimeByFrame()
            pressBack()
            compose.mainClock.advanceTimeBy(1.seconds.inWholeMilliseconds)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.onNodeWithTag("platformPriorityEnabled").assertDoesNotExist()
        compose.onNodeWithText("플랫폼 바로가기").performClick()
        waitForPriority()
        compose.onNodeWithTag("platformPriority-$moved").assertTextContains("1순위")
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("platformPriority-$moved").assertTextContains("1순위")
    }

    @Test
    fun settingsAndPrioritySlideInFromTheRightAndSlideOutOnBack() {
        compose.onNodeWithTag("tab-MORE").performClick()
        val settingsEntering = headerMotion("더보기로 돌아가기") {
            compose.onNodeWithTag("settingsButton").performClick()
        }
        assertTrue("설정 목록이 오른쪽에서 들어와야 합니다. Δx=$settingsEntering", settingsEntering < 0f)
        compose.onNodeWithTag("tab-MORE").assertDoesNotExist()

        val detailEntering = headerMotion("설정으로 돌아가기") {
            compose.onNodeWithText("플랫폼 바로가기").performClick()
        }
        assertTrue("설정 상세가 오른쪽에서 들어와야 합니다. Δx=$detailEntering", detailEntering < 0f)
        compose.onNodeWithTag("tab-MORE").assertDoesNotExist()

        val detailExiting = headerMotion("설정으로 돌아가기") {
            compose.onNodeWithContentDescription("설정으로 돌아가기").performClick()
        }
        assertTrue("설정 상세가 오른쪽으로 나가야 합니다. Δx=$detailExiting", detailExiting > 0f)
        compose.onNodeWithTag("tab-MORE").assertDoesNotExist()

        val settingsExiting = headerMotion("더보기로 돌아가기") {
            compose.onNodeWithContentDescription("더보기로 돌아가기").performClick()
        }
        assertTrue("설정 목록이 오른쪽으로 나가야 합니다. Δx=$settingsExiting", settingsExiting > 0f)
        compose.onNodeWithTag("settingsButton").assertIsDisplayed()
        compose.onNodeWithTag("tab-MORE").assertIsSelected()
    }

    private fun waitForPriority() {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithTag("platformPriorityEnabled").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun headerMotion(
        backLabel: String,
        navigate: () -> Unit,
    ): Float {
        val header = compose.onNodeWithContentDescription(backLabel)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            navigate()
            compose.mainClock.advanceTimeBy(80)
            val firstX = header.fetchSemanticsNode().positionInRoot.x
            compose.mainClock.advanceTimeBy(80)
            return header.fetchSemanticsNode().positionInRoot.x - firstX
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
