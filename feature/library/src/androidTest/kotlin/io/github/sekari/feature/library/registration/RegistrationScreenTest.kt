package io.github.sekari.feature.library.registration

import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.test.then
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.model.Platform
import io.github.sekari.ui.theme.SekariTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class RegistrationScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var observedState: RegistrationUiState
    private var pickedCovers = 0
    private val registrations = mutableListOf<RegistrationUiState>()
    private val actions = mutableListOf<RegistrationAction>()
    private val fieldEdits = mutableListOf<RegistrationFieldEdit>()
    private val wholeFormActions = mutableListOf<RegistrationAction>()

    @Test
    fun enteringPlatformsAndRangesKeepsEachLinkAndUnitIndependent() {
        compose.setContent { Registration() }
        expand()
        field("registrationTitle").performTextInput("마남 이치")
        field("registrationTitle").assertTextContains("마남 이치")
        field("registrationAuthor").performTextInput("확인한 작가 표기")
        click("kind-COMIC")
        val first = current().items.single()
        choosePlatform(first.id, Platform.RIDI)
        field("link-${first.id}").performTextInput("https://link.ridi.com/m2btumd")
        click("unit-volume-${first.id}")
        field("range-start-${first.ranges.single().id}").performTextInput("1")
        field("range-end-${first.ranges.single().id}").performTextInput("3")

        click("addRange-${first.id}")
        val extra =
            current()
                .items
                .first()
                .ranges
                .last()
        field("range-start-${extra.id}").performTextInput("7")
        field("range-end-${extra.id}").performTextInput("7")
        val beforeCollapse = current()
        click("togglePlatform-${first.id}")
        compose.onNodeWithTag("togglePlatform-${first.id}").assertTextContains("1~3권, 7~7권 · 링크 입력됨")
        compose.onNodeWithTag("link-${first.id}").assertIsNotDisplayed()
        compose.onNodeWithTag("range-end-${extra.id}").assertIsNotDisplayed()
        assertEquals(beforeCollapse, current())
        click("togglePlatform-${first.id}")
        field("link-${first.id}").assertTextContains("https://link.ridi.com/m2btumd")
        field("range-start-${first.ranges.single().id}").assertTextContains("1")
        field("range-end-${first.ranges.single().id}").assertTextContains("3")
        field("range-start-${extra.id}").assertTextContains("7")
        field("range-end-${extra.id}").assertTextContains("7")
        assertEquals(beforeCollapse, current())
        compose.onNodeWithTag("addPlatform").assertIsDisplayed().performClick()
        val second = current().items.last()
        compose.onNodeWithTag("togglePlatform-${second.id}").assertIsDisplayed()
        choosePlatform(second.id, Platform.NAVER_SERIES)
        field("link-${second.id}").performTextInput("https://naver.me/5FERtD2Z")
        click("unit-episode-${second.id}")
        field("range-start-${second.ranges.single().id}").performTextInput("4")
        field("range-end-${second.ranges.single().id}").performTextInput("6")

        val entered = current()
        assertEquals("마남 이치", entered.title)
        assertEquals("확인한 작가 표기", entered.author)
        assertEquals(RegistrationKind.COMIC, entered.kind)
        assertEquals(RegistrationUnit.VOLUME, entered.items.first().unit)
        assertEquals(RegistrationUnit.EPISODE, entered.items.last().unit)
        assertEquals("https://link.ridi.com/m2btumd", entered.items.first().rawLink)
        assertEquals("https://naver.me/5FERtD2Z", entered.items.last().rawLink)
        assertTrue(entered.validation.isValid)

        click("removeRange-${extra.id}")
        click("removePlatform-${second.id}")
        val remaining = current().items.single()
        assertEquals(first.id, remaining.id)
        assertEquals(first.ranges.single().id, remaining.ranges.single().id)
        assertEquals("1", remaining.ranges.single().start)
        assertEquals("3", remaining.ranges.single().end)
    }

    @Test
    fun onlyAddingAPlatformExpandsTheSheetAndRevealsTheNewRow() {
        compose.setContent { Registration(initial = RegistrationUiState(items = emptyList())) }
        compose.onNodeWithContentDescription("작품 초기화").performClick()
        assertEquals(1, current().items.size)
        val sheet = compose.onNodeWithTag("registrationSheet")
        sheet.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "반쯤 열림"))
        compose.onNodeWithTag("addPlatform").assertIsDisplayed().performClick()
        assertEquals(2, current().items.size)
        sheet.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "펼쳐짐"))
        compose.onNodeWithTag("togglePlatform-${current().items.last().id}").assertIsDisplayed()
    }

    @Test
    fun correctingRangeAndPlatformLinkErrorsUpdatesTheVisibleFeedback() {
        val initial =
            populated().let { state ->
                state.copy(
                    items =
                        state.items.map { item ->
                            item.copy(
                                rawLink = "https://page.kakao.com/content/52742170/",
                                ranges = item.ranges.map { it.copy(start = "5", end = "2") },
                            )
                        },
                )
            }
        compose.setContent { Registration(initial = initial) }
        expand()
        val item = initial.items.single()
        val range = item.ranges.single()
        val errors = initial.validation.items.getValue(item.id)
        compose.onNodeWithTag("registerBook").assertIsNotEnabled()
        compose.onNodeWithTag("fetchMetadata-${item.id}").assertIsEnabled()
        compose.onNodeWithText(checkNotNull(errors.linkError)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(errors.ranges.getValue(range.id)).performScrollTo().assertIsDisplayed()

        field("link-${item.id}").performTextReplacement("https://link.ridi.com/m2btumd")
        field("range-end-${range.id}").performTextReplacement("8")

        assertTrue(current().validation.isValid)
        compose
            .onNodeWithTag("registerBook")
            .assertIsEnabled()
            .performClick()
        assertEquals(1, registrations.size)
        compose.onNodeWithText(checkNotNull(errors.linkError)).assertDoesNotExist()
        compose.onNodeWithText(errors.ranges.getValue(range.id)).assertDoesNotExist()
    }

    @Test
    fun loadingLocksEveryInputAndCancellationPreservesEnteredValues() {
        val entered = populated()
        val item = entered.items.single()
        val initial =
            entered.copy(
                metadata = RegistrationMetadataState.Loading(1, item.id, item.rawLink, item.platform),
            )
        compose.setContent { Registration(initial = initial) }
        expand()
        for (tag in listOf(
            "registrationTitle",
            "registrationAuthor",
            "kind-COMIC",
            "platform-${item.id}",
            "link-${item.id}",
            "unit-volume-${item.id}",
            "unit-episode-${item.id}",
            "range-start-${item.ranges.single().id}",
            "range-end-${item.ranges.single().id}",
            "addRange-${item.id}",
            "removeRange-${item.ranges.single().id}",
            "removePlatform-${item.id}",
            "addPlatform",
            "pickCover",
            "registerBook",
            "fetchMetadata-${item.id}",
        )) {
            compose.onNodeWithTag(tag).assertIsNotEnabled()
        }
        compose.onNodeWithContentDescription("작품 추가 닫기").assertIsEnabled()
        click("cancelMetadata")

        compose.onNodeWithTag("registrationTitle").assertIsEnabled()
        assertFalse(current().inputLocked)
        assertEquals(entered.title, current().title)
        assertEquals(entered.items, current().items)
        compose.onNodeWithTag("link-${item.id}").assertIsEnabled()
        assertEquals(0, pickedCovers)
    }

    @Test
    fun loadingAnimatesEmptyTitleAuthorAndCover() {
        val item = populated().items.single()
        val initial = RegistrationUiState(
            items = listOf(item),
            metadata = RegistrationMetadataState.Loading(1, item.id, item.rawLink, item.platform),
        )
        compose.mainClock.autoAdvance = false
        compose.setContent { Registration(initial = initial) }
        compose.mainClock.advanceTimeBy(400)
        val tags =
            listOf("registrationTitleLoading", "registrationAuthorLoading", "registrationCoverLoading", "registrationHeroTitleLoading")
        val baseline = tags.associateWith { tag ->
            compose
                .onNodeWithTag(tag, useUnmergedTree = true)
                .assertIsDisplayed()
                .captureToImage()
                .asAndroidBitmap()
        }
        val animated = mutableSetOf<String>()
        repeat(14) {
            compose.mainClock.advanceTimeBy(128)
            for (tag in tags - animated) {
                val frame = compose.onNodeWithTag(tag, useUnmergedTree = true).captureToImage().asAndroidBitmap()
                if (!baseline.getValue(tag).sameAs(frame)) animated.add(tag)
            }
        }
        assertEquals(tags.toSet(), animated)
    }

    @Test
    fun sharedLookupKeepsKnownTitleWhileOnlyMissingFieldsLoad() {
        val item = populated().items.single()
        compose.setContent {
            Registration(
                initial = populated().copy(
                    author = "",
                    metadata = RegistrationMetadataState.Loading(1, item.id, item.rawLink, item.platform),
                ),
                shared = true,
            )
        }
        compose.onNodeWithTag("sharedWorkTitle").assertIsDisplayed().assertTextContains("마남 이치")
        compose.onNodeWithTag("registrationTitle").assertTextContains("마남 이치")
        compose.onNodeWithTag("registrationTitleLoading", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("registrationAuthorLoading", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("registrationCoverLoading", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("registerBook").assertIsDisplayed().assertIsNotEnabled()
        click("cancelMetadata")
        compose.onNodeWithTag("registrationCoverLoading", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("registerBook").assertIsEnabled()
    }

    @Test
    fun collapsedCoverAreaShowsPlatformAndOwnedVolumeCount() {
        compose.setContent { Registration(initial = populated()) }
        compose.onNodeWithText("리디 3권").assertIsDisplayed()
    }

    @Test
    fun formTapIsHandledWhileTheSheetExpands() {
        compose.setContent { Registration() }
        val handle = compose.onNodeWithTag("registrationDragHandle", useUnmergedTree = true)
        val collapsedY = handle.fetchSemanticsNode().boundsInRoot.top
        compose.mainClock.autoAdvance = false

        compose
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))
            .performSemanticsAction(SemanticsActions.Expand)
        compose.mainClock.advanceTimeBy(64)
        assertTrue(handle.fetchSemanticsNode().boundsInRoot.top < collapsedY)
        compose.onNodeWithTag("registrationSheet").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "반쯤 열림"),
        )

        compose.onNodeWithTag("kind-COMIC").assertIsDisplayed().performTouchInput { click() }
        compose.mainClock.autoAdvance = true

        assertEquals(RegistrationKind.COMIC, current().kind)
    }

    @Test
    fun formTapIsHandledAfterTheWindowShrinksDuringASheetDrag() {
        var height by mutableStateOf(640.dp)
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, height))) {
                Registration()
            }
        }
        val handle = compose.onNodeWithTag("registrationDragHandle", useUnmergedTree = true)
        val collapsedY = handle.fetchSemanticsNode().boundsInRoot.top
        handle.performTouchInput {
            down(position = center)
            repeat(4) { moveBy(delta = Offset(0f, -16.dp.toPx())) }
        }
        assertTrue(handle.fetchSemanticsNode().boundsInRoot.top < collapsedY)

        compose.runOnIdle { height = 350.dp }
        handle.performTouchInput { up() }
        val title = compose.onNodeWithTag("registrationTitle")
        title.assertIsDisplayed().performTouchInput { click() }
        title.assertIsFocused()
    }

    @Test
    fun downwardDragAtTheCollapsedLimitDoesNotBounceTheSheet() {
        compose.setContent { Registration(initial = populated()) }
        compose.onNodeWithTag("registrationSheet").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "반쯤 열림"),
        )
        val handle = compose.onNodeWithTag("registrationDragHandle", useUnmergedTree = true)
        val collapsedY = handle.fetchSemanticsNode().boundsInRoot.top
        compose.mainClock.autoAdvance = false

        handle.performTouchInput {
            down(position = center)
            repeat(4) { moveBy(delta = Offset(0f, 24.dp.toPx())) }
        }
        assertEquals(collapsedY, handle.fetchSemanticsNode().boundsInRoot.top, 1f)
        handle.performTouchInput { up() }

        repeat(20) {
            compose.mainClock.advanceTimeByFrame()
            assertEquals(collapsedY, handle.fetchSemanticsNode().boundsInRoot.top, 1f)
        }
    }

    @Test
    fun coverFollowsTheSheetWhenADragPausesAndReverses() {
        compose.setContent { Registration(initial = populated()) }
        val cover = compose.onNodeWithTag("pickCover")
        val content = compose.onNodeWithTag("registrationContent")
        val handle = compose.onNodeWithTag("registrationDragHandle", useUnmergedTree = true)
        val large = cover.fetchSemanticsNode().boundsInRoot
        val coverArea = compose.onNodeWithTag("coverArea").fetchSemanticsNode().boundsInRoot
        assertEquals(coverArea.center.y, large.center.y, 1f)
        val collapsedY = handle.fetchSemanticsNode().boundsInRoot.top
        expand()
        cover.assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(64.dp)
        val small = cover.fetchSemanticsNode().boundsInRoot
        val heading = compose.onNodeWithText("작품 공통 정보").fetchSemanticsNode().boundsInRoot
        assertEquals(heading.center.y, small.center.y, 1f)
        val expandedY = handle.fetchSemanticsNode().boundsInRoot.top
        val travel = collapsedY - expandedY
        assertTrue(travel > 0f)
        val touchStart = small.center - content.fetchSemanticsNode().boundsInRoot.topLeft

        fun assertBetweenAnchors(): Float {
            val fraction = (handle.fetchSemanticsNode().boundsInRoot.top - expandedY) / travel
            assertTrue("Expected a partial drag, got $fraction", fraction in 0.05f..0.95f)
            val expected = lerp(small, large, fraction)
            val actual = cover.fetchSemanticsNode().boundsInRoot
            assertEquals(expected.left, actual.left, 2f)
            assertEquals(expected.top, actual.top, 2f)
            assertEquals(expected.width, actual.width, 2f)
            assertEquals(expected.height, actual.height, 2f)
            return fraction
        }

        content.performTouchInput {
            down(touchStart)
            moveBy(Offset(0f, travel * 0.15f))
            moveBy(Offset(0f, travel * 0.45f))
        }
        val descending = assertBetweenAnchors()
        content.performTouchInput { moveBy(Offset(0f, -travel * 0.25f)) }
        assertTrue(assertBetweenAnchors() < descending)
        content.performTouchInput {
            moveBy(Offset(0f, -travel))
            up()
        }
        cover.assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(64.dp)
        assertEquals(0, pickedCovers)
        cover.performTouchInput { click() }
        assertEquals(1, pickedCovers)
        content.performTouchInput {
            down(touchStart)
            moveBy(Offset(0f, travel * 0.15f))
            moveBy(Offset(0f, travel))
            up()
        }
        assertEquals(large, cover.fetchSemanticsNode().boundsInRoot)
        cover.performTouchInput { click() }
        assertEquals(2, pickedCovers)
    }

    @Test
    fun compactHeightKeepsOneClickableCoverInTheHeader() {
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 300.dp))) {
                Registration()
            }
        }
        val cover = compose.onNodeWithTag("pickCover")
        cover.assertIsDisplayed().assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(64.dp)
        cover.performTouchInput { click() }
        assertEquals(1, pickedCovers)
    }

    @Test
    fun aTitleWithoutAKindShowsTheReasonAndCannotBeRegistered() {
        compose.setContent { Registration(initial = RegistrationUiState(title = "종류 선택 필요")) }
        expand()
        compose.onNodeWithTag("registerBook").assertIsNotEnabled()
        compose.onNodeWithText("작품 종류를 선택해 주세요.").performScrollTo().assertIsDisplayed()

        click("kind-COMIC")
        compose.onNodeWithTag("registerBook").assertIsEnabled()
        assertEquals(RegistrationKind.COMIC, current().kind)
    }

    @Test
    fun validRidiInputShowsTheOverwriteNoticeBeforeLookupAndEmitsTheItemId() {
        val initial = populated()
        compose.setContent { Registration(initial = initial) }
        compose
            .onNodeWithTag("pickCover")
            .assertIsDisplayed()
            .assertWidthIsEqualTo(80.dp)
            .assertHeightIsEqualTo(120.dp)
        compose.onNodeWithTag("registrationForm").assertIsDisplayed()
        compose.onNodeWithTag("registrationTitle").assertIsDisplayed().assertTextContains(initial.title)
        expand()

        compose.onNodeWithTag("registerBook").assertIsEnabled()
        val itemId = initial.items.single().id
        compose
            .onNodeWithText("불러오면 이 작품의 제목·작가·표지를 링크에서 확인한 값으로 덮어써요.", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("이 항목의 플랫폼도 링크에 맞추고, 보유 범위는 유지해요.", substring = true)
        compose
            .onNodeWithTag("fetchMetadata-$itemId")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(RegistrationAction.FetchMetadata(itemId), actions.last())
        assertEquals(initial, current())
    }

    @Test
    fun linkInfoUsesTheSelectedRowsCurrentInputAndKeepsTheFormInPlace() {
        val url = "https://ridibooks.com/books/9000302"
        val initial = populated()
        val second = RegistrationItem(id = 3, platform = Platform.RIDI, rawLink = url)
        compose.setContent { Registration(initial = initial.copy(items = initial.items + second, nextId = 4)) }
        expand()
        val open = field("linkFacts-3")
        val form = compose.onNodeWithTag("registrationForm")
        val offset = form.scrollOffset()
        open.performClick()
        dialogText(url).assertIsDisplayed()
        dialogText(initial.items.single().rawLink).assertDoesNotExist()
        dialogText("확인한 최종 링크").assertDoesNotExist()
        dialogText("닫기").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(offset, form.scrollOffset(), 1f)
        assertEquals(second, current().items.last())

        val replace = requireNotNull(field("link-3").fetchSemanticsNode().config[SemanticsActions.SetText].action)
        val showInfo = requireNotNull(open.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            replace(AnnotatedString("주소가 없는 공유 문구"))
            showInfo()
        }
        dialogText("http 또는 https 링크 하나를 입력해 주세요.").assertIsDisplayed()
        dialogText(url).assertDoesNotExist()
        dialogText("닫기").performClick()
        field("link-3").performTextReplacement("")
        click("linkFacts-3")
        dialogText("확인된 링크가 없어요.").assertIsDisplayed()
        assertTrue(actions.none { it is RegistrationAction.FetchMetadata })
    }

    @Test
    fun longLinkCanBeScrolledWithTheCloseButtonStillVisible() {
        val url = "https://ridibooks.com/books/9000302?ref=" + "series-".repeat(400)
        val initial = populated()
        val item = initial.items.single().copy(rawLink = url)
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.FontScale(1.6f)) {
                Registration(initial = initial.copy(items = listOf(item)), shared = true)
            }
        }
        click("linkFacts-1")
        dialogText(url).assertIsDisplayed()
        val body = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyAncestor(isDialog()))
        body.performTouchInput { swipeUp() }
        assertTrue("긴 링크의 본문을 위로 밀면 스크롤되어야 합니다.", body.scrollOffset() > 0f)
        dialogText("닫기").assertIsDisplayed().performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(url, current().items.single().rawLink)
    }

    @Test
    fun savingLocksTheDraftAndKeepsTheEmptyCoverVisible() {
        var ready by mutableStateOf(false)
        var saving by mutableStateOf(false)
        compose.setContent {
            Registration(
                initial = populated(),
                coverReadyForSave = ready,
                saving = saving,
            )
        }
        val button = compose.onNodeWithTag("registerBook")
        button.assertIsNotEnabled()
        compose.runOnIdle { ready = true }
        button.assertIsEnabled()
        compose.runOnIdle { saving = true }
        button.assertIsNotEnabled().assertTextContains("저장 중…")
        compose.onNodeWithTag("registrationTitle").assertIsNotEnabled()
        compose.onNodeWithTag("addPlatform").assertIsNotEnabled()
        compose
            .onNodeWithTag("pickCover")
            .assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "표지 미확인"))
        compose.onNodeWithContentDescription("작품 추가 닫기").assertIsNotEnabled()
        compose.onNodeWithContentDescription("작품 초기화").assertIsNotEnabled()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertTrue(actions.isEmpty())
    }

    @Test
    fun closingAnEditedDraftRequiresConfirmationAndKeepingItPreservesInput() {
        compose.setContent { Registration(initial = populated()) }
        compose.onNodeWithContentDescription("작품 추가 닫기").performClick()
        compose.onNodeWithTag("keepRegistration").assertIsDisplayed().performClick()
        assertFalse(current().showDiscardConfirmation)
        assertEquals("마남 이치", current().title)
        assertFalse(current().closeRequested)

        compose.onNodeWithContentDescription("작품 추가 닫기").performClick()
        compose.onNodeWithTag("discardRegistration").assertIsDisplayed().performClick()
        assertTrue(current().closeRequested)
        assertEquals(RegistrationAction.ConfirmClose, actions.last())
    }

    @Test
    fun compactDarkScreenWithLargeTextKeepsFormAndCloseControlsReachable() {
        compose.setContent {
            DeviceConfigurationOverride(
                override = DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then DeviceConfigurationOverride.FontScale(1.8f),
            ) {
                Registration(
                    initial = populated(),
                    dark = true,
                )
            }
        }
        expand()
        val range =
            current()
                .items
                .single()
                .ranges
                .single()
        field("range-end-${range.id}").performTextReplacement("12")
        hideKeyboard()

        field("range-end-${range.id}").assertIsDisplayed().assertTextContains("12")
        compose
            .onNodeWithTag("registerBook")
            .assertIsDisplayed()
            .assertIsEnabled()
        compose.onNodeWithContentDescription("작품 추가 닫기").assertIsDisplayed().performClick()
        compose.onNodeWithTag("keepRegistration").assertIsDisplayed()
        compose.onNodeWithTag("discardRegistration").assertIsDisplayed()
    }

    @Test
    fun directDraftKeepsEditedRangesAndCollapsedPlatformsAcrossWindowSizes() {
        var width by mutableStateOf(720.dp)
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(720.dp, 760.dp))) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .width(width)
                            .fillMaxHeight(),
                    ) {
                        Registration(initial = populated())
                    }
                }
            }
        }
        val left = compose.onNodeWithTag("registrationCommonPane").fetchSemanticsNode().boundsInRoot
        val right = compose.onNodeWithTag("registrationForm").fetchSemanticsNode().boundsInRoot
        assertTrue(left.right <= right.left)
        field("registrationTitle").performClick()
        field("registrationTitle").performTextReplacement("접으며 입력한 작품")
        field("registrationTitle").performSemanticsAction(SemanticsActions.SetSelection) { it(8, 8, false) }
        field("registrationTitle").assertIsFocused()
        compose.runOnIdle { width = 360.dp }
        compose.onNodeWithTag("registrationSheet").assertExists()
        field("registrationTitle").assertIsFocused().assertTextContains("접으며 입력한 작품")
        field("registrationTitle").performTextInput("새 ")
        field("registrationTitle").assertTextContains("접으며 입력한 새 작품")
        compose.runOnIdle { width = 720.dp }
        field("range-end-2").performTextReplacement("19")
        field("range-end-2").performSemanticsAction(SemanticsActions.SetSelection) { it(1, 1, false) }
        hideKeyboard()
        click("togglePlatform-1")
        compose.onNodeWithTag("addPlatform").performClick()
        val newId = current().items.last().id
        compose.onNodeWithTag("togglePlatform-$newId").assertIsDisplayed()

        compose.runOnIdle { width = 360.dp }
        compose.onNodeWithTag("registrationSheet").assertIsDisplayed()
        field("registrationTitle").assertTextContains("접으며 입력한 새 작품")
        field("togglePlatform-1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "접힘"))
        compose.runOnIdle { width = 720.dp }
        field("togglePlatform-1").performClick()
        val restoredEnd = field("range-end-2").assertTextContains("19")
        restoredEnd.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(1)))
        assertEquals(listOf(1L, newId), current().items.map { it.id })
        compose.onNodeWithTag("registerBook").assertIsEnabled()
    }

    @Test
    fun typingSendsOnlyFieldEditsAndClosingIncludesTheFirstPendingCharacter() {
        compose.setContent { Registration() }
        expand()
        field("registrationTitle").performTextReplacement("작")
        field("registrationTitle").performTextReplacement("작품")
        field("registrationAuthor").performTextReplacement("작가")
        compose.runOnIdle {
            assertEquals(
                listOf(
                    RegistrationFieldEdit(RegistrationTextKey.Title, "", "작"),
                    RegistrationFieldEdit(RegistrationTextKey.Title, "작", "작품"),
                    RegistrationFieldEdit(RegistrationTextKey.Author, "", "작가"),
                ),
                fieldEdits,
            )
            assertTrue(wholeFormActions.isEmpty())
        }
        compose.onNodeWithContentDescription("작품 초기화").performClick()
        val setTitle = requireNotNull(field("registrationTitle").fetchSemanticsNode().config[SemanticsActions.SetText].action)
        val closeNode = compose.onNodeWithContentDescription("작품 추가 닫기").fetchSemanticsNode()
        val close = requireNotNull(closeNode.config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            setTitle(AnnotatedString("첫"))
            close()
        }
        compose.onNodeWithTag("discardRegistration").assertIsDisplayed()
        assertEquals("첫", current().title)
        assertEquals(listOf(RegistrationAction.RequestClose), wholeFormActions)
    }

    @Test
    fun retypingTheSameTitleInTheResetFramePublishesItAgain() {
        compose.setContent { Registration() }
        expand()
        val title = field("registrationTitle")
        title.performTextReplacement("같은 제목")
        val setTitle = requireNotNull(title.fetchSemanticsNode().config[SemanticsActions.SetText].action)
        val resetNode = compose.onNodeWithContentDescription("작품 초기화").fetchSemanticsNode()
        val reset = requireNotNull(resetNode.config[SemanticsActions.OnClick].action)

        compose.runOnIdle {
            reset()
            setTitle(AnnotatedString("같은 제목"))
        }

        assertEquals("같은 제목", current().title)
        val edit = RegistrationFieldEdit(RegistrationTextKey.Title, "", "같은 제목")
        assertEquals(listOf(edit, edit), fieldEdits)
    }

    @Test
    fun resetAndReaddingAPlatformKeepsItsPreviousPendingLinkOutOfTheNewRow() {
        compose.setContent { Registration() }
        compose.onNodeWithTag("addPlatform").performClick()
        val itemId = current().items.last().id
        val link = field("link-$itemId").fetchSemanticsNode()
        val reset = compose.onNodeWithContentDescription("작품 초기화").fetchSemanticsNode()
        val add = compose.onNodeWithTag("addPlatform").fetchSemanticsNode()
        val setLink = requireNotNull(link.config[SemanticsActions.SetText].action)
        val resetForm = requireNotNull(reset.config[SemanticsActions.OnClick].action)
        val addPlatform = requireNotNull(add.config[SemanticsActions.OnClick].action)

        compose.runOnIdle {
            setLink(AnnotatedString("https://link.ridi.com/m2btumd"))
            resetForm()
            addPlatform()
        }

        val added = current().items.last()
        assertEquals(itemId, added.id)
        assertEquals("", added.rawLink)
        field("link-$itemId").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test
    fun savingInTheSameFrameIncludesTheLastTextEdit() {
        compose.setContent { Registration(initial = populated()) }
        expand()
        val setTitle = requireNotNull(field("registrationTitle").fetchSemanticsNode().config[SemanticsActions.SetText].action)
        val save = requireNotNull(
            compose
                .onNodeWithTag("registerBook")
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action,
        )

        compose.runOnIdle {
            setTitle(AnnotatedString("저장 직전 입력"))
            save()
        }

        assertEquals("저장 직전 입력", registrations.single().title)
        assertEquals(listOf(RegistrationAction.TitleChanged("저장 직전 입력")), actions.filterIsInstance<RegistrationAction.TitleChanged>())
    }

    @Test
    fun sharedLookupShowsOnlyMissingValuesAndKeepsLinkWhenFolded() {
        var width by mutableStateOf(720.dp)
        val initial = populated().copy(
            author = "",
            metadata = RegistrationMetadataState.Loading(1, 1, "https://link.ridi.com/m2btumd", Platform.RIDI),
        )
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(width, 760.dp))) {
                Registration(
                    initial = initial,
                    shared = true,
                )
            }
        }
        compose.onNodeWithTag("registrationCommonPane").assertIsDisplayed()
        compose.onNodeWithTag("registrationHeroTitleLoading").assertDoesNotExist()
        compose.onNodeWithTag("registrationCoverLoading", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("registrationTitle").assertTextContains(initial.title)
        compose.onNodeWithTag("registerBook").assertIsNotEnabled()
        compose.runOnIdle { width = 360.dp }
        compose.onNodeWithTag("registrationSheet").assertDoesNotExist()
        click("cancelMetadata")
        field("link-1").assertTextContains(initial.items.single().rawLink)
        compose.runOnIdle { width = 720.dp }
        compose.onNodeWithTag("registrationCoverLoading", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("cancelSharedDraft").assertIsDisplayed()
    }

    @Test
    fun lookupCanBeCancelledAndRetriedAfterResizingTheForm() {
        var state by mutableStateOf(populated())
        var width by mutableStateOf(720.dp)
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(width, 760.dp))) {
                SekariTheme(darkTheme = false) {
                    RegistrationScreen(
                        state = state,
                        coverFile = null,
                        coverLoading = false,
                        snackbar = remember { SnackbarHostState() },
                        onPickCover = {},
                        onFieldEdit = { state.textValue(it.key) },
                        onAction = { action, _ ->
                            val next = if (action is RegistrationAction.FetchMetadata) {
                                RegistrationAction.MetadataStarted(action.itemId, requestId = 1)
                            } else {
                                action
                            }
                            state = reduceRegistration(state, next)
                            null
                        },
                    )
                }
            }
        }
        click("fetchMetadata-1")
        compose.onNodeWithTag("metadataStatus").assertIsDisplayed()
        compose.onNodeWithTag("cancelMetadata").assertIsDisplayed().performClick()
        compose.onNodeWithTag("metadataResult").assertIsDisplayed().assertTextContains("불러오기를 취소했어요", substring = true)
        click("fetchMetadata-1")
        compose.runOnIdle { state = reduceRegistration(state, RegistrationAction.MetadataFailed(1, "연결에 실패했어요.")) }
        val failure = compose.onNodeWithTag("metadataStatus-1")
        failure.assertIsDisplayed().assertTextContains("연결에 실패했어요.", substring = true)
        compose.runOnIdle { width = 360.dp }
        failure.performScrollTo().assertIsDisplayed()
        field("fetchMetadata-1").assertTextContains("정보 다시 불러오기").performClick()
        compose.onNodeWithTag("cancelMetadata").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { state = state.copy(metadata = RegistrationMetadataState.Succeeded(itemId = 1)) }
        compose
            .onNodeWithTag("metadataResult")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("작품 정보를 반영했어요.", substring = true)
    }

    @Test
    fun sharedTitleKeepsItsFocusSelectionAndDismissedKeyboardAcrossWidths() {
        var width by mutableStateOf(720.dp)
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(width, 760.dp))) {
                Registration(
                    initial = populated(),
                    shared = true,
                )
            }
        }
        val title = field("registrationTitle")
        title.performClick()
        title.performSemanticsAction(SemanticsActions.SetSelection) { it(3, 3, false) }
        hideKeyboard()
        val window = compose.activity.window.decorView

        fun keyboardVisible() = ViewCompat.getRootWindowInsets(window)?.isVisible(WindowInsetsCompat.Type.ime())

        compose.waitUntil(5.seconds.inWholeMilliseconds) { keyboardVisible() == false }
        title.assertIsFocused()
        compose.runOnIdle { width = 360.dp }

        compose.onNodeWithTag("registrationCommonPane").assertDoesNotExist()
        title.assertIsFocused().performTextInput("새 ")
        title.assertTextContains("마남 새 이치")
        compose.runOnIdle { width = 720.dp }
        compose.onNodeWithTag("registrationCommonPane").assertIsDisplayed()
        title.assertIsFocused().assertTextContains("마남 새 이치")
        title.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(5)))
        compose.runOnIdle { assertEquals(false, keyboardVisible()) }
    }

    @Test
    fun directFormKeepsTheScrolledPlatformAcrossWidths() = assertPlatformScrollAcrossWidths(shared = false)

    @Test
    fun sharedFormKeepsTheScrolledPlatformAcrossWidths() = assertPlatformScrollAcrossWidths(shared = true)

    @Test
    fun directFormKeepsTheRightPaneWhenCommonInformationIsAtTheTop() = assertRightPaneAfterRoundTrip(shared = false)

    @Test
    fun sharedFormKeepsTheRightPaneWhenCommonInformationIsAtTheTop() = assertRightPaneAfterRoundTrip(shared = true)

    @Test
    fun directFormOpensAtThePlatformVisibleAfterKeyboardScrolling() = assertKeyboardScrollAcrossWidths(shared = false)

    @Test
    fun sharedFormOpensAtThePlatformVisibleAfterKeyboardScrolling() = assertKeyboardScrollAcrossWidths(shared = true)

    @Test
    fun sharedFormRestoresThePlatformScrolledToWhileAnotherLinkHasFocus() =
        assertKeyboardScrollAcrossWidths(shared = true, dragWithKeyboard = true)

    @Test
    fun directFormRestoresThePlatformScrolledToWhileAnotherLinkHasFocus() =
        assertKeyboardScrollAcrossWidths(shared = false, dragWithKeyboard = true)

    @Test
    fun unfoldingWithTheKeyboardOpenKeepsTheManuallyScrolledPlatform() =
        assertKeyboardScrollAcrossWidths(shared = true, dragWithKeyboard = true, keepKeyboardOpen = true)

    @Test
    fun wideningTheDirectFormWithTheKeyboardOpenKeepsTheManuallyScrolledPlatform() =
        assertKeyboardScrollAcrossWidths(shared = false, dragWithKeyboard = true, keepKeyboardOpen = true)

    @Test
    fun recreatingTheSingleColumnAsTwoPanesKeepsThePlatformAndFocusedLink() {
        val restoration = StateRestorationTester(compose)
        var launchWidth = 360.dp
        val initial = fivePlatforms()
        restoration.setContent {
            val width = remember { launchWidth }
            FormWindow(width = width) {
                Registration(
                    initial = initial,
                    shared = true,
                )
            }
        }
        val form = compose.onNodeWithTag("registrationForm")
        form.scrollToPlatform(3)
        val link = compose.onNodeWithTag("link-3")
        link.performSemanticsAction(SemanticsActions.RequestFocus)
        link.performSemanticsAction(SemanticsActions.SetSelection) { it(3, 3, false) }
        hideKeyboard()
        form.scrollToPlatform(2, 12.dp)

        launchWidth = 720.dp
        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithTag("registrationCommonPane").assertIsDisplayed()
        link.assertIsFocused().assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(3)))
        assertEquals(2L, form.platformAtTop())
        compose.onNodeWithTag("togglePlatform-2").assertIsDisplayed()
    }

    private fun assertKeyboardScrollAcrossWidths(
        shared: Boolean,
        dragWithKeyboard: Boolean = false,
        keepKeyboardOpen: Boolean = false,
    ) {
        var width by mutableStateOf(720.dp)
        val initial = fivePlatforms()
        compose.setContent {
            FormWindow(
                width = width,
                height = 860.dp,
            ) {
                Registration(
                    initial = initial,
                    shared = shared,
                )
            }
        }
        val form = compose.onNodeWithTag("registrationForm")
        val link = compose.onNodeWithTag("link-3")
        val window = compose.activity.window.decorView

        fun keyboardVisible() = ViewCompat.getRootWindowInsets(window)?.isVisible(WindowInsetsCompat.Type.ime()) == true

        form.scrollToPlatform(3, 12.dp)
        link.performSemanticsAction(SemanticsActions.RequestFocus)
        hideKeyboard()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { !keyboardVisible() }
        form.scrollToPlatform(3, 12.dp)
        compose.runOnIdle { width = 360.dp }
        link.assertIsFocused().assertIsDisplayed()
        val beforeKeyboard = form.scrollOffset()
        val fullHeight = form.getUnclippedBoundsInRoot().height
        val linkBottom = link.getUnclippedBoundsInRoot().bottom - form.getUnclippedBoundsInRoot().top
        link.performClick()
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            keyboardVisible() && form.getUnclippedBoundsInRoot().height < fullHeight
        }
        if (linkBottom > form.getUnclippedBoundsInRoot().height) {
            compose.waitUntil(5.seconds.inWholeMilliseconds) { form.scrollOffset() > beforeKeyboard }
        }
        link.assertIsFocused().assertIsDisplayed()
        if (dragWithKeyboard) {
            link.performSemanticsAction(SemanticsActions.SetSelection) { it(3, 3, false) }
            form.scrollToPlatform(2, 12.dp)
            val beforeDrag = form.scrollOffset()
            val distance = with(form.fetchSemanticsNode().layoutInfo.density) { 60.dp.toPx() }
            form.performTouchInput {
                val start = Offset(2f, centerY)
                swipeWithVelocity(start, start - Offset(0f, distance), endVelocity = 0f)
            }
            assertTrue(form.scrollOffset() > beforeDrag)
            assertTrue(keyboardVisible())
        }
        val secondPlatformOffset = form.headerOffset(2)
        if (!keepKeyboardOpen) {
            hideKeyboard()
            compose.waitUntil(5.seconds.inWholeMilliseconds) {
                !keyboardVisible() && form.getUnclippedBoundsInRoot().height >= fullHeight - 1.dp
            }
        }
        val visiblePlatform = requireNotNull(form.platformAtTop())
        if (dragWithKeyboard) {
            assertEquals(2L, visiblePlatform)
            assertEquals(secondPlatformOffset.value, form.headerOffset(2).value, 1f)
        }
        compose.runOnIdle { width = 720.dp }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { keyboardVisible() == keepKeyboardOpen }
        assertEquals(visiblePlatform, form.platformAtTop())
        link.assertIsFocused()
        if (dragWithKeyboard) {
            assertEquals(secondPlatformOffset.value, form.headerOffset(2).value, 1f)
            link.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(3)))
            link.performTextInput("x")
            link.assertTextContains("httxps://", substring = true).assertIsDisplayed()
            compose
                .onNodeWithTag("link-4")
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .assertIsFocused()
                .assertIsDisplayed()
        } else {
            link.assertIsDisplayed()
        }
    }

    @Test
    fun unfoldingDuringLookupShowsCommonInformationAndStartsTheNewRightPaneAtTheTop() {
        var width by mutableStateOf(360.dp)
        var state by mutableStateOf(fivePlatforms())
        compose.setContent {
            FormWindow(width = width) {
                SekariTheme(darkTheme = false) {
                    RegistrationScreen(
                        state = state,
                        coverFile = null,
                        coverLoading = false,
                        snackbar = remember { SnackbarHostState() },
                        onPickCover = {},
                        onCloseSharedDraft = {},
                        onFieldEdit = { state.textValue(it.key) },
                        onAction = { action, _ ->
                            if (action is RegistrationAction.FetchMetadata) {
                                state = reduceRegistration(state, RegistrationAction.MetadataStarted(action.itemId, requestId = 1))
                            }
                            null
                        },
                    )
                }
            }
        }
        val form = compose.onNodeWithTag("registrationForm")
        form.scrollToPlatform(3)
        click("fetchMetadata-3")
        compose.onNodeWithTag("cancelMetadata").assertIsDisplayed()
        assertEquals(0f, form.scrollOffset(), 1f)
        compose.runOnIdle { width = 720.dp }
        compose.onNodeWithTag("cancelMetadata").assertIsDisplayed()
        assertEquals(0f, compose.onNodeWithTag("registrationCommonPane").scrollOffset(), 1f)
        assertEquals(0f, form.scrollOffset(), 1f)
    }

    @Test
    fun foldingTheDirectHeaderShowsTheStartOfTheInputForm() = assertHeaderAfterFolding(shared = false)

    @Test
    fun foldingTheSharedHeaderKeepsItsPositionInTheScrollColumn() = assertHeaderAfterFolding(shared = true)

    @Test
    fun recreatingTheDirectFormAtCompactWidthFromTheCoverStartsAtTheTitle() {
        val restoration = StateRestorationTester(compose)
        var launchWidth = 720.dp
        val initial = populated()
        restoration.setContent {
            FormWindow(
                width = remember { launchWidth },
                height = 400.dp,
            ) { Registration(initial = initial) }
        }
        val common = compose.onNodeWithTag("registrationCommonPane")
        common.alignAtTop(compose.onNodeWithTag("coverArea"), 24.dp)

        launchWidth = 360.dp
        restoration.emulateSavedInstanceStateRestore()

        assertEquals(0f, compose.onNodeWithTag("registrationForm").scrollOffset(), 1f)
        compose.onNodeWithTag("registrationTitle").assertIsDisplayed()
    }

    private fun assertHeaderAfterFolding(shared: Boolean) {
        var width by mutableStateOf(720.dp)
        val initial = populated()
        compose.setContent {
            FormWindow(
                width = width,
                height = 400.dp,
            ) {
                Registration(
                    initial = initial,
                    shared = shared,
                )
            }
        }
        val common = compose.onNodeWithTag("registrationCommonPane")
        val header = compose.onNodeWithTag("toggleCommonInfo")
        val title = compose.onNodeWithTag("registrationTitle")
        val inset = 12.dp
        common.alignAtTop(header, inset)
        title.assertIsDisplayed()

        compose.runOnIdle { width = 360.dp }

        val form = compose.onNodeWithTag("registrationForm")
        if (shared) {
            val restoredInset = form.getUnclippedBoundsInRoot().top - header.getUnclippedBoundsInRoot().top
            assertEquals(inset.value, restoredInset.value, 1f)
        } else {
            assertEquals(0f, form.scrollOffset(), 1f)
        }
        title.assertIsDisplayed()
    }

    @Test
    fun foldingTheDirectFormKeepsTheLookupResultBelowThePinnedHeader() {
        var width by mutableStateOf(720.dp)
        val initial = populated().copy(metadata = RegistrationMetadataState.Succeeded(itemId = 1))
        compose.setContent {
            FormWindow(
                width = width,
                height = 400.dp,
            ) { Registration(initial = initial) }
        }
        val common = compose.onNodeWithTag("registrationCommonPane")
        val notice = compose.onNodeWithTag("metadataResult")
        common.alignAtTop(notice, 4.dp)

        compose.runOnIdle { width = 360.dp }
        assertTrue(notice.intersectsTopOf(compose.onNodeWithTag("registrationForm")))
    }

    private fun assertRightPaneAfterRoundTrip(shared: Boolean) {
        var width by mutableStateOf(720.dp)
        val initial = fivePlatforms()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            FormWindow(
                width = width,
                height = 600.dp,
            ) {
                Registration(
                    initial = initial,
                    shared = shared,
                )
            }
        }
        val title = field("registrationTitle").performClick()
        hideKeyboard()
        title.assertIsFocused()
        val form = compose.onNodeWithTag("registrationForm")

        form.scrollToPlatform(3, 12.dp)
        compose.runOnIdle { width = 360.dp }
        title.assertIsFocused()
        assertNull(form.platformAtTop())
        compose.runOnIdle { width = 720.dp }
        assertEquals(3L, form.platformAtTop())

        compose.runOnIdle { width = 360.dp }
        if (!shared) expand()
        val before = form.scrollOffset()
        form.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 24f) }
        assertTrue(form.scrollOffset() > before)
        assertTrue(form.headerOffset(1) > 0.dp)
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { width = 720.dp }
        assertEquals(3L, form.platformAtTop())

        compose.runOnIdle { width = 360.dp }
        if (!shared) expand()
        form.scrollToPlatform(2, 12.dp)
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { width = 720.dp }
        assertEquals(2L, form.platformAtTop())
    }

    @Test
    fun addingAPlatformOpensTheWidePaneAtTheCurrentViewport() {
        var width by mutableStateOf(360.dp)
        val initial = fivePlatforms()
        compose.setContent { FormWindow(width = width) { Registration(initial = initial) } }
        expand()
        val form = compose.onNodeWithTag("registrationForm")
        form.scrollToPlatform(2, 12.dp)
        compose.onNodeWithTag("addPlatform").performClick()
        compose.onNodeWithTag("togglePlatform-6").assertIsDisplayed()
        val visiblePlatform = requireNotNull(form.platformAtTop())
        assertTrue(visiblePlatform > 2)
        compose.runOnIdle { width = 720.dp }
        assertEquals(visiblePlatform, form.platformAtTop())
    }

    @Test
    fun foldingWhileEditingTheFirstPlatformKeepsItsHeadingAndLinkVisible() {
        var width by mutableStateOf(720.dp)
        compose.setContent {
            FormWindow(
                width = width,
                height = 600.dp,
            ) {
                Registration(
                    initial = populated(),
                    shared = true,
                )
            }
        }
        val form = compose.onNodeWithTag("registrationForm")
        val link = compose.onNodeWithTag("link-1")
        link.performSemanticsAction(SemanticsActions.RequestFocus)
        hideKeyboard()
        val scrolled = form.scrollOffset()
        form.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -scrolled) }
        assertEquals(0f, form.scrollOffset(), 1f)
        link.assertIsFocused().assertIsDisplayed()

        compose.runOnIdle { width = 360.dp }
        compose.onNodeWithTag("togglePlatform-1").assertIsDisplayed()
        link.assertIsFocused().assertIsDisplayed()
    }

    @Test
    fun directRoundTripKeepsTheVisiblePlatformAndEditingCursor() = assertRoundTripWhileEditing(shared = false)

    @Test
    fun sharedRoundTripKeepsTheVisiblePlatformAndEditingCursor() = assertRoundTripWhileEditing(shared = true)

    private fun assertRoundTripWhileEditing(shared: Boolean) {
        var width by mutableStateOf(720.dp)
        val initial = fivePlatforms()
        compose.setContent {
            FormWindow(width = width) {
                Registration(
                    initial = initial,
                    shared = shared,
                )
            }
        }
        val form = compose.onNodeWithTag("registrationForm")
        val link = compose.onNodeWithTag("link-3")
        form.scrollToPlatform(3)
        link.performSemanticsAction(SemanticsActions.RequestFocus)
        link.performSemanticsAction(SemanticsActions.SetSelection) { it(3, 3, false) }
        hideKeyboard()
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == false
        }
        form.scrollToPlatform(2, 12.dp)
        val heading = compose.onNodeWithTag("togglePlatform-2")
        heading.assertIsDisplayed()
        link.assertIsFocused()

        compose.runOnIdle { width = 360.dp }
        val foldedAtHeading = heading.intersectsTopOf(form)
        link.assertIsFocused()
        compose.runOnIdle { width = 720.dp }
        val unfoldedAtHeading = heading.intersectsTopOf(form)
        link.assertIsFocused().assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(3)))
        link.performTextInput("x")
        link.assertTextContains("httxps://", substring = true).assertIsDisplayed()
        assertTrue(
            "Expected platform 2 at the top: folded=$foldedAtHeading, unfolded=$unfoldedAtHeading",
            foldedAtHeading && unfoldedAtHeading,
        )
    }

    @Test
    fun resettingAScrolledDraftShowsTheTopOfTheForm() {
        compose.setContent { FormWindow(width = 360.dp) { Registration() } }
        resetFromSecondPlatform()
        assertEquals(0f, compose.onNodeWithTag("registrationForm").scrollOffset(), 1f)
    }

    @Test
    fun aReusedPlatformIdDoesNotRestoreThePreviousDraftPosition() {
        var width by mutableStateOf(360.dp)
        compose.setContent { FormWindow(width = width) { Registration() } }
        val form = compose.onNodeWithTag("registrationForm")
        resetFromSecondPlatform()
        compose.onNodeWithTag("addPlatform").performClick()
        assertEquals(3L, current().items.last().id)
        val title = compose.onNodeWithTag("registrationTitle")
        title.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused().assertIsDisplayed()
        assertNull(form.platformAtTop())
        compose.runOnIdle { width = 720.dp }
        assertEquals(0f, form.scrollOffset(), 1f)
    }

    private fun resetFromSecondPlatform() {
        val add = compose.onNodeWithTag("addPlatform")
        repeat(2) { add.performClick() }
        compose.onNodeWithTag("registrationForm").scrollToPlatform(3, 12.dp)
        compose.onNodeWithContentDescription("작품 초기화").performClick()
        assertEquals(listOf(1L), current().items.map { it.id })
    }

    @Test
    fun widePanesKeepTheirVisibleContentAndCommonFieldsCanMoveToOneColumn() {
        var width by mutableStateOf(760.dp)
        compose.setContent {
            DeviceConfigurationOverride(
                override = DeviceConfigurationOverride.ForcedSize(DpSize(760.dp, 360.dp)) then DeviceConfigurationOverride.FontScale(1.5f),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.width(width)) {
                        Registration(
                            initial = populated(),
                            shared = true,
                        )
                    }
                }
            }
        }
        val title = compose.onNodeWithTag("registrationTitle")
        val common = compose.onNodeWithTag("registrationCommonPane")
        val distance = title.getUnclippedBoundsInRoot().top - common.getUnclippedBoundsInRoot().top + 8.dp
        val pixels = with(common.fetchSemanticsNode().layoutInfo.density) { distance.toPx() }
        common.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, pixels) }
        assertTrue(title.intersectsTopOf(common))
        val form = compose.onNodeWithTag("registrationForm")
        val platform = compose.onNodeWithTag("togglePlatform-1")
        form.scrollToPlatform(1, 12.dp)
        compose.runOnIdle { width = 720.dp }
        assertTrue(title.intersectsTopOf(common))
        assertTrue(platform.intersectsTopOf(form))
        val rightScroll = form.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        form.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -rightScroll) }
        compose.runOnIdle { width = 360.dp }
        assertTrue(title.intersectsTopOf(form))
    }

    private fun assertPlatformScrollAcrossWidths(shared: Boolean) {
        var width by mutableStateOf(360.dp)
        val initial = fivePlatforms()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            FormWindow(width = width) {
                Registration(
                    initial = initial,
                    shared = shared,
                )
            }
        }
        if (!shared) expand()
        val form = compose.onNodeWithTag("registrationForm")

        form.scrollToPlatform(3)
        form.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 48f) }
        assertEquals(3L, form.platformAtTop())
        compose.runOnIdle { width = 720.dp }
        compose.onNodeWithTag("registrationCommonPane").assertIsDisplayed()
        assertEquals(3L, form.platformAtTop())
        form.scrollToPlatform(4, 12.dp)
        compose.runOnIdle { width = 360.dp }
        compose.onNodeWithTag("registrationCommonPane").assertDoesNotExist()
        assertEquals(4L, form.platformAtTop())
        compose.onNodeWithTag("togglePlatform-4").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        assertEquals(4L, form.platformAtTop())
        compose.onNodeWithTag("togglePlatform-4").assertIsDisplayed()

        val scrolled = form.scrollOffset()
        form.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -scrolled) }
        assertEquals(0f, form.scrollOffset(), 1f)
        compose.runOnIdle { width = 720.dp }
        assertEquals(4L, form.platformAtTop())
    }

    @Composable
    private fun FormWindow(
        width: Dp,
        height: Dp = 760.dp,
        content: @Composable () -> Unit,
    ) {
        DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(720.dp, height))) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.width(width)) { content() }
            }
        }
    }

    private fun fivePlatforms(): RegistrationUiState {
        val initial = populated()
        return initial.copy(items = (1L..5L).map { initial.items.first().copy(id = it, ranges = emptyList()) }, nextId = 6)
    }

    private fun SemanticsNodeInteraction.scrollOffset() = fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun SemanticsNodeInteraction.platformAtTop(): Long? = current().items.lastOrNull { headerOffset(it.id) <= 0.dp }?.id

    private fun SemanticsNodeInteraction.intersectsTopOf(viewport: SemanticsNodeInteraction): Boolean {
        val bounds = getUnclippedBoundsInRoot()
        val top = viewport.getUnclippedBoundsInRoot().top
        return bounds.top <= top && top < bounds.bottom
    }

    private fun SemanticsNodeInteraction.headerOffset(id: Long) =
        compose.onNodeWithTag("togglePlatform-$id").getUnclippedBoundsInRoot().top - getUnclippedBoundsInRoot().top

    private fun SemanticsNodeInteraction.scrollToPlatform(
        id: Long,
        inset: Dp = 0.dp,
    ) = alignAtTop(compose.onNodeWithTag("togglePlatform-$id"), inset)

    private fun SemanticsNodeInteraction.alignAtTop(
        item: SemanticsNodeInteraction,
        inset: Dp,
    ) {
        fun offset() = item.getUnclippedBoundsInRoot().top - getUnclippedBoundsInRoot().top
        val pixels = with(fetchSemanticsNode().layoutInfo.density) { (offset() + inset).toPx() }
        performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, pixels) }
        assertEquals(-inset.value, offset().value, 1f)
    }

    private fun current() = compose.runOnIdle { observedState }

    private fun expand() {
        val sheet = compose.onNodeWithTag("registrationSheet")
        if (sheet.fetchSemanticsNode().config[SemanticsProperties.StateDescription] != "펼쳐짐") {
            compose
                .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))
                .performSemanticsAction(SemanticsActions.Expand)
        }
        sheet.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "펼쳐짐"))
    }

    private fun field(tag: String) = compose.onNodeWithTag(tag).performScrollTo()

    private fun dialogText(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun click(tag: String) =
        compose
            .onNodeWithTag(tag)
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)

    private fun choosePlatform(
        itemId: Long,
        platform: Platform,
    ) {
        click("platform-$itemId")
        compose.onNodeWithTag("platform-$itemId-${platform.name}").performClick()
    }

    private fun hideKeyboard() {
        compose.runOnIdle {
            compose.activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(
                compose.activity.window.decorView.windowToken,
                0,
            )
        }
        compose.waitForIdle()
    }

    private fun populated() =
        RegistrationUiState(
            title = "마남 이치",
            author = "직접 확인한 작가 표기",
            kind = RegistrationKind.COMIC,
            titleEdited = true,
            items =
                listOf(
                    RegistrationItem(
                        id = 1,
                        platform = Platform.RIDI,
                        rawLink = "https://link.ridi.com/m2btumd",
                        unit = RegistrationUnit.VOLUME,
                        ranges = listOf(RegistrationRange(id = 2, start = "1", end = "3")),
                    ),
                ),
        )

    @Composable
    private fun Registration(
        initial: RegistrationUiState = RegistrationUiState(),
        dark: Boolean = false,
        shared: Boolean = false,
        coverReadyForSave: Boolean = true,
        saving: Boolean = false,
    ) {
        var state by remember { mutableStateOf(initial) }
        val renderedState = state
        SideEffect { observedState = renderedState }
        SekariTheme(darkTheme = dark) {
            RegistrationScreen(
                state = renderedState,
                coverFile = null,
                coverLoading = false,
                snackbar = remember { SnackbarHostState() },
                onPickCover = { pickedCovers++ },
                onCloseSharedDraft = if (shared) ({}) else null,
                coverReadyForSave = coverReadyForSave,
                saving = saving,
                onFieldEdit = { edit ->
                    fieldEdits += edit
                    edit.actionIfCurrent(state.textValue(edit.key))?.let { action ->
                        actions += action
                        state = reduceRegistration(state, action)
                    }
                    state.textValue(edit.key)
                },
                onAction = { action, input ->
                    if (input != null) wholeFormActions += action
                    val edits = input?.editsFor(state).orEmpty()
                    actions += edits
                    actions += action
                    state = reduceRegistration(edits.fold(state, ::reduceRegistration), action)
                    if (action == RegistrationAction.Register) registrations += state
                    if (input != null || action == RegistrationAction.Reset) state.textValues() else null
                },
            )
        }
    }
}
