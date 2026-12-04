package io.github.sekari.feature.library.registration.webview

import android.graphics.Bitmap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.metadata.KakaoMetadataParser
import io.github.sekari.data.metadata.MetadataParseResult
import io.github.sekari.data.metadata.RenderedMetadataHtml
import io.github.sekari.data.model.Platform
import io.github.sekari.feature.library.registration.RegistrationAction
import io.github.sekari.feature.library.registration.RegistrationItem
import io.github.sekari.feature.library.registration.RegistrationMetadataState
import io.github.sekari.feature.library.registration.RegistrationScreen
import io.github.sekari.feature.library.registration.RegistrationUiState
import io.github.sekari.feature.library.registration.parseRegistrationLink
import io.github.sekari.feature.library.registration.reduceRegistration
import io.github.sekari.feature.library.registration.textValue
import io.github.sekari.feature.library.registration.textValues
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.awaitCancellation
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class RegistrationWebViewProbeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var activeSession: ProbeSession? = null

    @After
    fun closeRemainingProbe() {
        instrumentation.runOnMainSync { activeSession?.probe?.close() }
    }

    @Test
    fun delayedJavascriptMetadataKeepsTheRegistrationLockedAndStartsOnlyOnce() {
        val session = showLocal("delayed-og.synthetic.html")
        awaitJavascriptReady(session)
        compose.onNodeWithTag("registrationTitle").assertIsNotEnabled()
        compose.onNodeWithTag("registrationAuthor").assertIsNotEnabled()
        compose.onNodeWithTag("link-1").assertIsNotEnabled()
        compose.onNodeWithTag("pickCover").assertIsNotEnabled()
        compose.runOnIdle {
            assertTrue(session.state.inputLocked)
            assertFalse(session.state.titleEdited)
            assertEquals("", session.state.title)
            assertNull(session.result)
        }
        captureScreenshot("synthetic-registration-loading.png")

        evaluate(session, "window.publishMetadata();")
        val result = awaitResult(session) as WebViewProbeResult.Success

        assertEquals("합성 검증 작품", result.title)
        assertEquals("합성 작가", result.author)
        assertEquals(SYNTHETIC_COVER, result.coverUrl)
        assertEquals(TARGET_URL, result.finalUrl)
        compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains(result.title)
        compose.onNodeWithTag("registrationAuthor").assertTextContains("합성 작가")
        compose.runOnIdle {
            assertFalse(session.state.inputLocked)
            assertTrue(checkNotNull(session.probe).closed)
            assertEquals(1, session.callbackCount)
        }
        assertEquals(1, session.requests.count { it == TARGET_URL })
    }

    @Test
    fun aVerifiedTitleWithoutACoverOrAuthorStillProvidesACandidate() {
        val originalUrl = "$ORIGINAL_SHARE_URL&keep=a%2Fb+Z#shared"
        val session = showLocal("delayed-og.synthetic.html", originalUrl = originalUrl)
        awaitJavascriptReady(session)

        evaluate(session, "window.publishTitleOnly();")
        val result = awaitResult(session) as WebViewProbeResult.Success

        assertEquals("제목만 확인된 합성 작품", result.title)
        assertEquals(originalUrl, result.originalUrl)
        assertEquals(TARGET_URL, result.finalUrl)
        assertNull(result.author)
        assertEquals("", result.coverUrl)
        compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains(result.title)
        compose.runOnIdle {
            assertTrue(checkNotNull(session.probe).closed)
            assertEquals(1, session.callbackCount)
        }
    }

    @Test
    fun parserExceptionClosesTheWebViewAndRestoresManualInput() {
        val session = showLocal(
            "delayed-og.synthetic.html",
            title = "파싱 실패 후에도 유지할 제목",
            parse = { snapshot ->
                val result = KakaoMetadataParser().parse(snapshot)
                if (result is MetadataParseResult.Success) throw IllegalStateException("Injected parser failure")
                result
            },
        )
        awaitJavascriptReady(session)
        evaluate(session, "window.publishMetadata();")

        val result = awaitResult(session) as WebViewProbeResult.Failure

        assertEquals("invalid_snapshot", result.reason)
        compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains("파싱 실패 후에도 유지할 제목")
        compose.onNodeWithTag("link-1").assertIsEnabled()
        compose.runOnIdle {
            assertFalse(session.state.inputLocked)
            assertTrue(session.state.metadata is RegistrationMetadataState.Failed)
            assertTrue(checkNotNull(session.probe).closed)
            assertEquals(1, session.callbackCount)
        }
    }

    @Test
    fun cancellationWhileParsedMetadataIsPendingDoesNotPublishTheCandidate() {
        val parsing = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        val session = showLocal(
            "delayed-og.synthetic.html",
            title = "취소 후에도 유지할 제목",
            parse = { snapshot ->
                val result = KakaoMetadataParser().parse(snapshot)
                if (result is MetadataParseResult.Success) {
                    parsing.set(true)
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled.set(true)
                    }
                }
                result
            },
        )
        awaitJavascriptReady(session)
        evaluate(session, "window.publishMetadata();")
        compose.waitUntil(8_000) { parsing.get() }

        compose.onNodeWithTag("cancelMetadata").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            cancelled.get() && compose.runOnUiThread { session.probe?.closed == true }
        }

        compose.runOnIdle {
            assertNull(session.result)
            assertEquals(0, session.callbackCount)
            assertEquals(RegistrationMetadataState.Cancelled, session.state.metadata)
        }
        compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains("취소 후에도 유지할 제목")
    }

    @Test
    fun cancellationDisposesTheWebViewAndIgnoresALateCandidate() {
        val session = showLocal("delayed-og.synthetic.html", title = "직접 입력한 제목")
        awaitJavascriptReady(session)
        val client = compose.runOnIdle { checkNotNull(session.probe).view.webViewClient }
        compose.onNodeWithTag("cancelMetadata").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.runOnUiThread { session.probe?.closed == true } }

        compose.runOnIdle {
            val probe = checkNotNull(session.probe)
            probe.close()
            client.onPageFinished(probe.view, TARGET_URL)
            client.doUpdateVisitedHistory(probe.view, "https://page.kakao.com/content/99999999", false)
            session.complete(syntheticLateResult())
            assertEquals(RegistrationMetadataState.Cancelled, session.state.metadata)
            assertEquals("직접 입력한 제목", session.state.title)
            assertFalse(session.state.inputLocked)
            assertNull(session.result)
            assertEquals(0, session.callbackCount)
        }
        compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains("직접 입력한 제목")
        compose.onNodeWithTag("link-1").assertIsEnabled()
    }

    @Test
    fun removingTheHostClosesTheWebViewAndIgnoresALateCandidate() {
        val session = showLocal("delayed-og.synthetic.html", title = "유지할 초안")
        awaitJavascriptReady(session)
        compose.runOnIdle { session.screenRemoved = true }
        compose.waitUntil(5_000) { compose.runOnUiThread { session.probe?.closed == true } }

        compose.runOnIdle {
            session.complete(syntheticLateResult())
            assertNull(session.result)
            assertEquals("유지할 초안", session.state.title)
            assertEquals(0, session.callbackCount)
        }
    }

    @Test
    fun stoppingTheActivityClosesTheWebViewAndCancelsTheLoadingState() {
        val session = showLocal("delayed-og.synthetic.html", title = "백그라운드에서도 보존할 입력")
        awaitJavascriptReady(session)
        try {
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            instrumentation.runOnMainSync {
                assertTrue(checkNotNull(session.probe).closed)
                assertEquals(RegistrationMetadataState.Cancelled, session.state.metadata)
                assertEquals("백그라운드에서도 보존할 입력", session.state.title)
                assertNull(session.result)
            }
        } finally {
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        }
        compose.onNodeWithTag("registrationTitle").assertIsEnabled()
        assertEquals(1, session.requests.count { it == TARGET_URL })
    }

    @Test
    fun closingWithJavascriptEvaluationQueuedDoesNotPublishACandidate() {
        val session = showLocal("delayed-og.synthetic.html", title = "취소 전 입력")
        awaitJavascriptReady(session)
        compose.runOnIdle {
            val probe = checkNotNull(session.probe)
            probe.view.evaluateJavascript("window.publishMetadata(0);", null)
            probe.view.webViewClient.onPageFinished(probe.view, TARGET_URL)
            session.cancelAndClose()
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue(checkNotNull(session.probe).closed)
            assertEquals(RegistrationMetadataState.Cancelled, session.state.metadata)
            assertEquals("취소 전 입력", session.state.title)
            assertNull(session.result)
            assertEquals(0, session.callbackCount)
        }
    }

    @Test
    fun missingMetadataTimesOutAndReleasesManualInput() {
        val session = showLocal("missing-og.synthetic.html", timeoutMillis = 750, title = "기존 입력")
        val result = awaitResult(session) as WebViewProbeResult.Failure

        assertEquals("timeout", result.reason)
        compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains("기존 입력")
        compose.onNodeWithTag("link-1").assertIsEnabled()
        compose.runOnIdle {
            assertFalse(session.state.inputLocked)
            assertTrue(session.state.metadata is RegistrationMetadataState.Failed)
            assertTrue(checkNotNull(session.probe).closed)
        }
    }

    @Test
    fun javascriptNavigationToAnotherWorkIsStoppedBeforeItsRequest() {
        val session = showLocal("delayed-og.synthetic.html")
        awaitJavascriptReady(session)
        evaluate(session, "window.navigateOtherContent();")
        val result = awaitResult(session) as WebViewProbeResult.Failure

        assertEquals("unsupported_navigation", result.reason)
        assertFalse(session.requests.any { it.contains("99999999") })
        compose.onNodeWithTag("registrationTitle").assertIsEnabled()
        compose.runOnIdle { assertTrue(checkNotNull(session.probe).closed) }
    }

    @Test
    fun aLoginPageStopsTheProbeAndRestoresManualInput() {
        val session = showLocal("delayed-og.synthetic.html", title = "기존 작품 입력")
        awaitJavascriptReady(session)
        evaluate(session, "document.title = '로그인';")
        val result = awaitResult(session) as WebViewProbeResult.Failure

        assertEquals("authentication_or_block", result.reason)
        compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains("기존 작품 입력")
        compose.runOnIdle {
            assertFalse(session.state.inputLocked)
            assertTrue(checkNotNull(session.probe).closed)
        }
    }

    @Test
    fun metadataForAnotherWorkStopsBeforeTheTimeout() {
        val session = showLocal("delayed-og.synthetic.html", title = "유지할 제목")
        awaitJavascriptReady(session)
        evaluate(
            session,
            "document.querySelector('[property=\"og:url\"]').content = 'https://page.kakao.com/content/99999999';",
        )

        val result = awaitResult(session) as WebViewProbeResult.Failure

        assertEquals("invalid_snapshot", result.reason)
        assertFalse(session.requests.any { it.contains("99999999") })
        compose.onNodeWithTag("registrationTitle").assertIsEnabled().assertTextContains("유지할 제목")
        compose.runOnIdle { assertTrue(checkNotNull(session.probe).closed) }
    }

    @Test
    fun explicitlyRequestedKakaoPageProvidesRenderedMetadata() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("sekari.liveKakaoOg") == "true")
        val session = showSession(ProbeSession(LIVE_TARGET_URL, timeoutMillis = 15_000, originalUrl = ORIGINAL_SHARE_URL))
        val result = try {
            awaitResult(session, timeoutMillis = 20_000)
        } finally {
            writeLiveEvidence(session.result, session.originalUrl)
        }
        assertTrue("실제 페이지 조회 결과: $result", result is WebViewProbeResult.Success)
        result as WebViewProbeResult.Success
        assertEquals(ORIGINAL_SHARE_URL, result.originalUrl)
        assertEquals("늑대와 향신료", result.title)
        assertEquals("ISUNA HASEKURA,KEITO KOUME", result.author)
        assertTrue(result.coverUrl.startsWith("https://dn-img-page.kakao.com/"))
        assertTrue(result.elapsedMillis < 15_000)
        compose.runOnIdle { assertTrue(checkNotNull(session.probe).closed) }

        captureScreenshot("live-registration-result.png")
    }

    private fun writeLiveEvidence(
        result: WebViewProbeResult?,
        originalUrl: String,
    ) {
        val directory = outputDirectory()
        val headFile = File(directory, "live-rendered-head.html")
        check(!headFile.exists() || headFile.delete())
        val capturedAt = Instant.now().toString()
        val record = JSONObject()
            .put("source", "Android WebView rendered DOM; not raw HTTP HTML")
            .put("capturedAt", capturedAt)
            .put("originalUrl", originalUrl)
            .put("requestUrl", LIVE_TARGET_URL)
        when (result) {
            is WebViewProbeResult.Success -> {
                record
                    .put("result", "success")
                    .put("originalUrl", result.originalUrl)
                    .put("finalUrl", result.finalUrl)
                    .put("title", result.title)
                    .put("author", result.author)
                    .put("coverUrl", result.coverUrl)
                    .put("elapsedMillis", result.elapsedMillis)
                headFile.writeText(
                    "<!-- Source: $LIVE_TARGET_URL -->\n" +
                        "<!-- Captured at: $capturedAt -->\n" +
                        "<!-- Reduced Android WebView rendered metadata; not raw HTTP response HTML. -->\n" +
                        result.headHtml,
                    Charsets.UTF_8,
                )
            }

            is WebViewProbeResult.Failure -> {
                record.put("result", "failure").put("reason", result.reason)
            }

            null -> {
                record.put("result", "no_callback_before_test_deadline")
            }
        }
        File(directory, "live-rendered-metadata.json").writeText(record.toString(2), Charsets.UTF_8)
    }

    private fun showLocal(
        assetName: String,
        timeoutMillis: Long = 10_000,
        title: String = "",
        originalUrl: String = TARGET_URL,
        parse: suspend (RenderedMetadataHtml) -> MetadataParseResult = KakaoMetadataParser()::parse,
    ): ProbeSession {
        val html = instrumentation.context.assets
            .open("metadata/webview/$assetName")
            .use { it.readBytes() }
        val session = ProbeSession(TARGET_URL, timeoutMillis, title, originalUrl)
        session.parse = parse
        session.intercept = { request ->
            session.requests += request.url.toString()
            val bytes = if (request.isForMainFrame && request.url.toString() == TARGET_URL) html else ByteArray(0)
            WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(bytes))
        }
        return showSession(session)
    }

    private fun showSession(session: ProbeSession): ProbeSession {
        activeSession = session
        compose.setContent { ProbeHost(session) }
        return session
    }

    private fun awaitJavascriptReady(session: ProbeSession) {
        val ready = AtomicBoolean(false)
        compose.waitUntil(8_000) {
            instrumentation.runOnMainSync {
                session.probe?.takeUnless { it.closed }?.view?.evaluateJavascript(
                    "typeof window.publishMetadata === 'function'",
                ) { value -> if (value == "true") ready.set(true) }
            }
            ready.get()
        }
    }

    private fun evaluate(
        session: ProbeSession,
        script: String,
    ) {
        compose.runOnIdle { checkNotNull(session.probe).view.evaluateJavascript(script, null) }
    }

    private fun awaitResult(
        session: ProbeSession,
        timeoutMillis: Long = 8_000,
    ): WebViewProbeResult {
        compose.waitUntil(timeoutMillis) { session.result != null }
        compose.waitForIdle()
        return checkNotNull(session.result)
    }

    private fun captureScreenshot(fileName: String) {
        compose.waitForIdle()
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(outputDirectory(), fileName).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun outputDirectory(): File =
        File(checkNotNull(instrumentation.targetContext.getExternalFilesDir(null)), "webview-probe").apply {
            check(isDirectory || mkdirs())
        }

    @Composable
    private fun ProbeHost(session: ProbeSession) {
        if (session.screenRemoved) return
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner, session) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) session.cancelAndClose()
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                session.cancelAndClose()
            }
        }
        SekariTheme(darkTheme = false) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (session.state.metadata is RegistrationMetadataState.Loading) {
                    AndroidView(
                        factory = { context ->
                            val probe = RegistrationWebViewProbe(
                                context = context,
                                requestId = REQUEST_ID,
                                targetUrl = session.targetUrl,
                                originalUrl = session.originalUrl,
                                timeoutMillis = session.timeoutMillis,
                                intercept = session.intercept,
                                parse = session.parse,
                                onResult = {
                                    session.callbackCount++
                                    session.complete(it)
                                },
                            ).also { session.probe = it }
                            probe.start()
                            probe.start()
                            probe.view
                        },
                        modifier = Modifier.fillMaxSize(),
                        onReset = null,
                        onRelease = { releasedView -> session.probe?.takeIf { it.view === releasedView }?.close() },
                        update = {},
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                ) {
                    RegistrationScreen(
                        state = session.state,
                        coverFile = null,
                        coverLoading = false,
                        snackbar = remember { SnackbarHostState() },
                        onPickCover = {},
                        onFieldEdit = { edit ->
                            val action = edit.actionIfCurrent(session.state.textValue(edit.key))
                            if (action != null) session.state = reduceRegistration(session.state, action)
                            session.state.textValue(edit.key)
                        },
                        onAction = { action, input ->
                            val edited = input?.editsFor(session.state).orEmpty().fold(session.state, ::reduceRegistration)
                            session.state = reduceRegistration(edited, action)
                            if (input != null || action == RegistrationAction.Reset) session.state.textValues() else null
                        },
                    )
                }
            }
        }
    }

    private class ProbeSession(
        val targetUrl: String,
        val timeoutMillis: Long,
        title: String = "",
        val originalUrl: String = targetUrl,
    ) {
        var state by mutableStateOf(
            RegistrationUiState(
                title = title,
                titleEdited = title.isNotEmpty(),
                items = listOf(RegistrationItem(id = 1, platform = Platform.KAKAO_PAGE, rawLink = originalUrl)),
                metadata = RegistrationMetadataState.Loading(REQUEST_ID, 1, originalUrl, Platform.KAKAO_PAGE),
            ),
        )
        var screenRemoved by mutableStateOf(false)
        var probe: RegistrationWebViewProbe? = null
        var intercept: ((WebResourceRequest) -> WebResourceResponse?)? = null
        var parse: suspend (RenderedMetadataHtml) -> MetadataParseResult = KakaoMetadataParser()::parse
        val requests = CopyOnWriteArrayList<String>()
        var callbackCount = 0

        @Volatile
        var result: WebViewProbeResult? = null

        fun cancelAndClose() {
            if (state.metadata is RegistrationMetadataState.Loading) state = reduceRegistration(state, RegistrationAction.CancelMetadata)
            probe?.close()
        }

        fun complete(value: WebViewProbeResult) {
            val loading = state.metadata as? RegistrationMetadataState.Loading ?: return
            val item = state.items.singleOrNull { it.id == loading.itemId } ?: return
            val requestId = when (value) {
                is WebViewProbeResult.Success -> value.requestId
                is WebViewProbeResult.Failure -> value.requestId
            }
            if (screenRemoved || state.closeRequested || requestId != loading.requestId ||
                parseRegistrationLink(item.rawLink).url != loading.url || item.platform != loading.platform
            ) {
                return
            }
            result = value
            state = when (value) {
                is WebViewProbeResult.Failure -> reduceRegistration(state, RegistrationAction.MetadataFailed(value.requestId, value.reason))

                is WebViewProbeResult.Success -> state.copy(
                    title = value.title.ifBlank { state.title },
                    author = value.author ?: state.author,
                    metadata = RegistrationMetadataState.Succeeded(item.id),
                )
            }
        }
    }

    private fun syntheticLateResult() =
        WebViewProbeResult.Success(
            requestId = REQUEST_ID,
            originalUrl = TARGET_URL,
            finalUrl = TARGET_URL,
            title = "늦게 도착한 합성 제목",
            author = "늦게 도착한 합성 작가",
            coverUrl = SYNTHETIC_COVER,
            headHtml = "",
            elapsedMillis = 1,
        )

    private companion object {
        const val REQUEST_ID = 41L
        const val TARGET_URL = "https://page.kakao.com/content/52742170"
        const val SYNTHETIC_COVER = "https://dn-img-page.kakao.com/synthetic-cover.jpg"
        const val ORIGINAL_SHARE_URL = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170"

        // Exact prurl captured in build/verification/kakao-webview-review-2026-11-18/target.txt.
        const val LIVE_TARGET_URL =
            "https://page.kakao.com/content/52742170?utm_source=sh_more&plpu=" +
                "https%3A%2F%2Flink-page.kakao.com%2Fopen%2Fcontent%3Futm_source%3Dsh_more" +
                "%26series_id%3D52742170%26alfallback%3Dstore"
    }
}
