package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.validation.WebUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import javax.inject.Inject

class KakaoMetadataParser @Inject constructor() {
    suspend fun parse(html: RenderedMetadataHtml): MetadataParseResult =
        withContext(Dispatchers.Default) {
            currentCoroutineContext().ensureActive()
            if (!html.target.acceptsPage(html.target.pageUrl) || !html.target.acceptsPage(html.finalUrl)) {
                return@withContext MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
            }
            if (html.headHtml.length > MAX_RENDERED_HEAD_CHARS) {
                return@withContext MetadataParseResult.Failure(MetadataParseFailureReason.CONTENT_TOO_LARGE)
            }

            val document = Jsoup.parse(html.headHtml, html.finalUrl)
            val result = extract(html, document)
            currentCoroutineContext().ensureActive()
            result
        }

    private fun extract(
        html: RenderedMetadataHtml,
        document: Document,
    ): MetadataParseResult {
        val titleValues = metaValues(document, "meta[property=og:title]")
        val pageTitleKinds = (listOf(document.title()) + titleValues).mapNotNull(::classifyMetadataPageTitle)
        if (MetadataPageTitleKind.BLOCKED in pageTitleKinds) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.BLOCKED_PAGE)
        }
        if (MetadataPageTitleKind.ERROR in pageTitleKinds) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
        }
        val ogUrls = metaValues(document, "meta[property=og:url]")
        val ogUrl = ogUrls.singleOrNull()
        if (ogUrls.all(String::isBlank) || (ogUrl != null && isCommonOgUrl(ogUrl))) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.METADATA_UNAVAILABLE)
        }
        if (ogUrl == null || kakaoOgContentId(ogUrl) != html.target.contentId) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
        }
        val metadata = WorkMetadata(
            title = textCandidate(titleValues.singleOrNull()),
            authorDisplay = textCandidate(metaValues(document, "meta[name=author]").singleOrNull()),
            coverImageUrl = coverCandidate(metaValues(document, "meta[property=og:image]").singleOrNull()),
            contentId = MetadataCandidate(html.target.contentId, ValueSource.HTML),
        )
        if (metadata.title == null && metadata.authorDisplay == null && metadata.coverImageUrl == null) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.METADATA_UNAVAILABLE)
        }
        return MetadataParseResult.Success(
            WorkMetadataResult(
                originalUrl = html.target.originalUrl,
                finalUrl = html.finalUrl,
                resolvedPlatform = Platform.KAKAO_PAGE,
                metadata = metadata,
            ),
        )
    }

    private fun metaValues(
        document: Document,
        selector: String,
    ): List<String> =
        document
            .head()
            .select(selector)
            .map { it.attr("content").trim() }
            .distinct()

    private fun isCommonOgUrl(url: String): Boolean {
        val uri = WebUrl.parseOrNull(url) ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && uri.host.equals("page.kakao.com", ignoreCase = true) &&
            uri.port in listOf(-1, 443) && uri.rawPath in listOf("", "/") && uri.rawQuery == null && uri.rawFragment == null
    }

    private fun textCandidate(value: String?): MetadataCandidate? =
        value
            ?.takeIf { text ->
                text.isNotBlank() && text !in commonText && '\uFFFD' !in text &&
                    text.none { it.isISOControl() && !it.isWhitespace() }
            }?.let { MetadataCandidate(it, ValueSource.HTML) }

    private fun coverCandidate(value: String?): MetadataCandidate? {
        val uri = value?.let(WebUrl::parseOrNull) ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.port !in listOf(-1, 443) ||
            uri.path.endsWith("/shared/ogImage.png") || '\uFFFD' in value
        ) {
            return null
        }
        return MetadataCandidate(value, ValueSource.HTML)
    }

    private companion object {
        const val MAX_RENDERED_HEAD_CHARS = 8192
        val commonText = setOf("카카오페이지", "콘텐츠홈")
    }
}
