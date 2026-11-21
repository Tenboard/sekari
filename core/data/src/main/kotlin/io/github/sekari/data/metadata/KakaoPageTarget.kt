package io.github.sekari.data.metadata

data class KakaoPageTarget(
    val originalUrl: String,
    val pageUrl: String,
    val contentId: String,
) {
    fun acceptsPage(url: String): Boolean =
        contentId.isNotEmpty() &&
            (kakaoDetailContentId(originalUrl) ?: kakaoSharedContentId(originalUrl)) == contentId &&
            kakaoDetailContentId(pageUrl) == contentId && kakaoDetailContentId(url) == contentId
}

sealed interface KakaoPageResolveResult {
    data class Success(
        val target: KakaoPageTarget,
    ) : KakaoPageResolveResult

    data class Failure(
        val reason: KakaoPageResolveFailureReason,
        val fetchFailure: HtmlFetchResult.Failure? = null,
    ) : KakaoPageResolveResult
}

enum class KakaoPageResolveFailureReason {
    UNSUPPORTED_LINK,
    FETCH_FAILED,
    BLOCKED_PAGE,
    UNVERIFIED_TARGET,
}
