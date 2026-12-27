package com.omrade.alarmin.expressive

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omrade.alarmin.alarms.MinuteRotation
import java.text.DateFormatSymbols
import java.text.NumberFormat
import kotlin.math.*

/** A Material clock face for the alarm editor. The keyboard and dial share the same draft. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlarmClockFace(state: TimePickerState, wide: Boolean, room: Dp) {
    var hours by rememberSaveable { mutableStateOf(true) }
    val locale = LocalConfiguration.current.locales[0]
    val digits = remember(locale) { NumberFormat.getIntegerInstance(locale).apply { minimumIntegerDigits = 2 } }
    val short = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val period = remember(locale) { DateFormatSymbols(locale).amPmStrings }
    val full = state.is24hour
    val fraction = remember { mutableFloatStateOf(0f) }
    val current = if (hours) state.hour else state.minute
    val palette = MaterialTheme.colorScheme
    val dial = palette.surfaceContainerHighest
    val hand = palette.primary
    val fieldName = if (hours) tr("Hours", "Часы") else tr("Minutes", "Минуты")
    fun choose(value: Int) {
        if (hours) {
            state.hour = if (full) value else value % 12 + state.hour / 12 * 12
            hours = false
        } else state.minute = value
    }
    val numbers: @Composable () -> Unit = {
        val field: @Composable (Boolean) -> Unit = { hour ->
            val selected = hours == hour
            val bg by animateColorAsState(if (selected) palette.primaryContainer else dial)
            val text = digits.format(when {
                !hour -> state.minute
                full -> state.hour
                else -> (state.hour + 11) % 12 + 1
            })
            val label = if (hour) tr("Hours", "Часы") else tr("Minutes", "Минуты")
            Box(
                Modifier.size(52.dp, 48.dp).selectable(selected, role = Role.Button) { hours = hour }
                    .semantics { contentDescription = "$label, $text" }
                    .padding(vertical = 5.dp).background(bg, MaterialTheme.shapes.medium),
                contentAlignment = Alignment.Center,
            ) {
                Text(text, color = if (selected) palette.onPrimaryContainer else palette.onSurface,
                    style = MaterialTheme.typography.titleLarge)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.Center, modifier = Modifier.widthIn(max = if (wide) 138.dp else 250.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                field(true)
                Text(":", Modifier.padding(horizontal = 3.dp), style = MaterialTheme.typography.titleLarge)
                field(false)
            }
            if (!full) TextButton(onClick = { state.hour = (state.hour + 12) % 24 }) {
                Text(period[state.hour / 12])
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val diameter = if (wide) minOf(maxWidth - 160.dp, room).coerceIn(178.dp, 312.dp)
            else minOf(maxWidth, (room - 60.dp).coerceAtLeast(226.dp), 312.dp)
        val inner = hours && full && (current == 0 || current > 12)
        val steps = if (hours) 12 else 60
        val face: @Composable () -> Unit = {
            Box(
                Modifier.size(diameter).background(dial, CircleShape)
                    .semantics { contentDescription = fieldName }
                    .pointerInput(hours, full) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val start = state.hour * 60 + state.minute
                            val rotation = MinuteRotation(viewConfiguration.touchSlop.toDouble())
                            fun mark(pos: Offset): Boolean {
                                val v = pos - center
                                val radius = v.getDistance() / size.width
                                if (radius < .105f) {
                                    rotation.reset()
                                    fraction.floatValue = 0f
                                    return false
                                }
                                if (!hours) {
                                    val time = rotation.sample(state.hour * 60 + state.minute, v.x.toDouble(), v.y.toDouble())
                                    state.hour = time / 60
                                    state.minute = time % 60
                                    fraction.floatValue = rotation.fraction()
                                    return true
                                }
                                val angle = atan2(v.x.toDouble(), -v.y.toDouble())
                                val step = ((angle * steps / (2 * PI)).roundToInt() + steps) % steps
                                val high = if (full) radius < .326f else state.hour >= 12
                                state.hour = when {
                                    !full -> step + (if (high) 12 else 0)
                                    step == 0 -> if (high) 0 else 12
                                    high -> step + 12
                                    else -> step
                                }
                                return true
                            }
                            if ((down.position - center).getDistance() > size.width * .51f) return@awaitEachGesture
                            var valid = mark(down.position)
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                val pointer = event.changes.firstOrNull { it.id == down.id }
                                if (pointer == null || pointer.isConsumed || event.changes.size > 1) {
                                    state.hour = start / 60
                                    state.minute = start % 60
                                    fraction.floatValue = 0f
                                    break
                                }
                                if (!hours) for (sample in pointer.historical) mark(sample.position)
                                valid = mark(pointer.position) || valid
                                pointer.consume()
                                if (!pointer.pressed) {
                                    fraction.floatValue = 0f
                                    if (valid && hours) hours = false
                                    break
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val offset = if (hours) 0f else fraction.floatValue
                    val angle = (current + offset) * 2 * PI / steps
                    if (!hours) {
                        val h = (state.hour * 60 + state.minute + offset) * PI / 360
                        val tip = center + Offset(sin(h).toFloat(), -cos(h).toFloat()) * (size.width * .224f)
                        drawLine(palette.secondary, center, tip, 4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                    val length = size.width * if (inner) .245f else .404f
                    val end = center + Offset(sin(angle).toFloat(), -cos(angle).toFloat()) * length
                    drawLine(hand, center, end, 2.dp.toPx())
                    drawCircle(hand, 4.dp.toPx(), center)
                    drawCircle(hand, size.width * .069f, end)
                }
                val scale = (diameter.value / 285f).coerceIn(.73f, 1.05f)
                repeat(if (hours && full) 24 else 12) { index ->
                    val inside = index >= 12
                    val tick = index % 12
                    val value = when {
                        !hours -> tick * 5
                        inside -> if (tick == 0) 0 else tick + 12
                        tick == 0 -> 12
                        else -> tick
                    }
                    val label = if (!hours || value == 0) digits.format(value) else short.format(value)
                    val selected = if (hours && !full) current % 12 == tick else value == current
                    val angle = tick * PI / 6
                    val distance = diameter * if (inside) .245f else .404f
                    Box(
                        Modifier.absoluteOffset(distance * sin(angle).toFloat(), distance * -cos(angle).toFloat())
                            .size(diameter * if (inside) .125f else .155f)
                            .semantics {
                                role = Role.Button
                                contentDescription = "$label, $fieldName"
                                this.selected = selected
                                onClick { choose(value); true }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        // Retain every accessibility target while the moving value covers a printed tick.
                        if (hours || abs((value - current + 90) % 60 - 30) >= 3) {
                            Text(label, maxLines = 1, softWrap = false, fontSize = ((if (inside) 14 else 17) * scale).sp,
                                lineHeight = (19 * scale).sp,
                                color = if (selected) palette.onPrimary else if (inside) palette.onSurfaceVariant else palette.onSurface)
                        }
                    }
                }
                if (!hours) {
                    Text(digits.format(current),
                        Modifier.absoluteOffset {
                            val angle = (current + fraction.floatValue) * PI / 30
                            val radius = diameter.toPx() * .404f
                            IntOffset((sin(angle)*radius).roundToInt(), (-cos(angle)*radius).roundToInt())
                        }.clearAndSetSemantics { },
                        fontSize = (17 * scale).sp, lineHeight = (19 * scale).sp, color = palette.onPrimary)
                }
            }
        }
        if (wide) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            face()
            numbers()
        } else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            face()
            numbers()
        }
    }
}
