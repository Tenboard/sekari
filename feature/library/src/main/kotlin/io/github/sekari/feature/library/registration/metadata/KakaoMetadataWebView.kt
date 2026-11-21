package io.github.sekari.feature.library.registration.metadata

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.ClientCertRequest
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi
import io.github.sekari.data.metadata.KakaoMetadataParser
import io.github.sekari.data.metadata.KakaoPageTarget
import io.github.sekari.data.metadata.MetadataParseFailureReason
import io.github.sekari.data.metadata.MetadataParseResult
import io.github.sekari.data.metadata.RenderedMetadataHtml
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.validation.WebUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject

internal sealed interface KakaoWebViewResult {
    data class Success(
        val metadata: WorkMetadataResult,
        val snapshot: RenderedMetadataHtml,
        val elapsedMillis: Long,
    ) : KakaoWebViewResult

    data class Failure(
        val reason: KakaoWebViewFailureReason,
        val httpStatusCode: Int? = null,
    ) : KakaoWebViewResult
}

internal enum class KakaoWebViewFailureReason {
    UNAVAILABLE,
    TIMEOUT,
    UNSUPPORTED_NAVIGATION,
    UNSUPPORTED_RESOURCE,
    NETWORK_ERROR,
    HTTP_ERROR,
    TLS_ERROR,
    AUTHENTICATION_OR_BLOCK,
    DOWNLOAD_REQUESTED,
    SCRIPT_DIALOG,
    UNSAFE_PAGE,
    RENDERER_GONE,
    SNAPSHOT_TOO_LARGE,
    INVALID_SNAPSHOT,
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
internal class KakaoMetadataWebView(
    context: Context,
    private val target: KakaoPageTarget,
    private val timeoutMillis: Long = 15_000,
    private val intercept: ((WebResourceRequest) -> WebResourceResponse?)? = null,
    private val parse: suspend (RenderedMetadataHtml) -> MetadataParseResult = KakaoMetadataParser()::parse,
    createView: (Context) -> WebView = ::WebView,
    private val onResult: (KakaoWebViewResult) -> Unit,
) {
    init {
        check(Looper.myLooper() == Looper.getMainLooper())
        require(timeoutMillis > 0)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false
    private var startedAt = 0L
    private var navigationCount = 0
    private var generation = 0
    private var evaluating = false
    private var rendererGone = false
    private var previousMetadata: WorkMetadataResult? = null
    private val deadline = Runnable { fail(KakaoWebViewFailureReason.TIMEOUT) }
    private val observation = Runnable { observe() }

    var closed = false
        private set

    val view = createView(context).apply {
        configureForMetadata()
        webChromeClient = createChromeClient()
        webViewClient = createPageClient()
    }

    fun start(deadlineElapsedRealtimeMillis: Long = SystemClock.elapsedRealtime() + timeoutMillis) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (started || closed) return
        started = true
        if (!target.acceptsPage(target.pageUrl)) {
            fail(KakaoWebViewFailureReason.UNSUPPORTED_NAVIGATION)
            return
        }
        startedAt = SystemClock.elapsedRealtime()
        val remainingMillis = deadlineElapsedRealtimeMillis - startedAt
        if (remainingMillis <= 0) {
            fail(KakaoWebViewFailureReason.TIMEOUT)
            return
        }
        handler.postDelayed(deadline, remainingMillis)
        view.loadUrl(target.pageUrl)
    }

    fun close() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (closed) return
        closed = true
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        if (!rendererGone) view.stopLoading()
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    private fun observe() {
        if (closed || evaluating) return
        evaluating = true
        handler.removeCallbacks(observation)
        val observedGeneration = generation
        view.evaluateJavascript(OBSERVE_METADATA) { value ->
            if (closed) return@evaluateJavascript
            if (observedGeneration != generation) {
                observeLater()
                return@evaluateJavascript
            }
            val snapshot = readSnapshot(value) ?: return@evaluateJavascript
            parseSnapshot(snapshot, observedGeneration)
        }
    }

    private fun parseSnapshot(
        snapshot: RenderedMetadataHtml,
        observedGeneration: Int,
    ) {
        scope.launch {
            val result = try {
                parse(snapshot)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
            }
            if (closed) return@launch
            if (observedGeneration != generation) {
                observeLater()
                return@launch
            }
            handleParseResult(result, snapshot)
        }
    }

    private fun handleParseResult(
        result: MetadataParseResult,
        snapshot: RenderedMetadataHtml,
    ) {
        when (result) {
            is MetadataParseResult.Success -> {
                if (result.result == previousMetadata) {
                    finish(KakaoWebViewResult.Success(result.result, snapshot, SystemClock.elapsedRealtime() - startedAt))
                    return
                }
                previousMetadata = result.result
            }

            is MetadataParseResult.Failure -> {
                previousMetadata = null
                when (result.reason) {
                    MetadataParseFailureReason.CONTENT_TOO_LARGE -> fail(KakaoWebViewFailureReason.SNAPSHOT_TOO_LARGE)
                    MetadataParseFailureReason.INVALID_PAGE -> fail(KakaoWebViewFailureReason.INVALID_SNAPSHOT)
                    MetadataParseFailureReason.BLOCKED_PAGE -> fail(KakaoWebViewFailureReason.AUTHENTICATION_OR_BLOCK)
                    MetadataParseFailureReason.METADATA_UNAVAILABLE -> Unit
                }
            }
        }
        observeLater()
    }

    private fun readSnapshot(value: String): RenderedMetadataHtml? {
        if (value.length > MAX_SNAPSHOT_CHARS) {
            fail(KakaoWebViewFailureReason.SNAPSHOT_TOO_LARGE)
            return null
        }
        return try {
            val snapshot = JSONObject(value)
            when {
                !target.acceptsPage(snapshot.getString("url")) -> {
                    fail(KakaoWebViewFailureReason.UNSUPPORTED_NAVIGATION)
                    null
                }

                snapshot.optBoolean("tooLarge") -> {
                    fail(KakaoWebViewFailureReason.SNAPSHOT_TOO_LARGE)
                    null
                }

                else -> {
                    RenderedMetadataHtml(target, snapshot.getString("url"), snapshot.getString("headHtml"))
                }
            }
        } catch (_: JSONException) {
            fail(KakaoWebViewFailureReason.INVALID_SNAPSHOT)
            null
        }
    }

    private fun observeLater() {
        evaluating = false
        if (!closed) handler.postDelayed(observation, 250)
    }

    private fun blockedResponse() = WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), "".byteInputStream())

    private fun fail(reason: KakaoWebViewFailureReason) = finish(KakaoWebViewResult.Failure(reason))

    private fun finish(result: KakaoWebViewResult) {
        if (closed) return
        close()
        onResult(result)
    }

    private fun WebView.configureForMetadata() {
        isFocusable = false
        isFocusableInTouchMode = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setOnTouchListener { _, _ -> true }
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        setDownloadListener { _, _, _, _, _ -> fail(KakaoWebViewFailureReason.DOWNLOAD_REQUESTED) }
    }

    private fun createChromeClient(): WebChromeClient =
        object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()

            override fun onJsAlert(
                view: WebView,
                url: String,
                message: String,
                result: JsResult,
            ): Boolean {
                result.cancel()
                fail(KakaoWebViewFailureReason.SCRIPT_DIALOG)
                return true
            }

            override fun onJsConfirm(
                view: WebView,
                url: String,
                message: String,
                result: JsResult,
            ): Boolean = onJsAlert(view, url, message, result)

            override fun onJsPrompt(
                view: WebView,
                url: String,
                message: String,
                defaultValue: String,
                result: JsPromptResult,
            ): Boolean {
                result.cancel()
                fail(KakaoWebViewFailureReason.SCRIPT_DIALOG)
                return true
            }
        }

    private fun createPageClient(): WebViewClient =
        object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                val reject = !target.acceptsPage(request.url.toString())
                if (reject) fail(KakaoWebViewFailureReason.UNSUPPORTED_NAVIGATION)
                return reject
            }

            override fun onPageStarted(
                view: WebView,
                url: String,
                favicon: Bitmap?,
            ) {
                generation++
                previousMetadata = null
                if (!target.acceptsPage(url) || ++navigationCount > 6) fail(KakaoWebViewFailureReason.UNSUPPORTED_NAVIGATION)
            }

            override fun doUpdateVisitedHistory(
                view: WebView,
                url: String,
                isReload: Boolean,
            ) {
                if (!target.acceptsPage(url)) fail(KakaoWebViewFailureReason.UNSUPPORTED_NAVIGATION)
            }

            override fun onPageFinished(
                view: WebView,
                url: String,
            ) {
                if (!target.acceptsPage(url)) fail(KakaoWebViewFailureReason.UNSUPPORTED_NAVIGATION) else observe()
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                val uri = WebUrl.parseOrNull(request.url.toString())
                if (uri == null || !uri.scheme.equals("https", ignoreCase = true) || uri.port !in listOf(-1, 443) ||
                    (request.isForMainFrame && !target.acceptsPage(request.url.toString()))
                ) {
                    handler.post { fail(KakaoWebViewFailureReason.UNSUPPORTED_RESOURCE) }
                    return blockedResponse()
                }
                if (intercept != null) return intercept.invoke(request) ?: blockedResponse()
                return null
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) fail(KakaoWebViewFailureReason.NETWORK_ERROR)
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse,
            ) {
                if (request.isForMainFrame || errorResponse.statusCode in setOf(401, 403, 429)) {
                    finish(KakaoWebViewResult.Failure(KakaoWebViewFailureReason.HTTP_ERROR, errorResponse.statusCode))
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError,
            ) {
                handler.cancel()
                fail(KakaoWebViewFailureReason.TLS_ERROR)
            }

            override fun onReceivedHttpAuthRequest(
                view: WebView,
                handler: HttpAuthHandler,
                host: String,
                realm: String,
            ) {
                handler.cancel()
                fail(KakaoWebViewFailureReason.AUTHENTICATION_OR_BLOCK)
            }

            override fun onReceivedClientCertRequest(
                view: WebView,
                request: ClientCertRequest,
            ) {
                request.cancel()
                fail(KakaoWebViewFailureReason.AUTHENTICATION_OR_BLOCK)
            }

            @RequiresApi(27)
            override fun onSafeBrowsingHit(
                view: WebView,
                request: WebResourceRequest,
                threatType: Int,
                callback: SafeBrowsingResponse,
            ) {
                callback.backToSafety(true)
                fail(KakaoWebViewFailureReason.UNSAFE_PAGE)
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail,
            ): Boolean {
                rendererGone = true
                fail(KakaoWebViewFailureReason.RENDERER_GONE)
                return true
            }
        }

    private companion object {
        const val MAX_SNAPSHOT_CHARS = 64 * 1024

        // shortcut: 전체 전송량·하위 리디렉션은 제한하지 않음, 요청별 네트워크 제어가 필요해질 때 보완합니다.
        val OBSERVE_METADATA =
            """
            (() => {
              const names = new Set(['og:title', 'og:image', 'og:url', 'author', 'article:author']);
              const nodes = Array.from(document.head.querySelectorAll('meta')).filter(n => names.has(n.getAttribute('property') || n.getAttribute('name')));
              const title = document.head.querySelector('title');
              if (title) nodes.unshift(title);
              const headHtml = nodes.map(n => n.outerHTML).join('\n');
              const url = location.href;
              if (headHtml.length > 8192 || nodes.length > 10) return { url, tooLarge: true };
              return { url, headHtml };
            })()
            """.trimIndent()
    }
}
