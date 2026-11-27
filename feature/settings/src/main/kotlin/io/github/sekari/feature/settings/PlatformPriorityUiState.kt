package io.github.sekari.feature.settings

import io.github.sekari.settings.PlatformPrioritySettings

internal data class PlatformPriorityUiState(
    val settings: PlatformPrioritySettings = PlatformPrioritySettings(),
    val isLoading: Boolean = true,
    val loadError: String? = null,
)
