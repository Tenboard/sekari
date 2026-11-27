package io.github.sekari.feature.library.detail

import io.github.sekari.settings.PlatformPrioritySettings
import io.github.sekari.settings.PlatformPrioritySettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow

internal class TestPlatformPrioritySettingsRepository(
    initial: PlatformPrioritySettings = PlatformPrioritySettings(),
) : PlatformPrioritySettingsRepository {
    override val settings = MutableStateFlow(initial)

    override suspend fun save(settings: PlatformPrioritySettings) {
        this.settings.value = settings
    }
}
