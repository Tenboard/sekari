package io.github.sekari.data.metadata

import java.net.URI

private val detailPath = Regex("/content/([0-9]+)/?")
private val ogHomePath = Regex("/home/[^/]+/([0-9]+)/?")

fun kakaoPageAppUrl(originalUrl: String): String? {
    val contentId = (kakaoDetailContentId(originalUrl) ?: kakaoSharedContentId(originalUrl))
        ?.takeIf { (it.toLongOrNull() ?: 0L) > 0L } ?: return null
    return "kakaopage://open/content?series_id=$contentId"
}

internal fun kakaoDetailContentId(url: String): String? {
    val uri = kakaoUri(url, "page.kakao.com") ?: return null
    return detailPath.matchEntire(uri.rawPath)?.groupValues?.get(1)
}

internal fun kakaoOgContentId(url: String): String? {
    val uri = kakaoUri(url, "page.kakao.com") ?: return null
    return (detailPath.matchEntire(uri.rawPath) ?: ogHomePath.matchEntire(uri.rawPath))?.groupValues?.get(1)
}

internal fun kakaoSharedContentId(url: String): String? {
    val uri = kakaoUri(url, "link-page.kakao.com") ?: return null
    if (uri.rawPath != "/open/content") return null
    return uri.singleQueryParameter("series_id")?.takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }
}

internal fun kakaoBridgeTarget(url: String): String? {
    val uri = kakaoUri(url, "page.kakao.com") ?: return null
    if (uri.rawPath != "/bridge/applink") return null
    return uri.singleQueryParameter("prurl")?.takeIf { kakaoDetailContentId(it) != null }
}

private fun kakaoUri(
    url: String,
    host: String,
): URI? {
    val uri = MetadataUrlPolicy.parseAllowedUri(url) ?: return null
    return uri.takeIf { it.scheme.equals("https", ignoreCase = true) && it.host.equals(host, ignoreCase = true) }
}
