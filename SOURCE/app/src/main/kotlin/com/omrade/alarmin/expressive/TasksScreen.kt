package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.content.Context
import com.omrade.alarmin.database.DatabaseProvider.CONTENT_URI_TASKS as TaskUri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.database.DatabaseProvider.CONTENT_URI_TASK_TRASH as TrashUri
import com.omrade.alarmin.tasks.TaskActions
import androidx.compose.ui.draw.rotate
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
                           val reminder: Boolean, val next: Long, val repeat: Int, val blocked: Boolean,
                           val parent: Long, val deadline: Long, val deleted: Long)

private fun loadTasks(context: Context, trash: Boolean): List<TaskRow> = buildList {
    val channels = mutableMapOf<Pair<Boolean, Boolean>, Boolean>()
    val uri = if (trash) TrashUri else TaskUri
    checkNotNull(context.contentResolver.query(uri, null, "_id>0", null,
        "state_id desc, notify_flag, notify_next_millis, _id")).use { cursor ->
        while (cursor.moveToNext()) {
            val task = TaskInfo(cursor)
            val blocked = !trash && task.notifyFlag && task.stateId != 0 &&
                !channels.getOrPut(task.isNotifySoundFlag to task.isNotifyVibrateFlag) {
                    TaskReceiver.canPost(context, task.isNotifySoundFlag, task.isNotifyVibrateFlag)
                }
            add(TaskRow(task.id, task.name?.takeIf { it.isNotBlank() } ?: TaskInfo.getDefaultName(context, task.id),
                task.stateId == 0, task.lockFlag, task.notifyFlag, task.notifyNextMillis, task.repeatData.repeatId,
                blocked, task.parentId, task.dueDay, task.trashedAt))
        }
    }
    if (trash) sortByDescending { it.deleted }
}

// A deleted child can be in the bin without its parent. Never hide such a row.
private class TaskTree(rows: List<TaskRow>, nested: Boolean) {
    val children = rows.filter { it.parent > 0L }.groupBy { it.parent }
    private val roots = rows.filter { it.parent == 0L }.mapTo(hashSetOf()) { it.id }
    val parents = if (nested) roots else emptySet()
    private val top = if (nested) rows.filter { it.parent !in roots } else rows
    fun visible(collapsed: Set<Long>) = buildList {
        for (row in top) {
            add(row)
            if (row.id in parents && row.id !in collapsed) addAll(children[row.id].orEmpty())
        }
    }
}

@Composable
internal fun TasksScreen(modifier: Modifier, editor: MutableState<EditorRoute?>, trash: MutableState<Boolean>) {
    val context = LocalContext.current
    val revision = featureRevision(TaskUri, TrashUri)
    var route by editor
    val listState = rememberLazyListState()
    val binState = rememberLazyListState()
    var folded by rememberSaveable { mutableStateOf(longArrayOf()) }
    val collapsed = remember(folded) { folded.toSet() }
    val active = route
    if (active != null) {
        TaskEditor(active.action, active.id, modifier) {
            route = null
            revision.intValue++
        }
        return
    }

    val bin = trash.value
    val nested = UiSettings.subtasks(context)
    val tasks by key(bin) {
        produceState<Result<List<TaskRow>>?>(null, revision.intValue) {
            value = withContext(Dispatchers.IO) { runCatching { loadTasks(context.applicationContext, bin) } }
        }
    }
    val rows = tasks?.getOrNull().orEmpty()
    val tree = remember(rows, nested) { TaskTree(rows, nested) }
    val density = interfaceDensity()
    val host = remember(bin) { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var messageJob by remember { mutableStateOf<Job?>(null) }
    val undo = featureLabel("Undo", "Отменить")
    val moved = featureLabel("Task moved to trash", "Задача в корзине")
    val failed = featureLabel("Could not change the task", "Не удалось изменить задачу")
    val locked = featureLabel("Unlock the subtasks first", "Сначала разблокируйте подзадачи")

    fun message(text: String, restore: Long? = null) {
        messageJob?.cancel()
        messageJob = scope.launch {
            if (host.showSnackbar(text, if (restore != null) undo else null,
                    duration = if (restore != null) SnackbarDuration.Long else SnackbarDuration.Short)
                == SnackbarResult.ActionPerformed && restore != null) {
                val ok = withContext(Dispatchers.IO) {
                    runCatching { TaskActions.restore(context.applicationContext, restore) }.getOrDefault(false)
                }
                revision.intValue++
                if (!ok) host.showSnackbar(failed)
            }
        }
    }
    fun change(action: () -> Boolean) {
        if (!busy && !runCatching(action).getOrDefault(false)) message(failed)
        revision.intValue++
    }
    fun update(deleted: Long? = null, action: (Context) -> Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) { runCatching { action(context.applicationContext) }.getOrDefault(false) }
                revision.intValue++
                if (!ok) message(failed)
                else if (deleted != null) message(moved, deleted)
            } finally { busy = false }
        }
    }
    fun open(action: ActionKind, id: Long) {
        if (busy) return
        if (action == ActionKind.ADD && id > 0) folded = (collapsed - id).toLongArray()
        messageJob?.cancel()
        route = EditorRoute(action, id)
    }

    if (bin) {
        val motion = predictiveBackModifier(onBack = { trash.value = false })
        TaskTrash(modifier.then(motion), density, binState, tasks, tree, host,
            restore = { id -> update { TaskActions.restore(it, id) } },
            erase = { id -> update { if (id == 0L) TaskActions.emptyTrash(it) else TaskActions.purge(it, id) } })
        return
    }
    val visible = remember(tree, collapsed) { tree.visible(collapsed) }
    val enableSwipes = UiSettings.taskSwipes(context)
    val left = if (enableSwipes) UiSettings.taskSwipe(context, true) else 0
    val right = if (enableSwipes) UiSettings.taskSwipe(context, false) else 0
    AddList(modifier, featureLabel("Add task", "Добавить задачу"), { open(ActionKind.ADD, -1) }) { fabClearance ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = density.listInset,
            end = density.listInset, top = density.listInset, bottom = fabClearance + 16.dp),
            state = if (tasks == null) remember { LazyListState() } else listState,
            verticalArrangement = Arrangement.spacedBy(density.listGap)) {
            if (tasks?.isFailure == true) {
                item { Text(featureLabel("Could not load tasks", "Не удалось загрузить задачи"),
                    color = MaterialTheme.colorScheme.error) }
            }
            if (tasks == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (tasks?.isSuccess == true && rows.isEmpty()) {
                item { Text(featureLabel("No tasks yet", "Задач пока нет"), style = MaterialTheme.typography.titleMedium) }
            }
            items(visible, key = { it.id }) { row ->
                val children = tree.children[row.id].orEmpty()
                fun perform(action: Int) {
                    if (row.locked) return
                    when (action) {
                        1 -> if (children.any { it.locked }) message(locked)
                             else update(row.id) { TaskActions.trash(it, row.id) }
                        2 -> update { TaskActions.today(it, row.id) }
                    }
                }
                Box(Modifier.padding(start = if (row.parent in tree.parents) 24.dp else 0.dp)) {
                    TaskSwipe(if (row.locked) 0 else left, if (row.locked) 0 else right, ::perform) {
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
                        }, onDelete = { perform(1) }, onToday = { perform(2) },
                            onAddChild = if (row.id in tree.parents) ({ open(ActionKind.ADD, row.id) }) else null,
                            childCount = if (nested) children.size else 0, folded = row.id in collapsed,
                            onFold = {
                                folded = (if (row.id in collapsed) collapsed - row.id else collapsed + row.id).toLongArray()
                            })
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().padding(horizontal = 12.dp).padding(bottom = fabClearance)) {
            SnackbarHost(host, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun TaskTrash(modifier: Modifier, density: InterfaceDensity, state: LazyListState,
                      result: Result<List<TaskRow>>?, tree: TaskTree, host: SnackbarHostState,
                      restore: (Long) -> Unit, erase: (Long) -> Unit) {
    val rows = remember(tree) { tree.visible(emptySet()) }
    var permanent by remember { mutableStateOf<TaskRow?>(null) }
    var clearAll by remember { mutableStateOf(false) }
    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = if (result == null) remember { LazyListState() } else state,
            contentPadding = PaddingValues(density.listInset), verticalArrangement = Arrangement.spacedBy(density.listGap)) {
            item {
                when {
                    result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    result.isFailure -> Text(featureLabel("Could not open trash", "Не удалось открыть корзину"))
                    rows.isEmpty() -> Text(featureLabel("Trash is empty", "Корзина пуста"),
                        style = MaterialTheme.typography.titleMedium)
                    else -> TextButton(onClick = { clearAll = true }) {
                        Icon(painterResource(R.drawable.ex_symbol_trash), null)
                        Spacer(Modifier.width(8.dp))
                        Text(featureLabel("Empty trash", "Очистить корзину"))
                    }
                }
            }
            items(rows, key = { it.id }) { row ->
                val children = tree.children[row.id].orEmpty()
                Card(Modifier.fillMaxWidth().padding(start = if (row.parent in tree.parents) 24.dp else 0.dp),
                    shape = MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().padding(density.featureSpacing.taskInset),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(8.dp)) {
                            Text(row.title, style = MaterialTheme.typography.titleMedium)
                            val date = Instant.ofEpochMilli(row.deleted).atZone(ZoneId.systemDefault()).toLocalDate()
                            Text(featureDate(date), style = MaterialTheme.typography.bodyMedium)
                            if (children.isNotEmpty()) Text(featureLabel("Subtasks", "Подзадачи") + " · " + children.size,
                                style = MaterialTheme.typography.labelMedium)
                        }
                        IconButton(onClick = { restore(row.id) }) {
                            Icon(painterResource(R.drawable.ex_symbol_restore_task),
                                featureLabel("Restore", "Восстановить") + " · " + row.title)
                        }
                        IconButton(onClick = { permanent = row }) {
                            Icon(painterResource(R.drawable.ex_symbol_trash),
                                featureLabel("Delete permanently", "Удалить навсегда") + " · " + row.title,
                                tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        SnackbarHost(host, Modifier.align(Alignment.BottomCenter))
    }
    val selected = permanent
    if (selected != null || clearAll) {
        val detail = when {
            selected == null -> featureLabel("All tasks in trash will be permanently deleted.",
                "Все задачи из корзины будут удалены без возможности восстановления.")
            !tree.children[selected.id].isNullOrEmpty() -> featureLabel(
                "“" + selected.title + "” and all its subtasks in trash will be permanently deleted.",
                "«" + selected.title + "» и все её подзадачи в корзине будут удалены без возможности восстановления.")
            else -> selected.title
        }
        fun cancel() { permanent = null; clearAll = false }
        FeatureConfirm(if (clearAll) featureLabel("Empty trash?", "Очистить корзину?")
            else featureLabel("Delete permanently?", "Удалить навсегда?"), detail,
            featureLabel("Delete permanently", "Удалить навсегда"), ::cancel) {
            erase(selected?.id ?: 0L)
            cancel()
        }
    }
}

@Composable
private fun TaskCard(row: TaskRow, density: InterfaceDensity, onOpen: () -> Unit, onDone: () -> Unit,
                     onClone: () -> Unit, onLock: () -> Unit, onDelete: () -> Unit, onToday: () -> Unit,
                     onAddChild: (() -> Unit)?, childCount: Int, folded: Boolean, onFold: () -> Unit) {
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
                if (row.deadline != 0L) {
                    val day = LocalDate.ofEpochDay(row.deadline)
                    val due = if (day == LocalDate.now()) featureLabel("Today", "Сегодня") else featureDate(day)
                    Text(featureLabel("Due", "Срок") + " · " + due, style = MaterialTheme.typography.labelLarge,
                        color = if (!row.done && day < LocalDate.now()) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary)
                }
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
            if (childCount > 0) {
                val label = if (folded) featureLabel("Expand subtasks", "Развернуть подзадачи")
                    else featureLabel("Collapse subtasks", "Свернуть подзадачи")
                IconButton(onClick = onFold) {
                    Icon(painterResource(R.drawable.ex_symbol_expand), label + " · " + childCount,
                        Modifier.rotate(if (folded) 0f else 180f))
                }
            }
            Box {
                val options = featureLabel("Task actions", "Действия с задачей")
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ex_symbol_more), contentDescription = options)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(featureLabel("Today", "Сегодня")) }, enabled = !row.locked,
                        onClick = { menu = false; onToday() })
                    if (onAddChild != null) {
                        DropdownMenuItem(text = { Text(featureLabel("Add subtask", "Добавить подзадачу")) },
                            enabled = !row.locked, onClick = { menu = false; onAddChild() })
                    }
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
    val childOf = if (kind == ActionKind.ADD && id > 0) id else 0L
    val sourceId = if (kind == ActionKind.ADD) -1L else id
    val loaded by produceState<Result<TaskInfo?>?>(null, kind, id) {
        value = withContext(Dispatchers.IO) { runCatching { TaskInfo.createFor(context.applicationContext, kind, sourceId) } }
    }
    val task = loaded?.getOrNull()
    if (task == null) {
        Column(modifier.then(predictiveBackModifier(close)).fillMaxSize().padding(16.dp)) {
            TextButton(onClick = close) { Text(featureLabel("Back", "Назад")) }
            if (loaded == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else Text(featureLabel("This task is unavailable", "Задача сейчас недоступна"))
        }
        return
    }
    val zone = ZoneId.systemDefault()
    val initialMillis = rememberSaveable { task.notifyStartMillis.takeIf { it > 0 } ?: System.currentTimeMillis() }
    val initial = Instant.ofEpochMilli(initialMillis).atZone(zone)
    var title by rememberSaveable { mutableStateOf(task.name.orEmpty()) }
    var reminder by rememberSaveable { mutableStateOf(task.notifyFlag) }
    var sound by rememberSaveable { mutableStateOf(task.isNotifySoundFlag) }
    var vibration by rememberSaveable { mutableStateOf(task.isNotifyVibrateFlag) }
    var dueDay by rememberSaveable { mutableLongStateOf(task.dueDay) }
    var day by rememberSaveable { mutableLongStateOf(initial.toLocalDate().toEpochDay()) }
    var minute by rememberSaveable { mutableIntStateOf(initial.hour * 60 + initial.minute) }
    var repeat by rememberSaveable(stateSaver = TaskRepeatSaver) { mutableStateOf(RepeatOptions(task.repeatData)) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val editable = !task.lockFlag || kind == ActionKind.CLONE
    val date = LocalDate.ofEpochDay(day)
    val time = LocalTime.of(minute / 60, minute % 60)

    fun draft(template: Boolean = kind == ActionKind.TEMPLATE): TaskInfo {
        val item = TaskInfo.createFor(context, kind, sourceId) ?: throw IllegalStateException("Task disappeared")
        if (!template) {
            if (kind == ActionKind.ADD) item.parentId = childOf
            item.dueDay = dueDay
        }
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

    var saving by remember { mutableStateOf(false) }
    val changed = title != task.name.orEmpty() || reminder != task.notifyFlag || sound != task.isNotifySoundFlag ||
        vibration != task.isNotifyVibrateFlag || dueDay != task.dueDay || repeat != RepeatOptions(task.repeatData) ||
        day != initial.toLocalDate().toEpochDay() || minute != initial.hour * 60 + initial.minute
    val back = editorBack(editable && changed, close, saving)
    FeatureEditor(modifier.then(predictiveBackModifier(back, !saving)), close, save = if (!editable) null else ({
        if (!saving) {
            saving = true
            error = !runCatching { draft().saveEditor(context, kind) }.getOrDefault(false)
            if (error) saving = false else close()
        }
    }), busy = saving) {
        FeatureHeading(if (kind == ActionKind.TEMPLATE) featureLabel("Task template", "Шаблон задачи")
            else if (childOf > 0L) featureLabel("New subtask", "Новая подзадача")
            else featureLabel("Task details", "Параметры задачи"))
        if (kind != ActionKind.TEMPLATE) OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(),
            label = { Text(featureLabel("Name", "Название")) }, singleLine = true, enabled = editable)
        if (kind != ActionKind.TEMPLATE) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { dialog = "due" }, enabled = editable, modifier = Modifier.weight(1f)) {
                    Icon(painterResource(R.drawable.ex_symbol_event), null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (dueDay == 0L) featureLabel("Set due date", "Назначить срок")
                        else featureLabel("Due", "Срок") + " · " + featureDate(LocalDate.ofEpochDay(dueDay)))
                }
                if (dueDay != 0L && editable) IconButton(onClick = { dueDay = 0L }) {
                    Icon(painterResource(R.drawable.ex_symbol_clear), featureLabel("Clear due date", "Убрать срок"))
                }
            }
        }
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
    when (dialog) {
        "due" -> FeatureDateDialog(if (dueDay == 0L) LocalDate.now() else LocalDate.ofEpochDay(dueDay),
            { dialog = "" }) { dueDay = it.toEpochDay(); dialog = "" }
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
