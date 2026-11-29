package io.github.sekari.feature.library.registration

import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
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
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.model.Platform
import io.github.sekari.ui.theme.SekariTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RegistrationScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var observedState = RegistrationUiState()
    private var pickedCovers = 0
    private var registrations = 0
    private val actions = mutableListOf<RegistrationAction>()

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
        assertEquals(1, registrations)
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
    fun restoredDraftKeepsStableRowsRangesAndIntentionallyClearedTitle() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Registration(initial = populated()) }
        expand()
        field("registrationTitle").performTextReplacement("")
        assertEquals("", current().title)
        val originalItem = current().items.single()
        val originalRange = originalItem.ranges.single()
        click("addRange-${originalItem.id}")
        val added =
            current()
                .items
                .single()
                .ranges
                .single { it.id != originalRange.id }
        field("range-start-${added.id}").performTextInput("9")
        field("range-end-${added.id}").performTextInput("10")
        compose.onNodeWithTag("addPlatform").assertIsDisplayed().performClick()
        val second = current().items.single { it.id != originalItem.id }
        choosePlatform(second.id, Platform.KAKAO_PAGE)
        field("link-${second.id}").performTextInput("https://page.kakao.com/content/52742170/")
        val before = current()
        hideKeyboard()

        restoration.emulateSavedInstanceStateRestore()

        val after = current()
        assertEquals(before.title, after.title)
        assertEquals(before.author, after.author)
        assertEquals(before.items, after.items)
        assertEquals(
            originalRange,
            after.items
                .single { it.id == originalItem.id }
                .ranges
                .first(),
        )
        assertTrue(after.titleEdited)
        compose.onNodeWithText(checkNotNull(after.validation.titleError)).performScrollTo().assertIsDisplayed()
        field("link-${second.id}").assertTextContains("https://page.kakao.com/content/52742170/")
        field("range-end-${added.id}").assertTextContains("10")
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
        var state by rememberSaveable(
            stateSaver =
                Saver<RegistrationUiState, ArrayList<String>>(
                    save = { it.toSavedValues() },
                    restore = { registrationStateFromSavedValues(it) },
                ),
        ) { mutableStateOf(initial) }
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
                onRegister = { registrations++ },
                onAction = {
                    actions += it
                    state = reduceRegistration(state, it)
                },
            )
        }
    }
}
