package io.github.sekari.settings

import io.github.sekari.data.model.Platform
import kotlinx.coroutines.flow.Flow

data class PlatformPrioritySettings(
    val enabled: Boolean = false,
    val platforms: List<Platform> = DEFAULT_ORDER,
) {
    init {
        require(platforms.size == DEFAULT_ORDER.size && platforms.toSet() == DEFAULT_ORDER.toSet()) {
            "Platform priority must contain each supported platform exactly once."
        }
    }

    companion object {
        val DEFAULT_ORDER: List<Platform> = listOf(Platform.RIDI, Platform.NAVER_SERIES, Platform.KAKAO_PAGE)
    }
}

interface PlatformPrioritySettingsRepository {
    val settings: Flow<PlatformPrioritySettings>

    suspend fun save(settings: PlatformPrioritySettings)
}
