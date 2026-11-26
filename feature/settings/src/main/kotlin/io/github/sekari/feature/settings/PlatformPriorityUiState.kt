package io.github.sekari.feature.settings

import io.github.sekari.data.model.Platform

internal data class PlatformPriorityUiState(
    val enabled: Boolean = false,
    val platforms: List<Platform> = listOf(Platform.RIDI, Platform.NAVER_SERIES, Platform.KAKAO_PAGE),
)
