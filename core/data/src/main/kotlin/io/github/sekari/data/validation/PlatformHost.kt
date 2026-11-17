package io.github.sekari.data.validation

import io.github.sekari.data.model.Platform
import java.util.Locale

internal fun platformFromHost(host: String): Platform =
    when (host.lowercase(Locale.ROOT)) {
        "link.ridi.com", "ridibooks.com", "www.ridibooks.com" -> Platform.RIDI
        "series.naver.com", "m.series.naver.com" -> Platform.NAVER_SERIES
        "link-page.kakao.com", "page.kakao.com" -> Platform.KAKAO_PAGE
        else -> Platform.UNKNOWN
    }
