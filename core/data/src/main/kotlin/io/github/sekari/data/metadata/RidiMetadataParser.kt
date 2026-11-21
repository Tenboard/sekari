package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.validation.WebUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import javax.inject.Inject

class RidiMetadataParser @Inject constructor() {
    private val documentParser = HtmlDocumentParser()

    suspend fun parse(html: HtmlFetchResult.Success): MetadataParseResult =
        withContext(Dispatchers.Default) {
            currentCoroutineContext().ensureActive()
            if (html.body.size > MAX_HTML_BYTES) {
                return@withContext MetadataParseResult.Failure(MetadataParseFailureReason.CONTENT_TOO_LARGE)
            }
            val contentId = ridiContentId(html.finalUrl)
                ?: return@withContext MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
            val original = WebUrl.parseOrNull(html.originalUrl)
                ?: return@withContext MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
            if (MetadataUrlPolicy.validate(html.originalUrl) != null ||
                (isDetailHost(original.host) && ridiContentId(html.originalUrl) != contentId)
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
        if (identityUrls.isEmpty() || identityUrls.any { ridiContentId(it) != contentId }) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.INVALID_PAGE)
        }

        val detail = document.select(".book-detail-direct-1cjq5o0").singleOrNull()
        val titles = ogTitles + detail?.select("h1.book-detail-direct-yauigs").orEmpty().map { it.text() }
        val metadata = WorkMetadata(
            title = textCandidate(
                titles
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                    .distinct()
                    .singleOrNull(),
            ),
            authorDisplay = authorCandidate(detail),
            coverImageUrl = coverCandidate(metaValues(document, "og:image").singleOrNull()),
            contentId = MetadataCandidate(contentId, ValueSource.HTML),
        )
        if (metadata.title == null && metadata.authorDisplay == null && metadata.coverImageUrl == null) {
            return MetadataParseResult.Failure(MetadataParseFailureReason.METADATA_UNAVAILABLE)
        }
        return MetadataParseResult.Success(
            WorkMetadataResult(
                originalUrl = html.originalUrl,
                finalUrl = html.finalUrl,
                resolvedPlatform = Platform.RIDI,
                metadata = metadata,
            ),
        )
    }

    private fun authorCandidate(detail: Element?): MetadataCandidate? {
        val group = detail
            ?.select(".book-detail-direct-bec1k7 .book-detail-direct-f84urf > ul.book-detail-direct-n71l5c")
            ?.singleOrNull() ?: return null
        val entries = group.children().filterNot { it.normalName() == "style" }
        if (entries.isEmpty() || entries.any { it.normalName() != "li" || !it.hasClass("book-detail-direct-1svggpe") }) return null
        val authors = entries.map { entry ->
            val display = entry.children().singleOrNull()?.takeIf { it.normalName() == "div" } ?: return null
            val links = display.select("a.book-detail-direct-1k6wwxk")
            if (links.isEmpty() || links.any { !authorPath.matches(it.attr("href")) || textCandidate(it.text().trim()) == null }) {
                return null
            }
            textCandidate(display.text().trim())?.value ?: return null
        }
        return textCandidate(authors.joinToString(", "))
    }

    private fun ridiContentId(url: String): String? {
        val uri = WebUrl.parseOrNull(url) ?: return null
        if (MetadataUrlPolicy.validate(url) != null || !isDetailHost(uri.host)) return null
        return detailPath.matchEntire(uri.rawPath)?.groupValues?.get(1)
    }

    private fun isDetailHost(host: String): Boolean =
        host.equals("ridibooks.com", ignoreCase = true) || host.equals("www.ridibooks.com", ignoreCase = true)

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
                text.isNotBlank() && text !in commonText && '\uFFFD' !in text &&
                    text.none { it.isISOControl() && !it.isWhitespace() }
            }?.let { MetadataCandidate(it, ValueSource.HTML) }

    private fun coverCandidate(value: String?): MetadataCandidate? {
        val uri = value?.let(WebUrl::parseOrNull) ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.port !in listOf(-1, 443) || '\uFFFD' in value) return null
        return MetadataCandidate(value, ValueSource.HTML)
    }

    private companion object {
        val detailPath = Regex("/books/([0-9]+)")
        val authorPath = Regex("/author/[0-9]+")
        val commonText = setOf("리디", "리디북스", "만화는 리디")
    }
}
