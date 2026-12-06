package io.github.sekari

import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.core.database.sqlite.transaction
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.intent.IntentStubberRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.domain.model.HoldingGrouping
import io.github.sekari.settings.HoldingGroupingSettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class WorkMergeNavigationTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val suffix = UUID.randomUUID().toString().take(8)
    private val source = "처음 작품 $suffix"
    private val target = "상대 작품 $suffix"

    @Test
    fun mergedHistoryShowsTheKeptTitleAndReopensTheMovedWorksLatestRangeUrl() =
        runBlocking {
            val sourceUrl = "https://link.ridi.com/source-$suffix"
            val targetUrl = "https://link.ridi.com/target-$suffix"
            val grouping = HoldingGroupingSettingsRepository(context)
            val previousGrouping = grouping.groupingName.first()
            val opened = ConcurrentLinkedQueue<String>()
            IntentStubberRegistry.load { intent ->
                if (intent.action == Intent.ACTION_VIEW) {
                    opened.add(requireNotNull(intent.dataString))
                    Instrumentation.ActivityResult(Activity.RESULT_OK, null)
                } else {
                    null
                }
            }
            try {
                grouping.setGroupingName(HoldingGrouping.RANGE.name)
                launch().use {
                    register(target, 4..10, targetUrl)
                    register(source, 3..7, sourceUrl)

                    fun openRange(
                        title: String,
                        label: String,
                    ) {
                        openCard(title)
                        compose.onNodeWithTag("detailList").performScrollToNode(hasText(label))
                        compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag("detailList"))).performClick()
                    }
                    openRange(target, "4~10권")
                    compose.onNodeWithContentDescription("뒤로 가기").performClick()
                    openRange(source, "3~7권")
                    searchTarget()
                    mergeText("이 내용으로 합치기").performClick()
                    awaitText("한 작품으로 합쳤어요")
                    mergeText("작품 정보 보기").performClick()
                    awaitText("총 8권 보유")
                    compose.onNodeWithContentDescription("뒤로 가기").performClick()
                    compose.onNodeWithTag("tab-HISTORY").performClick()

                    val row = hasText(target) and hasText("리디 · 3~7권")
                    compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(row).fetchSemanticsNodes().size == 1 }
                    compose.onNodeWithText(source).assertDoesNotExist()
                    compose.onNode(row and hasText("서재에서 삭제됨")).assertDoesNotExist()
                    compose.onNode(row).assertIsDisplayed().performClick()
                    compose.waitUntil(5.seconds.inWholeMilliseconds) { opened.size == 3 }
                    assertEquals(listOf(targetUrl, sourceUrl, sourceUrl), opened.toList())
                }
            } finally {
                IntentStubberRegistry.reset()
                grouping.setGroupingName(previousGrouping)
            }
        }

    @Test
    fun confirmedMergeLeavesOneEditableWorkAfterReopening() {
        launch().use {
            register(source, 1..3)
            register(target, 3..6)
            openCard(source)
            searchTarget()
            mergeText("취소").performClick()
            awaitText("총 3권 보유")
            compose.onNodeWithContentDescription("뒤로 가기").performClick()
            compose.onAllNodesWithContentDescription(target, substring = true).assertCountEquals(1)

            openCard(source)
            searchTarget()
            mergeText("단행본(권) · 6권").assertIsDisplayed()
            setTargetRangeEnd(6, 7)
            mergeText("이 내용으로 합치기").performClick()
            awaitText("작품 내용이 바뀌었어요. 현재 내용을 다시 확인해 주세요.")
            compose.onNodeWithText("현재 내용 다시 확인").assertIsDisplayed().performClick()
            awaitText("단행본(권) · 7권")
            mergeText("단행본(권) · 7권").assertIsDisplayed()
            mergeText("이 내용으로 합치기").performClick()
            awaitText("한 작품으로 합쳤어요")
            mergeText("한 작품으로 합쳤어요").assertIsDisplayed()
            compose.onNodeWithText("되돌리기").assertDoesNotExist()
            mergeText("작품 정보 보기").performClick()
            awaitText("총 7권 보유")
            compose.onNodeWithContentDescription("뒤로 가기").performClick()
            compose.onAllNodesWithContentDescription(source, substring = true).assertCountEquals(0)
        }
        launch().use {
            openCard(target)
            awaitText("총 7권 보유")
            compose.onNodeWithContentDescription("더보기").performClick()
            compose.onNodeWithText("다른 작품과 합치기").assertIsDisplayed()
            compose.onNodeWithText("합치기 기록").assertDoesNotExist()
        }
    }

    @Test
    fun cancelAfterStalePreviewReturnsDirectlyToTheOriginalWorkDetail() {
        launch().use {
            register(source, 1..3)
            register(target, 3..6)
            openCard(source)
            searchTarget()
            setTargetRangeEnd(6, 7)
            mergeText("이 내용으로 합치기").performClick()
            awaitText("작품 내용이 바뀌었어요. 현재 내용을 다시 확인해 주세요.")

            mergeText("이 내용으로 합치기").assertIsNotEnabled()
            mergeText("취소").assertIsEnabled().performClick()
            awaitText("총 3권 보유")
            compose.onNodeWithTag("detailContent").assertIsDisplayed()
            compose.onNodeWithText(source).assertIsDisplayed()
            assertEquals(1L..3L, savedLinks(source).single().range)
            assertEquals(3L..7L, savedLinks(target).single().range)
        }
    }

    @Test
    fun platformSummaryMatchesTheMergeAndEditingOneOriginalLeavesTheOtherIntact() =
        runBlocking {
            val settings = HoldingGroupingSettingsRepository(context)
            val previousGrouping = settings.groupingName.first()
            try {
                launch().use {
                    register(source, 1..3)
                    register(target, 3..7)
                    val first = savedLinks(source).single()
                    val second = savedLinks(target).single()
                    openCard(source)
                    searchTarget()
                    val union = "리디 · 1~7권 · 7개"
                    mergeText(union).assertIsDisplayed()
                    mergeText("이 내용으로 합치기").performClick()
                    awaitText("한 작품으로 합쳤어요")
                    mergeText(union).assertIsDisplayed()
                    mergeText("원래 링크·범위 보기").performClick()
                    mergeText("1~3권").assertIsDisplayed()
                    mergeText("3~7권").assertIsDisplayed()
                    mergeText("작품 정보 보기").performClick()
                    awaitText("총 7권 보유")

                    selectMenu("묶음 정렬")
                    compose.onNodeWithText("플랫폼별 묶음").performClick()
                    val list = compose.onNodeWithTag("detailList")
                    list.performScrollToNode(hasText("리디"))
                    awaitText("1~7권")
                    compose.onNodeWithText("1~7권").performScrollTo().assertIsDisplayed()
                    selectMenu("보유 범위 수정")
                    compose.onNodeWithTag("editRange-${second.rangeId}").assertTextContains("3~7권", substring = true)
                    compose.onNodeWithTag("editRange-${first.rangeId}").performScrollTo().performClick()
                    compose.onNodeWithTag("editRangeEnd").performScrollTo().performTextReplacement("1")
                    compose.onNodeWithText("저장").performClick()

                    awaitText("총 6권 보유")
                    list.performScrollToNode(hasText("1권, 3~7권"))
                    compose.onNodeWithText("1권, 3~7권").assertIsDisplayed()
                    assertEquals(setOf(first.copy(range = 1L..1L), second), savedLinks(target).toSet())
                }
            } finally {
                settings.setGroupingName(previousGrouping)
            }
        }

    @Test
    fun editsOnlyTheSelectedMergedLinkWithAndWithoutSourceNumbers() {
        launch().use {
            register(source, 1..3)
            register(target, 1..3)
            val first = savedLinks(source).single()
            val second = savedLinks(target).single()
            openCard(source)
            searchTarget()
            mergeText("이 내용으로 합치기").performClick()
            awaitText("한 작품으로 합쳤어요")
            mergeText("작품 정보 보기").performClick()
            awaitText("총 3권 보유")

            selectMenu("보유 범위 수정")
            compose.onNodeWithText("리디 · 원본 #${second.linkId} · 1~3권").assertExists()
            compose.onNodeWithText("리디 · 원본 #${first.linkId} · 1~3권").performScrollTo().performClick()
            compose.onNodeWithTag("editRangeEnd").performScrollTo().performTextReplacement("7")
            compose.onNodeWithTag("editRangeStart").performScrollTo().performTextReplacement("5")
            compose.onNodeWithText("저장").performClick()
            awaitText("총 6권 보유")

            selectMenu("플랫폼 링크 수정")
            compose.onNodeWithText("원본 #", substring = true).assertDoesNotExist()
            val originalRange = hasAnyAncestor(isDialog()) and hasText("1~3권") and hasClickAction()
            compose.onNode(originalRange).performScrollTo().performClick()
            val url = "https://ridibooks.com/books/1019109406"
            compose.onNodeWithTag("editPlatformLinkInput").performScrollTo().performTextReplacement(url)
            compose.onNodeWithText("저장").assertIsEnabled().performClick()
            compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithTag("detailContent").assertIsDisplayed()
            assertEquals(setOf(first.copy(range = 5L..7L), second.copy(url = url)), savedLinks(target).toSet())
        }
    }

    @Test
    fun comparisonCanBeKeptAndBufferedSharesOpenInOrder() {
        launch().use { scenario ->
            register(source)
            register(target)
            try {
                openCard(source)
                searchTarget()
                val sourceChoice = compose.onNode(hasText("$source · 작품 #", substring = true) and hasClickAction())
                sourceChoice.performScrollTo().performClick().assertIsSelected()
                val inDialog = hasAnyAncestor(isDialog())
                val prompt = "합치기를 취소하고 공유한 작품을 열까요?"
                share(scenario, "keep")
                awaitText(prompt)
                compose.onNode(hasText("취소") and inDialog).performClick()
                sourceChoice.assertIsSelected()
                share(scenario, "first")
                awaitText(prompt)
                share(scenario, "second")
                shareText(scenario, " ")
                share(scenario, "third")
                restoreLauncherIntent()
                // The comparison can be paused with the confirmation and two more shares pending.
                scenario.moveToState(Lifecycle.State.STARTED)
                scenario.recreateAndResume()
                awaitText(prompt)
                compose.onNode(hasText("확인") and inDialog).assertIsDisplayed().performClick()
                assertSharedText("first")
                compose.onNodeWithTag("cancelSharedDraft").performClick()
                assertSharedText("second")
                scenario.recreateAndResume()
                assertSharedText("second")
                compose.onNodeWithTag("cancelSharedDraft").performClick()
                assertSharedText("third")
                compose.onNodeWithTag("cancelSharedDraft").performClick()
                awaitCard(source)
                awaitCard(target)
            } finally {
                restoreLauncherIntent()
            }
        }
    }

    @Test
    fun queuedShareRejectionsShowOnceAcrossComparisonRecreationAndKeepItsSelection() {
        val emptyReason = "공유한 내용이 비어 있어요. 링크나 공유 문구를 확인해 주세요."
        val lengthReason = "링크 또는 공유 내용은 ${MAX_SHARE_LENGTH}자 이내로 입력해 주세요."
        launch().use { scenario ->
            register(source)
            register(target)
            try {
                openCard(source)
                searchTarget()
                val sourceChoice = compose.onNode(hasText("$source · 작품 #", substring = true) and hasClickAction())
                sourceChoice.performScrollTo().performClick().assertIsSelected()

                shareText(scenario, " \t\n")
                awaitText(emptyReason)
                compose.onNodeWithText(emptyReason).assertIsDisplayed()
                sourceChoice.assertIsSelected()
                compose.onNode(isDialog()).assertDoesNotExist()

                shareOverLimitAndAwaitDelivery(scenario)
                compose.onNodeWithText(emptyReason).assertIsDisplayed()
                compose.onNodeWithText(lengthReason).assertDoesNotExist()
                restoreLauncherIntent()
                scenario.recreateAndResume()
                awaitText("남길 작품 정보")
                compose.onNodeWithText(emptyReason).assertDoesNotExist()
                awaitText(lengthReason)
                compose.onNodeWithText(lengthReason).assertIsDisplayed()
                sourceChoice.assertIsSelected()
                compose.onNode(isDialog()).assertDoesNotExist()

                scenario.recreateAndResume()
                awaitText("남길 작품 정보")
                compose.onNodeWithText(emptyReason).assertDoesNotExist()
                compose.onNodeWithText(lengthReason).assertDoesNotExist()
                sourceChoice.assertIsSelected()

                shareText(scenario, " ")
                awaitText(emptyReason)
                shareOverLimitAndAwaitDelivery(scenario)
                val back = compose.onNodeWithContentDescription("뒤로 가기")
                back.performClick()
                compose.waitUntil(5.seconds.inWholeMilliseconds) {
                    compose.onAllNodesWithText("남길 작품 정보").fetchSemanticsNodes().isEmpty()
                }
                compose.onNodeWithTag("workMergeList").performScrollToNode(hasTestTag("workMergeSearch"))
                compose.onNodeWithText(emptyReason).assertDoesNotExist()
                compose.onNodeWithText(lengthReason).assertDoesNotExist()
                back.performClick()
                compose.onNodeWithTag("detailContent").assertIsDisplayed()
                back.performClick()
                awaitCard(source)
                compose.onNodeWithText(emptyReason).assertDoesNotExist()
                compose.onNodeWithText(lengthReason).assertDoesNotExist()
            } finally {
                restoreLauncherIntent()
            }
        }
    }

    @Test
    fun identicalCandidatesOpenTheComparisonForTheirDisplayedWorkNumber() {
        val author = "같은 작가"
        val cover = requireNotNull(CoverStorage(context).savedFileFor("${UUID.randomUUID()}.png"))
        try {
            cover.parentFile?.mkdirs()
            val bitmap = context.applicationInfo.loadIcon(context.packageManager).toBitmap(width = 24, height = 36)
            cover.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            launch().use {
                register(source)
                val workIds = insertIdenticalCandidates(author, cover.name)
                openCard(source)
                openMergePicker(target)
                val list = compose.onNodeWithTag("workMergeList")

                for (workId in workIds) {
                    val candidate = hasText(target) and hasText("만화 · $author · 작품 #$workId") and hasClickAction()
                    list.performScrollToNode(candidate)
                    compose.onNode(candidate).assertIsDisplayed().performClick()
                    awaitText("남길 작품 정보")
                    compose
                        .onNode(hasText("$target · 작품 #$workId") and hasClickAction())
                        .performScrollTo()
                        .assertIsDisplayed()
                        .assertIsSelected()
                    compose.onNodeWithContentDescription("뒤로 가기").performClick()
                    compose.waitUntil(5.seconds.inWholeMilliseconds) {
                        compose.onAllNodesWithText("남길 작품 정보").fetchSemanticsNodes().isEmpty()
                    }
                }
            }
        } finally {
            cover.delete()
        }
    }

    @Test
    fun pickerBoundsItsSavedSearchAndOpensAnIncomingShare() {
        launch().use { scenario ->
            register(source)
            register(target)
            try {
                openCard(source)
                selectMenu("다른 작품과 합치기")
                awaitText("현재 작품")
                val search = compose.onNodeWithTag("workMergeSearch")
                search.performScrollTo().performTextReplacement("가".repeat(1500))
                search.assertTextContains("가".repeat(500))
                scenario.recreateAndResume()
                search.performScrollTo().assertTextContains("가".repeat(500))
                share(scenario, "picker")
                assertSharedText("picker")
                compose.onNodeWithTag("cancelSharedDraft").performClick()
                awaitCard(source)
            } finally {
                restoreLauncherIntent()
            }
        }
    }

    @After
    fun removeTestRegistrations() {
        val file = context.getDatabasePath("sekari.db")
        if (file.isFile) {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.transaction { deleteTestWorks(source, target) }
            }
        }
    }

    private fun share(
        scenario: ActivityScenario<MainActivity>,
        name: String,
    ) = shareText(scenario, "https://example.org/$name")

    private fun shareOverLimitAndAwaitDelivery(scenario: ActivityScenario<MainActivity>) {
        val text = UUID.randomUUID().toString().padEnd(MAX_SHARE_LENGTH + 1, '가')
        shareText(scenario, text)
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            var received = false
            scenario.onActivity { activity ->
                val intent = activity.intent
                received = intent.action == Intent.ACTION_SEND && intent.getStringExtra(Intent.EXTRA_TEXT) == text
            }
            received
        }
    }

    private fun shareText(
        scenario: ActivityScenario<MainActivity>,
        text: String,
    ) {
        scenario.onActivity { activity ->
            activity.startActivity(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage(activity.packageName)
                    putExtra(Intent.EXTRA_TEXT, text)
                },
            )
        }
    }

    private fun assertSharedText(name: String) {
        val url = "https://example.org/$name"
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            compose.onAllNodes(hasTestTag("link-1") and hasText(url)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("link-1").performScrollTo().assertTextContains(url)
    }

    private fun restoreLauncherIntent() {
        val launcher = Intent.makeMainActivity(ComponentName(context, MainActivity::class.java))
        context.startActivity(launcher.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private fun launch(): ActivityScenario<MainActivity> =
        ActivityScenario.launch(Intent.makeMainActivity(ComponentName(context, MainActivity::class.java)))

    private fun ActivityScenario<MainActivity>.recreateAndResume() {
        recreate()
        moveToState(Lifecycle.State.RESUMED)
    }

    private fun insertIdenticalCandidates(
        author: String,
        coverFileName: String,
    ): List<Long> {
        val work = ContentValues().apply {
            put("title", target)
            put("kind", "COMIC")
            put("authorDisplay", author)
            put("coverFileName", coverFileName)
        }
        return SQLiteDatabase.openDatabase(context.getDatabasePath("sekari.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            List(2) { db.insertOrThrow("works", null, work) }
        }
    }

    private fun setTargetRangeEnd(
        previous: Int,
        updated: Int,
    ) {
        SQLiteDatabase.openDatabase(context.getDatabasePath("sekari.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db
                .compileStatement(
                    """
                    UPDATE holding_ranges SET endNumber = ? WHERE endNumber = ? AND platformLinkId IN (
                        SELECT platform_links.id FROM platform_links
                        JOIN editions ON editions.id = platform_links.editionId
                        JOIN works ON works.id = editions.workId
                        WHERE works.title = ?
                    )
                    """.trimIndent(),
                ).use { statement ->
                    statement.bindLong(1, updated.toLong())
                    statement.bindLong(2, previous.toLong())
                    statement.bindString(3, target)
                    assertEquals(1, statement.executeUpdateDelete())
                }
        }
    }

    private data class SavedLink(
        val linkId: Long,
        val url: String?,
        val rangeId: Long,
        val range: LongRange,
    )

    private fun savedLinks(title: String): List<SavedLink> =
        SQLiteDatabase.openDatabase(context.getDatabasePath("sekari.db").path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val query =
                """
                SELECT l.id, l.url, r.id, r.startNumber, r.endNumber FROM works w
                JOIN editions e ON e.workId = w.id
                JOIN platform_links l ON l.editionId = e.id
                JOIN holding_ranges r ON r.platformLinkId = l.id
                WHERE w.title = ?
                """.trimIndent()
            db.rawQuery(query, arrayOf(title)).use { rows ->
                buildList {
                    while (rows.moveToNext()) {
                        add(SavedLink(rows.getLong(0), rows.getString(1), rows.getLong(2), rows.getLong(3)..rows.getLong(4)))
                    }
                }
            }
        }

    private fun register(
        title: String,
        range: IntRange? = null,
        url: String? = null,
    ) {
        compose.onNodeWithTag("addBook").performClick()
        compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
        compose
            .onNodeWithTag("kind-COMIC")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
            .assertIsSelected()
        if (range != null) {
            compose.onNodeWithTag("platform-1").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("platform-1-RIDI").performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("platform-1").assertTextContains("리디")
            url?.let { compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement(it) }
            compose
                .onNodeWithTag("unit-volume-1")
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
                .assertIsSelected()
            compose.onNodeWithTag("range-start-2").performScrollTo().performTextReplacement(range.first.toString())
            compose.onNodeWithTag("range-end-2").performScrollTo().performTextReplacement(range.last.toString())
        }
        val save = hasTestTag("registerBook") and isEnabled()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(save).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(save).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        awaitCard(title)
    }

    private fun openCard(title: String) {
        awaitCard(title)
        compose.onNodeWithContentDescription(title, substring = true).performClick()
    }

    private fun openMergePicker(query: String) {
        selectMenu("다른 작품과 합치기")
        awaitText("현재 작품")
        compose.onNodeWithTag("workMergeList").performScrollToNode(hasTestTag("workMergeSearch"))
        compose.onNodeWithTag("workMergeSearch").performTextReplacement(query)
    }

    private fun searchTarget() {
        openMergePicker(target)
        val candidate = hasText(target) and !hasTestTag("workMergeSearch")
        compose.onNodeWithTag("workMergeList").performScrollToNode(candidate)
        compose.onNode(candidate).performScrollTo().performClick()
        awaitText("남길 작품 정보")
        mergeText("남길 작품 정보").assertIsDisplayed()
    }

    private fun selectMenu(label: String) {
        val menu = hasContentDescription("더보기") and isEnabled()
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            compose.onAllNodes(menu).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(menu).performClick()
        awaitText(label)
        compose.onNodeWithText(label).performClick()
    }

    private fun mergeText(text: String) =
        compose.onNodeWithTag("workMergeList").let { list ->
            list.performScrollToNode(hasText(text))
            compose.onNodeWithText(text).performScrollTo()
        }

    private fun awaitText(text: String) {
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    private fun awaitCard(title: String) {
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            compose.onAllNodesWithContentDescription(title, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
