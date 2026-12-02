package io.github.sekari.feature.library.registration

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt

// A compact form scrolls both sections together. A wide form scrolls them independently.
internal class RegistrationScrollPosition private constructor(
    singleOffset: Int,
    commonOffset: Int,
    platformOffset: Int,
    private var pending: List<Anchor>,
) {
    constructor() : this(0, 0, 0, emptyList())

    private data class Anchor(
        val key: Any,
        val offset: Int,
    )

    val single = ScrollState(singleOffset)
    val common = ScrollState(commonOffset)
    val platforms = ScrollState(platformOffset)

    private var wide = false
    private val commonColumn get() = if (wide) common else single
    private val platformColumn get() = if (wide) platforms else single
    private val bounds = mutableMapOf<Any, IntRange>()
    private lateinit var focus: RegistrationFieldFocus

    @Composable
    fun RestoreOnWidthChange(
        width: Dp,
        wide: Boolean,
        shared: Boolean,
        focus: RegistrationFieldFocus,
        items: List<RegistrationItem>,
    ) {
        // Capture the old column before moving its editors can clear the current focus.
        val visible = remember(
            key1 = this,
            key2 = width,
        ) { anchors() }
        SideEffect(
            key1 = this,
            key2 = width,
        ) {
            val available = visible.filter { anchor -> anchor.key !is Long || items.any { it.id == anchor.key } }
            // In the direct sheet the cover and header are outside the scrollable form.
            pending = when {
                wide -> available
                !shared && available.firstOrNull()?.key == COMMON_HEADER -> listOf(Anchor(COMMON_START, 0))
                else -> available.take(1)
            }
            this.wide = wide
            this.focus = focus
            bounds.clear()
        }
    }

    @Composable
    fun trackCommonHeader(): Modifier = trackBounds(COMMON_HEADER)

    @Composable
    fun trackLookupStatus(): Modifier = trackBounds(LOOKUP_STATUS)

    @Composable
    fun track(platformId: Long?): Modifier = trackBounds(platformId ?: COMMON_FIELDS)

    @Composable
    private fun trackBounds(key: Any): Modifier {
        DisposableEffect(this, key) { onDispose { bounds.remove(key) } }
        return Modifier.onPlaced { coordinates ->
            val top = coordinates.positionInParent().y.roundToInt()
            val height = coordinates.size.height
            bounds[key] = top until top + height
            if (pending.isEmpty()) return@onPlaced
            if (key == COMMON_FIELDS) restore(COMMON_START, commonColumn)
            restore(key, if (key is Long) platformColumn else commonColumn, top, height)
        }
    }

    // Placement runs after verticalScroll has measured its new scroll range.
    private fun restore(
        key: Any,
        scroll: ScrollState,
        top: Int = 0,
        height: Int = Int.MAX_VALUE,
    ) {
        val anchor = pending.firstOrNull { it.key == key } ?: return
        pending = pending - anchor
        val offset = anchor.offset.coerceAtMost((height - 1).coerceAtLeast(0))
        scroll.dispatchRawDelta((top + offset - scroll.value).toFloat())
    }

    private fun anchors(): List<Anchor> {
        if (pending.isNotEmpty() || bounds.isEmpty()) return pending
        val commonTop = commonColumn.value
        val header = bounds[COMMON_HEADER]
        val lookup = bounds[LOOKUP_STATUS]
        val fields = bounds[COMMON_FIELDS]
        // The cover is above the header, so its offset from the header is negative.
        val commonAnchor = when {
            header != null && commonTop in 1..header.last -> Anchor(COMMON_HEADER, commonTop - header.first)
            lookup != null && commonTop in lookup -> Anchor(LOOKUP_STATUS, commonTop - lookup.first)
            fields != null && commonTop in fields -> Anchor(COMMON_FIELDS, commonTop - fields.first)
            else -> Anchor(COMMON_START, commonTop)
        }
        val top = platformColumn.value
        // A negative offset places the platform heading above the first card.
        val platformAnchor = bounds.entries
            .asSequence()
            .filter { (key, area) -> key is Long && area.last >= top }
            .minByOrNull { it.value.first }
            ?.let { (key, area) -> Anchor(key, top - area.first) }
            ?: return listOf(commonAnchor)
        if (!wide) return listOf(if (platformAnchor.offset >= 0) platformAnchor else commonAnchor)
        // Folding carries the editor's column, or the visible platform if there is no editor.
        return if (!focus.editingCommon && (focus.editingTag != null || platformAnchor.offset >= 0)) {
            listOf(platformAnchor, commonAnchor)
        } else {
            listOf(commonAnchor, platformAnchor)
        }
    }

    companion object {
        private const val COMMON_HEADER = "header"
        private const val LOOKUP_STATUS = "lookup"
        private const val COMMON_FIELDS = "common"
        private const val COMMON_START = "start"
        val Saver = listSaver<RegistrationScrollPosition, Any>(
            save = { position ->
                listOf(position.single.value, position.common.value, position.platforms.value) +
                    position.anchors().flatMap { listOf(it.key, it.offset) }
            },
            restore = { saved ->
                RegistrationScrollPosition(
                    singleOffset = saved[0] as Int,
                    commonOffset = saved[1] as Int,
                    platformOffset = saved[2] as Int,
                    pending = saved.drop(3).chunked(2).map { (key, offset) -> Anchor(key, offset as Int) },
                )
            },
        )
    }
}
