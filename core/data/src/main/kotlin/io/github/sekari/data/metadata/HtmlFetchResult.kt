package io.github.sekari.data.metadata

sealed interface HtmlFetchResult {
    val originalUrl: String

    class Success(
        override val originalUrl: String,
        val finalUrl: String,
        // Decompressed, undecoded bytes owned by this result; consumers must not mutate them.
        val body: ByteArray,
        // Declared by the HTTP Content-Type header, or null when absent; not a detected encoding.
        val charsetName: String? = null,
    ) : HtmlFetchResult

    data class Failure(
        override val originalUrl: String,
        val reason: HtmlFetchFailureReason,
        val httpStatusCode: Int? = null,
    ) : HtmlFetchResult
}

enum class HtmlFetchFailureReason {
    INVALID_URL,
    UNSUPPORTED_URL,
    REDIRECT_FAILED,
    TOO_MANY_REDIRECTS,
    NETWORK_ERROR,
    TIMEOUT,
    AUTHENTICATION_REQUIRED,
    ACCESS_DENIED,
    RATE_LIMITED,
    SERVER_ERROR,
    HTTP_ERROR,
    RESPONSE_TOO_LARGE,
    NON_HTML_RESPONSE,
    UNSUPPORTED_CONTENT_ENCODING,
    EMPTY_RESPONSE,
}
