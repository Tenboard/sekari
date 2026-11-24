package io.github.sekari.data.metadata

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import javax.inject.Inject

class KakaoPageResolver @Inject constructor(
    private val fetcher: HtmlFetcher,
) {
    private val parser = HtmlDocumentParser()

    suspend fun resolve(originalUrl: String): KakaoPageResolveResult {
        currentCoroutineContext().ensureActive()
        kakaoDetailContentId(originalUrl)?.let { contentId ->
            return KakaoPageResolveResult.Success(KakaoPageTarget(originalUrl, originalUrl, contentId))
        }
        val contentId = kakaoSharedContentId(originalUrl)
            ?: return KakaoPageResolveResult.Failure(KakaoPageResolveFailureReason.UNSUPPORTED_LINK)

        val response = fetcher.fetch(originalUrl) { target ->
            val url = target.toString()
            kakaoSharedContentId(url) == contentId || kakaoDetailContentId(url) == contentId ||
                kakaoBridgeTarget(url)?.let(::kakaoDetailContentId) == contentId
        }
        val fetched = when (response) {
            is HtmlFetchResult.Success -> response
            is HtmlFetchResult.Failure -> return KakaoPageResolveResult.Failure(KakaoPageResolveFailureReason.FETCH_FAILED, response)
        }
        currentCoroutineContext().ensureActive()
        val document = when (val parsed = parser.parse(fetched)) {
            is HtmlDocumentResult.Success -> parsed.document
            is HtmlDocumentResult.Failure -> return KakaoPageResolveResult.Failure(KakaoPageResolveFailureReason.UNVERIFIED_TARGET)
        }
        when (classifyMetadataPageTitle(document.title())) {
            MetadataPageTitleKind.BLOCKED -> return KakaoPageResolveResult.Failure(KakaoPageResolveFailureReason.BLOCKED_PAGE)
            MetadataPageTitleKind.ERROR -> return KakaoPageResolveResult.Failure(KakaoPageResolveFailureReason.UNVERIFIED_TARGET)
            null -> Unit
        }
        val pageUrl = when {
            kakaoDetailContentId(fetched.finalUrl) != null -> fetched.finalUrl
            else -> kakaoBridgeTarget(fetched.finalUrl)
        } ?: return KakaoPageResolveResult.Failure(KakaoPageResolveFailureReason.UNVERIFIED_TARGET)
        val target = KakaoPageTarget(originalUrl, pageUrl, contentId)
        return if (target.acceptsPage(pageUrl)) {
            KakaoPageResolveResult.Success(target)
        } else {
            KakaoPageResolveResult.Failure(KakaoPageResolveFailureReason.UNVERIFIED_TARGET)
        }
    }
}
