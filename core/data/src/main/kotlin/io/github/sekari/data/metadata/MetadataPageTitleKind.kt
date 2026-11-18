package io.github.sekari.data.metadata

import java.util.Locale

internal enum class MetadataPageTitleKind { BLOCKED, ERROR }

internal fun classifyMetadataPageTitle(title: String): MetadataPageTitleKind? {
    val parts = title
        .trim()
        .lowercase(Locale.ROOT)
        .split('|', '·')
        .map(String::trim)
    return when {
        parts.any { it in blockedPageTitles } -> MetadataPageTitleKind.BLOCKED
        parts.any { it in errorPageTitles } -> MetadataPageTitleKind.ERROR
        else -> null
    }
}

private val blockedPageTitles = setOf(
    "로그인",
    "카카오계정 로그인",
    "접근 제한",
    "접근 차단",
    "login",
    "log in",
    "sign in",
    "captcha",
    "captcha verification",
    "access denied",
)
private val errorPageTitles = setOf(
    "오류",
    "에러",
    "페이지를 찾을 수 없습니다",
    "요청하신 페이지를 찾을 수 없습니다",
    "error",
    "not found",
    "404 not found",
    "500 internal server error",
)
