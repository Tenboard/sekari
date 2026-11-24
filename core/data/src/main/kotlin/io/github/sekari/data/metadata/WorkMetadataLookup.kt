package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.repository.WorkMetadataRepository
import io.github.sekari.data.validation.WebUrl
import io.github.sekari.data.validation.platformFromHost
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import javax.inject.Inject

class WorkMetadataLookup @Inject constructor(
    private val fetcher: HtmlFetcher,
    private val ridiParser: RidiMetadataParser,
    private val seriesParser: SeriesMetadataParser,
    private val kakaoResolver: KakaoPageResolver,
) : WorkMetadataRepository {
    override suspend fun lookup(originalUrl: String): MetadataLookupResult {
        currentCoroutineContext().ensureActive()
        val original = WebUrl.parseOrNull(originalUrl)
            ?: return MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.INVALID_URL))
        MetadataUrlPolicy.validate(original)?.let { reason ->
            return MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(originalUrl, reason))
        }
        if (platformFromHost(original.host) == Platform.KAKAO_PAGE) {
            return resolveKakao(originalUrl)
        }
        if (!original.isStaticWorkLink()) {
            return MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.UNSUPPORTED_URL))
        }

        val response = fetcher.fetch(originalUrl) { target ->
            val uri = target.toUri()
            uri.isStaticWorkLink() || uri.isSeriesWorkRedirect()
        }
        val fetched = when (response) {
            is HtmlFetchResult.Success -> response
            is HtmlFetchResult.Failure -> return MetadataLookupResult.Failure.Fetch(response)
        }
        currentCoroutineContext().ensureActive()
        val parsed = when (platformFromUrl(fetched.finalUrl)) {
            Platform.RIDI -> ridiParser.parse(fetched)
            Platform.NAVER_SERIES -> seriesParser.parse(fetched)
            else -> return MetadataLookupResult.Failure.Parse(MetadataParseFailureReason.INVALID_PAGE)
        }
        return when (parsed) {
            is MetadataParseResult.Success -> MetadataLookupResult.Success(parsed.result)
            is MetadataParseResult.Failure -> MetadataLookupResult.Failure.Parse(parsed.reason)
        }
    }

    private suspend fun resolveKakao(originalUrl: String): MetadataLookupResult =
        when (val resolved = kakaoResolver.resolve(originalUrl)) {
            is KakaoPageResolveResult.Success -> {
                MetadataLookupResult.RequiresWebView(resolved.target)
            }

            is KakaoPageResolveResult.Failure -> {
                val fetchFailure = resolved.fetchFailure
                if (fetchFailure != null) {
                    MetadataLookupResult.Failure.Fetch(fetchFailure)
                } else {
                    MetadataLookupResult.Failure.Resolve(resolved.reason)
                }
            }
        }

    private fun platformFromUrl(url: String): Platform = WebUrl.parseOrNull(url)?.host?.let(::platformFromHost) ?: Platform.UNKNOWN
}
