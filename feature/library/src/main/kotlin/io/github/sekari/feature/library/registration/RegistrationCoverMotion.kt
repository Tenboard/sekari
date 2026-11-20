package io.github.sekari.feature.library.registration

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.toSize

internal fun Modifier.coverAnchor(
    container: LayoutCoordinates?,
    onBounds: (Rect) -> Unit,
): Modifier =
    onGloballyPositioned { anchor ->
        if (container != null && container.isAttached) {
            // Exclude the sheet's drag offset so the header is a fixed destination.
            val position = container.localPositionOf(anchor, Offset.Zero, includeMotionFrameOfReference = false)
            onBounds(Rect(position, anchor.size.toSize()))
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
internal fun Modifier.followSheetCover(
    largeBounds: Rect?,
    headerBounds: Rect?,
    collapsedOffset: Dp,
    sheetState: SheetState,
): Modifier =
    layout { measurable, constraints ->
        val bounds = when {
            collapsedOffset == 0.dp -> {
                headerBounds
            }

            largeBounds == null || headerBounds == null -> {
                null
            }

            else -> {
                val progress = (1f - sheetState.requireOffset() / collapsedOffset.toPx()).coerceIn(0f, 1f)
                lerp(largeBounds, headerBounds, progress)
            }
        }?.roundToIntRect()
        val cover = bounds?.let { measurable.measure(Constraints.fixed(it.width, it.height)) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (bounds != null && cover != null) cover.place(bounds.left, bounds.top)
        }
    }.then(ShareCoverDrag)

// Let the underlying sheet handle a swipe that starts on the floating cover.
private data object ShareCoverDrag : ModifierNodeElement<ShareCoverDragNode>() {
    override fun create() = ShareCoverDragNode()

    override fun update(node: ShareCoverDragNode) = Unit
}

private class ShareCoverDragNode :
    Modifier.Node(),
    PointerInputModifierNode {
    override fun sharePointerInputWithSiblings() = true

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) = Unit

    override fun onCancelPointerInput() = Unit
}
