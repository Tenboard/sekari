package io.github.sekari.feature.settings.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

sealed interface SettingsDestination : NavKey {
    val title: String
    val navigateUpLabel: String
    val showBottomNavigation: Boolean get() = false

    @Serializable
    data object Home : SettingsDestination {
        override val title: String get() = "설정"
        override val navigateUpLabel: String get() = "더보기로 돌아가기"
    }

    @Serializable
    data object PlatformPriority : SettingsDestination {
        override val title: String get() = "플랫폼 바로가기"
        override val navigateUpLabel: String get() = "설정으로 돌아가기"
    }
}

fun MutableList<NavKey>.navigateSettings(
    from: SettingsDestination,
    to: SettingsDestination,
) {
    if (lastOrNull() == from && from != to) add(to)
}
