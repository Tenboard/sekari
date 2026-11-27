package io.github.sekari.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.metadata
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.sekari.feature.library.LibraryRoute
import io.github.sekari.feature.library.detail.DetailRoute
import io.github.sekari.feature.library.registration.RegistrationRoute
import io.github.sekari.feature.settings.navigation.navigateSettings
import io.github.sekari.feature.settings.navigation.settingsEntries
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
    pendingShare: SekariDestination.Registration?,
    onShareHandled: (SekariDestination.Registration) -> Unit,
) {
    val activityOwner = checkNotNull(LocalViewModelStoreOwner.current)
    val backStack = rememberNavBackStack(SekariDestination.Library)
    val onBack: () -> Unit = { backStack.goBack() }
    val onAdd: () -> Unit = { backStack.openRegistration() }
    val top = backStack.lastOrNull()
    val latestShare by rememberUpdatedState(newValue = pendingShare)
    LaunchedEffect(
        key1 = pendingShare,
        key2 = top,
    ) {
        if (pendingShare == null || top is SekariDestination.Detail || (top is SekariDestination.Registration && top != pendingShare)) {
            return@LaunchedEffect
        }
        backStack.openSharedRegistration(pendingShare)
        onShareHandled(pendingShare)
    }

    fun closeDestination(destination: NavKey) {
        if (backStack.lastOrNull() == destination) {
            val pending = latestShare?.takeUnless { it == destination }
            if (pending != null) {
                backStack.openSharedRegistration(pending)
                onShareHandled(pending)
            } else {
                onBack()
            }
        }
    }

    val shell: @Composable (NavKey, @Composable (PaddingValues) -> Unit) -> Unit = { destination, content ->
        // Switch the title, navigation bar, and body as one entry.
        LibraryShell(
            destination = destination,
            onSelectTab = { tab ->
                if (backStack.lastOrNull() == destination && tab != destination) {
                    backStack.selectTab(tab)
                    snackbar.currentSnackbarData?.dismiss()
                }
            },
            onBack = { closeDestination(destination) },
            snackbar = snackbar,
            content = content,
        )
    }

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
        entryProvider = entryProvider<NavKey>(
            fallback = { key ->
                NavEntry(
                    key = key,
                    metadata = if (key is SekariDestination.Detail) detailTransitions else emptyMap(),
                ) { entryKey ->
                    val destination = entryKey as SekariDestination
                    val replacement = latestShare?.takeIf { it != destination && backStack.lastOrNull() == destination }
                    val closeEntry: () -> Unit = { closeDestination(destination) }
                    shell(destination) { padding ->
                        when (destination) {
                            SekariDestination.Library -> {
                                LibraryRoute(
                                    padding = padding,
                                    onAdd = onAdd,
                                    onOpenWork = { workId ->
                                        backStack.openWork(workId)
                                        snackbar.currentSnackbarData?.dismiss()
                                    },
                                )
                            }

                            is SekariDestination.Detail -> {
                                DetailRoute(
                                    workId = destination.workId,
                                    onClose = closeEntry,
                                    hasIncomingShare = replacement != null,
                                    onKeepCurrentDraft = { replacement?.let(onShareHandled) },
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

                            is SekariDestination.Registration -> {
                                RegistrationRoute(
                                    snackbar = snackbar,
                                    onMessage = onMessage,
                                    onClose = closeEntry,
                                    sharedText = destination.sharedText,
                                    hasIncomingShare = replacement != null,
                                    onKeepCurrentDraft = { replacement?.let(onShareHandled) },
                                )
                            }
                        }
                    }
                }
            },
        ) {
            settingsEntries(
                activityOwner = activityOwner,
                onMessage = onMessage,
                onNavigate = { from, to -> backStack.navigateSettings(from, to) },
                contentWrapper = { destination, content -> shell(destination, content) },
            )
        },
    )
}
