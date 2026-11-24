package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.validation.platformFromHost
import java.net.URI

private val shareCodePath = Regex("/[A-Za-z0-9_-]+/?")

internal fun URI.hasShareCodePath(): Boolean = shareCodePath.matches(rawPath)

internal fun URI.isPlatformHome(): Boolean =
    (rawPath.isNullOrEmpty() || rawPath == "/") &&
        (isRidiDetailHost(host) || platformFromHost(host) == Platform.NAVER_SERIES || host.equals("page.kakao.com", ignoreCase = true))

internal fun URI.isWorkMetadataLink(): Boolean =
    if (platformFromHost(host) == Platform.KAKAO_PAGE) {
        kakaoDetailContentId(toString()) != null || kakaoSharedContentId(toString()) != null
    } else {
        isStaticWorkLink()
    }

internal fun URI.isStaticWorkLink(): Boolean =
    when {
        host.equals("link.ridi.com", ignoreCase = true) || host.equals("naver.me", ignoreCase = true) -> hasShareCodePath()
        else -> ridiContentId() != null || seriesContentId() != null
    }

internal fun URI.isSeriesWorkRedirect(): Boolean =
    platformFromHost(host) == Platform.NAVER_SERIES &&
        (rawPath == "/comic/detail.nhn" || rawPath == "/comic/detail.series") && numericParameter("originalProductId") != null

internal fun URI.seriesContentId(): String? =
    if (platformFromHost(host) == Platform.NAVER_SERIES && rawPath == "/comic/detail.series") numericParameter("productNo") else null

private fun URI.numericParameter(name: String): String? =
    singleQueryParameter(name)?.takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }
