package io.github.sekari.feature.settings.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.metadata
import androidx.navigation3.ui.NavDisplay
import io.github.sekari.feature.settings.AppUpdateRoute
import io.github.sekari.feature.settings.PlatformPriorityRoute
import io.github.sekari.feature.settings.SettingsRoute
import io.github.sekari.feature.settings.WorkDeletionHistoryRoute

private val settingsTransitions = metadata {
    put(NavDisplay.TransitionKey) {
        slideInHorizontally(animationSpec = tween()) { it } togetherWith ExitTransition.KeepUntilTransitionsFinished
    }
    put(NavDisplay.PopTransitionKey) { settingsPopTransition() }
    put(NavDisplay.PredictivePopTransitionKey) { settingsPopTransition() }
}

private fun settingsPopTransition() = EnterTransition.None togetherWith slideOutHorizontally(animationSpec = tween()) { it }

fun EntryProviderScope<NavKey>.settingsEntries(
    activityOwner: ViewModelStoreOwner,
    installedVersionName: String,
    onMessage: (String) -> Unit,
    onNavigate: (from: SettingsDestination, to: SettingsDestination) -> Unit,
    contentWrapper: @Composable (SettingsDestination, @Composable (PaddingValues) -> Unit) -> Unit,
) {
    entry<SettingsDestination.Home>(metadata = settingsTransitions) { destination ->
        contentWrapper(destination) { padding ->
            SettingsRoute(
                padding = padding,
                onMessage = onMessage,
                activityOwner = activityOwner,
                onOpenPlatformPriority = { onNavigate(destination, SettingsDestination.PlatformPriority) },
                onOpenWorkDeletionHistory = { onNavigate(destination, SettingsDestination.WorkDeletionHistory) },
                installedVersionName = installedVersionName,
                onOpenAppUpdate = { onNavigate(destination, SettingsDestination.AppUpdate) },
            )
        }
    }
    entry<SettingsDestination.AppUpdate>(metadata = settingsTransitions) { destination ->
        contentWrapper(destination) { padding ->
            AppUpdateRoute(
                padding = padding,
                installedVersionName = installedVersionName,
                activityOwner = activityOwner,
                onMessage = onMessage,
            )
        }
    }
    entry<SettingsDestination.WorkDeletionHistory>(metadata = settingsTransitions) { destination ->
        contentWrapper(destination) { padding ->
            WorkDeletionHistoryRoute(
                padding = padding,
                activityOwner = activityOwner,
                onMessage = onMessage,
            )
        }
    }
    entry<SettingsDestination.PlatformPriority>(metadata = settingsTransitions) { destination ->
        contentWrapper(destination) { padding ->
            PlatformPriorityRoute(
                padding = padding,
                activityOwner = activityOwner,
                onMessage = onMessage,
            )
        }
    }
}
