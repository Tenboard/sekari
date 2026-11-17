package io.github.sekari.data.metadata

import org.jsoup.nodes.Document

internal sealed interface HtmlDocumentResult {
    data class Success(
        val document: Document,
    ) : HtmlDocumentResult

    data class Failure(
        val reason: HtmlDocumentFailureReason,
    ) : HtmlDocumentResult
}

internal enum class HtmlDocumentFailureReason {
    UNSUPPORTED_CHARSET,
    PARSE_ERROR,
}
