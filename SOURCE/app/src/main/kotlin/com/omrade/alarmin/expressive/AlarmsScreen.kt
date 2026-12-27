package com.omrade.alarmin.expressive

import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings
import androidx.core.content.IntentCompat

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.omrade.alarmin.AlarmVibrationPattern
import com.omrade.alarmin.CustomInfo
import com.omrade.alarmin.PlatformAlarm
import com.omrade.alarmin.alarms.AlarmAlertService
import com.omrade.alarmin.alarms.AlarmInfo
import com.omrade.alarmin.database.DatabaseProvider.CONTENT_URI_ALARMS as alarmUri
import com.omrade.alarmin.database.DatabaseSnapshots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Date
import kotlin.math.roundToInt

private const val SINGLE_FILE = 1
private const val DIRECTORY = 50

private data class AlarmRow(val id: Long, val label: String, val minute: Int, val next: Long,
    val state: Int, val schedule: RepeatOptions, val locked: Boolean, val snoozeMinutes: Int) {
    val repeat get() = schedule.repeatId
}

private fun alarmRows(context: Context): List<AlarmRow> =
    context.contentResolver.query(alarmUri, arrayOf("_id", "name", "time_minutes", "next_millis",
        "state_id", "repeat_id", "lock_flag", "snooze_minutes", "everyweek_exclude_mask",
        "everymonth_include_mask", "schedule_workdays", "schedule_holidays"), "_id>0", null,
        "CASE WHEN state_id>0 THEN 0 ELSE 1 END,next_millis,time_minutes,_id")?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(AlarmRow(cursor.getLong(0), cursor.getString(1).orEmpty(),
                cursor.getInt(2), cursor.getLong(3), cursor.getInt(4),
                RepeatOptions(cursor.getInt(5), cursor.getInt(8), cursor.getInt(9), cursor.getInt(10), cursor.getInt(11)),
                cursor.getInt(6) != 0, cursor.getInt(7)))
        }
    }.orEmpty()

private fun timeLabel(context: Context, minute: Int): String {
    val instant = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, minute / 60)
        set(Calendar.MINUTE, minute % 60)
    }.time
    return DateFormat.getTimeFormat(context).format(instant)
}

private fun occurrenceLabel(context: Context, epoch: Long): String {
    val instant = Date(epoch)
    return DateFormat.getMediumDateFormat(context).format(instant) + " · " +
        DateFormat.getTimeFormat(context).format(instant)
}

private data class EditorRoute(val action: CustomInfo.ActionKind, val id: Long)

// The alarm may have rung, been snoozed, skipped or removed while the editor was open.
private fun AlarmInfo.reloadForSave(context: Context, expectedId: Long): Boolean = runCatching {
    context.contentResolver.query(alarmUri, null, "_id=?", arrayOf(expectedId.toString()), null)?.use {
        if (!it.moveToFirst()) return@use false
        readFromCursor(it)
        id == expectedId && id > 0L && !lockFlag
    } == true
}.getOrDefault(false)

private val alarmRouteSaver = Saver<EditorRoute?, Bundle>(
    save = { route ->
        route?.let {
            Bundle().apply {
                putString("action", it.action.name)
                putLong("id", it.id)
            }
        }
    },
    restore = { saved ->
        enumValues<CustomInfo.ActionKind>().firstOrNull { it.name == saved.getString("action") }
            ?.let { EditorRoute(it, saved.getLong("id")) }
    },
)

@Composable
internal fun AlarmsScreen(
    modifier: Modifier = Modifier,
    external: AlarmInfo? = null,
    completeCommand: () -> Unit = {},
) {
    val context = LocalContext.current
    var route by rememberSaveable(stateSaver = alarmRouteSaver) {
        mutableStateOf(external?.let { EditorRoute(CustomInfo.ActionKind.ADD, 0) })
    }
    fun closeEditor() {
        if (external != null) completeCommand() else route = null
    }
    val listState = rememberLazyListState()
    var menu by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<AlarmRow?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val messages = remember(context) { if (NotificationOptions.showMessage(context)) SnackbarHostState() else null }
    val scope = rememberCoroutineScope()
    var messageJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun save(alarm: AlarmInfo, rhythm: Rhythm? = null, preserveOccurrence: Boolean = false,
             operation: (AlarmInfo) -> Unit): Boolean {
        val previous = if (alarm.id > 0 && alarm.stateId > 0) alarm.nextMillis else 0L
        val minute = alarm.timeMinutes
        operation(alarm)
        // save() runs the same saveEx and scheduling path as saveFromUI(), without the legacy toast.
        val saved = if (rhythm == null) alarm.save(context)
            else DatabaseSnapshots.saveAlarm(context, alarm, rhythm.strength, rhythm.ramp, preserveOccurrence)
        if (!saved) return false
        messageJob?.cancel()
        if (messages != null && !preserveOccurrence && alarm.id > 0 && com.omrade.alarmin.PlatformAlarm.exactAllowed(context)) {
            // Only announce a successfully persisted active alarm.
            val savedId = alarm.id
            messageJob = scope.launch {
                val next = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.query(alarmUri, arrayOf("next_millis"),
                            "_id=? AND state_id>0", arrayOf(savedId.toString()), null)?.use {
                            if (it.moveToFirst()) it.getLong(0) else null
                        }
                    }.getOrNull()
                } ?: return@launch
                if (next != previous || alarm.timeMinutes != minute) {
                    alarmCountdown(context, next, System.currentTimeMillis(), compact = false)?.let {
                        messages.showSnackbar(it)
                    }
                }
            }
        }
        return true
    }
    val opened = route
    if (opened != null) {
        val result by produceState<Result<Pair<AlarmInfo, IntArray>?>?>(null, opened) {
            value = withContext(Dispatchers.IO) {
                // ADD and TEMPLATE read row 0. For CLONE opened.id is the source,
                // while createFor returns a new record with an unassigned ID.
                val app = context.applicationContext
                runCatching {
                    (external ?: AlarmInfo.createFor(app, opened.action, opened.id))?.let {
                        it to DatabaseSnapshots.vibration(app, opened.id)
                    }
                }
            }
        }
        val editing = result?.getOrNull()
        if (editing != null) {
            fun commit(draft: AlarmDraft, original: AlarmDraft): Boolean {
                if (route != opened) return false
                val alarm = editing.first
                val edit = opened.action == CustomInfo.ActionKind.EDIT
                if (edit && draft == original) return true
                if (edit && !alarm.reloadForSave(context, opened.id)) return false
                val activate = external != null || alarm.activateOnSave(context, opened.action)
                val writeSchedule = !edit || !draft.sameSchedule(original)
                return save(alarm, draft.rhythm, preserveOccurrence = !writeSchedule && !activate) {
                    draft.write(it, writeSchedule)
                    // Set state in the same INSERT/UPDATE as the validated draft. A
                    // duplicate must never inherit the source's active or snoozed state.
                    if (activate) it.setStateId(1)
                    else if (opened.action == CustomInfo.ActionKind.CLONE || opened.action == CustomInfo.ActionKind.ADD)
                        it.setStateId(0)
                }
            }
            key(opened.action.name, opened.id) {
                AlarmEditor(editing.first, editing.second, opened.action, onClose = ::closeEditor,
                    onSave = ::commit,
                    modifier = modifier)
            }
        } else {
            val close = ::closeEditor
            Column(modifier.then(predictiveBackModifier(close)).fillMaxSize().padding(24.dp)) {
                if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else Text(tr("This alarm is no longer available.", "Будильник больше недоступен."))
                TextButton(onClick = close) { Text(tr("Back", "Назад")) }
            }
        }
        return
    }
    val clock = remember(context) {
        if (NotificationOptions.showCountdown(context)) mutableLongStateOf(System.currentTimeMillis()) else null
    }
    val revision = featureRevision(alarmUri, minuteClock = clock)
    val loadedRows by produceState<List<AlarmRow>?>(null, context, revision.intValue) {
        value = withContext(Dispatchers.IO) { alarmRows(context.applicationContext) }
    }
    fun change(row: AlarmRow, enabled: (AlarmInfo) -> Boolean, operation: (AlarmInfo) -> Unit) {
        val alarm = AlarmInfo.createFor(context, CustomInfo.ActionKind.EDIT, row.id)
        if (alarm == null || !enabled(alarm)) {
            revision.intValue++
            return
        }
        if (!save(alarm, operation = operation)) {
            error = tr("Could not save this alarm.", "Не удалось сохранить будильник.")
        }
        revision.intValue++
    }
    fun reschedule(row: AlarmRow, shift: Boolean) {
        change(row, { it.canReschedule(row.next, shift) }) { it.rescheduleFromCard(shift) }
    }
    fun toggleLock(row: AlarmRow) {
        // Locking is a card action only. It must not re-arm a skipped occurrence.
        val values = ContentValues(1).apply { put("lock_flag", if (row.locked) 0 else 1) }
        val changed = runCatching {
            context.contentResolver.update(alarmUri, values, "_id=?", arrayOf(row.id.toString()))
        }.getOrNull()
        if (changed != 1) error = tr("Could not save this alarm.", "Не удалось сохранить будильник.")
        revision.intValue++
    }
    val rows = loadedRows.orEmpty()
    val showNearest = UiSettings.nearest(context)
    val nearest = if (showNearest) rows.asSequence()
        .filter { it.state in 1..2 && PlatformAlarm.isPending(it.id, it.next) }
        .minWithOrNull(compareBy<AlarmRow> { it.next }.thenBy { it.id }) else null
    val density = interfaceDensity()
    val standard = density == InterfaceDensity.STANDARD
    val add = { route = EditorRoute(CustomInfo.ActionKind.ADD, 0) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // Reserve space for both full-size controls, then adapt only the text layout.
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val room = (maxWidth - density.listInset * 2 - 100.dp) / scale
        val besideTime = room >= (if (DateFormat.is24HourFormat(context)) 216.dp else 285.dp)
        val wide = room >= 360.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = if (loadedRows == null) remember { LazyListState() } else listState,
            contentPadding = PaddingValues(start = density.listInset, end = density.listInset,
                top = density.listTop, bottom = if (standard) 92.dp else density.listInset),
            verticalArrangement = Arrangement.spacedBy(density.listGap),
        ) {
            if (showNearest && loadedRows != null) item(key = "next") {
                NextAlarm(nearest, density, besideTime) {
                    if (nearest == null) add()
                    else route = EditorRoute(CustomInfo.ActionKind.EDIT, nearest.id)
                }
            }
            item(key = "heading") {
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Alarms", "Будильники"), Modifier.weight(1f), style = if (standard || wide)
                        MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
                    if (!standard) {
                        val action = tr("Add alarm", "Добавить будильник")
                        ExtendedFloatingActionButton(onClick = add, expanded = besideTime,
                            modifier = Modifier.semantics { contentDescription = action },
                            icon = { Icon(painterResource(R.drawable.ex_symbol_add), null) },
                            text = { Text(if (wide) action else tr("Add", "Добавить")) })
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(painterResource(R.drawable.ex_symbol_more), tr("Alarm actions", "Действия с будильниками"))
                        }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(tr("Edit alarm template", "Изменить шаблон")) }, onClick = {
                                menu = false
                                route = EditorRoute(CustomInfo.ActionKind.TEMPLATE, 0)
                            })
                            DropdownMenuItem(text = { Text(tr("Test an alarm", "Проверить сигнал")) }, onClick = {
                                menu = false
                                route = EditorRoute(CustomInfo.ActionKind.ADD, 0)
                            })
                        }
                    }
                }
            }
            if (rows.isEmpty()) item(key = "empty") {
                Text(tr("Add an alarm to get started.", "Добавьте первый будильник."),
                    Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(rows, key = AlarmRow::id) { row ->
                AlarmCard(row, clock, density, besideTime, wide, onOpen = { route = EditorRoute(CustomInfo.ActionKind.EDIT, row.id) },
                    onToggle = { change(row, { !it.lockFlag && it.stateId == row.state }) { it.toggleState() } },
                    onCopy = { route = EditorRoute(CustomInfo.ActionKind.CLONE, row.id) },
                    onLock = { toggleLock(row) },
                    onRestart = { reschedule(row, shift = false) },
                    onSkip = {
                        if (!PlatformAlarm.skipSelected(context, row.id, row.next))
                            error = tr("Could not skip this occurrence.", "Не удалось пропустить срабатывание.")
                        revision.intValue++
                    },
                    onShift = { reschedule(row, shift = true) },
                    onDelete = { delete = row })
            }
        }
        if (standard) ExtendedFloatingActionButton(onClick = add,
            modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp),
            icon = { Icon(painterResource(R.drawable.ex_symbol_add), null) },
            text = { Text(tr("Add alarm", "Добавить будильник")) })
        if (messages != null) {
            LifecycleStartEffect(messages) {
                onStopOrDispose { messageJob?.cancel() }
            }
            SnackbarHost(messages, Modifier.align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = 84.dp))
        }
    }
    delete?.let { row ->
        PredictiveAlertDialog(onDismissRequest = { delete = null },
            title = { Text(tr("Delete alarm?", "Удалить будильник?")) },
            text = { Text(row.label.ifBlank { timeLabel(context, row.minute) }) },
            dismissButton = { TextButton(onClick = { delete = null }) { Text(tr("Cancel", "Отмена")) } },
            confirmButton = { TextButton(onClick = {
                messages?.currentSnackbarData?.dismiss()
                if (AlarmInfo.createFor(context, CustomInfo.ActionKind.EDIT, row.id)?.deleteFromUI(context) == false)
                    error = tr("Could not delete the alarm.", "Не удалось удалить будильник.")
                delete = null
                revision.intValue++
            }) { Text(tr("Delete", "Удалить")) } })
    }
    error?.let { message ->
        PredictiveAlertDialog(onDismissRequest = { error = null }, title = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text(tr("OK", "ОК")) } })
    }
}

@Composable
private fun NextAlarm(row: AlarmRow?, density: InterfaceDensity, besideTime: Boolean, onOpen: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        color = if (row == null) colors.surfaceContainerHigh else colors.primaryContainer,
        contentColor = if (row == null) colors.onSurface else colors.onPrimaryContainer,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomStart = 32.dp, bottomEnd = 12.dp),
    ) {
        val compact = density == InterfaceDensity.COMPACT
        val time = row?.let { DateFormat.getTimeFormat(context).format(Date(it.next)) }
        Row(Modifier.padding(horizontal = density.cardInset + 4.dp, vertical = if (compact) 7.dp else 11.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (time != null && besideTime) Text(time, style = if (compact)
                MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium)
            Column(Modifier.weight(1f)) {
                Text(tr("Next alarm", "Ближайший будильник"), style = MaterialTheme.typography.labelLarge)
                if (row == null) {
                    Text(tr("No active alarms · Add one", "Нет активных будильников · Добавить"),
                        style = MaterialTheme.typography.bodyLarge)
                } else {
                    val date = DateFormat.getMediumDateFormat(context).format(Date(row.next))
                    Text(if (besideTime) date else "$time · $date", style = MaterialTheme.typography.titleMedium)
                    if (row.label.isNotBlank()) Text(row.label, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun AlarmCard(row: AlarmRow, clock: LongState?, density: InterfaceDensity, besideTime: Boolean,
    wide: Boolean, onOpen: () -> Unit, onToggle: () -> Unit, onCopy: () -> Unit,
    onLock: () -> Unit, onRestart: () -> Unit, onSkip: () -> Unit, onShift: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val label = row.label.ifBlank { tr("Alarm", "Будильник") }
    val active = row.state > 0
    var expanded by remember { mutableStateOf(false) }
    Card(onClick = onOpen, shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = if (active) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)) {
        val actions: @Composable () -> Unit = {
            Switch(checked = active, onCheckedChange = { onToggle() }, enabled = !row.locked,
                modifier = Modifier.semantics { contentDescription = tr("Activate", "Активировать") + " " + label })
            Box {
                IconButton(onClick = { expanded = true }) {
                    Icon(painterResource(R.drawable.ex_symbol_more), tr("Options for ", "Действия для ") + label)
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    fun close(action: () -> Unit): () -> Unit = { expanded = false; action() }
                    DropdownMenuItem(text = { Text(tr("Edit", "Изменить")) }, onClick = close(onOpen))
                    DropdownMenuItem(text = { Text(tr("Duplicate", "Копировать")) }, onClick = close(onCopy))
                    val pending = active && !row.locked && PlatformAlarm.isPending(row.id, row.next)
                    if (pending) DropdownMenuItem(
                        text = { Text(tr("Skip next occurrence", "Пропустить следующий")) }, onClick = close(onSkip))
                    if (pending && row.snoozeMinutes > 0) DropdownMenuItem(text = { Text(tr("Shift next occurrence", "Сдвинуть следующий")) },
                        onClick = close(onShift))
                    if (pending) DropdownMenuItem(text = { Text(tr("Restart schedule", "Возобновить график")) },
                        onClick = close(onRestart))
                    DropdownMenuItem(text = { Text(if (row.locked) tr("Unlock", "Снять защиту") else tr("Lock", "Защитить")) },
                        onClick = close(onLock))
                    DropdownMenuItem(text = { Text(tr("Delete", "Удалить")) }, enabled = !row.locked, onClick = close(onDelete))
                }
            }
        }
        if (density == InterfaceDensity.STANDARD) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(timeLabel(context, row.minute), style = MaterialTheme.typography.displayMedium)
                    Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(repeatLabel(row.repeat) + if (row.locked) tr(" · Locked", " · Защищён") else "",
                        style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    if (active && clock != null) {
                        alarmCountdown(context, row.next, clock.longValue, compact = true)?.let {
                            Text(it, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                actions()
            }
        } else {
            val countdown = if (active && clock != null)
                alarmCountdown(context, row.next, clock.longValue, compact = true) else null
            DenseAlarm(row, label, countdown, density, besideTime, wide, actions)
        }
    }
}

// The same Sunday-based exclusion mask and day-of-month bits as ModernRepeatEditor.
@Composable
private fun scheduleSummary(options: RepeatOptions): String {
    val common = if (options.repeatId == RepeatOptions.SHIFTS) featureLabel("Shifts", "Смены")
        else repeatLabel(options.repeatId)
    val locale = LocalConfiguration.current.locales[0]
    return remember(options, locale, common) {
        when (options.repeatId) {
            RepeatOptions.WEEKLY -> {
                val names = DateFormatSymbols(locale).shortWeekdays
                val days = (1..7).filter { options.weeklyExcludeMask and (1 shl (it % 7)) == 0 }
                fun name(day: Int) = names[day % 7 + 1].trimEnd('.').replaceFirstChar { it.titlecase(locale) }
                if (days.size >= 3 && days.last() - days.first() == days.size - 1)
                    name(days.first()) + "–" + name(days.last())
                else days.joinToString(", ", transform = ::name).ifBlank { common }
            }
            RepeatOptions.MONTHLY -> {
                val dates = (1..28).filter { options.monthlyIncludeMask and (1 shl (it - 1)) != 0 }
                if (dates.isEmpty()) common else common + " · " + dates.joinToString(", ")
            }
            RepeatOptions.SHIFTS -> "$common · ${options.workDays}/${options.restDays}"
            else -> common
        }
    }
}

@Composable
private fun DenseAlarm(row: AlarmRow, label: String, countdown: String?, density: InterfaceDensity,
    besideTime: Boolean, wide: Boolean, actions: @Composable () -> Unit) {
    val time = timeLabel(LocalContext.current, row.minute)
    val schedule = scheduleSummary(row.schedule) + if (row.locked) tr(" · Locked", " · Защищён") else ""
    val compact = density == InterfaceDensity.COMPACT
    val type = MaterialTheme.typography
    val timeStyle = if (compact) type.headlineSmall.copy(fontWeight = FontWeight.Medium) else type.headlineLarge
    val padding = Modifier.fillMaxWidth().padding(start = density.cardInset, end = 4.dp)
        .padding(vertical = if (compact) 10.dp else 12.dp)
    if (wide || (compact && besideTime)) {
        Row(padding, verticalAlignment = Alignment.CenterVertically) {
            // A minimum measured in the current type size aligns the details column.
            // Longer time formats can still grow beyond it.
            val clockWidth = with(LocalDensity.current) { (timeStyle.fontSize * 2.65f).toDp() }
            Text(time, Modifier.padding(end = density.cardInset).widthIn(min = clockWidth), style = timeStyle)
            Column(Modifier.weight(1f).padding(end = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (wide) {
                    Text("$label · $schedule", style = type.titleMedium)
                } else {
                    Text(label, style = type.titleMedium)
                    Text(schedule, style = type.bodyMedium)
                }
                if (countdown != null) Text(countdown, style = type.labelLarge)
            }
            actions()
        }
    } else {
        Column(padding, verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 3.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(time, Modifier.weight(1f), style = timeStyle)
                actions()
            }
            Text("$label · $schedule", Modifier.padding(end = density.cardInset), style = type.titleMedium)
            if (countdown != null) Text(countdown, Modifier.padding(end = density.cardInset), style = type.labelLarge)
        }
    }
}

private data class AlarmDraft(
    val name: String, val minute: Int, val day: Long, val repeat: RepeatOptions, val sound: Boolean,
    val source: Int, val file: String, val folder: String, val volume: Int, val delay: Int, val fade: Int,
    val vibration: Boolean, val vibrationDelay: Int, val rhythm: Rhythm,
    val voice: Boolean, val voiceText: String, val snooze: Int, val autoStop: Int,
) {
    constructor(a: AlarmInfo, options: IntArray) : this(a.name.orEmpty(), a.timeMinutes.coerceIn(0, 1439), a.startDateMillisUTC,
        RepeatOptions(a.repeatData), a.soundFlag, a.soundSourceId, a.soundFileUriString.orEmpty(), a.soundFolder.orEmpty(),
        a.volumePercent.coerceIn(0, 100), a.soundDelaySeconds, a.fadeInSeconds, a.vibrateFlag,
        a.vibrateDelaySeconds, Rhythm(a.vibratePatternText.orEmpty(), options[0], options[1]),
        a.voiceFlag, a.voiceText.orEmpty(),
        a.snoozeMinutes, a.autostopSeconds)

    fun sameSchedule(other: AlarmDraft) = minute == other.minute && day == other.day && repeat == other.repeat

    fun write(a: AlarmInfo, writeSchedule: Boolean = true) {
        a.setName(name)
        if (writeSchedule) {
            a.setTimeMinutes(minute)
            a.setStartDateMillisUTC(day)
            repeat.applyTo(a.repeatData)
        }
        a.setSoundFlag(sound)
        a.setSoundSourceId(source)
        a.setSoundFileUriString(file)
        a.setSoundFolder(folder)
        a.setVolumePercent(volume)
        a.setSoundDelaySeconds(delay)
        a.setFadeInSeconds(fade)
        a.setVibrateFlag(vibration)
        a.setVibrateDelaySeconds(vibrationDelay)
        a.setVibratePatternText(rhythm.pattern)
        a.setVoiceFlag(voice)
        a.setVoiceText(voiceText)
        a.setSnoozeMinutes(snooze)
        a.setAutostopSeconds(autoStop)
    }
}

private val alarmDraftSaver = Saver<AlarmDraft, Bundle>(
    save = { draft ->
        Bundle().apply {
            putString("name", draft.name)
            putInt("minute", draft.minute)
            putLong("day", draft.day)
            putInt("repeatId", draft.repeat.repeatId)
            putInt("weeklyExcludeMask", draft.repeat.weeklyExcludeMask)
            putInt("monthlyIncludeMask", draft.repeat.monthlyIncludeMask)
            putInt("workDays", draft.repeat.workDays)
            putInt("restDays", draft.repeat.restDays)
            putBoolean("sound", draft.sound)
            putInt("source", draft.source)
            putString("file", draft.file)
            putString("folder", draft.folder)
            putInt("volume", draft.volume)
            putInt("delay", draft.delay)
            putInt("fade", draft.fade)
            putBoolean("vibration", draft.vibration)
            putInt("vibrationDelay", draft.vibrationDelay)
            putString("pattern", draft.rhythm.pattern)
            putInt("strength", draft.rhythm.strength)
            putInt("ramp", draft.rhythm.ramp)
            putBoolean("voice", draft.voice)
            putString("voiceText", draft.voiceText)
            putInt("snooze", draft.snooze)
            putInt("autoStop", draft.autoStop)
        }
    },
    restore = { saved ->
        AlarmDraft(
            name = saved.getString("name").orEmpty(),
            minute = saved.getInt("minute"),
            day = saved.getLong("day"),
            repeat = RepeatOptions(
                saved.getInt("repeatId"), saved.getInt("weeklyExcludeMask"),
                saved.getInt("monthlyIncludeMask"), saved.getInt("workDays"), saved.getInt("restDays"),
            ),
            sound = saved.getBoolean("sound"),
            source = saved.getInt("source"),
            file = saved.getString("file").orEmpty(),
            folder = saved.getString("folder").orEmpty(),
            volume = saved.getInt("volume"),
            delay = saved.getInt("delay"),
            fade = saved.getInt("fade"),
            vibration = saved.getBoolean("vibration"),
            vibrationDelay = saved.getInt("vibrationDelay"),
            rhythm = Rhythm(saved.getString("pattern").orEmpty(), saved.getInt("strength"), saved.getInt("ramp")),
            voice = saved.getBoolean("voice"),
            voiceText = saved.getString("voiceText").orEmpty(),
            snooze = saved.getInt("snooze"),
            autoStop = saved.getInt("autoStop"),
        )
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlarmEditor(alarm: AlarmInfo, options: IntArray, action: CustomInfo.ActionKind, onClose: () -> Unit,
                        onSave: (AlarmDraft, AlarmDraft) -> Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val readable = !alarm.lockFlag
    val original = rememberSaveable(saver = alarmDraftSaver) { AlarmDraft(alarm, options) }
    var draft by rememberSaveable(stateSaver = alarmDraftSaver) { mutableStateOf(original) }
    var composingRhythm by rememberSaveable { mutableStateOf(false) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    var pickDate by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var saveTemplate by rememberSaveable { mutableStateOf(false) }
    val draftChanged = draft != original
    val back = { if (draftChanged) discard = true else onClose() }
    val backMotion = predictiveBackModifier(back)
    fun openSoundPicker(launch: () -> Unit) {
        try {
            launch()
        } catch (_: android.content.ActivityNotFoundException) {
            error = tr("This picker is unavailable. Try another sound source.",
                "Системное окно выбора недоступно. Выберите другой источник звука.")
        } catch (_: SecurityException) {
            error = tr("Android denied access to the sound picker.", "Android запретил выбор источника звука.")
        }
    }
    fun keepReadPermission(uri: Uri): Boolean = try {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (_: SecurityException) {
        error = tr("The selected document did not grant persistent access.", "Документ не предоставил постоянный доступ.")
        false
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && keepReadPermission(uri))
            draft = draft.copy(source = SINGLE_FILE, file = uri.toString())
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && keepReadPermission(uri))
            draft = draft.copy(source = DIRECTORY, folder = uri.toString())
    }
    val pickRingtone = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.let {
                IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            draft = draft.copy(source = SINGLE_FILE, file = uri?.toString().orEmpty())
        }
    }
    Column(modifier.then(backMotion).fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = back) {
                Icon(painterResource(R.drawable.ex_symbol_back), tr("Back", "Назад"))
            }
            Text(if (action == CustomInfo.ActionKind.TEMPLATE) tr("Alarm template", "Шаблон будильника")
                else tr("Alarm details", "Будильник"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (readable) Button(onClick = {
                // Editing an unrelated field must not reject an existing legacy pattern.
                val problem = draft.rhythm.takeIf { it != original.rhythm }?.problem()
                if (problem != null) error = problem
                else if (onSave(draft, original)) onClose()
                else error = tr("Could not save the alarm.", "Не удалось сохранить будильник.")
            }) { Text(tr("Save", "Сохранить")) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (action != CustomInfo.ActionKind.TEMPLATE) item {
                AlarmSection(tr("Time and name", "Время и название")) {
                    FilledTonalButton(onClick = { pickTime = true }, enabled = readable) {
                        Text(timeLabel(context, draft.minute), style = MaterialTheme.typography.headlineLarge)
                    }
                    OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, enabled = readable,
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(tr("Alarm name", "Название")) })
                    TextButton(onClick = { pickDate = true }, enabled = readable) {
                        Text(tr("Start date", "Дата начала") + (if (draft.day > 0)
                            " · " + Instant.ofEpochMilli(draft.day).atOffset(ZoneOffset.UTC).toLocalDate()
                                .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) else ""))
                    }
                }
            }
            item {
                AlarmSection(tr("Repeat", "Повтор")) {
                    ModernRepeatEditor(draft.repeat, { draft = draft.copy(repeat = it) }, enabled = readable)
                }
            }
            item {
                AlarmSection(tr("Sound", "Звук")) {
                    AlarmSwitch(tr("Play sound", "Проигрывать звук"), draft.sound, readable) { draft = draft.copy(sound = it) }
                    if (draft.sound) {
                        if (draft.source == DIRECTORY && draft.folder.isNotEmpty())
                            Text(tr("Selected folder", "Выбранная папка"), style = MaterialTheme.typography.bodyMedium)
                        else if (draft.file.isNotEmpty())
                            Text(tr("Selected melody", "Выбранная мелодия"), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { openSoundPicker { pickRingtone.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, draft.file.takeIf(String::isNotEmpty)?.let(Uri::parse))) } },
                            enabled = readable) { Text(tr("System melody", "Системная мелодия")) }
                        TextButton(onClick = { openSoundPicker { pickFile.launch(arrayOf("audio/*")) } }, enabled = readable) {
                            Text(tr("Choose an audio file", "Выбрать аудиофайл"))
                        }
                        TextButton(onClick = { openSoundPicker { pickFolder.launch(null) } }, enabled = readable) {
                            Text(tr("Choose a folder", "Выбрать папку"))
                        }
                        TextButton(onClick = { draft = draft.copy(source = SINGLE_FILE, file = "") }, enabled = readable) {
                            Text(tr("Use default alarm sound", "Мелодия по умолчанию"))
                        }
                        Text(tr("Maximum volume", "Максимальная громкость") + " · ${draft.volume}%")
                        Slider(draft.volume.toFloat(), { draft = draft.copy(volume = it.roundToInt()) },
                            valueRange = 0f..100f, enabled = readable,
                            modifier = Modifier.semantics { contentDescription = tr("Maximum volume", "Максимальная громкость") })
                        NumberOption(tr("Sound delay (seconds)", "Задержка звука (секунды)"), draft.delay, readable) {
                            draft = draft.copy(delay = it)
                        }
                        NumberOption(tr("Fade in (seconds)", "Нарастание (секунды)"), draft.fade, readable) {
                            draft = draft.copy(fade = it)
                        }
                    }
                    HorizontalDivider()
                    AlarmSwitch(tr("Read text aloud", "Озвучивать текст"), draft.voice, readable) { draft = draft.copy(voice = it) }
                    if (draft.voice) OutlinedTextField(draft.voiceText, { draft = draft.copy(voiceText = it) },
                        enabled = readable, label = { Text(tr("Spoken text", "Текст озвучки")) },
                        modifier = Modifier.fillMaxWidth())
                }
            }
            item {
                AlarmSection(tr("Vibration", "Вибрация")) {
                    AlarmSwitch(tr("Vibrate", "Вибрировать"), draft.vibration, readable) { draft = draft.copy(vibration = it) }
                    if (draft.vibration) {
                        NumberOption(tr("Vibration delay (seconds)", "Задержка вибрации (секунды)"),
                            draft.vibrationDelay, readable) { draft = draft.copy(vibrationDelay = it) }
                        VibrationPanel(draft.rhythm, enabled = readable,
                            change = { draft = draft.copy(rhythm = it) },
                            composeRhythm = { composingRhythm = true })
                    }
                }
            }
            item {
                AlarmSection(tr("Snooze and auto-stop", "Отложить и выключить")) {
                    NumberOption(tr("Snooze (minutes)", "Отложить (минуты)"), draft.snooze, readable,
                        maximum = AlarmInfo.MAX_SNOOZE_MINUTES) { draft = draft.copy(snooze = it) }
                    NumberOption(tr("Auto-stop (seconds)", "Автостоп (секунды)"), draft.autoStop, readable) { draft = draft.copy(autoStop = it) }
                    Text(tr("Stop actions are shared in Settings.", "Способы остановки задаются в настройках."),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (action != CustomInfo.ActionKind.TEMPLATE) item {
                TextButton(onClick = {
                    val problem = draft.rhythm.takeIf { it != original.rhythm }?.problem()
                    if (problem != null) error = problem else saveTemplate = true
                }) { Text(tr("Save as template", "Сохранить как шаблон")) }
            }
            item {
                FilledTonalButton(onClick = {
                    if (draft.vibration && draft.rhythm != original.rhythm) {
                        draft.rhythm.problem()?.let { error = it; return@FilledTonalButton }
                    }
                    val preview = AlarmInfo.createFor(context, CustomInfo.ActionKind.ADD, 0)
                    if (preview != null) {
                        draft.write(preview)
                        preview.setTesting(true)
                        AlarmVibrationPattern.testOptions(draft.rhythm.strength, draft.rhythm.ramp)
                        if (!AlarmAlertService.tryStartAlertExternal(context, preview))
                            error = tr("Could not start the preview.", "Не удалось запустить пробный сигнал.")
                    }
                }) {
                    Icon(painterResource(R.drawable.ex_symbol_play), null)
                    Text(tr("Preview signal", "Пробный сигнал"), Modifier.padding(start = 8.dp))
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
    if (composingRhythm && readable) RhythmEditor(draft.rhythm,
        cancel = { composingRhythm = false },
        save = { draft = draft.copy(rhythm = it); composingRhythm = false })
    if (pickTime) AdaptiveTimeDialog(draft.minute, tr("Alarm time", "Время будильника"),
        tr("Set time", "Выбрать время"), onDismiss = { pickTime = false }) {
        draft = draft.copy(minute = it)
        pickTime = false
    }
    if (pickDate) {
        val date = rememberDatePickerState(initialSelectedDateMillis = draft.day.takeIf { it > 0 })
        PredictiveDatePickerDialog(onDismissRequest = { pickDate = false }, confirmButton = {
            TextButton(onClick = {
                date.selectedDateMillis?.let { draft = draft.copy(day = it) }
                pickDate = false
            }) { Text(tr("Set date", "Выбрать дату")) }
        }, dismissButton = { TextButton(onClick = { pickDate = false }) { Text(tr("Cancel", "Отмена")) } }) {
            DatePicker(date)
        }
    }
    if (saveTemplate) FeatureConfirm(
        tr("Replace alarm template?", "Заменить шаблон будильника?"),
        tr("New alarms will use these options and repeats. The time, start date and name stay in this draft.",
            "Новые будильники получат эти настройки и повторы. Время, дата начала и название останутся в черновике."),
        tr("Save", "Сохранить"), { saveTemplate = false },
    ) {
        saveTemplate = false
        // Saving a template changes the model ID to zero. Never reuse the open editor's model.
        val saved = runCatching {
            val template = AlarmInfo.createByDefault(context)
            draft.write(template)
            template.saveEditor(context, CustomInfo.ActionKind.TEMPLATE, draft.rhythm.strength, draft.rhythm.ramp)
        }.getOrDefault(false)
        if (saved) android.widget.Toast.makeText(context,
            tr("Template saved", "Шаблон сохранён"), android.widget.Toast.LENGTH_SHORT).show()
        else error = tr("Could not save the template.", "Не удалось сохранить шаблон.")
    }
    if (discard) PredictiveAlertDialog(onDismissRequest = { discard = false },
        title = { Text(tr("Discard changes?", "Отменить изменения?")) },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Discard", "Отменить")) } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text(tr("Keep editing", "Продолжить")) } })
    error?.let { message -> PredictiveAlertDialog(onDismissRequest = { error = null }, title = { Text(message) },
        confirmButton = { TextButton(onClick = { error = null }) { Text(tr("OK", "ОК")) } }) }
}

@Composable
private fun AlarmSection(title: String, content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun AlarmSwitch(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun NumberOption(label: String, value: Int, enabled: Boolean,
                         maximum: Int = AlarmInfo.MAX_DURATION_SECONDS, onChange: (Int) -> Unit) {
    OutlinedTextField(value.toString(), { raw ->
        if (raw.isEmpty()) onChange(0) else raw.toIntOrNull()?.takeIf { it in 0..maximum }?.let(onChange)
    }, enabled = enabled, modifier = Modifier.fillMaxWidth(), singleLine = true,
        supportingText = { Text("0–$maximum") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(label) })
}
