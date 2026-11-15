package io.github.sekari.data.model

enum class Platform(
    val label: String,
) {
    RIDI("리디"),
    NAVER_SERIES("네이버 시리즈"),
    KAKAO_PAGE("카카오페이지"),
    UNKNOWN("미확인"),
}

enum class ValueSource { SHARED_TEXT, URL, USER }

data class ParsedShare(
    val rawText: String,
    val url: String?,
    val titleCandidate: String?,
    val platform: Platform,
    val platformSource: ValueSource?,
    val externalId: String?,
    val contributors: String?,
)
