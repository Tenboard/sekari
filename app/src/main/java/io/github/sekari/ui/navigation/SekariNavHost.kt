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
import io.github.sekari.BuildConfig
import io.github.sekari.feature.library.LibraryRoute
import io.github.sekari.feature.library.ShareRejectionQueue
import io.github.sekari.feature.library.detail.DetailRoute
import io.github.sekari.feature.library.history.HistoryRoute
import io.github.sekari.feature.library.merge.WorkMergeRoute
import io.github.sekari.feature.library.registration.RegistrationRoute
import io.github.sekari.feature.settings.StartupUpdatePrompt
import io.github.sekari.feature.settings.navigation.SettingsDestination
import io.github.sekari.feature.settings.navigation.navigateSettings
import io.github.sekari.feature.settings.navigation.settingsEntries
import io.github.sekari.ui.LibraryShell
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
    pendingShare: PendingShare?,
    shareRejections: ShareRejectionQueue,
    onShareHandled: (SekariDestination.Registration) -> Unit,
) {
    val activityOwner = checkNotNull(LocalViewModelStoreOwner.current)
    val backStack = rememberNavBackStack(SekariDestination.Library)
    val onBack: () -> Unit = { backStack.goBack() }
    val onAdd: () -> Unit = { backStack.openRegistration() }
    val top = backStack.lastOrNull()
    val latestShare by rememberUpdatedState(newValue = pendingShare)
    StartupUpdatePrompt(
        eligible = top == SekariDestination.Library && pendingShare == null && shareRejections.pendingReasons().isEmpty(),
        installedVersionName = BuildConfig.VERSION_NAME,
    ) {
        if (backStack.lastOrNull() == SekariDestination.Library && latestShare == null) {
            backStack.selectTab(SekariDestination.More)
            backStack.openSettings()
            backStack.navigateSettings(SettingsDestination.Home, SettingsDestination.AppUpdate)
        }
    }
    if (top !is SekariDestination.Detail && top !is SekariDestination.WorkMerge) {
        LaunchedEffect(key1 = shareRejections) {
            shareRejections.deliverTo(onMessage)
        }
    }

    fun openShare(share: SekariDestination.Registration) {
        if (latestShare?.destination == share) {
            backStack.openSharedRegistration(share)
            onShareHandled(share)
        }
    }
    LaunchedEffect(
        key1 = pendingShare,
        key2 = top,
    ) {
        val share = pendingShare?.destination ?: return@LaunchedEffect
        if (top is SekariDestination.Detail || top is SekariDestination.WorkMerge ||
            (top is SekariDestination.Registration && top != share)
        ) {
            return@LaunchedEffect
        }
        openShare(share)
    }

    fun closeDestination(destination: NavKey) {
        if (backStack.lastOrNull() == destination) {
            val pending = latestShare?.destination?.takeUnless { it == destination }
            if (pending != null) {
                openShare(pending)
            } else {
                onBack()
            }
        }
    }

    @Composable
    fun Shell(
        destination: NavKey,
        showHomeNavigation: Boolean = true,
        content: @Composable (PaddingValues) -> Unit,
    ) {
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
            showHomeNavigation = showHomeNavigation,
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
                    val openSharedPreview = destination is SekariDestination.Registration && destination.sharedText != null
                    val replacement = latestShare
                        ?.takeUnless { it.waitsForOpenPreview && openSharedPreview }
                        ?.destination
                        ?.takeIf { it != destination && backStack.lastOrNull() == destination }
                    val closeEntry: () -> Unit = { closeDestination(destination) }
                    when (destination) {
                        SekariDestination.Library -> {
                            LibraryRoute(
                                onAdd = onAdd,
                                onMessage = onMessage,
                                onOpenWork = { workId ->
                                    backStack.openWork(workId)
                                    snackbar.currentSnackbarData?.dismiss()
                                },
                            ) { selecting, content ->
                                Shell(
                                    destination = destination,
                                    showHomeNavigation = !selecting,
                                    content = content,
                                )
                            }
                        }

                        is SekariDestination.Detail -> {
                            Shell(destination = destination) {
                                DetailRoute(
                                    workId = destination.workId,
                                    shareRejections = shareRejections.takeIf { backStack.lastOrNull() == destination },
                                    onClose = closeEntry,
                                    onMessage = onMessage,
                                    hasIncomingShare = replacement != null,
                                    onKeepCurrentDraft = { replacement?.let(onShareHandled) },
                                    onMerge = {
                                        if (backStack.lastOrNull() == destination) {
                                            backStack.add(SekariDestination.WorkMerge(destination.workId))
                                        }
                                    },
                                )
                            }
                        }

                        is SekariDestination.WorkMerge -> {
                            Shell(destination = destination) {
                                WorkMergeRoute(
                                    workId = destination.workId,
                                    operationId = destination.operationId,
                                    shareRejections = shareRejections,
                                    incomingShareId = replacement?.id,
                                    onKeepComparison = { replacement?.let(onShareHandled) },
                                    onOpenShare = {
                                        if (backStack.lastOrNull() == destination) replacement?.let(::openShare)
                                    },
                                    active = backStack.lastOrNull() == destination,
                                    onClose = { if (backStack.lastOrNull() == destination) onBack() },
                                    onOpenWork = { workId ->
                                        if (backStack.lastOrNull() == destination) {
                                            backStack.goBack()
                                            if (backStack.lastOrNull() != SekariDestination.Detail(workId)) {
                                                backStack.goBack()
                                                backStack.openWork(workId)
                                            }
                                        }
                                    },
                                )
                            }
                        }

                        SekariDestination.History -> {
                            HistoryRoute(
                                onMessage = onMessage,
                                activityOwner = activityOwner,
                            ) { selecting, content ->
                                Shell(
                                    destination = destination,
                                    showHomeNavigation = !selecting,
                                    content = content,
                                )
                            }
                        }

                        SekariDestination.More -> {
                            Shell(destination = destination) { padding ->
                                MoreScreen(padding = padding) { backStack.openSettings() }
                            }
                        }

                        is SekariDestination.Registration -> {
                            Shell(destination = destination) {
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
                installedVersionName = BuildConfig.VERSION_NAME,
                onMessage = onMessage,
                onNavigate = { from, to -> backStack.navigateSettings(from, to) },
                contentWrapper = { destination, content ->
                    Shell(
                        destination = destination,
                        content = content,
                    )
                },
            )
        },
    )
}
