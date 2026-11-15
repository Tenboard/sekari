package io.github.sekari.domain.usecase

import io.github.sekari.data.model.ParsedShare
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.data.validation.WebUrl
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import javax.inject.Inject

class ParseShareUseCase @Inject constructor() {
    private val urlPattern = Regex("https?://[^\\s<>\"\\p{Cntrl}]+", RegexOption.IGNORE_CASE)
    private val seriesSource = Regex("^출처\\s*:\\s*시리즈$", RegexOption.MULTILINE)

    operator fun invoke(text: String): ParsedShare {
        require(text.length <= MAX_SHARE_LENGTH) { "공유 내용은 ${MAX_SHARE_LENGTH}자 이내로 입력해 주세요." }
        // shortcut: 여러 URL 중 첫 후보만 제안하며, 다중 링크 등록을 구현할 때 선택 UI를 추가합니다.
        val match = urlPattern.find(text)
        val url = match?.value?.takeIf(WebUrl::isValid)
        val uri = url?.let(::URI)
        val host = uri?.host?.lowercase(Locale.ROOT)
        val hasSeriesSource = seriesSource.containsMatchIn(text.replace("\r\n", "\n"))
        val platform =
            when (host) {
                "link.ridi.com", "ridibooks.com", "www.ridibooks.com" -> Platform.RIDI
                "series.naver.com", "m.series.naver.com" -> Platform.NAVER_SERIES
                "naver.me" -> if (hasSeriesSource) Platform.NAVER_SERIES else Platform.UNKNOWN
                "link-page.kakao.com", "page.kakao.com" -> Platform.KAKAO_PAGE
                else -> Platform.UNKNOWN
            }
        val platformSource =
            when {
                platform == Platform.UNKNOWN -> null
                host == "naver.me" -> ValueSource.SHARED_TEXT
                else -> ValueSource.URL
            }
        val body = if (match == null) text else text.removeRange(match.range)
        val kakaoDetails =
            if (platform == Platform.KAKAO_PAGE && body.contains("[카카오페이지]")) {
                body.substringAfter("[카카오페이지]").trim().split('|', limit = 2)
            } else {
                emptyList()
            }
        val title =
            if (kakaoDetails.isNotEmpty()) {
                kakaoDetails.first().trim().takeIf(String::isNotEmpty)
            } else {
                body.lineSequence().map(String::trim).firstOrNull {
                    it.isNotEmpty() && !seriesSource.matches(it) && !urlPattern.containsMatchIn(it)
                }
            }
        val externalId =
            if (platform == Platform.KAKAO_PAGE) {
                uri
                    ?.rawQuery
                    ?.split('&')
                    ?.mapNotNull { field ->
                        val pair = field.split('=', limit = 2)
                        if (pair.size == 2 && decode(pair[0]) == "series_id") {
                            decode(pair[1])?.takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }
                        } else {
                            null
                        }
                    }?.distinct()
                    ?.singleOrNull()
            } else {
                null
            }
        return ParsedShare(
            rawText = text,
            url = url,
            titleCandidate = title,
            platform = platform,
            platformSource = platformSource,
            externalId = externalId,
            contributors = kakaoDetails.getOrNull(1)?.trim()?.takeIf(String::isNotEmpty),
        )
    }

    private fun decode(value: String): String? =
        try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: IllegalArgumentException) {
            null
        }
}
