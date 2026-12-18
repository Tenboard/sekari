package io.github.sekari.feature.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.model.Platform
import io.github.sekari.settings.PlatformPrioritySettings
import io.github.sekari.settings.ThemeMode
import io.github.sekari.ui.theme.SekariTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class PlatformPrioritySettingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val initialOrder = listOf(Platform.RIDI, Platform.NAVER_SERIES, Platform.KAKAO_PAGE)
    private var enabled by mutableStateOf(false)
    private var order by mutableStateOf(initialOrder)
    private var displaySetting by mutableStateOf(true)
    private val commits = mutableListOf<List<Platform>>()

    private fun showSetting() {
        compose.setContent {
            SekariTheme(darkTheme = false) {
                Surface {
                    if (displaySetting) {
                        PlatformPriorityScreen(
                            state = PlatformPriorityUiState(
                                settings = PlatformPrioritySettings(enabled = enabled, platforms = order),
                                isLoading = false,
                            ),
                            padding = PaddingValues(),
                            onEnabledChange = { enabled = it },
                            onOrderChange = {
                                order = it
                                commits.add(it)
                            },
                            onRetry = {},
                        )
                    }
                }
            }
        }
    }

    private fun row(platform: Platform): SemanticsNodeInteraction = compose.onNodeWithTag("platformPriority-${platform.name}")

    private fun handle(platform: Platform): SemanticsNodeInteraction =
        compose.onNodeWithTag("platformPriorityHandle-${platform.name}", useUnmergedTree = true)

    private fun startDrag(
        from: Platform,
        to: Platform,
        holdBeforeDragging: Boolean = false,
    ): SemanticsNodeInteraction {
        val source = handle(from)
        val distance = handle(to)
            .fetchSemanticsNode()
            .boundsInRoot.center.y - source
            .fetchSemanticsNode()
            .boundsInRoot.center.y
        source.performTouchInput {
            down(center)
            if (holdBeforeDragging) advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100.milliseconds.inWholeMilliseconds)
            moveBy(Offset(0f, distance / 2))
            moveBy(Offset(0f, distance / 2))
        }
        return source
    }

    private fun startLabelDrag(
        from: Platform,
        to: Platform,
    ): SemanticsNodeInteraction {
        val source = row(from)
        val distance = row(to)
            .fetchSemanticsNode()
            .boundsInRoot.center.y - source
            .fetchSemanticsNode()
            .boundsInRoot.center.y
        source.performTouchInput {
            down(Offset(width * 0.2f, centerY))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100.milliseconds.inWholeMilliseconds)
            moveBy(Offset(0f, distance / 2))
            moveBy(Offset(0f, distance / 2))
        }
        return source
    }

    @OptIn(ExperimentalTestApi::class)
    private fun moveWithAccessibility(
        platform: Platform,
        actionLabel: String,
    ) {
        row(platform).performCustomAccessibilityActionWithLabel(actionLabel)
    }

    @Test
    fun offBlocksDraggingAndEnablingAllowsMovingTheLastPlatformToTheTop() {
        showSetting()
        val toggle = compose.onNodeWithTag("platformPriorityEnabled")
        toggle.assertIsOff()
        row(Platform.KAKAO_PAGE).assertIsNotEnabled()
        startDrag(Platform.KAKAO_PAGE, Platform.RIDI).performTouchInput { up() }
        startLabelDrag(Platform.KAKAO_PAGE, Platform.RIDI).performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(initialOrder, order)
            assertTrue(commits.isEmpty())
        }

        toggle.performClick().assertIsOn()
        startDrag(Platform.KAKAO_PAGE, Platform.RIDI).performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(Platform.KAKAO_PAGE, Platform.RIDI, Platform.NAVER_SERIES), order)
            assertEquals(listOf(order), commits)
        }
        row(Platform.KAKAO_PAGE).assertTextContains("1순위")
        toggle.performClick().assertIsOff()
        toggle.performClick().assertIsOn()
        row(Platform.KAKAO_PAGE).assertTextContains("1순위")
    }

    @Test
    fun draggingOnlyCommitsOnReleaseAndCancelRestoresTheOriginalOrder() {
        enabled = true
        showSetting()
        val startY = row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top
        val source = startDrag(Platform.RIDI, Platform.KAKAO_PAGE)
        compose.runOnIdle {
            assertEquals(initialOrder, order)
            assertTrue(commits.isEmpty())
        }
        assertTrue(row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top > startY)
        source.performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(initialOrder, order)
            assertTrue(commits.isEmpty())
        }
        assertEquals(startY, row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top, 1f)

        startDrag(Platform.RIDI, Platform.KAKAO_PAGE).performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI), order)
            assertEquals(listOf(order), commits)
        }
    }

    @Test
    fun longPressingTheLabelReordersThePlatformOnceOnRelease() {
        enabled = true
        showSetting()
        val startY = row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top
        val source = startLabelDrag(Platform.RIDI, Platform.KAKAO_PAGE)
        compose.runOnIdle {
            assertEquals(initialOrder, order)
            assertTrue(commits.isEmpty())
        }
        assertTrue(row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top > startY)
        source.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI), order)
            assertEquals(listOf(order), commits)
        }
    }

    @Test
    fun holdingTheHandleBeforeDraggingStillCommitsOnlyOnce() {
        enabled = true
        showSetting()
        val startY = row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top
        val source = startDrag(Platform.RIDI, Platform.KAKAO_PAGE, holdBeforeDragging = true)
        assertTrue(row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top > startY)
        compose.runOnIdle { assertTrue(commits.isEmpty()) }
        source.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI), order)
            assertEquals(listOf(order), commits)
        }
    }

    @Test
    fun neighborsAnimateWhileDraggingAndTheReleasedRowSettlesIntoPlace() {
        enabled = true
        showSetting()
        val root = compose.onRoot()
        val start = handle(Platform.RIDI).fetchSemanticsNode().boundsInRoot.center
        val neighborStart = row(Platform.NAVER_SERIES).fetchSemanticsNode().boundsInRoot.top
        val rowHeight = row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.height
        compose.mainClock.autoAdvance = false
        try {
            root.performTouchInput {
                down(start)
                moveBy(Offset(0f, rowHeight * 0.2f))
            }
            compose.mainClock.advanceTimeByFrame()
            root.performTouchInput { moveBy(Offset(0f, rowHeight * 0.65f)) }
            compose.mainClock.advanceTimeByFrame()
            root.performTouchInput { moveBy(Offset(0f, rowHeight * 0.1f)) }
            compose.mainClock.advanceTimeBy(64.milliseconds.inWholeMilliseconds)
            val neighborFirst = row(Platform.NAVER_SERIES).fetchSemanticsNode().boundsInRoot.top
            compose.mainClock.advanceTimeBy(64.milliseconds.inWholeMilliseconds)
            val neighborSecond = row(Platform.NAVER_SERIES).fetchSemanticsNode().boundsInRoot.top
            assertTrue("Neighbor should start moving: $neighborStart -> $neighborFirst", neighborFirst < neighborStart)
            assertTrue("Neighbor should continue moving: $neighborFirst -> $neighborSecond", neighborSecond < neighborFirst)
            assertTrue("Neighbor should still be between slots", neighborSecond > neighborStart - rowHeight)
            compose.runOnIdle {
                assertEquals(initialOrder, order)
                assertTrue(commits.isEmpty())
            }
            root.performTouchInput { up() }
            compose.mainClock.advanceTimeByFrame()
            val settlingFirst = row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top
            compose.mainClock.advanceTimeBy(64.milliseconds.inWholeMilliseconds)
            val settlingSecond = row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top
            assertTrue("Released row should keep animating: $settlingFirst -> $settlingSecond", settlingFirst != settlingSecond)
            compose.runOnIdle { assertTrue(commits.isEmpty()) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle {
            assertEquals(listOf(Platform.NAVER_SERIES, Platform.RIDI, Platform.KAKAO_PAGE), order)
            assertEquals(listOf(order), commits)
        }
        assertEquals(neighborStart, row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test
    fun droppingInPlaceAndLongPressingWithoutMovingDoNotSave() {
        enabled = true
        showSetting()
        handle(Platform.RIDI).performTouchInput {
            down(center)
            moveBy(Offset(0f, height * 0.3f))
            up()
        }
        val before = row(Platform.RIDI).fetchSemanticsNode().boundsInRoot
        var longPressTimeout = 0L
        row(Platform.RIDI).performTouchInput {
            down(Offset(width * 0.2f, centerY))
            longPressTimeout = viewConfiguration.longPressTimeoutMillis
        }
        compose.waitUntil(timeoutMillis = longPressTimeout + 1.seconds.inWholeMilliseconds) {
            row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.width > before.width
        }
        assertTrue(row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.width > before.width)
        row(Platform.RIDI).performTouchInput { up() }
        assertEquals(before.width, row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.width, 1f)
        compose.runOnIdle {
            assertEquals(initialOrder, order)
            assertTrue(commits.isEmpty())
        }
    }

    @Test
    fun consecutiveDragsEachSaveTheirLatestOrderOnce() {
        enabled = true
        showSetting()
        startDrag(Platform.RIDI, Platform.KAKAO_PAGE).performTouchInput { up() }
        val first = listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI)
        compose.runOnIdle { assertEquals(listOf(first), commits) }
        startLabelDrag(Platform.KAKAO_PAGE, Platform.NAVER_SERIES).performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(Platform.KAKAO_PAGE, Platform.NAVER_SERIES, Platform.RIDI), order)
            assertEquals(listOf(first, order), commits)
        }
    }

    @Test
    fun landingBlocksAnotherDragAndAllowsTheNextDragAfterSavingOnce() {
        enabled = true
        showSetting()
        compose.mainClock.autoAdvance = false
        try {
            startDrag(Platform.RIDI, Platform.KAKAO_PAGE).performTouchInput { up() }
            compose.mainClock.advanceTimeBy(64.milliseconds.inWholeMilliseconds)
            compose.runOnIdle { assertTrue(commits.isEmpty()) }
            row(Platform.KAKAO_PAGE).assertIsNotEnabled()
            startDrag(Platform.KAKAO_PAGE, Platform.NAVER_SERIES).performTouchInput { up() }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle {
            assertEquals(listOf(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI)), commits)
            assertEquals(commits.last(), order)
        }
        row(Platform.KAKAO_PAGE).assertIsEnabled()
        startDrag(Platform.KAKAO_PAGE, Platform.NAVER_SERIES).performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(2, commits.size)
            assertEquals(listOf(Platform.KAKAO_PAGE, Platform.NAVER_SERIES, Platform.RIDI), order)
        }
    }

    @Test
    fun disposingAfterReleaseSavesOnceButDisposingDuringADragCancelsIt() {
        enabled = true
        showSetting()
        compose.mainClock.autoAdvance = false
        try {
            startDrag(Platform.RIDI, Platform.KAKAO_PAGE).performTouchInput { up() }
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle {
                assertTrue(commits.isEmpty())
                displaySetting = false
            }
            compose.mainClock.advanceTimeByFrame()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle {
            assertEquals(listOf(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI)), commits)
            order = initialOrder
            commits.clear()
            displaySetting = true
        }
        startDrag(Platform.RIDI, Platform.KAKAO_PAGE)
        compose.runOnIdle { displaySetting = false }
        compose.onRoot().performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(initialOrder, order)
            assertTrue(commits.isEmpty())
        }
    }

    @Test
    fun backgroundingAfterReleaseSavesOnceAndResumingDoesNotSaveAgain() {
        enabled = true
        showSetting()
        compose.mainClock.autoAdvance = false
        try {
            startDrag(Platform.RIDI, Platform.KAKAO_PAGE).performTouchInput { up() }
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle { assertTrue(commits.isEmpty()) }
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        } finally {
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle {
            assertEquals(listOf(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI)), commits)
        }
    }

    @Test
    fun disablingAfterReleaseSavesTheOrderOnceAndKeepsTheSettingOff() {
        enabled = true
        showSetting()
        compose.mainClock.autoAdvance = false
        try {
            startDrag(Platform.RIDI, Platform.KAKAO_PAGE).performTouchInput { up() }
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle { enabled = false }
            compose.mainClock.advanceTimeByFrame()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.onNodeWithTag("platformPriorityEnabled").assertIsOff()
        compose.runOnIdle {
            assertEquals(listOf(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI)), commits)
        }
    }

    @Test
    fun anExternalOrderDuringLandingReplacesTheDropWithoutSavingStaleOrder() {
        enabled = true
        showSetting()
        val external = listOf(Platform.KAKAO_PAGE, Platform.NAVER_SERIES, Platform.RIDI)
        compose.mainClock.autoAdvance = false
        try {
            startDrag(Platform.RIDI, Platform.KAKAO_PAGE).performTouchInput { up() }
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle { order = external }
            compose.mainClock.advanceTimeByFrame()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle {
            assertEquals(external, order)
            assertTrue(commits.isEmpty())
        }
    }

    @Test
    fun dropsNearEitherSideOfSlotBoundariesNeverLeaveInputLocked() {
        enabled = true
        showSetting()
        for (direction in listOf(-1, 1)) {
            for (difference in listOf(-0.25f, 0f, 0.25f)) {
                compose.runOnIdle {
                    order = initialOrder
                    commits.clear()
                }
                val neighbor = if (direction < 0) Platform.RIDI else Platform.KAKAO_PAGE
                val height = row(neighbor)
                    .fetchSemanticsNode()
                    .boundsInRoot.height
                    .toInt()
                val boundary = if (direction < 0) (height / 2 - height).toFloat() else (height / 2).toFloat()
                val delta = boundary + difference
                handle(Platform.NAVER_SERIES).performTouchInput {
                    down(center)
                    moveBy(Offset(0f, delta + direction * viewConfiguration.touchSlop))
                    up()
                }
                val moved = if (direction < 0) difference <= 0f else difference > 0f
                compose.runOnIdle {
                    val expected = if (!moved) {
                        initialOrder
                    } else if (direction < 0) {
                        listOf(Platform.NAVER_SERIES, Platform.RIDI, Platform.KAKAO_PAGE)
                    } else {
                        listOf(Platform.RIDI, Platform.KAKAO_PAGE, Platform.NAVER_SERIES)
                    }
                    assertEquals("direction=$direction difference=$difference", expected, order)
                    assertEquals(if (moved) 1 else 0, commits.size)
                }
                row(Platform.NAVER_SERIES).assertIsEnabled()
            }
        }
    }

    @Test
    fun everyPlatformCanMoveBothWaysAtFastNormalAndSlowSpeeds() {
        enabled = true
        showSetting()
        for (duration in listOf(80.milliseconds, 250.milliseconds, 900.milliseconds)) {
            for (from in initialOrder) {
                for (to in initialOrder.filter { it != from }) {
                    compose.runOnIdle {
                        order = initialOrder
                        commits.clear()
                    }
                    val start = handle(from).fetchSemanticsNode().boundsInRoot.center
                    val end = handle(to).fetchSemanticsNode().boundsInRoot.center
                    compose.onRoot().performTouchInput {
                        swipe(start = start, end = end, durationMillis = duration.inWholeMilliseconds)
                    }
                    compose.runOnIdle {
                        val expected = initialOrder.toMutableList().apply {
                            add(initialOrder.indexOf(to), removeAt(initialOrder.indexOf(from)))
                        }
                        assertEquals("$from -> $to in $duration", expected, order)
                        assertEquals(listOf(expected), commits)
                    }
                }
            }
        }
    }

    @Test
    fun longPressWithSmallFingerJitterCanDragDiagonallyOutOfTheLabel() {
        enabled = true
        showSetting()
        val source = row(Platform.RIDI).fetchSemanticsNode().boundsInRoot
        val destination = handle(Platform.KAKAO_PAGE).fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput {
            val start = Offset(source.left + source.width * 0.6f, source.top + source.height * 0.8f)
            down(start)
            moveBy(Offset(3f, 3f))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100.milliseconds.inWholeMilliseconds)
            moveTo((start + destination) / 2f)
            moveTo(destination)
            up()
        }
        compose.runOnIdle {
            assertEquals(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI), order)
            assertEquals(listOf(order), commits)
        }
    }

    @Test
    fun transferringTheDragToAnotherFingerDoesNotSaveUntilTheLastFingerLifts() {
        enabled = true
        showSetting()
        val root = compose.onRoot()
        val destination = handle(Platform.KAKAO_PAGE).fetchSemanticsNode().boundsInRoot.center
        val start = handle(Platform.RIDI).fetchSemanticsNode().boundsInRoot.center
        root.performTouchInput {
            down(pointerId = 0, position = start)
            moveTo(pointerId = 0, position = (start + destination) / 2f)
        }
        val handoff = handle(Platform.RIDI).fetchSemanticsNode().boundsInRoot.center
        root.performTouchInput {
            down(pointerId = 1, position = handoff)
            up(pointerId = 0)
        }
        compose.runOnIdle { assertTrue(commits.isEmpty()) }
        root.performTouchInput {
            moveTo(pointerId = 1, position = destination)
            up(pointerId = 1)
        }
        compose.runOnIdle {
            assertEquals(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI), order)
            assertEquals(listOf(order), commits)
        }
    }

    @Test
    fun aSecondFingerOnTheLabelCannotStealAnActiveHandleDrag() {
        enabled = true
        showSetting()
        val root = compose.onRoot()
        startDrag(Platform.RIDI, Platform.KAKAO_PAGE)
        val source = row(Platform.RIDI).fetchSemanticsNode().boundsInRoot
        root.performTouchInput {
            down(pointerId = 1, position = Offset(source.left + source.width * 0.2f, source.center.y))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100.milliseconds.inWholeMilliseconds)
            moveBy(pointerId = 1, delta = Offset(0f, 1f))
            up(pointerId = 1)
        }
        root.performTouchInput { up(pointerId = 0) }
        compose.runOnIdle {
            assertEquals(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI), order)
            assertEquals(listOf(order), commits)
        }
    }

    @Test
    fun theLastPositionOnTouchUpIsAppliedBeforeSavingOnce() {
        enabled = true
        showSetting()
        val root = compose.onRoot()
        val start = handle(Platform.KAKAO_PAGE).fetchSemanticsNode().boundsInRoot.center
        val end = handle(Platform.RIDI).fetchSemanticsNode().boundsInRoot.center
        root.performTouchInput {
            down(start)
            moveTo((start + end) / 2f)
            updatePointerTo(pointerId = 0, position = end)
            up()
        }
        compose.runOnIdle {
            assertEquals(listOf(Platform.KAKAO_PAGE, Platform.RIDI, Platform.NAVER_SERIES), order)
            assertEquals(listOf(order), commits)
        }
    }

    @Test
    fun draggingAcrossASlotAndBackDoesNotSaveOrLeaveInputLocked() {
        enabled = true
        showSetting()
        val root = compose.onRoot()
        val start = handle(Platform.RIDI).fetchSemanticsNode().boundsInRoot.center
        val end = handle(Platform.KAKAO_PAGE).fetchSemanticsNode().boundsInRoot.center
        root.performTouchInput {
            down(start)
            moveTo(end)
        }
        root.performTouchInput {
            moveTo(start)
            up()
        }
        compose.runOnIdle {
            assertEquals(initialOrder, order)
            assertTrue(commits.isEmpty())
        }
        row(Platform.RIDI).assertIsEnabled()
        startDrag(Platform.RIDI, Platform.KAKAO_PAGE).performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI)), commits)
        }
    }

    @Test
    fun externalOrderChangesInvalidateTheActiveDragAndTheNextDragUsesTheNewOrder() {
        enabled = true
        showSetting()
        val source = startDrag(Platform.RIDI, Platform.KAKAO_PAGE)
        val external = listOf(Platform.KAKAO_PAGE, Platform.NAVER_SERIES, Platform.RIDI)
        compose.runOnIdle { order = external }
        source.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(external, order)
            assertTrue(commits.isEmpty())
        }
        startDrag(Platform.KAKAO_PAGE, Platform.RIDI).performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(Platform.NAVER_SERIES, Platform.RIDI, Platform.KAKAO_PAGE), order)
            assertEquals(listOf(order), commits)
        }
    }

    @Test
    fun cancellingOrDisablingALongPressDragRestoresTheOriginalOrder() {
        enabled = true
        showSetting()
        val startY = row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top
        startLabelDrag(Platform.RIDI, Platform.KAKAO_PAGE).performTouchInput { cancel() }
        assertEquals(startY, row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top, 1f)
        val source = startLabelDrag(Platform.RIDI, Platform.KAKAO_PAGE)
        compose.runOnIdle { enabled = false }
        source.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(initialOrder, order)
            assertTrue(commits.isEmpty())
        }
        assertEquals(startY, row(Platform.RIDI).fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test
    fun swipingTheLabelInAShortWindowScrollsWithoutChangingTheOrder() {
        enabled = true
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 480.dp))) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
                    SekariTheme(darkTheme = false) {
                        PlatformPriorityScreen(
                            state = PlatformPriorityUiState(
                                settings = PlatformPrioritySettings(enabled = enabled, platforms = order),
                                isLoading = false,
                            ),
                            padding = PaddingValues(),
                            onEnabledChange = { enabled = it },
                            onOrderChange = {
                                order = it
                                commits.add(it)
                            },
                            onRetry = {},
                        )
                    }
                }
            }
        }
        val source = row(Platform.RIDI)
        val before = source.getUnclippedBoundsInRoot().top
        source.performTouchInput {
            swipe(
                start = Offset(width * 0.2f, centerY),
                end = Offset(width * 0.2f, -height * 1.5f),
                durationMillis = 200.milliseconds.inWholeMilliseconds,
            )
        }
        assertTrue(source.getUnclippedBoundsInRoot().top < before)
        row(Platform.KAKAO_PAGE).assertIsDisplayed().assertTextContains("3순위")
        compose.runOnIdle {
            assertEquals(initialOrder, order)
            assertTrue(commits.isEmpty())
        }
    }

    @Test
    fun disablingCancelsAnActiveDrag() {
        enabled = true
        showSetting()
        val source = startDrag(Platform.RIDI, Platform.KAKAO_PAGE)
        compose.runOnIdle { enabled = false }
        source.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(initialOrder, order)
            assertTrue(commits.isEmpty())
        }
    }

    @Test
    fun accessibilityMovesRespectTheEndsAndAreRemovedWhileOff() {
        enabled = true
        showSetting()
        assertEquals(
            listOf("아래로 이동"),
            row(Platform.RIDI).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label },
        )
        assertEquals(
            listOf("위로 이동"),
            row(Platform.KAKAO_PAGE).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label },
        )
        moveWithAccessibility(Platform.KAKAO_PAGE, "위로 이동")
        moveWithAccessibility(Platform.KAKAO_PAGE, "위로 이동")
        row(Platform.KAKAO_PAGE).assertTextContains("1순위")
        moveWithAccessibility(Platform.KAKAO_PAGE, "아래로 이동")
        row(Platform.KAKAO_PAGE).assertTextContains("2순위")
        compose.onNodeWithTag("platformPriorityEnabled").performClick()
        row(Platform.KAKAO_PAGE).assert(
            SemanticsMatcher("순서 변경 동작 없음") { node ->
                node.config.getOrNull(SemanticsActions.CustomActions).isNullOrEmpty()
            },
        )
    }

    @Test
    fun accessibleRowsReadPlatformBeforeRankAndExposeOneSwitchWithLargeTouchTargets() {
        enabled = true
        showSetting()
        compose.onAllNodes(isToggleable()).assertCountEquals(1)
        val toggle = compose.onNodeWithTag("platformPriorityEnabled")
        toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertIsOn()
        val toggleBounds = toggle.getUnclippedBoundsInRoot()
        assertTrue(toggleBounds.bottom - toggleBounds.top >= 48.dp)
        initialOrder.forEachIndexed { index, platform ->
            row(platform).assertTextEquals(platform.label, "${index + 1}순위")
            compose.onAllNodesWithText(platform.label).assertCountEquals(1)
            val rowBounds = row(platform).getUnclippedBoundsInRoot()
            assertTrue(rowBounds.bottom - rowBounds.top >= 48.dp)
            val handle = handle(platform).assertHasNoClickAction()
            val bounds = handle.getUnclippedBoundsInRoot()
            assertTrue(bounds.right - bounds.left >= 48.dp && bounds.bottom - bounds.top >= 48.dp)
            assertTrue(
                handle
                    .fetchSemanticsNode()
                    .config
                    .getOrNull(SemanticsProperties.ContentDescription)
                    .isNullOrEmpty(),
            )
        }
        toggle.performClick().assertIsOff()
        initialOrder.forEach { row(it).assertIsNotEnabled() }
    }

    @Test
    fun settingsListShowsTheSummaryAndOpensDetailWithoutToggling() {
        var selectedTheme: ThemeMode? = null
        var opened = 0
        var historyOpened = 0
        compose.setContent {
            SekariTheme(darkTheme = false) {
                SettingsScreen(
                    mode = ThemeMode.SYSTEM,
                    padding = PaddingValues(),
                    onTheme = { selectedTheme = it },
                    priority = PlatformPriorityUiState(settings = PlatformPrioritySettings(enabled = true), isLoading = false),
                    onOpenPlatformPriority = { opened++ },
                    deleteHistoryWithWork = false,
                    onOpenWorkDeletionHistory = { historyOpened++ },
                    installedVersionName = "0.1.0",
                    onOpenAppUpdate = {},
                )
            }
        }
        compose.onNodeWithTag("platformPriorityEnabled").assertDoesNotExist()
        row(Platform.RIDI).assertDoesNotExist()
        compose.onNodeWithText("앱 업데이트").assertTextContains("현재 버전 0.1.0")
        compose.onNodeWithText("자동 확인", substring = true).assertDoesNotExist()
        compose.onNodeWithText("기록도 함께 삭제").assertDoesNotExist()
        compose.onNodeWithText("서재에서 작품을 삭제할 때").assertTextContains("기록 남기기").performClick()
        compose.runOnIdle { assertEquals(1, historyOpened) }
        compose.onNodeWithText("사용").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
        compose.onNodeWithText("사용").assertIsDisplayed()
        compose.onNodeWithText("테마").performClick()
        compose.onNodeWithText("다크").performClick()
        compose.runOnIdle { assertEquals(ThemeMode.DARK, selectedTheme) }
    }

    @Test
    fun largeFontInAShortWindowKeepsEveryPlatformReachable() {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 480.dp))) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
                    SekariTheme(darkTheme = false) {
                        PlatformPriorityScreen(
                            state = PlatformPriorityUiState(
                                settings = PlatformPrioritySettings(enabled = enabled, platforms = order),
                                isLoading = false,
                            ),
                            padding = PaddingValues(),
                            onEnabledChange = { enabled = it },
                            onOrderChange = { order = it },
                            onRetry = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("platformPriorityEnabled").performScrollTo().performClick()
        row(Platform.KAKAO_PAGE).performScrollTo().assertIsDisplayed()
        moveWithAccessibility(Platform.KAKAO_PAGE, "위로 이동")
        row(Platform.KAKAO_PAGE).performScrollTo().assertTextContains("2순위")
        moveWithAccessibility(Platform.KAKAO_PAGE, "위로 이동")
        row(Platform.KAKAO_PAGE).performScrollTo().assertTextContains("1순위")
    }

    @Test
    fun loadingAndReadFailurePreventEditingAndOfferRetry() {
        var state by mutableStateOf(PlatformPriorityUiState())
        var retries = 0
        compose.setContent {
            SekariTheme(darkTheme = false) {
                PlatformPriorityScreen(
                    state = state,
                    padding = PaddingValues(),
                    onEnabledChange = { error("Loading settings must not be editable") },
                    onOrderChange = { error("Loading settings must not be editable") },
                    onRetry = { retries++ },
                )
            }
        }
        compose.onNodeWithContentDescription("플랫폼 설정 불러오는 중").assertIsDisplayed()
        compose.onNodeWithTag("platformPriorityEnabled").assertDoesNotExist()
        compose.runOnIdle { state = PlatformPriorityUiState(isLoading = false, loadError = "플랫폼 설정을 불러오지 못했습니다.") }
        compose.onNodeWithText("플랫폼 설정을 불러오지 못했습니다.").assertIsDisplayed()
        compose.onNodeWithTag("platformPriorityEnabled").assertDoesNotExist()
        compose.onNodeWithText("다시 시도").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }
}
