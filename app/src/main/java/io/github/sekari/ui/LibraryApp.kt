package io.github.sekari.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import io.github.sekari.feature.library.ShareRejectionQueue
import io.github.sekari.feature.settings.navigation.SettingsDestination
import io.github.sekari.settings.ThemeMode
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.navigation.PendingShare
import io.github.sekari.ui.navigation.SekariDestination
import io.github.sekari.ui.navigation.SekariNavHost
import io.github.sekari.ui.theme.SekariTheme

internal enum class HomeTab(
    val label: String,
    val symbol: AppSymbol,
    val destination: SekariDestination,
) {
    LIBRARY("서재", AppSymbol.LIBRARY, SekariDestination.Library),
    HISTORY("기록", AppSymbol.HISTORY, SekariDestination.History),
    MORE("더보기", AppSymbol.MORE, SekariDestination.More),
}

@Composable
internal fun LibraryApp(
    appModel: AppViewModel,
    pendingShare: PendingShare?,
    shareRejections: ShareRejectionQueue,
    onShareHandled: (SekariDestination.Registration) -> Unit,
    onTheme: @Composable (Boolean) -> Unit,
) {
    val mode by appModel.theme.collectAsStateWithLifecycle()
    val message by appModel.message.collectAsStateWithLifecycle()
    val dark =
        when (mode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
    onTheme(dark)
    val snackbar = remember { SnackbarHostState() }
    message?.let { current ->
        LaunchedEffect(key1 = current.id) {
            snackbar.showSnackbar(message = current.text)
            appModel.clearMessage(current)
        }
    }
    SekariTheme(darkTheme = dark) {
        SekariNavHost(
            snackbar = snackbar,
            onMessage = appModel::notify,
            pendingShare = pendingShare,
            shareRejections = shareRejections,
            onShareHandled = onShareHandled,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryShell(
    destination: NavKey,
    onSelectTab: (SekariDestination) -> Unit,
    onBack: () -> Unit,
    snackbar: SnackbarHostState,
    showHomeNavigation: Boolean = true,
    content: @Composable (PaddingValues) -> Unit,
) {
    val tab = HomeTab.entries.firstOrNull { it.destination == destination }
    val settings = destination as? SettingsDestination
    val topBarTitle = settings?.title ?: tab?.takeIf { it == HomeTab.MORE }?.label
    val useRail = showHomeNavigation && tab != null && LocalWindowInfo.current.containerDpSize.width >= 600.dp
    val shellInsets = when {
        topBarTitle != null -> WindowInsets.safeDrawing
        useRail -> WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        else -> WindowInsets(0, 0, 0, 0)
    }
    Row(modifier = Modifier.fillMaxSize()) {
        if (useRail) {
            HomeNavigationRail(
                tab = tab,
                onSelectTab = onSelectTab,
            )
        }
        Scaffold(
            modifier = if (useRail) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)) else Modifier,
            contentWindowInsets = shellInsets,
            topBar = {
                if (topBarTitle != null) {
                    TopAppBar(
                        title = {
                            Text(
                                text = topBarTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = {
                            if (settings != null) {
                                IconButton(onClick = onBack) {
                                    AppIcon(
                                        symbol = AppSymbol.BACK,
                                        modifier = Modifier.offset(y = 1.dp),
                                        description = settings.navigateUpLabel,
                                    )
                                }
                            }
                        },
                    )
                }
            },
            bottomBar = {
                if (showHomeNavigation && !useRail && tab != null) {
                    NavigationBar {
                        HomeTab.entries.forEach { target ->
                            val selected = tab == target
                            NavigationBarItem(
                                selected = selected,
                                onClick = { onSelectTab(target.destination) },
                                icon = { target.Icon(selected = selected) },
                                label = { Text(text = target.label) },
                                modifier = Modifier.testTag("tab-${target.name}"),
                            )
                        }
                    }
                }
            },
            snackbarHost = {
                if (tab != null || settings != null) SnackbarHost(hostState = snackbar)
            },
            content = content,
        )
    }
}

@Composable
private fun HomeNavigationRail(
    tab: HomeTab,
    onSelectTab: (SekariDestination) -> Unit,
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
    ) {
        Column(
            modifier = Modifier
                .width(80.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            HomeTab.entries.forEach { target ->
                val selected = tab == target
                NavigationRailItem(
                    selected = selected,
                    onClick = { onSelectTab(target.destination) },
                    icon = { target.Icon(selected = selected) },
                    label = { Text(text = target.label) },
                    modifier = Modifier.testTag("tab-${target.name}"),
                )
            }
        }
    }
}

@Composable
private fun HomeTab.Icon(selected: Boolean) {
    AppIcon(
        symbol = symbol,
        filled = selected,
    )
}
