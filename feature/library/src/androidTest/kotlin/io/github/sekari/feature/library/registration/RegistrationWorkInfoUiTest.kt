package io.github.sekari.feature.library.registration

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.Work
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.MetadataLookupResult
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.repository.WorkMetadataRepository
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class RegistrationWorkInfoUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val storage = CoverStorage(instrumentation.targetContext)
    private val store = ViewModelStore()
    private var session: Session? = null
    private val savedCovers = mutableListOf<String>()
    private val title = "정반대의 너와 나"
    private val url = "https://series.naver.com/comic/detail.series?productNo=123"
    private val otherUrl = "https://series.naver.com/comic/detail.series?productNo=456"
    private val timeout = 8.seconds.inWholeMilliseconds

    @After
    fun tearDown() =
        runBlocking {
            instrumentation.runOnMainSync { store.clear() }
            withTimeout(5.seconds) {
                session
                    ?.model
                    ?.viewModelScope
                    ?.coroutineContext
                    ?.get(Job)
                    ?.join()
            }
            savedCovers.forEach { storage.deleteSavedCover(it) }
        }

    @Test
    fun sharedCandidatesShowCoversTitlesAndKindsAndTheUserChoosesTheCommonInfo() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val cover = savedCover()
                val comic = library.repository.saveNewWork(NewWorkRequest(title, "COMIC", "만화 작가", coverFileName = cover))
                val novel = library.repository.saveNewWork(
                    NewWorkRequest(title, "LIGHT_NOVEL", "소설 작가", coverFileName = "${UUID.randomUUID()}.png"),
                )
                val before = listOf(comic, novel).map { library.repository.observeWorkDetail(it).first() }
                val session = show(library.repository, sharedText = "$title\n$url")
                awaitCandidates(session)
                compose.onNodeWithTag("applyWorkInfo").assertIsNotEnabled()
                compose.onNodeWithTag("workInfoCandidate-$comic").assertTextContains(title).assertTextContains("만화 작가 · 만화")
                compose.onNodeWithTag("workInfoCandidate-$novel").assertTextContains(title).assertTextContains("소설 작가 · 라이트노벨")
                compose.onNodeWithTag("workInfoCandidateCover-$comic", useUnmergedTree = true).assertIsDisplayed()
                compose.onNodeWithTag("workInfoCandidateCover-$novel", useUnmergedTree = true).assertIsDisplayed()
                compose.runOnIdle {
                    val candidates = requireNotNull(session.model.workInfoCandidates.value)
                    assertEquals(setOf(comic), candidates.coverFiles.keys)
                }
                screenshot("work-info-candidates-light.png")
                compose.onNodeWithTag("workInfoCandidate-$novel").performClick().assertIsSelected()
                compose.onNodeWithTag("applyWorkInfo").assertIsEnabled().performClick()
                awaitAction(session)
                compose.onNodeWithTag("workInfoCandidateDialog").assertDoesNotExist()
                compose.onNodeWithText("같은 제목의 작품 정보를 불러왔어요").assertIsDisplayed()
                compose.onNodeWithText("링크 정보 사용").assertIsDisplayed()
                compose.runOnIdle {
                    assertEquals("소설 작가", session.model.state.value.author)
                    assertEquals(RegistrationKind.LIGHT_NOVEL, session.model.state.value.kind)
                    val item = session.model.state.value.items
                        .single()
                    assertEquals("$title\n$url", item.rawLink)
                    assertEquals(Platform.NAVER_SERIES, item.platform)
                    assertNull(item.unit)
                }
                assertEquals(before, listOf(comic, novel).map { library.repository.observeWorkDetail(it).first() })
            }
        }

    @Test
    fun sameTitleAndKindCandidatesShowTheirAuthorsAndApplyTheChosenAuthor() {
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                library.repository.saveNewWork(NewWorkRequest(title, "COMIC", "김도윤"))
                library.repository.saveNewWork(NewWorkRequest(title, "COMIC", "이서현"))
                val session = show(library.repository, sharedText = url)
                awaitCandidates(session)

                compose.onNodeWithText("이서현 · 만화").assertIsDisplayed()
                compose.onNodeWithText("작품 #", substring = true).assertDoesNotExist()
                compose.onNodeWithText("김도윤 · 만화").performClick().assertIsSelected()
                compose.onNodeWithTag("applyWorkInfo").performClick()
                awaitAction(session)

                compose.onNodeWithTag("registrationAuthor").performScrollTo().assertTextContains("김도윤")
            }
        }
    }

    @Test
    fun onlyIdenticalWorkInfoLabelsShowNumbersAndSubmitTheChosenWorkId() {
        val candidates = RegistrationWorkInfoCandidates(
            requestId = 1,
            itemId = 1,
            originalUrl = url,
            works = listOf(
                Work(2, title, "COMIC"),
                Work(7, title, "COMIC", authorDisplay = "  "),
                Work(9, "다른 제목", "COMIC"),
            ).map { WorkDetailRecord(it, emptyList()) },
        )
        var selected: Long? = null
        compose.setContent {
            RegistrationWorkInfoDialog(
                candidates = candidates,
                onDismiss = {},
                onSelect = { selected = it },
            )
        }

        compose.onNodeWithTag("workInfoCandidate-9").assertTextContains("작가 미상 · 만화")
        for (id in listOf(2L, 7L)) {
            compose
                .onNodeWithText("작가 미상 · 만화 · 작품 #$id")
                .performScrollTo()
                .performClick()
                .assertIsSelected()
            compose.onNodeWithTag("applyWorkInfo").performClick()
            compose.runOnIdle { assertEquals(id, selected) }
        }
    }

    @Test
    fun manualSnackbarActionClearsMissingAuthorAndCoverAndRestoresTheOriginalKind() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val cover = savedCover()
                val original = requireNotNull(storage.savedFileFor(cover))
                val bytes = original.readBytes()
                library.repository.saveNewWork(NewWorkRequest(title, "COMIC", "만화 작가", coverFileName = cover))
                val session = show(library.repository) {
                    onAction(RegistrationAction.TitleChanged("수동 제목"))
                    onAction(RegistrationAction.KindChanged(RegistrationKind.COMIC))
                    onAction(RegistrationAction.LinkChanged(1, url))
                    onAction(RegistrationAction.UnitChanged(1, RegistrationUnit.EPISODE))
                    onAction(RegistrationAction.RangeStartChanged(1, 2, "4"))
                    onAction(RegistrationAction.RangeEndChanged(1, 2, "6"))
                }
                fetch()
                awaitAction(session)
                compose.waitUntil(timeoutMillis = timeout) { session.model.coverFile.value != null }
                compose.onNodeWithTag("kind-LIGHT_NOVEL").performScrollTo().performClick()
                compose.waitUntil(timeoutMillis = timeout) { session.model.linkInfoAction.value == null }
                fetch()
                awaitAction(session)
                compose.waitUntil(timeoutMillis = timeout) { session.model.coverFile.value != null }
                val item = session.model.state.value.items
                    .single()
                compose.onNodeWithText("링크 정보 사용").performClick()
                compose.waitUntil(
                    timeoutMillis = timeout,
                ) { session.model.linkInfoAction.value == null && session.model.coverFile.value == null }
                compose.runOnIdle {
                    assertEquals("", session.model.state.value.author)
                    assertEquals(RegistrationKind.LIGHT_NOVEL, session.model.state.value.kind)
                    assertEquals(
                        item,
                        session.model.state.value.items
                            .single(),
                    )
                    assertEquals(RegistrationCoverPreview.None, session.model.coverPreview.value)
                    assertEquals(1, session.lookups)
                }
                assertArrayEquals(bytes, original.readBytes())
            }
        }

    @Test
    fun addingAfterPrefillKeepsTheExistingCommonInfoAndEveryOriginalPlatformRecord() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val cover = savedCover()
                val original = requireNotNull(storage.savedFileFor(cover))
                val originalBytes = original.readBytes()
                val workId = existingComic(library.repository, cover)
                val before = requireNotNull(library.repository.observeWorkDetail(workId).first())
                val originalLinks = library.repository.entries
                    .first()
                    .flatMap { it.links }
                    .sortedBy { it.id }
                val session = show(library.repository, sharedText = "$title\n$url")
                awaitAction(session)
                compose.waitUntil(timeoutMillis = timeout) { session.model.coverFile.value != null }
                val temporary = requireNotNull(session.model.coverFile.value)
                compose.runOnIdle { session.snackbar.currentSnackbarData?.dismiss() }
                enterEpisodeRange()
                compose.onNodeWithTag("registerBook").performClick()
                compose.onNodeWithTag("matchingWorkDialog").assertIsDisplayed()
                assertEquals(
                    1,
                    library.repository.works
                        .first()
                        .size,
                )
                compose.onNodeWithTag("addToExistingWork").assertIsEnabled().performClick()
                awaitSaved(session)

                val after = requireNotNull(library.repository.observeWorkDetail(workId).first())
                assertEquals(before.work, after.work)
                assertEquals(before.editions.map { it.edition }, after.editions.map { it.edition })
                for (edition in before.editions) {
                    val preserved = after.editions.single { it.edition.id == edition.edition.id }
                    assertEquals(edition.holdings, preserved.holdings.filter { link -> edition.holdings.any { it.id == link.id } })
                }
                val links = library.repository.entries
                    .first()
                    .flatMap { it.links }
                    .sortedBy { it.id }
                assertEquals(originalLinks, links.filter { link -> originalLinks.any { it.id == link.id } })
                val added = links.single { it.url == url }
                assertEquals("$title\n$url", added.rawInput)
                assertEquals(url, added.finalUrl)
                assertEquals(ValueSource.SHARED_TEXT.name, added.urlSource)
                assertNull(added.contributors)
                val episode = after.editions.single { it.edition.unit == EditionUnit.EPISODE }
                val holding = episode.holdings.single { it.url == url }
                assertEquals(Platform.NAVER_SERIES.name, holding.platform)
                assertEquals(listOf(4L..6L), holding.ranges.map { it.startNumber..it.endNumber })
                assertEquals(
                    1,
                    library.repository.works
                        .first()
                        .size,
                )
                assertFalse(temporary.exists())
                assertArrayEquals(originalBytes, original.readBytes())
            }
        }

    @Test
    fun savingAsNewAfterPrefillCopiesOnlyCommonInfoAndCreatesAnIndependentCover() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val cover = savedCover()
                val original = requireNotNull(storage.savedFileFor(cover))
                val bytes = original.readBytes()
                val originalId = existingComic(library.repository, cover)
                val before = library.repository.observeWorkDetail(originalId).first()
                val shortUrl = "https://naver.me/example"
                val session = show(library.repository, sharedText = "$title\n$shortUrl", finalUrl = url)
                awaitAction(session)
                compose.waitUntil(timeoutMillis = timeout) { session.model.coverFile.value != null }
                val temporary = requireNotNull(session.model.coverFile.value)
                compose.runOnIdle { session.snackbar.currentSnackbarData?.dismiss() }
                enterEpisodeRange()
                compose.onNodeWithTag("registerBook").performClick()
                compose.onNodeWithTag("saveAsNewWork").assertIsEnabled().performClick()
                awaitSaved(session)

                val works = library.repository.works.first()
                assertEquals(2, works.size)
                val created = works.single { it.id != originalId }
                val copiedCover = requireNotNull(created.coverFileName)
                savedCovers += copiedCover
                assertEquals(title, created.title)
                assertEquals("COMIC", created.kind)
                assertEquals("만화 작가", created.authorDisplay)
                assertFalse(cover == copiedCover)
                assertArrayEquals(bytes, requireNotNull(storage.savedFileFor(copiedCover)).readBytes())
                assertArrayEquals(bytes, original.readBytes())
                assertEquals(before, library.repository.observeWorkDetail(originalId).first())
                assertOnlyIncomingEpisode(requireNotNull(library.repository.observeWorkDetail(created.id).first()), originalUrl = shortUrl)
                val link = library.repository.entries
                    .first()
                    .single { it.work.id == created.id }
                    .links
                    .single()
                assertEquals("$title\n$shortUrl", link.rawInput)
                assertEquals(ValueSource.SHARED_TEXT.name, link.urlSource)
                assertEquals(ValueSource.HTML.name, link.platformSource)
                assertFalse(temporary.exists())
            }
        }

    @Test
    fun aMissingWorkCoverCanBeSavedWithTheDefaultCover() =
        verifyUnreadableWorkCover { file ->
            assertTrue(file.delete())
        }

    @Test
    fun aDamagedWorkCoverCanBeSavedWithTheDefaultCover() =
        verifyUnreadableWorkCover { file ->
            file.writeText("손상된 이미지")
        }

    @Test
    fun usingLinkInfoThenSavingANovelDoesNotInheritEitherStoredWorksAuthorOrCover() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val comicCover = savedCover()
                val novelCover = savedCover()
                val comic = existingComic(library.repository, comicCover)
                val novel = library.repository.saveNewWork(NewWorkRequest(title, "LIGHT_NOVEL", "기존 소설 작가", coverFileName = novelCover))
                val before = listOf(comic, novel).map { library.repository.observeWorkDetail(it).first() }
                val coverBytes = listOf(comicCover, novelCover).associateWith { requireNotNull(storage.savedFileFor(it)).readBytes() }
                val session = show(library.repository, sharedText = "$title\n$url")
                awaitCandidates(session)
                compose.onNodeWithTag("workInfoCandidate-$comic").performClick()
                compose.onNodeWithTag("applyWorkInfo").performClick()
                awaitAction(session)
                compose.waitUntil(timeoutMillis = timeout) { session.model.coverFile.value != null }
                compose.onNodeWithText("링크 정보 사용").performClick()
                compose.waitUntil(timeoutMillis = timeout) {
                    session.model.state.value.kind == RegistrationKind.UNKNOWN && session.model.coverFile.value == null
                }
                compose.onNodeWithTag("registerBook").assertIsNotEnabled()
                assertEquals(
                    2,
                    library.repository.works
                        .first()
                        .size,
                )
                compose.onNodeWithTag("kind-LIGHT_NOVEL").performScrollTo().performClick()
                enterEpisodeRange()
                compose.onNodeWithTag("registerBook").performClick()
                compose.onNodeWithTag("matchingWork-$novel").assertIsDisplayed()
                compose.onNodeWithTag("matchingWork-$comic").assertDoesNotExist()
                compose.onNodeWithTag("saveAsNewWork").performClick()
                awaitSaved(session)

                val works = library.repository.works.first()
                assertEquals(3, works.size)
                val created = works.single { it.id != comic && it.id != novel }
                assertEquals(title, created.title)
                assertEquals("LIGHT_NOVEL", created.kind)
                assertNull(created.authorDisplay)
                assertNull(created.coverFileName)
                assertOnlyIncomingEpisode(requireNotNull(library.repository.observeWorkDetail(created.id).first()))
                assertEquals(before, listOf(comic, novel).map { library.repository.observeWorkDetail(it).first() })
                coverBytes.forEach { (name, bytes) -> assertArrayEquals(bytes, requireNotNull(storage.savedFileFor(name)).readBytes()) }
            }
        }

    @Test
    fun otherwiseIdenticalWorkChoicesShowAndSubmitTheirStoredWorkId() {
        val twins = listOf(2L, 7L).map { id -> WorkDetailRecord(Work(id, title, "COMIC"), emptyList()) }
        val request = NewWorkRequest(
            title = title,
            kind = "COMIC",
            items = listOf(
                NewWorkItem(Platform.RIDI, EditionUnit.VOLUME, ranges = listOf(1L..1L, 4L..6L)),
                NewWorkItem(Platform.NAVER_SERIES, EditionUnit.EPISODE, ranges = listOf(9L..9L)),
            ),
        )
        var addedTo: Long? = null
        compose.setContent {
            RegistrationWorkChoiceDialog(
                choice = RegistrationWorkChoice(twins, request, emptyMap()),
                saving = false,
                onDismiss = {},
                onSaveAsNew = {},
                onAdd = { addedTo = it },
            )
        }
        compose.onNodeWithText("리디 · 1권, 4~6권").assertIsDisplayed()
        compose.onNodeWithText("네이버 시리즈 · 9화").assertIsDisplayed()
        compose.onNodeWithText("작가 미상 · 만화 · 작품 #2").performScrollTo().performClick()
        compose.onNodeWithTag("addToExistingWork").performClick()
        compose.runOnIdle { assertEquals(2L, addedTo) }
    }

    @Test
    fun dismissingCandidatesKeepsLinkInfoAndARepeatLookupRequiresASelectionAgain() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val comic = library.repository.saveNewWork(NewWorkRequest(title, "COMIC", "만화 작가"))
                val novel = library.repository.saveNewWork(NewWorkRequest(title, "LIGHT_NOVEL", "소설 작가"))
                val session = show(library.repository, sharedText = url, linkAuthor = "링크 작가")
                awaitCandidates(session)
                compose.onNodeWithTag("workInfoCandidate-$comic").performClick()
                compose.onNodeWithText("링크 정보 유지").performClick()
                compose.onNodeWithTag("workInfoCandidateDialog").assertDoesNotExist()
                compose.runOnIdle {
                    assertEquals("링크 작가", session.model.state.value.author)
                    assertEquals(RegistrationKind.UNKNOWN, session.model.state.value.kind)
                    assertNull(session.model.linkInfoAction.value)
                }
                fetch()
                awaitCandidates(session)
                compose.onNodeWithTag("workInfoCandidate-$comic").assertIsNotSelected()
                compose.onNodeWithTag("workInfoCandidate-$novel").assertIsNotSelected()
                compose.onNodeWithTag("applyWorkInfo").assertIsNotEnabled()
                compose.onNodeWithTag("workInfoCandidate-$comic").performClick()
                compose.onNodeWithTag("applyWorkInfo").performClick()
                awaitAction(session)
                compose.runOnIdle { session.snackbar.currentSnackbarData?.dismiss() }
                compose.onNodeWithTag("unit-episode-1").performScrollTo().performClick()
                compose.onNodeWithTag("registerBook").performClick()
                compose.onNodeWithTag("matchingWorkDialog").assertIsDisplayed()
                compose.onNodeWithTag("addToExistingWork").assertIsEnabled()
                compose.onNodeWithTag("saveAsNewWork").assertIsEnabled()
                compose.runOnIdle { assertEquals(1, session.lookups) }
            }
        }

    @Test
    fun anOldSnackbarActionCannotReplaceTheResultOfANewerLinkLookup() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                library.repository.saveNewWork(NewWorkRequest(title, "COMIC", "이전 작가"))
                library.repository.saveNewWork(NewWorkRequest("다른 작품", "LIGHT_NOVEL", "현재 작가"))
                val session = show(library.repository, sharedText = url)
                awaitAction(session)
                val old = compose.runOnIdle { requireNotNull(session.snackbar.currentSnackbarData) }
                compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement(otherUrl)
                compose.onNodeWithTag("kind-UNKNOWN").performScrollTo().performClick()
                fetch()
                awaitAction(session)
                compose.runOnIdle {
                    old.performAction()
                    assertEquals("다른 작품", session.model.state.value.title)
                    assertEquals("현재 작가", session.model.state.value.author)
                    assertEquals(RegistrationKind.LIGHT_NOVEL, session.model.state.value.kind)
                    assertEquals(
                        otherUrl,
                        session.model.linkInfoAction.value
                            ?.source
                            ?.originalUrl,
                    )
                }
                compose.onNodeWithText("링크 정보 사용").performClick()
                compose.waitUntil(timeoutMillis = timeout) { session.model.state.value.kind == RegistrationKind.UNKNOWN }
                compose.onNodeWithTag("registerBook").assertIsNotEnabled()
                compose.runOnIdle {
                    assertEquals("", session.model.state.value.author)
                    assertEquals(2, session.lookups)
                }
            }
        }

    @Test
    fun aQueuedSnackbarActionIsRemovedWhenTheUserEditsTheCurrentTitle() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                library.repository.saveNewWork(NewWorkRequest(title, "COMIC", "저장 작가"))
                val session =
                    show(library.repository) { onAction(RegistrationAction.LinkChanged(1, url)) }
                compose.runOnIdle {
                    session.model.viewModelScope.launch {
                        session.snackbar.showSnackbar(message = "먼저 표시한 안내", duration = SnackbarDuration.Indefinite)
                    }
                }
                fetch()
                compose.waitUntil(timeoutMillis = timeout) {
                    session.model.linkInfoAction.value != null &&
                        !session.model.state.value.inputLocked
                }
                compose.runOnIdle {
                    assertEquals(
                        "먼저 표시한 안내",
                        session.snackbar.currentSnackbarData
                            ?.visuals
                            ?.message,
                    )
                }
                compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement("직접 고친 제목")
                compose.runOnIdle { session.snackbar.currentSnackbarData?.dismiss() }
                compose.waitUntil(timeoutMillis = timeout) { session.snackbar.currentSnackbarData == null }
                compose.onNodeWithText("링크 정보 사용").assertDoesNotExist()
                compose.runOnIdle {
                    assertEquals("직접 고친 제목", session.model.state.value.title)
                    assertNull(session.model.linkInfoAction.value)
                }
            }
        }

    @Test
    fun stoppingAndReturningToTheScreenDoesNotReplayTheActionOrAcceptTheOldOne() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                library.repository.saveNewWork(NewWorkRequest(title, "COMIC", "저장 작가"))
                val session = show(library.repository, sharedText = url)
                awaitAction(session)
                val old = compose.runOnIdle { requireNotNull(session.snackbar.currentSnackbarData) }
                compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
                assertNull(session.model.linkInfoAction.value)
                compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
                compose.waitUntil(timeoutMillis = timeout) { session.snackbar.currentSnackbarData == null }
                compose.runOnIdle {
                    old.performAction()
                    assertEquals("저장 작가", session.model.state.value.author)
                    assertEquals(RegistrationKind.COMIC, session.model.state.value.kind)
                }
                compose.onNodeWithText("링크 정보 사용").assertDoesNotExist()
            }
        }

    @Test
    fun aDismissedSnackbarIsNotShownAgainAfterKeepingTheDraftForAnIncomingShare() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                library.repository.saveNewWork(NewWorkRequest(title, "COMIC"))
                val session =
                    show(library.repository) { onAction(RegistrationAction.LinkChanged(1, url)) }
                fetch()
                awaitAction(session)
                compose.runOnIdle { session.snackbar.currentSnackbarData?.dismiss() }
                compose.waitUntil(timeoutMillis = timeout) { session.model.linkInfoAction.value == null }
                compose.runOnIdle { session.incoming.value = true }
                compose.onNodeWithText("계속 작성").performClick()
                compose.runOnIdle {
                    assertFalse(session.incoming.value)
                    assertNull(session.snackbar.currentSnackbarData)
                    assertEquals(RegistrationKind.COMIC, session.model.state.value.kind)
                }
            }
        }

    @Test
    fun longTitlesInDarkThemeRemainScrollableAtTheConfiguredFontScale() {
        val author = "글 이서현 · 그림 김도윤 · 원작 정다은"
        val candidates = RegistrationWorkInfoCandidates(
            requestId = 1,
            itemId = 1,
            originalUrl = url,
            works = (1L..12L).map { id ->
                WorkDetailRecord(
                    Work(
                        id = id,
                        title = "긴 제목과 부제가 함께 있는 작품 $id",
                        kind = if (id % 2L ==
                            0L
                        ) {
                            "LIGHT_NOVEL"
                        } else {
                            "COMIC"
                        },
                        authorDisplay = author,
                    ),
                    emptyList(),
                )
            },
        )
        var selected: Long? = null
        val expectedScale = InstrumentationRegistry
            .getArguments()
            .getString("sekari.expectedFontScale")
            ?.toFloat() ?: instrumentation.targetContext.resources.configuration.fontScale
        compose.setContent {
            SekariTheme(darkTheme = true) {
                RegistrationWorkInfoDialog(
                    candidates = candidates,
                    onDismiss = {},
                    onSelect = { selected = it },
                )
            }
        }
        compose.onNodeWithTag("applyWorkInfo").assertIsNotEnabled()
        compose
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
            .performScrollToNode(hasTestTag("workInfoCandidate-12"))
        compose
            .onNodeWithTag("workInfoCandidate-12")
            .assertTextContains("$author · 라이트노벨")
            .performClick()
            .assertIsSelected()
        compose
            .onNodeWithText("긴 제목과 부제가 함께 있는 작품 12", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                val layouts = mutableListOf<TextLayoutResult>()
                assertTrue(action(layouts))
                assertEquals(
                    expectedScale,
                    layouts
                        .single()
                        .layoutInput.density.fontScale,
                )
            }
        screenshot("work-info-candidates-large-dark.png")
        compose.onNodeWithTag("applyWorkInfo").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(12L, selected) }
    }

    private fun verifyUnreadableWorkCover(damage: (File) -> Unit) {
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val originalName = savedCover()
                val original = requireNotNull(storage.savedFileFor(originalName))
                val bytes = original.readBytes()
                val delegate = TestCoverRepository(storage)
                lateinit var copy: File
                val covers = object : CoverRepository by delegate {
                    override suspend fun copySavedCover(fileName: String): String? {
                        val name = requireNotNull(delegate.copySavedCover(fileName))
                        copy = requireNotNull(storage.fileFor(name))
                        damage(copy)
                        return name
                    }
                }
                val originalId = library.repository.saveNewWork(NewWorkRequest(title, "COMIC", coverFileName = originalName))
                val session = show(library.repository, sharedText = url, covers = covers)

                compose.waitUntil(timeoutMillis = timeout) { session.model.coverPreview.value == RegistrationCoverPreview.Failed }
                compose
                    .onNodeWithTag("pickCover")
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "표지를 불러오지 못했어요"))
                compose
                    .onNodeWithTag("registerBook")
                    .assertIsEnabled()
                    .performClick()
                compose.onNodeWithTag("saveAsNewWork").performClick()
                awaitSaved(session)

                val registered = library.repository.works
                    .first()
                    .single { it.id != originalId }
                assertNull(registered.coverFileName)
                assertArrayEquals(bytes, original.readBytes())
                assertFalse(copy.exists())
            }
        }
    }

    private suspend fun existingComic(
        repository: LibraryRepository,
        cover: String,
    ): Long =
        repository.saveNewWork(
            NewWorkRequest(
                title,
                "COMIC",
                "만화 작가",
                coverFileName = cover,
                items = listOf(
                    NewWorkItem(Platform.RIDI, EditionUnit.VOLUME, rawInput = "https://ridibooks.com/books/123", ranges = listOf(1L..3L)),
                    NewWorkItem(
                        Platform.KAKAO_PAGE,
                        EditionUnit.EPISODE,
                        rawInput = "https://page.kakao.com/content/123",
                        ranges = listOf(8L..10L),
                    ),
                ),
            ),
        )

    private fun enterEpisodeRange() {
        compose.onNodeWithTag("unit-episode-1").performScrollTo().performClick()
        compose.onNodeWithTag("range-start-2").performScrollTo().performTextReplacement("4")
        compose.onNodeWithTag("range-end-2").performScrollTo().performTextReplacement("6")
    }

    private fun awaitSaved(session: Session) {
        compose.waitUntil(timeoutMillis = timeout) { session.model.closed.value && !session.model.saving.value }
    }

    private fun assertOnlyIncomingEpisode(
        record: WorkDetailRecord,
        originalUrl: String = url,
    ) {
        val edition = record.editions.single()
        assertEquals(EditionUnit.EPISODE, edition.edition.unit)
        val link = edition.holdings.single()
        assertEquals(Platform.NAVER_SERIES.name, link.platform)
        assertEquals(originalUrl, link.url)
        assertEquals(url, link.finalUrl)
        assertEquals(listOf(4L..6L), link.ranges.map { it.startNumber..it.endNumber })
    }

    private fun show(
        repository: LibraryRepository,
        sharedText: String? = null,
        covers: CoverRepository = TestCoverRepository(storage),
        linkAuthor: String? = null,
        finalUrl: String? = null,
        initialize: RegistrationViewModel.() -> Unit = {},
    ): Session {
        lateinit var created: Session
        instrumentation.runOnMainSync {
            val model = RegistrationViewModel(
                covers = covers,
                lookupMetadata = LookupRegistrationMetadataUseCase(
                    WorkMetadataRepository { input ->
                        created.lookups++
                        MetadataLookupResult.Success(
                            WorkMetadataResult(
                                originalUrl = input,
                                finalUrl = finalUrl ?: input,
                                resolvedPlatform = Platform.NAVER_SERIES,
                                metadata = WorkMetadata(
                                    title = MetadataCandidate(if (input == otherUrl) "다른 작품" else title, ValueSource.HTML),
                                    authorDisplay = linkAuthor?.let { MetadataCandidate(it, ValueSource.HTML) },
                                ),
                            ),
                        )
                    },
                ),
                library = repository,
            ).apply(initialize)
            created = Session(model)
            store.put("registration", model)
        }
        session = created
        compose.setContent {
            SekariTheme(darkTheme = false) {
                RegistrationContent(
                    model = created.model,
                    snackbar = created.snackbar,
                    onMessage = {},
                    onClose = {},
                    sharedText = sharedText,
                    hasIncomingShare = created.incoming.value,
                    onKeepCurrentDraft = { created.incoming.value = false },
                )
            }
        }
        if (sharedText == null) {
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)).performSemanticsAction(SemanticsActions.Expand)
        }
        return created
    }

    private fun fetch() {
        compose
            .onNodeWithTag("fetchMetadata-1")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
    }

    private fun awaitCandidates(session: Session) {
        compose.waitUntil(timeoutMillis = timeout) {
            session.model.workInfoCandidates.value != null &&
                !session.model.state.value.inputLocked
        }
        compose.onNodeWithTag("workInfoCandidateDialog").assertIsDisplayed()
    }

    private fun awaitAction(session: Session) {
        compose.waitUntil(timeoutMillis = timeout) {
            session.snackbar.currentSnackbarData
                ?.visuals
                ?.actionLabel == "링크 정보 사용"
        }
        compose.onNodeWithText("링크 정보 사용").assertIsDisplayed()
    }

    private suspend fun savedCover(): String {
        val file = requireNotNull(storage.fileFor("${UUID.randomUUID()}.png"))
        file.parentFile?.mkdirs()
        val bitmap = Bitmap.createBitmap(24, 36, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        val saved = storage.persistCover(file)
        storage.delete(file.name)
        savedCovers += saved
        return saved
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val output = InstrumentationRegistry
            .getArguments()
            .getString("additionalTestOutputDir")
            ?.let(::File) ?: requireNotNull(instrumentation.targetContext.getExternalFilesDir(null))
        val directory = File(output, "work-info-ui")
        check(directory.isDirectory || directory.mkdirs())
        File(directory, name).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }

    private class Session(
        val model: RegistrationViewModel,
    ) {
        val snackbar = SnackbarHostState()
        val incoming = mutableStateOf(false)
        var lookups = 0
    }
}
