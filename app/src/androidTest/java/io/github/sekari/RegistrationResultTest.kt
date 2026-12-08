package io.github.sekari

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.provider.MediaStore
import android.provider.Settings
import android.view.Surface
import android.view.inspector.WindowInspector
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.intent.IntentStubberRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.domain.model.HoldingGrouping
import io.github.sekari.settings.HoldingGroupingSettingsRepository
import io.github.sekari.settings.ThemeMode
import io.github.sekari.settings.ThemeSettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class RegistrationResultTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val title = "등록 검증 ${UUID.randomUUID()}"
    private val editedTitle = "수정 검증 ${UUID.randomUUID()}"
    private val volumeUrl = "https://ridibooks.com/books/1019109406"
    private val episodeUrl = "https://series.naver.com/comic/detail.series?productNo=1234"
    private val kakaoUrl = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170"
    private val blankShareReason = "공유한 내용이 비어 있어요. 링크나 공유 문구를 확인해 주세요."
    private val longShareReason = "링크 또는 공유 내용은 ${MAX_SHARE_LENGTH}자 이내로 입력해 주세요."
    private val testCoverFiles = mutableListOf<File>()
    private val databaseFile get() = context.getDatabasePath("sekari.db")
    private val groupingSettings = HoldingGroupingSettingsRepository(context)
    private var restoreGrouping: (suspend () -> Unit)? = null

    private fun detailText(text: String): SemanticsNodeInteraction {
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            compose.onAllNodesWithTag("detailList").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("detailList").performScrollToNode(hasText(text))
        return compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("detailList")))
    }

    private fun assertDetailHeader(matcher: SemanticsMatcher) {
        val target = matcher and hasAnyAncestor(hasTestTag("detailContent"))
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(target).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(target).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun directTitleCanKeepTypingAtTheSameCursorAfterActivityRecreation() {
        compose.onNodeWithTag("addBook").performClick()
        val field = compose.onNodeWithTag("registrationTitle")
        compose.activityRule.scenario.recreate()
        field.assertIsNotFocused()
        field.performScrollTo().performClick()
        field.performTextReplacement("입력하던 제목")
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(5, 5, false) }
        field.assertIsFocused()

        compose.activityRule.scenario.recreate()

        field.assertIsFocused().performTextInput("새 ")
        field.assertTextContains("입력하던 새 제목")
    }

    @Test
    fun recreatedTitleKeepsTheKeyboardHiddenUntilTappedAndRemembersReopeningIt() {
        compose.onNodeWithTag("addBook").performClick()
        val field = compose.onNodeWithTag("registrationTitle")
        field.performScrollTo().performClick()
        field.performTextReplacement("입력하던 제목")
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(5, 5, false) }
        waitForKeyboard(visible = true)
        pressBack()
        waitForKeyboard(visible = false)
        field.assertIsFocused()

        compose.activityRule.scenario.recreate()
        field.assertIsFocused()
        // A new window can initially report a hidden IME while a show request is still in flight.
        val restored = TimeSource.Monotonic.markNow()
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            assertEquals(false, keyboardVisible())
            restored.elapsedNow() >= 1.seconds
        }
        field.performTextInput("새 ")
        field.assertTextContains("입력하던 새 제목")
        val register = compose.onNodeWithTag("registerBook")
        val hiddenButtonBottom = register.fetchSemanticsNode().boundsInWindow.bottom
        field.performScrollTo().performClick()
        // The IME visibility flag can change before the form has moved above the keyboard.
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            val insets = ViewCompat.getRootWindowInsets(compose.activity.window.decorView) ?: return@waitUntil false
            val ime = WindowInsetsCompat.Type.ime()
            val imeHeight = insets.getInsets(ime).bottom - insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            val buttonTravel = hiddenButtonBottom - register.fetchSemanticsNode().boundsInWindow.bottom
            insets.isVisible(ime) && abs(buttonTravel - imeHeight.coerceAtLeast(0)) <= 1f
        }
        compose.activityRule.scenario.recreate()
        field.assertIsFocused()
        waitForKeyboard(visible = true)
    }

    private fun keyboardVisible(): Boolean? =
        ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())

    private fun waitForKeyboard(visible: Boolean) {
        compose.waitUntil(5.seconds.inWholeMilliseconds) { keyboardVisible() == visible }
    }

    private fun sendSharedText(text: String) {
        compose.activityRule.scenario.onActivity { activity ->
            activity.startActivity(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage(activity.packageName)
                    putExtra(Intent.EXTRA_TEXT, text)
                },
            )
        }
    }

    private fun sendSharedTextAndAwaitDelivery(text: String) {
        val activity = compose.activity
        sendSharedText(text)
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            compose.runOnUiThread {
                val received = activity.intent
                received.action == Intent.ACTION_SEND && received.getStringExtra(Intent.EXTRA_TEXT) == text
            }
        }
    }

    private fun restoreLauncherIntent() {
        // ActivityScenario tracks the launcher intent when closing its activity.
        val launcher = Intent.makeMainActivity(ComponentName(context, MainActivity::class.java))
        context.startActivity(launcher.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    @Test
    fun blankShareOnWorkDetailShowsItsReasonAndKeepsTheSelectedTab() {
        registerWork()
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        val episodeTab = detailText("연재")
        episodeTab.performClick().assertIsSelected()
        try {
            sendSharedTextAndAwaitDelivery(" \t\n")

            assertDetailHeader(hasTestTag("detailHeaderTitle") and hasText(title))
            episodeTab.assertIsSelected()
            compose.onNodeWithTag("cancelSharedDraft").assertDoesNotExist()
            assertSnackbar(blankShareReason)
        } finally {
            restoreLauncherIntent()
        }
    }

    @Test
    fun consecutiveRejectedSharesShowInOrderOnTheSameWorkDetail() {
        registerWork(includeEpisode = false)
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        assertDetailHeader(hasText(title))
        try {
            sendSharedTextAndAwaitDelivery(" ")
            assertSnackbar(blankShareReason)
            sendSharedTextAndAwaitDelivery("x".repeat(MAX_SHARE_LENGTH + 1))
            compose.onNodeWithText(blankShareReason).assertIsDisplayed()
            compose.onNodeWithText(longShareReason).assertDoesNotExist()

            val first = compose.onAllNodesWithText(blankShareReason)
            val second = compose.onAllNodesWithText(longShareReason)
            compose.waitUntil(10.seconds.inWholeMilliseconds) {
                compose.mainClock.advanceTimeBy(1.seconds.inWholeMilliseconds)
                first.fetchSemanticsNodes().isEmpty() && second.fetchSemanticsNodes().size == 1
            }
            compose.onNodeWithText(longShareReason).assertIsDisplayed()
            compose.waitUntil(10.seconds.inWholeMilliseconds) {
                compose.mainClock.advanceTimeBy(1.seconds.inWholeMilliseconds)
                first.assertCountEquals(0)
                second.fetchSemanticsNodes().isEmpty()
            }
            assertDetailHeader(hasText(title))
        } finally {
            restoreLauncherIntent()
        }
    }

    @Test
    fun rotationRestoresOnlyTheUnseenDetailShareAndKeepsTheEpisodeTab() {
        registerWork()
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        detailText("연재").performClick().assertIsSelected()
        try {
            sendSharedTextAndAwaitDelivery(" \t\n")
            assertSnackbar(blankShareReason)
            sendSharedTextAndAwaitDelivery("x".repeat(MAX_SHARE_LENGTH + 1))
            restoreLauncherIntent()
            compose.onNodeWithText(blankShareReason).assertIsDisplayed()
            compose.onNodeWithText(longShareReason).assertDoesNotExist()

            val originalActivity = compose.activity
            withScreenRotated {
                compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.runOnUiThread { originalActivity.isDestroyed } }
                compose.waitUntil(5.seconds.inWholeMilliseconds) {
                    compose.onAllNodesWithText(blankShareReason).assertCountEquals(0)
                    compose.onAllNodesWithText(longShareReason).fetchSemanticsNodes().size == 1
                }
                compose.onNodeWithText(longShareReason).assertIsDisplayed()
                detailText("연재").assertIsSelected()
                assertDetailHeader(hasText(title))
            }
            detailText("연재").assertIsSelected()
            compose.onAllNodes(hasText(blankShareReason) or hasText(longShareReason)).assertCountEquals(0)
        } finally {
            restoreLauncherIntent()
        }
    }

    @Test
    fun systemBackPassesUnreadShareToDetailAndClearsThatWorksNoticesOnExit() {
        registerWork()
        val card = compose.onNodeWithContentDescription(title, substring = true)
        card.performClick()
        detailText("연재").performClick()
        compose.onNodeWithContentDescription("화 추가").performClick()
        compose.onNodeWithText("보유 범위 추가").assertIsDisplayed()
        try {
            sendSharedTextAndAwaitDelivery(" ")
            val editorNotice = hasText(blankShareReason) and hasAnyAncestor(isDialog())
            compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(editorNotice).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(editorNotice).assertIsDisplayed()
            sendSharedTextAndAwaitDelivery("x".repeat(MAX_SHARE_LENGTH + 1))
            compose.onNodeWithText(longShareReason).assertDoesNotExist()

            pressBack()
            compose.onNode(isDialog()).assertDoesNotExist()
            assertSnackbar(longShareReason)
            compose.onNodeWithText(blankShareReason).assertDoesNotExist()
            detailText("연재").assertIsSelected()

            sendSharedTextAndAwaitDelivery("\t")
            compose.onNodeWithText(longShareReason).assertIsDisplayed()
            compose.onNodeWithText(blankShareReason).assertDoesNotExist()
            pressBack()
            compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithTag("detailContent").fetchSemanticsNodes().isEmpty() }
            card.assertIsDisplayed()
            compose.onNodeWithTag("tab-LIBRARY").assertIsSelected()
            val oldNotices = compose.onAllNodes(hasText(blankShareReason) or hasText(longShareReason))
            val returned = TimeSource.Monotonic.markNow()
            compose.waitUntil(10.seconds.inWholeMilliseconds) {
                oldNotices.assertCountEquals(0)
                returned.elapsedNow() >= 5.seconds
            }

            card.performClick()
            assertDetailHeader(hasText(title))
            oldNotices.assertCountEquals(0)
        } finally {
            restoreLauncherIntent()
        }
    }

    @Test
    fun aSharedTitleOffersStoredInfoAndTheSnackbarCanUseOnlyLinkInfo() {
        registerWork(includeEpisode = false)
        val originalId = workIdFor(title)
        val sharedUrl = "https://example.org/books/shared"
        try {
            sendSharedText("$title\n$sharedUrl")
            compose.waitUntil(timeoutMillis = 10.seconds.inWholeMilliseconds) {
                compose.onAllNodesWithText("링크 정보 사용").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("같은 제목의 작품 정보를 불러왔어요").assertIsDisplayed()
            compose.onNodeWithTag("kind-COMIC").performScrollTo().assertIsSelected()
            compose.onNodeWithText("링크 정보 사용").performClick()
            compose.onNodeWithTag("kind-UNKNOWN").performScrollTo().assertIsSelected()
            compose.onNodeWithTag("link-1").performScrollTo().assertTextContains(sharedUrl, substring = true)
            compose.onNodeWithTag("registerBook").assertIsNotEnabled()
            compose.onNodeWithTag("cancelSharedDraft").performClick()
            compose.waitUntil(timeoutMillis = 5.seconds.inWholeMilliseconds) {
                compose.onAllNodesWithTag("tab-LIBRARY").fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            restoreLauncherIntent()
        }
        assertEquals(originalId, workIdFor(title))
        compose.onAllNodesWithContentDescription(title, substring = true).assertCountEquals(1)
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        assertDetailHeader(hasText("총 3권 보유"))
        detailText("1~3권").assertIsDisplayed()
        detailText("리디").assertHasClickAction()
        assertEquals(listOf(1L..3L), savedVolumeRanges(originalId, volumeUrl).values.toList())
        assertEquals(listOf(volumeUrl), savedLinkUrls(originalId))
    }

    @Test
    fun aNewShareReplacesOnlyThePreviewAndBackKeepsTheSavedBookAndItsRange() {
        registerWork(includeEpisode = false)
        val originalId = workIdFor(title)
        val card = compose.onNodeWithContentDescription(title, substring = true)
        card.performClick()
        detailText("리디").assertHasClickAction()

        fun share(raw: String) {
            sendSharedText(raw)
            compose.waitUntil(5.seconds.inWholeMilliseconds) {
                compose.onAllNodes(hasTestTag("link-1") and hasText(raw)).fetchSemanticsNodes().isNotEmpty()
            }
        }

        // Unsupported hosts exercise manual entry without contacting a real platform.
        val first = "https://example.org/books/first"
        val second = "https://example.org/books/second"
        try {
            share(first)
            compose.onNodeWithTag("link-1").performScrollTo().assertTextContains(first)
            compose.onNodeWithTag("registrationAuthor").performScrollTo().performTextReplacement("이전 공유의 작가")
            share(second)
            compose.onNodeWithTag("link-1").performScrollTo().assertTextContains(second)
            compose.onAllNodesWithText("이전 공유의 작가").assertCountEquals(0)
            compose.onNodeWithTag("cancelSharedDraft").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("tab-LIBRARY").fetchSemanticsNodes().isNotEmpty() }
        } finally {
            restoreLauncherIntent()
        }
        card.assertIsDisplayed().performClick()
        assertDetailHeader(hasText("총 3권 보유"))
        detailText("1~3권").assertIsDisplayed()
        detailText("리디").assertHasClickAction()
        assertEquals(listOf(volumeUrl), savedLinkUrls(originalId))
    }

    @Test
    fun aWorkWithBothEditionTypesOpensFromOneCardAndReturnsToTheShelf() {
        registerWork()
        val cards = compose.onAllNodesWithContentDescription(title, substring = true)
        cards.assertCountEquals(1)
        val card = compose.onNodeWithContentDescription(title, substring = true)
        val entering = detailHeaderMotion { card.performClick() }
        assertTrue("상세가 오른쪽에서 들어와야 합니다. Δx=$entering", entering < 0f)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("리디").assertIsDisplayed()
        detailText("1~3권").assertIsDisplayed()
        detailText("리디").assertHasClickAction()
        compose.onNodeWithText("네이버 시리즈").assertDoesNotExist()
        compose.onNodeWithText("1~12화").assertDoesNotExist()

        detailText("연재").performClick()
        assertDetailHeader(hasText("총 12화 보유"))
        detailText("네이버 시리즈").assertIsDisplayed()
        detailText("1~12화").assertIsDisplayed()
        detailText("네이버 시리즈").assertHasClickAction()
        compose.onNodeWithText("리디").assertDoesNotExist()
        compose.onNodeWithText("1~3권").assertDoesNotExist()
        detailText("단행본").performClick()
        detailText("리디").assertHasClickAction()

        val exiting = detailHeaderMotion { compose.onNodeWithContentDescription("뒤로 가기").performClick() }
        assertTrue("상세가 오른쪽으로 빠져야 합니다. Δx=$exiting", exiting > 0f)
        card.assertIsDisplayed().performClick()
        compose.onNodeWithTag("detailContent").assertIsDisplayed()
        pressBack()
        card.assertIsDisplayed()
        compose.onNodeWithTag("detailContent").assertDoesNotExist()
    }

    @Test
    fun editingWorkInfoRefreshesDetailAndShelfForTheSameWork() {
        registerWork()
        val originalId = workIdFor(title)
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("작품 정보 수정").performClick()
        compose.onNodeWithTag("editWorkTitle").assertTextContains(title).performTextReplacement(editedTitle)
        val author = "수정한 작가"
        compose.onNodeWithTag("editWorkAuthor").performTextReplacement(author)
        compose.onNodeWithTag("editWorkKind-LIGHT_NOVEL").performScrollTo().performClick()
        compose
            .onNodeWithText("저장")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        val updatedHeader = hasTestTag("detailHeaderTitle") and hasText(editedTitle)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("editWorkTitle").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodes(updatedHeader).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(updatedHeader).assertIsDisplayed()
        assertDetailHeader(hasText(author))
        assertDetailHeader(hasText("라이트노벨 · 단행본") or hasText("라이트노벨"))
        detailText("단행본").assertIsSelected()
        detailText("1~3권").assertIsDisplayed()
        detailText("리디").assertHasClickAction()
        assertEquals(originalId, workIdFor(editedTitle))

        pressBack()
        val cardDescription = "$editedTitle, 라이트노벨"
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(cardDescription).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithContentDescription(cardDescription).assertCountEquals(1)
        compose.onNodeWithContentDescription(title, substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription(cardDescription).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(updatedHeader).fetchSemanticsNodes().isNotEmpty() }
        assertDetailHeader(hasText(author))
        detailText("연재").performClick()
        detailText("1~12화").assertIsDisplayed()
        detailText("네이버 시리즈").assertHasClickAction()
    }

    private fun workIdFor(workTitle: String): Long =
        SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT id FROM works WHERE title = ?", arrayOf(workTitle)).use { rows ->
                check(rows.count == 1 && rows.moveToFirst())
                rows.getLong(0)
            }
        }

    @Test
    fun correctingTheVolumeLinkKeepsHoldingsAndOpensTheNewUrl() {
        registerWork()
        val workId = workIdFor(title)
        val ranges = savedVolumeRanges(workId)
        assertEquals(listOf(1L..3L), ranges.values.toList())
        val card = compose.onNodeWithContentDescription(title, substring = true)
        card.performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("리디").assertHasClickAction()
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("플랫폼 링크 수정").performClick()
        val input = compose.onNodeWithTag("editPlatformLinkInput")
        val save = compose.onNodeWithText("저장")
        input.assertTextContains(volumeUrl).performTextReplacement(episodeUrl)
        save.assertIsEnabled().performClick()
        val mismatch = "선택한 플랫폼과 링크가 달라요."
        compose.waitUntil(5_000) { compose.onAllNodesWithText(mismatch).fetchSemanticsNodes().isNotEmpty() }
        input.assertTextContains(episodeUrl)
        assertEquals(ranges, savedVolumeRanges(workId))

        val replacement = "https://link.ridi.com/updated?utm_source=share&tag=a%2Fb"
        input.performTextReplacement("공유된 다른 제목\n$replacement")
        save.assertIsEnabled().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("editPlatformLinkInput").fetchSemanticsNodes().isEmpty()
        }
        detailText("1~3권").assertHasClickAction()
        compose.onNodeWithText(replacement).assertDoesNotExist()
        assertEquals(ranges, savedVolumeRanges(workId, replacement))

        pressBack()
        card.assertIsDisplayed().performClick()
        val originalTitle = hasTestTag("detailHeaderTitle") and hasText(title)
        compose.waitUntil(5_000) { compose.onAllNodes(originalTitle).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(originalTitle).assertIsDisplayed()
        assertDetailHeader(hasText("만화 · 단행본") or hasText("만화"))
        detailText("단행본").assertIsSelected()
        assertDetailHeader(hasText("총 3권 보유"))
        detailText("1~3권").assertIsDisplayed()
        assertOpensUrl(detailText("1~3권"), replacement)
        detailText("연재").performClick()
        assertDetailHeader(hasText("총 12화 보유"))
        detailText("1~12화").assertIsDisplayed()
        detailText("네이버 시리즈").assertHasClickAction()
    }

    @Test
    fun openingAnIndividualVolumeReplacesTheRangeAndARepeatUpdatesItsTime() {
        registerWork(includeEpisode = false)
        val workId = workIdFor(title)
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        val ridiAppUrl = "ridi://ContentsHome/1019109406/share"
        assertOpensUrl(detailText("1~3권"), ridiAppUrl)
        awaitRidiVisit(workId, "1~3권")
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("묶음 정렬").performClick()
        compose.onNodeWithText("권·화 개별 보기").performClick()
        assertOpensUrl(detailText("3권"), ridiAppUrl)
        val firstOpen = awaitRidiVisit(workId, "3권")
        assertOpensUrl(detailText("3권"), ridiAppUrl)
        awaitRidiVisit(workId, "3권", after = firstOpen)
    }

    @Test
    fun historyTabReopensTheLatestRangeAndKeepsOneRowForTheWork() {
        registerWork(includeEpisode = false)
        val workId = workIdFor(title)
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        val appUrl = "ridi://ContentsHome/1019109406/share"
        assertOpensUrl(detailText("1~3권"), appUrl)
        val firstOpen = awaitRidiVisit(workId, "1~3권")
        pressBack()
        compose.onNodeWithTag("tab-HISTORY").performClick()

        val row = hasText(title) and hasText("리디 · 1~3권")
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(row).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("오늘").assertIsDisplayed()
        assertOpensUrl(compose.onNode(row), appUrl)
        awaitRidiVisit(workId, "1~3권", after = firstOpen)
        compose.onAllNodesWithText(title).assertCountEquals(1)

        compose.onNodeWithTag("tab-MORE").performClick()
        compose.onNodeWithTag("historyList").assertDoesNotExist()
        compose.onNodeWithTag("tab-HISTORY").performClick()
        compose.onNode(row).assertIsDisplayed()
        compose.onAllNodesWithText(title).assertCountEquals(1)
        compose.onNodeWithTag("historySkeleton").assertDoesNotExist()
    }

    @Test
    fun historySelectionRetainsConfirmationAcrossRotationAndBackRestoresHomeNavigation() {
        val workId = openSelectedHistoryDeletion()
        val openedAt = awaitRidiVisit(workId, "1~3권")
        withScreenRotated {
            compose.onNodeWithText("이 기록을 삭제할까요?").assertIsDisplayed()
            compose.onNodeWithText("취소").performClick()
            compose.onNodeWithText("1개 선택").assertIsDisplayed()
            pressBack()
            compose.onNodeWithTag("tab-HISTORY").assertIsSelected()
            compose.onNodeWithTag("history-$workId").assertIsDisplayed()
            assertEquals(openedAt, awaitRidiVisit(workId, "1~3권"))
        }
    }

    private fun withScreenRotated(verify: () -> Unit) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val orientation = context.resources.configuration.orientation
        val rotation = compose.activity.window.decorView.display.rotation
        val autoRotate = Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) != 0
        val rotated = if (rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_180) {
            UiAutomation.ROTATION_FREEZE_90
        } else {
            UiAutomation.ROTATION_FREEZE_0
        }
        try {
            assertTrue(automation.setRotation(rotated))
            compose.waitUntil(10.seconds.inWholeMilliseconds) { context.resources.configuration.orientation != orientation }
            verify()
        } finally {
            try {
                assertTrue(automation.setRotation(rotation))
                compose.waitUntil(10.seconds.inWholeMilliseconds) { context.resources.configuration.orientation == orientation }
            } finally {
                if (autoRotate) automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
            }
        }
    }

    @Test
    fun externalShareClearsHistorySelectionAndConfirmationBeforeTheNextVisit() {
        val workId = openSelectedHistoryDeletion()
        try {
            sendSharedText("https://example.org/books/incoming")
            compose.waitUntil(
                10.seconds.inWholeMilliseconds,
            ) { compose.onAllNodesWithTag("cancelSharedDraft").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("cancelSharedDraft").performClick()
            compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithTag("tab-LIBRARY").fetchSemanticsNodes().isNotEmpty() }
        } finally {
            restoreLauncherIntent()
        }

        compose.onNodeWithContentDescription(title, substring = true).performClick()
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("묶음 정렬").performClick()
        compose.onNodeWithText("권·화 개별 보기").performClick()
        assertOpensUrl(detailText("3권"), "ridi://ContentsHome/1019109406/share")
        awaitRidiVisit(workId, "3권")
        pressBack()
        compose.onNodeWithTag("tab-HISTORY").performClick()
        val latest = hasTestTag("history-$workId") and hasText("리디 · 3권")
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(latest).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("1개 선택").assertDoesNotExist()
        compose.onNodeWithTag("tab-HISTORY").assertIsSelected()
        compose.onNodeWithContentDescription("$title 기록 삭제").assertIsDisplayed()
    }

    private fun openSelectedHistoryDeletion(): Long {
        registerWork(includeEpisode = false)
        val workId = workIdFor(title)
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        assertOpensUrl(detailText("1~3권"), "ridi://ContentsHome/1019109406/share")
        awaitRidiVisit(workId, "1~3권")
        pressBack()
        compose.onNodeWithTag("tab-HISTORY").performClick()
        val row = compose.onNodeWithTag("history-$workId")
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithTag("history-$workId").fetchSemanticsNodes().isNotEmpty() }
        row.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("tab-HISTORY").assertDoesNotExist()
        compose.onNodeWithText("삭제").performClick()
        compose.onNodeWithText("이 기록을 삭제할까요?").assertIsDisplayed()
        return workId
    }

    @Test
    fun shelfDeletionPolicyKeepsTheMarkedVisitThenRemovesOnlyTheNextWorksHistory() {
        val settingRow = hasText("서재에서 작품을 삭제할 때")
        val selectedPolicy = isSelected() and (hasText("기록도 함께 삭제") or hasText("기록 남기기"))

        fun openHistorySetting() {
            compose.onNodeWithTag("tab-MORE").performClick()
            compose.onNodeWithText("설정").performClick()
            compose.onNode(selectedPolicy).assertDoesNotExist()
            compose.onNode(settingRow).performScrollTo().performClick()
        }

        fun selectPolicy(
            label: String,
            systemBack: Boolean = false,
        ) {
            val choice = hasText(label)
            compose.onNode(choice).performScrollTo().performClick()
            compose.waitUntil(
                5.seconds.inWholeMilliseconds,
            ) { compose.onAllNodes(choice and isSelected()).fetchSemanticsNodes().isNotEmpty() }
            if (systemBack) {
                compose.activityRule.scenario.recreate()
                compose.onNode(choice and isSelected()).assertIsDisplayed()
                pressBack()
            } else {
                compose.onNodeWithContentDescription("설정으로 돌아가기").performClick()
            }
            compose.onNode(settingRow and choice).assertIsDisplayed()
            compose.onNode(selectedPolicy).assertDoesNotExist()
            compose.onNodeWithContentDescription("더보기로 돌아가기").performClick()
        }

        val appUrl = "ridi://ContentsHome/1019109406/share"

        fun registerAndOpen(): Long {
            compose.onNodeWithTag("tab-LIBRARY").performClick()
            registerWork(includeEpisode = false)
            val id = workIdFor(title)
            compose.onNodeWithContentDescription(title, substring = true).performClick()
            assertOpensUrl(detailText("1~3권"), appUrl)
            awaitRidiVisit(id, "1~3권")
            return id
        }

        openHistorySetting()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(selectedPolicy).fetchSemanticsNodes().isNotEmpty() }
        val previous = compose
            .onNode(selectedPolicy)
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .single()
            .text
        selectPolicy("기록 남기기")
        val kept = registerAndOpen()
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("작품 삭제").performScrollTo().performClick()
        compose.onNodeWithText("열람 기록은 남고 ‘서재에서 삭제됨’으로 표시됩니다.").assertIsDisplayed()
        compose.onNode(hasText("작품 삭제") and hasAnyAncestor(isDialog())).performClick()
        assertSnackbar("작품 1개를 서재에서 삭제했어요.")
        compose.onNodeWithTag("tab-HISTORY").performClick()
        val retained = hasTestTag("history-$kept") and hasText("서재에서 삭제됨")
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(retained).fetchSemanticsNodes().isNotEmpty() }
        val openedAt = awaitRidiVisit(kept, "1~3권")
        assertOpensUrl(compose.onNode(retained).assertTextContains("리디 · 1~3권"), appUrl)
        awaitRidiVisit(kept, "1~3권", after = openedAt)

        openHistorySetting()
        selectPolicy("기록도 함께 삭제", systemBack = true)
        val removed = registerAndOpen()
        pressBack()
        compose.onNodeWithTag("tab-HISTORY").performClick()
        val active = hasTestTag("history-$removed")
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(active).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(active).assertTextContains("리디 · 1~3권")
        compose.onNode(active and hasText("서재에서 삭제됨")).assertDoesNotExist()
        compose.onNode(retained).assertIsDisplayed()
        compose.onNodeWithTag("tab-LIBRARY").performClick()
        compose.onNodeWithContentDescription(title, substring = true).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithText("삭제").performClick()
        compose.onNodeWithText("선택한 작품의 열람 기록도 함께 삭제됩니다.").assertIsDisplayed()
        compose.onNode(hasText("작품 삭제") and hasAnyAncestor(isDialog())).performClick()
        assertSnackbar("작품 1개를 서재에서 삭제했어요.")
        compose.onNodeWithTag("tab-HISTORY").performClick()
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            compose.onAllNodes(retained).fetchSemanticsNodes().isNotEmpty() && compose.onAllNodes(active).fetchSemanticsNodes().isEmpty()
        }
        compose.onNode(retained).assertIsDisplayed()
        openHistorySetting()
        compose.onNode(hasText("기록도 함께 삭제") and isSelected()).assertIsDisplayed()
        selectPolicy(previous)
    }

    private fun awaitRidiVisit(
        workId: Long,
        selection: String,
        after: Long = 0L,
    ): Long {
        var openedAt = 0L
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db
                    .rawQuery(
                        "SELECT platform, url, selectionLabel, openedAt FROM reading_history WHERE workId = ?",
                        arrayOf(workId.toString()),
                    ).use { rows ->
                        if (rows.count == 1 && rows.moveToFirst() && rows.getString(2) == selection) {
                            assertEquals("RIDI", rows.getString(0))
                            assertEquals(volumeUrl, rows.getString(1))
                            openedAt = rows.getLong(3)
                        }
                    }
            }
            openedAt > after
        }
        return openedAt
    }

    private fun assertOpensUrl(
        item: SemanticsNodeInteraction,
        expectedUrl: String,
    ) {
        val openedUrl = AtomicReference<String?>()
        IntentStubberRegistry.load { intent ->
            if (intent.action == Intent.ACTION_VIEW) {
                openedUrl.set(intent.dataString)
                Instrumentation.ActivityResult(Activity.RESULT_OK, null)
            } else {
                null
            }
        }
        try {
            item.performClick()
            compose.waitUntil(5_000) { openedUrl.get() != null }
            assertEquals(expectedUrl, openedUrl.get())
        } finally {
            IntentStubberRegistry.reset()
        }
    }

    @Test
    fun duplicateVolumeUrlKeepsBothLinksAndTheSelectedDraft() {
        registerWork(includeEpisode = false)
        val workId = workIdFor(title)
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("플랫폼 추가").performClick()
        val otherUrl = "https://ridibooks.com/books/1019109407"
        compose.onNodeWithTag("detailPlatformLink").performScrollTo().performTextReplacement(otherUrl)
        compose.onNodeWithTag("detailPlatformStart").performScrollTo().performTextReplacement("4")
        compose.onNodeWithTag("detailPlatformEnd").performScrollTo().performTextReplacement("6")
        compose.onNodeWithText("추가").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 6권 보유").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("플랫폼 링크 수정").performClick()
        val input = compose.onNodeWithTag("editPlatformLinkInput")
        input.assertDoesNotExist()
        val selected = compose.onNode(hasText(volumeUrl) and hasAnyAncestor(isDialog()))
        selected.performScrollTo().performClick()
        input.assertTextContains(volumeUrl).performTextReplacement(otherUrl)
        compose.onNodeWithText("저장").assertIsEnabled().performClick()

        val error = "같은 단위에 이미 등록된 링크예요."
        compose.waitUntil(5_000) { compose.onAllNodesWithText(error).fetchSemanticsNodes().isNotEmpty() }
        selected.assertIsSelected()
        input.assertTextContains(otherUrl)
        assertEquals(listOf(1L..3L), savedVolumeRanges(workId).values.toList())
        assertEquals(listOf(4L..6L), savedVolumeRanges(workId, otherUrl).values.toList())
    }

    @Test
    fun blankShareInsideWorkEditorKeepsTheCursorAndKeyboard() {
        registerWork(includeEpisode = false)
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("작품 정보 수정").performClick()
        val field = compose.onNodeWithTag("editWorkTitle")
        field.performScrollTo().performClick().performTextReplacement("작품 제목")
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(3, 3, false) }
        val window = compose.runOnUiThread { WindowInspector.getGlobalWindowViews().single { it.hasWindowFocus() } }

        fun keyboardVisible() =
            compose.runOnUiThread {
                window.hasWindowFocus() && ViewCompat.getRootWindowInsets(window)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { keyboardVisible() }

        withRejectedEditorShare(" \t\n", blankShareReason, "editWorkTitle") {
            field.assertIsFocused().assertTextContains("작품 제목")
            assertTrue(keyboardVisible())
            field.performTextInput("새 ")
            field.assertTextContains("작품 새 제목")
            compose.onNodeWithText("취소").performScrollTo().performClick()
            field.assertDoesNotExist()
            compose.onNodeWithText(blankShareReason).assertDoesNotExist()
            assertDetailHeader(hasText(title))
        }
    }

    @Test
    fun oversizedShareInsideRangeEditorKeepsTheErrorAndSavesTheCorrectedEpisodes() {
        registerWork()
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        detailText("연재").performClick()
        compose.onNodeWithContentDescription("화 추가").performClick()
        val start = compose.onNodeWithTag("detailRangeStart")
        val end = compose.onNodeWithTag("detailRangeEnd")
        start.performTextReplacement("13")
        end.performScrollTo().performClick().performTextReplacement("12")
        val rangeError = compose.onNodeWithText("끝 번호는 시작 번호보다 작을 수 없어요.")
        rangeError.assertExists()

        withRejectedEditorShare("x".repeat(MAX_SHARE_LENGTH + 1), longShareReason, "detailRangeEnd") {
            start.assertTextContains("13")
            end.assertIsFocused().assertTextContains("12")
            rangeError.assertExists()
            compose.onNodeWithText("추가").assertIsNotEnabled()
            end.performTextReplacement("15")
            compose.onNodeWithText("추가").assertIsEnabled().performClick()
            assertDetailHeader(hasText("총 15화 보유"))
            detailText("연재").assertIsSelected()
            compose.onNodeWithText(longShareReason).assertDoesNotExist()
        }
    }

    private fun withRejectedEditorShare(
        text: String,
        message: String,
        editorTag: String,
        verify: () -> Unit,
    ) {
        try {
            sendSharedText(text)
            val editorWindow = isRoot() and hasAnyDescendant(hasTestTag(editorTag))
            val notice = hasText(message) and hasAnyAncestor(editorWindow)
            compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(notice).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(notice).assertIsDisplayed()
            compose.onAllNodesWithText(message).assertCountEquals(1)
            compose.onNodeWithText("버리고 열기").assertDoesNotExist()
            verify()
        } finally {
            restoreLauncherIntent()
        }
    }

    @Test
    fun overlappingVolumeRangeKeepsInputAndRetryUpdatesOnlyTheRidiHolding() {
        registerWork()
        val card = compose.onNodeWithContentDescription(title, substring = true)
        card.performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("권 추가").assertIsDisplayed().performClick()
        val start = compose.onNodeWithTag("detailRangeStart")
        val end = compose.onNodeWithTag("detailRangeEnd")
        val submit = compose.onNodeWithText("추가")
        start.performTextReplacement("3")
        end.performTextReplacement("6")
        submit.performClick()

        val overlap = "같은 플랫폼의 기존 보유 범위와 겹쳐요."
        compose.waitUntil(5_000) { compose.onAllNodesWithText(overlap).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(overlap).assertIsDisplayed()
        start.assertTextContains("3")
        end.assertTextContains("6")
        start.performTextReplacement("4")
        submit.assertIsEnabled().performClick()

        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 6권 보유").fetchSemanticsNodes().isNotEmpty() }
        start.assertDoesNotExist()
        detailText("4~6권").assertIsDisplayed()
        detailText("방금 추가한 범위예요").assertIsDisplayed()
        detailText("1~3권").assertIsDisplayed()
        detailText("연재").performClick()
        assertDetailHeader(hasText("총 12화 보유"))
        detailText("1~12화").assertIsDisplayed()
        detailText("네이버 시리즈").assertHasClickAction()
        compose.onNodeWithText("리디").assertDoesNotExist()

        pressBack()
        card.assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 6권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("1~6권").assertIsDisplayed()
        detailText("리디").assertHasClickAction()
        compose.onNodeWithText("방금 추가한 범위예요").assertDoesNotExist()
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("묶음 정렬").performClick()
        compose.onNodeWithText("권·화 개별 보기").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("6권").fetchSemanticsNodes().isNotEmpty() }
        detailText("6권").assertIsDisplayed()

        pressBack()
        card.performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("6권").fetchSemanticsNodes().isNotEmpty() }
        detailText("6권").assertIsDisplayed()
        compose.onNodeWithText("1~6권").assertDoesNotExist()
    }

    @Test
    fun platformGroupingMergesAdjacentRangesOnReentryAndOpensTheOriginalLink() {
        registerWork(includeEpisode = false)
        val card = compose.onNodeWithContentDescription(title, substring = true)
        card.performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("권 추가").performClick()
        compose.onNodeWithTag("detailRangeStart").performTextReplacement("4")
        compose.onNodeWithTag("detailRangeEnd").performTextReplacement("8")
        compose.onNodeWithText("추가").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 8권 보유").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("묶음 정렬").performClick()
        compose.onNodeWithText("플랫폼별 묶음").performClick()

        pressBack()
        card.assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 8권 보유").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("묶음 정렬").performClick()
        compose.onNodeWithText("플랫폼별 묶음").assertIsSelected()
        compose.onNodeWithText("닫기").performClick()
        assertDetailHeader(hasText("총 8권 보유"))
        detailText("리디").assertIsDisplayed().assertHasClickAction()
        assertEquals(listOf(1L..3L, 4L..8L), savedVolumeRanges(workIdFor(title), volumeUrl).values.toList())
        assertOpensUrl(detailText("1~8권"), "ridi://ContentsHome/1019109406/share")
    }

    @Test
    fun editsTheRecentRangeThenEditsTheMergedRangeOnTheNextVisit() {
        registerWork()
        val workId = workIdFor(title)
        val card = compose.onNodeWithContentDescription(title, substring = true)
        card.performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("권 추가").performClick()
        compose.onNodeWithTag("detailRangeStart").performTextReplacement("4")
        compose.onNodeWithTag("detailRangeEnd").performTextReplacement("8")
        compose.onNodeWithText("추가").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 8권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("4~8권").assertIsDisplayed()
        detailText("방금 추가한 범위예요").assertIsDisplayed()
        val added = savedVolumeRanges(workId)
        assertEquals(listOf(1L..3L, 4L..8L), added.values.toList())

        val start = compose.onNodeWithTag("editRangeStart")
        val end = compose.onNodeWithTag("editRangeEnd")
        val save = compose.onNodeWithText("저장")
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("보유 범위 수정").performClick()
        start.assertTextContains("4").performTextReplacement("3")
        end.assertTextContains("8").performTextReplacement("6")
        save.assertIsEnabled().performClick()
        val overlap = "같은 플랫폼의 기존 보유 범위와 겹쳐요."
        compose.waitUntil(5_000) { compose.onAllNodesWithText(overlap).fetchSemanticsNodes().isNotEmpty() }
        start.assertTextContains("3")
        end.assertTextContains("6")
        assertEquals(added, savedVolumeRanges(workId))
        start.performTextReplacement("4")
        save.assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 6권 보유").fetchSemanticsNodes().isNotEmpty() }
        val corrected = savedVolumeRanges(workId)
        assertEquals(added.keys, corrected.keys)
        assertEquals(listOf(1L..3L, 4L..6L), corrected.values.toList())

        detailText("연재").performClick()
        detailText("1~12화").assertIsDisplayed()
        detailText("단행본").performClick()
        compose.activityRule.scenario.recreate()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 6권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("4~6권").assertIsDisplayed()
        detailText("방금 추가한 범위예요").assertIsDisplayed()

        pressBack()
        card.assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 6권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("1~6권").assertIsDisplayed()
        compose.onNodeWithText("방금 추가한 범위예요").assertDoesNotExist()
        assertEquals(corrected, savedVolumeRanges(workId))
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("보유 범위 수정").performClick()
        start.assertTextContains("1").performTextReplacement("2")
        end.assertTextContains("6").performTextReplacement("5")
        save.assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 4권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("2~5권").assertIsDisplayed()
        detailText("리디").assertHasClickAction()
        detailText("연재").performClick()
        assertDetailHeader(hasText("총 12화 보유"))
        detailText("1~12화").assertIsDisplayed()
        detailText("네이버 시리즈").assertHasClickAction()
    }

    private fun savedLinkUrls(workId: Long): List<String?> =
        SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val query = "SELECT l.url FROM platform_links l JOIN editions e ON e.id = l.editionId WHERE e.workId = ? ORDER BY l.id"
            db.rawQuery(query, arrayOf(workId.toString())).use { rows ->
                buildList { while (rows.moveToNext()) add(rows.getString(0)) }
            }
        }

    private fun savedVolumeRanges(
        workId: Long,
        url: String = volumeUrl,
    ): Map<Long, LongRange> =
        SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val query =
                """
                SELECT r.id, r.startNumber, r.endNumber
                FROM holding_ranges r
                JOIN platform_links l ON l.id = r.platformLinkId
                JOIN editions e ON e.id = l.editionId
                WHERE e.workId = ? AND l.url = ?
                ORDER BY r.startNumber
                """.trimIndent()
            db.rawQuery(query, arrayOf(workId.toString(), url)).use { rows ->
                buildMap { while (rows.moveToNext()) put(rows.getLong(0), rows.getLong(1)..rows.getLong(2)) }
            }
        }

    private fun registerWork(includeEpisode: Boolean = true) {
        runBlocking {
            val previous = groupingSettings.groupingName.first()
            if (restoreGrouping == null) restoreGrouping = { groupingSettings.setGroupingName(previous) }
            groupingSettings.setGroupingName(HoldingGrouping.RANGE.name)
        }
        startComicRegistration()
        enterHolding(1, 2, "RIDI", "volume", volumeUrl, "3")
        if (includeEpisode) {
            compose.onNodeWithTag("addPlatform").performClick()
            enterHolding(3, 4, "NAVER_SERIES", "episode", episodeUrl, "12")
        }
        compose.onNodeWithTag("registerBook").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(title, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun startComicRegistration() {
        compose.onNodeWithTag("addBook").performClick()
        compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
        compose
            .onNodeWithTag("kind-COMIC")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
            .assertIsSelected()
    }

    @Test
    fun moreMenuAddsThePlatformFromASharedLinkToTheSelectedEdition() {
        registerWork()
        val card = compose.onNodeWithContentDescription(title, substring = true)
        card.performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("판본 추가").assertDoesNotExist()
        compose.onNodeWithText("플랫폼 추가").performClick()
        compose.onNodeWithTag("detailPlatformLink").performTextReplacement("$kakaoUrl [카카오페이지] $title")
        compose.onNodeWithTag("detailPlatform-KAKAO_PAGE").assertIsSelected()
        compose.onNodeWithTag("detailPlatformStart").performTextReplacement("4")
        compose.onNodeWithTag("detailPlatformEnd").performTextReplacement("6")
        compose.onNodeWithText("추가").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 6권 보유").fetchSemanticsNodes().isNotEmpty() }

        reopenWorkFromShelf()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 6권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("카카오페이지").assertIsDisplayed()
        detailText("4~6권").assertIsDisplayed()
        detailText("카카오페이지").assertHasClickAction()
        detailText("1~3권").assertIsDisplayed()
        detailText("리디").assertHasClickAction()
        compose.onNodeWithText("네이버 시리즈").assertDoesNotExist()
        detailText("연재").performClick()
        assertDetailHeader(hasText("총 12화 보유"))
        detailText("1~12화").assertIsDisplayed()
        detailText("네이버 시리즈").assertHasClickAction()
        compose.onNodeWithText("카카오페이지").assertDoesNotExist()
        compose.onNodeWithText("4~6권").assertDoesNotExist()
    }

    @Test
    fun changesEditionAfterPastingTheLinkAndSavesToTheExistingEpisodeEdition() {
        registerWork()
        val card = compose.onNodeWithContentDescription(title, substring = true)
        card.performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }

        addKakaoPlatformToEpisodes()
        reopenWorkFromShelf()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("리디").assertHasClickAction()
        compose.onNodeWithText("카카오페이지").assertDoesNotExist()

        detailText("연재").performClick()
        assertDetailHeader(hasText("총 15화 보유"))
        detailText("네이버 시리즈").assertHasClickAction()
        detailText("13~15화").assertIsDisplayed()
        detailText("카카오페이지").assertHasClickAction()
    }

    @Test
    fun createsAndSavesToTheEpisodeEditionWhenOnlyVolumeExists() {
        registerWork(includeEpisode = false)
        val card = compose.onNodeWithContentDescription(title, substring = true)
        card.performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("단행본").assertIsSelected()
        compose.onNodeWithText("연재").assertDoesNotExist()

        addKakaoPlatformToEpisodes()
        reopenWorkFromShelf()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        detailText("리디").assertHasClickAction()
        compose.onNodeWithText("카카오페이지").assertDoesNotExist()

        detailText("연재").performClick()
        assertDetailHeader(hasText("총 3화 보유"))
        detailText("13~15화").assertIsDisplayed()
        detailText("카카오페이지").assertHasClickAction()
    }

    private fun reopenWorkFromShelf() {
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithTag("detailPlatformLink").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("뒤로 가기").assertIsDisplayed().performClick()
        val cards = compose.onAllNodesWithContentDescription(title, substring = true)
        compose.waitUntil(5.seconds.inWholeMilliseconds) { cards.fetchSemanticsNodes().isNotEmpty() }
        cards.assertCountEquals(1)
        cards[0].assertIsDisplayed().performClick()
    }

    private fun addKakaoPlatformToEpisodes() {
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("플랫폼 추가").performClick()
        compose.onNodeWithTag("detailEdition-VOLUME").performScrollTo().assertIsSelected()

        compose.onNodeWithTag("detailPlatformLink").performScrollTo().performTextReplacement(kakaoUrl)
        compose.onNodeWithTag("detailPlatform-KAKAO_PAGE").performScrollTo().assertIsSelected()
        compose
            .onNodeWithTag("detailEdition-EPISODE")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithTag("detailPlatformStart").performScrollTo().performTextReplacement("13")
        compose.onNodeWithTag("detailPlatformEnd").performScrollTo().performTextReplacement("15")
        compose.onNodeWithText("추가").assertIsEnabled().performClick()
    }

    private fun detailHeaderMotion(navigate: () -> Unit): Float {
        val header = compose.onNodeWithTag("detailContent")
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

    private fun enterHolding(
        itemId: Int,
        rangeId: Int,
        platform: String,
        unit: String,
        url: String,
        end: String,
    ) {
        compose.onNodeWithTag("platform-$itemId").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("platform-$itemId-$platform").performClick()
        compose.onNodeWithTag("link-$itemId").performScrollTo().performTextReplacement(url)
        compose.onNodeWithTag("unit-$unit-$itemId").performScrollTo().performClick()
        compose.onNodeWithTag("range-start-$rangeId").performScrollTo().performTextReplacement("1")
        compose.onNodeWithTag("range-end-$rangeId").performScrollTo().performTextReplacement(end)
    }

    @Test
    fun aWorkWithOnlyATitleAndCoverAppearsInTheShelf() {
        startComicRegistration()
        pickCover(Color.RED)
        readyRegisterButton().performClick()

        awaitShelfCover { pixel -> Color.red(pixel) > 240 && Color.green(pixel) < 10 && Color.blue(pixel) < 10 }
    }

    @Test
    fun editingAddsAndReplacesAnOfflineCoverForTheSameWork() {
        registerWork(includeEpisode = false)
        val originalWorkId = workIdFor(title)
        val firstFile = editCoverFromShelf(Color.RED).also(testCoverFiles::add)
        awaitShelfCover { pixel -> Color.red(pixel) > 240 && Color.green(pixel) < 10 && Color.blue(pixel) < 10 }
        assertTrue(firstFile.length() > 0)

        val newFile = editCoverFromShelf(Color.BLUE)
        assertNotEquals(firstFile, newFile)
        assertFalse(firstFile.exists())
        assertTrue(newFile.length() > 0)
        assertEquals(originalWorkId, workIdFor(title))
        compose.activityRule.scenario.recreate()
        awaitShelfCover { pixel -> Color.blue(pixel) > 240 && Color.red(pixel) < 10 && Color.green(pixel) < 10 }
    }

    @Test
    fun transparentCoverPreviewMatchesSavedWhiteBackgroundInDarkTheme() {
        val settings = ThemeSettingsRepository(context)
        val originalTheme = runBlocking { settings.theme.first() }
        try {
            runBlocking { settings.setTheme(ThemeMode.DARK) }
            registerWork(includeEpisode = false)
            val saved = editCoverFromShelf(Color.TRANSPARENT) {
                val preview = compose
                    .onNodeWithTag("editWorkCoverPreview")
                    .performScrollTo()
                    .captureToImage()
                    .asAndroidBitmap()
                assertEquals(Color.WHITE, preview.getPixel(preview.width / 2, preview.height / 2))
            }
            val bitmap = requireNotNull(BitmapFactory.decodeFile(saved.path))
            try {
                assertEquals(Color.WHITE, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
            } finally {
                bitmap.recycle()
            }
        } finally {
            runBlocking { settings.setTheme(originalTheme) }
        }
    }

    private fun editCoverFromShelf(
        color: Int,
        checkPreview: () -> Unit = {},
    ): File {
        compose.onNodeWithContentDescription(title, substring = true).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("작품 정보 수정").performClick()
        withPickerImage(color) {
            compose.onNodeWithTag("editWorkPickCover").performScrollTo().performClick()
            val save = hasText("저장") and isEnabled()
            compose.waitUntil(5_000) { compose.onAllNodes(save).fetchSemanticsNodes().isNotEmpty() }
            checkPreview()
            compose.onNode(save).performScrollTo().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("editWorkTitle").fetchSemanticsNodes().isEmpty() }
        }
        pressBack()
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(title, substring = true).fetchSemanticsNodes().isNotEmpty() }
        return SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            requireNotNull(savedCovers(db).single()?.let(CoverStorage(context)::savedFileFor))
        }
    }

    @Test
    fun missingPreviewKeepsTheFormAndPickingAnotherCoverReturnsToLibrary() {
        val author = "직접 입력한 작가"
        val link = "https://ridibooks.com/books/1019109406"
        startComicRegistration()
        compose.onNodeWithTag("registrationAuthor").performScrollTo().performTextReplacement(author)
        compose.onNodeWithTag("platform-1").performScrollTo().performClick()
        compose.onNodeWithTag("platform-1-RIDI").performClick()
        compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement(link)
        val firstPreview = pickCover(Color.RED)
        val register = readyRegisterButton()
        val firstBytes = firstPreview.readBytes()
        assertTrue(firstPreview.delete())

        register.assertIsDisplayed().assertIsEnabled().performClick()
        val copyFailure = "선택한 표지 파일을 찾을 수 없습니다."
        assertSnackbar(copyFailure)
        register.assertIsDisplayed()
        val buttonBounds = register.fetchSemanticsNode().boundsInRoot
        val errorBounds = compose.onNodeWithText(copyFailure).fetchSemanticsNode().boundsInRoot
        assertTrue("실패 안내가 등록 버튼을 가립니다.", errorBounds.bottom <= buttonBounds.top)
        compose.onNodeWithTag("tab-LIBRARY").assertDoesNotExist()
        compose.onNodeWithTag("registrationTitle").assertTextContains(title)
        compose.onNodeWithTag("registrationAuthor").assertTextContains(author)
        compose.onNodeWithTag("link-1").assertTextContains(link)
        register.assertIsEnabled()
        SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertTrue(savedCovers(db).isEmpty())
        }

        val replacement = pickCover(Color.BLUE).readBytes()
        assertFalse(firstBytes.contentEquals(replacement))
        readyRegisterButton().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("tab-LIBRARY").fetchSemanticsNodes().isNotEmpty() }
        assertSnackbar("새 작품을 등록했어요.")
        compose.onNodeWithTag("tab-LIBRARY").assertIsDisplayed()
        compose.onNodeWithTag("registrationForm").assertDoesNotExist()
        val saved = SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            requireNotNull(savedCovers(db).single()?.let(CoverStorage(context)::savedFileFor))
        }
        assertArrayEquals(replacement, saved.readBytes())

        val blueCover = { pixel: Int -> Color.blue(pixel) > 240 && Color.red(pixel) < 10 && Color.green(pixel) < 10 }
        awaitShelfCover(blueCover)
        compose.activityRule.scenario.recreate()
        awaitShelfCover(blueCover)

        assertTrue(saved.delete())
        compose.activityRule.scenario.recreate()
        val placeholderColors = setOf(
            Color.parseColor("#DFEEE6"),
            Color.parseColor("#292929"),
        )
        awaitShelfCover { it in placeholderColors }
    }

    private fun awaitShelfCover(matches: (Int) -> Boolean) {
        compose.waitUntil(5_000) {
            val cards = compose.onAllNodesWithContentDescription(title, substring = true).fetchSemanticsNodes()
            if (cards.isEmpty()) return@waitUntil false
            val card = compose.onNodeWithContentDescription(title, substring = true).captureToImage().asAndroidBitmap()
            matches(card.getPixel(card.width / 4, card.height / 5))
        }
    }

    private fun assertSnackbar(message: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(message).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(message).assertIsDisplayed()
    }

    private fun readyRegisterButton(): SemanticsNodeInteraction {
        val ready = hasTestTag("registerBook") and isEnabled()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(ready).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithTag("registerBook").assertIsDisplayed().assertIsEnabled()
    }

    private fun pickCover(color: Int): File =
        withPickerImage(color) {
            val directory = File(context.cacheDir, "registration-covers")
            val existing = directory.listFiles().orEmpty().toSet()
            val picker = compose.onNodeWithTag("pickCover")
            if (!picker.isDisplayed()) picker.performScrollTo()
            picker.assertIsDisplayed().assertIsEnabled().performClick()
            val manualCover = hasTestTag("pickCover") and isEnabled() and
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "선택한 표지")
            compose.waitUntil(5_000) {
                directory.listFiles().orEmpty().any { it !in existing && it.length() > 0 } &&
                    compose.onAllNodes(manualCover).fetchSemanticsNodes().isNotEmpty()
            }
            (directory.listFiles().orEmpty().toSet() - existing).single().also(testCoverFiles::add)
        }

    private fun <T> withPickerImage(
        color: Int,
        select: () -> T,
    ): T {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "sekari-test-${UUID.randomUUID()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            val bitmap = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(color)
                requireNotNull(resolver.openOutputStream(uri)).use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                bitmap.recycle()
            }
            IntentStubberRegistry.load { intent ->
                if (intent.action == Intent.ACTION_OPEN_DOCUMENT) {
                    Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri))
                } else {
                    null
                }
            }
            try {
                return select()
            } finally {
                IntentStubberRegistry.reset()
            }
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    private fun savedCovers(db: SQLiteDatabase): List<String?> =
        db.rawQuery("SELECT coverFileName FROM works WHERE title IN (?, ?)", arrayOf(title, editedTitle)).use { rows ->
            buildList { while (rows.moveToNext()) add(rows.getString(0)) }
        }

    @After
    fun removeTestRegistration() {
        runBlocking { restoreGrouping?.invoke() }
        testCoverFiles.forEach(File::delete)
        if (!databaseFile.isFile) return
        val coverNames = SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.beginTransaction()
            try {
                val names = savedCovers(db).filterNotNull()
                db.deleteTestWorks(title, editedTitle)
                db.delete("reading_history", "title = ?", arrayOf(title))
                db.setTransactionSuccessful()
                names
            } finally {
                db.endTransaction()
            }
        }
        val storage = CoverStorage(context)
        coverNames.forEach { storage.savedFileFor(it)?.delete() }
    }
}
