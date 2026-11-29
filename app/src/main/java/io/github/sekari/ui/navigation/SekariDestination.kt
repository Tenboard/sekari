package io.github.sekari.ui.navigation

import androidx.navigation3.runtime.NavKey
import io.github.sekari.feature.settings.navigation.SettingsDestination
import kotlinx.serialization.Serializable
import java.util.UUID

internal sealed interface SekariDestination : NavKey {
    @Serializable
    data object Library : SekariDestination

    @Serializable
    data object History : SekariDestination

    @Serializable
    data object More : SekariDestination

    @Serializable
    data class Detail(
        val workId: Long,
    ) : SekariDestination

    @Serializable
    data class WorkMerge(
        val workId: Long,
        val operationId: String = UUID.randomUUID().toString(),
    ) : SekariDestination

    @Serializable
    data class Registration(
        val id: String = UUID.randomUUID().toString(),
        val sharedText: String? = null,
    ) : SekariDestination {
        // Navigation 3 uses this for saved entry keys. Keep the shared text out of those keys.
        override fun toString(): String = "Registration(id=$id)"
    }
}

internal data class PendingShare(
    val destination: SekariDestination.Registration,
    val waitsForOpenPreview: Boolean = false,
)

internal fun MutableList<NavKey>.selectTab(destination: SekariDestination) {
    require(destination == SekariDestination.Library || destination == SekariDestination.History || destination == SekariDestination.More)
    val index = indexOf(destination)
    val retainedSize = if (index >= 0) index + 1 else 1
    while (size > retainedSize) removeAt(lastIndex)
    if (index < 0) add(destination)
}

internal fun MutableList<NavKey>.openSettings() {
    if (lastOrNull() == SekariDestination.More) add(SettingsDestination.Home)
}

internal fun MutableList<NavKey>.openWork(workId: Long) {
    if (lastOrNull() == SekariDestination.Library) add(SekariDestination.Detail(workId))
}

internal fun MutableList<NavKey>.goBack() {
    if (size > 1) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.openRegistration() {
    if (lastOrNull() == SekariDestination.Library) {
        // A new entry must not reuse a closing registration's ViewModel.
        add(SekariDestination.Registration())
    }
}

internal fun MutableList<NavKey>.openSharedRegistration(share: SekariDestination.Registration) {
    if (lastOrNull() == share) return
    selectTab(SekariDestination.Library)
    add(share)
}
