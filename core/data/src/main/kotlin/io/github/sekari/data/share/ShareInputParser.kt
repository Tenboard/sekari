package io.github.sekari.data.share

import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.model.ParsedShare
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ShareInputError
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.data.validation.WebUrl
import java.net.URI
import java.util.Locale

private val urlPattern = Regex("https?://[^\\s\\p{Z}<>\"\\p{Cntrl}]*", RegexOption.IGNORE_CASE)
private val seriesSource = Regex("출처\\s*:\\s*시리즈")
private const val KAKAO_PAGE_HEADER = "[카카오페이지]"

fun parseShareInput(rawText: String): ParsedShare {
    if (rawText.length > MAX_SHARE_LENGTH) return ParsedShare(rawText, error = ShareInputError.INPUT_TOO_LONG)
    if (rawText.any { it.isISOControl() && it !in "\r\n\t" }) {
        return ParsedShare(rawText, error = ShareInputError.INVALID_URL)
    }
    if (rawText.isBlank()) return ParsedShare(rawText)

    val urls = urlPattern
        .findAll(rawText)
        .map { it.value }
        .distinct()
        .take(2)
        .toList()
    if (urls.isEmpty()) return ParsedShare(rawText, error = ShareInputError.MISSING_URL)
    if (urls.size > 1) return ParsedShare(rawText, error = ShareInputError.MULTIPLE_URLS)
    val originalUrl = urls.single()
    if (!WebUrl.isValid(originalUrl)) return ParsedShare(rawText, error = ShareInputError.INVALID_URL)

    val host = URI(originalUrl).host.lowercase(Locale.ROOT)
    val urlPlatform = platformFromHost(host)
    val textWithoutUrl = urlPattern.replace(rawText, "")
    val sharedCandidates = parseSharedTextCandidates(textWithoutUrl, urlPlatform)

    return ParsedShare(
        rawText = rawText,
        originalUrl = originalUrl,
        urlPlatform = urlPlatform,
        sharedPlatformHint = platformHintFromText(textWithoutUrl),
        candidates = sharedCandidates,
        canFetchMetadata = urlPlatform != Platform.UNKNOWN || host == "naver.me",
    )
}

private fun platformFromHost(host: String): Platform =
    when (host) {
        "link.ridi.com", "ridibooks.com", "www.ridibooks.com" -> Platform.RIDI
        "series.naver.com", "m.series.naver.com" -> Platform.NAVER_SERIES
        "link-page.kakao.com", "page.kakao.com" -> Platform.KAKAO_PAGE
        else -> Platform.UNKNOWN
    }

private fun platformHintFromText(textWithoutUrl: String): Platform {
    val platformHints = buildSet {
        if (textWithoutUrl.lineSequence().map(String::trim).any(seriesSource::matches)) add(Platform.NAVER_SERIES)
        if (textWithoutUrl.contains(KAKAO_PAGE_HEADER)) add(Platform.KAKAO_PAGE)
    }
    return platformHints.singleOrNull() ?: Platform.UNKNOWN
}

private fun parseSharedTextCandidates(
    textWithoutUrl: String,
    urlPlatform: Platform,
): WorkMetadata {
    if (urlPlatform == Platform.KAKAO_PAGE && textWithoutUrl.contains(KAKAO_PAGE_HEADER)) {
        return parseKakaoSharedTextCandidates(textWithoutUrl)
    }

    val titleText = textWithoutUrl
        .lineSequence()
        .map(String::trim)
        .firstOrNull { it.isNotEmpty() && !seriesSource.matches(it) && !it.contains(KAKAO_PAGE_HEADER) }
    return WorkMetadata(title = sharedTextCandidate(titleText))
}

private fun parseKakaoSharedTextCandidates(textWithoutUrl: String): WorkMetadata {
    val titleAndAuthor = textWithoutUrl.substringAfter(KAKAO_PAGE_HEADER).trim().split('|', limit = 2)
    val titleText = titleAndAuthor.first()
    val authorText = titleAndAuthor.getOrNull(1)
    return WorkMetadata(
        title = sharedTextCandidate(titleText),
        authorDisplay = sharedTextCandidate(authorText),
    )
}

private fun sharedTextCandidate(value: String?): MetadataCandidate? {
    val text = value?.trim()
    if (text.isNullOrBlank()) return null
    return MetadataCandidate(value = text, source = ValueSource.SHARED_TEXT)
}
