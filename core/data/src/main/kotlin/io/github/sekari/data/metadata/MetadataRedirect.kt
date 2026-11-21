package io.github.sekari.data.metadata

import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import okhttp3.HttpUrl
import java.net.URI
import java.net.URISyntaxException

internal fun resolveRedirectLocation(
    currentUrl: HttpUrl,
    location: String?,
): String? {
    if (location.isNullOrEmpty() || location.length > MAX_SHARE_LENGTH || location.startsWith("///") ||
        location.any { it.isWhitespace() || it.isISOControl() || it == '\\' }
    ) {
        return null
    }
    val reference = try {
        URI(location)
    } catch (_: URISyntaxException) {
        return null
    }
    // Preserve authority text so validation can reject userinfo and encoded hosts before normalization.
    return when {
        reference.isAbsolute -> location
        location.startsWith("//") -> "${currentUrl.scheme}:$location"
        else -> currentUrl.resolve(location)?.toString()
    }
}
