package com.omrade.alarmin.expressive

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.R
import kotlin.math.abs

/** Directions refer to finger motion in screen coordinates, even in RTL layouts. */
@Composable
internal fun TaskSwipe(left: Int, right: Int, perform: (Int) -> Unit, card: @Composable () -> Unit) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val startInset = WindowInsets.systemGestures.getLeft(density, direction)
    val endInset = WindowInsets.systemGestures.getRight(density, direction)
    val commit by rememberUpdatedState(perform)
    var offset by remember { mutableFloatStateOf(0f) }
    var ready by remember { mutableStateOf(false) }
    val visual by animateFloatAsState(offset, if (offset == 0f) tween(150) else snap(), label = "Task swipe")
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
        .pointerInput(left, right, startInset, endInset) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (down.position.x < startInset || down.position.x >= size.width - endInset) return@awaitEachGesture
                val threshold = (size.width * .35f).coerceIn(72.dp.toPx(), 136.dp.toPx())
                var dragging = false
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull()
                            ?: break
                        if (change.id != down.id || change.isConsumed) break
                        val delta = change.position - down.position
                        val distance = abs(delta.x)
                        val action = if (delta.x < 0) left else right
                        val horizontal = distance > abs(delta.y) * 1.5f
                        if (!dragging) {
                            if (!change.pressed) break
                            if (delta.getDistance() < viewConfiguration.touchSlop) continue
                            // Do not steal a vertical scroll. Even when a direction is disabled,
                            // cancel the card click once the finger clearly moved sideways.
                            if (!horizontal) break
                            dragging = true
                        }
                        change.consume()
                        offset = if (action == 0) 0f else delta.x.coerceIn(-threshold * 1.2f, threshold * 1.2f)
                        ready = action != 0 && horizontal && distance >= threshold
                        if (!change.pressed) {
                            if (ready) commit(action)
                            break
                        }
                    }
                } finally {
                    ready = false
                    offset = 0f
                }
            }
        }) {
        if (visual != 0f) {
            val toLeft = visual < 0
            val delete = (if (toLeft) left else right) == 1
            val colors = MaterialTheme.colorScheme
            val background = when {
                delete -> if (ready) colors.error else colors.errorContainer
                else -> if (ready) colors.primary else colors.primaryContainer
            }
            val ink = when {
                delete -> if (ready) colors.onError else colors.onErrorContainer
                else -> if (ready) colors.onPrimary else colors.onPrimaryContainer
            }
            Box(Modifier.matchParentSize().background(background).padding(horizontal = 12.dp)) {
                Row(Modifier.align(if (toLeft) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(painterResource(if (delete) R.drawable.ex_symbol_trash else R.drawable.ex_symbol_event),
                        contentDescription = if (delete) featureLabel("Delete", "Удалить")
                            else featureLabel("Today", "Сегодня"), tint = ink)
                    Icon(painterResource(R.drawable.ex_symbol_back), null,
                        Modifier.rotate(if (toLeft) 0f else 180f), tint = ink)
                }
            }
        }
        Box(Modifier.graphicsLayer { translationX = visual }) { card() }
    }
}
