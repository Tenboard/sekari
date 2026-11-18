package io.github.sekari.data.metadata

import io.github.sekari.data.validation.WebUrl
import java.net.URI
import java.net.URLDecoder

private val detailPath = Regex("/content/([0-9]+)/?")
private val ogHomePath = Regex("/home/[^/]+/([0-9]+)/?")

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
    val uri = WebUrl.parseOrNull(url) ?: return null
    return uri.takeIf {
        it.scheme.equals("https", ignoreCase = true) && it.host.equals(host, ignoreCase = true) && MetadataUrlPolicy.validate(url) == null
    }
}

private fun URI.singleQueryParameter(name: String): String? {
    val matches = rawQuery?.split('&')?.mapNotNull { parameter ->
        val key = URLDecoder.decode(parameter.substringBefore('='), "UTF-8")
        if (key == name) URLDecoder.decode(parameter.substringAfter('=', ""), "UTF-8") else null
    }
    return matches?.singleOrNull()
}
