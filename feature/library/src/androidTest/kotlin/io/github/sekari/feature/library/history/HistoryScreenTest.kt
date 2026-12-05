package io.github.sekari.feature.library.history

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.di.MetadataModule
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.data.repository.ReadingHistoryRepository
import io.github.sekari.feature.library.registration.TestCoverRepository
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.onEach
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
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class HistoryScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = InMemoryLibrary(context)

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
    private val model = HistoryViewModel(
        gatedHistory,
        TestCoverRepository(CoverStorage(context)),
        NaverSeriesLinkRepository(MetadataModule.provideHtmlFetcher()),
    )

    @After
    fun close() {
        model.viewModelScope.cancel()
        library.close()
    }

    private fun showHistory(onOpen: (ReadingHistoryEntry) -> Unit = {}) {
        compose.setContent {
            val state by model.state.collectAsStateWithLifecycle()
            SekariTheme(darkTheme = false) {
                Box(modifier = Modifier.width(320.dp)) {
                    HistoryScreen(
                        state = state,
                        padding = PaddingValues(0.dp),
                        savedCoverFile = model::savedCoverFile,
                        onOpen = onOpen,
                    )
                }
            }
        }
    }

    private fun awaitRoomRead() {
        runBlocking { withTimeout(5.seconds) { roomRead.receive() } }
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
            workId = 9,
            title = title,
            platform = "RIDI",
            url = "https://ridibooks.com/books/10",
            selectionLabel = "3권",
            openedAt = today
                .atTime(0, 5)
                .atZone(zone)
                .toInstant()
                .toEpochMilli(),
        )
        val series = ridi.copy(
            workId = 10,
            platform = "NAVER_SERIES",
            url = "https://series.naver.com/comic/detail.series?productNo=30",
            selectionLabel = "12화",
            openedAt = today
                .minusDays(1)
                .atTime(23, 55)
                .atZone(zone)
                .toInstant()
                .toEpochMilli(),
        )
        val older = ridi.copy(workId = 11, selectionLabel = null, openedAt = olderDate.atStartOfDay(zone).toInstant().toEpochMilli())
        val range = ridi.copy(selectionLabel = "1~3권")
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
            workId = 3,
            title = "이미 열어 본 작품",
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

        val platformOnly = latest.copy(url = "https://ridibooks.com/books/11", selectionLabel = null)
        runBlocking { library.history.record(platformOnly) }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodesWithText("리디").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("리디 · 3권").assertDoesNotExist()
        compose.onNodeWithTag("history-${visit.workId}").performClick()
        assertEquals(platformOnly, opened)
        compose.onNodeWithTag("historySkeleton").assertDoesNotExist()
    }
}
