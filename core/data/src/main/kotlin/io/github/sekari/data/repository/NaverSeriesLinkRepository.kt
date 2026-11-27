package io.github.sekari.data.repository

import io.github.sekari.data.metadata.HtmlDocumentParser
import io.github.sekari.data.metadata.HtmlDocumentResult
import io.github.sekari.data.metadata.HtmlFetchResult
import io.github.sekari.data.metadata.HtmlFetcher
import io.github.sekari.data.metadata.MetadataUrlPolicy
import io.github.sekari.data.metadata.classifyMetadataPageTitle
import io.github.sekari.data.metadata.singleQueryParameter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

private const val NAVER_SHORT_HOST = "naver.me"
private const val SERIES_DESKTOP_HOST = "series.naver.com"
private const val SERIES_MOBILE_HOST = "m.series.naver.com"
private val seriesDetailPaths = setOf("/comic/detail.series", "/novel/detail.series")
private val positiveId = Regex("[1-9][0-9]{0,18}")
private val appLauncher = Regex("BookStoreAppLauncher\\.launchEndDetail\\(([1-9][0-9]{0,18}),(?:true|false)\\)")

class NaverSeriesLinkRepository @Inject constructor(
    private val fetcher: HtmlFetcher,
) {
    private val documentParser = HtmlDocumentParser()

    suspend fun appContentId(originalUrl: String): String? =
        withTimeoutOrNull(5_000.milliseconds) {
            val original = MetadataUrlPolicy.parseAllowedUri(originalUrl) ?: return@withTimeoutOrNull null
            val product = original.productIdentity()
            val titleId = original.seriesId("originalProductId")
            if (!original.host.equals(NAVER_SHORT_HOST, ignoreCase = true) && product == null && titleId == null) {
                return@withTimeoutOrNull null
            }
            val url = originalUrl.toHttpUrlOrNull()?.secureSeriesUrl() ?: return@withTimeoutOrNull null
            val fetched = fetcher.fetch(url.toString(), ::allowsLookup) as? HtmlFetchResult.Success ?: return@withTimeoutOrNull null
            val finalUrl = fetched.finalUrl.toHttpUrlOrNull() ?: return@withTimeoutOrNull null
            val mobilePage = if (finalUrl.host == SERIES_DESKTOP_HOST) {
                fetcher.fetch(finalUrl.secureSeriesUrl().toString(), ::allowsLookup) as? HtmlFetchResult.Success
                    ?: return@withTimeoutOrNull null
            } else {
                fetched
            }
            val mobile = MetadataUrlPolicy.parseAllowedUri(mobilePage.finalUrl)?.takeIf { it.host == SERIES_MOBILE_HOST }
                ?: return@withTimeoutOrNull null
            val identity = mobile.productIdentity() ?: return@withTimeoutOrNull null
            if (product != null && product != identity) return@withTimeoutOrNull null

            parseAppContentId(mobilePage, identity)?.takeIf { titleId == null || titleId == it }
        }

    private suspend fun parseAppContentId(
        mobilePage: HtmlFetchResult.Success,
        identity: SeriesProductIdentity,
    ): String? =
        withContext(Dispatchers.Default) {
            val document = (documentParser.parse(mobilePage) as? HtmlDocumentResult.Success)?.document ?: return@withContext null
            val ogTitles = document.head().select("meta[property=og:title]").map { it.attr("content") }
            if ((listOf(document.title()) + ogTitles).any { classifyMetadataPageTitle(it) != null }) return@withContext null

            val identities = document.head().select("link[rel=canonical]").map { it.attr("href") } +
                document.head().select("meta[property=og:url]").map { it.attr("content") }
            if (identities.isEmpty() || identities.any { MetadataUrlPolicy.parseAllowedUri(it.trim())?.productIdentity() != identity }) {
                return@withContext null
            }
            // The link banner uses the app's title ID. productNo identifies the web storefront entry.
            document
                .select("div.lego_banner_main a.area_link_inner")
                .flatMap { it.classNames() }
                .mapNotNull { appLauncher.matchEntire(it)?.groupValues?.get(1) }
                .distinct()
                .singleOrNull()
                ?.takeIf { it.toLongOrNull() != null }
        }
}

private fun allowsLookup(url: HttpUrl): Boolean =
    url.isHttps && url.port == 443 &&
        (url.host == NAVER_SHORT_HOST || (url.host.isSeriesHost() && canonicalSeriesPath(url.encodedPath) != null))

private fun HttpUrl.secureSeriesUrl(): HttpUrl =
    newBuilder()
        .scheme("https")
        .port(443)
        .host(if (host == SERIES_DESKTOP_HOST) SERIES_MOBILE_HOST else host)
        .build()

private data class SeriesProductIdentity(
    val path: String,
    val productNo: String,
)

private fun URI.productIdentity(): SeriesProductIdentity? {
    val path = canonicalSeriesPath(rawPath) ?: return null
    return seriesId("productNo")?.let { SeriesProductIdentity(path, it) }
}

private fun URI.seriesId(parameter: String): String? {
    if (!host.isSeriesHost() || canonicalSeriesPath(rawPath) == null) return null
    return singleQueryParameter(parameter)?.takeIf { it.matches(positiveId) && it.toLongOrNull() != null }
}

private fun canonicalSeriesPath(path: String): String? {
    // NAVER's short URLs still redirect through its older .nhn detail endpoints.
    val canonical = if (path.endsWith(".nhn")) "${path.removeSuffix(".nhn")}.series" else path
    return canonical.takeIf { it in seriesDetailPaths }
}

private fun String.isSeriesHost(): Boolean =
    equals(SERIES_DESKTOP_HOST, ignoreCase = true) ||
        equals(SERIES_MOBILE_HOST, ignoreCase = true)
