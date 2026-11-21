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
        MetadataUrlPolicy.validate(originalUrl)?.let { reason ->
            return MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(originalUrl, reason))
        }
        if (platformFromUrl(originalUrl) == Platform.KAKAO_PAGE) {
            return resolveKakao(originalUrl)
        }

        val fetched = when (val result = fetcher.fetch(originalUrl)) {
            is HtmlFetchResult.Success -> result
            is HtmlFetchResult.Failure -> return MetadataLookupResult.Failure.Fetch(result)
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
