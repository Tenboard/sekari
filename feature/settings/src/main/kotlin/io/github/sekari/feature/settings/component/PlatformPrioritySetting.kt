package io.github.sekari.feature.settings.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.sekari.data.model.Platform
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import kotlinx.coroutines.CancellationException
import sh.calvin.reorderable.DragGestureDetector
import sh.calvin.reorderable.ReorderableColumn

@Composable
internal fun PlatformPrioritySetting(
    enabled: Boolean,
    platforms: List<Platform>,
    onEnabledChange: (Boolean) -> Unit,
    onOrderChange: (List<Platform>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val updateOrder by rememberUpdatedState(onOrderChange)
    val currentPlatforms by rememberUpdatedState(platforms)
    var dragReset by remember { mutableIntStateOf(0) }
    val heights = remember { mutableMapOf<Platform, Int>() }
    val dragShape = MaterialTheme.shapes.small

    Column(modifier = modifier) {
        SettingItem(
            title = if (enabled) "사용" else "미사용",
            modifier = Modifier
                .testTag("platformPriorityEnabled")
                .toggleable(
                    value = enabled,
                    role = Role.Switch,
                    onValueChange = onEnabledChange,
                ),
            trailingContent = {
                Switch(
                    checked = enabled,
                    onCheckedChange = null,
                )
            },
        )
        Text(
            text = "위에 있는 플랫폼일수록 우선순위가 높아요. 핸들을 끌거나 항목을 길게 누른 뒤 끌어 순서를 바꿔 주세요.",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        key(enabled, platforms, dragReset) {
            var pendingDrop by remember { mutableStateOf<Pair<Int, Int>?>(null) }

            fun saveDrop(
                from: Int,
                to: Int,
            ) {
                if (pendingDrop == null) return
                pendingDrop = null
                updateOrder(platforms.move(from, to))
            }

            fun savePendingDrop() = pendingDrop?.let { (from, to) -> saveDrop(from, to) }
            LifecycleEventEffect(event = Lifecycle.Event.ON_STOP) { savePendingDrop() }
            DisposableEffect(key1 = Unit) {
                onDispose { if (currentPlatforms == platforms) savePendingDrop() }
            }
            ReorderableColumn(
                list = platforms,
                onSettle = ::saveDrop,
            ) { index, platform, isDragging ->
                ReorderableItem {
                    val lift by animateFloatAsState(
                        targetValue = if (isDragging) 1f else 0f,
                        label = "platformPriorityLift",
                    )
                    val coordinates = remember { DragHandleCoordinates() }
                    val detector = remember {
                        platformDragGestureDetector(
                            isHandle = coordinates::contains,
                            onFinished = { released, deltaY ->
                                val to = if (released) platforms.dropTarget(index, deltaY, heights) else index
                                pendingDrop = (index to to).takeIf { index != to }
                                if (pendingDrop == null) dragReset++
                            },
                        )
                    }
                    val canReorder = enabled && pendingDrop == null
                    SettingItem(
                        title = platform.label,
                        modifier = Modifier
                            .testTag("platformPriority-${platform.name}")
                            .onSizeChanged { heights[platform] = it.height }
                            .graphicsLayer {
                                scaleX = 1f + 0.025f * lift
                                scaleY = scaleX
                                shadowElevation = 12.dp.toPx() * lift
                                shape = dragShape
                                clip = true
                            }.alpha(if (enabled) 1f else 0.38f)
                            .onGloballyPositioned { coordinates.row = it }
                            .draggableHandle(enabled = canReorder, dragGestureDetector = detector)
                            .semantics(mergeDescendants = true) {
                                if (canReorder) {
                                    fun moveAction(
                                        label: String,
                                        target: Int,
                                    ) = CustomAccessibilityAction(label) {
                                        updateOrder(platforms.move(index, target))
                                        true
                                    }
                                    customActions = buildList {
                                        if (index > 0) add(moveAction(label = "위로 이동", target = index - 1))
                                        if (index < platforms.lastIndex) add(moveAction(label = "아래로 이동", target = index + 1))
                                    }
                                } else {
                                    disabled()
                                }
                            },
                        description = "${index + 1}순위",
                        containerColor = lerp(
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            lift,
                        ),
                        trailingContent = {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("platformPriorityHandle-${platform.name}")
                                    .onGloballyPositioned { coordinates.handle = it },
                                contentAlignment = Alignment.Center,
                            ) { AppIcon(symbol = AppSymbol.DRAG_HANDLE) }
                        },
                    )
                }
            }
        }
    }
}

private class DragHandleCoordinates {
    var row: LayoutCoordinates? = null
    var handle: LayoutCoordinates? = null

    fun contains(position: Offset): Boolean {
        val row = row?.takeIf { it.isAttached } ?: return false
        val handle = handle?.takeIf { it.isAttached } ?: return false
        return row.localBoundingBoxOf(handle).contains(position)
    }
}

// The library treats cancellation as stopping; only a released gesture may save the preview.
private fun platformDragGestureDetector(
    isHandle: (Offset) -> Boolean,
    onFinished: (released: Boolean, deltaY: Float) -> Unit,
): DragGestureDetector =
    DragGestureDetector { onDragStart, onDragEnd, onDragCancel, onDrag ->
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var overSlop = Offset.Zero
            val start = (
                if (isHandle(down.position)) {
                    awaitTouchSlopOrCancellation(down.id) { change, amount ->
                        change.consume()
                        overSlop = amount
                    }
                } else {
                    awaitLongPressOrCancellation(down.id)
                }
            ) ?: return@awaitEachGesture
            var deltaY = overSlop.y
            val dispatchDrag = { change: PointerInputChange ->
                val amount = change.positionChange()
                deltaY += amount.y
                onDrag(change, amount)
                change.consume()
            }
            val released = try {
                onDragStart(start.position)
                if (overSlop != Offset.Zero) onDrag(start, overSlop)
                val completed = drag(start.id, dispatchDrag)
                // drag() stops before dispatching movement carried by the up event.
                if (completed) {
                    currentEvent.changes
                        .firstOrNull { it.changedToUpIgnoreConsumed() }
                        ?.let(dispatchDrag)
                }
                completed
            } catch (error: CancellationException) {
                onFinished(false, 0f)
                onDragCancel()
                throw error
            }
            onFinished(released, deltaY)
            if (released) onDragEnd() else onDragCancel()
        }
    }

// Column omits unchanged drops and interrupted landings; retain the release target for those paths.
private fun List<Platform>.dropTarget(
    from: Int,
    deltaY: Float,
    heights: Map<Platform, Int>,
): Int {
    val direction = if (deltaY < 0) -1 else 1
    var target = from
    var remaining = deltaY
    while (target + direction in indices) {
        val height = heights.getValue(this[target + direction])
        if (if (direction < 0) remaining > height / 2 - height else remaining <= height / 2) break
        remaining -= direction * height
        target += direction
    }
    return target
}

private fun List<Platform>.move(
    from: Int,
    to: Int,
): List<Platform> = toMutableList().apply { add(to, removeAt(from)) }
