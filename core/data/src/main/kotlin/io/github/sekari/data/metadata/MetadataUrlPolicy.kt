package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.validation.WebUrl
import io.github.sekari.data.validation.platformFromHost

object MetadataUrlPolicy {
    fun validate(url: String): HtmlFetchFailureReason? {
        val uri = WebUrl.parseOrNull(url) ?: return HtmlFetchFailureReason.INVALID_URL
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
