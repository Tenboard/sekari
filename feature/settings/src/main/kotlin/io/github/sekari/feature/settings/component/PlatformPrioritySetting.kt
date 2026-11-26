package io.github.sekari.feature.settings.component

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.sekari.data.model.Platform
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import kotlin.math.abs

@Composable
internal fun PlatformPrioritySetting(
    enabled: Boolean,
    platforms: List<Platform>,
    onEnabledChange: (Boolean) -> Unit,
    onOrderChange: (List<Platform>) -> Unit,
    modifier: Modifier = Modifier,
) {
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
            text = "위에 있는 플랫폼일수록 우선순위가 높아요. 핸들을 끌어 순서를 바꿔 주세요.",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PlatformPriorityList(
            enabled = enabled,
            platforms = platforms,
            onOrderChange = onOrderChange,
        )
    }
}

@Composable
private fun PlatformPriorityList(
    enabled: Boolean,
    platforms: List<Platform>,
    onOrderChange: (List<Platform>) -> Unit,
) {
    val heights = remember { mutableStateMapOf<Platform, Int>() }
    var drag by remember(enabled, platforms) { mutableStateOf<PlatformDrag?>(null) }
    val updateOrder by rememberUpdatedState(onOrderChange)
    val sourceIndex = drag?.let { platforms.indexOf(it.platform) } ?: -1
    val targetIndex = drag?.targetIndex(platforms, heights) ?: -1
    val draggedHeight = drag?.let { heights[it.platform] } ?: 0

    Column {
        platforms.forEachIndexed { index, platform ->
            key(platform) {
                val isDragging = drag?.platform == platform
                val offset = when {
                    isDragging -> drag?.offset ?: 0f
                    sourceIndex < index && index <= targetIndex -> -draggedHeight.toFloat()
                    targetIndex <= index && index < sourceIndex -> draggedHeight.toFloat()
                    else -> 0f
                }
                SettingItem(
                    title = platform.label,
                    description = "${index + 1}순위",
                    modifier = Modifier
                        .testTag("platformPriority-${platform.name}")
                        .onSizeChanged { heights[platform] = it.height }
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = offset
                            shadowElevation = if (isDragging) 4.dp.toPx() else 0f
                        }.alpha(if (enabled) 1f else 0.38f)
                        .semantics(mergeDescendants = true) {
                            if (enabled) {
                                customActions = buildList {
                                    if (index > 0) {
                                        add(
                                            CustomAccessibilityAction("위로 이동") {
                                                updateOrder(platforms.move(index, index - 1))
                                                true
                                            },
                                        )
                                    }
                                    if (index < platforms.lastIndex) {
                                        add(
                                            CustomAccessibilityAction("아래로 이동") {
                                                updateOrder(platforms.move(index, index + 1))
                                                true
                                            },
                                        )
                                    }
                                }
                            } else {
                                disabled()
                            }
                        },
                    trailingContent = {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("platformPriorityHandle-${platform.name}")
                                .pointerInput(enabled, platforms) {
                                    if (!enabled) return@pointerInput
                                    detectVerticalDragGestures(
                                        onDragStart = { drag = PlatformDrag(platform) },
                                        onVerticalDrag = { change, amount ->
                                            change.consume()
                                            drag?.let { current ->
                                                val above = platforms.take(index).sumOf { heights[it] ?: 0 }
                                                val below = platforms.drop(index + 1).sumOf { heights[it] ?: 0 }
                                                drag = current.copy(
                                                    offset = (current.offset + amount).coerceIn(-above.toFloat(), below.toFloat()),
                                                )
                                            }
                                        },
                                        onDragEnd = {
                                            val target = drag?.targetIndex(platforms, heights)
                                            drag = null
                                            if (target != null && target != index) {
                                                updateOrder(platforms.move(index, target))
                                            }
                                        },
                                        onDragCancel = { drag = null },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon(symbol = AppSymbol.DRAG_HANDLE)
                        }
                    },
                )
            }
        }
    }
}

private data class PlatformDrag(
    val platform: Platform,
    val offset: Float = 0f,
) {
    fun targetIndex(
        platforms: List<Platform>,
        heights: Map<Platform, Int>,
    ): Int {
        val source = platforms.indexOf(platform)
        val top = platforms.take(source).sumOf { heights[it] ?: 0 } + offset
        var position = 0
        val insertionPoints = (platforms - platform).map { other ->
            position.also { position += heights[other] ?: 0 }
        } + position
        return insertionPoints.indices.minBy { abs(insertionPoints[it] - top) }
    }
}

private fun List<Platform>.move(
    from: Int,
    to: Int,
): List<Platform> = toMutableList().apply { add(to, removeAt(from)) }
