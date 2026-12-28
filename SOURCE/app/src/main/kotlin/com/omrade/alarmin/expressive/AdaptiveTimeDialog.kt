package com.omrade.alarmin.expressive

import android.text.format.DateFormat
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import com.omrade.alarmin.alarms.AlarmTimeWheels
import com.omrade.alarmin.alarms.AnalogAlarmPicker
import androidx.compose.ui.res.painterResource
import com.omrade.alarmin.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdaptiveTimeDialog(
    minute: Int,
    title: String,
    confirmLabel: String,
    allowInput: Boolean = true,
    alarmActions: Boolean = false,
    wheel: Boolean = false,
    dialStyle: Int = 0,
    onDismiss: () -> Unit,
    onSet: (Int) -> Unit,
) {
    // Material saves the hour, minute and selected field. Keep them above the resizing layout.
    val state = rememberTimePickerState(minute / 60, minute % 60, DateFormat.is24HourFormat(LocalContext.current))
    var numeric by rememberSaveable { mutableStateOf(false) }
    var analogMinutes by rememberSaveable { mutableStateOf(false) }
    val toggle: @Composable () -> Unit = {
        if (allowInput) TextButton(onClick = { numeric = !numeric }) {
            Text(when {
                !numeric -> tr("Type a time", "Ввести время")
                wheel -> tr("Wheel", "Колесо")
                else -> tr("Clock face", "Циферблат")
            })
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
            BoxWithConstraints(Modifier.safeDrawingPadding().then(if (alarmActions) Modifier.imePadding() else Modifier), contentAlignment = Alignment.Center) {
                val density = LocalDensity.current
                // M3 1.5 lays out 216 dp of fields, a 36 dp gap and a 200, 238 or 256 dp dial.
                // Its dial picks a fixed diameter from the height constraint alone. Limit that
                // constraint to the largest diameter that fits BOTH dimensions after insets.
                val wide = maxWidth >= 476.dp && (maxWidth > maxHeight || maxHeight < 600.dp)
                val width = if (wide) minOf(if (wheel) 480.dp else 556.dp, maxWidth - 8.dp)
                    else (maxWidth - 16.dp).coerceIn(0.dp, 360.dp)
                val labelHeight = with(density) { MaterialTheme.typography.labelLarge.lineHeight.toDp() }
                val dialRoom = maxHeight - maxOf(48.dp, labelHeight + 16.dp) - if (alarmActions) 66.dp else 16.dp
                val pickerHeight = when {
                    width >= 536.dp && dialRoom >= 258.dp -> 400.dp
                    width >= 518.dp && dialRoom >= 240.dp -> 340.dp
                    else -> 300.dp
                }
                val compact = wide || maxHeight < 620.dp
                val side = when {
                    wide -> if (width >= 506.dp) 12.dp else 6.dp
                    else -> ((width - 280.dp) / 2).coerceIn(0.dp, 24.dp)
                }
                val inlineTitle = !alarmActions && wide && !numeric && !wheel && dialStyle == 0
                Surface(
                    modifier = Modifier.width(width).then(predictiveBackModifier(onDismiss)),
                    shape = AlertDialogDefaults.shape,
                    color = AlertDialogDefaults.containerColor,
                    tonalElevation = AlertDialogDefaults.TonalElevation,
                ) {
                    // Scroll only when the entire control physically cannot fit, e.g. split
                    // screen or a keyboard covering a short window. Never crop the dial.
                    Column(
                        (if (alarmActions) Modifier else Modifier.verticalScroll(rememberScrollState())).padding(
                            horizontal = if (alarmActions) maxOf(12.dp, side) else side,
                            vertical = if (alarmActions) (if (compact) 6.dp else 16.dp)
                                else (if (compact) 8.dp else 24.dp),
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (alarmActions) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(title, Modifier.weight(1f).semantics { heading() },
                                    style = if (compact) MaterialTheme.typography.titleMedium
                                        else MaterialTheme.typography.titleLarge)
                                if (allowInput) IconButton(
                                    onClick = { numeric = !numeric },
                                    enabled = !numeric || state.isInputValid,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        painterResource(when {
                                            !numeric -> R.drawable.ex_symbol_keyboard
                                            wheel -> R.drawable.ex_symbol_wheels
                                            else -> R.drawable.ex_symbol_alarm
                                        }),
                                        when {
                                            !numeric -> tr("Type a time", "Ввести время")
                                            wheel -> tr("Wheel", "Колесо")
                                            else -> tr("Clock face", "Циферблат")
                                        },
                                    )
                                }
                            }
                        } else if (!inlineTitle) Text(
                            title, Modifier.fillMaxWidth().padding(bottom = if (compact) 8.dp else 16.dp)
                                .semantics { heading() },
                            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                        )
                        val content = if (alarmActions) Modifier.weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()) else Modifier
                        Column(content, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(if (width < 280.dp) Modifier.horizontalScroll(rememberScrollState()) else Modifier) {
                                // Bound the text only inside M3's fixed slots. The actions and
                                // separate portrait heading keep the user's full text size.
                                CompositionLocalProvider(
                                    LocalDensity provides Density(density.density, minOf(density.fontScale, 1.15f)),
                                ) {
                                    when {
                                        numeric -> TimeInput(state)
                                        wheel -> key(MaterialTheme.colorScheme) {
                                            val colors = MaterialTheme.colorScheme
                                            AndroidView(factory = { context ->
                                                AlarmTimeWheels(context, state.is24hour,
                                                    colors.onPrimaryContainer.toArgb(), colors.onSurfaceVariant.toArgb(),
                                                    colors.primaryContainer.toArgb()).apply {
                                                    setTimeMinutes(state.hour * 60 + state.minute)
                                                    setOnTimeChangedListener { total ->
                                                        state.hour = total / 60
                                                        state.minute = total % 60
                                                    }
                                                }
                                            })
                                        }
                                        dialStyle != 0 -> key(MaterialTheme.colorScheme) {
                                            val colors = MaterialTheme.colorScheme
                                            AndroidView(modifier = if (wide) Modifier.heightIn(max = dialRoom.coerceAtLeast(184.dp))
                                                else Modifier, factory = { context ->
                                                AnalogAlarmPicker(context, state.is24hour, dialStyle, true,
                                                    colors.surfaceContainerHigh.toArgb(), colors.onSurface.toArgb(),
                                                    colors.tertiary.toArgb(), colors.primary.toArgb(),
                                                    colors.primaryContainer.toArgb(), colors.onPrimaryContainer.toArgb(),
                                                    colors.onSurface.toArgb()).apply {
                                                    selectMinutes(analogMinutes)
                                                    setOnSelectionChangedListener { analogMinutes = it }
                                                    setTimeMinutes(state.hour * 60 + state.minute)
                                                    setOnTimeChangedListener { total ->
                                                        state.hour = total / 60
                                                        state.minute = total % 60
                                                    }
                                                }
                                            })
                                        }
                                        alarmActions -> AlarmClockFace(state, wide, dialRoom)
                                        wide -> TimePicker(state, Modifier.heightIn(max = pickerHeight),
                                            layoutType = TimePickerLayoutType.Horizontal)
                                        else -> TimePicker(state, layoutType = TimePickerLayoutType.Vertical)
                                    }
                                    // The landscape picker reserves at least 33 dp above the fields
                                    // even with the AM/PM control and the smallest clock.
                                    if (inlineTitle) Text(
                                        title, Modifier.width(216.dp).semantics { heading() },
                                        textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                }
                            }
                        }
                        if (alarmActions) {
                            Row(
                                Modifier.fillMaxWidth().padding(top = if (compact) 2.dp else 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                TextButton(onClick = onDismiss) { Text(tr("Cancel", "Отмена")) }
                                FilledIconButton(
                                    onClick = { onSet(state.hour * 60 + state.minute) },
                                    enabled = !numeric || state.isInputValid,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(painterResource(R.drawable.ex_symbol_done), confirmLabel)
                                }
                            }
                        } else {
                            if (!wide) toggle()
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                            ) {
                                if (wide && allowInput) {
                                    if (density.fontScale > 1.5f) TimePickerDialogDefaults.DisplayModeToggle(
                                        onDisplayModeChange = { numeric = !numeric },
                                        displayMode = if (numeric) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker,
                                    ) else toggle()
                                    Spacer(Modifier.weight(1f))
                                }
                                TextButton(onClick = onDismiss) { Text(tr("Cancel", "Отмена")) }
                                TextButton(
                                    enabled = !numeric || state.isInputValid,
                                    onClick = { onSet(state.hour * 60 + state.minute) },
                                ) { Text(confirmLabel) }
                            }
                        }
                    }
                }
            }
        }
    }
}
