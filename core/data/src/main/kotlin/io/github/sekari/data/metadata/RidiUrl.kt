package io.github.sekari.data.metadata

import java.net.URI
import java.util.Locale

private val ridiDetailPath = Regex("/books/([0-9]+)")
private val ridiSharePath = Regex("/[A-Za-z0-9_-]+/?")

fun ridiAppUrl(originalUrl: String): String? {
    val uri = MetadataUrlPolicy.parseAllowedUri(originalUrl) ?: return null
    if (uri.host.equals("link.ridi.com", ignoreCase = true)) {
        if (!uri.scheme.equals("https", ignoreCase = true) || !ridiSharePath.matches(uri.rawPath)) return null
        val originalPrefix = "${uri.scheme}://${uri.rawAuthority}"
        // Android matches intent schemes and hosts case-sensitively.
        return "https://${uri.rawAuthority.lowercase(Locale.ROOT)}${originalUrl.removePrefix(originalPrefix)}"
    }
    val contentId = uri.ridiContentId()?.takeIf { (it.toLongOrNull() ?: 0L) > 0L } ?: return null
    return "ridi://ContentsHome/$contentId/share"
}

internal fun ridiContentId(url: String): String? = MetadataUrlPolicy.parseAllowedUri(url)?.ridiContentId()

internal fun isRidiDetailHost(host: String): Boolean =
    host.equals("ridibooks.com", ignoreCase = true) || host.equals("www.ridibooks.com", ignoreCase = true)

private fun URI.ridiContentId(): String? = if (isRidiDetailHost(host)) ridiDetailPath.matchEntire(rawPath)?.groupValues?.get(1) else null
