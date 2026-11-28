package io.github.sekari.feature.library.registration

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.metadata.HtmlFetchFailureReason
import io.github.sekari.data.metadata.HtmlFetchResult
import io.github.sekari.data.metadata.KakaoPageTarget
import io.github.sekari.data.metadata.LocalMetadataServer
import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.MetadataLookupResult
import io.github.sekari.data.metadata.MetadataParseFailureReason
import io.github.sekari.data.metadata.RenderedMetadataHtml
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.repository.WorkMetadataRepository
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.feature.library.registration.metadata.KakaoWebViewFailureReason
import io.github.sekari.feature.library.registration.metadata.KakaoWebViewResult
import io.github.sekari.feature.library.registration.metadata.RegistrationWebViewRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class RegistrationViewModelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val covers = CoverStorage(instrumentation.targetContext)
    private val store = ViewModelStore()
    private val models = mutableListOf<RegistrationViewModel>()

    @After
    fun tearDown() =
        runBlocking {
            instrumentation.runOnMainSync { store.clear() }
            withTimeout(5_000) {
                models.forEach { it.viewModelScope.coroutineContext[Job]?.join() }
            }
        }

    @Test
    fun sharedDraftLoadsOnceAndKeepsUserEditsWhenRestored() =
        runBlocking {
            val rawText = "${target.originalUrl} [카카오페이지] 공유 제목 | 공유 작가"
            val saved = SavedStateHandle()
            val lookupUrls = mutableListOf<String>()
            val lookup: suspend (String) -> MetadataLookupResult = { url ->
                lookupUrls.add(url)
                MetadataLookupResult.RequiresWebView(target)
            }
            val model = createModel(saved, lookupMetadata = lookup)
            withContext(Dispatchers.Main) {
                model.startSharedDraft(rawText)
                model.startSharedDraft(rawText)
                assertTrue(model.state.value.inputLocked)
                assertEquals("공유 제목", model.state.value.title)
                assertEquals("공유 작가", model.state.value.author)
            }
            val request = model.awaitWebViewRequest()
            withContext(Dispatchers.Main) { model.onMetadataWebViewResult(request.requestId, success()) }
            val loaded = model.awaitSucceeded()
            assertEquals(rawText, loaded.items.single().rawLink)
            assertEquals("HTML 작품", loaded.title)
            assertEquals("HTML 작가", loaded.author)

            val snapshot = withContext(Dispatchers.Main) {
                model.onAction(RegistrationAction.TitleChanged("직접 수정한 제목"))
                SavedStateHandle(saved.keys().associateWith { key -> saved.get<Any>(key) })
            }
            val restored = createModel(snapshot, lookupMetadata = lookup)
            withContext(Dispatchers.Main) { restored.startSharedDraft(rawText) }
            assertEquals("직접 수정한 제목", restored.state.value.title)
            assertEquals(
                rawText,
                restored.state.value.items
                    .single()
                    .rawLink,
            )
            assertNull(restored.metadataWebViewRequest.value)
            assertEquals(listOf(target.originalUrl), lookupUrls)
        }

    @Test
    fun replacementShareHasOnlyItsOwnMetadataEvenWhenThePreviousWebViewRespondsLate() =
        runBlocking {
            val first = createModel()
            withContext(Dispatchers.Main) {
                first.startSharedDraft("${target.originalUrl} [카카오페이지] 이전 작품 | 이전 작가")
            }
            val previousRequest = first.awaitWebViewRequest()
            withContext(Dispatchers.Main) { store.clear() }
            val url = "https://naver.me/5FERtD2Z"
            val result = WorkMetadataResult(
                originalUrl = url,
                finalUrl = "https://series.naver.com/comic/detail.series?productNo=13278059",
                resolvedPlatform = Platform.NAVER_SERIES,
                metadata = WorkMetadata(title = MetadataCandidate("새 작품", ValueSource.HTML)),
            )
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val second = createModel(
                    lookupMetadata = { MetadataLookupResult.Success(result) },
                    library = library.repository,
                )
                withContext(Dispatchers.Main) { second.startSharedDraft(url) }
                second.awaitSucceeded()
                withContext(Dispatchers.Main) { first.onMetadataWebViewResult(previousRequest.requestId, success()) }
                val draft = second.state.value
                assertEquals("새 작품", draft.title)
                assertEquals("", draft.author)
                assertEquals(Platform.NAVER_SERIES, draft.items.single().platform)
                assertEquals(url, draft.items.single().rawLink)
                assertNull(second.coverFile.value)
                withContext(Dispatchers.Main) { second.closeRegistration() }
                withTimeout(5_000) { second.closed.first { it } }
                assertTrue(
                    library.repository.works
                        .first()
                        .isEmpty(),
                )
            }
        }

    @Test
    fun failedSharedShortLinkRequiresExplicitPlatformSelectionBeforeSaving() =
        runBlocking {
            val url = "https://naver.me/5FERtD2Z"
            val rawText = "공유 제목\n출처 : 시리즈\n$url"
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val model = createModel(
                    lookupMetadata = { original ->
                        MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(original, HtmlFetchFailureReason.UNSUPPORTED_URL))
                    },
                    library = library.repository,
                )
                withContext(Dispatchers.Main) { model.startSharedDraft(rawText) }
                val failed =
                    withTimeout(5_000) { model.state.first { it.metadata is RegistrationMetadataState.Failed && !it.workInfoLoading } }
                val item = failed.items.single()
                assertEquals("공유 제목", failed.title)
                assertEquals(Platform.UNKNOWN, item.platform)
                assertFalse(failed.validation.isValid)
                withContext(Dispatchers.Main) { model.registerNewWork() }
                withTimeout(5_000) { model.saving.first { !it } }
                assertTrue(
                    library.repository.works
                        .first()
                        .isEmpty(),
                )

                withContext(Dispatchers.Main) {
                    model.onAction(RegistrationAction.PlatformChanged(item.id, Platform.RIDI))
                    model.onAction(RegistrationAction.KindChanged(RegistrationKind.COMIC))
                    model.registerNewWork()
                }
                withTimeout(5_000) { model.closed.first { it } }
                val entry = library.repository.entries
                    .first()
                    .single()
                val stored = entry.links.single()
                assertEquals(Platform.RIDI.name, stored.platform)
                assertEquals(url, stored.url)
            }
        }

    @Test
    fun cancellingSharedShortLinkLeavesPlatformUnselectedUntilSuccessfulRetry() =
        runBlocking {
            val url = "https://naver.me/5FERtD2Z"
            val rawText = "공유 제목\n출처 : 시리즈\n$url"
            val response = CompletableDeferred<MetadataLookupResult>()
            val model = createModel(lookupMetadata = { response.await() })
            withContext(Dispatchers.Main) {
                model.startSharedDraft(rawText)
                assertTrue(model.state.value.inputLocked)
                val item = model.state.value.items
                    .single()
                assertEquals(Platform.UNKNOWN, item.platform)
                model.onAction(RegistrationAction.CancelMetadata)
                assertEquals(RegistrationMetadataState.Cancelled, model.state.value.metadata)
                assertThrows(IllegalArgumentException::class.java) { model.createNewWorkRequest() }
            }

            val confirmed = WorkMetadataResult(
                originalUrl = url,
                finalUrl = "https://series.naver.com/comic/detail.series?productNo=13278059",
                resolvedPlatform = Platform.NAVER_SERIES,
                metadata = WorkMetadata(title = MetadataCandidate("확인한 제목", ValueSource.HTML)),
            )
            response.complete(MetadataLookupResult.Success(confirmed))
            withContext(Dispatchers.Main) { model.onAction(RegistrationAction.FetchMetadata(1)) }
            val loaded = model.awaitSucceeded()
            assertEquals(Platform.NAVER_SERIES, loaded.items.single().platform)
            assertEquals("확인한 제목", loaded.title)
            val request = withContext(Dispatchers.Main) {
                model.onAction(RegistrationAction.KindChanged(RegistrationKind.COMIC))
                model.createNewWorkRequest()
            }
            assertEquals(confirmed, request.items.single().metadata)
        }

    @Test
    fun unsupportedSharePreservesTheLinkForManualEntryWithoutFetching() =
        runBlocking {
            var lookupCount = 0
            val model = createModel(lookupMetadata = {
                lookupCount++
                MetadataLookupResult.RequiresWebView(target)
            })
            val url = "https://example.org/books/123"
            withContext(Dispatchers.Main) {
                model.startSharedDraft(url)
                model.onAction(RegistrationAction.TitleChanged("수동 제목"))
            }
            assertEquals(0, lookupCount)
            assertEquals("수동 제목", model.state.value.title)
            assertEquals(
                url,
                model.state.value.items
                    .single()
                    .rawLink,
            )
            assertEquals(RegistrationMetadataState.NotRequested, model.state.value.metadata)
            assertFalse(model.state.value.inputLocked)
        }

    @Test
    fun changedInputIsPublishedAndRestoredFromSavedState() =
        runBlocking {
            val saved = SavedStateHandle()
            val model = createModel(saved)
            var draft: ArrayList<String>? = null
            instrumentation.runOnMainSync {
                model.onAction(RegistrationAction.TitleChanged("작성 중인 작품"))
                draft = saved["registrationDraft"]
            }
            val changed = withTimeout(5_000) { model.state.first { it.titleEdited } }
            assertEquals("작성 중인 작품", changed.title)

            val restored = createModel(SavedStateHandle(mapOf("registrationDraft" to requireNotNull(draft))))
            assertEquals(changed, restored.state.value)
        }

    @Test
    fun restoredShortLinkKeepsItsAutomaticPlatformAndStillRejectsLaterMismatches() =
        runBlocking {
            val originalUrl = "https://naver.me/5FERtD2Z"
            val title = "직접 입력한 작품"
            val saved = SavedStateHandle()
            LocalMetadataServer().use { server ->
                server.redirect("https://m.series.naver.com/comic/detail.series?productNo=13278059")
                val fixture = "metadata/public/2026-11-18/naver-series-detail.html"
                server.html(
                    instrumentation.context.assets
                        .open(fixture)
                        .bufferedReader()
                        .use { it.readText() },
                )
                InMemoryLibrary(instrumentation.targetContext).use { library ->
                    val model = createModel(saved, lookupMetadata = server.lookup::lookup, library = library.repository)
                    instrumentation.runOnMainSync {
                        model.onAction(RegistrationAction.TitleChanged(title))
                        model.onAction(RegistrationAction.KindChanged(RegistrationKind.COMIC))
                        model.onAction(RegistrationAction.PlatformChanged(1, Platform.RIDI))
                        model.onAction(RegistrationAction.UnitChanged(1, RegistrationUnit.VOLUME))
                        model.onAction(RegistrationAction.RangeStartChanged(1, 2, "4"))
                        model.onAction(RegistrationAction.RangeEndChanged(1, 2, "6"))
                    }
                    startLookup(model, originalUrl)
                    model.awaitSucceeded()
                    assertEquals(2, server.requestCount)
                    val draft = withContext(Dispatchers.Main) {
                        assertEquals(
                            Platform.NAVER_SERIES,
                            model
                                .createNewWorkRequest()
                                .items
                                .single()
                                .platform,
                        )
                        model.onAction(RegistrationAction.PlatformChanged(1, Platform.RIDI))
                        assertThrows(IllegalArgumentException::class.java) { model.createNewWorkRequest() }
                        ArrayList(requireNotNull(saved.get<ArrayList<String>>("registrationDraft")))
                    }

                    val restored = createModel(
                        SavedStateHandle(mapOf("registrationDraft" to draft)),
                        lookupMetadata = server.lookup::lookup,
                        library = library.repository,
                    )
                    assertEquals(
                        Platform.RIDI,
                        restored.state.value.items
                            .single()
                            .platform,
                    )
                    withContext(Dispatchers.Main) {
                        assertThrows(IllegalArgumentException::class.java) { restored.createNewWorkRequest() }
                        restored.registerNewWork()
                    }
                    withTimeout(5_000) { restored.saving.first { !it } }
                    assertFalse(restored.closed.value)
                    assertTrue(
                        library.repository.works
                            .first()
                            .isEmpty(),
                    )

                    withContext(Dispatchers.Main) {
                        restored.onAction(RegistrationAction.PlatformChanged(1, Platform.NAVER_SERIES))
                        assertEquals(
                            listOf(4L..6L),
                            restored
                                .createNewWorkRequest()
                                .items
                                .single()
                                .ranges,
                        )
                        restored.registerNewWork()
                    }
                    withTimeout(5_000) { restored.closed.first { it } }
                    val entry = library.repository.entries
                        .first()
                        .single()
                    assertEquals("마남 이치", entry.work.title)
                    assertEquals(EditionUnit.VOLUME, entry.edition.unit)
                    assertEquals(Platform.NAVER_SERIES.name, entry.links.single().platform)
                    assertEquals(originalUrl, entry.links.single().url)
                    assertEquals(ValueSource.HTML.name, entry.links.single().platformSource)
                    assertNull(entry.links.single().finalUrl)
                    assertNull(entry.links.single().externalId)
                    assertEquals(2, server.requestCount)
                }
            }
        }

    @Test
    fun duplicateRequestsAreIgnoredAndSuccessfulResultsAreReusedForAnotherItem() =
        runBlocking {
            var lookupCount = 0
            val saved = SavedStateHandle()
            val model =
                createModel(saved, lookupMetadata = { url ->
                    lookupCount++
                    MetadataLookupResult.RequiresWebView(target.copy(originalUrl = url))
                })
            instrumentation.runOnMainSync {
                model.onAction(RegistrationAction.LinkChanged(1, target.originalUrl))
                model.onAction(RegistrationAction.FetchMetadata(1))
                model.onAction(RegistrationAction.FetchMetadata(1))
            }
            val request = model.awaitWebViewRequest()
            assertTrue(model.state.value.inputLocked)
            assertEquals(1, lookupCount)
            instrumentation.runOnMainSync { model.onMetadataWebViewResult(request.requestId, success()) }
            model.awaitSucceeded()

            var secondItemId = 0L
            instrumentation.runOnMainSync {
                model.onAction(RegistrationAction.AddItem)
                secondItemId = model.state.value.items
                    .last()
                    .id
                model.onAction(RegistrationAction.LinkChanged(secondItemId, target.originalUrl))
                model.onAction(RegistrationAction.FetchMetadata(secondItemId))
            }
            assertEquals(1, lookupCount)
            assertNull(model.metadataWebViewRequest.value)
            assertEquals(RegistrationMetadataState.Succeeded(secondItemId), model.state.value.metadata)
            assertEquals(
                success().metadata,
                model.state.value.items
                    .last()
                    .metadataResult,
            )
            assertEquals(
                target.originalUrl,
                model.state.value.items
                    .first()
                    .rawLink,
            )

            var draft: ArrayList<String>? = null
            instrumentation.runOnMainSync { draft = saved["registrationDraft"] }
            val restored = createModel(SavedStateHandle(mapOf("registrationDraft" to requireNotNull(draft))))
            assertEquals("HTML 작품", restored.state.value.title)
            assertEquals("HTML 작가", restored.state.value.author)
            assertTrue(
                restored.state.value.items
                    .all { it.metadataResult == null },
            )
            assertNull(restored.metadataWebViewRequest.value)

            instrumentation.runOnMainSync {
                model.onAction(RegistrationAction.LinkChanged(secondItemId, "${target.originalUrl}&utm_source=other"))
                model.onAction(RegistrationAction.FetchMetadata(secondItemId))
            }
            model.awaitWebViewRequest()
            assertEquals(2, lookupCount)
        }

    @Test
    fun httpAndWebViewShareOneDeadline() =
        runBlocking<Unit> {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val budgetMillis = 2_000L
            val model =
                createModel(
                    lookupMetadata = {
                        entered.complete(Unit)
                        release.await()
                        MetadataLookupResult.RequiresWebView(target)
                    },
                    metadataTimeoutMillis = budgetMillis,
                )
            var startedAt = 0L
            instrumentation.runOnMainSync {
                model.onAction(RegistrationAction.LinkChanged(1, target.originalUrl))
                startedAt = SystemClock.elapsedRealtime()
                model.onAction(RegistrationAction.FetchMetadata(1))
            }
            withTimeout(5_000) { entered.await() }
            delay(1_000)
            release.complete(Unit)
            val request = model.awaitWebViewRequest()
            val remaining = request.deadlineElapsedRealtimeMillis - SystemClock.elapsedRealtime()
            assertTrue(remaining in 1 until budgetMillis - 800)
            assertTrue(request.deadlineElapsedRealtimeMillis <= startedAt + budgetMillis + 100)

            val failed = withTimeout(1_500) { model.state.first { it.metadata is RegistrationMetadataState.Failed && !it.workInfoLoading } }
            assertFalse(failed.inputLocked)
            assertTrue((failed.metadata as RegistrationMetadataState.Failed).message.contains("초과"))
            withTimeout(5_000) { model.metadataWebViewRequest.first { it == null } }
        }

    @Test
    fun cancellingDuringHttpCancelsTheLookupAndReleasesInput() =
        runBlocking {
            val entered = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val model =
                createModel(lookupMetadata = {
                    entered.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled.complete(Unit)
                    }
                })
            startLookup(model)
            withTimeout(5_000) { entered.await() }
            instrumentation.runOnMainSync { model.onAction(RegistrationAction.CancelMetadata) }
            withTimeout(5_000) { cancelled.await() }
            assertEquals(RegistrationMetadataState.Cancelled, model.state.value.metadata)
            assertFalse(model.state.value.inputLocked)
            assertNull(model.metadataWebViewRequest.value)
        }

    @Test
    fun timeoutDuringHttpCancelsTheLookupAndAllowsManualInput() =
        runBlocking {
            val cancelled = CompletableDeferred<Unit>()
            val model =
                createModel(
                    lookupMetadata = {
                        try {
                            awaitCancellation()
                        } finally {
                            cancelled.complete(Unit)
                        }
                    },
                    metadataTimeoutMillis = 100,
                )
            startLookup(model)
            withTimeout(5_000) {
                cancelled.await()
                model.state.first { it.metadata is RegistrationMetadataState.Failed && !it.workInfoLoading }
            }
            assertFalse(model.state.value.inputLocked)
            assertNull(model.metadataWebViewRequest.value)
            instrumentation.runOnMainSync { model.onAction(RegistrationAction.TitleChanged("직접 입력")) }
            assertEquals("직접 입력", model.state.value.title)
        }

    @Test
    fun staticLookupReturningAfterTheDeadlineCannotPopulateTheFormOrCache() =
        runBlocking {
            val url = "https://ridibooks.com/books/1019109406"
            val budgetMillis = 250L
            var calls = 0
            val model = createModel(
                lookupMetadata = {
                    calls++
                    if (calls == 1) SystemClock.sleep(budgetMillis + 50)
                    MetadataLookupResult.Success(
                        WorkMetadataResult(url, url, Platform.RIDI, WorkMetadata(title = MetadataCandidate("HTML 제목", ValueSource.HTML))),
                    )
                },
                metadataTimeoutMillis = budgetMillis,
            )
            startLookup(model, url)
            val timedOut =
                withTimeout(5_000) { model.state.first { it.metadata is RegistrationMetadataState.Failed && !it.workInfoLoading } }
            assertTrue((timedOut.metadata as RegistrationMetadataState.Failed).message.contains("초과"))
            assertFalse(timedOut.inputLocked)
            assertEquals("", timedOut.title)
            assertNull(timedOut.items.single().metadataResult)
            assertNull(model.metadataWebViewRequest.value)

            startLookup(model, url)
            assertEquals("HTML 제목", model.awaitSucceeded().title)
            assertEquals(2, calls)
        }

    @Test
    fun cancelledWebViewCannotApplyOrCacheItsLateResultAfterTheUrlChanges() =
        runBlocking {
            var lookupCount = 0
            val otherTarget =
                KakaoPageTarget(
                    originalUrl = "https://page.kakao.com/content/12345678",
                    pageUrl = "https://page.kakao.com/content/12345678",
                    contentId = "12345678",
                )
            val model =
                createModel(lookupMetadata = { url ->
                    lookupCount++
                    MetadataLookupResult.RequiresWebView(if (url == target.originalUrl) target else otherTarget)
                })
            startLookup(model)
            val oldRequest = model.awaitWebViewRequest()
            instrumentation.runOnMainSync {
                model.cancelMetadata()
                assertNull(model.metadataWebViewRequest.value)
                model.onAction(RegistrationAction.LinkChanged(1, otherTarget.originalUrl))
                model.onAction(RegistrationAction.FetchMetadata(1))
            }
            val currentRequest = model.awaitWebViewRequest()
            instrumentation.runOnMainSync { model.onMetadataWebViewResult(oldRequest.requestId, success()) }
            assertEquals(currentRequest.requestId, (model.state.value.metadata as RegistrationMetadataState.Loading).requestId)
            assertEquals("", model.state.value.title)
            instrumentation.runOnMainSync {
                model.onMetadataWebViewResult(currentRequest.requestId, success(otherTarget, "다른 작품"))
            }
            model.awaitSucceeded()
            assertEquals("다른 작품", model.state.value.title)

            startLookup(model)
            model.awaitWebViewRequest()
            assertEquals(3, lookupCount)
        }

    @Test
    fun successfulLookupOverwritesEditedFieldsAndPreservesOwnership() =
        runBlocking {
            val model = createModel()
            instrumentation.runOnMainSync {
                model.onAction(RegistrationAction.TitleChanged("사용자 제목"))
                model.onAction(RegistrationAction.AuthorChanged(""))
                model.onAction(RegistrationAction.UnitChanged(1, RegistrationUnit.VOLUME))
                model.onAction(RegistrationAction.RangeStartChanged(1, 2, "1"))
                model.onAction(RegistrationAction.RangeEndChanged(1, 2, "3"))
            }
            startLookup(model)
            val request = model.awaitWebViewRequest()
            instrumentation.runOnMainSync {
                model.onAction(RegistrationAction.TitleChanged("조회 중 입력"))
                model.onAction(RegistrationAction.LinkChanged(1, "https://ridibooks.com/books/1"))
                model.onMetadataWebViewResult(request.requestId, success())
            }
            model.awaitSucceeded()
            val state = model.state.value
            assertEquals("HTML 작품", state.title)
            assertEquals("HTML 작가", state.author)
            assertEquals(Platform.KAKAO_PAGE, state.items.single().platform)
            assertEquals(target.originalUrl, state.items.single().rawLink)
            assertEquals(RegistrationUnit.VOLUME, state.items.single().unit)
            assertEquals(
                RegistrationRange(2, "1", "3"),
                state.items
                    .single()
                    .ranges
                    .single(),
            )
        }

    @Test
    fun lookupFailuresAndUnexpectedExceptionsKeepTheDraftEditable() =
        runBlocking {
            val failures: List<suspend (String) -> MetadataLookupResult> =
                listOf(
                    {
                        MetadataLookupResult.Failure.Fetch(
                            HtmlFetchResult.Failure(it, HtmlFetchFailureReason.NETWORK_ERROR),
                        )
                    },
                    { MetadataLookupResult.Failure.Parse(MetadataParseFailureReason.BLOCKED_PAGE) },
                    { throw IllegalStateException("Synthetic lookup failure") },
                )
            for (resolve in failures) {
                val model = createModel(lookupMetadata = resolve)
                instrumentation.runOnMainSync { model.onAction(RegistrationAction.TitleChanged("보존할 제목")) }
                startLookup(model)
                withTimeout(5_000) { model.state.first { it.metadata is RegistrationMetadataState.Failed && !it.workInfoLoading } }
                assertFalse(model.state.value.inputLocked)
                assertEquals("보존할 제목", model.state.value.title)
                assertEquals(
                    target.originalUrl,
                    model.state.value.items
                        .single()
                        .rawLink,
                )
                assertNull(model.metadataWebViewRequest.value)
                instrumentation.runOnMainSync { model.onAction(RegistrationAction.AuthorChanged("직접 입력한 작가")) }
                assertEquals("직접 입력한 작가", model.state.value.author)
            }
        }

    @Test
    fun webViewFailureDoesNotCreateASuccessCache() =
        runBlocking {
            var lookupCount = 0
            val model =
                createModel(lookupMetadata = {
                    lookupCount++
                    MetadataLookupResult.RequiresWebView(target)
                })
            startLookup(model)
            val request = model.awaitWebViewRequest()
            instrumentation.runOnMainSync {
                model.onMetadataWebViewResult(
                    request.requestId,
                    KakaoWebViewResult.Failure(KakaoWebViewFailureReason.AUTHENTICATION_OR_BLOCK),
                )
            }
            val failed = withTimeout(5_000) { model.state.first { it.metadata is RegistrationMetadataState.Failed && !it.workInfoLoading } }
            assertFalse(failed.inputLocked)
            assertTrue((failed.metadata as RegistrationMetadataState.Failed).message.contains("로그인"))
            assertNull(failed.items.single().metadataResult)
            startLookup(model)
            model.awaitWebViewRequest()
            assertEquals(2, lookupCount)
        }

    @Test
    fun aResultForAnotherWorkIsRejectedAndNotCached() =
        runBlocking {
            var lookupCount = 0
            val model =
                createModel(lookupMetadata = {
                    lookupCount++
                    MetadataLookupResult.RequiresWebView(target)
                })
            startLookup(model)
            val request = model.awaitWebViewRequest()
            val wrongResult = success().let { it.copy(metadata = it.metadata.copy(finalUrl = "https://page.kakao.com/content/12345678")) }
            instrumentation.runOnMainSync { model.onMetadataWebViewResult(request.requestId, wrongResult) }
            withTimeout(5_000) { model.state.first { it.metadata is RegistrationMetadataState.Failed && !it.workInfoLoading } }
            assertEquals("", model.state.value.title)
            assertNull(
                model.state.value.items
                    .single()
                    .metadataResult,
            )
            assertFalse(model.state.value.inputLocked)
            startLookup(model)
            model.awaitWebViewRequest()
            assertEquals(2, lookupCount)
        }

    @Test
    fun metadataThatWouldOverflowTheSavedDraftFailsWithoutLeavingInputLocked() =
        runBlocking {
            val draft =
                RegistrationUiState(
                    items =
                        listOf(RegistrationItem(1, rawLink = target.originalUrl)) +
                            (2L..5L).map { RegistrationItem(it, rawLink = "x".repeat(15_000)) },
                    nextId = 6,
                ).toSavedValues()
            assertTrue(registrationDraftFitsSavedState(draft))
            val model = createModel(SavedStateHandle(mapOf("registrationDraft" to draft)))
            startLookup(model)
            val request = model.awaitWebViewRequest()
            val result =
                success().let {
                    it.copy(
                        metadata =
                            it.metadata.copy(
                                metadata = it.metadata.metadata.copy(
                                    authorDisplay = MetadataCandidate("작".repeat(16_000), ValueSource.HTML),
                                ),
                            ),
                    )
                }
            instrumentation.runOnMainSync { model.onMetadataWebViewResult(request.requestId, result) }
            withTimeout(5_000) { model.state.first { it.metadata is RegistrationMetadataState.Failed && !it.workInfoLoading } }
            assertFalse(model.state.value.inputLocked)
            assertEquals("", model.state.value.title)
            assertEquals("", model.state.value.author)
            assertNull(
                model.state.value.items
                    .first()
                    .metadataResult,
            )
            assertEquals(
                draft,
                model.state.value
                    .copy(metadata = RegistrationMetadataState.NotRequested)
                    .toSavedValues(),
            )
        }

    @Test
    fun cachedMetadataAtTheSavedDraftBoundarySucceedsWithoutLeavingInputLocked() =
        runBlocking {
            assertCachedMetadataAtSavedStateBoundary(Platform.KAKAO_PAGE)
        }

    @Test
    fun cachedPlatformCanBeInferredAtTheSavedDraftBoundary() =
        runBlocking {
            assertCachedMetadataAtSavedStateBoundary(Platform.UNKNOWN)
        }

    @Test
    fun anInterruptedDraftRestoresAsCancelledWithoutRestartingTheRequest() =
        runBlocking {
            val saved = SavedStateHandle()
            val model = createModel(saved)
            startLookup(model)
            model.awaitWebViewRequest()
            var draft: ArrayList<String>? = null
            instrumentation.runOnMainSync { draft = saved["registrationDraft"] }
            var restoreResolveCount = 0
            val restored =
                createModel(
                    SavedStateHandle(mapOf("registrationDraft" to requireNotNull(draft))),
                    lookupMetadata = {
                        restoreResolveCount++
                        MetadataLookupResult.RequiresWebView(target)
                    },
                )
            assertEquals(RegistrationMetadataState.Cancelled, restored.state.value.metadata)
            assertFalse(restored.state.value.inputLocked)
            assertEquals(
                target.originalUrl,
                restored.state.value.items
                    .single()
                    .rawLink,
            )
            assertNull(restored.metadataWebViewRequest.value)
            assertEquals(0, restoreResolveCount)
        }

    @Test
    fun requestingCloseCancelsTheLookupBeforeDiscardConfirmation() =
        runBlocking {
            val saved = SavedStateHandle()
            val model = createModel(saved)
            startLookup(model)
            val request = model.awaitWebViewRequest()
            instrumentation.runOnMainSync {
                model.onAction(RegistrationAction.RequestClose)
                model.onMetadataWebViewResult(request.requestId, success())
            }
            assertTrue(model.state.value.showDiscardConfirmation)
            assertEquals(RegistrationMetadataState.Cancelled, model.state.value.metadata)
            assertNull(model.metadataWebViewRequest.value)
            assertEquals("", model.state.value.title)
            assertFalse(model.closed.value)
            instrumentation.runOnMainSync {
                model.onAction(RegistrationAction.ConfirmClose)
            }
            withTimeout(5_000) { model.closed.first { it } }
            instrumentation.runOnMainSync { assertNull(saved.get<ArrayList<String>>("registrationDraft")) }
        }

    @Test
    fun changingTheLinkDiscardsALateCoverEvenIfTheLoaderReturnsAfterCancellation() =
        runBlocking {
            val previewJob = CompletableDeferred<Job>()
            val release = CompletableDeferred<Unit>()
            val file = createCoverFile("png")
            val model = createModel(
                loadCoverPreview = {
                    previewJob.complete(requireNotNull(currentCoroutineContext()[Job]))
                    withContext(NonCancellable) { release.await() }
                    file
                },
            )
            try {
                startLookup(model)
                val request = model.awaitWebViewRequest()
                instrumentation.runOnMainSync { model.onMetadataWebViewResult(request.requestId, success()) }
                val job = withTimeout(5_000) { previewJob.await() }
                assertEquals(RegistrationCoverPreview.Loading, model.coverPreview.value)
                assertFalse(model.state.value.inputLocked)

                instrumentation.runOnMainSync { model.onAction(RegistrationAction.LinkChanged(1, "")) }
                release.complete(Unit)
                withTimeout(5_000) { job.join() }
                assertTrue(job.isCancelled)
                withTimeout(5_000) { while (file.exists()) delay(10) }
                assertEquals(RegistrationCoverPreview.None, model.coverPreview.value)
                assertNull(
                    model.state.value.items
                        .single()
                        .metadataResult,
                )
            } finally {
                release.complete(Unit)
                file.delete()
            }
        }

    @Test
    fun decodedCoverSurvivesEditingTheTitleAndRestoringTheDraft() =
        runBlocking {
            val saved = SavedStateHandle()
            val result = success().metadata
            val pendingFile = CompletableDeferred<File>()
            val model =
                createModel(saved, lookupMetadata = { MetadataLookupResult.Success(result) }, loadCoverPreview = { pendingFile.await() })
            startLookup(model)
            withTimeout(5_000) { model.coverPreview.first { it == RegistrationCoverPreview.Loading } }
            instrumentation.runOnMainSync { model.onAction(RegistrationAction.TitleChanged("수정한 제목")) }
            val file = createCoverFile("png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            pendingFile.complete(file)
            val preview = withTimeout(
                5_000,
            ) { model.coverPreview.first { it is RegistrationCoverPreview.Ready } } as RegistrationCoverPreview.Ready
            val restoredValues = withContext(Dispatchers.Main) {
                model.onCoverPreviewDecoded(preview, success = true)
                model.onAction(RegistrationAction.KindChanged(RegistrationKind.COMIC))
                model.onAction(RegistrationAction.LinkChanged(1, "공유한 작품\n${result.originalUrl}"))
                assertEquals("수정한 제목", model.createNewWorkRequest().title)
                assertEquals(file.name, saved.get<String>("selectedCover"))
                saved.keys().associateWith { saved.get<Any?>(it) }
            }

            val restored = createModel(SavedStateHandle(restoredValues))
            assertEquals("수정한 제목", restored.state.value.title)
            assertEquals(file, restored.coverFile.value)
            val permanent =
                requireNotNull(covers.savedFileFor(requireNotNull(withContext(Dispatchers.Main) { restored.persistCurrentCover() })))
            try {
                assertTrue(file.readBytes().contentEquals(permanent.readBytes()))
            } finally {
                permanent.delete()
            }
        }

    @Test
    fun aMissingOrUndecodableLinkCoverKeepsThePreviouslyAcceptedLinkFileForSaving() =
        runBlocking {
            fun book(
                id: Int,
                title: String,
                coverUrl: String?,
            ): WorkMetadataResult {
                val url = "https://ridibooks.com/books/$id"
                return WorkMetadataResult(
                    url,
                    url,
                    Platform.RIDI,
                    WorkMetadata(
                        title = MetadataCandidate(title, ValueSource.HTML),
                        coverImageUrl = coverUrl?.let { MetadataCandidate(it, ValueSource.HTML) },
                    ),
                )
            }
            val first = book(1, "작품 A", "https://img.ridicdn.net/a.png")
            val missing = book(2, "표지가 없는 작품 B", null)
            val broken = book(3, "표지가 손상된 작품 C", "https://img.ridicdn.net/c.png")
            val books = listOf(first, missing, broken).associateBy { it.originalUrl }
            val accepted = createCoverFile("png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val saved = SavedStateHandle()
            val model = createModel(
                saved,
                lookupMetadata = { MetadataLookupResult.Success(books.getValue(it)) },
                loadCoverPreview = { if (it == first.metadata.coverImageUrl?.value) accepted else createCoverFile("png") },
            )

            suspend fun finishDecode(
                result: WorkMetadataResult,
                success: Boolean,
            ) {
                val preview = withTimeout(5_000) {
                    model.coverPreview.first { it is RegistrationCoverPreview.Ready && it.url == result.metadata.coverImageUrl?.value }
                } as RegistrationCoverPreview.Ready
                instrumentation.runOnMainSync { model.onCoverPreviewDecoded(preview, success) }
            }
            startLookup(model, first.originalUrl)
            finishDecode(first, success = true)
            startLookup(model, missing.originalUrl)
            assertEquals("표지가 없는 작품 B", model.awaitSucceeded().title)
            assertEquals(accepted, model.coverFile.value)
            startLookup(model, broken.originalUrl)
            finishDecode(broken, success = false)
            assertEquals(RegistrationCoverPreview.Failed, model.coverPreview.value)
            val name = withContext(Dispatchers.Main) {
                model.onAction(RegistrationAction.KindChanged(RegistrationKind.COMIC))
                assertEquals("표지가 손상된 작품 C", model.createNewWorkRequest().title)
                assertEquals(accepted.name, saved.get<String>("selectedCover"))
                requireNotNull(model.persistCurrentCover())
            }
            try {
                assertTrue(accepted.readBytes().contentEquals(requireNotNull(covers.savedFileFor(name)).readBytes()))
            } finally {
                covers.deleteSavedCover(name)
            }
        }

    @Test
    fun restoredCoverIsPublishedAndClearedWhenDiscardIsConfirmed() =
        runBlocking {
            val file = createCoverFile("jpg")
            val saved =
                SavedStateHandle(
                    mapOf(
                        "selectedCover" to file.name,
                        "registrationDraft" to RegistrationUiState(title = "HTML 작품").toSavedValues(),
                    ),
                )
            val previewUrls = mutableListOf<String>()
            val model = createModel(
                saved,
                loadCoverPreview = {
                    previewUrls.add(it)
                    null
                },
            )
            assertTrue(previewUrls.isEmpty())
            startLookup(model)
            val request = model.awaitWebViewRequest()
            instrumentation.runOnMainSync { model.onMetadataWebViewResult(request.requestId, success()) }
            model.awaitSucceeded()
            withTimeout(5_000) { model.coverPreview.first { it == RegistrationCoverPreview.Failed } }
            assertEquals(listOf("https://example.com/cover.jpg"), previewUrls)
            assertEquals(file, model.coverFile.value)

            instrumentation.runOnMainSync { model.onAction(RegistrationAction.RequestClose) }
            assertTrue(model.state.value.showDiscardConfirmation)
            assertFalse(model.closed.value)
            instrumentation.runOnMainSync { model.onAction(RegistrationAction.ConfirmClose) }
            withTimeout(5_000) {
                model.closed.first { it }
                model.coverFile.first { it == null }
            }
            assertTrue(model.closing.value)
            assertFalse(model.coverLoading.value)
            assertFalse(file.exists())
            instrumentation.runOnMainSync {
                assertNull(saved.get<String>("selectedCover"))
                assertNull(saved.get<ArrayList<String>>("registrationDraft"))
            }
        }

    @Test
    fun cancelledShareRestoresOnlyItsRemainingCoverCleanup() =
        runBlocking<Unit> {
            val selected = createCoverFile("jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val linkPreview = createCoverFile("png")
            val otherDraftCover = createCoverFile("jpg")
            val permanent = covers.persistCover(selected)
            val saved = SavedStateHandle(mapOf("selectedCover" to selected.name))
            val firstDeleted = CompletableDeferred<String>()
            val inProgress = CompletableDeferred<String>()
            val finishOriginal = CompletableDeferred<Unit>()
            val files = TestCoverRepository(covers) { linkPreview }
            val interrupted = object : CoverRepository by files {
                override suspend fun delete(fileName: String) {
                    if (firstDeleted.isCompleted) {
                        inProgress.complete(fileName)
                        finishOriginal.await()
                    }
                    files.delete(fileName)
                    firstDeleted.complete(fileName)
                }
            }
            try {
                val original = createModel(
                    saved,
                    lookupMetadata = { MetadataLookupResult.Success(success().metadata) },
                    coverRepository = interrupted,
                )
                withContext(Dispatchers.Main) { original.startSharedDraft(target.originalUrl) }
                withTimeout(5.seconds) { original.coverPreview.first { it is RegistrationCoverPreview.Ready } }
                withContext(Dispatchers.Main) { original.closeRegistration() }
                val pending = withTimeout(5.seconds) { inProgress.await() }
                assertEquals(setOf(selected.name, linkPreview.name), setOf(firstDeleted.await(), pending))
                assertFalse(requireNotNull(covers.fileFor(firstDeleted.await())).exists())
                assertTrue(requireNotNull(covers.fileFor(pending)).isFile)

                val snapshot = withContext(Dispatchers.Main) { SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }) }
                val restored = createModel(snapshot)
                withContext(Dispatchers.Main) { restored.startSharedDraft(target.originalUrl) }
                withTimeout(5.seconds) { restored.closed.first { it } }
                assertNull(restored.metadataWebViewRequest.value)
                assertFalse(selected.exists())
                assertFalse(linkPreview.exists())
                assertTrue(otherDraftCover.isFile)
                assertTrue(requireNotNull(covers.savedFileFor(permanent)).readBytes().contentEquals(byteArrayOf(1, 2, 3)))
                // Android can save the closed entry once more before navigation removes it.
                val completed = withContext(Dispatchers.Main) { SavedStateHandle(snapshot.keys().associateWith { snapshot.get<Any>(it) }) }
                val last = createModel(completed)
                withTimeout(5.seconds) { last.closed.first { it } }
            } finally {
                finishOriginal.complete(Unit)
                covers.deleteSavedCover(permanent)
                otherDraftCover.delete()
                linkPreview.delete()
                selected.delete()
            }
        }

    @Test
    fun resetImmediatelyClearsBothCoverSourcesAndDiscardsTheDraft() =
        runBlocking {
            val file = createCoverFile("jpg")
            val linkFile = createCoverFile("png")
            val saved = SavedStateHandle(mapOf("selectedCover" to file.name))
            val model = createModel(saved, loadCoverPreview = { linkFile })
            startLookup(model)
            val request = model.awaitWebViewRequest()
            instrumentation.runOnMainSync { model.onMetadataWebViewResult(request.requestId, success()) }
            withTimeout(5_000) { model.coverPreview.first { it is RegistrationCoverPreview.Ready } }

            instrumentation.runOnMainSync {
                assertEquals(file, model.coverFile.value)
                model.onAction(RegistrationAction.Reset)
                assertEquals(RegistrationUiState(), model.state.value)
                assertEquals(RegistrationCoverPreview.None, model.coverPreview.value)
                assertNull(saved.get<String>("selectedCover"))
                assertNull(saved.get<ArrayList<String>>("registrationDraft"))
            }
            withTimeout(5_000) {
                model.coverFile.first { it == null }
                while (file.exists() || linkFile.exists()) delay(10)
            }
        }

    @Test
    fun restoredSingleUrlShareAndManuallyEnteredCopyKeepSeparateSourcesInRoom() =
        runBlocking {
            val url = "https://example.org/books/volume"
            val saved = SavedStateHandle()
            val model = createModel(saved)
            withContext(Dispatchers.Main) {
                model.startSharedDraft(url)
                model.onAction(RegistrationAction.TitleChanged("공유한 작품"))
                model.onAction(RegistrationAction.PlatformChanged(1, Platform.RIDI))
                model.onAction(RegistrationAction.UnitChanged(1, RegistrationUnit.VOLUME))
                model.onAction(RegistrationAction.AddItem)
                val secondId = model.state.value.items
                    .last()
                    .id
                model.onAction(RegistrationAction.LinkChanged(secondId, url))
                model.onAction(RegistrationAction.PlatformChanged(secondId, Platform.RIDI))
                model.onAction(RegistrationAction.UnitChanged(secondId, RegistrationUnit.EPISODE))
            }
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                saveRestoredShare(saved, url, library.repository)
                val entries = library.repository.entries
                    .first()
                    .associateBy { it.edition.unit }
                val shared = entries.getValue(EditionUnit.VOLUME).links.single()
                val typed = entries.getValue(EditionUnit.EPISODE).links.single()
                assertEquals(url, shared.url)
                assertEquals("SHARED_TEXT", shared.urlSource)
                assertEquals(url, typed.url)
                assertEquals("USER", typed.urlSource)
            }
        }

    @Test
    fun restoredShareWithAUserReplacedUrlKeepsUserSourceEvenWithSurroundingText() =
        runBlocking {
            val original = "https://example.org/books/original"
            val replacement = "https://example.org/books/replacement"
            val rawInput = "직접 입력한 설명\n$replacement"
            val saved = SavedStateHandle()
            val model = createModel(saved)
            withContext(Dispatchers.Main) {
                model.startSharedDraft(original)
                model.onAction(RegistrationAction.TitleChanged("수정한 작품"))
                model.onAction(RegistrationAction.PlatformChanged(1, Platform.RIDI))
                model.onAction(RegistrationAction.LinkChanged(1, rawInput))
            }
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                saveRestoredShare(saved, original, library.repository)
                val link = library.repository.entries
                    .first()
                    .single()
                    .links
                    .single()
                assertEquals(replacement, link.url)
                assertEquals(rawInput, link.rawInput)
                assertEquals("USER", link.urlSource)
            }
        }

    private suspend fun saveRestoredShare(
        saved: SavedStateHandle,
        sharedText: String,
        library: LibraryRepository,
    ) {
        val snapshot = withContext(Dispatchers.Main) {
            SavedStateHandle(saved.keys().associateWith { key -> saved.get<Any>(key) })
        }
        val restored = createModel(snapshot, library = library)
        withContext(Dispatchers.Main) {
            restored.startSharedDraft(sharedText)
            restored.onAction(RegistrationAction.KindChanged(RegistrationKind.COMIC))
            restored.registerNewWork()
        }
        withTimeout(5_000) { restored.closed.first { it } }
    }

    private fun createCoverFile(extension: String): File {
        val file = requireNotNull(covers.fileFor("${UUID.randomUUID()}.$extension"))
        val directory = requireNotNull(file.parentFile)
        check(directory.isDirectory || directory.mkdirs())
        check(file.createNewFile())
        return file
    }

    private suspend fun assertCachedMetadataAtSavedStateBoundary(platform: Platform) {
        val draft =
            RegistrationUiState(
                items =
                    listOf(
                        RegistrationItem(1, platform = Platform.KAKAO_PAGE, rawLink = target.originalUrl),
                        RegistrationItem(2, platform = platform, rawLink = target.originalUrl),
                        RegistrationItem(3, platform = Platform.KAKAO_PAGE, rawLink = "${target.originalUrl}&source=second"),
                    ) +
                        (4L..7L).map {
                            RegistrationItem(
                                it,
                                platform = Platform.KAKAO_PAGE,
                                rawLink = "${target.originalUrl}&padding=${"x".repeat(13_000)}",
                            )
                        },
                nextId = 8,
            ).toSavedValues()
        assertTrue(registrationDraftFitsSavedState(draft))
        val saved = SavedStateHandle(mapOf("registrationDraft" to draft))
        var lookupCount = 0
        val model =
            createModel(saved, lookupMetadata = { url ->
                lookupCount++
                MetadataLookupResult.RequiresWebView(target.copy(originalUrl = url))
            })
        instrumentation.runOnMainSync { model.onAction(RegistrationAction.FetchMetadata(1)) }
        val request = model.awaitWebViewRequest()
        instrumentation.runOnMainSync { model.onMetadataWebViewResult(request.requestId, success()) }
        model.awaitSucceeded()

        instrumentation.runOnMainSync { model.onAction(RegistrationAction.FetchMetadata(3)) }
        model.awaitWebViewRequest()
        instrumentation.runOnMainSync { model.onAction(RegistrationAction.CancelMetadata) }
        val cancelled = model.state.value
        assertEquals(RegistrationMetadataState.Cancelled, cancelled.metadata)

        var minimum = 0
        var maximum = MAX_SHARE_LENGTH
        while (minimum < maximum) {
            val candidate = (minimum + maximum + 1) / 2
            val values = cancelled.copy(author = "가".repeat(candidate)).toSavedValues()
            if (registrationDraftFitsSavedState(values)) minimum = candidate else maximum = candidate - 1
        }
        assertTrue(minimum in 1 until MAX_SHARE_LENGTH)
        val boundaryAuthor = "가".repeat(minimum)
        instrumentation.runOnMainSync { model.onAction(RegistrationAction.AuthorChanged(boundaryAuthor)) }
        val boundary = model.state.value
        val lastValidDraft = boundary.toSavedValues()
        assertEquals(boundaryAuthor, boundary.author)
        assertTrue(registrationDraftFitsSavedState(lastValidDraft))
        assertFalse(registrationDraftFitsSavedState(boundary.copy(author = boundaryAuthor + "가").toSavedValues()))

        instrumentation.runOnMainSync { model.onAction(RegistrationAction.FetchMetadata(2)) }
        val completed = model.state.value
        assertEquals(RegistrationMetadataState.Succeeded(2), completed.metadata)
        assertFalse(completed.inputLocked)
        assertEquals(2, lookupCount)
        assertNull(model.metadataWebViewRequest.value)
        val cachedItem = completed.items.single { it.id == 2L }
        assertEquals(Platform.KAKAO_PAGE, cachedItem.platform)
        assertEquals(success().metadata, cachedItem.metadataResult)
        val completedDraft = completed.toSavedValues()
        assertTrue(registrationDraftFitsSavedState(completedDraft))
        instrumentation.runOnMainSync { assertEquals(completedDraft, saved.get<ArrayList<String>>("registrationDraft")) }

        val restored = createModel(SavedStateHandle(mapOf("registrationDraft" to completedDraft)))
        assertEquals(completedDraft, restored.state.value.toSavedValues())
        assertFalse(restored.state.value.inputLocked)
        assertNull(restored.metadataWebViewRequest.value)
        assertTrue(
            restored.state.value.items
                .all { it.metadataResult == null },
        )

        instrumentation.runOnMainSync { model.onAction(RegistrationAction.RequestClose) }
        assertTrue(model.state.value.showDiscardConfirmation)
        instrumentation.runOnMainSync { model.onAction(RegistrationAction.ConfirmClose) }
        withTimeout(5_000) { model.closed.first { it } }
        instrumentation.runOnMainSync { assertNull(saved.get<ArrayList<String>>("registrationDraft")) }
    }

    private fun createModel(
        saved: SavedStateHandle = SavedStateHandle(),
        lookupMetadata: suspend (String) -> MetadataLookupResult = { MetadataLookupResult.RequiresWebView(target) },
        metadataTimeoutMillis: Long = REGISTRATION_METADATA_TIMEOUT_MILLIS,
        loadCoverPreview: suspend (String) -> File? = { null },
        library: LibraryRepository = TestRegistrationRepository(),
        coverRepository: CoverRepository = TestCoverRepository(covers, loadCoverPreview),
    ): RegistrationViewModel {
        lateinit var model: RegistrationViewModel
        instrumentation.runOnMainSync {
            model = RegistrationViewModel(
                covers = coverRepository,
                saved = saved,
                lookupMetadata = LookupRegistrationMetadataUseCase(
                    repository = WorkMetadataRepository(lookupMetadata),
                    timeoutMillis = metadataTimeoutMillis,
                ),
                library = library,
            )
            store.put(models.size.toString(), model)
            models += model
        }
        return model
    }

    private fun startLookup(
        model: RegistrationViewModel,
        url: String = target.originalUrl,
    ) {
        instrumentation.runOnMainSync {
            model.onAction(RegistrationAction.LinkChanged(1, url))
            model.onAction(RegistrationAction.FetchMetadata(1))
        }
    }

    private suspend fun RegistrationViewModel.awaitWebViewRequest(): RegistrationWebViewRequest =
        withTimeout(5_000) { metadataWebViewRequest.filterNotNull().first() }

    private suspend fun RegistrationViewModel.awaitSucceeded(): RegistrationUiState =
        withTimeout(5_000) { state.first { it.metadata is RegistrationMetadataState.Succeeded && !it.workInfoLoading } }

    private fun success(
        target: KakaoPageTarget = this.target,
        title: String = "HTML 작품",
    ): KakaoWebViewResult.Success =
        KakaoWebViewResult.Success(
            metadata =
                WorkMetadataResult(
                    originalUrl = target.originalUrl,
                    finalUrl = target.pageUrl,
                    resolvedPlatform = Platform.KAKAO_PAGE,
                    metadata =
                        WorkMetadata(
                            title = MetadataCandidate(title, ValueSource.HTML),
                            authorDisplay = MetadataCandidate("HTML 작가", ValueSource.HTML),
                            coverImageUrl = MetadataCandidate("https://example.com/cover.jpg", ValueSource.HTML),
                            contentId = MetadataCandidate(target.contentId, ValueSource.HTML),
                        ),
                ),
            snapshot = RenderedMetadataHtml(target, target.pageUrl, "<head></head>"),
            elapsedMillis = 1,
        )

    private val target =
        KakaoPageTarget(
            originalUrl = "https://link-page.kakao.com/open/content?series_id=52742170",
            pageUrl = "https://page.kakao.com/content/52742170",
            contentId = "52742170",
        )
}
