package io.github.sekari.data.model

import io.github.sekari.data.metadata.WorkMetadata

enum class Platform(
    val label: String,
) {
    RIDI("리디"),
    NAVER_SERIES("네이버 시리즈"),
    KAKAO_PAGE("카카오페이지"),
    UNKNOWN("미확인"),
}

enum class ValueSource { SHARED_TEXT, URL, USER, HTML }

enum class ShareInputError { INPUT_TOO_LONG, MISSING_URL, MULTIPLE_URLS, INVALID_URL }

data class ParsedShare(
    val rawText: String,
    val originalUrl: String? = null,
    val urlPlatform: Platform = Platform.UNKNOWN,
    val sharedPlatformHint: Platform = Platform.UNKNOWN,
    val candidates: WorkMetadata = WorkMetadata(),
    // This permits attempting a lookup; it does not confirm a work detail page.
    val canFetchMetadata: Boolean = false,
    val error: ShareInputError? = null,
)
