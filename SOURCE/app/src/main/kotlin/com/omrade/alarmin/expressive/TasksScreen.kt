package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.content.Context
import com.omrade.alarmin.database.DatabaseProvider.CONTENT_URI_TASKS as TaskUri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.CustomInfo.ActionKind
import com.omrade.alarmin.tasks.TaskInfo
import com.omrade.alarmin.tasks.TaskReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val TaskRepeatSaver = listSaver<RepeatOptions, Int>(
    save = { listOf(it.repeatId, it.weeklyExcludeMask, it.monthlyIncludeMask, it.workDays, it.restDays) },
    restore = { RepeatOptions(it[0], it[1], it[2], it[3], it[4]) },
)

private data class TaskRow(val id: Long, val title: String, val done: Boolean, val locked: Boolean,
                           val reminder: Boolean, val next: Long, val repeat: Int, val blocked: Boolean)

private fun loadTasks(context: Context): List<TaskRow> = buildList {
    val channels = mutableMapOf<Pair<Boolean, Boolean>, Boolean>()
    context.contentResolver.query(TaskUri, null, "_id>0", null,
        "state_id desc, notify_flag, notify_next_millis, _id")?.use { cursor ->
        while (cursor.moveToNext()) {
            val task = TaskInfo(cursor)
            val blocked = task.notifyFlag && task.stateId != 0 &&
                !channels.getOrPut(task.isNotifySoundFlag to task.isNotifyVibrateFlag) {
                    TaskReceiver.canPost(context, task.isNotifySoundFlag, task.isNotifyVibrateFlag)
                }
            add(TaskRow(task.id, task.name?.takeIf { it.isNotBlank() } ?: TaskInfo.getDefaultName(context, task.id),
                task.stateId == 0, task.lockFlag, task.notifyFlag, task.notifyNextMillis, task.repeatData.repeatId, blocked))
        }
    }
}

@Composable
fun TasksScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val revision = featureRevision(TaskUri)
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    var editorId by rememberSaveable { mutableLongStateOf(0) }
    val listState = rememberLazyListState()
    var deletion by remember { mutableStateOf<TaskRow?>(null) }
    var error by remember { mutableStateOf(false) }
    val tasks by produceState<Result<List<TaskRow>>?>(null, revision.intValue) {
        value = withContext(Dispatchers.IO) { runCatching { loadTasks(context.applicationContext) } }
    }

    fun open(action: ActionKind, id: Long) {
        editorId = id
        editor = action.name
    }
    fun change(action: () -> Boolean) {
        error = !runCatching(action).getOrDefault(false)
        if (!error) revision.intValue++
    }

    val route = editor
    if (route != null) {
        val backMotion = predictiveBackModifier(onBack = { editor = null })
        TaskEditor(ActionKind.valueOf(route), editorId, modifier.then(backMotion)) {
            editor = null
            revision.intValue++
        }
        return
    }

    val rows = tasks?.getOrNull().orEmpty()
    val density = interfaceDensity()
    AddList(modifier, featureLabel("Add task", "Добавить задачу"), { open(ActionKind.ADD, -1) }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(density.listInset),
            state = if (tasks == null) remember { LazyListState() } else listState,
            verticalArrangement = Arrangement.spacedBy(density.listGap)) {
            item {
                FeatureHeading(featureLabel("Tasks", "Задачи"))
                TextButton(onClick = { open(ActionKind.TEMPLATE, 0) }) {
                    Text(featureLabel("Task template", "Шаблон задачи"))
                }
            }
            if (error || tasks?.isFailure == true) {
                item { Text(featureLabel("The change could not be completed", "Не удалось выполнить изменение"),
                    color = MaterialTheme.colorScheme.error) }
            }
            if (tasks == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (tasks?.isSuccess == true && rows.isEmpty()) {
                item { Text(featureLabel("No tasks yet", "Задач пока нет"), style = MaterialTheme.typography.titleMedium) }
            }
            items(rows, key = { it.id }) { row ->
                TaskCard(row, density, onOpen = { open(ActionKind.EDIT, row.id) }, onDone = {
                    change { TaskInfo.createById(context, row.id)?.takeUnless { it.lockFlag }?.let {
                        it.toggleState()
                        it.saveFromUI(context)
                    } == true }
                }, onClone = { open(ActionKind.CLONE, row.id) }, onLock = {
                    change { TaskInfo.createById(context, row.id)?.let {
                        it.lockFlag = !it.lockFlag
                        it.save(context)
                    } == true }
                }, onDelete = { deletion = row })
            }
        }
    }
    deletion?.let { row ->
        FeatureConfirm(featureLabel("Delete task?", "Удалить задачу?"), row.title,
            featureLabel("Delete", "Удалить"), { deletion = null }) {
            deletion = null
            change { TaskInfo.createById(context, row.id)?.deleteFromUI(context) == true }
        }
    }
}

@Composable
private fun TaskCard(row: TaskRow, density: InterfaceDensity, onOpen: () -> Unit, onDone: () -> Unit,
                     onClone: () -> Unit, onLock: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val spacing = density.featureSpacing
    var menu by remember { mutableStateOf(false) }
    val status = when {
        row.done -> featureLabel("Completed", "Выполнено")
        row.blocked -> stringResource(R.string.task_reminder_blocked)
        row.reminder && row.next > 0L -> {
            val due = Instant.ofEpochMilli(row.next).atZone(ZoneId.systemDefault())
            val time = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(row.next))
            featureDate(due.toLocalDate()) + " · " + time
        }
        row.reminder -> featureLabel("Reminder enabled", "Напоминание включено")
        else -> featureLabel("No reminder", "Без напоминания")
    }
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = if (row.done) MaterialTheme.colorScheme.surfaceContainerLow
            else MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.fillMaxWidth().padding(spacing.taskInset), verticalAlignment = Alignment.CenterVertically) {
            val toggle = if (row.done) featureLabel("Mark active", "Вернуть в работу") else featureLabel("Complete task", "Завершить задачу")
            Checkbox(checked = row.done, onCheckedChange = { onDone() }, enabled = !row.locked,
                modifier = Modifier.semantics { contentDescription = toggle })
            Column(Modifier.weight(1f).padding(vertical = spacing.taskInset),
                verticalArrangement = Arrangement.spacedBy(spacing.taskGap)) {
                Text(row.title, style = MaterialTheme.typography.titleMedium,
                    textDecoration = if (row.done) TextDecoration.LineThrough else null)
                val repetition = if (row.reminder && row.repeat != RepeatOptions.ONCE && !row.done) repeatLabel(row.repeat) else null
                val lock = if (row.locked) featureLabel("Locked", "Заблокирована") else null
                if (density == InterfaceDensity.STANDARD) {
                    Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (repetition != null) Text(repetition, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                    if (lock != null) Text(lock, style = MaterialTheme.typography.labelMedium)
                } else {
                    InlineFeatureDetails(status, repetition, MaterialTheme.typography.labelMedium, lock, spacing.taskGap)
                }
            }
            Box {
                val options = featureLabel("Task actions", "Действия с задачей")
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ex_symbol_more), contentDescription = options)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(featureLabel("Duplicate", "Создать копию")) },
                        onClick = { menu = false; onClone() })
                    DropdownMenuItem(text = { Text(if (row.locked) featureLabel("Unlock", "Разблокировать")
                        else featureLabel("Lock", "Заблокировать")) }, onClick = { menu = false; onLock() })
                    DropdownMenuItem(text = { Text(featureLabel("Delete", "Удалить")) }, enabled = !row.locked,
                        onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
internal fun TaskEditor(kind: ActionKind, id: Long, modifier: Modifier, close: () -> Unit) {
    val context = LocalContext.current
    val loaded by produceState<Result<TaskInfo?>?>(null, kind, id) {
        value = withContext(Dispatchers.IO) { runCatching { TaskInfo.createFor(context.applicationContext, kind, id) } }
    }
    val task = loaded?.getOrNull()
    if (task == null) {
        Column(modifier.fillMaxSize().padding(16.dp)) {
            TextButton(onClick = close) { Text(featureLabel("Back", "Назад")) }
            if (loaded == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else Text(featureLabel("This task is unavailable", "Задача сейчас недоступна"))
        }
        return
    }
    val zone = ZoneId.systemDefault()
    val initial = Instant.ofEpochMilli(task.notifyStartMillis.takeIf { it > 0 } ?: System.currentTimeMillis()).atZone(zone)
    var title by rememberSaveable { mutableStateOf(task.name.orEmpty()) }
    var reminder by rememberSaveable { mutableStateOf(task.notifyFlag) }
    var sound by rememberSaveable { mutableStateOf(task.isNotifySoundFlag) }
    var vibration by rememberSaveable { mutableStateOf(task.isNotifyVibrateFlag) }
    var day by rememberSaveable { mutableLongStateOf(initial.toLocalDate().toEpochDay()) }
    var minute by rememberSaveable { mutableIntStateOf(initial.hour * 60 + initial.minute) }
    var repeat by rememberSaveable(stateSaver = TaskRepeatSaver) { mutableStateOf(RepeatOptions(task.repeatData)) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val editable = !task.lockFlag || kind == ActionKind.CLONE
    val date = LocalDate.ofEpochDay(day)
    val time = LocalTime.of(minute / 60, minute % 60)

    fun draft(template: Boolean = kind == ActionKind.TEMPLATE): TaskInfo {
        val item = TaskInfo.createFor(context, kind, id) ?: throw IllegalStateException("Task disappeared")
        item.setName(title)
        item.notifyFlag = reminder
        item.setNotifySoundFlag(sound)
        item.setNotifyVibrateFlag(vibration)
        item.notifyStartMillis = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
        item.setTemplating(template)
        if (kind == ActionKind.ADD || kind == ActionKind.CLONE) item.stateId = 1
        repeat.applyTo(item.repeatData)
        return item
    }

    Column(modifier.fillMaxSize().imePadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FeatureHeading(if (kind == ActionKind.TEMPLATE) featureLabel("Task template", "Шаблон задачи")
                else featureLabel("Task details", "Параметры задачи"))
            if (kind != ActionKind.TEMPLATE) OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(),
                label = { Text(featureLabel("Name", "Название")) }, singleLine = true, enabled = editable)
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FeatureToggle(featureLabel("Reminder", "Напоминание"), reminder, { reminder = it }, editable)
                    if (reminder) {
                        OutlinedButton(onClick = { dialog = "date" }, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                            Text(featureDate(date))
                        }
                        OutlinedButton(onClick = { dialog = "time" }, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                            Text(time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)))
                        }
                        FeatureToggle(featureLabel("Sound", "Звук"), sound, { sound = it }, editable)
                        FeatureToggle(featureLabel("Vibration", "Вибрация"), vibration, { vibration = it }, editable)
                        TextButton(onClick = { error = runCatching { TaskReceiver.example(context, draft()) }.isFailure },
                            enabled = editable) { Text(featureLabel("Preview reminder", "Пример напоминания")) }
                    }
                }
            }
            if (reminder) ModernRepeatEditor(repeat, { repeat = it }, enabled = editable)
            if (kind != ActionKind.TEMPLATE && editable) {
                OutlinedButton(onClick = { dialog = "template" }) { Text(featureLabel("Save as template", "Сохранить как шаблон")) }
            }
            if (error) Text(featureLabel("The task could not be saved", "Не удалось сохранить задачу"),
                color = MaterialTheme.colorScheme.error)
        }
        FeatureEditorActions(close, save = if (!editable) null else ({
            error = !runCatching { draft().saveEditor(context, kind) }.getOrDefault(false)
            if (!error) close()
        }))
    }
    when (dialog) {
        "date" -> FeatureDateDialog(date, { dialog = "" }) { day = it.toEpochDay(); dialog = "" }
        "time" -> FeatureTimeDialog(time, { dialog = "" }) { minute = it.hour * 60 + it.minute; dialog = "" }
        "template" -> FeatureConfirm(featureLabel("Replace task template?", "Заменить шаблон задачи?"),
            featureLabel("New tasks will use these reminder settings and repeats.", "Новые задачи получат эти настройки напоминания и повтора."),
            featureLabel("Save", "Сохранить"), { dialog = "" }) {
            dialog = ""
            error = !runCatching { draft(true).saveEditor(context, ActionKind.TEMPLATE) }.getOrDefault(false)
        }
    }
}
