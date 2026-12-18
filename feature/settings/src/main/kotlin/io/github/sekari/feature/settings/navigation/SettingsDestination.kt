package io.github.sekari.feature.settings.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

sealed interface SettingsDestination : NavKey {
    val title: String
    val navigateUpLabel: String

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

    @Serializable
    data object WorkDeletionHistory : SettingsDestination {
        override val title: String get() = "서재에서 작품을 삭제할 때"
        override val navigateUpLabel: String get() = "설정으로 돌아가기"
    }

    @Serializable
    data object AppUpdate : SettingsDestination {
        override val title: String get() = "앱 업데이트"
        override val navigateUpLabel: String get() = "설정으로 돌아가기"
    }
}

fun MutableList<NavKey>.navigateSettings(
    from: SettingsDestination,
    to: SettingsDestination,
) {
    if (lastOrNull() == from && from != to) add(to)
}
