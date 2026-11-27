package io.github.sekari.domain.model

import io.github.sekari.settings.PlatformPrioritySettings

data class PlatformLinkOption(
    val id: Long,
    val platform: String,
    val url: String,
)

fun HoldingRow.platformLinkOptions(priority: PlatformPrioritySettings): List<PlatformLinkOption> {
    val links = sources
        .mapNotNull { (platform, holding) ->
            holding.originalUrl?.takeIf(String::isNotBlank)?.let { url -> PlatformLinkOption(holding.linkId, platform, url) }
        }.distinctBy { it.platform to it.url }
    if (!priority.enabled) return links
    val preferredPlatform = priority.platforms.firstOrNull { platform -> links.any { it.platform == platform.name } } ?: return links
    return links.filter { it.platform == preferredPlatform.name }
}
