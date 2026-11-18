package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.validation.WebUrl
import io.github.sekari.data.validation.platformFromHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import javax.inject.Inject

class SeriesMetadataParser @Inject constructor() {
    private val documentParser = HtmlDocumentParser()

    suspend fun parse(html: HtmlFetchResult.Success): MetadataParseResult =
        withContext(Dispatchers.Default) {
            currentCoroutineContext().ensureActive()
            if (html.body.size > MAX_HTML_BYTES) {
                return@withContext MetadataParseResult.Failure(MetadataParseFailureReason.CONTENT_TOO_LARGE)
            }
            val contentId = seriesContentId(html.finalUrl)
                ?: return@withContext MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
            val original = WebUrl.parseOrNull(html.originalUrl)
                ?: return@withContext MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
            if (MetadataUrlPolicy.validate(html.originalUrl) != null ||
                (platformFromHost(original.host) == Platform.NAVER_SERIES && seriesContentId(html.originalUrl) != contentId)
            ) {
                return@withContext MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
            }
            val document = when (val parsed = documentParser.parse(html)) {
                is HtmlDocumentResult.Success -> {
                    parsed.document
                }

                is HtmlDocumentResult.Failure -> {
                    return@withContext MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
                }
            }
            val result = extract(html, document, contentId)
            currentCoroutineContext().ensureActive()
            result
        }

    private fun extract(
        html: HtmlFetchResult.Success,
        document: Document,
        contentId: String,
    ): MetadataParseResult {
        val ogTitles = metaValues(document, "og:title")
        val pageTitleKinds = (listOf(document.title()) + ogTitles).mapNotNull(::classifyMetadataPageTitle)
        if (MetadataPageTitleKind.BLOCKED in pageTitleKinds) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.BLOCKED_PAGE)
        }
        if (MetadataPageTitleKind.ERROR in pageTitleKinds) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
        }
        val identityUrls = document.head().select("link[rel=canonical]").map { it.attr("href").trim() } +
            metaValues(document, "og:url")
        if (identityUrls.isEmpty() || identityUrls.any { seriesContentId(it) != contentId }) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
        }

        val detail = document.select("#ct .nstore_content").singleOrNull()
        val titles = ogTitles + detail?.select(".content_text > strong").orEmpty().map { it.text() }
        val bodyImages = detail
            ?.select(".content_thum > a.thum_img > img")
            .orEmpty()
            .map { it.attr("src").trim() }
            .filter(String::isNotEmpty)
        val metadata = WorkMetadata(
            title = textCandidate(
                titles
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                    .distinct()
                    .singleOrNull(),
            ),
            authorDisplay = authorCandidate(detail),
            coverImageUrl = coverCandidate((bodyImages.ifEmpty { metaValues(document, "og:image") }).distinct().singleOrNull()),
            contentId = MetadataCandidate(contentId, ValueSource.HTML),
        )
        if (metadata.title == null && metadata.authorDisplay == null && metadata.coverImageUrl == null) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.METADATA_UNAVAILABLE)
        }
        return MetadataParseResult.Success(
            WorkMetadataResult(
                originalUrl = html.originalUrl,
                finalUrl = html.finalUrl,
                resolvedPlatform = Platform.NAVER_SERIES,
                metadata = metadata,
            ),
        )
    }

    private fun authorCandidate(detail: Element?): MetadataCandidate? {
        val group = detail
            ?.select(".content_text .are_information dl.area_dlist")
            ?.filter { entry ->
                entry
                    .children()
                    .filter { it.normalName() == "dt" }
                    .singleOrNull()
                    ?.text() == "작가"
            }?.singleOrNull() ?: return null
        val fields = group.children()
        val authors = fields
            .drop(fields.indexOfFirst { it.normalName() == "dt" } + 1)
            .filter { it.normalName() == "dd" }
            .map { it.text().trim() }
        if (authors.isEmpty() || authors.any { textCandidate(it) == null }) return null
        return textCandidate(authors.joinToString(", "))
    }

    private fun seriesContentId(url: String): String? {
        val uri = WebUrl.parseOrNull(url) ?: return null
        if (MetadataUrlPolicy.validate(url) != null || platformFromHost(uri.host) != Platform.NAVER_SERIES ||
            uri.rawPath != "/comic/detail.series"
        ) {
            return null
        }
        return uri.singleQueryParameter("productNo")?.takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }
    }

    private fun metaValues(
        document: Document,
        property: String,
    ): List<String> =
        document
            .head()
            .select("meta[property=$property]")
            .map { it.attr("content").trim() }
            .distinct()

    private fun textCandidate(value: String?): MetadataCandidate? =
        value
            ?.takeIf { text ->
                text.isNotBlank() && text !in setOf("시리즈", "네이버 시리즈") && '\uFFFD' !in text &&
                    text.none { it.isISOControl() && !it.isWhitespace() }
            }?.let { MetadataCandidate(it, ValueSource.HTML) }

    private fun coverCandidate(value: String?): MetadataCandidate? {
        val uri = value?.let(WebUrl::parseOrNull) ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.port !in listOf(-1, 443) || '\uFFFD' in value) return null
        return MetadataCandidate(value, ValueSource.HTML)
    }
}
