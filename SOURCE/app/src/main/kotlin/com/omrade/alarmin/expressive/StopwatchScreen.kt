package com.omrade.alarmin.expressive

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.omrade.alarmin.R
import com.omrade.alarmin.clock.ClockWidgetProvider
import com.omrade.alarmin.clock.Stopwatch
import com.omrade.alarmin.clock.Stopwatch.Command
import com.omrade.alarmin.clock.StopwatchOptions
import com.omrade.alarmin.clock.StopwatchSession
import kotlinx.coroutines.delay

/** The on-screen ticker only requests a repaint. Start, lap and pause sample the clock independently. */
@Composable
internal fun StopwatchScreen() {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("alarmin_stopwatch", Context.MODE_PRIVATE) }
    val boot = remember(context) {
        try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        } catch (_: SecurityException) {
            -1
        }
    }
    fun read() = Stopwatch.restore(preferences.getString("state", null), SystemClock.elapsedRealtime(), boot)
    var watch by remember(preferences) { mutableStateOf(read()) }
    var visible by remember { mutableStateOf(false) }
    val options = remember(context) { StopwatchOptions(context) }
    var digits by remember(options) { mutableStateOf(options.digits()) }
    fun save(next: Stopwatch) {
        if (next === watch) return
        val newRun = watch.isEmpty && next.isRunning
        watch = next
        StopwatchSession.store(preferences, next, newRun)
        ClockWidgetProvider.refreshTool(context, ClockWidgetProvider.WATCH)
    }
    fun perform(command: Command) {
        save(watch.execute(command, SystemClock.elapsedRealtime(), boot))
    }
    StopwatchKeyHandler(options) { button ->
        options.resolve(watch, button)?.let(::perform)
    }
    LifecycleStartEffect(preferences) {
        watch = read()
        digits = options.digits()
        visible = true
        onStopOrDispose {
            visible = false
            // Preserve a last known total for a reboot. Never overwrite a newer run in another window.
            if (watch.isRunning && preferences.getString("state", null) == watch.encode()) {
                save(watch.checkpoint(SystemClock.elapsedRealtime()))
            }
        }
    }

    val list = rememberLazyListState()
    val count = watch.lapCount()
    LaunchedEffect(count) { list.scrollToItem(0) }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val panelHeight = (maxHeight * 0.29f).coerceIn(100.dp, 224.dp)
        Column(Modifier.widthIn(max = 640.dp).fillMaxHeight().padding(horizontal = 16.dp, vertical = 10.dp)) {
            LazyColumn(Modifier.weight(1f), state = list) {
                item {
                    val showDigits = digits || LocalChronoStyle.current == 0
                    val panel = Modifier.fillMaxWidth()
                    StopwatchReadout(watch, visible, showDigits,
                        if (showDigits) panel.heightIn(min = panelHeight) else panel)
                }
                if (count > 0) {
                    item { LapHeading() }
                    items(count, key = { count - it }) { position ->
                        val index = count - position - 1
                        LapResult(index + 1, watch.lapDuration(index), watch.lapTotal(index))
                    }
                }
            }
            StopwatchControls(watch, ::perform)
        }
    }
}

@Composable
private fun StopwatchReadout(watch: Stopwatch, visible: Boolean, showDigits: Boolean, modifier: Modifier) {
    var elapsed by remember(watch, visible) { mutableLongStateOf(watch.elapsedAt(SystemClock.elapsedRealtime())) }
    LaunchedEffect(watch, visible) {
        if (watch.isRunning && visible) {
            while (true) {
                elapsed = watch.elapsedAt(SystemClock.elapsedRealtime())
                delay(33)
            }
        }
    }
    val classic = LocalClassicClock.current
    val colors = MaterialTheme.colorScheme
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge,
        color = if (classic) colors.surfaceVariant else colors.primaryContainer,
        contentColor = if (classic) colors.onSurfaceVariant else colors.onPrimaryContainer) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
            val time = Stopwatch.time(elapsed)
            val title = stringResource(R.string.stopwatch_total)
            Text(title, style = MaterialTheme.typography.titleMedium,
                modifier = if (showDigits) Modifier else Modifier.clearAndSetSemantics {
                    contentDescription = "$title $time"
                })
            ChronoReadout(elapsed, countdown = false)
            if (showDigits) {
                val limit = if (LocalChronoStyle.current == 0) 640.dp else 212.dp
                StopwatchDigits(time, Modifier.widthIn(max = limit).fillMaxWidth(), big = true)
            }
        }
    }
}

@Composable
private fun StopwatchDigits(time: String, modifier: Modifier, big: Boolean = false) {
    val classic = LocalClassicClock.current
    BoxWithConstraints(modifier, contentAlignment = if (big) Alignment.Center else Alignment.CenterEnd) {
        // Fit full hours and milliseconds, including after an unusually long run or a font-scale change.
        val fitting = with(LocalDensity.current) { (maxWidth / (time.length * 0.65f)).toSp() }
        val size = fitting.value.coerceAtMost(if (big) 80f else 18f).sp
        Text(time, maxLines = 1, fontSize = size, lineHeight = size * 1.2f,
            fontWeight = if (big && !classic) FontWeight.Bold else FontWeight.Medium,
            fontFamily = if (classic) FontFamily.Monospace else FontFamily.Default,
            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum", letterSpacing = 0.sp))
    }
}

@Composable
private fun StopwatchControls(watch: Stopwatch, perform: (Command) -> Unit) {
    val shape = if (LocalClassicClock.current) MaterialTheme.shapes.small else CircleShape
    val primary = when (watch.phase()) {
        Stopwatch.Phase.RUNNING -> Command.PAUSE
        Stopwatch.Phase.READY -> Command.START
        Stopwatch.Phase.PAUSED -> Command.RESUME
    }
    val start = when (primary) {
        Command.PAUSE -> R.string.stopwatch_pause
        Command.START -> R.string.stopwatch_start
        else -> R.string.stopwatch_resume
    }
    val secondary = if (watch.isRunning) Command.LAP else Command.RESET
    val other = if (watch.isRunning) R.string.stopwatch_lap else R.string.stopwatch_reset
    val padding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        val actions: @Composable (Modifier) -> Unit = { modifier ->
            OutlinedButton(onClick = { perform(secondary) }, modifier = modifier.heightIn(min = 56.dp),
                enabled = !watch.isEmpty, shape = shape, contentPadding = padding) {
                Text(stringResource(other), textAlign = TextAlign.Center)
            }
            Button(onClick = { perform(primary) }, modifier = modifier.heightIn(min = 56.dp), shape = shape, contentPadding = padding) {
                Text(stringResource(start), textAlign = TextAlign.Center)
            }
        }
        if (maxWidth < 224.dp * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { actions(Modifier.fillMaxWidth()) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { actions(Modifier.weight(1f)) }
        }
    }
}

@Composable
internal fun LapHeading() {
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        val style = MaterialTheme.typography.labelLarge
        Text(stringResource(R.string.stopwatch_lap), Modifier.weight(0.52f), style = style)
        Text(stringResource(R.string.stopwatch_split), Modifier.weight(1f), style = style, textAlign = TextAlign.End)
        Text(stringResource(R.string.stopwatch_total), Modifier.weight(1f), style = style, textAlign = TextAlign.End)
    }
}

@Composable
internal fun LapResult(number: Int, duration: Long, total: Long) {
    val split = Stopwatch.time(duration)
    val overall = Stopwatch.time(total)
    val caption = stringResource(R.string.stopwatch_result, number, split, overall)
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp).clearAndSetSemantics { contentDescription = caption },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(number.toString(), Modifier.weight(0.52f), style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        StopwatchDigits(split, Modifier.weight(1f))
        StopwatchDigits(overall, Modifier.weight(1f))
    }
}
