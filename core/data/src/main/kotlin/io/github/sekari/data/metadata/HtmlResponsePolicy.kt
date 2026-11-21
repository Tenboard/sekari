package io.github.sekari.data.metadata

internal fun httpFailureReason(statusCode: Int): HtmlFetchFailureReason? =
    when (statusCode) {
        204, 205 -> HtmlFetchFailureReason.EMPTY_RESPONSE
        206 -> HtmlFetchFailureReason.HTTP_ERROR
        in 200..299 -> null
        401 -> HtmlFetchFailureReason.AUTHENTICATION_REQUIRED
        403 -> HtmlFetchFailureReason.ACCESS_DENIED
        429 -> HtmlFetchFailureReason.RATE_LIMITED
        in 500..599 -> HtmlFetchFailureReason.SERVER_ERROR
        else -> HtmlFetchFailureReason.HTTP_ERROR
    }

internal fun hasSupportedContentEncoding(encodings: List<String>): Boolean {
    if (encodings.isEmpty()) return true
    val encoding = encodings.singleOrNull() ?: return false
    return encoding.equals("gzip", ignoreCase = true) || encoding.equals("identity", ignoreCase = true)
}
