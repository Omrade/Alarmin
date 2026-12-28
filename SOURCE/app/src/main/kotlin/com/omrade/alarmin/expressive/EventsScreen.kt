package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.icu.text.DisplayContext
import android.icu.text.MeasureFormat
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.events.EventCalendar
import com.omrade.alarmin.events.EventStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Context.canReadCalendar() =
    checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

internal fun Context.canWriteCalendar() = canReadCalendar() &&
    checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

internal fun Context.canReadContacts() =
    checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

private enum class EventAction { Delete, CalendarDelete, Detach }
internal enum class EventSource { Calendar, Contacts }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EventsScreen(
    modifier: Modifier,
    editor: MutableState<Boolean>,
    search: String,
    source: MutableState<EventSource?>,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editorOpen by editor
    var editorId by rememberSaveable { mutableLongStateOf(0) }
    var editorKey by rememberSaveable { mutableStateOf("") }
    val unfilteredState = rememberLazyListState()
    val listState = if (search.isEmpty()) unfilteredState else key(search) { rememberLazyListState() }
    var calendarPicker by rememberSaveable { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<ModernEventRow, EventAction>?>(null) }
    var detail by remember { mutableStateOf<ModernEventRow?>(null) }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    if (editorOpen) {
        EventEditorScreen(editorId, editorKey, modifier) { editorOpen = false }
        return
    }
    val access = (if (context.canReadContacts()) 1 else 0) + (if (context.canReadCalendar()) 2 else 0)
    val revision = featureRevision(EventStore.URI, CalendarContract.Events.CONTENT_URI,
        ContactsContract.Data.CONTENT_URI, permissionFlags = access)
    val entries by produceState<Result<List<ModernEventRow>>?>(null, revision.intValue) {
        value = withContext(Dispatchers.IO) { runCatching { EventsData.list(context) } }
    }

    fun change(action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            error = withContext(Dispatchers.IO) {
                runCatching { action(); EventsData.changed(context) }.isFailure
            }
            revision.intValue++
            busy = false
        }
    }
    val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) change {} else permissionDenied = true
    }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) calendarPicker = true else permissionDenied = true
    }
    LaunchedEffect(source.value) {
        val requested = source.value ?: return@LaunchedEffect
        source.value = null
        when (requested) {
            EventSource.Calendar -> calendarPicker = true
            EventSource.Contacts -> contactsPermission.launch(Manifest.permission.READ_CONTACTS)
        }
    }
    fun open(row: ModernEventRow) {
        if (row.editable) {
            editorId = row.record!!.id
            editorKey = row.record.key
            editorOpen = true
        } else {
            val opened = runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, row.source))
            }.isSuccess
            if (!opened) detail = row
        }
    }
    val rows = remember(entries, search) {
        val records = entries?.getOrNull().orEmpty()
        if (search.isEmpty()) records else records.filter { it.title.contains(search, ignoreCase = true) }
    }
    val locale = LocalConfiguration.current.locales[0]
    val quantities = remember(locale) { MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE) }
    val todayLabel = remember(locale) {
        RelativeDateTimeFormatter.getInstance(ULocale.forLocale(locale), null,
            RelativeDateTimeFormatter.Style.LONG, DisplayContext.CAPITALIZATION_FOR_BEGINNING_OF_SENTENCE)
            .format(RelativeDateTimeFormatter.Direction.THIS, RelativeDateTimeFormatter.AbsoluteUnit.DAY)
    }
    val density = interfaceDensity()
    AddList(modifier, featureLabel("Add event", "Добавить событие"), {
        editorId = 0
        editorKey = ""
        editorOpen = true
    }) { fabClearance ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = density.listInset,
            end = density.listInset, top = density.listInset, bottom = fabClearance),
            state = if (entries == null) remember { LazyListState() } else listState,
            verticalArrangement = Arrangement.spacedBy(density.listGap)) {
            if (busy || entries == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (error || entries?.isFailure == true) {
                item { Text(featureLabel("The change could not be completed", "Не удалось выполнить изменение"),
                    color = MaterialTheme.colorScheme.error) }
            }
            if (permissionDenied) {
                item { Text(featureLabel("Local events are available without access", "Локальные события доступны без разрешения"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (entries?.isSuccess == true && rows.isEmpty()) {
                item { Text(if (search.isBlank()) featureLabel("No events yet", "Событий пока нет")
                    else featureLabel("Nothing found", "Ничего не найдено"), style = MaterialTheme.typography.titleMedium) }
            }
            items(rows, key = { it.key }) { row ->
                EventCard(row, quantities, todayLabel, density, onOpen = { open(row) }, onAction = { confirm = row to it }, onReminder = {
                    val old = row.record ?: return@EventCard
                    change {
                        val item = EventsData.load(context, old.id, old.key)
                        EventStore.save(context, EventStore.Event(item.id, item.key, item.title, item.month,
                            item.day, item.year, item.yearly, !item.reminder, item.calendarId,
                            item.calendarEventId, item.calendarDirty))
                    }
                })
            }
        }
    }

    if (calendarPicker) {
        FeatureCalendarPicker(writableOnly = false, includeLocal = true, close = { calendarPicker = false },
            requestAccess = if (context.canReadCalendar()) null else ({
                calendarPicker = false
                calendarPermission.launch(Manifest.permission.READ_CALENDAR)
            })) { selected ->
            calendarPicker = false
            change { EventCalendar.select(context, selected?.id ?: 0L) }
        }
    }
    confirm?.let { (row, action) ->
        val old = row.record!!
        val title = when (action) {
            EventAction.Delete -> featureLabel("Delete event?", "Удалить событие?")
            EventAction.Detach -> featureLabel("Disconnect from calendar?", "Отключить связь с календарём?")
            EventAction.CalendarDelete -> featureLabel("Delete from calendar?", "Удалить из календаря?")
        }
        val detailText = when (action) {
            EventAction.Delete -> if (old.calendarId > 0) featureLabel("The calendar entry will stay.", "Запись в календаре сохранится.") else old.title
            EventAction.Detach -> featureLabel("Both copies will stay.", "Обе записи сохранятся.")
            EventAction.CalendarDelete -> featureLabel("The local copy will stay.", "Локальная копия сохранится.")
        }
        FeatureConfirm(title, detailText, featureLabel("Confirm", "Подтвердить"), { confirm = null }) {
            confirm = null
            change {
                val event = EventsData.load(context, old.id, old.key)
                when (action) {
                    EventAction.Delete -> check(EventStore.delete(context, event))
                    EventAction.Detach -> check(EventStore.updateCalendarLink(context, event, 0, 0))
                    EventAction.CalendarDelete -> {
                        check(EventCalendar.remove(context, event))
                        check(EventStore.updateCalendarLink(context, event, 0, 0))
                    }
                }
            }
        }
    }
    detail?.let { row ->
        PredictiveAlertDialog(onDismissRequest = { detail = null }, title = { Text(row.title) },
            text = { Text(featureDate(row.originalDate ?: row.date, row.originalDate != null) + "\n" + row.note) }, confirmButton = {
                TextButton(onClick = { detail = null }) { Text(featureLabel("Close", "Закрыть")) }
            })
    }
}

@Composable
private fun EventCard(row: ModernEventRow, quantities: MeasureFormat, todayLabel: String, density: InterfaceDensity,
                      onOpen: () -> Unit, onAction: (EventAction) -> Unit, onReminder: () -> Unit) {
    val context = LocalContext.current
    val spacing = density.featureSpacing
    var menu by remember { mutableStateOf(false) }
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.fillMaxWidth().padding(spacing.eventInset), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(spacing.eventGap)) {
                Text(row.title, style = MaterialTheme.typography.titleMedium)
                val date = featureDate(row.originalDate ?: row.date, row.originalDate != null)
                val years = row.age.takeIf { it >= 0 }
                val dateSummary = remember(date, years, quantities) {
                    if (years == null) date else "$date · ${quantities.formatMeasures(Measure(years, MeasureUnit.YEAR))}"
                }
                val remaining = row.daysUntil.takeIf { it >= 0 }?.let { days ->
                    remember(days, todayLabel, quantities) {
                        if (days == 0L) todayLabel else quantities.formatMeasures(Measure(days, MeasureUnit.DAY))
                    }
                }
                val note = stringResource(row.originLabel)
                if (density == InterfaceDensity.STANDARD) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(dateSummary, Modifier.weight(1f).alignByBaseline(),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (remaining != null) Text(remaining, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(note, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    InlineFeatureDetails(dateSummary, remaining, MaterialTheme.typography.bodyMedium, note, spacing.eventGap)
                }
            }
            val active = row.reminderLabel == R.string.event_reminder_on
            Icon(
                painterResource(if (active) R.drawable.ex_bell_active else R.drawable.ex_bell_muted),
                contentDescription = stringResource(row.reminderLabel),
                modifier = Modifier.size(20.dp),
                tint = when (row.reminderLabel) {
                    R.string.event_reminder_on -> MaterialTheme.colorScheme.primary
                    R.string.event_reminder_blocked, R.string.event_reminder_unknown -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.outline
                },
            )
            if (row.editable) Box {
                val options = featureLabel("Event actions", "Действия с событием")
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ex_symbol_more), contentDescription = options)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val event = row.record!!
                    if (row.daysUntil >= 0 || event.reminder) DropdownMenuItem(text = { Text(if (event.reminder) featureLabel("Turn off reminder", "Отключить напоминание")
                        else featureLabel("Turn on reminder", "Включить напоминание")) },
                        onClick = { menu = false; onReminder() })
                    if (event.calendarId > 0) {
                        DropdownMenuItem(text = { Text(featureLabel("Disconnect calendar", "Отключить связь с календарём")) },
                            onClick = { menu = false; onAction(EventAction.Detach) })
                        if (row.calendarLinked && event.calendarEventId > 0 && context.canWriteCalendar()) {
                            DropdownMenuItem(text = { Text(featureLabel("Delete from calendar only", "Удалить только из календаря")) },
                                onClick = { menu = false; onAction(EventAction.CalendarDelete) })
                        }
                    }
                    DropdownMenuItem(text = { Text(if (event.calendarId > 0) featureLabel("Delete from device", "Удалить с устройства")
                        else featureLabel("Delete", "Удалить")) }, onClick = { menu = false; onAction(EventAction.Delete) })
                }
            }
        }
    }
}

@Composable
internal fun FeatureCalendarPicker(writableOnly: Boolean, includeLocal: Boolean, close: () -> Unit,
                                   requestAccess: (() -> Unit)? = null,
                                   choose: (EventCalendar.CalendarOption?) -> Unit) {
    val context = LocalContext.current
    val selected = remember(context) { EventCalendar.selectedId(context) }
    val calendars by produceState<List<EventCalendar.CalendarOption>?>(null, writableOnly) {
        value = withContext(Dispatchers.IO) { runCatching { EventCalendar.calendars(context).filter { !writableOnly || it.writable } }
            .getOrDefault(emptyList()) }
    }
    PredictiveAlertDialog(
        onDismissRequest = close,
        title = { Text(featureLabel("Choose calendar", "Выбрать календарь")) },
        text = {
            if (calendars == null) LinearProgressIndicator()
            else LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (requestAccess != null) {
                    item { TextButton(onClick = requestAccess) { Text(stringResource(R.string.ex_event_calendar_access)) } }
                } else if (calendars.orEmpty().isEmpty()) {
                    item { Text(if (writableOnly) featureLabel("No writable calendars", "Нет календарей для записи")
                        else featureLabel("No available calendars", "Нет доступных календарей")) }
                }
                items(calendars.orEmpty(), key = { it.id }) { row ->
                    TextButton(onClick = { choose(row) }) {
                        if (row.id == selected) {
                            Icon(painterResource(R.drawable.ex_symbol_done), contentDescription = featureLabel("Selected", "Выбран"))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(row.title)
                    }
                }
                if (includeLocal) item {
                    TextButton(onClick = { choose(null) }) { Text(featureLabel("Hide calendar entries", "Скрыть записи календаря")) }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(featureLabel("Cancel", "Отмена")) } },
    )
}
