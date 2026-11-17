package io.github.sekari.data.validation

import java.net.URI
import java.net.URISyntaxException

const val MAX_SHARE_LENGTH = 16_000

object WebUrl {
    fun isValid(value: String): Boolean = parseOrNull(value) != null

    fun parseOrNull(value: String): URI? {
        if (value.isEmpty() || value.length > MAX_SHARE_LENGTH || value.any { it.isWhitespace() || it.isISOControl() }) {
            return null
        }
        return try {
            val uri = URI(value)
            uri.takeIf {
                (it.scheme.equals("https", ignoreCase = true) || it.scheme.equals("http", ignoreCase = true)) &&
                    !it.host.isNullOrBlank() && it.rawUserInfo == null &&
                    (it.port == -1 || it.port in 1..65535)
            }
        } catch (_: URISyntaxException) {
            null
        }
    }
}
