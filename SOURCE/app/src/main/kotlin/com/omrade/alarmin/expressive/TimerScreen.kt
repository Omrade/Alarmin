package com.omrade.alarmin.expressive

import android.app.NotificationManager
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.omrade.alarmin.PlatformAlarm
import com.omrade.alarmin.R
import com.omrade.alarmin.clock.TimerEngine
import com.omrade.alarmin.clock.TimerMath
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
internal fun TimerScreen() {
    val context = LocalContext.current.applicationContext
    val classic = LocalClassicClock.current
    var state by remember { mutableStateOf(TimerEngine.read(context)) }
    var visible by remember { mutableStateOf(false) }
    var exact by remember { mutableStateOf(true) }
    var notify by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LifecycleStartEffect(context) {
        TimerEngine.restore(context, null)
        val prefs = TimerEngine.prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            // On pre-R Android, clear() does not report removed keys. Reset also writes duration.
            if (key == null || key == "phase" || key == "token" || key == "duration") {
                state = TimerEngine.read(context)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        state = TimerEngine.read(context)
        exact = PlatformAlarm.exactAllowed(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        notify = manager.areNotificationsEnabled() &&
            manager.getNotificationChannel("timer_signal")?.importance != NotificationManager.IMPORTANCE_NONE
        visible = true
        onStopOrDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            visible = false
        }
    }
    val current = state
    val running = current.phase == TimerEngine.RUNNING
    val idle = current.phase == TimerEngine.IDLE
    val finished = current.phase == TimerEngine.FINISHED
    // Android owns the deadline. The display wakes only at visible whole-second boundaries.
    LaunchedEffect(visible, current.token, current.phase) {
        if (visible && running) {
            while (visible && state.token == current.token && state.phase == TimerEngine.RUNNING) {
                val left = state.left
                if (left <= 0L) {
                    TimerEngine.expire(context, current.token)
                    state = TimerEngine.read(context)
                    break
                }
                delay((left - 1) % 1000 + 1)
                state = TimerEngine.read(context)
            }
        }
    }
    fun result(saved: Boolean) {
        state = TimerEngine.read(context)
        failed = !saved && state.phase != TimerEngine.FINISHED
    }

    val buttonShape = if (classic) MaterialTheme.shapes.small else ButtonDefaults.shape
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
        if (idle) {
            TimerInput(current.duration) { result(TimerEngine.start(context, it)) }
        } else {
            TimerDisplay(current)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!finished) {
                    OutlinedButton(onClick = { result(TimerEngine.reset(context, current.token)) },
                        shape = buttonShape, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.timer_reset))
                    }
                }
                Button(onClick = {
                    result(when {
                        finished -> TimerEngine.reset(context, current.token)
                        running -> TimerEngine.pause(context)
                        else -> TimerEngine.resume(context)
                    })
                }, shape = buttonShape, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(when {
                        finished -> R.string.timer_stop
                        running -> R.string.timer_pause
                        else -> R.string.timer_resume
                    }))
                }
            }
        }
        if (failed) TimerMessage(R.string.timer_error)
        if (!finished && (!exact || (running && !current.exact))) TimerMessage(R.string.timer_inexact)
        if (!finished && !notify) TimerMessage(R.string.timer_no_notification)
    }
}

@Composable
private fun TimerMessage(id: Int) {
    Text(stringResource(id), Modifier.widthIn(max = 440.dp), textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun TimerInput(lastDuration: Long, start: (Long) -> Unit) {
    val focus = LocalFocusManager.current
    val classic = LocalClassicClock.current
    fun initial(value: Long) = value.toString().padStart(2, '0')
    val duration = lastDuration / 1000
    var hours by rememberSaveable(lastDuration) { mutableStateOf(initial(duration / 3600)) }
    var minutes by rememberSaveable(lastDuration) { mutableStateOf(initial(duration / 60 % 60)) }
    var seconds by rememberSaveable(lastDuration) { mutableStateOf(initial(duration % 60)) }
    val h = hours.toIntOrNull() ?: 0
    val m = minutes.toIntOrNull() ?: 0
    val s = seconds.toIntOrNull() ?: 0
    val valid = h < 100 && m < 60 && s < 60
    val millis = (h * 3600 + m * 60 + s) * 1000L
    // Keep the last complete preview while a digit is pending. Start explicitly accepts
    // a valid single digit, just like moving focus to another field.
    var preview by rememberSaveable(lastDuration) { mutableLongStateOf(lastDuration) }
    val complete = valid && hours.length == 2 && minutes.length == 2 && seconds.length == 2
    if (complete) SideEffect { preview = millis }
    ChronoReadout(if (complete) millis else preview, countdown = true)
    Text(stringResource(R.string.timer_duration), style = MaterialTheme.typography.titleLarge)
    Row(Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(if (classic) 6.dp else 10.dp)) {
        TimerField(hours, R.string.timer_hours, false) { hours = it }
        TimerField(minutes, R.string.timer_minutes, m >= 60) { minutes = it }
        TimerField(seconds, R.string.timer_seconds, s >= 60, done = true) { seconds = it }
    }
    if (!valid) TimerMessage(R.string.timer_invalid)
    Button(enabled = valid && millis > 0, onClick = {
        focus.clearFocus()
        start(millis)
    }, modifier = Modifier.widthIn(min = 156.dp).heightIn(min = 52.dp),
        shape = if (classic) MaterialTheme.shapes.small else ButtonDefaults.shape) {
        Text(stringResource(R.string.timer_start))
    }
}

@Composable
private fun RowScope.TimerField(value: String, unit: Int, invalid: Boolean, done: Boolean = false,
                                update: (String) -> Unit) {
    val classic = LocalClassicClock.current
    val label = stringResource(unit)
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val style = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center)
        DurationDigits(value, maximum = 99, clockPart = true, isError = invalid,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            shape = if (classic) MaterialTheme.shapes.small else MaterialTheme.shapes.extraLarge,
            textStyle = style, imeAction = if (done) ImeAction.Done else ImeAction.Next,
            onChange = update)
        Text(label, Modifier.clearAndSetSemantics {}, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun TimerDisplay(state: TimerEngine.State) {
    val classic = LocalClassicClock.current
    val left = TimerMath.seconds(state.left)
    val h = left / 3600
    val m = left / 60 % 60
    val s = left % 60
    val display = String.format(Locale.ROOT, "%02d:%02d:%02d", h, m, s)
    val spoken = stringResource(R.string.timer_reading, h, m, s)
    val progress = (state.left.toFloat() / state.duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    val title = when (state.phase) {
        TimerEngine.PAUSED -> R.string.timer_paused
        TimerEngine.FINISHED -> R.string.timer_finished
        else -> R.string.timer_remaining
    }
    Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
    val custom = LocalChronoStyle.current != 0
    ChronoReadout(state.left, countdown = true)
    BoxWithConstraints(Modifier.widthIn(max = if (custom) 188.dp else if (classic) 400.dp else 268.dp).fillMaxWidth(),
        contentAlignment = Alignment.Center) {
        if (!classic && !custom) {
            CircularProgressIndicator(progress = { progress }, Modifier.fillMaxWidth().aspectRatio(1f),
                strokeWidth = 10.dp, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
        }
        val scale = if (classic) 5f else 6f
        val size = with(LocalDensity.current) { (maxWidth / scale).toSp().value.coerceAtMost(64f) }
        Text(display, Modifier.clearAndSetSemantics { contentDescription = spoken },
            style = MaterialTheme.typography.displaySmall.copy(fontSize = size.sp,
                lineHeight = (size * 1.24f).sp, fontFeatureSettings = "tnum"), maxLines = 1)
    }
    if (classic || custom) {
        LinearProgressIndicator(progress = { progress }, Modifier.widthIn(max = 400.dp).fillMaxWidth())
    }
}
