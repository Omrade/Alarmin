package com.omrade.alarmin.expressive

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.R
import com.omrade.alarmin.birthdays.EventReminders
import com.omrade.alarmin.events.EventCalendar
import com.omrade.alarmin.events.EventDates
import com.omrade.alarmin.events.EventStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.Month
import java.time.MonthDay
import java.time.format.TextStyle

private data class EventSave(val saved: Boolean, val pending: Boolean, val refreshFailed: Boolean = false)

@Composable
internal fun EventEditorScreen(id: Long, expectedKey: String, modifier: Modifier, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loaded by produceState<Result<EventStore.Event?>?>(null, id, expectedKey) {
        value = withContext(Dispatchers.IO) { runCatching { if (id > 0) EventsData.load(context, id, expectedKey) else null } }
    }
    var saving by remember { mutableStateOf(false) }
    val backMotion = predictiveBackModifier(onBack = { if (!saving) close() }, animateBack = !saving)
    if (loaded == null || loaded?.isFailure == true) {
        Column(modifier.then(backMotion).fillMaxSize().padding(16.dp)) {
            TextButton(onClick = close) { Text(featureLabel("Back", "Назад")) }
            if (loaded == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else Text(featureLabel("This event is unavailable", "Событие сейчас недоступно"))
        }
        return
    }
    val original = loaded?.getOrNull()
    var preferredYear by rememberSaveable { mutableIntStateOf(original?.year ?: 0) }
    val initial = original?.let { EventDates.editorDate(MonthDay.of(it.month, it.day), preferredYear, LocalDate.now()) }
        ?: LocalDate.now()
    var name by rememberSaveable { mutableStateOf(original?.title.orEmpty()) }
    var dateNumber by rememberSaveable { mutableLongStateOf(initial.toEpochDay()) }
    var yearKnown by rememberSaveable { mutableStateOf(original?.year?.let { it > 0 } == true) }
    var yearly by rememberSaveable { mutableStateOf(original?.yearly ?: true) }
    var reminder by rememberSaveable { mutableStateOf(original?.reminder ?: true) }
    var calendarId by rememberSaveable { mutableLongStateOf(original?.calendarId ?: 0L) }
    var calendarTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var calendarChosen by rememberSaveable { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val date = LocalDate.ofEpochDay(dateNumber)
    val past = !yearly && date.isBefore(LocalDate.now())
    val reminderStatus by produceState(0, context) {
        value = withContext(Dispatchers.IO) { EventReminders.statusLabel(context) }
    }

    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (context.canWriteCalendar()) dialog = "calendar"
        else denied = true
    }

    fun includeYear(known: Boolean) {
        if (known && !yearKnown) {
            dateNumber = EventDates.editorDate(MonthDay.from(date), preferredYear, LocalDate.now()).toEpochDay()
        }
        yearKnown = known
    }

    fun save() {
        if (saving || name.isBlank()) return
        val title = name.trim()
        val year = if (yearKnown) date.year else 0
        val providerId = original?.takeIf { it.calendarId == calendarId }?.calendarEventId ?: 0L
        val changed = original == null || title != original.title || year != original.year ||
            date.monthValue != original.month || date.dayOfMonth != original.day || yearly != original.yearly
        val pending = calendarId > 0 && (changed || providerId == 0L || original.calendarDirty)
        val draft = EventStore.Event(id, original?.key, title, date.monthValue, date.dayOfMonth,
            year, yearly, reminder, calendarId, providerId, pending)
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val local = runCatching { EventStore.save(context, draft) }.getOrNull()
                    ?: return@withContext EventSave(saved = false, pending = false)
                val stillPending = if (pending) runCatching {
                    check(context.canWriteCalendar())
                    EventCalendar.saveLink(context, local, calendarChosen)
                }.isFailure else false
                val refresh = runCatching { EventsData.changed(context) }
                EventSave(saved = true, pending = stillPending, refreshFailed = refresh.isFailure)
            }
            saving = false
            error = !result.saved
            if (result.refreshFailed) android.widget.Toast.makeText(context,
                tr("Event saved. Check your reminder settings.",
                    "Событие сохранено. Проверьте настройки напоминаний."),
                android.widget.Toast.LENGTH_LONG).show()
            if (result.pending) dialog = "pending"
            else if (result.saved) close()
        }
    }

    Column(modifier.then(backMotion).fillMaxSize().imePadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FeatureHeading(if (id > 0) featureLabel("Event details", "Параметры события")
                else featureLabel("New event", "Новое событие"))
            OutlinedTextField(
                name, { name = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true,
                enabled = !saving, label = { Text(featureLabel("Name", "Название")) },
            )
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(featureLabel("Date and reminder", "Дата и напоминание"), style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { dialog = "date" }, enabled = !saving) { Text(featureDate(date, yearKnown)) }
                    FeatureToggle(featureLabel("Repeat yearly", "Повторять ежегодно"), yearly, {
                        yearly = it
                        if (!it) includeYear(true)
                    }, !saving)
                    FeatureToggle(featureLabel("Include year", "Указать год"), yearKnown, ::includeYear, yearly && !saving)
                    FeatureToggle(featureLabel("Reminder", "Напоминание"), reminder, { reminder = it }, !saving && !past)
                    if (past || (reminder && reminderStatus != 0 && reminderStatus != R.string.event_reminder_on)) {
                        Text(stringResource(if (past) R.string.event_reminder_expired else reminderStatus),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(featureLabel("Storage", "Хранение"), style = MaterialTheme.typography.titleMedium)
                    Text(if (calendarId > 0) calendarTitle ?: featureLabel("Calendar", "Календарь")
                        else featureLabel("On device", "На устройстве"), style = MaterialTheme.typography.bodyMedium)
                    if (calendarId > 0L) {
                        TextButton(onClick = { dialog = "detach" }, enabled = !saving) {
                            Text(featureLabel("Disconnect calendar", "Отключить связь с календарём"))
                        }
                    } else {
                        TextButton(enabled = !saving, onClick = {
                            denied = false
                            if (context.canWriteCalendar()) dialog = "calendar"
                            else calendarPermission.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                        }) { Text(featureLabel("Choose calendar", "Выбрать календарь")) }
                    }
                    if (denied) Text(featureLabel("Calendar permission was declined", "Доступ к календарю отклонён"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (error) Text(featureLabel("The event could not be saved", "Не удалось сохранить событие"),
                color = MaterialTheme.colorScheme.error)
        }
        FeatureEditorActions(close, save = ::save, enabled = name.isNotBlank(), busy = saving)
    }
    when (dialog) {
        "date" -> if (yearKnown) {
            FeatureDateDialog(date, { dialog = "" }) {
                preferredYear = it.year
                dateNumber = it.toEpochDay()
                dialog = ""
            }
        } else {
            MonthDayDialog(MonthDay.from(date), { dialog = "" }) {
                dateNumber = EventDates.editorDate(it, preferredYear, LocalDate.now()).toEpochDay()
                dialog = ""
            }
        }
        "calendar" -> FeatureCalendarPicker(writableOnly = true, includeLocal = false, close = { dialog = "" }) { chosen ->
            calendarId = chosen?.id ?: 0L
            calendarTitle = chosen?.title
            calendarChosen = chosen != null
            dialog = ""
        }
        "detach" -> FeatureConfirm(featureLabel("Disconnect from calendar?", "Отключить связь с календарём?"),
            featureLabel("The calendar entry will stay.", "Запись в календаре сохранится."),
            featureLabel("Disconnect", "Отключить"), { dialog = "" }) {
            calendarId = 0L
            calendarTitle = null
            calendarChosen = false
            dialog = ""
        }
        "pending" -> PredictiveAlertDialog(onDismissRequest = close,
            title = { Text(featureLabel("Saved on this device", "Сохранено на устройстве")) },
            text = { Text(featureLabel("The calendar update is pending. Reopen the event and save to retry.",
                "Календарь не обновился. Откройте событие и сохраните его повторно.")) },
            confirmButton = { TextButton(onClick = close) { Text(featureLabel("Close", "Закрыть")) } })
    }
}

@Composable
private fun MonthDayDialog(initial: MonthDay, close: () -> Unit, choose: (MonthDay) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    var month by rememberSaveable { mutableIntStateOf(initial.monthValue) }
    var day by rememberSaveable { mutableIntStateOf(initial.dayOfMonth) }
    var monthMenu by remember { mutableStateOf(false) }
    var dayMenu by remember { mutableStateOf(false) }
    PredictiveAlertDialog(
        onDismissRequest = close,
        title = { Text(featureLabel("Month and day", "Месяц и день")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    OutlinedButton(onClick = { monthMenu = true }) {
                        Text(Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, locale))
                    }
                    DropdownMenu(expanded = monthMenu, onDismissRequest = { monthMenu = false },
                        modifier = Modifier.heightIn(max = 320.dp)) {
                        (1..12).forEach { value ->
                            DropdownMenuItem(text = { Text(Month.of(value).getDisplayName(TextStyle.FULL_STANDALONE, locale)) },
                                onClick = { month = value; day = minOf(day, Month.of(value).maxLength()); monthMenu = false })
                        }
                    }
                }
                Box {
                    OutlinedButton(onClick = { dayMenu = true }) { Text(featureLabel("Day", "Число") + " $day") }
                    DropdownMenu(expanded = dayMenu, onDismissRequest = { dayMenu = false },
                        modifier = Modifier.heightIn(max = 320.dp)) {
                        (1..Month.of(month).maxLength()).forEach { value ->
                            DropdownMenuItem(text = { Text(value.toString()) }, onClick = { day = value; dayMenu = false })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choose(MonthDay.of(month, day)) }) { Text(featureLabel("Apply", "Готово")) } },
        dismissButton = { TextButton(onClick = close) { Text(featureLabel("Cancel", "Отмена")) } },
    )
}
