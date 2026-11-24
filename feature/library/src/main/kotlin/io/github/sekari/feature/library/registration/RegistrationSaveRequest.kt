package io.github.sekari.feature.library.registration

import io.github.sekari.data.EditionUnit
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform

internal fun RegistrationUiState.toNewWorkRequest(metadataCache: Map<String, WorkMetadataResult> = emptyMap()): NewWorkRequest {
    check(!inputLocked) { "등록 입력을 변경할 수 없는 상태입니다." }
    require(validation.isValid) { "등록할 정보를 확인해 주세요." }
    return NewWorkRequest(
        title = title,
        kind = kind.name,
        authorDisplay = author.takeIf(String::isNotBlank),
        items = items.filter(RegistrationItem::hasInput).map { it.toNewWorkItem(metadataCache) },
        resolvedShortLinkPlatforms = resolvedShortLinkPlatforms,
    )
}

private fun RegistrationItem.toNewWorkItem(metadataCache: Map<String, WorkMetadataResult>): NewWorkItem {
    val originalUrl = parseRegistrationLink(rawLink).url
    val applied = metadataResult?.takeIf { it.originalUrl == originalUrl }
    val cached = originalUrl?.let(metadataCache::get)?.takeIf { it.originalUrl == originalUrl }
    require(listOfNotNull(applied, cached).none { it.resolvedPlatform != Platform.UNKNOWN && it.resolvedPlatform != platform }) {
        "선택한 플랫폼과 링크에서 확인된 플랫폼이 달라요. 플랫폼이나 링크를 수정해 주세요."
    }
    return NewWorkItem(
        platform = platform,
        unit = when (unit) {
            RegistrationUnit.VOLUME -> EditionUnit.VOLUME
            RegistrationUnit.EPISODE -> EditionUnit.EPISODE
            null -> null
        },
        rawInput = rawLink,
        metadata = applied?.takeIf { it.resolvedPlatform == platform },
        ranges = ranges.mapNotNull(RegistrationRange::toNumberRange),
        urlSource = urlSource,
    )
}
