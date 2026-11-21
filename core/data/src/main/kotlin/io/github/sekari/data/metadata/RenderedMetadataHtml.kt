package io.github.sekari.data.metadata

// WebView가 이미 디코딩한 DOM 일부이며 HTTP 응답 바이트와 구분합니다.
data class RenderedMetadataHtml(
    val target: KakaoPageTarget,
    val finalUrl: String,
    val headHtml: String,
)

sealed interface MetadataParseResult {
    data class Success(
        val result: WorkMetadataResult,
    ) : MetadataParseResult

    data class Failure(
        val reason: MetadataParseFailureReason,
    ) : MetadataParseResult
}

enum class MetadataParseFailureReason {
    INVALID_PAGE,
    METADATA_UNAVAILABLE,
    CONTENT_TOO_LARGE,
    BLOCKED_PAGE,
}
