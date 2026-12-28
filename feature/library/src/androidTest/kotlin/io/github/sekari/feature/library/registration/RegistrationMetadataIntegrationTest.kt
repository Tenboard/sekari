package io.github.sekari.feature.library.registration

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.provider.MediaStore
import android.view.View
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.Work
import io.github.sekari.data.metadata.KakaoPageTarget
import io.github.sekari.data.metadata.LocalMetadataServer
import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.MetadataLookupResult
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.MAX_WORK_TITLE_LENGTH
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.repository.WorkMetadataRepository
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.usecase.ObserveWorkDetailUseCase
import io.github.sekari.feature.library.registration.metadata.KakaoMetadataWebView
import io.github.sekari.feature.library.registration.metadata.KakaoWebViewResult
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class RegistrationMetadataIntegrationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store = ViewModelStore()
    private var session: Session? = null

    @After
    fun closeSession() =
        runBlocking<Unit> {
            instrumentation.runOnMainSync {
                session?.runtime?.close()
                store.clear()
            }
            withTimeout(5_000) {
                session
                    ?.model
                    ?.viewModelScope
                    ?.coroutineContext
                    ?.get(Job)
                    ?.join()
            }
        }

    @Test
    fun closingHidesTheFormAndWaitsForCoverCleanup() {
        val deletion = CompletableDeferred<Unit>()
        val files = TestCoverRepository(CoverStorage(instrumentation.targetContext))
        val recovering = object : CoverRepository by files {
            override suspend fun delete(fileName: String) {
                deletion.await()
                files.delete(fileName)
            }
        }
        try {
            val session = showRegistration(covers = recovering)
            val file = selectManualCover(session)
            compose.runOnIdle { session.model.closeRegistration() }
            compose.onNodeWithContentDescription("등록 화면 닫는 중").assertIsDisplayed()
            compose.onNodeWithTag("link-1").assertDoesNotExist()
            assertFalse(session.closeRequested.isCompleted)
            deletion.complete(Unit)
            compose.waitUntil(5.seconds.inWholeMilliseconds) { session.closeRequested.isCompleted }
            assertFalse(file.exists())
        } finally {
            deletion.complete(Unit)
        }
    }

    @Test
    fun receivingAShareWhileEditingLetsTheUserKeepOrDiscardTheManualDraft() {
        val session = showRegistration()
        val title = compose.onNodeWithTag("registrationTitle")
        title.performScrollTo().performTextReplacement("작성 중인 작품")
        compose.runOnIdle { session.incomingShare.value = true }

        compose.onNodeWithText("계속 작성").assertIsDisplayed().performClick()
        title.assertIsEnabled().assertTextContains("작성 중인 작품")
        compose.runOnIdle {
            assertFalse(session.incomingShare.value)
            assertFalse(session.closeRequested.isCompleted)
            session.incomingShare.value = true
        }

        compose.onNodeWithText("버리고 열기").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { session.closeRequested.isCompleted }
        compose.runOnIdle {
            assertTrue(session.model.closed.value)
            assertTrue(session.resolvedUrls.isEmpty())
        }
    }

    @Test
    fun buttonResolvesSharedUrlParsesRenderedHtmlAndReusesTheSuccessfulResult() {
        val resolved = CompletableDeferred<Unit>()
        val session = showRegistration { originalUrl ->
            resolved.await()
            target(originalUrl)
        }
        val sharedText = "$ORIGINAL_URL [카카오페이지] 공유 제목 | 공유 작가"
        startFetch(sharedText)

        assertInputsLocked()
        compose.runOnIdle {
            assertNull(session.runtime)
            assertEquals(listOf(ORIGINAL_URL), session.resolvedUrls)
        }
        resolved.complete(Unit)
        awaitJavascriptReady(session)
        assertInputsLocked()
        compose.runOnIdle {
            val webView = checkNotNull(session.runtime).view
            assertTrue(webView.width > 0 && webView.height > 0)
            assertFalse(webView.isFocusable)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, webView.importantForAccessibility)
            assertTrue(session.webViewTimeout in 1L until 15_000L)
            assertEquals("", session.model.state.value.title)
        }
        compose.onNodeWithTag("metadataStatus").performScrollTo()
        captureScreenshot("registration-metadata-loading.png")
        publishMetadata(session)
        compose.waitUntil(8_000) { session.model.state.value.metadata is RegistrationMetadataState.Succeeded }

        compose
            .onNodeWithTag("registrationTitle")
            .performScrollTo()
            .assertIsEnabled()
            .assertTextContains("합성 검증 작품")
        compose.onNodeWithTag("registrationAuthor").assertTextContains("합성 작가")
        compose.runOnIdle {
            val item = session.model.state.value.items
                .single()
            val result = checkNotNull(item.metadataResult)
            assertEquals(sharedText, item.rawLink)
            assertEquals(ORIGINAL_URL, result.originalUrl)
            assertEquals(TARGET_URL, result.finalUrl)
            assertEquals("https://dn-img-page.kakao.com/synthetic-cover.jpg", result.metadata.coverImageUrl?.value)
            assertTrue(checkNotNull(session.runtime).closed)
            assertFalse(session.model.state.value.inputLocked)
        }
        captureScreenshot("registration-metadata-success.png")
        clickFetchButton()
        compose.runOnIdle {
            assertEquals(1, session.resolvedUrls.size)
            assertEquals(1, session.createdCount)
            assertEquals(1, session.callbackCount)
        }
        assertEquals(1, session.requests.count { it == TARGET_URL })
    }

    @Test
    fun sharedPlatformHomeSkipsLookupAndSavesTheOriginalLinkWithAManualTitle() {
        val home = "https://ridibooks.com/?utm_source=share#top"
        InMemoryLibrary(instrumentation.targetContext).use { library ->
            val session = showRegistration(sharedText = home, library = library.repository)
            compose.onNodeWithText("플랫폼 홈 링크예요.", substring = true).performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("fetchMetadata-1").assertIsNotEnabled()
            compose.onNodeWithTag("metadataStatus").assertDoesNotExist()
            compose.onNodeWithTag("metadataStatus-1").assertDoesNotExist()
            compose.onNodeWithTag("link-1").assertTextContains(home)
            compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement("직접 입력한 작품")
            compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            compose
                .onNodeWithTag("registerBook")
                .assertIsEnabled()
                .performClick()
            compose.waitUntil(5_000) { session.model.closed.value }

            val entry = runBlocking {
                library.repository.entries
                    .first()
                    .single()
            }
            assertEquals("직접 입력한 작품", entry.work.title)
            assertEquals(home, entry.links.single().url)
            assertTrue(session.resolvedUrls.isEmpty())
            assertEquals(0, session.createdCount)
        }
    }

    @Test
    fun pastedPlatformPagesShowGuidanceAndAShortLinkStopsAtTheHomeRedirect() {
        val short = "https://naver.me/5FERtD2Z"
        LocalMetadataServer().use { server ->
            server.redirect("https://series.naver.com/")
            val session = showRegistration(lookupMetadata = server.lookup::lookup)
            val field = compose.onNodeWithTag("link-1")
            val fetch = compose.onNodeWithTag("fetchMetadata-1")
            field.performScrollTo().performTextReplacement("https://series.naver.com")
            closeSoftKeyboard()
            compose.onNodeWithText("플랫폼 홈 링크예요.", substring = true).performScrollTo().assertIsDisplayed()
            fetch.assertIsNotEnabled()
            field.performScrollTo().performTextReplacement("https://series.naver.com/search")
            closeSoftKeyboard()
            compose.onNodeWithText("이 링크에서는 작품 정보를 불러올 수 없어요.", substring = true).performScrollTo().assertIsDisplayed()
            fetch.assertIsNotEnabled()
            assertEquals(0, server.requestCount)

            startFetch(short)
            compose.waitUntil(5_000) { session.model.state.value.metadata is RegistrationMetadataState.Failed }
            compose
                .onNodeWithTag("metadataStatus-1")
                .performScrollTo()
                .assertTextContains("이 링크에서는 작품 정보를 불러올 수 없어요. 직접 입력할 수 있어요.")
            field.assertTextContains(short)
            compose.onNodeWithTag("registrationTitle").assertIsEnabled()
            assertEquals(listOf(short), session.resolvedUrls)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun loadingTheSeriesShortLinkCorrectsThePlatformAndReusesCachedMetadata() {
        val original = "https://naver.me/sampleN1"
        val detail = "https://m.series.naver.com/comic/detail.series?productNo=20000001"
        LocalMetadataServer().use { server ->
            server.redirect(detail)
            server.html(syntheticHtml("naver-series-detail.html"))
            val session = showRegistration(lookupMetadata = server.lookup::lookup)
            choosePlatform(Platform.RIDI)
            compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("unit-volume-1").performScrollTo().performClick()
            compose.onNodeWithTag("range-start-2").performScrollTo().performTextReplacement("1")
            compose.onNodeWithTag("range-end-2").performScrollTo().performTextReplacement("3")
            startFetch(original)
            compose.waitUntil(5_000) { session.model.state.value.metadata is RegistrationMetadataState.Succeeded }
            awaitCover("표지를 불러오지 못했어요")
            compose.onNodeWithTag("registrationTitle").assertTextContains("유리 섬의 편지")
            compose.onNodeWithTag("registrationAuthor").assertTextContains("Hana Bori, Min Duru")
            compose.onNodeWithTag("linkFacts-1").performScrollTo().performClick()
            dialogText(original).assertIsDisplayed()
            dialogText("확인한 최종 링크").assertIsDisplayed()
            dialogText(detail).assertIsDisplayed()
            dialogText("닫기").performClick()
            compose.runOnIdle {
                val item = session.model.state.value.items
                    .single()
                assertEquals(original, item.rawLink)
                assertEquals(detail, item.metadataResult?.finalUrl)
                assertEquals(Platform.NAVER_SERIES, item.platform)
                assertEquals(RegistrationRange(2, "1", "3"), item.ranges.single())
                assertEquals(listOf(original), session.resolvedUrls)
                assertEquals(0, session.createdCount)
                assertEquals(
                    detail,
                    session.model
                        .createNewWorkRequest()
                        .items
                        .single()
                        .metadata
                        ?.finalUrl,
                )
            }
            choosePlatform(Platform.RIDI)
            compose.runOnIdle { assertThrows(IllegalArgumentException::class.java) { session.model.createNewWorkRequest() } }
            clickFetchButton()
            compose.runOnIdle {
                assertEquals(
                    Platform.NAVER_SERIES,
                    session.model
                        .createNewWorkRequest()
                        .items
                        .single()
                        .platform,
                )
            }
            val edited = "https://ridibooks.com/books/9000302"
            compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement(edited)
            compose.onNodeWithTag("linkFacts-1").performScrollTo().performClick()
            dialogText(edited).assertIsDisplayed()
            dialogText(detail).assertDoesNotExist()
            dialogText("확인한 최종 링크").assertDoesNotExist()
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun sharedRidiLinkLoadsItsTitleAndCoverOnceAndCancelLeavesRoomEmpty() {
        val context = instrumentation.targetContext
        val detail = "https://ridibooks.com/books/1000000001"
        val allowResponse = CompletableDeferred<Unit>()
        InMemoryLibrary(context).use { library ->
            LocalMetadataServer().use { server ->
                server.html(syntheticHtml("ridi-detail.html"))
                server.image(syntheticCoverPng())
                val session = showRegistration(
                    sharedText = detail,
                    library = library.repository,
                    loadCoverPreview = server.coverLoader(context.cacheDir)::load,
                    lookupMetadata = { url ->
                        allowResponse.await()
                        server.lookup.lookup(url)
                    },
                )
                assertInputsLocked()
                allowResponse.complete(Unit)
                awaitCover("불러온 표지")
                compose.onNodeWithTag("sharedWorkTitle").assertIsDisplayed().assertTextContains("유리 섬의 편지")
                compose.onNodeWithTag("registrationAuthor").assertTextContains("두루 민 그림, 보리 하나 글")
                val previewFile = (session.model.coverPreview.value as RegistrationCoverPreview.Ready).file
                assertTrue(previewFile.isFile)

                compose.onNodeWithTag("linkFacts-1").performScrollTo().performClick()
                dialogText(detail).assertIsDisplayed()
                dialogText("확인한 최종 링크").assertDoesNotExist()
                pressBack()
                compose.onNode(isDialog()).assertDoesNotExist()
                compose.onNodeWithTag("link-1").assertTextContains(detail)
                compose.onNodeWithTag("cancelSharedDraft").performClick()
                compose.waitUntil(5_000) { session.closeRequested.isCompleted }
                assertEquals(listOf(detail), session.resolvedUrls)
                assertEquals(2, server.requestCount)
                assertFalse(previewFile.exists())
                assertTrue(
                    runBlocking {
                        library.repository.works
                            .first()
                            .isEmpty()
                    },
                )
            }
        }
    }

    @Test
    fun ridiButtonShowsTheParsedCoverAndReusesItOnAnotherClick() {
        val detail = "https://ridibooks.com/books/1000000001"
        LocalMetadataServer().use { server ->
            server.html(syntheticHtml("ridi-detail.html"))
            server.image(syntheticCoverPng())
            val session = showRegistration(
                loadCoverPreview = server.coverLoader(instrumentation.targetContext.cacheDir)::load,
                lookupMetadata = server.lookup::lookup,
            )
            startFetch(detail)
            compose.waitUntil(8_000) { session.model.state.value.metadata is RegistrationMetadataState.Succeeded }
            awaitCover("불러온 표지")

            compose.onNodeWithTag("registrationTitle").assertTextContains("유리 섬의 편지")
            compose.onNodeWithTag("registrationAuthor").assertTextContains("두루 민 그림, 보리 하나 글")
            compose.runOnIdle {
                val item = session.model.state.value.items
                    .single()
                assertEquals(Platform.RIDI, item.platform)
                assertEquals(detail, item.metadataResult?.finalUrl)
                assertEquals(0, session.createdCount)
                assertEquals((session.model.coverPreview.value as RegistrationCoverPreview.Ready).file, session.model.coverFile.value)
            }
            clickFetchButton()
            awaitCover("불러온 표지")
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse)).performSemanticsAction(SemanticsActions.Collapse)
            compose.onNodeWithContentDescription("표지 바꾸기").assertIsDisplayed().assertHasClickAction()
            awaitCover("불러온 표지")
            assertEquals(2, server.requestCount)

            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)).performSemanticsAction(SemanticsActions.Expand)
            awaitCover("불러온 표지")
            val missingFile = (session.model.coverPreview.value as RegistrationCoverPreview.Ready).file
            assertTrue(missingFile.delete())
            server.image(syntheticCoverPng())
            clickFetchButton()
            compose.waitUntil(8_000) {
                val ready = session.model.coverPreview.value as? RegistrationCoverPreview.Ready
                ready != null && ready.file != missingFile && ready.file.isFile
            }
            awaitCover("불러온 표지")
            assertEquals(listOf(detail), session.resolvedUrls)
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun fetchShowsAnOverwriteNoticeAndAppliesLinkFieldsToRoom() {
        val title = "직접 입력한 다른 작품"
        val detail = "https://ridibooks.com/books/1000000001"
        val author = "두루 민 그림, 보리 하나 글"
        val context = instrumentation.targetContext
        InMemoryLibrary(context).use { library ->
            LocalMetadataServer().use { server ->
                val image = syntheticCoverPng()
                server.html(syntheticHtml("ridi-detail.html"))
                server.image(image)
                val session = showRegistration(
                    loadCoverPreview = server.coverLoader(context.cacheDir)::load,
                    lookupMetadata = server.lookup::lookup,
                    library = library.repository,
                )
                compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
                compose.onNodeWithTag("registrationAuthor").performScrollTo().performTextReplacement("직접 입력한 작가")
                val manual = selectManualCover(session)
                choosePlatform(Platform.NAVER_SERIES)
                compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement(detail)
                compose.onNodeWithText("덮어써요", substring = true).performScrollTo().assertIsDisplayed()
                assertEquals(0, server.requestCount)
                clickFetchButton()
                awaitCover("불러온 표지")
                compose.onNodeWithTag("registrationTitle").assertTextContains("유리 섬의 편지")
                compose.onNodeWithTag("registrationAuthor").assertTextContains(author)
                compose.waitUntil(5_000) { !manual.exists() && session.model.coverReadyForSave.value }
                val loaded = requireNotNull(session.model.coverFile.value)

                compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement("내가 고친 제목")
                compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
                compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement("리디 공유\n$detail")
                compose.runOnIdle {
                    assertEquals("내가 고친 제목", session.model.createNewWorkRequest().title)
                    assertEquals(loaded, session.model.coverFile.value)
                }
                clickFetchButton()
                awaitCover("불러온 표지")
                compose.onNodeWithTag("registrationTitle").assertTextContains("유리 섬의 편지")
                compose
                    .onNodeWithTag("registerBook")
                    .assertIsEnabled()
                    .performClick()
                compose.waitUntil(5_000) { session.model.closed.value }
                val name = requireNotNull(library.coverNames("유리 섬의 편지").single())
                val saved = requireNotNull(CoverStorage(context).savedFileFor(name))
                try {
                    assertArrayEquals(image, saved.readBytes())
                    assertEquals(listOf(detail), session.resolvedUrls)
                    assertEquals(2, server.requestCount)
                } finally {
                    saved.delete()
                }
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun fetchingAfterChoosingAnotherCoverRestoresTheCachedRidiCover() {
        val detail = "https://ridibooks.com/books/1000000001"
        LocalMetadataServer().use { server ->
            server.html(syntheticHtml("ridi-detail.html"))
            server.image(syntheticCoverPng())
            val session = showRegistration(
                loadCoverPreview = server.coverLoader(instrumentation.targetContext.cacheDir)::load,
                lookupMetadata = server.lookup::lookup,
            )
            compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement("유리 섬의 편지")
            assertPersistedCover(session, expected = null)
            startFetch(detail)
            awaitCover("불러온 표지")

            val previousPreview = session.model.coverPreview.value as RegistrationCoverPreview.Ready
            assertTrue(previousPreview.file.isFile)
            val manualFile = selectManualCover(session)
            compose.runOnIdle { session.model.onCoverPreviewDecoded(previousPreview, success = true) }
            awaitCover("선택한 표지")
            assertEquals(manualFile, session.model.coverFile.value)
            assertPersistedCover(session, expected = manualFile)
            clickFetchButton()

            awaitCover("불러온 표지")
            compose.waitUntil(5_000) { session.model.coverFile.value == previousPreview.file && !manualFile.exists() }
            val restored = session.model.coverPreview.value as RegistrationCoverPreview.Ready
            assertEquals(previousPreview.file, restored.file)
            assertTrue(restored.file.isFile)
            assertPersistedCover(session, expected = restored.file)
            compose.onNodeWithTag("registrationTitle").assertTextContains("유리 섬의 편지")
            assertEquals(listOf(detail), session.resolvedUrls)
            assertEquals(2, server.requestCount)
            compose.runOnIdle { session.model.closeRegistration() }
            compose.waitUntil(5_000) { session.model.closed.value && !restored.file.exists() }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun retryAfterCachedFileEvictionRequestsOnlyTheImageAndKeepsTheManualCoverOnFailure() {
        val detail = "https://ridibooks.com/books/1000000001"
        LocalMetadataServer().use { server ->
            server.html(syntheticHtml("ridi-detail.html"))
            server.image(syntheticCoverPng())
            val session = showRegistration(
                loadCoverPreview = server.coverLoader(instrumentation.targetContext.cacheDir)::load,
                lookupMetadata = server.lookup::lookup,
            )
            startFetch(detail)
            awaitCover("불러온 표지")
            val cachedFile = (session.model.coverPreview.value as RegistrationCoverPreview.Ready).file
            val manualFile = selectManualCover(session)
            assertTrue(cachedFile.delete())

            clickFetchButton()
            compose.waitUntil(8_000) { session.model.coverPreview.value == RegistrationCoverPreview.Failed }
            awaitCover("선택한 표지")
            assertEquals(manualFile, session.model.coverFile.value)
            assertTrue(manualFile.isFile)
            assertEquals(listOf(detail), session.resolvedUrls)
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun failedCoverRequestsAndCorruptFilesKeepTheManualCoverUntilRetrySucceeds() {
        val detail = "https://ridibooks.com/books/1000000001"
        LocalMetadataServer().use { server ->
            server.html(syntheticHtml("ridi-detail.html"))
            val loader = server.coverLoader(instrumentation.targetContext.cacheDir)
            val candidates = CopyOnWriteArrayList<File>()
            val session = showRegistration(
                loadCoverPreview = { url -> loader.load(url)?.also(candidates::add) },
                lookupMetadata = server.lookup::lookup,
            )
            val manualFile = selectManualCover(session)
            startFetch(detail)

            compose.waitUntil(8_000) { session.model.coverPreview.value == RegistrationCoverPreview.Failed }
            awaitCover("선택한 표지")
            assertEquals(2, server.requestCount)
            assertTrue(candidates.isEmpty())
            assertEquals(manualFile, session.model.coverFile.value)
            assertTrue(manualFile.isFile)

            server.image("invalid png".encodeToByteArray())
            clickFetchButton()
            compose.waitUntil(8_000) { candidates.isNotEmpty() && session.model.coverPreview.value == RegistrationCoverPreview.Failed }
            awaitCover("선택한 표지")
            assertEquals(manualFile, session.model.coverFile.value)
            assertTrue(manualFile.isFile)
            val brokenFile = candidates.single()
            compose.waitUntil(5_000) { !brokenFile.exists() }
            assertPersistedCover(session, expected = manualFile)
            compose.onNodeWithTag("registrationTitle").assertTextContains("유리 섬의 편지")

            server.image(syntheticCoverPng())
            clickFetchButton()
            awaitCover("불러온 표지")
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun retryingAnUndecodableCoverReusesTheMetadataAndLoadsANewCoverFile() {
        val detail = "https://ridibooks.com/books/1000000001"
        LocalMetadataServer().use { server ->
            server.html(syntheticHtml("ridi-detail.html"))
            server.image("invalid png".encodeToByteArray())
            server.image(syntheticCoverPng())
            val session = showRegistration(
                loadCoverPreview = server.coverLoader(instrumentation.targetContext.cacheDir)::load,
                lookupMetadata = server.lookup::lookup,
            )
            startFetch(detail)

            awaitCover("표지를 불러오지 못했어요")
            compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains("유리 섬의 편지")
            compose.onNodeWithTag("registrationAuthor").performScrollTo().performTextReplacement("직접 수정한 작가")
            assertEquals(2, server.requestCount)

            clickFetchButton()
            awaitCover("불러온 표지")
            compose.onNodeWithTag("registrationAuthor").assertTextContains("두루 민 그림, 보리 하나 글")
            assertEquals(listOf(detail), session.resolvedUrls)
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun registerButtonSavesTheFetchedRidiCoverWithoutAnotherRequest() {
        val context = instrumentation.targetContext
        InMemoryLibrary(context).use { library ->
            LocalMetadataServer().use { server ->
                val image = syntheticCoverPng()
                server.html(syntheticHtml("ridi-detail.html"))
                server.image(image)
                val session = showRegistration(
                    loadCoverPreview = server.coverLoader(context.cacheDir)::load,
                    lookupMetadata = server.lookup::lookup,
                    library = library.repository,
                )
                startFetch("https://ridibooks.com/books/1000000001")
                awaitCover("불러온 표지")
                val preview = (session.model.coverPreview.value as RegistrationCoverPreview.Ready).file
                compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
                compose
                    .onNodeWithTag("registerBook")
                    .assertIsEnabled()
                    .performClick()
                compose.waitUntil(5_000) { session.model.closed.value }
                val name = requireNotNull(library.coverNames("유리 섬의 편지").single())
                val saved = requireNotNull(CoverStorage(context).savedFileFor(name))
                try {
                    assertFalse(preview.exists())
                    assertArrayEquals(image, saved.readBytes())
                    assertEquals(2, server.requestCount)
                } finally {
                    saved.delete()
                }
            }
        }
    }

    @Test
    fun registerButtonSavesTitleOnlyOnceAcrossRepeatedClicks() {
        InMemoryLibrary(instrumentation.targetContext).use { library ->
            val proceed = CompletableDeferred<Unit>()
            val repository = TestRegistrationRepository {
                proceed.await()
                library.repository.saveNewWork(it)
            }
            val session = showRegistration(library = repository)
            val title = "표지 없는 작품"
            compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
            compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            val button = compose.onNodeWithTag("registerBook").assertIsEnabled()
            try {
                button.performSemanticsAction(SemanticsActions.OnClick) { click ->
                    click()
                    click()
                }
                button.assertIsNotEnabled()
                compose.onNodeWithTag("registrationTitle").assertIsNotEnabled()
            } finally {
                proceed.complete(Unit)
            }
            compose.waitUntil(5_000) { session.model.closed.value }
            assertEquals(listOf<String?>(null), library.coverNames(title))
        }
    }

    @Test
    fun singleMatchingWorkShowsTheCurrentDraftAgainAfterCancel() {
        val title = "달빛 우체국"
        InMemoryLibrary(instrumentation.targetContext).use { library ->
            val holdings = NewWorkItem(Platform.RIDI, EditionUnit.VOLUME, ranges = listOf(1L..3L))
            runBlocking {
                library.repository.saveNewWork(NewWorkRequest(title, "COMIC", "한서윤", items = listOf(holdings)))
            }
            val session = showRegistration(library = library.repository)
            compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
            compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            choosePlatform(Platform.RIDI)
            compose.onNodeWithTag("unit-volume-1").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("range-start-2").performScrollTo().performTextReplacement("4")
            compose.onNodeWithTag("range-end-2").performScrollTo().performTextReplacement("6")
            compose.onNodeWithTag("registerBook").performClick()
            compose.waitUntil(5.seconds.inWholeMilliseconds) { session.model.workChoice.value != null && !session.model.saving.value }
            compose.onNodeWithText("리디 · 4~6권").assertIsDisplayed()
            compose.onNodeWithText("리디 · 1~3권").assertIsDisplayed()
            compose.onNodeWithTag("addToExistingWork").assertIsEnabled()
            compose.onNodeWithText("취소").performClick()

            compose.onNodeWithTag("range-end-2").performScrollTo().performTextReplacement("7")
            compose.onNodeWithTag("registerBook").performClick()
            compose.waitUntil(5.seconds.inWholeMilliseconds) { session.model.workChoice.value != null && !session.model.saving.value }
            compose.onNodeWithText("리디 · 4~7권").assertIsDisplayed()
            compose.onNodeWithText("리디 · 4~6권").assertDoesNotExist()
            compose.onNodeWithText("리디 · 1~3권").assertIsDisplayed()
        }
    }

    @Test
    fun matchingTitleAndKindLetsTheUserChooseWhichWorkReceivesTheHoldings() {
        val title = "동명 작품"
        InMemoryLibrary(instrumentation.targetContext).use { library ->
            val repository = library.repository
            val (first, second) = runBlocking {
                val request = NewWorkRequest(title = title, kind = "COMIC", authorDisplay = "같은 작가")
                val ridi = NewWorkItem(Platform.RIDI, EditionUnit.VOLUME, ranges = listOf(1L..3L))
                val series = NewWorkItem(Platform.NAVER_SERIES, EditionUnit.EPISODE, ranges = listOf(4L..6L))
                val first = repository.saveNewWork(request.copy(items = listOf(ridi)))
                val second = repository.saveNewWork(request.copy(items = listOf(series)))
                repository.saveNewWork(request.copy(kind = "LIGHT_NOVEL"))
                first to second
            }
            val session = showRegistration(library = repository)
            compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(" $title ")
            compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            choosePlatform(Platform.NAVER_SERIES)
            compose.onNodeWithTag("unit-volume-1").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("range-start-2").performScrollTo().performTextReplacement("2")
            compose.onNodeWithTag("range-end-2").performScrollTo().performTextReplacement("4")
            compose.onNodeWithTag("registerBook").performClick()

            compose.waitUntil(5_000) {
                session.model.workChoice.value != null && !session.model.saving.value
            }
            compose.onNodeWithTag("matchingWorkDialog").assertIsDisplayed()
            assertEquals(
                listOf(second, first),
                requireNotNull(session.model.workChoice.value).works.map { it.work.id },
            )
            compose.onNodeWithText("리디 · 1~3권", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("네이버 시리즈 · 4~6화", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("이번에 입력한 항목").assertIsDisplayed()
            compose.onNodeWithText("네이버 시리즈 · 2~4권").assertIsDisplayed()
            compose.onNodeWithTag("addToExistingWork").assertTextContains("선택한 작품에 추가")
            compose.onNodeWithText("작품 #", substring = true, useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("saveAsNewWork").assertIsEnabled()
            compose.onNodeWithTag("addToExistingWork").assertIsNotEnabled()
            compose.onNodeWithTag("matchingWork-$first").performScrollTo().performClick()
            compose.onNodeWithTag("addToExistingWork").assertIsEnabled().performClick()
            compose.waitUntil(5_000) { session.model.closed.value }

            runBlocking {
                val observeDetail = ObserveWorkDetailUseCase(repository)
                val saved = requireNotNull(observeDetail(first).first())
                val edition = saved.unitHoldings.single()
                assertEquals(LibraryHoldingUnit.VOLUME, edition.unit)
                assertEquals(
                    listOf(2L..4L),
                    edition.holdingsByPlatform
                        .getValue(Platform.NAVER_SERIES.name)
                        .single()
                        .numberRanges,
                )
                assertEquals(
                    listOf(1L..3L),
                    edition.holdingsByPlatform
                        .getValue(Platform.RIDI.name)
                        .single()
                        .numberRanges,
                )
                val otherEdition = requireNotNull(observeDetail(second).first()).unitHoldings.single()
                assertEquals(LibraryHoldingUnit.EPISODE, otherEdition.unit)
                assertEquals(
                    listOf(4L..6L),
                    otherEdition.holdingsByPlatform
                        .getValue(Platform.NAVER_SERIES.name)
                        .single()
                        .numberRanges,
                )
                assertEquals(3, repository.works.first().size)
            }
        }
    }

    @Test
    fun matchingWorksWithLinksAndNoHoldingsShowTheirEditionUnits() {
        val title = "동명 링크 작품"
        InMemoryLibrary(instrumentation.targetContext).use { library ->
            val repository = library.repository
            runBlocking {
                val request = NewWorkRequest(title = title, kind = "COMIC", authorDisplay = "같은 작가")
                val ridi = NewWorkItem(Platform.RIDI, EditionUnit.VOLUME, rawInput = "https://ridibooks.com/books/1019109406")
                repository.saveNewWork(request.copy(items = listOf(ridi)))
                repository.saveNewWork(request.copy(items = listOf(ridi.copy(unit = EditionUnit.EPISODE))))
            }
            val session = showRegistration(library = repository)
            compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
            compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            compose
                .onNodeWithTag("registerBook")
                .assertIsEnabled()
                .performSemanticsAction(SemanticsActions.OnClick)

            compose.waitUntil(5_000) {
                session.model.workChoice.value != null && !session.model.saving.value
            }
            compose.onNodeWithTag("matchingWorkDialog").assertIsDisplayed()
            compose.onNodeWithText("리디 · 단행본(권) · 보유 범위 없음", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("리디 · 연재(화) · 보유 범위 없음", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("작품 #", substring = true, useUnmergedTree = true).assertDoesNotExist()
        }
    }

    @Test
    fun matchingWorksShowThumbnailsOnlyForAvailableSavedCovers() {
        val context = instrumentation.targetContext
        val title = "표지 비교 작품"
        val cover = requireNotNull(CoverStorage(context).savedFileFor("${UUID.randomUUID()}.png"))
        try {
            cover.parentFile?.mkdirs()
            cover.writeBytes(syntheticCoverPng())
            InMemoryLibrary(context).use { library ->
                val repository = library.repository
                val (covered, missingCover) = runBlocking {
                    val request = NewWorkRequest(title = title, kind = "COMIC", coverFileName = cover.name)
                    val covered = repository.saveNewWork(request)
                    val missingCover = repository.saveNewWork(
                        request.copy(
                            authorDisplay = "다른 작가",
                            coverFileName = "${UUID.randomUUID()}.png",
                            items = listOf(NewWorkItem(Platform.RIDI, EditionUnit.VOLUME, ranges = listOf(2L..4L))),
                        ),
                    )
                    covered to missingCover
                }
                val session = showRegistration(library = repository)
                compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
                compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
                compose
                    .onNodeWithTag("registerBook")
                    .assertIsEnabled()
                    .performSemanticsAction(SemanticsActions.OnClick)

                compose.waitUntil(5_000) {
                    session.model.workChoice.value != null && !session.model.saving.value
                }
                compose.onNodeWithTag("matchingWorkDialog").assertIsDisplayed()
                compose.onNodeWithTag("matchingWorkCover-$covered", useUnmergedTree = true).assertIsDisplayed()
                compose.onNodeWithTag("matchingWorkCover-$missingCover", useUnmergedTree = true).assertDoesNotExist()
                compose.onNodeWithText("다른 작가 · 만화", useUnmergedTree = true).assertIsDisplayed()
                compose.onNodeWithText("리디 · 2~4권", useUnmergedTree = true).assertIsDisplayed()
            }
        } finally {
            cover.delete()
        }
    }

    @Test
    fun aDraftWithoutEditionUnitsCanOnlyBeRegisteredAsANewWork() {
        val title = "따로 등록할 동명 작품"
        val url = "https://ridibooks.com/books/1019109406"
        InMemoryLibrary(instrumentation.targetContext).use { library ->
            val repository = library.repository
            val original = runBlocking {
                val ridi = NewWorkItem(Platform.RIDI, EditionUnit.VOLUME, rawInput = url, ranges = listOf(1L..3L))
                val series = NewWorkItem(Platform.NAVER_SERIES, EditionUnit.EPISODE, ranges = listOf(4L..6L))
                val workId = repository.saveNewWork(NewWorkRequest(title = title, kind = "COMIC", items = listOf(ridi, series)))
                requireNotNull(repository.observeWorkDetail(workId).first())
            }
            val existing = original.work.id
            val session = showRegistration(library = repository)
            compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
            compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            compose
                .onNodeWithTag("registerBook")
                .assertIsEnabled()
                .performSemanticsAction(SemanticsActions.OnClick)

            compose.waitUntil(5_000) {
                session.model.workChoice.value != null && !session.model.saving.value
            }
            compose.onNodeWithTag("matchingWorkDialog").assertIsDisplayed()
            compose.onNodeWithText("입력한 항목 없음").assertIsDisplayed()
            compose.onNodeWithText("내 서재의 작품").assertIsDisplayed()
            compose.onNodeWithTag("addToExistingWork").assertTextContains("이 작품에 추가")
            compose.onNodeWithText("리디 · 1~3권", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("네이버 시리즈 · 4~6화", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("addToExistingWork").assertIsNotEnabled()
            compose.runOnIdle { session.model.addToExistingWork(existing) }
            compose.onNodeWithTag("matchingWorkDialog").assertIsDisplayed()
            compose.onNodeWithText("취소").performClick()
            compose.onNodeWithTag("matchingWorkDialog").assertDoesNotExist()
            compose.onNodeWithTag("registrationTitle").assertTextContains(title)
            assertEquals(
                existing,
                runBlocking {
                    repository
                        .findMatchingWorks(title, "COMIC")
                        .single()
                        .work.id
                },
            )

            choosePlatform(Platform.RIDI)
            compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement(url)
            compose
                .onNodeWithTag("registerBook")
                .assertIsEnabled()
                .performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(5_000) {
                session.model.workChoice.value != null && !session.model.saving.value
            }
            compose.onNodeWithTag("addToExistingWork").assertIsNotEnabled()
            compose.onNodeWithText("리디 · 권·화 미선택").assertIsDisplayed()
            compose.onNodeWithTag("saveAsNewWork").assertIsEnabled().performClick()
            compose.waitUntil(5_000) { session.model.closed.value }

            val works = runBlocking { repository.findMatchingWorks(title, "COMIC") }
            assertEquals(2, works.size)
            assertEquals(original, works.single { it.work.id == existing })
            assertNull(
                works
                    .single { it.work.id != existing }
                    .editions
                    .single()
                    .edition.unit,
            )
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun clearingTheViewModelAfterRoomCommitsKeepsTheOfflineCover() {
        val context = instrumentation.targetContext
        val title = "저장 완료 직후 종료"
        InMemoryLibrary(context).use { library ->
            val committed = CompletableDeferred<Unit>()
            val deliver = CompletableDeferred<Unit>()
            val repository = TestRegistrationRepository {
                val id = library.repository.saveNewWork(it)
                committed.complete(Unit)
                deliver.await()
                id
            }
            val session = showRegistration(library = repository)
            val job = requireNotNull(session.model.viewModelScope.coroutineContext[Job])
            try {
                compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
                val expected = selectManualCover(session).readBytes()
                compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
                compose
                    .onNodeWithTag("registerBook")
                    .assertIsEnabled()
                    .performClick()
                compose.waitUntil(5_000) { committed.isCompleted }
                compose.runOnIdle { store.clear() }
                deliver.complete(Unit)
                runBlocking { withTimeout(5_000) { job.join() } }
                val name = requireNotNull(library.coverNames(title).single())
                assertArrayEquals(expected, requireNotNull(CoverStorage(context).savedFileFor(name)).readBytes())
            } finally {
                deliver.complete(Unit)
                library.coverNames(title).filterNotNull().forEach { CoverStorage(context).savedFileFor(it)?.delete() }
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun emptyPreviewLeavesNoSavedFileAndAllowsRegistrationAfterPickingANewCover() {
        val context = instrumentation.targetContext
        val title = "표지 재선택 작품"
        InMemoryLibrary(context).use { library ->
            val requests = CopyOnWriteArrayList<NewWorkRequest>()
            val repository = TestRegistrationRepository { request ->
                requests += request
                library.repository.saveNewWork(request)
            }
            val session = showRegistration(library = repository)
            try {
                compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
                compose.onNodeWithTag("registrationAuthor").performScrollTo().performTextReplacement("직접 입력한 작가")
                compose.onNodeWithTag("kind-COMIC").performScrollTo().performClick()
                choosePlatform(Platform.RIDI)
                compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement("https://ridibooks.com/books/1019109406")
                compose.onNodeWithTag("unit-volume-1").performScrollTo().performClick()
                compose.onNodeWithTag("range-start-2").performScrollTo().performTextReplacement("2")
                compose.onNodeWithTag("range-end-2").performScrollTo().performTextReplacement("4")
                val preview = selectManualCover(session)
                val draft = session.model.state.value
                val savedDirectory = File(context.filesDir, "covers")
                val previousNames = savedDirectory.list().orEmpty().toSet()
                preview.writeBytes(byteArrayOf())

                val button = compose.onNodeWithTag("registerBook").assertIsEnabled()
                button.performClick()
                compose.waitUntil(5_000) { session.messages.isNotEmpty() && !session.model.saving.value }
                assertEquals("표지 파일이 비어 있습니다.", session.messages.single())
                assertTrue(requests.isEmpty())
                assertTrue(library.coverNames(title).isEmpty())
                assertEquals(previousNames, savedDirectory.list().orEmpty().toSet())
                assertFalse(session.model.closed.value)
                assertEquals(draft, session.model.state.value)
                button.assertIsEnabled()

                val replacement = selectManualCover(session, Color.BLUE)
                val expectedBytes = replacement.readBytes()
                button.performClick()
                compose.waitUntil(5_000) { session.model.closed.value }
                val name = requireNotNull(library.coverNames(title).single())
                assertEquals(draft.toNewWorkRequest().copy(coverFileName = name), requests.single())
                assertArrayEquals(expectedBytes, requireNotNull(CoverStorage(context).savedFileFor(name)).readBytes())
            } finally {
                requests.mapNotNull { it.coverFileName }.forEach { CoverStorage(context).savedFileFor(it)?.delete() }
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun registerButtonKeepsTheDraftOnFailureThenSavesTheSelectedCoverToRoom() {
        InMemoryLibrary(instrumentation.targetContext).use { library ->
            val storage = CoverStorage(instrumentation.targetContext)
            val attempts = CopyOnWriteArrayList<String>()
            val title = "직접 선택한 표지의 작품"
            val repository = TestRegistrationRepository { request ->
                attempts += requireNotNull(request.coverFileName)
                if (attempts.size == 1) throw IOException("테스트 저장 실패")
                library.repository.saveNewWork(request)
            }
            val session = showRegistration(library = repository)
            try {
                compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
                val preview = selectManualCover(session)
                val expected = preview.readBytes()
                compose.onNodeWithTag("kind-COMIC").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
                val button = compose.onNodeWithTag("registerBook").assertIsEnabled()
                button.performClick()
                compose.waitUntil(5_000) { attempts.size == 1 && !session.model.saving.value }
                assertTrue(library.coverNames(title).isEmpty())
                assertFalse(requireNotNull(storage.savedFileFor(attempts.single())).exists())
                assertTrue(preview.isFile)
                compose.onNodeWithTag("registrationTitle").assertTextContains(title)
                button.assertIsEnabled().performClick()
                compose.waitUntil(5_000) { session.model.closed.value }
                assertEquals(2, attempts.size)
                val name = requireNotNull(library.coverNames(title).single())
                assertEquals(attempts.last(), name)
                assertFalse(preview.exists())
                assertArrayEquals(expected, requireNotNull(storage.savedFileFor(name)).readBytes())
            } finally {
                attempts.forEach { storage.savedFileFor(it)?.delete() }
            }
        }
    }

    private fun assertPersistedCover(
        session: Session,
        expected: File?,
    ) {
        val name = runBlocking { withContext(Dispatchers.Main) { session.model.persistCurrentCover() } }
        val saved = name?.let { requireNotNull(CoverStorage(instrumentation.targetContext).savedFileFor(it)) }
        try {
            if (expected == null) {
                assertNull(saved)
            } else {
                assertArrayEquals(expected.readBytes(), requireNotNull(saved).readBytes())
            }
        } finally {
            if (saved != null) assertTrue(saved.delete())
        }
    }

    private fun awaitCover(description: String) {
        val cover = hasTestTag("pickCover") and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description)
        compose.waitUntil(8_000) { compose.onAllNodes(cover).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(cover).assertIsDisplayed()
    }

    private fun selectManualCover(
        session: Session,
        color: Int = Color.RED,
    ): File {
        val resolver = instrumentation.targetContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "sekari-test-cover.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            requireNotNull(resolver.openOutputStream(uri)).use { it.write(syntheticCoverPng(color)) }
            val previous = session.model.coverFile.value
            compose.runOnIdle { session.model.selectCover(uri) }
            compose.waitUntil(5_000) {
                session.model.coverFile.value
                    ?.let { it != previous } == true && !session.model.coverLoading.value
            }
            awaitCover("선택한 표지")
            return requireNotNull(session.model.coverFile.value)
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    private fun syntheticCoverPng(color: Int = Color.BLUE): ByteArray {
        val bitmap = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(color)
            return ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                it.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun syntheticHtml(name: String): String =
        instrumentation.context.assets
            .open("metadata/synthetic/$name")
            .bufferedReader()
            .use { it.readText() }

    private fun choosePlatform(platform: Platform) {
        compose
            .onNodeWithTag("platform-1")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("platform-1-${platform.name}").performClick()
    }

    @Test
    fun cancellingDuringRenderingClosesTheWebViewAndKeepsManualInput() {
        val session = showRegistration()
        compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement("직접 입력한 제목")
        startFetch()
        awaitJavascriptReady(session)

        compose.onNodeWithTag("cancelMetadata").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.runOnUiThread { session.runtime?.closed == true } }

        compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains("직접 입력한 제목")
        compose.onNodeWithTag("link-1").assertIsEnabled()
        compose.runOnIdle {
            assertEquals(RegistrationMetadataState.Cancelled, session.model.state.value.metadata)
            assertEquals(
                ORIGINAL_URL,
                session.model.state.value.items
                    .single()
                    .rawLink,
            )
            assertNull(
                session.model.state.value.items
                    .single()
                    .metadataResult,
            )
            assertEquals(0, session.callbackCount)
        }
    }

    @Test
    fun savingUsesTheLastEditAndTheCollapsedPlatformsAfterAnInvalidTitle() {
        val requests = CopyOnWriteArrayList<NewWorkRequest>()
        val repository = TestRegistrationRepository { request ->
            requests += request
            1L
        }
        val session = showRegistration(library = repository)
        compose.runOnIdle {
            with(session.model) {
                onAction(RegistrationAction.TitleChanged("저장 전 제목"))
                onAction(RegistrationAction.KindChanged(RegistrationKind.COMIC))
                onAction(RegistrationAction.PlatformChanged(1, Platform.RIDI))
                onAction(RegistrationAction.UnitChanged(1, RegistrationUnit.VOLUME))
                onAction(RegistrationAction.RangeStartChanged(1, 2, "1"))
                onAction(RegistrationAction.RangeEndChanged(1, 2, "3"))
                onAction(RegistrationAction.AddItem)
                onAction(RegistrationAction.PlatformChanged(3, Platform.NAVER_SERIES))
                onAction(RegistrationAction.UnitChanged(3, RegistrationUnit.EPISODE))
                onAction(RegistrationAction.RangeStartChanged(3, 4, "5"))
                onAction(RegistrationAction.RangeEndChanged(3, 4, "8"))
            }
        }
        compose.onNodeWithTag("togglePlatform-1").performScrollTo().performClick()
        compose.onNodeWithTag("range-end-2").assertDoesNotExist()

        val setTitle = setTextAction("registrationTitle")
        val setAuthor = setTextAction("registrationAuthor")
        val setEnd = setTextAction("range-end-4")
        val save = compose.onNodeWithTag("registerBook").clickAction()
        compose.runOnIdle {
            setAuthor(AnnotatedString("유지할 작가"))
            setTitle(AnnotatedString("가".repeat(MAX_WORK_TITLE_LENGTH + 1)))
            save()
        }
        compose.waitForIdle()
        assertTrue(requests.isEmpty())
        assertFalse(session.model.state.value.validation.isValid)
        assertEquals("유지할 작가", session.model.state.value.author)
        compose.runOnIdle {
            setTitle(AnnotatedString("마지막 입력"))
            setEnd(AnnotatedString("12"))
            save()
        }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { session.model.closed.value }
        val request = requests.single()
        assertEquals("마지막 입력", request.title)
        assertEquals("유지할 작가", request.authorDisplay)
        assertEquals(listOf(1L..3L), request.items.single { it.platform == Platform.RIDI }.ranges)
        assertEquals(listOf(5L..12L), request.items.single { it.platform == Platform.NAVER_SERIES }.ranges)
    }

    @Test
    fun lookupReadsTheJustEditedUrlAndSavesTheOtherPendingText() {
        val session = showRegistration { awaitCancellation() }
        val link = compose.onNodeWithTag("link-1")
        link.performScrollTo().performTextReplacement(ORIGINAL_URL)
        val setLink = setTextAction("link-1")
        val setAuthor = setTextAction("registrationAuthor")
        val fetch = compose.onNodeWithTag("fetchMetadata-1").clickAction()
        compose.runOnIdle {
            setAuthor(AnnotatedString("방금 입력한 작가"))
            setLink(AnnotatedString(TARGET_URL))
            fetch()
        }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { session.resolvedUrls.isNotEmpty() }
        assertEquals(listOf(TARGET_URL), session.resolvedUrls)
        assertEquals(
            TARGET_URL,
            session.model.state.value.items
                .single()
                .rawLink,
        )
        assertEquals("방금 입력한 작가", session.model.state.value.author)
    }

    @Test
    fun closingWithAnOversizedTitleKeepsTheAuthorAndAsksBeforeDiscarding() {
        val session = showRegistration()
        val setAuthor = setTextAction("registrationAuthor")
        val setTitle = setTextAction("registrationTitle")
        val close = compose.onNodeWithContentDescription("작품 추가 닫기").clickAction()
        compose.runOnIdle {
            setAuthor(AnnotatedString("남겨 둘 작가"))
            setTitle(AnnotatedString("가".repeat(MAX_WORK_TITLE_LENGTH + 1)))
            close()
        }
        compose.waitUntil(5.seconds.inWholeMilliseconds) {
            session.closeRequested.isCompleted || session.model.state.value.showDiscardConfirmation
        }
        assertFalse(session.closeRequested.isCompleted)
        compose.onNodeWithTag("keepRegistration").assertIsDisplayed().performClick()
        compose.onNodeWithTag("registrationAuthor").assertTextContains("남겨 둘 작가")
        assertEquals(MAX_WORK_TITLE_LENGTH + 1, session.model.state.value.title.length)
        assertEquals("남겨 둘 작가", session.model.state.value.author)
    }

    @Test
    fun immediateResetClearsBothTheFieldAndTheDraft() {
        val session = showRegistration()
        val title = compose.onNodeWithTag("registrationTitle").performScrollTo()
        title.performTextReplacement("유지할 제목")
        val setTitle = setTextAction("registrationTitle")
        val setAuthor = setTextAction("registrationAuthor")
        compose.runOnIdle {
            setTitle(AnnotatedString("수정한 제목"))
            setAuthor(AnnotatedString("같은 순간에 입력한 작가"))
        }
        compose.waitForIdle()
        assertEquals("수정한 제목", session.model.state.value.title)
        assertEquals("같은 순간에 입력한 작가", session.model.state.value.author)
        compose.onNodeWithContentDescription("작품 초기화").performClick()
        val reset = requireNotNull(
            compose
                .onNodeWithContentDescription("작품 초기화")
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action,
        )
        compose.runOnIdle {
            setTitle(AnnotatedString("초기화 직전 입력"))
            reset()
        }
        assertEquals("", title.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertEquals("", session.model.state.value.title)
    }

    @Test
    fun recreatingTheActivityContinuesTheSameSharedLookup() {
        val response = CompletableDeferred<MetadataLookupResult>()
        val session = showRegistration(sharedText = ORIGINAL_URL) { response.await() }
        compose.waitUntil(5.seconds.inWholeMilliseconds) { session.resolvedUrls.isNotEmpty() }
        val pending = session.model.state.value.metadata
        assertTrue(pending is RegistrationMetadataState.Loading)

        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                SekariTheme(darkTheme = false) {
                    RegistrationContent(
                        model = session.model,
                        snackbar = remember { SnackbarHostState() },
                        onMessage = {},
                        onClose = {},
                        sharedText = ORIGINAL_URL,
                    )
                }
            }
        }
        compose.onNodeWithTag("metadataStatus").assertIsDisplayed()
        assertEquals(pending, session.model.state.value.metadata)
        response.complete(
            MetadataLookupResult.Success(
                WorkMetadataResult(
                    originalUrl = ORIGINAL_URL,
                    finalUrl = TARGET_URL,
                    resolvedPlatform = Platform.KAKAO_PAGE,
                    metadata = WorkMetadata(title = MetadataCandidate("다시 펼친 작품", ValueSource.HTML)),
                ),
            ),
        )
        compose.waitUntil(5.seconds.inWholeMilliseconds) { !session.model.state.value.lookingUp }
        compose.onNodeWithTag("registrationTitle").assertTextContains("다시 펼친 작품")
        assertFalse(session.model.state.value.titleEdited)
        assertEquals(listOf(ORIGINAL_URL), session.resolvedUrls)
    }

    @Test
    fun stoppingTheScreenCancelsTheHttpPhaseBeforeAWebViewExists() {
        val cancelled = AtomicBoolean(false)
        val session = showRegistration {
            try {
                awaitCancellation()
            } finally {
                cancelled.set(true)
            }
        }
        startFetch()
        assertInputsLocked()

        try {
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            instrumentation.runOnMainSync { assertTrue(cancelled.get()) }
        } finally {
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        }

        compose.onNodeWithTag("registrationTitle").assertIsEnabled()
        compose.runOnIdle {
            assertEquals(RegistrationMetadataState.Cancelled, session.model.state.value.metadata)
            assertNull(session.model.metadataWebViewRequest.value)
            assertNull(session.runtime)
            assertEquals(1, session.resolvedUrls.size)
        }
    }

    @Test
    fun stoppingTheScreenClosesTheWebViewWithoutRestartingOnResume() {
        val session = showRegistration()
        startFetch()
        awaitJavascriptReady(session)

        try {
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            instrumentation.runOnMainSync { assertTrue(checkNotNull(session.runtime).closed) }
        } finally {
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        }

        compose.onNodeWithTag("registrationTitle").assertIsEnabled()
        compose.runOnIdle {
            assertEquals(RegistrationMetadataState.Cancelled, session.model.state.value.metadata)
            assertNull(session.model.metadataWebViewRequest.value)
            assertEquals(1, session.createdCount)
            assertEquals(0, session.callbackCount)
        }
    }

    @Test
    fun aMissingWebViewProviderReturnsToManualInput() {
        val session = showRegistration(webViewUnavailable = true)
        startFetch()
        compose.waitUntil(5_000) { session.model.state.value.metadata is RegistrationMetadataState.Failed }

        compose.onNodeWithTag("registrationTitle").assertIsEnabled()
        compose.onNodeWithTag("link-1").assertIsEnabled().assertTextContains(ORIGINAL_URL)
        compose.runOnIdle {
            assertFalse(session.model.state.value.inputLocked)
            assertNull(session.model.metadataWebViewRequest.value)
            assertNull(
                session.model.state.value.items
                    .single()
                    .metadataResult,
            )
        }
    }

    @Test
    fun creationPastTheDeadlineClosesWithoutLoadingAndKeepsManualInput() {
        val session = showRegistration(expireDuringWebViewCreation = true, metadataTimeoutMillis = 2_000)
        compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement("시간 초과 후에도 유지할 제목")
        startFetch()
        compose.waitUntil(5_000) { session.model.state.value.metadata is RegistrationMetadataState.Failed }

        compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains("시간 초과 후에도 유지할 제목")
        compose.onNodeWithTag("link-1").assertIsEnabled().assertTextContains(ORIGINAL_URL)
        compose.runOnIdle {
            val state = session.model.state.value
            assertTrue((state.metadata as RegistrationMetadataState.Failed).message.contains("초과"))
            assertFalse(state.inputLocked)
            assertEquals(1, session.createdCount)
            assertTrue(session.webViewTimeout > 0)
            assertEquals(0, session.loadCount)
            assertEquals(1, session.callbackCount)
            assertTrue(checkNotNull(session.runtime).closed)
            assertNull(session.model.metadataWebViewRequest.value)
            assertNull(state.items.single().metadataResult)
        }
    }

    private fun dialogText(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun showRegistration(
        webViewUnavailable: Boolean = false,
        sharedText: String? = null,
        expireDuringWebViewCreation: Boolean = false,
        metadataTimeoutMillis: Long = REGISTRATION_METADATA_TIMEOUT_MILLIS,
        loadCoverPreview: suspend (String) -> File? = { null },
        library: LibraryRepository = TestRegistrationRepository(),
        covers: CoverRepository = TestCoverRepository(CoverStorage(instrumentation.targetContext), loadCoverPreview),
        lookupMetadata: suspend (String) -> MetadataLookupResult = ::target,
    ): Session {
        val html = instrumentation.context.assets
            .open("metadata/webview/delayed-og.synthetic.html")
            .use { it.readBytes() }
        lateinit var created: Session
        instrumentation.runOnMainSync {
            val model = RegistrationViewModel(
                covers = covers,
                lookupMetadata = LookupRegistrationMetadataUseCase(
                    repository = WorkMetadataRepository { url ->
                        created.resolvedUrls += url
                        lookupMetadata(url)
                    },
                    timeoutMillis = metadataTimeoutMillis,
                ),
                library = library,
            )
            created = Session(model)
            store.put("registration", model)
        }
        session = created
        compose.setContent {
            SekariTheme(darkTheme = false) {
                RegistrationContent(
                    model = created.model,
                    snackbar = remember { SnackbarHostState() },
                    onMessage = { created.messages += it },
                    onClose = { created.closeRequested.complete(Unit) },
                    sharedText = sharedText,
                    hasIncomingShare = created.incomingShare.value,
                    onKeepCurrentDraft = { created.incomingShare.value = false },
                    createMetadataWebView = { context, target, timeout, onResult ->
                        check(!webViewUnavailable) { "Synthetic missing WebView provider" }
                        created.createdCount++
                        created.webViewTimeout = timeout
                        KakaoMetadataWebView(
                            context = context,
                            target = target,
                            timeoutMillis = timeout,
                            intercept = { request ->
                                created.requests += request.url.toString()
                                val body = if (request.isForMainFrame && request.url.toString() == TARGET_URL) html else ByteArray(0)
                                WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(body))
                            },
                            createView = { viewContext ->
                                if (expireDuringWebViewCreation) {
                                    object : WebView(viewContext) {
                                        override fun loadUrl(url: String) {
                                            created.loadCount++
                                        }
                                    }
                                } else {
                                    WebView(viewContext)
                                }
                            },
                            onResult = { result: KakaoWebViewResult ->
                                created.callbackCount++
                                onResult(result)
                            },
                        ).also {
                            created.runtime = it
                            if (expireDuringWebViewCreation) SystemClock.sleep(timeout + 50)
                        }
                    },
                )
            }
        }
        if (sharedText == null) {
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)).performSemanticsAction(SemanticsActions.Expand)
        }
        return created
    }

    private fun startFetch(rawLink: String = ORIGINAL_URL) {
        compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement(rawLink)
        clickFetchButton()
    }

    private fun setTextAction(tag: String): (AnnotatedString) -> Boolean {
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        return requireNotNull(node.config[SemanticsActions.SetText].action)
    }

    private fun SemanticsNodeInteraction.clickAction(): () -> Boolean {
        val node = assertIsEnabled().fetchSemanticsNode()
        return requireNotNull(node.config[SemanticsActions.OnClick].action)
    }

    private fun clickFetchButton() {
        compose
            .onNodeWithTag("fetchMetadata-1")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun assertInputsLocked() {
        compose.onNodeWithTag("registrationTitle").assertIsNotEnabled()
        compose.onNodeWithTag("registrationAuthor").assertIsNotEnabled()
        compose.onNodeWithTag("link-1").assertIsNotEnabled()
        compose.onNodeWithTag("pickCover").assertIsNotEnabled()
        compose.onNodeWithTag("metadataStatus").assertExists()
    }

    private fun awaitJavascriptReady(session: Session) {
        val ready = AtomicBoolean(false)
        compose.waitUntil(8_000) {
            instrumentation.runOnMainSync {
                session.runtime?.takeUnless { it.closed }?.view?.evaluateJavascript("typeof window.publishMetadata === 'function'") {
                    if (it == "true") ready.set(true)
                }
            }
            ready.get()
        }
    }

    private fun publishMetadata(session: Session) {
        compose.runOnIdle { checkNotNull(session.runtime).view.evaluateJavascript("window.publishMetadata();", null) }
    }

    private fun captureScreenshot(fileName: String) {
        compose.waitForIdle()
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val directory = File(checkNotNull(instrumentation.targetContext.getExternalFilesDir(null)), "registration-metadata")
        check(directory.isDirectory || directory.mkdirs())
        try {
            File(directory, fileName).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    private class Session(
        val model: RegistrationViewModel,
    ) {
        val incomingShare = mutableStateOf(false)
        val closeRequested = CompletableDeferred<Unit>()
        val resolvedUrls = CopyOnWriteArrayList<String>()
        val messages = CopyOnWriteArrayList<String>()
        val requests = CopyOnWriteArrayList<String>()

        @Volatile
        var runtime: KakaoMetadataWebView? = null
        var createdCount = 0
        var callbackCount = 0
        var webViewTimeout = 0L
        var loadCount = 0
    }

    private companion object {
        const val ORIGINAL_URL = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170&keep=a%2Fb+Z#shared"
        const val TARGET_URL = "https://page.kakao.com/content/52742170"

        fun target(originalUrl: String): MetadataLookupResult =
            MetadataLookupResult.RequiresWebView(KakaoPageTarget(originalUrl, TARGET_URL, "52742170"))
    }
}
