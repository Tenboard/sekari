package io.github.sekari

import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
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
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.intent.IntentStubberRegistry
import io.github.sekari.data.metadata.kakaoPageAppUrl
import io.github.sekari.data.metadata.ridiAppUrl
import io.github.sekari.domain.model.HoldingGrouping
import io.github.sekari.settings.HoldingGroupingSettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PlatformPriorityIntegrationTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val title = "우선순위 통합 ${UUID.randomUUID()}"
    private val ridiUrl = "https://ridibooks.com/books/1019109406"
    private val kakaoUrl = "https://page.kakao.com/content/52742170"
    private var restoreGrouping: (suspend () -> Unit)? = null

    @Test
    fun savedSettingsControlRealDetailShortcutsAcrossActivityRestartAndOffKeepsManualChoice() {
        runBlocking {
            val grouping = HoldingGroupingSettingsRepository(context)
            val previous = grouping.groupingName.first()
            restoreGrouping = { grouping.setGroupingName(previous) }
            grouping.setGroupingName(HoldingGrouping.RANGE.name)
        }
        launch().use { scenario ->
            openSettings()
            setEnabled(false)
            returnToLibrary()
            compose.onNodeWithTag("addBook").performClick()
            compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
            compose.onNodeWithTag("kind-COMIC").performScrollTo().performClick()
            enterPlatform(1, 2, "RIDI", ridiUrl)
            compose.onNodeWithTag("addPlatform").performClick()
            enterPlatform(3, 4, "KAKAO_PAGE", kakaoUrl)
            compose
                .onNodeWithTag("registerBook")
                .assertIsEnabled()
                .performClick()
            openWork()
            chooseManually()
            pressBack()

            openSettings()
            setEnabled(true)
            repeat(2) {
                val ridi = compose.onNodeWithTag("platformPriority-RIDI")
                val canMoveUp =
                    ridi
                        .fetchSemanticsNode()
                        .config
                        .getOrNull(SemanticsActions.CustomActions)
                        ?.any { it.label == "위로 이동" } == true
                if (canMoveUp) ridi.performCustomAccessibilityActionWithLabel("위로 이동")
            }
            compose.onNodeWithTag("platformPriority-RIDI").assertTextContains("1순위")
            returnToLibrary()
            openWork()
            assertDirectOpen(ridiUrl, ridiAppUrl(ridiUrl))
            pressBack()

            openSettings()
            val source = compose.onNodeWithTag("platformPriorityHandle-KAKAO_PAGE", useUnmergedTree = true)
            val distance = compose
                .onNodeWithTag("platformPriorityHandle-RIDI", useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot.center.y - source
                .fetchSemanticsNode()
                .boundsInRoot.center.y
            source.performTouchInput {
                down(center)
                moveBy(Offset(0f, distance / 2))
                moveBy(Offset(0f, distance / 2))
                up()
            }
            compose.onNodeWithTag("platformPriority-KAKAO_PAGE").assertTextContains("1순위")
            returnToLibrary()
            openWork()
            assertDirectOpen(kakaoUrl, kakaoPageAppUrl(kakaoUrl))
            scenario.recreate()
            assertDirectOpen(kakaoUrl, kakaoPageAppUrl(kakaoUrl))
        }
        launch().use {
            openWork()
            assertDirectOpen(kakaoUrl, kakaoPageAppUrl(kakaoUrl))
            pressBack()
            openSettings()
            compose.onNodeWithTag("platformPriority-KAKAO_PAGE").assertTextContains("1순위")
            setEnabled(false)
            returnToLibrary()
            openWork()
            chooseManually()
            pressBack()
            openSettings()
            setEnabled(true)
            compose.onNodeWithTag("platformPriority-KAKAO_PAGE").assertTextContains("1순위")
            returnToLibrary()
            openWork()
            assertDirectOpen(kakaoUrl, kakaoPageAppUrl(kakaoUrl))
        }
    }

    private fun launch(): ActivityScenario<MainActivity> =
        ActivityScenario.launch(Intent.makeMainActivity(ComponentName(context, MainActivity::class.java)))

    private fun openSettings() {
        compose.onNodeWithTag("tab-MORE").performClick()
        compose.onNodeWithTag("settingsButton").performClick()
        compose.onNodeWithText("플랫폼 바로가기").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("platformPriorityEnabled").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun setEnabled(enabled: Boolean) {
        val toggle = compose.onNodeWithTag("platformPriorityEnabled")
        val current = toggle.fetchSemanticsNode().config[SemanticsProperties.ToggleableState] == ToggleableState.On
        if (current != enabled) toggle.performClick()
    }

    private fun returnToLibrary() {
        compose.onNodeWithContentDescription("설정으로 돌아가기").performClick()
        compose.onNodeWithContentDescription("더보기로 돌아가기").performClick()
        compose.onNodeWithTag("tab-LIBRARY").performClick()
    }

    private fun enterPlatform(
        itemId: Int,
        rangeId: Int,
        platform: String,
        url: String,
    ) {
        compose.onNodeWithTag("platform-$itemId").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("platform-$itemId-$platform").performClick()
        compose.onNodeWithTag("link-$itemId").performScrollTo().performTextReplacement(url)
        compose.onNodeWithTag("unit-volume-$itemId").performScrollTo().performClick()
        compose.onNodeWithTag("range-start-$rangeId").performScrollTo().performTextReplacement("1")
        compose.onNodeWithTag("range-end-$rangeId").performScrollTo().performTextReplacement("3")
    }

    private fun openWork() {
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(title, substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(title, substring = true).performClick()
    }

    private fun rangeRow(): SemanticsNodeInteraction {
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText("총 3권 보유").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("detailList").performScrollToNode(hasText("1~3권"))
        return compose.onNodeWithText("1~3권").assertIsDisplayed()
    }

    private fun chooseManually() {
        rangeRow().performClick()
        compose.onNodeWithText("열 링크 선택").assertIsDisplayed()
        compose.onNodeWithText(ridiUrl).assertIsDisplayed()
        compose.onNodeWithText(kakaoUrl).assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
    }

    private fun assertDirectOpen(
        originalUrl: String,
        appUrl: String?,
    ) {
        val row = rangeRow()
        compose.onNodeWithText(originalUrl).assertDoesNotExist()
        val opened = AtomicReference<String?>()
        IntentStubberRegistry.load { intent ->
            if (intent.action == Intent.ACTION_VIEW) {
                opened.set(intent.dataString)
                Instrumentation.ActivityResult(Activity.RESULT_OK, null)
            } else {
                null
            }
        }
        try {
            row.performClick()
            compose.onNodeWithText("열 링크 선택").assertDoesNotExist()
            compose.waitUntil(5_000) { opened.get() != null }
            assertTrue("선택한 플랫폼의 링크가 열려야 합니다: ${opened.get()}", opened.get() in setOf(originalUrl, appUrl))
        } finally {
            IntentStubberRegistry.reset()
        }
    }

    @After
    fun removeTestWork() {
        runBlocking { restoreGrouping?.invoke() }
        val databaseFile = context.getDatabasePath("sekari.db")
        if (!databaseFile.isFile) return
        SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.beginTransaction()
            try {
                val args = arrayOf(title)
                val work = "SELECT id FROM works WHERE title = ?"
                val edition = "SELECT id FROM editions WHERE workId IN ($work)"
                val link = "SELECT id FROM platform_links WHERE editionId IN ($edition)"
                db.delete("holding_ranges", "platformLinkId IN ($link)", args)
                db.delete("platform_links", "editionId IN ($edition)", args)
                db.delete("editions", "workId IN ($work)", args)
                db.delete("works", "title = ?", args)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }
}
