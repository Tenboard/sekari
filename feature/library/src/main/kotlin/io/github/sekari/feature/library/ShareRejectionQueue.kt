package io.github.sekari.feature.library

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

class ShareRejectionQueue(
    restored: List<String> = emptyList(),
) {
    private val pending = restored.toMutableStateList()

    fun add(reason: String) {
        pending.add(reason)
    }

    fun pendingReasons(): ArrayList<String> = ArrayList(pending)

    internal suspend fun awaitFirst(): String = snapshotFlow { pending.firstOrNull() }.filterNotNull().first()

    internal fun consumeFirst() {
        pending.removeAt(0)
    }

    suspend fun deliverTo(accept: (String) -> Unit) {
        while (true) {
            accept(awaitFirst())
            consumeFirst()
        }
    }
}
