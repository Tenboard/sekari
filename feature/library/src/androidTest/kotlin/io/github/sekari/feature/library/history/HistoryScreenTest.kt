package io.github.sekari.feature.library.history

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.di.MetadataModule
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.data.repository.ReadingHistoryRepository
import io.github.sekari.feature.library.registration.TestCoverRepository
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class HistoryScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = InMemoryLibrary(context)
    private val coverFiles = mutableListOf<File>()

    // Hold the actual Room result until the test has inspected the preceding screen.
    private val delivery = Mutex(locked = true)
    private val roomRead = Channel<Unit>(Channel.CONFLATED)
    private val gatedHistory = object : ReadingHistoryRepository by library.history {
        override fun observeLatestVisitPerWork() =
            library.history.observeLatestVisitPerWork().onEach {
                roomRead.trySend(Unit)
                delivery.withLock { }
            }
    }
    private val listModel = HistoryListViewModel(gatedHistory)
    private val model = HistoryViewModel(
        library.history,
        TestCoverRepository(CoverStorage(context)),
        NaverSeriesLinkRepository(MetadataModule.provideHtmlFetcher()),
    )

    @After
    fun close() {
        listModel.viewModelScope.cancel()
        model.viewModelScope.cancel()
        library.close()
        coverFiles.forEach(File::delete)
    }

    private fun showHistory(onOpen: (ReadingHistoryEntry) -> Unit = {}) {
        compose.setContent {
            SekariTheme(darkTheme = false) {
                val state by listModel.state.collectAsStateWithLifecycle()
                val snackbar = remember { SnackbarHostState() }
                val scope = rememberCoroutineScope()
                Box(modifier = Modifier.width(320.dp)) {
                    HistoryContent(
                        state = state,
                        model = model,
                        scaffold = { _, content -> content(PaddingValues(0.dp)) },
                        onMessage = { message -> scope.launch { snackbar.showSnackbar(message = message) } },
                        cancelOpening = {},
                        onOpen = onOpen,
                    )
                    SnackbarHost(
                        hostState = snackbar,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }

    private fun awaitRoomRead() {
        runBlocking { withTimeout(5.seconds) { roomRead.receive() } }
    }

    private fun seedVisit(
        title: String,
        number: Long,
        coverFileName: String? = null,
        openedAt: Long = number,
    ): ReadingHistoryEntry =
        runBlocking {
            val ridi = "https://ridibooks.com/books/$number"
            val series = "https://series.naver.com/comic/detail.series?productNo=$number"
            val workId = library.repository.saveNewWork(
                NewWorkRequest(
                    title = title,
                    kind = "COMIC",
                    coverFileName = coverFileName,
                    items = listOf(
                        NewWorkItem(Platform.RIDI, EditionUnit.VOLUME, ridi, ranges = listOf(3L..7L)),
                        NewWorkItem(Platform.NAVER_SERIES, EditionUnit.EPISODE, series, ranges = listOf(10L..12L)),
                    ),
                ),
            )
            ReadingHistoryEntry(
                workId = workId,
                title = title,
                coverFileName = coverFileName,
                platform = Platform.RIDI.name,
                url = ridi,
                selectionLabel = "3~7권",
                openedAt = openedAt,
                openOrder = number,
            ).also { library.history.record(it) }
        }

    private fun storedVisits() =
        runBlocking {
            library.history
                .observeLatestVisitPerWork()
                .first()
                .map { it.entry }
        }

    private fun newWork(title: String) = runBlocking { library.repository.saveNewWork(NewWorkRequest(title = title, kind = "COMIC")) }

    private fun shelfDetail(visit: ReadingHistoryEntry) =
        runBlocking { requireNotNull(library.repository.observeWorkDetail(visit.workId).first()) }

    private fun dialogText(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun saveTestCover(color: Int): String {
        val file = requireNotNull(model.savedCoverFile("${UUID.randomUUID()}.png"))
        coverFiles.add(file)
        file.parentFile?.mkdirs()
        val bitmap = Bitmap.createBitmap(8, 12, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        return file.name
    }

    private fun assertDialogCover(
        visit: ReadingHistoryEntry,
        color: Int,
    ) {
        val cover = compose.onNode(hasTestTag("historyDeletionCover-${visit.workId}") and hasAnyAncestor(isDialog()))
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            val image = cover.assertIsDisplayed().captureToImage().asAndroidBitmap()
            image.getPixel(image.width / 2, image.height / 2) == color
        }
    }

    @Test
    fun trashOffersCancelThenDeletesOnlyThatHistoryAndKeepsTheWholeShelfDetail() {
        val keep = seedVisit("남길 작품", 10)
        val target = seedVisit("지울 기록의 작품", 20)
        val before = shelfDetail(target)
        val visits = storedVisits()
        val opened = mutableListOf<ReadingHistoryEntry>()
        delivery.unlock()
        showHistory { opened.add(it) }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(target.title).fetchSemanticsNodes().isNotEmpty() }
        val trash = compose.onNodeWithContentDescription("${target.title} 기록 삭제")
        trash.performTouchInput { click() }
        dialogText(target.title).assertIsDisplayed()
        compose.onNodeWithTag("historyDeletionCover-${target.workId}").assertIsDisplayed()
        dialogText("리디 · 3~7권").assertIsDisplayed()
        dialogText("취소").performClick()
        assertEquals(visits, storedVisits())
        assertTrue(opened.isEmpty())
        compose.onNodeWithTag("history-${target.workId}").performClick()
        assertEquals(listOf(target), opened)
        trash.performClick()
        dialogText("기록 삭제").performClick()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(target.title).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText(keep.title).assertIsDisplayed()
        assertEquals(listOf(keep), storedVisits())
        assertEquals(before, shelfDetail(target))
    }

    @Test
    fun longPressSelectsWorksCancelKeepsTheSelectionAndDeletingTheLastRecordShowsEmptyState() {
        val kept = seedVisit("남길 작품", 11)
        val second = seedVisit("두 번째 작품", 22, saveTestCover(Color.BLUE))
        val first = seedVisit("첫 작품", 33, saveTestCover(Color.RED))
        val before = listOf(first, second, kept).map(::shelfDetail)
        delivery.unlock()
        showHistory { error("선택 중에는 플랫폼 링크를 열면 안 됩니다.") }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(first.title).fetchSemanticsNodes().isNotEmpty() }
        val firstRow = compose.onNodeWithTag("history-${first.workId}")
        val secondRow = compose.onNodeWithTag("history-${second.workId}")
        firstRow.performTouchInput { longClick() }
        firstRow.assertIsOn()
        secondRow.assertIsOff().performClick()
        compose.onNodeWithText("2개 선택").assertIsDisplayed()
        compose.onNodeWithContentDescription("${first.title} 기록 삭제").assertDoesNotExist()
        compose.onNodeWithText("삭제").performClick()
        dialogText(first.title).assertIsDisplayed()
        dialogText(second.title).assertIsDisplayed()
        assertDialogCover(first, Color.RED)
        assertDialogCover(second, Color.BLUE)
        dialogText("취소").performClick()
        firstRow.assertIsOn()
        secondRow.assertIsOn()
        assertEquals(listOf(first, second, kept), storedVisits())
        compose.onNodeWithText("삭제").performClick()
        dialogText("기록 삭제").performClick()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(first.title).fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf(kept), storedVisits())
        compose.onNodeWithText("2개 선택").assertDoesNotExist()
        compose.onNodeWithContentDescription("${kept.title} 기록 삭제").performClick()
        dialogText("기록 삭제").performClick()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText("아직 기록이 없어요").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("아직 기록이 없어요").assertIsDisplayed()
        compose.onNodeWithTag("historySkeleton").assertDoesNotExist()
        assertTrue(storedVisits().isEmpty())
        assertEquals(before, listOf(first, second, kept).map(::shelfDetail))
    }

    @Test
    fun oneChangedVisitPreservesTheWholeSelectionAndShowsWhyDeletionStopped() {
        val first = seedVisit("첫 번째 작품", 20)
        val second = seedVisit("두 번째 작품", 10)
        delivery.unlock()
        showHistory()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(first.title).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("history-${first.workId}").performTouchInput { longClick() }
        compose.onNodeWithTag("history-${second.workId}").performClick()
        compose.onNodeWithText("삭제").performClick()
        dialogText("선택한 기록 2건을 삭제할까요?").assertIsDisplayed()
        dialogText(first.title).assertIsDisplayed()
        dialogText(second.title).assertIsDisplayed()

        // Keep the old Room result on screen. Even equal timestamps can refer to different selections.
        val updated = second.copy(selectionLabel = "4권", openOrder = first.openOrder + 1)
        runBlocking {
            delivery.lock()
            library.history.record(updated)
        }
        compose.onAllNodes(hasText("리디 · 3~7권") and hasAnyAncestor(isDialog())).assertCountEquals(2)
        dialogText("기록 삭제").performClick()
        val notice = "기록이 변경되어 삭제하지 않았어요."
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(notice).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(notice).assertIsDisplayed()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("2개 선택").assertDoesNotExist()
        assertEquals(listOf(updated, first), storedVisits())

        delivery.unlock()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText("리디 · 4권").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("${second.title} 기록 삭제").performClick()
        dialogText("리디 · 4권").assertIsDisplayed()
        dialogText("기록 삭제").performClick()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(second.title).fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf(first), storedVisits())
    }

    private fun assertFirstLoad() {
        awaitRoomRead()
        compose
            .onNodeWithTag("historySkeleton")
            .assertIsDisplayed()
            .assertContentDescriptionEquals("기록 불러오는 중")
            .assertHasNoClickAction()
        compose.onNodeWithText("아직 기록이 없어요").assertDoesNotExist()
        compose.onNodeWithText("오늘").assertDoesNotExist()
    }

    @Test
    fun reopeningAfterTheClockRollsBackKeepsTheVisitWhenItsOldRowIsDeleted() {
        val future = System.currentTimeMillis() + 2.days.inWholeMilliseconds
        val original = seedVisit("다시 연 작품", 1, openedAt = future)
        val reopened = CompletableDeferred<Boolean>()
        delivery.unlock()
        showHistory { visit -> model.viewModelScope.launch { reopened.complete(model.recordReopen(visit)) } }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(original.title).fetchSemanticsNodes().isNotEmpty() }
        // Keep the old row visible while its link opens and the user confirms deletion.
        runBlocking { delivery.lock() }
        compose.onNodeWithTag("history-${original.workId}").performClick()
        compose.onNodeWithContentDescription("${original.title} 기록 삭제").performClick()
        dialogText("기록 삭제").performClick()

        val notice = "기록이 변경되어 삭제하지 않았어요."
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(notice).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(notice).assertIsDisplayed()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertTrue(runBlocking { withTimeout(5.seconds) { reopened.await() } })

        val current = storedVisits().single()
        assertTrue(current.openOrder > original.openOrder)
        assertTrue(current.openedAt < original.openedAt)
        assertEquals(original.copy(openOrder = current.openOrder, openedAt = current.openedAt), current)
        delivery.unlock()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText("오늘").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("history-${original.workId}").assertIsDisplayed()
    }

    @Test
    fun aRepeatedCalendarDayDoesNotMoveAnOlderWorkAheadOfAMoreRecentLaunch() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todayAtNoon = today
            .atTime(12, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
        val yesterdayAtNoon = today
            .minusDays(1)
            .atTime(12, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
        val first = seedVisit("처음 연 작품", 1, openedAt = todayAtNoon)
        val second = seedVisit("두 번째 작품", 2, openedAt = yesterdayAtNoon)
        val third = seedVisit("마지막에 연 작품", 3, openedAt = todayAtNoon)
        showHistory()
        assertFirstLoad()
        delivery.unlock()

        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText(third.title).fetchSemanticsNodes().isNotEmpty() }
        val list = compose.onNodeWithTag("historyList")
        val indexOf = list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey]
        assertEquals(listOf(2, 4, 6), listOf(third, second, first).map { indexOf(it.workId) })
    }

    @Test
    fun firstEmptyRoomResultReplacesSkeletonThenShowsOneRowPerWorkInLocalDateOrder() {
        showHistory()
        assertFirstLoad()
        delivery.unlock()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText("아직 기록이 없어요").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("historySkeleton").assertDoesNotExist()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val olderDate = today.minusDays(3)
        val title = "이 제목은 휴대폰 너비에서 두 줄을 넘어갈 만큼 깁니다 ".repeat(4).trimEnd()
        val ridi = ReadingHistoryEntry(
            workId = newWork(title),
            title = title,
            platform = "RIDI",
            url = "https://ridibooks.com/books/10",
            selectionLabel = "3권",
            openOrder = 3,
            openedAt = today
                .atTime(0, 5)
                .atZone(zone)
                .toInstant()
                .toEpochMilli(),
        )
        val series = ridi.copy(
            workId = newWork(title),
            platform = "NAVER_SERIES",
            url = "https://series.naver.com/comic/detail.series?productNo=30",
            selectionLabel = "12화",
            openOrder = 2,
            openedAt = today
                .minusDays(1)
                .atTime(23, 55)
                .atZone(zone)
                .toInstant()
                .toEpochMilli(),
        )
        val older = ridi.copy(
            workId = newWork(title),
            selectionLabel = null,
            openOrder = 1,
            openedAt = olderDate.atStartOfDay(zone).toInstant().toEpochMilli(),
        )
        val range = ridi.copy(selectionLabel = "1~3권", openOrder = 4)
        runBlocking {
            for (entry in listOf(older, ridi, series, range, series.copy(workId = ridi.workId))) library.history.record(entry)
        }
        val list = compose.onNodeWithTag("historyList")
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText("리디 · 1~3권").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("아직 기록이 없어요").assertDoesNotExist()
        compose.onNodeWithTag("historySkeleton").assertDoesNotExist()
        val indexOf = list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey]
        val visits = listOf(range, series, older)
        assertEquals(listOf(2, 4, 6), visits.map { indexOf(it.workId) })
        val labels = listOf("리디 · 1~3권", "네이버 시리즈 · 12화", "리디")
        val times = listOf("오전 12:05", "오후 11:55", "오전 12:00")
        visits.forEachIndexed { index, entry ->
            val tag = "history-${entry.workId}"
            list.performScrollToNode(hasTestTag(tag))
            compose.onNodeWithTag(tag).assertTextContains(labels[index]).assertTextContains(times[index])
        }
        val oldLabel = olderDate.format(DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN))
        for (label in listOf("오늘", "어제", oldLabel)) list.performScrollToNode(hasText(label))
        val newest = hasTestTag("history-${range.workId}")
        list.performScrollToNode(newest)
        compose
            .onNode(hasText(title) and hasAnyAncestor(newest), useUnmergedTree = true)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayouts ->
                val layouts = mutableListOf<TextLayoutResult>()
                assertTrue(getLayouts(layouts))
                assertEquals(2, layouts.single().lineCount)
                assertTrue(layouts.single().isLineEllipsized(1))
            }
    }

    @Test
    fun latestOpenMovesTheWorkToTodayAndAWorkLinkClearsTheEpisodeLabel() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val visit = ReadingHistoryEntry(
            workId = newWork("이미 열어 본 작품"),
            title = "이미 열어 본 작품",
            openOrder = 1,
            platform = "NAVER_SERIES",
            url = "https://series.naver.com/comic/detail.series?productNo=30",
            selectionLabel = "12화",
            openedAt = today
                .minusDays(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli(),
        )
        val latest = visit.copy(
            platform = "RIDI",
            openOrder = 2,
            url = "https://ridibooks.com/books/10",
            selectionLabel = "3권",
            openedAt = today.atStartOfDay(zone).toInstant().toEpochMilli(),
        )
        runBlocking { library.history.record(visit) }
        var opened: ReadingHistoryEntry? = null
        showHistory { opened = it }
        assertFirstLoad()
        delivery.unlock()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText("네이버 시리즈 · 12화").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("어제").assertIsDisplayed()
        compose.onNodeWithTag("historySkeleton").assertDoesNotExist()

        runBlocking {
            delivery.lock()
            library.history.record(latest)
        }
        awaitRoomRead()
        compose.onNodeWithText("네이버 시리즈 · 12화").assertIsDisplayed()
        compose.onNodeWithText("리디 · 3권").assertDoesNotExist()
        compose.onNodeWithTag("historySkeleton").assertDoesNotExist()
        delivery.unlock()
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText("리디 · 3권").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("어제").assertDoesNotExist()
        compose.onNodeWithText("네이버 시리즈 · 12화").assertDoesNotExist()
        compose.onNodeWithText("오늘").assertIsDisplayed()
        compose.onAllNodesWithText(visit.title).assertCountEquals(1)
        compose.onNodeWithTag("history-${visit.workId}").performClick()
        assertEquals(latest, opened)

        val platformOnly = latest.copy(url = "https://ridibooks.com/books/11", selectionLabel = null, openOrder = 3)
        runBlocking { library.history.record(platformOnly) }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText("리디").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("리디 · 3권").assertDoesNotExist()
        compose.onNodeWithTag("history-${visit.workId}").performClick()
        assertEquals(platformOnly, opened)
        compose.onNodeWithTag("historySkeleton").assertDoesNotExist()
    }
}
