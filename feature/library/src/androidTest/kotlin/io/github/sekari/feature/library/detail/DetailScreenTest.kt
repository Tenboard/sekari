package io.github.sekari.feature.library.detail

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.WorkInfoEdit
import io.github.sekari.domain.model.HoldingGrouping
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryHoldingRange
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryUnitHoldings
import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.feature.library.ShareRejectionQueue
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class DetailScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val unexpectedSeriesLookup: suspend (String) -> String? = { error("Unexpected Series content lookup") }
    private val unexpectedWorkUpdate: (WorkInfoEdit, Uri?) -> Unit = { _, _ -> error("Unexpected work update") }
    private val unexpectedRangeSave: (Long, Long, LongRange) -> Unit = { _, _, _ -> error("Unexpected range save") }
    private val unexpectedPlatformSave: (LibraryHoldingUnit?, Platform, String, LongRange?) -> Unit =
        { _, _, _, _ -> error("Unexpected platform save") }

    private fun detailText(text: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("detailList").performScrollToNode(hasText(text))
        return compose.onNodeWithText(text)
    }

    @Test
    fun restoringDetailShowsTheShareQueuedBehindItsGroupingErrorOnce() {
        val rejections = ShareRejectionQueue()
        val reason = "공유한 내용이 비어 있어요. 링크나 공유 문구를 확인해 주세요."
        val groupingMessage = "묶음 정렬을 저장하지 못했어요."
        var groupingError by mutableStateOf<String?>(groupingMessage)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DetailScreen(
                state = DetailState.Ready(LibraryWorkDetail(LibraryCardSummary(1, "기존 작품", "COMIC"), null, emptyList())),
                savedCoverFile = { null },
                onClose = {},
                onUpdateWorkInfo = unexpectedWorkUpdate,
                onAddPlatform = unexpectedPlatformSave,
                onAddRange = unexpectedRangeSave,
                onOpenLink = { _, _ -> false },
                groupingError = groupingError,
                onClearGroupingError = { groupingError = null },
                shareRejections = rejections,
            )
        }
        compose.onNodeWithText(groupingMessage).assertIsDisplayed()
        compose.runOnIdle { rejections.add(reason) }
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            compose.runOnUiThread { rejections.pendingReasons().isEmpty() }
        }
        compose.onNodeWithText(groupingMessage).assertIsDisplayed()
        compose.onNodeWithText(reason).assertDoesNotExist()

        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            compose.onAllNodes(hasText(reason)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(reason).assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(reason).assertDoesNotExist()
    }

    @Test
    fun restoredEditorWaitsForWorkDataAndShowsIdenticalRejectionsOncePerShare() {
        val ready = DetailState.Ready(LibraryWorkDetail(LibraryCardSummary(1, "기존 작품", "COMIC"), null, emptyList()))
        var workState = mutableStateOf<DetailState>(ready)
        val incoming = ShareRejectionQueue()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            val state by remember { workState }
            DetailScreen(
                state = state,
                savedCoverFile = { null },
                onClose = { error("Unexpected navigation") },
                onUpdateWorkInfo = unexpectedWorkUpdate,
                onAddPlatform = unexpectedPlatformSave,
                onAddRange = unexpectedRangeSave,
                onOpenLink = { _, _ -> false },
                shareRejections = incoming,
            )
        }
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("플랫폼 추가").performClick()
        val link = "https://ridibooks.com/books/11"
        val field = compose.onNodeWithTag("detailPlatformLink")
        field.performTextReplacement(link)
        val blank = "공유한 내용이 비어 있어요."
        val tooLong = "공유 내용이 너무 길어요."

        fun assertNoticeInDialog(message: String) {
            val notice = hasText(message) and hasAnyAncestor(isDialog())
            compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.onAllNodes(notice).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(notice).assertIsDisplayed()
        }

        compose.runOnIdle {
            incoming.add(blank)
            incoming.add(blank)
            incoming.add(tooLong)
        }
        assertNoticeInDialog(blank)
        compose.onNodeWithText(tooLong).assertDoesNotExist()

        workState = mutableStateOf(DetailState.Loading)
        restoration.emulateSavedInstanceStateRestore()
        val window = compose.activity.window.decorView
        compose.waitUntil(5.seconds.inWholeMilliseconds) { compose.runOnUiThread { window.hasWindowFocus() } }
        compose.onNodeWithContentDescription("작품 정보 불러오는 중").assertIsDisplayed()
        compose.onNodeWithText(blank).assertDoesNotExist()
        compose.onNodeWithText(tooLong).assertDoesNotExist()
        compose.runOnIdle { workState.value = ready }
        assertNoticeInDialog(blank)
        field.assertTextContains(link)

        restoration.emulateSavedInstanceStateRestore()
        assertNoticeInDialog(tooLong)
        compose.onNodeWithText(blank).assertDoesNotExist()
        restoration.emulateSavedInstanceStateRestore()
        field.assertTextContains(link)
        compose.onNodeWithText(blank).assertDoesNotExist()
        compose.onNodeWithText(tooLong).assertDoesNotExist()
    }

    @Test
    fun incomingShareKeepsWorkEditsAndWaitsForTheirSave() {
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "기존 작품", "COMIC"), null, emptyList())
        var incoming by mutableStateOf(false)
        var saveState by mutableStateOf<DetailSaveState>(DetailSaveState.Idle)
        var opened = 0
        compose.setContent {
            DetailScreen(
                state = DetailState.Ready(detail),
                savedCoverFile = { null },
                onClose = {
                    opened++
                    incoming = false
                },
                onUpdateWorkInfo = { _, _ -> saveState = DetailSaveState.Saving(DetailEdit.WORK_INFO) },
                onAddPlatform = unexpectedPlatformSave,
                onAddRange = unexpectedRangeSave,
                onOpenLink = { _, _ -> error("Unexpected link open") },
                saveState = saveState,
                onClearSaveResult = { saveState = DetailSaveState.Idle },
                hasIncomingShare = incoming,
                onKeepCurrentDraft = { incoming = false },
            )
        }
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("작품 정보 수정").performClick()
        compose.onNodeWithTag("editWorkTitle").performTextReplacement("수정 중인 제목")
        compose.runOnIdle { incoming = true }
        compose.onNodeWithText("계속 작성").performClick()
        compose.onNodeWithTag("editWorkTitle").assertTextContains("수정 중인 제목")

        compose.onNodeWithText("저장").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(DetailSaveState.Saving(DetailEdit.WORK_INFO), saveState)
            incoming = true
        }
        compose.onNodeWithText("버리고 열기").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, opened)
            saveState = DetailSaveState.Saved(DetailEdit.WORK_INFO)
        }
        compose.waitUntil(5_000) { opened == 1 }
        compose.onNodeWithTag("editWorkTitle").assertDoesNotExist()
    }

    @Test
    fun showsFourRowsBesideTheSavedCoverAndCountsOverlappingHoldingsOnce() {
        val summary = LibraryCardSummary(7, "별을 따라 걷는 밤", "COMIC", "cover.png")
        val volumeUrl = "https://link.ridi.com/volumes?keep=a%2Fb+Z#Part"
        val episodeUrl = "https://ridi.com/episodes"
        val detail = LibraryWorkDetail(
            summary = summary,
            authorDisplay = "한여름 글 · 은하 그림",
            unitHoldings = listOf(
                LibraryUnitHoldings(
                    id = 8,
                    unit = LibraryHoldingUnit.EPISODE,
                    holdingsByPlatform = mapOf(
                        "RIDI" to listOf(LibraryPlatformHolding(3, episodeUrl, null, listOf(LibraryHoldingRange(13, 1L..30L)))),
                    ),
                ),
                LibraryUnitHoldings(
                    id = 9,
                    unit = LibraryHoldingUnit.VOLUME,
                    holdingsByPlatform = mapOf(
                        "RIDI" to listOf(
                            LibraryPlatformHolding(1, volumeUrl, "https://ridibooks.com/books/1", listOf(LibraryHoldingRange(11, 1L..10L))),
                        ),
                        "NAVER_SERIES" to listOf(LibraryPlatformHolding(2, null, null, listOf(LibraryHoldingRange(12, 1L..3L)))),
                    ),
                ),
            ),
        )
        var requestedFile: String? = null
        var closed = false
        val openedUrls = mutableListOf<String>()
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 720.dp))) {
                SekariTheme(darkTheme = false) {
                    DetailScreen(
                        state = DetailState.Ready(detail),
                        grouping = HoldingGrouping.PLATFORM,
                        savedCoverFile = {
                            requestedFile = it
                            null
                        },
                        onClose = { closed = true },
                        onUpdateWorkInfo = unexpectedWorkUpdate,
                        onAddPlatform = unexpectedPlatformSave,
                        onAddRange = unexpectedRangeSave,
                        onOpenLink = { _, url -> openedUrls.add(url) },
                    )
                }
            }
        }

        val rows = listOf(summary.title, "한여름 글 · 은하 그림", "만화 · 단행본", "총 10권 보유").map { text ->
            compose.onNodeWithText(text).assertIsDisplayed().getUnclippedBoundsInRoot()
        }
        assertTrue(rows.zipWithNext().all { (above, below) -> above.bottom <= below.top && above.left == below.left })
        val groupingBounds = compose.onNodeWithText("묶음 기준 · 플랫폼별").assertHasClickAction().getUnclippedBoundsInRoot()
        assertEquals(rows.last().left, groupingBounds.left)
        assertTrue(rows.last().bottom <= groupingBounds.top)
        assertGroupingAtCoverBottom("묶음 기준 · 플랫폼별")
        compose.onNodeWithText("묶음 기준 · 플랫폼별").performTouchInput {
            click(Offset(centerX, bottom + 6.dp.toPx()))
        }
        compose.onNodeWithText("닫기").performClick()
        compose.onNodeWithText("단행본").assertIsSelected()
        detailText("1~3권").assertIsDisplayed()
        compose.onNodeWithText(volumeUrl).assertDoesNotExist()
        compose.onNodeWithText(episodeUrl).assertDoesNotExist()
        detailText("1~10권").performClick()
        compose.onNodeWithText("열 링크 선택").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(volumeUrl), openedUrls) }

        detailText("연재")
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("총 30화 보유").assertIsDisplayed()
        detailText("1~30화").assertIsDisplayed()
        compose.onNodeWithText(episodeUrl).assertDoesNotExist()
        compose.onNodeWithText(volumeUrl).assertDoesNotExist()
        compose.onNodeWithText("1~10권").assertDoesNotExist()
        detailText("리디").performClick()
        compose.runOnIdle { assertEquals(listOf(volumeUrl, episodeUrl), openedUrls) }

        detailText("단행본")
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("총 10권 보유").assertIsDisplayed()
        compose.onNodeWithContentDescription("뒤로 가기").performClick()
        compose.runOnIdle {
            assertEquals("cover.png", requestedFile)
            assertTrue(closed)
        }
    }

    @Test
    fun compactDetailAlignsGroupingWithTheCoverWhenTheTitleAndAuthorWrap() {
        val title = "긴 제목이 여러 줄에 걸쳐 표시되는 작품"
        val author = "한여름 글 · 은하 그림 · 겨울 채색"
        val detail = LibraryWorkDetail(LibraryCardSummary(7, title, "COMIC"), author, emptyList())
        compose.setContent {
            DeviceConfigurationOverride(
                override = DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 720.dp)) then DeviceConfigurationOverride.FontScale(1.8f),
            ) {
                DetailScreen(
                    state = DetailState.Ready(detail),
                    savedCoverFile = { null },
                    onClose = {},
                    onUpdateWorkInfo = unexpectedWorkUpdate,
                    onAddPlatform = unexpectedPlatformSave,
                    onAddRange = unexpectedRangeSave,
                    onOpenLink = { _, _ -> false },
                )
            }
        }
        val rows = listOf(title, author, "만화", "보유 범위 미입력", "묶음 기준 · 범위별").map {
            compose.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot()
        }
        assertTrue(rows.zipWithNext().all { (above, below) -> above.bottom <= below.top })
        assertGroupingAtCoverBottom("묶음 기준 · 범위별")
        compose.onNodeWithText("묶음 기준 · 범위별").performClick()
        compose.onNodeWithText("범위별 묶음").assertIsDisplayed()
    }

    private fun assertGroupingAtCoverBottom(label: String) {
        val cover = compose.onNodeWithTag("detailCover").getUnclippedBoundsInRoot()
        val text = compose.onNodeWithText(label, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(cover.bottom.value, text.bottom.value, 0.5f)
        val button = compose.onNodeWithText(label).assertHasClickAction()
        val visual = button.getUnclippedBoundsInRoot()
        assertEquals(text.top, visual.top)
        assertEquals(text.bottom, visual.bottom)
        val node = button.fetchSemanticsNode()
        assertTrue(node.touchBoundsInRoot.height >= with(node.layoutInfo.density) { 48.dp.roundToPx() } - 1)
    }

    @Test
    fun unfoldedDetailKeepsTitleBesideTheHoldingsWhenScrollingAndSwitchingUnits() {
        val numbers = (1L..35L).map { LibraryHoldingRange(it, (it * 2)..(it * 2)) }
        val link = LibraryPlatformHolding(1, "https://ridibooks.com/books/1", null, numbers)
        val volume = LibraryUnitHoldings(1, LibraryHoldingUnit.VOLUME, mapOf("RIDI" to listOf(link)))
        val episode = volume.copy(id = 2, unit = LibraryHoldingUnit.EPISODE)
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "별이 내리는 역", "LIGHT_NOVEL"), "서이안", listOf(volume, episode))
        var state by mutableStateOf<DetailState>(DetailState.Loading)
        var grouping by mutableStateOf(HoldingGrouping.RANGE)
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(744.dp, 620.dp))) {
                DetailScreen(
                    state = state,
                    grouping = grouping,
                    onGroupingChange = { grouping = it },
                    savedCoverFile = { null },
                    onClose = {},
                    onUpdateWorkInfo = unexpectedWorkUpdate,
                    onAddPlatform = unexpectedPlatformSave,
                    onAddRange = unexpectedRangeSave,
                    onOpenLink = { _, _ -> error("Unexpected link open") },
                )
            }
        }
        compose.onNodeWithContentDescription("작품 정보 불러오는 중").assertIsDisplayed()
        compose.runOnIdle { state = DetailState.Ready(detail) }
        val title = compose.onNodeWithTag("detailHeaderTitle")
        val bounds = title.assertIsDisplayed().getUnclippedBoundsInRoot()
        compose.onNodeWithText("보유 범위").assertDoesNotExist()
        val count = compose.onNodeWithText("총 35권 보유").getUnclippedBoundsInRoot()
        val control = compose.onNodeWithText("묶음 기준 · 범위별")
        val groupingBounds = control.assertIsDisplayed().getUnclippedBoundsInRoot()
        assertEquals(count.left, groupingBounds.left)
        assertTrue(count.bottom <= groupingBounds.top)
        val list = compose.onNodeWithTag("detailList")
        val listLeft = list.getUnclippedBoundsInRoot().left
        assertTrue(bounds.right <= listLeft && count.right <= listLeft && groupingBounds.right <= listLeft)
        list.performScrollToNode(hasText("2권"))
        assertEquals(bounds, title.assertIsDisplayed().getUnclippedBoundsInRoot())
        compose.onNodeWithTag("detailTopBarTitle").assertDoesNotExist()
        compose.onNodeWithText("연재").performClick().assertIsSelected()
        compose.onNodeWithText("총 35화 보유").assertIsDisplayed()
        compose.onNodeWithText("70화").assertHasClickAction()
        compose.onNodeWithText(link.originalUrl!!).assertDoesNotExist()
        control.performTouchInput { click(Offset(centerX, -6.dp.toPx())) }
        compose.onNodeWithText("플랫폼별 묶음").performClick()
        compose.onNodeWithText("묶음 기준 · 플랫폼별").assertIsDisplayed()
        compose.onNodeWithText("리디").assertHasClickAction()
        compose.onNodeWithText("70화").assertDoesNotExist()
    }

    @Test
    fun restoringDetailAcrossWidthsKeepsEpisode96FirstBelowThePinnedTab() {
        val lastEpisode = 120L
        val link = LibraryPlatformHolding(1, "https://ridibooks.com/books/1", null, listOf(LibraryHoldingRange(1, 1L..lastEpisode)))
        val edition = LibraryUnitHoldings(1, LibraryHoldingUnit.EPISODE, mapOf("RIDI" to listOf(link)))
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "별이 내리는 역", "COMIC"), null, listOf(edition))
        val restoration = StateRestorationTester(compose)
        var widthOnRestore = 360.dp
        restoration.setContent {
            val width = remember { widthOnRestore }
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(width, 620.dp))) {
                DetailScreen(
                    state = DetailState.Ready(detail),
                    grouping = HoldingGrouping.INDIVIDUAL,
                    savedCoverFile = { null },
                    onClose = {},
                    onUpdateWorkInfo = unexpectedWorkUpdate,
                    onAddPlatform = unexpectedPlatformSave,
                    onAddRange = unexpectedRangeSave,
                    onOpenLink = { _, _ -> error("Unexpected link open") },
                )
            }
        }

        val tab = compose.onNodeWithText("연재")
        val episode96 = compose.onNodeWithText("96화", useUnmergedTree = true)
        val episode95 = compose.onNodeWithText("95화", useUnmergedTree = true)

        fun episode96GapBelowTabDp(): Float {
            val tabBottom = tab.assertIsSelected().getUnclippedBoundsInRoot().bottom
            val episodeTop = episode96.assertIsDisplayed().getUnclippedBoundsInRoot().top
            val rowHeight = episode95.getUnclippedBoundsInRoot().top - episodeTop
            val gap = episodeTop - tabBottom
            assertTrue("96화가 탭 아래 첫 회차여야 합니다. 탭과의 간격: $gap", gap >= 0.dp && gap < rowHeight)
            val rowBottom = compose.onNodeWithText("96화").getUnclippedBoundsInRoot().bottom
            val nextRowTop = compose.onNodeWithText("95화").getUnclippedBoundsInRoot().top
            assertEquals("보유 행 사이의 간격(dp)", 4f, (nextRowTop - rowBottom).value, 0.5f)
            return gap.value
        }

        // The compact list starts with the work header and tabs. Place episode 97 behind the pinned tab.
        val indexOfEpisode97 = 2 + (lastEpisode - 97).toInt()
        compose.onNodeWithTag("detailList").performScrollToIndex(indexOfEpisode97)
        val compactGap = episode96GapBelowTabDp()

        widthOnRestore = 744.dp
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("detailHeaderTitle").assertIsDisplayed()
        assertEquals(compactGap, episode96GapBelowTabDp(), 1f)

        widthOnRestore = 360.dp
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("detailTopBarTitle").assertIsDisplayed()
        assertEquals(compactGap, episode96GapBelowTabDp(), 1f)
    }

    @Test
    fun switchesGroupingAndOffersOnlyLinksThatOwnTheSelectedNumbers() {
        val lowerVolumes = "https://ridibooks.com/books/10"
        val upperVolumes = "https://ridibooks.com/books/15"
        val sharedVolumes = "https://series.naver.com/comic/detail.series?productNo=11"
        val episodes = "https://page.kakao.com/content/22"
        val volume = LibraryUnitHoldings(
            1,
            LibraryHoldingUnit.VOLUME,
            mapOf(
                "RIDI" to listOf(
                    LibraryPlatformHolding(1, lowerVolumes, null, listOf(LibraryHoldingRange(11, 1L..10L))),
                    LibraryPlatformHolding(2, upperVolumes, null, listOf(LibraryHoldingRange(12, 12L..15L))),
                ),
                "NAVER_SERIES" to listOf(
                    LibraryPlatformHolding(
                        3,
                        sharedVolumes,
                        null,
                        listOf(LibraryHoldingRange(13, 2L..3L), LibraryHoldingRange(14, 11L..11L)),
                    ),
                ),
            ),
        )
        val episode = LibraryUnitHoldings(
            2,
            LibraryHoldingUnit.EPISODE,
            mapOf("KAKAO_PAGE" to listOf(LibraryPlatformHolding(4, episodes, null, listOf(LibraryHoldingRange(15, 1L..2L))))),
        )
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "같은 작품", "COMIC"), null, listOf(volume, episode))
        val opened = mutableListOf<Pair<String, String>>()
        compose.setContent {
            var grouping by remember { mutableStateOf(HoldingGrouping.RANGE) }
            DetailScreen(
                state = DetailState.Ready(detail),
                grouping = grouping,
                onGroupingChange = { grouping = it },
                savedCoverFile = { null },
                onClose = {},
                onUpdateWorkInfo = unexpectedWorkUpdate,
                onAddPlatform = unexpectedPlatformSave,
                onAddRange = unexpectedRangeSave,
                onOpenLink = { platform, url -> opened.add(platform to url) },
            )
        }

        compose.onNodeWithText("묶음 기준 · 범위별").performClick()
        compose.onNodeWithText("범위별 묶음").assertIsSelected()
        compose.onNodeWithText("플랫폼별 묶음").performClick()
        compose.onNodeWithText("묶음 기준 · 플랫폼별").assertIsDisplayed()
        detailText("리디").performClick()
        val inDialog = hasAnyAncestor(isDialog())
        compose.onNode(hasText(lowerVolumes) and inDialog).assertIsDisplayed()
        compose.onNode(hasText(upperVolumes) and inDialog).assertIsDisplayed()
        compose.onNode(hasText(sharedVolumes) and inDialog).assertDoesNotExist()
        compose.onNodeWithText("취소").performClick()

        openGrouping()
        compose.onNodeWithText("범위별 묶음").performClick()
        detailText("12~15권").performClick()
        detailText("2~3권").performClick()
        compose.onNode(hasText(lowerVolumes) and inDialog).assertIsDisplayed()
        compose.onNode(hasText(upperVolumes) and inDialog).assertDoesNotExist()
        compose.onNode(hasText(sharedVolumes) and inDialog).performClick()

        openGrouping()
        compose.onNodeWithText("권·화 개별 보기").performClick()
        detailText("11권").performClick()
        detailText("2권").performClick()
        compose.onNode(hasText(upperVolumes) and inDialog).assertDoesNotExist()
        compose.onNode(hasText(lowerVolumes) and inDialog).performClick()
        detailText("연재").performClick()
        detailText("2화").performClick()
        compose.onNodeWithText("2권").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    "RIDI" to upperVolumes,
                    "NAVER_SERIES" to sharedVolumes,
                    "NAVER_SERIES" to sharedVolumes,
                    "RIDI" to lowerVolumes,
                    "KAKAO_PAGE" to episodes,
                ),
                opened,
            )
        }
    }

    private fun openGrouping() {
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("묶음 정렬").performClick()
    }

    @Test
    fun compactLayoutShowsHoldingRowsDirectlyBelowTheTabs() {
        val holding = LibraryPlatformHolding(
            1,
            "https://ridibooks.com/books/7",
            null,
            listOf(LibraryHoldingRange(11, 1L..1L), LibraryHoldingRange(12, 3L..3L)),
        )
        val volume = LibraryUnitHoldings(1, LibraryHoldingUnit.VOLUME, mapOf("RIDI" to listOf(holding)))
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "작품", "COMIC"), null, listOf(volume))
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 720.dp))) {
                DetailScreen(
                    state = DetailState.Ready(detail),
                    grouping = HoldingGrouping.RANGE,
                    savedCoverFile = { null },
                    onClose = {},
                    onUpdateWorkInfo = unexpectedWorkUpdate,
                    onAddPlatform = unexpectedPlatformSave,
                    onAddRange = unexpectedRangeSave,
                    onOpenLink = { _, _ -> error("Unexpected link open") },
                )
            }
        }

        compose.onNodeWithText("보유 범위").assertDoesNotExist()
        val tab = compose.onNodeWithText("단행본").getUnclippedBoundsInRoot()
        val firstRow = compose.onNodeWithText("3권").getUnclippedBoundsInRoot()
        val secondRow = compose.onNodeWithText("1권").getUnclippedBoundsInRoot()
        assertEquals(16f, (firstRow.top - tab.bottom).value, 1f)
        assertEquals(4f, (secondRow.top - firstRow.bottom).value, 1f)
    }

    @Test
    fun movesTheWorkTitleToTheTopBarAndBackWhileTheHeaderRemainsVisible() {
        val title = "별이 쏟아지는 밤에 만난 작은 이야기"
        val author = "한여름 글"
        val holdings = List(64) { index ->
            val number = index.toLong() * 2 + 1
            LibraryPlatformHolding(number, null, null, listOf(LibraryHoldingRange(number, number..number)))
        }
        val volume = LibraryUnitHoldings(
            id = 1,
            unit = LibraryHoldingUnit.VOLUME,
            holdingsByPlatform = mapOf("RIDI" to holdings),
        )
        val detail = LibraryWorkDetail(LibraryCardSummary(1, title, "COMIC"), author, listOf(volume))
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 720.dp))) {
                DetailScreen(
                    state = DetailState.Ready(detail),
                    savedCoverFile = { null },
                    onClose = {},
                    onUpdateWorkInfo = unexpectedWorkUpdate,
                    onAddPlatform = unexpectedPlatformSave,
                    onAddRange = unexpectedRangeSave,
                    onOpenLink = { _, _ -> error("Unexpected link open") },
                )
            }
        }

        val bodyTitle = compose.onNodeWithTag("detailHeaderTitle")
        val topBarTitle = compose.onNodeWithTag("detailTopBarTitle")
        val initialBounds = bodyTitle.assertIsDisplayed().assertTextEquals(title).getUnclippedBoundsInRoot()
        val bodyX = bodyTitle.fetchSemanticsNode().positionInRoot.x
        topBarTitle.assertDoesNotExist()

        val list = compose.onNodeWithTag("detailList")
        val scrollDistance = with(list.fetchSemanticsNode().layoutInfo.density) { 40.dp.toPx() }
        val towardTopBar = titlePositionsDuringScroll(list, scrollDistance, "detailTopBarTitle")
        val topBarX = topBarTitle
            .assertIsDisplayed()
            .assertTextEquals(title)
            .fetchSemanticsNode()
            .positionInRoot.x
        bodyTitle.assertDoesNotExist()
        compose.onNodeWithText(author).assertIsDisplayed()
        assertTrue(
            "Expected title motion toward the top bar: $towardTopBar",
            towardTopBar.any { it > topBarX + 1f && it < bodyX - 1f },
        )

        val towardBody = titlePositionsDuringScroll(list, -scrollDistance, "detailHeaderTitle")
        assertEquals(initialBounds, bodyTitle.assertIsDisplayed().getUnclippedBoundsInRoot())
        topBarTitle.assertDoesNotExist()
        assertTrue(
            "Expected title motion toward the body: $towardBody",
            towardBody.any { it > topBarX + 1f && it < bodyX - 1f },
        )

        list.performScrollToIndex(2)
        bodyTitle.assertDoesNotExist()
        topBarTitle.assertIsDisplayed().assertTextEquals(title)
    }

    private fun titlePositionsDuringScroll(
        list: SemanticsNodeInteraction,
        distance: Float,
        destinationTag: String,
    ): List<Float> {
        val titleNodes = compose.onAllNodesWithTag(destinationTag)
        compose.mainClock.autoAdvance = false
        try {
            list.performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy ->
                assertTrue(scrollBy(0f, distance))
            }
            return buildList {
                repeat(24) {
                    compose.mainClock.advanceTimeBy(32)
                    val title = titleNodes.fetchSemanticsNodes().singleOrNull()
                    if (title != null) add(title.positionInRoot.x)
                }
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun keepsEditionTabsPinnedAndSwitchesEditionsAtTheEndOfALongList() {
        val url = "https://ridibooks.com/books/150"
        val episodes = LibraryUnitHoldings(
            1,
            LibraryHoldingUnit.EPISODE,
            mapOf("RIDI" to listOf(LibraryPlatformHolding(1, url, null, listOf(LibraryHoldingRange(11, 1L..150L))))),
        )
        val volume = LibraryUnitHoldings(
            2,
            LibraryHoldingUnit.VOLUME,
            mapOf("RIDI" to listOf(LibraryPlatformHolding(2, null, null, listOf(LibraryHoldingRange(12, 1L..1L))))),
        )
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "긴 연재", "COMIC"), null, listOf(volume, episodes))
        var openedUrl: String? = null
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 720.dp))) {
                DetailScreen(
                    state = DetailState.Ready(detail),
                    grouping = HoldingGrouping.INDIVIDUAL,
                    savedCoverFile = { null },
                    onClose = {},
                    onUpdateWorkInfo = unexpectedWorkUpdate,
                    onAddPlatform = unexpectedPlatformSave,
                    onAddRange = unexpectedRangeSave,
                    onOpenLink = { _, selected ->
                        openedUrl = selected
                        true
                    },
                )
            }
        }

        compose.onNodeWithText("긴 연재").assertIsDisplayed()
        val episodeTab = compose.onNodeWithText("연재")
        episodeTab.performClick().assertIsSelected()
        compose.onNodeWithText("1화").assertDoesNotExist()
        val list = compose.onNodeWithTag("detailList")
        list.performScrollToIndex(75)
        val pinnedTop = episodeTab.assertIsDisplayed().getUnclippedBoundsInRoot().top
        compose.onNodeWithTag("detailHeaderTitle").assertDoesNotExist()
        compose.onNodeWithTag("detailTopBarTitle").assertIsDisplayed().assertTextEquals("긴 연재")
        list.performScrollToIndex(150)
        detailText("1화").performClick()
        assertEquals(pinnedTop, episodeTab.assertIsDisplayed().getUnclippedBoundsInRoot().top)
        compose.onNodeWithTag("detailHeaderTitle").assertDoesNotExist()
        compose.onNodeWithTag("detailTopBarTitle").assertIsDisplayed().assertTextEquals("긴 연재")
        compose.runOnIdle { assertEquals(url, openedUrl) }
        compose
            .onNodeWithText("단행본")
            .assertIsDisplayed()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("1권").assertIsDisplayed()
        compose.onNodeWithText("1화").assertDoesNotExist()
        compose.onNodeWithText("긴 연재").assertIsDisplayed()
    }

    @Test
    fun showsMissingAuthorAndUnknownCountForAnEditionWithOnlyALink() {
        var firstRange: Pair<LongRange, LibraryHoldingUnit?>? = null
        val detail = LibraryWorkDetail(
            summary = LibraryCardSummary(workId = 3, title = "달빛", kind = "LIGHT_NOVEL"),
            authorDisplay = null,
            unitHoldings = listOf(
                LibraryUnitHoldings(
                    id = 4,
                    unit = null,
                    holdingsByPlatform = mapOf(
                        "RIDI" to listOf(LibraryPlatformHolding(5, "https://ridibooks.com/books/1", null, emptyList())),
                    ),
                ),
            ),
        )
        compose.setContent {
            SekariTheme(darkTheme = true) {
                DetailScreen(
                    state = DetailState.Ready(detail),
                    savedCoverFile = { error("No saved cover") },
                    onClose = {},
                    onUpdateWorkInfo = unexpectedWorkUpdate,
                    onAddPlatform = unexpectedPlatformSave,
                    onAddRange = unexpectedRangeSave,
                    onAddFirstRange = { editionId, linkId, range, unit ->
                        assertEquals(detail.unitHoldings.single().id, editionId)
                        assertEquals(5L, linkId)
                        firstRange = range to unit
                    },
                    onOpenLink = { _, _ -> error("No link click") },
                )
            }
        }

        compose.onNodeWithText("작가 미입력").assertIsDisplayed()
        compose.onNodeWithText("라이트노벨").assertIsDisplayed()
        compose.onNodeWithText("단위 미지정").assertIsSelected()
        compose.onNodeWithText("보유 범위 미입력").assertIsDisplayed()
        compose.onNodeWithContentDescription("보유 범위 추가").assertIsDisplayed().assertIsNotEnabled()
        detailText("범위 미입력").assertHasClickAction()
        compose.onNodeWithText("https://ridibooks.com/books/1").assertDoesNotExist()
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("플랫폼 링크 수정").assertIsEnabled()
        compose.onNodeWithText("보유 범위 수정").assertIsEnabled().performClick()
        compose.onNodeWithTag("editRange-empty-5").assertIsSelected()
        compose.onNodeWithTag("editRangeStart").performScrollTo().performTextReplacement("1")
        compose.onNodeWithTag("editRangeEnd").performScrollTo().performTextReplacement("3")
        compose.onNodeWithText("저장").assertIsNotEnabled()
        compose
            .onNodeWithTag("editRangeUnit-EPISODE")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("저장").performClick()
        compose.runOnIdle { assertEquals(1L..3L to LibraryHoldingUnit.EPISODE, firstRange) }
    }

    @Test
    fun unspecifiedUnitMenuAndEditorBothUseTheLinksWithoutRanges() {
        val legacy = LibraryPlatformHolding(
            linkId = 5,
            originalUrl = "https://ridibooks.com/books/1",
            finalUrl = null,
            ranges = listOf(LibraryHoldingRange(6, 1L..3L)),
        )
        val empty = legacy.copy(linkId = 7, originalUrl = "https://ridibooks.com/books/2", ranges = emptyList())
        var edition by mutableStateOf(LibraryUnitHoldings(4, null, mapOf("RIDI" to listOf(legacy))))
        compose.setContent {
            SekariTheme(darkTheme = true) {
                DetailScreen(
                    state = DetailState.Ready(
                        LibraryWorkDetail(LibraryCardSummary(workId = 3, title = "달빛", kind = "COMIC"), null, listOf(edition)),
                    ),
                    savedCoverFile = { error("No saved cover") },
                    onClose = {},
                    onUpdateWorkInfo = unexpectedWorkUpdate,
                    onAddPlatform = unexpectedPlatformSave,
                    onAddRange = unexpectedRangeSave,
                    onOpenLink = { _, _ -> error("No link click") },
                )
            }
        }

        compose.onNodeWithContentDescription("더보기").performClick()
        val edit = compose.onNodeWithText("보유 범위 수정")
        edit.assertIsNotEnabled()
        compose.runOnIdle { edition = edition.copy(holdingsByPlatform = mapOf("RIDI" to listOf(legacy, empty))) }
        edit.assertIsEnabled().performClick()
        compose.onNodeWithTag("editRange-empty-7").assertIsSelected()
        compose.onNodeWithTag("editRange-6").assertDoesNotExist()
    }

    @Test
    fun opensOnlyLinkedNumbersInTheSelectedUnitAndReportsLaunchFailure() {
        val linkedUrl = "https://ridibooks.com/books/7"
        val volume = LibraryUnitHoldings(
            id = 10,
            unit = LibraryHoldingUnit.VOLUME,
            holdingsByPlatform = mapOf(
                "RIDI" to listOf(
                    LibraryPlatformHolding(1, null, "https://ridibooks.com/books/1", listOf(LibraryHoldingRange(11, 1L..3L))),
                    LibraryPlatformHolding(2, linkedUrl, null, listOf(LibraryHoldingRange(12, 7L..7L))),
                ),
            ),
        )
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "같은 작품", "COMIC"), null, listOf(volume))
        var openedUrl: String? = null
        compose.setContent {
            DetailScreen(
                state = DetailState.Ready(detail),
                savedCoverFile = { null },
                onClose = {},
                onUpdateWorkInfo = unexpectedWorkUpdate,
                onAddPlatform = unexpectedPlatformSave,
                onAddRange = unexpectedRangeSave,
                onOpenLink = { _, url ->
                    openedUrl = url
                    false
                },
            )
        }

        compose.onNodeWithText("총 4권 보유").assertIsDisplayed()
        detailText("1~3권").assertIsDisplayed().assertHasNoClickAction()
        detailText("등록된 링크가 없습니다.").assertIsDisplayed()
        detailText("7권").performClick()
        compose.onNodeWithText("링크를 열 수 없습니다.").assertIsDisplayed()
        compose.runOnIdle { assertEquals(linkedUrl, openedUrl) }
    }

    @Test
    fun restoresPendingEpisodeRangeAndClosesItAfterTheSelectedHoldingIsSaved() {
        val edition = LibraryUnitHoldings(
            id = 10,
            unit = LibraryHoldingUnit.EPISODE,
            holdingsByPlatform = mapOf(
                "RIDI" to listOf(
                    LibraryPlatformHolding(11, "https://ridibooks.com/books/11", null, listOf(LibraryHoldingRange(21, 1L..3L))),
                    LibraryPlatformHolding(12, null, null, listOf(LibraryHoldingRange(22, 5L..5L))),
                ),
            ),
        )
        val volume = LibraryUnitHoldings(9, LibraryHoldingUnit.VOLUME, emptyMap())
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "작품", "COMIC"), null, listOf(volume, edition))
        val saves = mutableListOf<Triple<Long, Long, LongRange>>()
        var saveState by mutableStateOf<DetailSaveState>(DetailSaveState.Idle)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DetailScreen(
                state = DetailState.Ready(detail),
                saveState = saveState,
                onClearSaveResult = { saveState = DetailSaveState.Idle },
                savedCoverFile = { null },
                onClose = {},
                onUpdateWorkInfo = unexpectedWorkUpdate,
                onAddPlatform = unexpectedPlatformSave,
                onAddRange = { editionId, linkId, range ->
                    saves.add(Triple(editionId, linkId, range))
                    saveState = DetailSaveState.Saving(DetailEdit.ADD_RANGE)
                },
                onOpenLink = { _, _ -> error("Unexpected link open") },
            )
        }

        val add = compose.onNodeWithContentDescription("권 추가").assertIsDisplayed().assertIsNotEnabled()
        val more = compose.onNodeWithContentDescription("더보기").assertIsDisplayed().assertIsEnabled()
        val addBounds = add.getUnclippedBoundsInRoot()
        val moreBounds = more.getUnclippedBoundsInRoot()
        val backBounds = compose.onNodeWithContentDescription("뒤로 가기").getUnclippedBoundsInRoot()
        assertTrue(backBounds.right <= addBounds.left && addBounds.right <= moreBounds.left)
        assertEquals(backBounds.top, addBounds.top)
        assertEquals(addBounds.top, moreBounds.top)
        detailText("연재").performClick()
        compose.onNodeWithContentDescription("화 추가").assertIsDisplayed().performClick()
        compose.onNodeWithTag("detailRangeStart").performScrollTo().performTextReplacement("6")
        compose.onNodeWithTag("detailRangeEnd").performScrollTo().performTextReplacement("6")
        compose.onNodeWithText("추가").assertIsNotEnabled()
        compose
            .onNodeWithTag("detailHolding-12")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("추가").performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("저장 중").assertIsNotEnabled()
        compose.onNodeWithTag("detailRangeStart").assertIsNotEnabled()
        compose.onNodeWithTag("detailHolding-12").assertIsSelected()
        compose.runOnIdle { saveState = DetailSaveState.Saved(DetailEdit.ADD_RANGE) }
        compose.onNodeWithText("보유 범위 추가").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(Triple(10L, 12L, 6L..6L)), saves) }
    }

    @Test
    fun distinguishesSavedLinksWithTheSamePlatformAndShareUrlWhenAddingARange() {
        val share = "https://link.ridi.com/shared"
        val first = "https://ridibooks.com/books/10"
        val second = "https://ridibooks.com/books/20"
        val unit = LibraryUnitHoldings(
            id = 1,
            unit = LibraryHoldingUnit.VOLUME,
            holdingsByPlatform = mapOf(
                "RIDI" to listOf(
                    LibraryPlatformHolding(10, share, first, listOf(LibraryHoldingRange(11, 1L..3L))),
                    LibraryPlatformHolding(20, share, second, listOf(LibraryHoldingRange(12, 1L..3L))),
                ),
            ),
        )
        var savedLinkId: Long? = null
        compose.setContent {
            AddHoldingRangeDialog(
                edition = unit,
                unitLabel = "권",
                saving = false,
                saveError = null,
                onSave = { linkId, _ -> savedLinkId = linkId },
                onClearSaveError = {},
                onDismiss = {},
            )
        }

        compose.onNodeWithText("작품 주소 $first").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("원본 #", substring = true).assertDoesNotExist()
        compose
            .onNodeWithText("작품 주소 $second")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithTag("detailHolding-20").assertIsSelected()
        compose.onNodeWithTag("detailRangeStart").performScrollTo().performTextReplacement("4")
        compose.onNodeWithTag("detailRangeEnd").performScrollTo().performTextReplacement("4")
        compose.onNodeWithText("추가").performClick()
        compose.runOnIdle { assertEquals(20L, savedLinkId) }
    }

    @Test
    fun addsTheFirstPlatformToATitleOnlyWorkByUnit() {
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "작품", "COMIC"), null, emptyList())
        var savedUnit: LibraryHoldingUnit? = null
        compose.setContent {
            var saveState by remember { mutableStateOf<DetailSaveState>(DetailSaveState.Idle) }
            DetailScreen(
                state = DetailState.Ready(detail),
                saveState = saveState,
                onClearSaveResult = { saveState = DetailSaveState.Idle },
                savedCoverFile = { null },
                onClose = {},
                onUpdateWorkInfo = unexpectedWorkUpdate,
                onAddPlatform = { unit, platform, input, range ->
                    assertEquals(Platform.RIDI, platform)
                    assertEquals("", input)
                    assertEquals(1L..3L, range)
                    savedUnit = unit
                    saveState = DetailSaveState.Saved(DetailEdit.PLATFORM)
                },
                onAddRange = unexpectedRangeSave,
                onOpenLink = { _, _ -> error("Unexpected link open") },
            )
        }

        compose.onNodeWithContentDescription("보유 범위 추가").assertIsNotEnabled()
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("플랫폼 링크 수정").assertIsNotEnabled()
        compose.onNodeWithText("플랫폼 추가").performClick()
        compose.onNodeWithTag("detailEdition-VOLUME").assertIsSelected()
        compose.onNodeWithTag("detailEdition-UNSPECIFIED").assertDoesNotExist()
        compose.onNodeWithTag("detailEdition-EPISODE").performClick()
        compose.onNodeWithTag("detailPlatform-RIDI").performScrollTo().performClick()
        compose.onNodeWithTag("detailPlatformStart").performScrollTo().performTextReplacement("1")
        compose.onNodeWithTag("detailPlatformEnd").performScrollTo().performTextReplacement("3")
        compose.onNodeWithText("추가").performClick()
        compose.onNodeWithTag("detailPlatformLink").assertDoesNotExist()
        compose.runOnIdle { assertEquals(LibraryHoldingUnit.EPISODE, savedUnit) }
    }

    @Test
    fun platformSelectionFollowsThePastedLinkAndAllowsManualSelectionForABareShortLink() {
        val edition = LibraryUnitHoldings(7, LibraryHoldingUnit.VOLUME, emptyMap())
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "작품", "COMIC"), null, listOf(edition))
        val shortUrl = "https://naver.me/5FERtD2Z"
        var savedPlatform: Platform? = null
        compose.setContent {
            var saveState by remember { mutableStateOf<DetailSaveState>(DetailSaveState.Idle) }
            DetailScreen(
                state = DetailState.Ready(detail),
                saveState = saveState,
                onClearSaveResult = { saveState = DetailSaveState.Idle },
                savedCoverFile = { null },
                onClose = {},
                onUpdateWorkInfo = unexpectedWorkUpdate,
                onAddPlatform = { unit, platform, input, range ->
                    assertEquals(edition.unit, unit)
                    assertEquals(shortUrl, input)
                    assertNull(range)
                    savedPlatform = platform
                    saveState = DetailSaveState.Saved(DetailEdit.PLATFORM)
                },
                onAddRange = unexpectedRangeSave,
                onOpenLink = { _, _ -> error("Unexpected link open") },
            )
        }

        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("판본 추가").assertDoesNotExist()
        compose.onNodeWithText("플랫폼 추가").performClick()

        val link = compose.onNodeWithTag("detailPlatformLink")
        val ridi = compose.onNodeWithTag("detailPlatform-RIDI")
        val kakao = compose.onNodeWithTag("detailPlatform-KAKAO_PAGE")
        val series = compose.onNodeWithTag("detailPlatform-NAVER_SERIES")
        val add = compose.onNodeWithText("추가")
        link.performScrollTo().performTextReplacement("https://link.ridi.com/m2btumd")
        ridi.assertIsSelected()
        series.assertIsNotEnabled()
        add.assertIsEnabled()
        val kakaoShare = "https://link-page.kakao.com/open/content?series_id=52742170 [카카오페이지] 늑대와 향신료 | ISUNA HASEKURA"
        link.performTextReplacement(kakaoShare)
        kakao.assertIsSelected()
        ridi.assertIsNotSelected()
        link.performTextReplacement("마남 이치\n출처 : 시리즈\n$shortUrl")
        series.assertIsSelected()
        ridi.assertIsEnabled()
        link.performTextReplacement("https://series.naver.com/comic/detail.series?productNo=30")
        series.assertIsSelected()
        ridi.assertIsNotEnabled()

        link.performTextReplacement(shortUrl)
        series.assertIsNotSelected()
        add.assertIsNotEnabled()
        series.performScrollTo().performClick().assertIsSelected()
        add.performClick()
        link.assertDoesNotExist()
        compose.runOnIdle { assertEquals(Platform.NAVER_SERIES, savedPlatform) }
    }

    @Test
    fun savesByUnitAndEnablesRangesWhenChangingFromAnUnspecifiedUnit() {
        val legacy = LibraryUnitHoldings(7, null, emptyMap())
        val detail = LibraryWorkDetail(LibraryCardSummary(1, "작품", "COMIC"), null, listOf(legacy))
        val url = "https://ridibooks.com/books/30"
        var savedUnit: LibraryHoldingUnit? = null
        compose.setContent {
            DetailScreen(
                state = DetailState.Ready(detail),
                savedCoverFile = { null },
                onClose = {},
                onUpdateWorkInfo = unexpectedWorkUpdate,
                onAddPlatform = { unit, platform, input, range ->
                    assertEquals(Platform.RIDI, platform)
                    assertEquals(url, input)
                    assertEquals(1L..3L, range)
                    savedUnit = unit
                },
                onAddRange = unexpectedRangeSave,
                onOpenLink = { _, _ -> error("Unexpected link open") },
            )
        }

        detailText("단위 미지정").assertIsSelected()
        compose.onNodeWithContentDescription("더보기").performClick()
        compose.onNodeWithText("플랫폼 추가").performClick()
        compose.onNodeWithTag("detailEdition-UNSPECIFIED").assertIsSelected()
        compose.onNodeWithTag("detailPlatformStart").assertDoesNotExist()
        compose.onNodeWithTag("detailPlatformLink").performScrollTo().performTextReplacement(url)

        compose.onNodeWithTag("detailEdition-EPISODE").performScrollTo().performClick()
        compose.onNodeWithTag("detailPlatformStart").performScrollTo().performTextReplacement("1")
        compose.onNodeWithTag("detailPlatformEnd").performScrollTo().performTextReplacement("3")
        compose.onNodeWithText("추가").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(LibraryHoldingUnit.EPISODE, savedUnit) }
    }

    @Test
    fun opensOnlyTheTappedPlatformsLinks() {
        val ridiUrl = "https://ridibooks.com/books/10"
        val otherRidiUrl = "https://ridibooks.com/books/20"
        val naverUrl = "https://series.naver.com/comic/detail.series?productNo=30"
        val detail = LibraryWorkDetail(
            summary = LibraryCardSummary(workId = 1, title = "같은 작품", kind = "COMIC"),
            authorDisplay = null,
            unitHoldings = listOf(
                LibraryUnitHoldings(
                    id = 1,
                    unit = LibraryHoldingUnit.VOLUME,
                    holdingsByPlatform = mapOf(
                        "RIDI" to listOf(
                            LibraryPlatformHolding(1, ridiUrl, null, emptyList()),
                            LibraryPlatformHolding(2, otherRidiUrl, null, emptyList()),
                            LibraryPlatformHolding(4, ridiUrl, null, emptyList()),
                        ),
                        "NAVER_SERIES" to listOf(LibraryPlatformHolding(3, naverUrl, null, emptyList())),
                    ),
                ),
            ),
        )
        val openedLinks = mutableListOf<Pair<String, String>>()
        compose.setContent {
            DetailScreen(
                state = DetailState.Ready(detail),
                savedCoverFile = { null },
                onClose = {},
                onUpdateWorkInfo = unexpectedWorkUpdate,
                onAddPlatform = unexpectedPlatformSave,
                onAddRange = unexpectedRangeSave,
                onOpenLink = { platform, url -> openedLinks.add(platform to url) },
            )
        }

        val ridi = detailText("리디")
        val dialogTitle = compose.onNodeWithText("열 링크 선택")
        val inDialog = hasAnyAncestor(isDialog())
        ridi.performClick()
        dialogTitle.assertIsDisplayed()
        compose.onNode(hasText(ridiUrl) and inDialog).assertIsDisplayed()
        compose.onNode(hasText(otherRidiUrl) and inDialog).assertIsDisplayed()
        compose.onNode(hasText(naverUrl) and inDialog).assertDoesNotExist()
        compose.onNodeWithText("취소").performClick()
        dialogTitle.assertDoesNotExist()
        compose.runOnIdle { assertTrue(openedLinks.isEmpty()) }

        ridi.performClick()
        compose.onNode(hasText(otherRidiUrl) and inDialog).performClick()
        dialogTitle.assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(Platform.RIDI.name to otherRidiUrl), openedLinks) }

        detailText("네이버 시리즈").performClick()
        dialogTitle.assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(Platform.RIDI.name to otherRidiUrl, Platform.NAVER_SERIES.name to naverUrl), openedLinks) }
    }

    @Test
    fun showsOneLinkProgressIndicatorUntilTheRequestFails() {
        val result = CompletableDeferred<Boolean>()
        val detail = LibraryWorkDetail(
            summary = LibraryCardSummary(workId = 1, title = "같은 작품", kind = "COMIC"),
            authorDisplay = null,
            unitHoldings = listOf(
                LibraryUnitHoldings(
                    id = 1,
                    unit = LibraryHoldingUnit.VOLUME,
                    holdingsByPlatform = mapOf(
                        Platform.RIDI.name to listOf(LibraryPlatformHolding(1, "https://ridibooks.com/books/10", null, emptyList())),
                        Platform.NAVER_SERIES.name to listOf(LibraryPlatformHolding(2, "https://naver.me/5FERtD2Z", null, emptyList())),
                    ),
                ),
            ),
        )
        compose.setContent {
            DetailScreen(
                state = DetailState.Ready(detail),
                savedCoverFile = { null },
                onClose = {},
                onUpdateWorkInfo = unexpectedWorkUpdate,
                onAddPlatform = unexpectedPlatformSave,
                onAddRange = unexpectedRangeSave,
                onOpenLink = { _, _ -> result.await() },
            )
        }

        val progress = compose.onNodeWithContentDescription("링크를 여는 중", useUnmergedTree = true)
        val naverSeriesRow = detailText("네이버 시리즈")
        progress.assertDoesNotExist()
        naverSeriesRow.performClick()
        progress.assertIsDisplayed()
        val rowBounds = naverSeriesRow.getUnclippedBoundsInRoot()
        val progressBounds = progress.getUnclippedBoundsInRoot()
        assertTrue(rowBounds.top <= progressBounds.top && progressBounds.bottom <= rowBounds.bottom)

        compose.runOnIdle { result.complete(false) }
        progress.assertDoesNotExist()
        compose.onNodeWithText("링크를 열 수 없습니다.").assertIsDisplayed()
    }

    @Test
    fun unknownPlatformStartsABrowsableViewIntentWithTheOriginalUrl() =
        runBlocking {
            val url = "https://link-page.kakao.com/open/content?encoded=a%2Fb+Z&series_id=42#Part"
            var launched: Intent? = null
            val context = object : ContextWrapper(compose.activity) {
                override fun startActivity(intent: Intent) {
                    launched = intent
                }
            }

            assertTrue(openPlatformLink(context, Platform.UNKNOWN.name, url, unexpectedSeriesLookup))
            assertEquals(Intent.ACTION_VIEW, launched?.action)
            assertEquals(url, launched?.dataString)
            assertEquals(setOf(Intent.CATEGORY_BROWSABLE), launched?.categories)
            assertEquals(0, launched?.flags)
            assertNull(launched?.`package`)
            assertNull(launched?.component)
            assertNull(launched?.selector)
        }

    @Test
    fun rejectsUnsafeUrlsAndReportsActivityLaunchFailures() =
        runBlocking {
            var attempts = 0
            var launchFailure: RuntimeException = ActivityNotFoundException()
            val context = object : ContextWrapper(compose.activity) {
                override fun startActivity(intent: Intent) {
                    attempts++
                    throw launchFailure
                }
            }

            val unsafeUrl = "intent://example.com/#Intent;scheme=https;end"
            assertFalse(openPlatformLink(context, Platform.UNKNOWN.name, unsafeUrl, unexpectedSeriesLookup))
            assertFalse(
                openPlatformLink(
                    context = context,
                    platform = Platform.NAVER_SERIES.name,
                    url = unsafeUrl,
                    resolveSeriesContentId = unexpectedSeriesLookup,
                    findSeriesPackage = { error("Invalid URL needs no app lookup") },
                ),
            )
            assertEquals(0, attempts)
            val url = "https://ridibooks.com/books/7"
            assertFalse(openPlatformLink(context, Platform.UNKNOWN.name, url, unexpectedSeriesLookup))
            launchFailure = SecurityException()
            assertFalse(openPlatformLink(context, Platform.UNKNOWN.name, url, unexpectedSeriesLookup))
            assertEquals(2, attempts)
        }

    @Test
    fun seriesLaunchesTheInstalledAppInASeparateTaskWithTheResolvedContentId() =
        runBlocking {
            val originalUrl = "https://naver.me/5FERtD2Z"
            val launches = mutableListOf<Intent>()
            val context = object : ContextWrapper(compose.activity) {
                override fun startActivity(intent: Intent) {
                    launches.add(intent)
                }
            }

            assertTrue(
                openPlatformLink(
                    context = context,
                    platform = Platform.NAVER_SERIES.name,
                    url = originalUrl,
                    resolveSeriesContentId = { url ->
                        assertEquals(originalUrl, url)
                        "669235"
                    },
                    findSeriesPackage = { "com.nhn.android.nbooks" },
                ),
            )
            assertDirectAppLaunch(launches.single(), "com.nhn.android.nbooks", "naverbooks://titleend?contentId=669235")
        }

    @Test
    fun seriesUsesTheOriginalUrlInTheBrowserWhenTheAppIsMissingOrCannotOpen() =
        runBlocking {
            val originalUrl = "https://naver.me/5FERtD2Z?keep=A%2Fb#Part"
            val launches = mutableListOf<Intent>()
            val context = object : ContextWrapper(compose.activity) {
                override fun startActivity(intent: Intent) {
                    launches.add(intent)
                    if (intent.`package` != null) throw ActivityNotFoundException()
                }
            }

            val platform = Platform.NAVER_SERIES.name
            val appPackage = "com.nhn.android.nbooks"
            assertTrue(openPlatformLink(context, platform, originalUrl, unexpectedSeriesLookup, findSeriesPackage = { null }))
            assertTrue(
                openPlatformLink(
                    context = context,
                    platform = platform,
                    url = originalUrl,
                    resolveSeriesContentId = { null },
                    findSeriesPackage = { appPackage },
                ),
            )
            assertTrue(
                openPlatformLink(
                    context = context,
                    platform = platform,
                    url = originalUrl,
                    resolveSeriesContentId = { "669235" },
                    findSeriesPackage = { appPackage },
                ),
            )

            assertEquals(4, launches.size)
            assertBrowserLaunch(launches[0], originalUrl)
            assertBrowserLaunch(launches[1], originalUrl)
            assertDirectAppLaunch(launches[2], appPackage, "naverbooks://titleend?contentId=669235")
            assertBrowserLaunch(launches[3], originalUrl)
        }

    @Test
    fun ridiAndKakaoPageLaunchTheirAppsInSeparateTasks() =
        runBlocking {
            val ridiDetail = "https://ridibooks.com/books/1019109406"
            val ridiShare = "https://link.ridi.com/m2btumd"
            val kakaoDetail = "https://page.kakao.com/content/52742170"
            val launches = mutableListOf<Intent>()
            val context = object : ContextWrapper(compose.activity) {
                override fun startActivity(intent: Intent) {
                    launches.add(intent)
                }
            }

            assertTrue(openPlatformLink(context, Platform.RIDI.name, ridiDetail, unexpectedSeriesLookup))
            assertTrue(openPlatformLink(context, Platform.RIDI.name, ridiShare, unexpectedSeriesLookup))
            assertTrue(openPlatformLink(context, Platform.KAKAO_PAGE.name, kakaoDetail, unexpectedSeriesLookup))

            assertEquals(3, launches.size)
            assertDirectAppLaunch(launches[0], "com.initialcoms.ridi", "ridi://ContentsHome/1019109406/share")
            assertDirectAppLaunch(launches[1], "com.initialcoms.ridi", ridiShare)
            assertDirectAppLaunch(launches[2], "com.kakao.page", "kakaopage://open/content?series_id=52742170")
        }

    @Test
    fun platformLinksFallBackToTheOriginalUrlWhenTheAppIsMissingOrTheUrlIsUnsupported() =
        runBlocking {
            val ridiDetail = "https://ridibooks.com/books/1019109406?keep=A%2Fb+Z#Part"
            val kakaoSearch = "https://page.kakao.com/search?keyword=A%2Fb+Z#Part"
            val launches = mutableListOf<Intent>()
            val context = object : ContextWrapper(compose.activity) {
                override fun startActivity(intent: Intent) {
                    launches.add(intent)
                    if (intent.`package` != null) throw ActivityNotFoundException()
                }
            }

            assertTrue(openPlatformLink(context, Platform.RIDI.name, ridiDetail, unexpectedSeriesLookup))
            assertTrue(openPlatformLink(context, Platform.KAKAO_PAGE.name, kakaoSearch, unexpectedSeriesLookup))

            assertEquals(3, launches.size)
            assertDirectAppLaunch(launches[0], "com.initialcoms.ridi", "ridi://ContentsHome/1019109406/share")
            assertBrowserLaunch(launches[1], ridiDetail)
            assertBrowserLaunch(launches[2], kakaoSearch)
        }

    private fun assertDirectAppLaunch(
        intent: Intent,
        packageName: String,
        url: String,
    ) {
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(setOf(Intent.CATEGORY_BROWSABLE), intent.categories)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        assertEquals(packageName, intent.`package`)
        assertEquals(url, intent.dataString)
        assertNull(intent.selector)
    }

    private fun assertBrowserLaunch(
        intent: Intent,
        originalUrl: String,
    ) {
        assertEquals(originalUrl, intent.dataString)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        assertNull(intent.`package`)
        assertEquals(Intent.ACTION_VIEW, intent.selector?.action)
        assertEquals("https:", intent.selector?.dataString)
        assertEquals(setOf(Intent.CATEGORY_BROWSABLE), intent.selector?.categories)
    }
}
