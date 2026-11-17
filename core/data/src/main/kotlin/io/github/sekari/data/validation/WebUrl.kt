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
                // http 또는 https 주소만 허용합니다(대소문자 구분 없음).
                (it.scheme.equals("https", ignoreCase = true) || it.scheme.equals("http", ignoreCase = true)) &&
                    // 호스트(도메인 또는 IP 주소)가 있어야 합니다.
                    !it.host.isNullOrBlank() &&
                    // 사용자명·비밀번호 같은 사용자 정보(user:password@)가 포함된 주소는 허용하지 않습니다.
                    it.rawUserInfo == null &&
                    // 포트를 생략했거나(-1), 포트 번호가 1~65535 범위여야 합니다.
                    (it.port == -1 || it.port in 1..65535)
            }
        } catch (_: URISyntaxException) {
            null
        }
    }
}
