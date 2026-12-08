package io.github.sekari.feature.library

import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

internal class ShareRejectionSnackbar(
    override val message: String,
) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Short
}

@Composable
internal fun rememberPendingShareRejections(incoming: ShareRejectionQueue?): SnapshotStateList<ShareRejectionSnackbar>? {
    if (incoming == null) return null
    val waiting = rememberSaveable(
        saver = listSaver(
            save = { notices -> notices.map { it.message } },
            restore = { messages -> messages.map(::ShareRejectionSnackbar).toMutableStateList() },
        ),
    ) { mutableStateListOf<ShareRejectionSnackbar>() }
    LaunchedEffect(key1 = incoming) {
        incoming.deliverTo { reason -> waiting.add(ShareRejectionSnackbar(reason)) }
    }
    return waiting
}

@Composable
internal fun ShareRejectionSnackbarHost(
    waiting: SnapshotStateList<ShareRejectionSnackbar>?,
    hostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val window = LocalWindowInfo.current
    if (waiting != null && window.isWindowFocused) {
        LaunchedEffect(
            key1 = waiting,
            key2 = hostState,
        ) {
            while (true) {
                val next = snapshotFlow { waiting.firstOrNull() }.filterNotNull().first()
                hostState.showSnackbar(visuals = next)
            }
        }
    }
    SnackbarHost(hostState = hostState) { data ->
        val rejection = data.visuals as? ShareRejectionSnackbar
        if (waiting != null && rejection != null && window.isWindowFocused && data === hostState.currentSnackbarData) {
            LaunchedEffect(key1 = rejection) { waiting.remove(rejection) }
        }
        Snackbar(snackbarData = data)
    }
}
