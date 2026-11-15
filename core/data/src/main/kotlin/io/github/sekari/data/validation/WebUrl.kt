package io.github.sekari.data.validation

import java.net.URI
import java.net.URISyntaxException

const val MAX_SHARE_LENGTH = 16_000

object WebUrl {
    fun isValid(value: String): Boolean {
        if (value.isEmpty() || value.length > MAX_SHARE_LENGTH || value.any { it.isWhitespace() || it.isISOControl() }) {
            return false
        }
        return try {
            val uri = URI(value)
            (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
                !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
                (uri.port == -1 || uri.port in 1..65535)
        } catch (_: URISyntaxException) {
            false
        }
    }
}
