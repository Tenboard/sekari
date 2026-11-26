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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.model.Platform
import io.github.sekari.feature.settings.component.PlatformPrioritySetting
import io.github.sekari.settings.PlatformPrioritySettings
import io.github.sekari.settings.ThemeMode
import io.github.sekari.ui.theme.SekariTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlatformPrioritySettingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val initialOrder = listOf(Platform.RIDI, Platform.NAVER_SERIES, Platform.KAKAO_PAGE)
    private var enabled by mutableStateOf(false)
    private var order by mutableStateOf(initialOrder)
    private val commits = mutableListOf<List<Platform>>()

    private fun showSetting() {
        compose.setContent {
            SekariTheme(darkTheme = false) {
                Surface {
                    PlatformPrioritySetting(
                        enabled = enabled,
                        platforms = order,
                        onEnabledChange = { enabled = it },
                        onOrderChange = {
                            order = it
                            commits.add(it)
                        },
                    )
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
    ): SemanticsNodeInteraction {
        val source = handle(from)
        val distance = handle(to)
            .fetchSemanticsNode()
            .boundsInRoot.center.y - source
            .fetchSemanticsNode()
            .boundsInRoot.center.y
        source.performTouchInput {
            down(center)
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
    fun draggingTheLabelReordersThePlatformOnceOnRelease() {
        enabled = true
        showSetting()
        row(Platform.RIDI).performTouchInput {
            down(Offset(width * 0.2f, centerY))
            moveBy(Offset(0f, height * 2f))
            up()
        }
        compose.runOnIdle {
            assertEquals(listOf(Platform.NAVER_SERIES, Platform.KAKAO_PAGE, Platform.RIDI), order)
            assertEquals(listOf(order), commits)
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
        compose.setContent {
            SekariTheme(darkTheme = false) {
                SettingsScreen(
                    mode = ThemeMode.SYSTEM,
                    padding = PaddingValues(),
                    onTheme = { selectedTheme = it },
                    priority = PlatformPriorityUiState(settings = PlatformPrioritySettings(enabled = true), isLoading = false),
                    onOpenPlatformPriority = { opened++ },
                )
            }
        }
        compose.onNodeWithTag("platformPriorityEnabled").assertDoesNotExist()
        row(Platform.RIDI).assertDoesNotExist()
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
