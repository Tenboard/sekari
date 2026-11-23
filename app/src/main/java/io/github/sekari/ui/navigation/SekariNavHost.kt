package io.github.sekari.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.metadata
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.sekari.feature.library.LibraryRoute
import io.github.sekari.feature.library.detail.DetailRoute
import io.github.sekari.feature.library.registration.RegistrationRoute
import io.github.sekari.feature.settings.SettingsRoute
import io.github.sekari.ui.LibraryShell
import io.github.sekari.ui.screen.HistoryScreen
import io.github.sekari.ui.screen.MoreScreen

private val detailTransitions = metadata {
    put(NavDisplay.TransitionKey) {
        slideInHorizontally(animationSpec = tween()) { it } togetherWith ExitTransition.KeepUntilTransitionsFinished
    }
    put(NavDisplay.PopTransitionKey) { detailPopTransition() }
    put(NavDisplay.PredictivePopTransitionKey) { detailPopTransition() }
}

private fun detailPopTransition() = EnterTransition.None togetherWith slideOutHorizontally(animationSpec = tween()) { it }

@Composable
internal fun SekariNavHost(
    snackbar: SnackbarHostState,
    onMessage: (String) -> Unit,
) {
    val activityOwner = checkNotNull(LocalViewModelStoreOwner.current)
    val backStack = rememberNavBackStack(SekariDestination.Library)
    val onBack: () -> Unit = { backStack.goBack() }
    val onAdd: () -> Unit = { backStack.openRegistration() }

    NavDisplay(
        backStack = backStack,
        onBack = onBack,
        transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
        popTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
        predictivePopTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
        entryDecorators =
            listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
        entryProvider = { key ->
            NavEntry(
                key = key,
                metadata = if (key is SekariDestination.Detail) detailTransitions else emptyMap(),
            ) { entryKey ->
                val destination = entryKey as SekariDestination
                val closeEntry: () -> Unit = { if (backStack.lastOrNull() == destination) onBack() }
                // Switch the title, navigation bar, and body as one entry.
                LibraryShell(
                    destination = destination,
                    onSelectTab = { tab -> if (backStack.lastOrNull() == destination) backStack.selectTab(tab) },
                    onBack = closeEntry,
                    snackbar = snackbar,
                ) { padding ->
                    when (destination) {
                        SekariDestination.Library -> {
                            LibraryRoute(
                                padding = padding,
                                onAdd = onAdd,
                                onOpenWork = backStack::openWork,
                            )
                        }

                        is SekariDestination.Detail -> {
                            DetailRoute(
                                workId = destination.workId,
                                onClose = closeEntry,
                            )
                        }

                        SekariDestination.History -> {
                            HistoryScreen(
                                history = emptyList(),
                                loading = false,
                                error = null,
                                padding = padding,
                            ) {}
                        }

                        SekariDestination.More -> {
                            MoreScreen(padding = padding) { backStack.openSettings() }
                        }

                        SekariDestination.Settings -> {
                            SettingsRoute(
                                padding = padding,
                                onMessage = onMessage,
                                activityOwner = activityOwner,
                            )
                        }

                        is SekariDestination.Registration -> {
                            RegistrationRoute(
                                snackbar = snackbar,
                                onMessage = onMessage,
                                onClose = closeEntry,
                            )
                        }
                    }
                }
            }
        },
    )
}
