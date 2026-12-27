package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.omrade.alarmin.AlarmVibrationPattern as Motor
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal data class Rhythm(val pattern: String, val strength: Int, val ramp: Int) {
    fun problem(): String? = when {
        Motor.validate(pattern) == null -> tr(
            "Use non-negative milliseconds separated by spaces or commas. Include at least one pulse. Up to 512 values and one hour.",
            "Укажите миллисекунды без знака через пробел или запятую. Нужен хотя бы один импульс. Предел — 512 чисел и один час.")
        ramp > 0 && !Motor.canRamp(pattern, ramp) -> tr(
            "For this rhythm, shorten the fade or set it to zero.",
            "Для этого ритма сократите нарастание или установите 0.")
        else -> null
    }
}

// One editor owns a finite test at a time. Never use Vibrator.cancel() here. The
// audio service can take ownership at any point, including while a button is held.
private class Audition(private val context: Context) {
    val available = Motor.hasVibrator(context)
    val adjustable = available && Motor.hasAmplitude(context)
    var until by mutableLongStateOf(0L)
        private set
    var failed by mutableStateOf(false)
        private set

    fun stop() {
        if (until != 0L) Motor.stopPreview()
        until = 0L
        failed = false
    }

    fun toggle(rhythm: Rhythm) {
        if (until != 0L) return stop()
        val ms = Motor.preview(context, rhythm.pattern, rhythm.strength, rhythm.ramp)
        failed = ms <= 0L
        if (!failed) until = SystemClock.uptimeMillis() + ms
    }
}

@Composable
private fun rememberAudition(): Audition {
    val context = LocalContext.current.applicationContext
    val test = remember(context) { Audition(context) }
    LifecycleResumeEffect(test, LocalScreenBackEnabled.current) {
        onPauseOrDispose { test.stop() }
    }
    val end = test.until
    LaunchedEffect(end) {
        if (end != 0L) {
            delay((end - SystemClock.uptimeMillis()).coerceAtLeast(0L))
            if (test.until == end) test.stop()
        }
    }
    return test
}

@Composable
private fun PreviewButton(rhythm: Rhythm, test: Audition, enabled: Boolean, short: Boolean = false) {
    val stop = test.until != 0L
    FilledTonalButton(onClick = { test.toggle(rhythm) }, enabled = stop || (enabled && test.available)) {
        if (!stop) Icon(painterResource(R.drawable.ex_symbol_play), null, Modifier.padding(end = 6.dp))
        Text(when {
            stop -> tr("Stop preview", "Остановить проверку")
            short -> tr("Preview", "Проверить")
            else -> tr("Test vibration", "Проверить вибрацию")
        })
    }
}

@Composable
private fun TestFailure(test: Audition) {
    if (test.failed) Text(tr("Vibration is busy or unavailable.", "Вибрация занята или недоступна."),
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun VibrationPanel(rhythm: Rhythm, enabled: Boolean, change: (Rhythm) -> Unit, composeRhythm: () -> Unit) {
    val test = rememberAudition()
    val focus = LocalFocusManager.current
    val values = remember(rhythm.pattern) { Motor.validate(rhythm.pattern) }
    val problem = remember(rhythm) { rhythm.problem() }
    val update = { value: Rhythm -> test.stop(); change(value) }
    OutlinedTextField(
        rhythm.pattern,
        { if (it.length <= 8192) update(rhythm.copy(pattern = it)) },
        label = { Text(tr("Vibration pattern", "Рисунок вибрации")) },
        placeholder = { Text(Motor.standard()) },
        enabled = enabled, modifier = Modifier.fillMaxWidth(), maxLines = 4,
        isError = values == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
    )
    if (values == null && problem != null) Problem(problem)
    Text(tr("Pause, pulse, pause, pulse in ms. For example, 0 300 200 300 gives two 300 ms pulses 200 ms apart. The alarm repeats the pattern. Leave blank for the default.",
        "Пауза, импульс, пауза, импульс в мс. Например, 0 300 200 300 — два импульса по 300 мс с паузой 200 мс. Рисунок повторяется. Пустое поле включает стандартный ритм."),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (values != null) Waveform(values, live = false)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledTonalButton(onClick = {
            test.stop()
            focus.clearFocus()
            composeRhythm()
        }, enabled = enabled) { Text(tr("Make a rhythm", "Создать свой ритм")) }
        TextButton(onClick = { update(rhythm.copy(pattern = Motor.standard())) }, enabled = enabled) {
            Text(tr("Restore pattern", "Стандартный рисунок"))
        }
        PreviewButton(rhythm, test, enabled && problem == null)
    }
    TestFailure(test)
    HorizontalDivider()
    Strength(rhythm, test, enabled, update)
}

@Composable
private fun Problem(problem: String) {
    Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Strength(rhythm: Rhythm, test: Audition, enabled: Boolean, change: (Rhythm) -> Unit) {
    val problem = remember(rhythm) { rhythm.problem() }
    if (!test.adjustable) {
        Text(if (!test.available) tr("This device has no vibrator.", "На устройстве нет вибромотора.")
            else tr("This device supports custom rhythms, but not vibration strength or fade-in.",
                "Регулировка силы и нарастание вибрации не поддерживаются этим устройством. Свой ритм доступен."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // A backup made elsewhere may already contain a ramp. Keep it when
        // possible, but don't trap the user behind an unavailable setting.
        if (problem != null && rhythm.ramp > 0 && Motor.validate(rhythm.pattern) != null) {
            Problem(problem)
            TextButton(onClick = { change(rhythm.copy(ramp = 0)) }, enabled = enabled) {
                Text(tr("Turn off fade-in", "Отключить нарастание"))
            }
        }
        return
    }
    val strength = tr("Vibration strength", "Сила вибрации")
    val system = tr("Default", "По умолчанию")
    val custom = rhythm.strength != 0
    Text(strength + " · " + if (custom) "${rhythm.strength}%" else system, style = MaterialTheme.typography.titleMedium)
    Slider(rhythm.strength.toFloat(), { value ->
        val percent = value.roundToInt()
        change(rhythm.copy(strength = percent, ramp = if (percent == 0) 0 else rhythm.ramp))
    }, valueRange = 0f..100f, steps = 99, enabled = enabled,
        modifier = Modifier.semantics { contentDescription = strength })
    TextButton(onClick = { change(rhythm.copy(strength = 0, ramp = 0)) }, enabled = enabled && custom) {
        Text(tr("Use system strength", "Системная сила вибрации"))
    }
    // A separate caption can wrap at large font sizes, unlike a floating label.
    Text(tr("Vibration fade-in (seconds)", "Нарастание вибрации (секунды)"), style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
        if (rhythm.ramp == 0) "" else rhythm.ramp.toString(),
        { raw ->
            if (raw.isEmpty()) change(rhythm.copy(ramp = 0))
            else raw.toIntOrNull()?.takeIf { it in 0..120 }?.let { change(rhythm.copy(ramp = it)) }
        },
        placeholder = { Text(tr("0 · Off", "0 · Выключено")) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = tr("Fade-in time", "Время нарастания") },
        singleLine = true, enabled = enabled && custom,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
    Text(if (!custom) tr("Choose a strength from 1 to 100% to enable fade-in.",
        "Для нарастания выберите силу от 1 до 100%.")
        else tr("0–120 s after the vibration delay. Preview starts immediately and lasts up to 30 s.",
            "От 0 до 120 с после задержки вибрации. Проверка начинается сразу и длится до 30 с."),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (problem != null && Motor.validate(rhythm.pattern) != null) Problem(problem)
    PreviewButton(rhythm, test, enabled && problem == null)
    TestFailure(test)
}

// MotionEvent timestamps are on the same monotonic time base as uptimeMillis.
// A frame refresh only observes this data. It never writes a measured interval.
private const val TAKE_MS = 20_000L
private const val MAX_PULSES = 64

private class Take(initial: LongArray? = null) {
    // null keeps the original unmodified text. Empty means the user cleared it.
    var raw by mutableStateOf(initial)
        private set
    var live by mutableStateOf(false)
        private set
    var waiting by mutableStateOf(false)
        private set
    var down by mutableStateOf(false)
        private set
    private var start = 0L
    private var edge = 0L

    fun clear() {
        finish()
        raw = longArrayOf()
    }

    // Keep the old take intact until the first touch of a new recording.
    fun arm() {
        waiting = true
    }

    private fun elapsed(now: Long) = (now - edge).coerceIn(0L, start + TAKE_MS - edge)

    fun press(at: Long): Long {
        if (down) return 0L
        if (!live) {
            waiting = false
            start = at
            raw = longArrayOf(0L)
            live = true
        } else {
            if (at >= start + TAKE_MS) {
                finish()
                return 0L
            }
            raw = raw!! + elapsed(at)
        }
        edge = at
        down = true
        return start + TAKE_MS - at
    }

    fun lift(at: Long) {
        if (!down) return
        Motor.stopPreview()
        raw = raw!! + elapsed(at).coerceAtLeast(1L)
        edge = at.coerceAtMost(start + TAKE_MS)
        down = false
        if (raw!!.size >= 2 * MAX_PULSES || edge >= start + TAKE_MS) live = false
    }

    fun finish() {
        lift(SystemClock.uptimeMillis())
        live = false
        waiting = false
    }

    fun sample(now: Long): LongArray {
        if (now >= start + TAKE_MS) finish()
        return if (live) raw!! + elapsed(now) else raw!!
    }

    // Only the interval between two actual touches belongs to the saved rhythm.
    // Time spent reaching for Stop is not a recorded pause.
    private fun snapshot(): LongArray = when {
        down -> raw!! + elapsed(SystemClock.uptimeMillis()).coerceAtLeast(1L)
        else -> raw ?: longArrayOf(-1L)
    }

    companion object {
        val saver = Saver<Take, LongArray>(save = { it.snapshot() },
            restore = { Take(it.takeUnless { saved -> saved.firstOrNull() == -1L }) })
    }
}

private fun LongArray.rounded(): LongArray = LongArray(size) { i ->
    val units = (this[i] + 25L) / 50L
    if (i == 0) 0L else units.coerceAtLeast(1L) * 50L
}

@Composable
private fun Waveform(values: LongArray, live: Boolean) {
    val total = values.sum()
    val colors = MaterialTheme.colorScheme
    val unit = tr("ms", "мс")
    val scroll = rememberScrollState()
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (live) tr("Recording", "Запись") else tr("Duration", "Длительность"),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Text("$total $unit", style = MaterialTheme.typography.titleMedium, color = colors.primary)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Expand short pulses on long takes. Clamp the scrollable canvas to
                // a safe physical size even for hand-entered hour-long sequences.
                val min = values.filter { it > 0L }.minOrNull() ?: 1L
                val width = maxOf(maxWidth, minOf((total.toFloat() / min * 3f).dp,
                    with(LocalDensity.current) { 16_000.toDp() }))
                LaunchedEffect(live, width) {
                    if (live) scroll.scrollTo(scroll.maxValue)
                    else scroll.scrollTo(0)
                }
                val desc = tr("Vibration pattern", "Рисунок вибрации") + " · $total $unit"
                Canvas(Modifier.horizontalScroll(scroll).width(width).height(42.dp)
                    .semantics { contentDescription = desc }) {
                    val floor = size.height - 4.dp.toPx()
                    drawLine(colors.outline, Offset(0f, floor), Offset(size.width, floor), 2.dp.toPx())
                    if (total <= 0L) return@Canvas
                    var cursor = 0L
                    for ((index, duration) in values.withIndex()) {
                        val left = cursor.toFloat() / total * size.width
                        cursor += duration
                        if (duration == 0L) continue
                        val w = (cursor.toFloat() / total * size.width - left).coerceAtLeast(1f)
                        if (index % 2 == 1) {
                            val radius = minOf(5.dp.toPx(), w * .25f)
                            drawRoundRect(colors.primary, Offset(left, 4.dp.toPx()),
                                Size(w, floor - 3.dp.toPx()), CornerRadius(radius))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveWaveform(take: Take, values: LongArray) {
    var running by remember { mutableStateOf(longArrayOf()) }
    LaunchedEffect(take.live) {
        while (take.live) {
            running = take.sample(SystemClock.uptimeMillis())
            delay(50L)
        }
    }
    Waveform(if (take.live) running else values, live = take.live)
}

@Composable
private fun RhythmPad(take: Take, strength: Int, test: Audition, compact: Boolean) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current.applicationContext
    val currentStrength by rememberUpdatedState(strength)
    val radius by animateDpAsState(if (take.down) 24.dp else 56.dp, label = "Press")
    val label = tr("Rhythm recording pad", "Площадка записи ритма")
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 92.dp else 142.dp)
            .semantics { contentDescription = label }
            .pointerInput(take, test) {
                try {
                    awaitEachGesture {
                        val first = awaitFirstDown()
                        first.consume()
                        test.stop()
                        val remaining = take.press(first.uptimeMillis)
                        if (remaining > 0L && test.available) Motor.touch(context, currentStrength, remaining)
                        while (true) {
                            val event = awaitPointerEvent()
                            val finger = event.changes.firstOrNull { it.id == first.id }
                            if (finger == null) {
                                take.finish()
                                break
                            }
                            finger.consume()
                            if (!finger.pressed) {
                                take.lift(finger.uptimeMillis)
                                break
                            }
                        }
                    }
                } finally {
                    take.finish()
                }
            },
        shape = RoundedCornerShape(radius),
        color = if (take.down) colors.primary else colors.primaryContainer,
        contentColor = if (take.down) colors.onPrimary else colors.onPrimaryContainer,
    ) {
        Box(Modifier.padding(14.dp), contentAlignment = Alignment.Center) {
            Text(when {
                take.down -> tr("Pulse", "Импульс")
                take.live -> tr("Pause · Tap again", "Пауза · Нажмите снова")
                take.waiting -> tr("Touch to start", "Коснитесь для старта")
                else -> tr("Press and hold", "Нажмите и удерживайте")
            }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
internal fun RhythmEditor(original: Rhythm, cancel: () -> Unit, save: (Rhythm) -> Unit) {
    val take = rememberSaveable(saver = Take.saver) { Take() }
    var strength by rememberSaveable { mutableIntStateOf(original.strength) }
    var ramp by rememberSaveable { mutableIntStateOf(original.ramp) }
    val raw = take.raw
    val current = remember(raw, take.live, strength, ramp, original) {
        Rhythm(if (take.live || raw == null) original.pattern else raw.rounded().joinToString(" "), strength, ramp)
    }
    val values = remember(current.pattern, raw?.size == 0) {
        if (raw?.size == 0) longArrayOf() else Motor.validate(current.pattern) ?: longArrayOf()
    }
    val test = rememberAudition()
    val problem = remember(current) { current.problem() }
    val recording = take.live || take.waiting
    val valid = !recording && values.isNotEmpty() && problem == null
    val density = interfaceDensity()
    LifecycleResumeEffect(take) { onPauseOrDispose { take.finish() } }
    // The host handles configuration changes in place. Small windows can stay
    // in the same column layout across rotation without disposing the touch pad.
    DisposableEffect(LocalConfiguration.current.orientation, take, test) {
        onDispose {
            take.finish()
            test.stop()
        }
    }
    val close = {
        take.finish()
        test.stop()
        cancel()
    }
    Dialog(onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(modifier = Modifier.fillMaxSize().then(predictiveBackModifier(close))) {
            BoxWithConstraints(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                val wide = maxWidth >= 520.dp && maxWidth > maxHeight
                val short = maxHeight < 480.dp
                val compact = short || density == InterfaceDensity.COMPACT
                val gap = density.listGap + 2.dp
                val pad: @Composable () -> Unit = {
                    LiveWaveform(take, if (take.waiting) longArrayOf() else values)
                    RhythmPad(take, strength, test, compact)
                }
                val controls: @Composable () -> Unit = {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (recording) Button(onClick = { take.finish() }) {
                            Text(tr("Stop", "Остановить"))
                        } else FilledTonalButton(onClick = {
                            test.stop()
                            take.arm()
                        }) { Text(tr("New recording", "Новая запись")) }
                        TextButton(onClick = {
                            test.stop()
                            take.clear()
                        }, enabled = recording || values.isNotEmpty()) { Text(tr("Clear", "Очистить")) }
                    }
                    if (!recording && values.isNotEmpty()) {
                        Text(values.joinToString(" "), style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.horizontalScroll(rememberScrollState()))
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PreviewButton(current, test, valid, short = true)
                        Button(onClick = {
                            test.stop()
                            save(current)
                        }, enabled = valid) { Text(tr("Save", "Сохранить")) }
                        TextButton(onClick = close) { Text(tr("Cancel", "Отмена")) }
                    }
                    TestFailure(test)
                    Text(tr("Hold for a pulse. Lift for a pause between pulses. Up to 20 s or 64 taps, rounded to 50 ms.",
                        "Держите палец для импульса. Отпускайте для паузы между касаниями. До 20 с или 64 касаний, шаг 50 мс."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider()
                    Strength(current, test, !recording && values.isNotEmpty()) {
                        test.stop()
                        strength = it.strength
                        ramp = it.ramp
                    }
                }
                Column(Modifier.widthIn(max = if (wide) 960.dp else 560.dp).fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = close) {
                            Icon(painterResource(R.drawable.ex_symbol_back), tr("Back", "Назад"))
                        }
                        Text(tr("Custom vibration pattern", "Свой рисунок вибрации"),
                            Modifier.weight(1f).semantics { heading() },
                            style = if (short) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                    }
                    val spacing = Arrangement.spacedBy(gap)
                    if (wide) Row(
                        Modifier.weight(1f).fillMaxWidth().padding(horizontal = density.listInset),
                        horizontalArrangement = Arrangement.spacedBy(density.cardInset),
                    ) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
                            .padding(vertical = density.listTop), verticalArrangement = spacing) { pad() }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
                            .padding(vertical = density.listTop), verticalArrangement = spacing) { controls() }
                    } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
                        .padding(horizontal = density.listInset, vertical = density.listTop),
                        verticalArrangement = spacing) {
                        pad()
                        controls()
                    }
                }
            }
        }
    }
}
