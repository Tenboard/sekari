package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.validation.WebUrl
import io.github.sekari.data.validation.platformFromHost
import java.net.URI
import java.net.URLDecoder

object MetadataUrlPolicy {
    fun validate(url: String): HtmlFetchFailureReason? {
        val uri = WebUrl.parseOrNull(url) ?: return HtmlFetchFailureReason.INVALID_URL
        return validate(uri)
    }

    internal fun parseAllowedUri(url: String): URI? = WebUrl.parseOrNull(url)?.takeIf { validate(it) == null }

    fun isNaverShortLinkHost(url: String): Boolean = parseAllowedUri(url)?.host.equals("naver.me", ignoreCase = true)

    internal fun validate(uri: URI): HtmlFetchFailureReason? {
        if (platformFromHost(uri.host) == Platform.UNKNOWN && !uri.host.equals("naver.me", ignoreCase = true)) {
            return HtmlFetchFailureReason.UNSUPPORTED_URL
        }

        val defaultPort = if (uri.scheme.equals("https", ignoreCase = true)) 443 else 80
        if (uri.port != -1 && uri.port != defaultPort) {
            return HtmlFetchFailureReason.UNSUPPORTED_URL
        }
        return null
    }
}

internal fun URI.singleQueryParameter(name: String): String? {
    val matches = rawQuery?.split('&')?.mapNotNull { parameter ->
        val key = URLDecoder.decode(parameter.substringBefore('='), "UTF-8")
        if (key == name) URLDecoder.decode(parameter.substringAfter('=', ""), "UTF-8") else null
    }
    return matches?.singleOrNull()
}
