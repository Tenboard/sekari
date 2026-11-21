package io.github.sekari.feature.library.registration.webview

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import io.github.sekari.data.metadata.KakaoMetadataParser
import io.github.sekari.data.metadata.KakaoPageTarget
import io.github.sekari.data.metadata.MetadataParseResult
import io.github.sekari.data.metadata.RenderedMetadataHtml
import io.github.sekari.data.validation.WebUrl
import io.github.sekari.feature.library.registration.metadata.KakaoMetadataWebView
import io.github.sekari.feature.library.registration.metadata.KakaoWebViewResult
import java.util.Locale

internal sealed interface WebViewProbeResult {
    data class Success(
        val requestId: Long,
        val originalUrl: String,
        val finalUrl: String,
        val title: String,
        val author: String?,
        val coverUrl: String,
        val headHtml: String,
        val elapsedMillis: Long,
    ) : WebViewProbeResult

    data class Failure(
        val requestId: Long,
        val reason: String,
    ) : WebViewProbeResult
}

// 기존 검증 화면·증거 파일 형식만 유지하고 실제 조회·파싱은 제품 컴포넌트를 사용합니다.
internal class RegistrationWebViewProbe(
    context: Context,
    requestId: Long,
    targetUrl: String,
    originalUrl: String = targetUrl,
    timeoutMillis: Long = 15_000,
    intercept: ((WebResourceRequest) -> WebResourceResponse?)? = null,
    parse: suspend (RenderedMetadataHtml) -> MetadataParseResult = KakaoMetadataParser()::parse,
    onResult: (WebViewProbeResult) -> Unit,
) {
    private val loader = KakaoMetadataWebView(
        context = context,
        target = KakaoPageTarget(
            originalUrl,
            targetUrl,
            WebUrl
                .parseOrNull(targetUrl)
                ?.path
                ?.trimEnd('/')
                ?.substringAfterLast('/')
                .orEmpty(),
        ),
        timeoutMillis = timeoutMillis,
        intercept = intercept,
        parse = parse,
        onResult = { result ->
            onResult(
                when (result) {
                    is KakaoWebViewResult.Success -> WebViewProbeResult.Success(
                        requestId = requestId,
                        originalUrl = result.metadata.originalUrl,
                        finalUrl = result.metadata.finalUrl,
                        title = result.metadata.metadata.title
                            ?.value
                            .orEmpty(),
                        author = result.metadata.metadata.authorDisplay
                            ?.value,
                        coverUrl = result.metadata.metadata.coverImageUrl
                            ?.value
                            .orEmpty(),
                        headHtml = result.snapshot.headHtml,
                        elapsedMillis = result.elapsedMillis,
                    )

                    is KakaoWebViewResult.Failure -> WebViewProbeResult.Failure(requestId, result.reason.name.lowercase(Locale.ROOT))
                },
            )
        },
    )
    val view get() = loader.view
    val closed get() = loader.closed

    fun start() = loader.start()

    fun close() = loader.close()
}
