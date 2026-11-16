package io.github.sekari.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.sekari.feature.library.LibraryRoute
import io.github.sekari.feature.library.registration.RegistrationRoute
import io.github.sekari.feature.settings.SettingsRoute
import io.github.sekari.ui.HistoryScreen
import io.github.sekari.ui.LibraryShell
import io.github.sekari.ui.MoreScreen

@Composable
internal fun SekariNavHost(
    snackbar: SnackbarHostState,
    openUrl: (String) -> Unit,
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
            NavEntry(key) { entryKey ->
                val destination = entryKey as SekariDestination
                // Switch the title, navigation bar, and body as one entry.
                LibraryShell(
                    destination = destination,
                    onSelectTab = { tab -> backStack.selectTab(tab) },
                    onBack = {
                        if (backStack.lastOrNull() == destination) onBack()
                    },
                    snackbar = snackbar,
                ) { padding ->
                    when (destination) {
                        SekariDestination.Library -> {
                            LibraryRoute(
                                padding = padding,
                                openUrl = openUrl,
                                onAdd = onAdd,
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
                            ) {
                                if (backStack.lastOrNull() == destination) onBack()
                            }
                        }
                    }
                }
            }
        },
    )
}
