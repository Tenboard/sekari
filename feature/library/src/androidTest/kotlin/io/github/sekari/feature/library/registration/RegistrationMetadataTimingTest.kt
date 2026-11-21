package io.github.sekari.feature.library.registration

import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.di.MetadataModule
import io.github.sekari.data.metadata.KakaoMetadataParser
import io.github.sekari.data.metadata.KakaoPageResolver
import io.github.sekari.data.metadata.KakaoPageTarget
import io.github.sekari.data.metadata.MetadataLookupResult
import io.github.sekari.data.metadata.MetadataParseResult
import io.github.sekari.data.metadata.RidiMetadataParser
import io.github.sekari.data.metadata.SeriesMetadataParser
import io.github.sekari.data.metadata.WorkMetadataLookup
import io.github.sekari.data.repository.WorkMetadataRepository
import io.github.sekari.feature.library.registration.metadata.KakaoMetadataWebView
import io.github.sekari.feature.library.registration.metadata.KakaoWebViewResult
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class RegistrationMetadataTimingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun measureOneExplicitlyRequestedLiveRegistration() {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("sekari.liveKakaoTiming") == "true")
        check(invocationStarted.compareAndSet(false, true)) { "Run each sample in a fresh app process." }
        val mode = checkNotNull(arguments.getString("sekari.timingMode"))
        require(mode == "on_demand" || mode == "precreated")
        val runId = checkNotNull(arguments.getString("sekari.timingRunId"))
        require(runId.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        val directory = File(checkNotNull(instrumentation.targetContext.getExternalFilesDir(null)), "metadata-timing")
        check(directory.isDirectory || directory.mkdirs())
        val output = File(directory, "$runId.json")
        check(!output.exists()) { "Use a new run ID to preserve previous evidence." }
        val sample = Sample(mode, runId)
        val store = ViewModelStore()
        try {
            sample.pssBeforeScreenKb = appPssKb()
            createModel(sample, store)
            showRegistration(sample)
            compose.waitForIdle()
            sample.screenReady = now()
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)).performSemanticsAction(SemanticsActions.Expand)
            compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement(ORIGINAL_URL)
            val button = compose.onNodeWithTag("fetchMetadata-1").performScrollTo().assertIsEnabled()
            Thread.sleep(2_000)
            instrumentation.runOnMainSync {
                sample.unclaimedView?.let { assertTrue(it.url == null || it.url == "about:blank") }
            }
            sample.pssIdleBeforeClickKb = appPssKb()

            sample.clickInvocation = now()
            button.performClick()
            compose.waitUntil(20_000) { sample.formResult != null }
            compose.waitForIdle()
            sample.uiIdleAfterResult = now()
            compose.onNodeWithTag("registrationTitle").assertIsEnabled()
            assertEquals(1, sample.resolveCount)
            val state = checkNotNull(sample.model).state.value
            assertFalse(state.inputLocked)
            assertEquals(ORIGINAL_URL, state.items.single().rawLink)
            state.items
                .single()
                .metadataResult
                ?.let { assertEquals(ORIGINAL_URL, it.originalUrl) }
        } catch (error: Throwable) {
            sample.testFailure = error.javaClass.simpleName + ": " + error.message.orEmpty()
            throw error
        } finally {
            try {
                writeEvidence(sample, output)
            } finally {
                instrumentation.runOnMainSync {
                    sample.runtime?.close()
                    sample.releaseUnclaimedView()
                    store.clear()
                }
                runBlocking {
                    withTimeout(5_000) {
                        sample.model
                            ?.viewModelScope
                            ?.coroutineContext
                            ?.get(Job)
                            ?.join()
                    }
                }
            }
        }
    }

    private fun createModel(
        sample: Sample,
        store: ViewModelStore,
    ) {
        val fetcher = MetadataModule.provideHtmlFetcher()
        val lookup = WorkMetadataLookup(fetcher, RidiMetadataParser(), SeriesMetadataParser(), KakaoPageResolver(fetcher))
        instrumentation.runOnMainSync {
            val model = RegistrationViewModel(
                covers = TestCoverRepository(CoverStorage(instrumentation.targetContext)),
                saved = SavedStateHandle(),
                lookupMetadata = LookupRegistrationMetadataUseCase(
                    repository = WorkMetadataRepository { originalUrl ->
                        sample.resolveCount++
                        sample.resolveStarted = now()
                        assertEquals(ORIGINAL_URL, originalUrl)
                        try {
                            lookup.lookup(originalUrl).also { sample.resolveResult = it }
                        } finally {
                            sample.resolveEnded = now()
                        }
                    },
                ),
                library = TestRegistrationRepository(),
            )
            sample.model = model
            store.put("timed-registration", model)
            model.viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                model.state.collect { state ->
                    if (sample.formResult == null &&
                        (
                            state.metadata is RegistrationMetadataState.Succeeded || state.metadata is RegistrationMetadataState.Failed ||
                                state.metadata == RegistrationMetadataState.Cancelled
                        )
                    ) {
                        sample.formPublished = now()
                        sample.formResult = state.metadata
                    }
                }
            }
        }
    }

    private fun showRegistration(sample: Sample) {
        sample.screenStarted = now()
        compose.setContent {
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(key1 = lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) sample.releaseUnclaimedView()
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    sample.releaseUnclaimedView()
                }
            }
            SekariTheme(darkTheme = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { context ->
                            FrameLayout(context).apply {
                                if (sample.mode == "precreated") {
                                    sample.precreateStarted = now()
                                    val view = WebView(context)
                                    sample.precreateConstructed = now()
                                    sample.unclaimedView = view
                                    view.isFocusable = false
                                    view.isFocusableInTouchMode = false
                                    view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                                    addView(
                                        view,
                                        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                                    )
                                    sample.precreateAttached = now()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        onReset = null,
                        onRelease = { sample.releaseUnclaimedView() },
                        update = {},
                    )
                    RegistrationContent(
                        model = checkNotNull(sample.model),
                        snackbar = remember { SnackbarHostState() },
                        onMessage = {},
                        onClose = {},
                        createMetadataWebView = { context, target, timeout, onResult ->
                            createTimedRuntime(sample, context, target, timeout, onResult)
                        },
                    )
                }
            }
        }
    }

    private fun createTimedRuntime(
        sample: Sample,
        context: Context,
        target: KakaoPageTarget,
        timeoutMillis: Long,
        onResult: (KakaoWebViewResult) -> Unit,
    ): KakaoMetadataWebView {
        sample.runtimeFactoryStarted = now()
        sample.runtimeTimeoutMillis = timeoutMillis
        val existing = sample.unclaimedView
        if (sample.mode == "precreated") {
            checkNotNull(existing)
            sample.precreatedUrlBeforeTransfer = existing.url
            assertTrue(existing.url == null || existing.url == "about:blank")
        }
        sample.unclaimedView = null
        (existing?.parent as? ViewGroup)?.removeView(existing)
        val parser = KakaoMetadataParser()
        try {
            return KakaoMetadataWebView(
                context = context,
                target = target,
                timeoutMillis = timeoutMillis,
                createView = { viewContext -> existing ?: WebView(viewContext) },
                parse = { snapshot ->
                    val started = now()
                    if (sample.firstSnapshot == null) sample.firstSnapshot = started
                    sample.parseCount++
                    try {
                        parser.parse(snapshot).also { result ->
                            if (result is MetadataParseResult.Success && sample.firstValidMetadata == null) {
                                sample.firstValidMetadata = now()
                            }
                        }
                    } finally {
                        sample.parseTotalNanos += now() - started
                    }
                },
                onResult = { result ->
                    sample.resultCallback = now()
                    sample.webViewResult = result
                    onResult(result)
                },
            ).also {
                sample.runtime = it
                if (existing != null) {
                    assertSame(existing, it.view)
                    sample.sameViewReused = true
                }
            }
        } catch (error: Throwable) {
            existing?.destroy()
            throw error
        } finally {
            sample.runtimeFactoryEnded = now()
        }
    }

    private fun writeEvidence(
        sample: Sample,
        output: File,
    ) {
        val state = sample.model?.state?.value
        val parsed = state?.items?.singleOrNull()?.metadataResult
        val resolved = sample.resolveResult
        val rendered = sample.webViewResult
        val provider = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WebView.getCurrentWebViewPackage() else null
        val timings = JSONObject()
            .put("screenSetupMillis", millis(sample.screenStarted, sample.screenReady))
            .put("precreateConstructorMillis", millis(sample.precreateStarted, sample.precreateConstructed))
            .put("precreateAndAttachMillis", millis(sample.precreateStarted, sample.precreateAttached))
            .put("screenReadyToClickInvocationMillis", millis(sample.screenReady, sample.clickInvocation))
            .put("clickInvocationToResolverStartMillis", millis(sample.clickInvocation, sample.resolveStarted))
            .put("clickInvocationToFormPublishedMillis", millis(sample.clickInvocation, sample.formPublished))
            .put("resolverStartToFormPublishedMillis", millis(sample.resolveStarted, sample.formPublished))
            .put("resolverMillis", millis(sample.resolveStarted, sample.resolveEnded))
            .put("resolverEndToRuntimeFactoryMillis", millis(sample.resolveEnded, sample.runtimeFactoryStarted))
            .put("runtimeFactoryMillis", millis(sample.runtimeFactoryStarted, sample.runtimeFactoryEnded))
            .put("runtimeFactoryEndToFirstSnapshotMillis", millis(sample.runtimeFactoryEnded, sample.firstSnapshot))
            .put("runtimeFactoryEndToFirstValidMetadataMillis", millis(sample.runtimeFactoryEnded, sample.firstValidMetadata))
            .put("runtimeFactoryEndToCallbackMillis", millis(sample.runtimeFactoryEnded, sample.resultCallback))
            .put("resultCallbackToFormPublishedMillis", millis(sample.resultCallback, sample.formPublished))
            .put("formPublishedToUiIdleMillis", millis(sample.formPublished, sample.uiIdleAfterResult))
            .put("parseAccumulatedWallMillis", sample.parseTotalNanos / 1_000_000.0)
            .put("loadUrlToStableMetadataMillis", (rendered as? KakaoWebViewResult.Success)?.elapsedMillis ?: JSONObject.NULL)
            .put("remainingRuntimeBudgetMillis", sample.runtimeTimeoutMillis ?: JSONObject.NULL)
        val record = JSONObject()
            .put("source", "Opt-in live Android instrumentation; test-only WebView factory injection; not a synthetic fixture")
            .put("capturedAt", Instant.now().toString())
            .put("runId", sample.runId)
            .put("mode", sample.mode)
            .put("samePrecreatedViewReused", sample.sameViewReused ?: JSONObject.NULL)
            .put("precreatedUrlBeforeTransfer", sample.precreatedUrlBeforeTransfer ?: JSONObject.NULL)
            .put("pid", Process.myPid())
            .put("sdk", Build.VERSION.SDK_INT)
            .put("device", Build.MANUFACTURER + " " + Build.MODEL)
            .put("webViewPackage", provider?.packageName ?: JSONObject.NULL)
            .put("webViewVersion", provider?.versionName ?: JSONObject.NULL)
            .put("originalUrl", ORIGINAL_URL)
            .put("resolvedUrl", (resolved as? MetadataLookupResult.RequiresWebView)?.target?.pageUrl ?: JSONObject.NULL)
            .put("finalUrl", parsed?.finalUrl ?: (rendered as? KakaoWebViewResult.Success)?.metadata?.finalUrl ?: JSONObject.NULL)
            .put("result", if (sample.formResult is RegistrationMetadataState.Succeeded) "success" else "failure")
            .put("formState", sample.formResult?.javaClass?.simpleName ?: JSONObject.NULL)
            .put("resolveFailure", (resolved as? MetadataLookupResult.Failure.Resolve)?.reason?.name ?: JSONObject.NULL)
            .put("fetchFailure", (resolved as? MetadataLookupResult.Failure.Fetch)?.failure?.reason?.name ?: JSONObject.NULL)
            .put("webViewFailure", (rendered as? KakaoWebViewResult.Failure)?.reason?.name ?: JSONObject.NULL)
            .put("formFailure", (sample.formResult as? RegistrationMetadataState.Failed)?.message ?: JSONObject.NULL)
            .put("testFailure", sample.testFailure ?: JSONObject.NULL)
            .put("title", parsed?.metadata?.title?.value ?: JSONObject.NULL)
            .put("resolveCount", sample.resolveCount)
            .put("parseCount", sample.parseCount)
            .put("timings", timings)
            .put(
                "memory",
                JSONObject()
                    .put("scope", "App process PSS only; excludes WebView renderer processes; sampled outside timed button work")
                    .put("beforeScreenPssKb", sample.pssBeforeScreenKb ?: JSONObject.NULL)
                    .put("idleBeforeClickPssKb", sample.pssIdleBeforeClickKb ?: JSONObject.NULL),
            ).put(
                "measurementNotes",
                "Fresh app process per invocation; persistent WebView cache/profile retained. No preloaded URL. " +
                    "Button timing includes Compose performClick synchronization, not just onClick. " +
                    "Resolver timing now starts at common lookup entry and includes URL policy, HTTP, redirects and bridge parsing. " +
                    "Parse wall time includes dispatcher scheduling and validation. " +
                    "Two equal successful observations are required at 250 ms polling intervals. " +
                    "Form publication is StateFlow observation; UI idle is recorded separately. " +
                    "WebView provider metadata is read after timing.",
            )
        output.writeText(record.toString(2), Charsets.UTF_8)
    }

    private class Sample(
        val mode: String,
        val runId: String,
    ) {
        var model: RegistrationViewModel? = null
        var runtime: KakaoMetadataWebView? = null
        var unclaimedView: WebView? = null
        var resolveCount = 0
        var parseCount = 0
        var parseTotalNanos = 0L
        var resolveResult: MetadataLookupResult? = null
        var webViewResult: KakaoWebViewResult? = null
        var sameViewReused: Boolean? = null
        var precreatedUrlBeforeTransfer: String? = null

        @Volatile
        var formResult: RegistrationMetadataState? = null
        var screenStarted: Long? = null
        var screenReady: Long? = null
        var precreateStarted: Long? = null
        var precreateConstructed: Long? = null
        var precreateAttached: Long? = null
        var clickInvocation: Long? = null
        var resolveStarted: Long? = null
        var resolveEnded: Long? = null
        var runtimeFactoryStarted: Long? = null
        var runtimeFactoryEnded: Long? = null
        var firstSnapshot: Long? = null
        var firstValidMetadata: Long? = null
        var resultCallback: Long? = null
        var formPublished: Long? = null
        var uiIdleAfterResult: Long? = null
        var runtimeTimeoutMillis: Long? = null
        var pssBeforeScreenKb: Int? = null
        var pssIdleBeforeClickKb: Int? = null
        var testFailure: String? = null

        fun releaseUnclaimedView() {
            val view = unclaimedView ?: return
            unclaimedView = null
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
    }

    private companion object {
        const val ORIGINAL_URL = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170"
        val invocationStarted = AtomicBoolean(false)

        fun now(): Long = SystemClock.elapsedRealtimeNanos()

        fun millis(
            start: Long?,
            end: Long?,
        ): Any = if (start == null || end == null) JSONObject.NULL else (end - start) / 1_000_000.0

        fun appPssKb(): Int = Debug.MemoryInfo().also(Debug::getMemoryInfo).totalPss
    }
}
