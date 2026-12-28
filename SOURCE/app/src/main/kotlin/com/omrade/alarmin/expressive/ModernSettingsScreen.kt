package com.omrade.alarmin.expressive

import com.omrade.alarmin.clock.ClockTool
import com.omrade.alarmin.clock.Stopwatch.Command
import com.omrade.alarmin.clock.StopwatchOptions
import com.omrade.alarmin.R

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.preference.PreferenceManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.omrade.alarmin.AlarmDefaults
import com.omrade.alarmin.AlarmVibrationPattern
import com.omrade.alarmin.CustomInfo
import com.omrade.alarmin.PlatformAlarm
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.UserLog
import com.omrade.alarmin.language.LanguageUtils
import com.omrade.alarmin.birthdays.BirthdayReceiver
import com.omrade.alarmin.birthdays.ReminderNotifications
import com.omrade.alarmin.events.EventCalendar
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val LOG_NAME = "alarmin.log"

@Composable
fun SettingsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val app = context.applicationContext
    var settings by remember { mutableStateOf<Bundle?>(null) }
    var defaults by remember { mutableStateOf<AlarmDefaults?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var advanced by remember { mutableStateOf(UiSettings.advanced(app)) }
    var showLabels by remember { mutableStateOf(UiSettings.sectionLabels(app)) }
    var subtasks by remember { mutableStateOf(UiSettings.subtasks(app)) }
    var swipes by remember { mutableStateOf(UiSettings.taskSwipes(app)) }
    val swipeLabels = stringArrayResource(R.array.a4_swipe_actions)
    var leftSwipe by remember { mutableIntStateOf(UiSettings.taskSwipe(app, true)) }
    var rightSwipe by remember { mutableIntStateOf(UiSettings.taskSwipe(app, false)) }
    var iconOnly by remember { mutableStateOf(UiSettings.iconOnly(app)) }
    var category by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    val search = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && UiSettings.advanced(app)) {
            val id = SettingsSearchActivity.selection(result.data)
            SettingsSection.entries.firstOrNull { it.id == id }?.let { category = it }
        }
    }
    val sectionScroll = key(category) { rememberScrollState() }
    var panel by rememberSaveable { mutableStateOf("") }
    val rootScroll = key(advanced) { rememberScrollState() }
    var dialog by rememberSaveable { mutableStateOf("") }
    var writeFailures by remember { mutableIntStateOf(0) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var logText by remember { mutableStateOf("") }
    var requested by rememberSaveable { mutableStateOf("") }
    var accessVersion by remember { mutableIntStateOf(0) }
    val vibrator = remember(app) { AlarmVibrationPattern.hasVibrator(app) }
    val appUri = remember(app) { Uri.fromParts("package", app.packageName, null) }
    val failed = settingsCopy("The settings could not be saved.", "Не удалось сохранить настройки.")
    val missingFolder = settingsCopy(
        "Android does not allow access to this folder as a log file path. Choose app storage or an accessible path.",
        "Android не разрешает доступ к этой папке как к пути журнала. Выберите папку приложения или доступный путь.",
    )
    val calendarAccess = settingsCopy("Calendar access was declined.", "Доступ к календарю отклонён.")
    var calendars by remember { mutableStateOf<List<EventCalendar.CalendarOption>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf(0L) }

    // Enter the queue on the click itself. A fast Back or rotation must not
    // cancel an already accepted value or open the alarm list with old flags.
    fun save(write: suspend () -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                settingsMutex.withLock {
                    try {
                        write()
                    } catch (_: Exception) {
                        settings = withContext(Dispatchers.IO) { runCatching { readSettings(app) }.getOrNull() } ?: settings
                        writeFailures++
                        Toast.makeText(app, failed, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    fun patch(key: String, value: Any) {
        save {
            val before = settings ?: withContext(Dispatchers.IO) { readSettings(app) }
            val saved = withContext(Dispatchers.IO) { storeSetting(app, before, key, value) }
            settings = saved
            if ((key == TASKS_VISIBLE || key == EVENTS_VISIBLE) && saved.getInt(key) != value)
                Toast.makeText(app, R.string.nav_order_last, Toast.LENGTH_SHORT).show()
            if (before !== saved) withContext(Dispatchers.IO) { applySetting(app, key) }
        }
    }

    fun editDefaults(update: () -> Boolean) {
        save {
            defaults = withContext(Dispatchers.IO) {
                check(update())
                AlarmDefaults.read(app)
            }
        }
    }

    val tonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) editDefaults { AlarmDefaults.saveTone(app, result.data) }
    }
    fun chooseTone() {
        if (!runCatching { AlarmDefaults.hasPicker(context) }.getOrDefault(false)) {
            dialog = "basic-sound"
            return
        }
        scope.launch {
            settingsMutex.withLock {
                try {
                    tonePicker.launch(withContext(Dispatchers.IO) { AlarmDefaults.ringtoneIntent(app) })
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: RuntimeException) {
                    // The picker can disappear between resolveActivity and launch.
                    dialog = "basic-sound"
                }
            }
        }
    }

    fun afterWrites(action: () -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            settingsMutex.withLock { action() }
        }
    }

    fun goBack() {
        val root = category == null
        afterWrites {
            message = null
            if (root) onBack() else category = null
        }
    }

    fun returnFromEditor() {
        panel = ""
        settings = null
        defaults = null
        message = null
        reload++
    }

    LaunchedEffect(reload) {
        try {
            settingsMutex.withLock {
                val snapshot = withContext(Dispatchers.IO) { readSettings(app) }
                defaults = withContext(Dispatchers.IO) { runCatching { AlarmDefaults.read(app) }.getOrNull() }
                advanced = UiSettings.advanced(app)
                iconOnly = UiSettings.iconOnly(app)
                if (!advanced) category = null
                settings = snapshot
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = app.settingsCopy("Could not read settings.", "Не удалось прочитать настройки.")
        }
    }

    fun refreshNotification() {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { PlatformAlarm.refreshUpcoming(app) } }
            if (result.isFailure) message = app.settingsCopy("Could not update the notification.", "Не удалось обновить уведомление.")
        }
    }
    val sectionOrder = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        reload++
    }
    val androidSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        accessVersion++
        refreshNotification()
    }
    // Some OEM builds omit the dedicated exact alarm / full-screen settings activity.
    fun openSystemSettings(intent: Intent) {
        fun launch(target: Intent): Boolean = try {
            androidSettings.launch(target)
            true
        } catch (_: android.content.ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (launch(intent)) return
        if (intent.action != Settings.ACTION_APPLICATION_DETAILS_SETTINGS &&
            launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))) return
        Toast.makeText(app, app.settingsCopy("Open the app permissions in Android settings.",
            "Откройте разрешения приложения в настройках Android."), Toast.LENGTH_LONG).show()
    }
    fun notificationChannels() {
        openSystemSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
    val notificationPicker = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        accessVersion++
        if (granted) refreshNotification()
    }
    fun permissionsBlocked(permission: String) = requested == permission &&
        context.findSettingsActivity()?.shouldShowRequestPermissionRationale(permission) != true
    fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED && !permissionsBlocked(permission)) {
                requested = permission
                notificationPicker.launch(permission)
                return
            }
        }
        notificationChannels()
    }
    val contactsPicker = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        accessVersion++
        if (granted) scope.launch(Dispatchers.IO) { BirthdayReceiver.updateAll(context.applicationContext) }
    }
    val calendarPicker = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            panel = "calendar"
            message = null
            accessVersion++
        } else message = calendarAccess
    }
    val logFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            val selected = runCatching { writableLegacyPath(tree) }.getOrNull()
            if (selected == null) message = missingFolder else patch("log_folder", selected)
        }
    }
    val mayReadCalendar = remember(accessVersion) {
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    }
    LaunchedEffect(panel, accessVersion) {
        if (panel == "calendar" && mayReadCalendar) {
            selectedCalendar = EventCalendar.selectedId(app)
            val choices = withContext(Dispatchers.IO) {
                runCatching { EventCalendar.calendars(context.applicationContext) }.getOrDefault(emptyList())
            }
            calendars = choices
        }
    }
    fun chooseCalendar(id: Long) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                settingsMutex.withLock {
                    try {
                        if (id != EventCalendar.selectedId(app)) withContext(Dispatchers.IO) {
                            EventCalendar.select(app, id)
                            BirthdayReceiver.updateAll(app)
                        }
                        selectedCalendar = EventCalendar.selectedId(app)
                        message = null
                    } catch (_: RuntimeException) {
                        message = calendarAccess
                    }
                }
            }
        }
    }
    val current = settings
    val density = InterfaceDensity.from(current?.getInt(InterfaceDensity.KEY) ?: InterfaceDensity.STANDARD.code)
    when (panel) {
        "database" -> {
            DatabaseScreen(::returnFromEditor, modifier)
            return
        }
        "alarm-template" -> {
            val route = remember { mutableStateOf<EditorRoute?>(EditorRoute(CustomInfo.ActionKind.TEMPLATE, 0L)) }
            if (route.value == null) LaunchedEffect(Unit) { returnFromEditor() }
            else AlarmsScreen(modifier, editor = route)
            return
        }
        "task-template" -> {
            val close = { panel = "" }
            TaskEditor(CustomInfo.ActionKind.TEMPLATE, 0L, modifier, close)
            return
        }
        "language" -> {
            LanguageSettingsPage({ panel = "" }, modifier, density)
            return
        }
        "calendar" -> {
            SettingsPage(settingsCopy("Calendar", "Календарь"), { panel = "" }, modifier, settings = true, density = density) {
                SettingsGroup(settingsCopy("Calendar shown in Events", "Календарь во вкладке «События»")) {
                    SettingsChoice(settingsCopy("Do not show a calendar", "Не показывать календарь"), selectedCalendar == 0L) {
                        chooseCalendar(0L)
                    }
                    for (calendar in calendars) {
                        SettingsChoice(calendar.title, selectedCalendar == calendar.id) {
                            chooseCalendar(calendar.id)
                        }
                    }
                    if (calendars.isEmpty()) Text(
                        settingsCopy("No calendars are available on this device.", "На устройстве нет доступных календарей."),
                        Modifier.padding(16.dp),
                    )
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            return
        }
        "log" -> {
            SettingsPage(settingsCopy("Diagnostic log", "Диагностический журнал"), { panel = "" }, modifier, settings = true, density = density) {
                SelectionContainer { Text(logText.ifEmpty { settingsCopy("The log is empty.", "Журнал пуст.") }, fontFamily = FontFamily.Monospace) }
            }
            return
        }
    }

    val active = category
    val notifications = context.getSystemService(NotificationManager::class.java)
    val hasNotification = remember(accessVersion) { notifications.areNotificationsEnabled() }
    val hasContacts = remember(accessVersion) {
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }
    val engines = remember(advanced, accessVersion, reload) {
        if (advanced) installedVoices(app) else emptyMap()
    }
    val themeTitle = settingsCopy("Theme", "Тема")
    val buttonTitle = settingsCopy("Add button", "Кнопка добавления")
    val densityTitle = settingsCopy("Interface density", "Плотность интерфейса")
    val snoozeTitle = settingsCopy("Snooze duration", "Длительность откладывания")
    val voiceTitle = settingsCopy("Text-to-speech engine", "Синтезатор речи")
    val subtitle = active?.let { stringResource(it.title) }
    SettingsPage(
        subtitle ?: stableLabel("settings", settingsCopy("Settings", "Настройки")),
        ::goBack,
        modifier,
        settings = true,
        root = active == null,
        density = density,
        actions = {
            if (advanced) IconButton(onClick = {
                afterWrites { search.launch(SettingsSearchActivity.intent(context)) }
            }) {
                Icon(painterResource(R.drawable.ex_symbol_search), stringResource(R.string.search_settings_title))
            }
            SettingsModeMenu(advanced) {
                UiSettings.setAdvanced(app, it)
                advanced = UiSettings.advanced(app)
            }
        },
        // Keep the index position even when a nested editor replaces the whole page.
        scrollState = if (current == null) rememberScrollState() else if (active == null) rootScroll else sectionScroll,
    ) {
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (current == null) {
            if (message != null) TextButton(onClick = { message = null; reload++ }) {
                Text(settingsCopy("Try again", "Повторить"))
            }
            return@SettingsPage
        }
        if (active == null && advanced) {
            for (section in SettingsSection.entries) {
                if (section.available(current, engines)) SettingsCategory(section) { category = section }
            }
            return@SettingsPage
        }

        // Each simple row uses the same value and click handler on its advanced page.
        if (active == null || active == SettingsSection.Appearance) {
            SettingsGroup(if (active == null) settingsCopy("Appearance", "Оформление") else settingsCopy("Style", "Стиль")) {
                SettingsLink(settingsCopy("Interface", "Интерфейс"), "Material 3 Expressive") {
                    afterWrites { context.findSettingsActivity()?.let(UiSettings::choose) }
                }
                SettingsLink(themeTitle, themeLabel(current.getString(APPEARANCE_MODE))) { dialog = APPEARANCE_MODE }
                if (active != null) {
                    if (Build.VERSION.SDK_INT >= 31) {
                        LegacyToggle(WALLPAPER_COLORS, settingsCopy("Wallpaper colors", "Цвета обоев"), current, ::patch)
                    }
                    SettingsLink(buttonTitle, buttonLabel(iconOnly)) { dialog = "add-button" }
                    SettingsLink(densityTitle, density.label()) { dialog = InterfaceDensity.KEY }
                    SettingsLink(stableLabel("language", settingsCopy("Language", "Язык"))) { panel = "language" }
                }
            }
            if (active != null) SettingsGroup(settingsCopy("Home screen", "Главный экран")) {
                LegacyToggle(NEAREST_VISIBLE, settingsCopy("Show next alarm card",
                    "Показывать карточку ближайшего будильника"), current, ::patch)
                SettingsLink(stringResource(R.string.a4_section_labels),
                    stringArrayResource(R.array.a4_label_modes)[if (showLabels) 0 else 1]) { dialog = "section-labels" }
                for (drum in listOf(false, true)) {
                    val title = stringResource(if (drum) R.string.a4_drum_theme else R.string.a4_dial_theme)
                    val modes = stringArrayResource(R.array.a4_face_modes)
                    var selection by remember(drum) { mutableIntStateOf(UiSettings.componentTheme(app, drum)) }
                    val name = if (drum) "drum-theme" else "dial-theme"
                    SettingsLink(title, modes[selection]) { dialog = name }
                    if (dialog == name) SettingsDialog(title, { dialog = "" }) {
                        modes.forEachIndexed { index, label ->
                            SettingsChoice(label, selection == index) {
                                UiSettings.setComponentTheme(app, drum, index)
                                selection = index
                                dialog = ""
                            }
                        }
                    }
                }
                LegacyToggle("ignore_screen_rotation", stableLabel("ignore_screen_rotation", "Ignore screen rotation"), current, ::patch)
            }
        }
        if (active == null || active == SettingsSection.Navigation) {
            SettingsGroup(stringResource(R.string.nav_category)) {
                SettingsLink(stringResource(R.string.nav_order_title)) {
                    afterWrites { sectionOrder.launch(Intent(context, NavigationOrderActivity::class.java)) }
                }
                SettingsLink(stringResource(R.string.a4_section_labels),
                    stringArrayResource(R.array.a4_label_modes)[if (showLabels) 0 else 1]) { dialog = "section-labels" }
            }
        }
        if (active == null || active == SettingsSection.Alarms) {
            if (active != null) SettingsGroup(stringResource(R.string.settings_time_picker)) {
                for (option in TimePickerOption.entries) TimePickerPreference(option)
            }
            SettingsGroup(stringResource(if (active == null) R.string.alarms else R.string.cs_new_alarms)) {
                if (active == null) TimePickerPreference(TimePickerOption.Method)
                val template = defaults
                if (template == null) {
                    SettingsLink(settingsCopy("Retry loading the template", "Загрузить шаблон ещё раз")) { reload++ }
                } else {
                    SettingsLink(settingsCopy("Ringtone", "Мелодия"), template.soundLabel, open = ::chooseTone)
                    if (vibrator) SettingsSwitch(settingsCopy("Vibration", "Вибрация"), template.vibration) { on ->
                        editDefaults { AlarmDefaults.setVibration(app, on) }
                    }
                    SettingsLink(snoozeTitle, snoozeLabel(template.snooze)) { dialog = "snooze" }
                }
                if (active != null) {
                    SettingsLink(settingsCopy("Alarm template", "Шаблон будильника"),
                        settingsCopy("Volume, patterns, delays, repeats and more.",
                            "Громкость, рисунок вибрации, задержки, повторы и другие параметры.")) {
                        afterWrites { panel = "alarm-template" }
                    }
                }
            }
            if (active != null) AlarmSettings(current, accessVersion, ::patch) { action ->
                openSystemSettings(Intent(action, appUri))
            }
        }
        if (active == SettingsSection.Stop) StopSettings(current, ::patch)
        if (active == null || active == SettingsSection.Notifications) {
            SettingsGroup(if (active == null) settingsCopy("Notifications", "Уведомления")
                else settingsCopy("Upcoming alarm", "Ближайший будильник")) {
                SettingsSwitch(settingsCopy("Upcoming alarm notification", "Уведомление о ближайшем будильнике"),
                    current.getInt(NotificationOptions.MESSAGE) != 0,
                    when {
                        !hasNotification -> stringResource(R.string.event_reminder_blocked)
                        active != null -> stringResource(R.string.ex_alarm_message_summary)
                        else -> null
                    },
                ) { on ->
                    patch(NotificationOptions.MESSAGE, if (on) 1 else 0)
                    if (on && !hasNotification) requestNotifications()
                }
                if (active != null && current.getInt(NotificationOptions.MESSAGE) != 0) {
                    UpcomingSettings(current, ::patch) { dialog = it }
                }
                if (active == null) WearAlarmSetting(current, ::patch, hasNotification, ::requestNotifications)
            }
            if (active != null) SettingsGroup(settingsCopy("Display", "Отображение")) {
                WearAlarmSetting(current, ::patch, hasNotification, ::requestNotifications)
                NotificationToggle(NotificationOptions.COUNTDOWN, R.string.ex_alarm_countdown,
                    R.string.ex_alarm_countdown_summary, current, ::patch)
                SettingsLink(settingsCopy("Notification channels", "Каналы уведомлений"),
                    if (hasNotification) settingsCopy("Manage in Android", "Настроить в Android")
                    else settingsCopy("Notifications are off in Android", "В Android отключены уведомления"),
                    open = ::requestNotifications)
            }
        }
        if (active == null || active == SettingsSection.Events) {
            SettingsGroup(if (active == null) settingsCopy("Tasks and events", "Задачи и события")
                else settingsCopy("Sections", "Разделы")) {
                LegacyToggle(TASKS_VISIBLE, settingsCopy("Show Tasks", "Показывать раздел Задачи"), current, ::patch)
                LegacyToggle(EVENTS_VISIBLE, settingsCopy("Show Events", "Показывать раздел События"), current, ::patch)
                if (active != null) SettingsLink(settingsCopy("Task template", "Шаблон задачи"),
                    settingsCopy("Reminders and repeat rules for new tasks.", "Напоминания и повторы для новых задач.")) {
                    afterWrites { panel = "task-template" }
                }
            }
            SettingsGroup(stringResource(R.string.a4_tools)) {
                ClockTool.entries.forEach { tool ->
                    key(tool) { ClockToolSettings(tool, advanced = active != null) }
                }
            }
            if (active != null) {
                SettingsGroup(settingsCopy("Tasks", "Задачи")) {
                    SettingsSwitch(stringResource(R.string.a4_subtasks), subtasks) {
                        UiSettings.setSubtasks(app, it)
                        subtasks = it
                    }
                    SettingsSwitch(stringResource(R.string.a4_task_swipes), swipes) {
                        UiSettings.setTaskSwipes(app, it)
                        swipes = it
                    }
                    if (swipes) {
                        SettingsLink(stringResource(R.string.a4_task_swipe_left), swipeLabels[leftSwipe]) { dialog = "left-swipe" }
                        SettingsLink(stringResource(R.string.a4_task_swipe_right), swipeLabels[rightSwipe]) { dialog = "right-swipe" }
                    }
                }
                val sound = current.getInt("birthdays_notify_sound_flag") != 0
                val vibrate = current.getInt("birthdays_notify_vibrate_flag") != 0
                val channel = ReminderNotifications.channelId(false, sound, vibrate)
                val blocked = remember(channel, accessVersion) {
                    notifications.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE
                }
                EventSettings(current, vibrator, writeFailures, hasNotification && !blocked, ::patch, { dialog = "time" }) {
                    when {
                        !notifications.areNotificationsEnabled() -> requestNotifications()
                        notifications.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE ->
                            openSystemSettings(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .putExtra(Settings.EXTRA_CHANNEL_ID, channel))
                        else -> runCatching { BirthdayReceiver.example(context, sound, vibrate) }
                            .onFailure { message = context.settingsCopy("Preview unavailable.", "Предпросмотр недоступен.") }
                    }
                }
                SettingsGroup(settingsCopy("Contacts and calendar", "Контакты и календарь")) {
                    SettingsLink(settingsCopy("Birthdays from contacts", "Дни рождения из контактов"),
                        if (hasContacts) settingsCopy("Allowed", "Доступ разрешён") else settingsCopy("Access required", "Нужен доступ")) {
                        if (hasContacts || permissionsBlocked(Manifest.permission.READ_CONTACTS)) {
                            openSystemSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri))
                        } else {
                            requested = Manifest.permission.READ_CONTACTS
                            contactsPicker.launch(Manifest.permission.READ_CONTACTS)
                        }
                    }
                    SettingsLink(settingsCopy("Calendar", "Календарь"),
                        settingsCopy("Select a calendar for Events.", "Выберите календарь для раздела «События».")) {
                        when {
                            mayReadCalendar -> panel = "calendar"
                            permissionsBlocked(Manifest.permission.READ_CALENDAR) ->
                                openSystemSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri))
                            else -> {
                                requested = Manifest.permission.READ_CALENDAR
                                calendarPicker.launch(Manifest.permission.READ_CALENDAR)
                            }
                        }
                    }
                }
            }
        }
        if (active == null || active == SettingsSection.Stopwatch) {
            StopwatchSettings(advanced = active != null)
        }
        if (active == SettingsSection.Widgets) {
            SettingsGroup(settingsCopy("Appearance", "Внешний вид")) {
                SettingsLink(stringResource(R.string.clock_widget_settings),
                    stringResource(R.string.clock_widget_settings_detail)) { dialog = "clock-widgets" }
                SettingsLink(stringResource(R.string.widget_opacity), stringResource(R.string.widget_opacity_hint)) {
                    context.startActivity(android.content.Intent(context, WidgetOpacityActivity::class.java))
                }
            }
        }
        if (active == SettingsSection.Voice) {
            val engine = current.getString("voice_tts_engine").orEmpty()
            SettingsGroup(settingsCopy("Speech", "Озвучивание")) {
                SettingsLink(voiceTitle, engines[engine]
                    ?: engine.ifBlank { settingsCopy("System default", "Системный") }) { dialog = "voice" }
            }
        }
        if (active == SettingsSection.Data) {
            SettingsGroup(settingsCopy("Data", "Данные")) {
                SettingsLink(settingsCopy("Backup and restore", "Резервное копирование"),
                    settingsCopy("Save, import or switch the working database.",
                        "Сохранить копию, импортировать или сменить рабочую базу.")) {
                    afterWrites { panel = "database" }
                }
            }
            SettingsGroup(settingsCopy("Diagnostic log", "Диагностический журнал")) {
                LegacyToggle("log_enabled", stableLabel("log_enabled_label", "Enable logging"), current, ::patch)
                SettingsLink(stableLabel("folder", "Folder"), current.getString("log_folder").takeUnless { it == app.filesDir.path }.orEmpty().ifBlank {
                    settingsCopy("App storage", "Папка приложения")
                }) { dialog = "log-folder" }
                SettingsLink(stableLabel("file", "File"), current.getString("log_filename").orEmpty().ifBlank { LOG_NAME }) {
                    dialog = "log_filename"
                }
                if (current.getInt("log_enabled") != 0) {
                    SettingsLink(stableLabel("log_open", "Open log")) {
                        scope.launch {
                            logText = withContext(Dispatchers.IO) { readLog(current) }
                            panel = "log"
                        }
                    }
                    SettingsLink(stableLabel("log_clear", "Clear log")) { dialog = "clear-log" }
                }
            }
        }
    }

    val closeDialog = { dialog = "" }
    when (dialog) {
        "clock-widgets" -> SettingsDialog(stringResource(R.string.clock_widget_settings), closeDialog) {
            val clocks = remember(context) { ClockWidgetChoice.active(context) }
            if (clocks.isEmpty()) Text(stringResource(R.string.clock_widget_empty))
            for (clock in clocks) SettingsLink(clock.label) {
                closeDialog()
                clock.edit(context)
            }
        }
        APPEARANCE_MODE -> if (current != null) {
            SettingsDialog(themeTitle, closeDialog) {
                for (value in listOf("system", "light", "dark")) {
                    SettingsChoice(themeLabel(value), current.getString(APPEARANCE_MODE) == value) {
                        patch(APPEARANCE_MODE, value)
                        closeDialog()
                    }
                }
            }
        }
        "left-swipe", "right-swipe" -> {
            val left = dialog == "left-swipe"
            SettingsDialog(stringResource(if (left) R.string.a4_task_swipe_left else R.string.a4_task_swipe_right), closeDialog) {
                swipeLabels.forEachIndexed { index, label ->
                    SettingsChoice(label, index == (if (left) leftSwipe else rightSwipe)) {
                        UiSettings.setTaskSwipe(app, left, index)
                        if (left) leftSwipe = index else rightSwipe = index
                        closeDialog()
                    }
                }
            }
        }
        "section-labels" -> SettingsDialog(stringResource(R.string.a4_section_labels), closeDialog) {
            stringArrayResource(R.array.a4_label_modes).forEachIndexed { index, label ->
                SettingsChoice(label, showLabels == (index == 0)) {
                    showLabels = index == 0
                    UiSettings.setSectionLabels(app, showLabels)
                    closeDialog()
                }
            }
        }
        "add-button" -> SettingsDialog(buttonTitle, closeDialog) {
            for (only in listOf(false, true)) {
                SettingsChoice(buttonLabel(only), iconOnly == only) {
                    UiSettings.setIconOnly(app, only)
                    iconOnly = UiSettings.iconOnly(app)
                    closeDialog()
                }
            }
        }
        "basic-sound" -> SettingsDialog(settingsCopy("Ringtone", "Мелодия"), closeDialog) {
            for (enabled in listOf(true, false)) {
                SettingsLink(if (enabled) settingsCopy("Default ringtone", "По умолчанию")
                    else settingsCopy("Silent", "Без звука")) {
                    editDefaults { AlarmDefaults.setSound(app, enabled) }
                    closeDialog()
                }
            }
        }
        "snooze" -> defaults?.let { template ->
            SettingsDialog(snoozeTitle, closeDialog) {
                val options = remember(template) { (AlarmDefaults.snoozeChoices().toList() + template.snooze).distinct().sorted() }
                for (minutes in options) {
                    SettingsChoice(snoozeLabel(minutes), minutes == template.snooze) {
                        if (minutes != template.snooze) editDefaults { AlarmDefaults.setSnooze(app, minutes) }
                        closeDialog()
                    }
                }
            }
        }
        "voice" -> if (current != null) {
            SettingsDialog(voiceTitle, closeDialog) {
                val selected = current.getString("voice_tts_engine").orEmpty()
                SettingsChoice(settingsCopy("System default", "Системный"), selected.isBlank()) {
                    patch("voice_tts_engine", "")
                    closeDialog()
                }
                for ((pkg, label) in engines) {
                    SettingsChoice(label, selected == pkg) {
                        patch("voice_tts_engine", pkg)
                        closeDialog()
                    }
                }
                SettingsLink(settingsCopy("Enter package name", "Указать имя пакета")) { dialog = "voice_tts_engine" }
            }
        }
        NotificationOptions.LEAD, NotificationOptions.AFTER -> current?.let { values ->
            val field = dialog
            if (values.getInt(NotificationOptions.MESSAGE) != 0) {
                NoticeIntervalDialog(
                    lead = field == NotificationOptions.LEAD,
                    selected = values.getInt(field),
                    density = density,
                    onDismiss = { dialog = "" },
                    onChange = { patch(field, it) },
                )
            }
        }
        InterfaceDensity.KEY -> if (current != null) {
            SettingsDialog(densityTitle, closeDialog) {
                for (option in InterfaceDensity.entries) {
                    SettingsChoice(option.label(), option == density) {
                        patch(InterfaceDensity.KEY, option.code)
                        closeDialog()
                    }
                }
            }
        }
        "time" -> current?.let { values ->
            val minutes = values.getInt("birthdays_notify_time_minutes").coerceIn(0, 1439)
            AdaptiveTimeDialog(minutes, settingsCopy("Reminder time", "Время напоминания"),
                stableLabel("done", "Done"), allowInput = false, onDismiss = { dialog = "" }) {
                patch("birthdays_notify_time_minutes", it)
                dialog = ""
            }
        }
        "voice_tts_engine", "log_filename" -> current?.let { values ->
            val field = dialog
            val voice = field == "voice_tts_engine"
            val title = if (voice) voiceTitle
                else stableLabel("file", "File")
            var input by rememberSaveable(field) { mutableStateOf(values.getString(field).orEmpty()) }
            val valid = validTextSetting(field, input.trim())
            PredictiveAlertDialog(
                onDismissRequest = { dialog = "" },
                title = { Text(title) },
                text = {
                    OutlinedTextField(
                        input, { input = it }, singleLine = true, isError = !valid,
                        label = { Text(if (voice) settingsCopy("Package name", "Имя пакета") else settingsCopy("File name", "Имя файла")) },
                        supportingText = {
                            Text(if (voice) settingsCopy("Leave blank for the system default.", "Оставьте пустым для системного синтезатора.")
                                else settingsCopy("Enter a .log file name. The default is alarmin.log.",
                                    "Введите имя с расширением .log. По умолчанию alarmin.log."))
                        },
                    )
                },
                confirmButton = {
                    TextButton(onClick = { patch(field, input.trim()); dialog = "" }, enabled = valid) {
                        Text(stableLabel("done", "Done"))
                    }
                },
                dismissButton = { TextButton(onClick = { dialog = "" }) { Text(settingsCopy("Cancel", "Отмена")) } },
            )
        }
        "clear-log" -> current?.let { values ->
            val deleted = settingsCopy("Log cleared.", "Журнал очищен.")
            val unavailable = settingsCopy("The selected log is unavailable.", "Выбранный журнал недоступен.")
            ConfirmSettings(
                settingsCopy("Delete the configured log file?", "Удалить выбранный файл журнала?"),
                settingsCopy("Delete", "Удалить"), { dialog = "" },
            ) {
                dialog = ""
                scope.launch {
                    val done = withContext(Dispatchers.IO) { runCatching { logFile(values)?.delete() == true }.getOrDefault(false) }
                    message = if (done) deleted else unavailable
                }
            }
        }
        "log-folder" -> current?.let { values ->
            var path by rememberSaveable { mutableStateOf(values.getString("log_folder").orEmpty()) }
            PredictiveAlertDialog(
                onDismissRequest = { dialog = "" },
                title = { Text(settingsCopy("Log folder", "Папка журнала")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(path, { path = it }, label = { Text(settingsCopy("Folder path", "Путь к папке")) }, singleLine = true)
                        TextButton(onClick = {
                            dialog = ""
                            runCatching { logFolderPicker.launch(null) }.onFailure { message = missingFolder }
                        }) { Text(settingsCopy("Choose folder", "Выбрать папку")) }
                        TextButton(onClick = { path = context.filesDir.path }) {
                            Text(settingsCopy("Use app storage", "Папка приложения"))
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { patch("log_folder", path.trim()); dialog = "" }, enabled = validTextSetting("log_folder", path.trim())) { Text(stableLabel("done", "Done")) } },
                dismissButton = { TextButton(onClick = { dialog = "" }) { Text(settingsCopy("Cancel", "Отмена")) } },
            )
        }
    }
}

@Composable
private fun TimePickerPreference(option: TimePickerOption) {
    val context = LocalContext.current
    val choices = stringArrayResource(option.choices)
    val title = stringResource(option.title)
    var selected by remember(option) { mutableIntStateOf(option.read(context)) }
    var open by rememberSaveable(option) { mutableStateOf(false) }
    SettingsLink(title, choices[selected]) { open = true }
    if (open) SettingsDialog(title, { open = false }) {
        choices.forEachIndexed { index, label ->
            SettingsChoice(label, selected == index) {
                option.save(context, index)
                selected = option.read(context)
                open = false
            }
        }
    }
}

@Composable
private fun SettingsDialog(title: String, dismiss: () -> Unit, content: @Composable () -> Unit) {
    PredictiveAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) { content() } },
        confirmButton = { TextButton(onClick = dismiss) { Text(settingsCopy("Cancel", "Отмена")) } },
    )
}

@Composable
private fun themeLabel(value: String?) = when (value) {
    "light" -> settingsCopy("Light theme", "Светлая тема")
    "dark" -> settingsCopy("Dark theme", "Тёмная тема")
    else -> settingsCopy("System theme", "Системная тема")
}

@Composable
private fun buttonLabel(iconOnly: Boolean) = if (iconOnly) settingsCopy("“+” icon only", "Только значок «+»")
    else settingsCopy("With label", "С подписью")

@Composable
private fun snoozeLabel(minutes: Int) = when {
    minutes == 0 -> settingsCopy("Off", "Выключено")
    minutes < 60 -> settingsCopy("$minutes min", "$minutes мин")
    minutes % 60 == 0 -> settingsCopy("${minutes / 60} h", "${minutes / 60} ч")
    else -> settingsCopy("${minutes / 60} h ${minutes % 60} min", "${minutes / 60} ч ${minutes % 60} мин")
}

@Composable
private fun ClockToolSettings(tool: ClockTool, advanced: Boolean) {
    val app = LocalContext.current.applicationContext
    var visible by remember(tool) { mutableStateOf(tool.visible(app)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visible = tool.visible(app) }
    SettingsSwitch(stringResource(tool.title), visible) {
        tool.setVisible(app, it)
        visible = tool.visible(app)
        if (visible != it) Toast.makeText(app, R.string.nav_order_last, Toast.LENGTH_SHORT).show()
    }
    if (advanced && visible && tool != ClockTool.WORLD) StyleChoice(tool)
}

@Composable
private fun StyleChoice(tool: ClockTool) {
    val app = LocalContext.current.applicationContext
    val title = stringResource(if (tool == ClockTool.TIMER) R.string.chrono_timer_style
        else R.string.chrono_stopwatch_style)
    val styles = stringArrayResource(R.array.chrono_styles)
    val selected = rememberClockStyle(tool)
    var choosing by rememberSaveable(tool.key) { mutableStateOf(false) }
    SettingsLink(title, styles[selected]) { choosing = true }
    if (choosing) SettingsDialog(title, { choosing = false }) {
        styles.forEachIndexed { index, label ->
            SettingsChoice(label, selected == index) {
                tool.setStyle(app, index)
                choosing = false
            }
        }
    }
}

@Composable
private fun StopwatchSettings(advanced: Boolean) {
    val context = LocalContext.current
    val options = remember(context) { StopwatchOptions(context) }
    var history by remember(options) { mutableStateOf(options.historyButton()) }
    var digits by remember(options) { mutableStateOf(options.digits()) }
    var enabled by remember(options) { mutableStateOf(options.enabled()) }
    val commands = remember { Command.values().asList() }
    var assignments by remember(options) { mutableStateOf(commands.associateWith(options::button)) }
    fun reload() {
        history = options.historyButton()
        digits = options.digits()
        enabled = options.enabled()
        assignments = commands.associateWith(options::button)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload() }
    SettingsGroup(stringResource(if (advanced) R.string.stopwatch_display else R.string.a4_stopwatch)) {
        if (advanced) StyleChoice(ClockTool.STOPWATCH)
        SettingsSwitch(stringResource(R.string.stopwatch_digits), digits,
            stringResource(R.string.stopwatch_digits_detail)) {
            options.setDigits(it)
            digits = it
        }
    }
    SettingsGroup(stringResource(R.string.watch_history_open)) {
        SettingsSwitch(stringResource(R.string.watch_history_button), history) {
            options.setHistoryButton(it)
            history = it
        }
    }
    SettingsGroup(stringResource(R.string.watch_controls)) {
        SettingsSwitch(stringResource(R.string.stopwatch_volume), enabled) {
            options.setEnabled(it)
            enabled = it
        }
        if (!advanced || !enabled) return@SettingsGroup
        val buttons = stringArrayResource(R.array.stopwatch_buttons)
        var choosing by rememberSaveable { mutableStateOf<Command?>(null) }
        var pending by rememberSaveable { mutableIntStateOf(-1) }
        var conflict by rememberSaveable { mutableStateOf<Command?>(null) }
        fun dismiss() {
            choosing = null
            pending = -1
            conflict = null
        }
        for (command in commands) {
            SettingsLink(stringResource(StopwatchOptions.title(command)), buttons[assignments.getValue(command)]) {
                choosing = command
            }
        }
        val command = choosing ?: return@SettingsGroup
        val title = stringResource(StopwatchOptions.title(command))
        val other = conflict
        val button = pending
        if (other == null) {
            SettingsDialog(title, ::dismiss) {
                buttons.forEachIndexed { index, label ->
                    SettingsChoice(label, index == assignments[command]) {
                        val existing = options.conflict(command, index)
                        if (existing != null) {
                            pending = index
                            conflict = existing
                        } else {
                            options.assign(command, index, null)
                            reload()
                            dismiss()
                        }
                    }
                }
            }
        } else {
            PredictiveAlertDialog(
                onDismissRequest = ::dismiss,
                title = { Text(stringResource(R.string.stopwatch_conflict)) },
                text = { Text(stringResource(R.string.stopwatch_conflict_detail,
                    buttons[button], stringResource(StopwatchOptions.title(other)), title)) },
                confirmButton = {
                    TextButton(onClick = {
                        options.assign(command, button, other)
                        reload()
                        dismiss()
                    }) { Text(stringResource(R.string.stopwatch_replace)) }
                },
                dismissButton = {
                    TextButton(onClick = ::dismiss) { Text(stringResource(android.R.string.cancel)) }
                },
            )
        }
    }
}

@Composable
private fun AlarmSettings(values: Bundle, accessVersion: Int, patch: (String, Int) -> Unit, system: (String) -> Unit) {
    val context = LocalContext.current
    SettingsGroup(settingsCopy("When saving", "При сохранении")) {
        LegacyToggle(NotificationOptions.AUTO_NEW,
            settingsCopy("Turn on new alarms automatically", "Автоматически включать новые будильники"), values, patch)
        SettingsSwitch(
            settingsCopy("Turn on alarms after editing", "Автоматически включать будильники после редактирования"),
            values.getInt(NotificationOptions.AUTO_EDIT) != 0,
            settingsCopy("Turn on a disabled alarm when you save changes.",
                "Активировать отключённый будильник после сохранения изменений."),
        ) { patch(NotificationOptions.AUTO_EDIT, if (it) 1 else 0) }
    }
    SettingsGroup(settingsCopy("When ringing", "При срабатывании")) {
        SettingsSwitch(settingsCopy("Wake screen when the alarm rings", "Включать экран при срабатывании"),
            values.getInt(NotificationOptions.WAKE) != 0,
            settingsCopy("Show the alarm immediately, regardless of sound or vibration delays.",
                "Открывать окно сразу, независимо от задержек звука и вибрации."),
        ) { patch(NotificationOptions.WAKE, if (it) 1 else 0) }
        SettingsSwitch(stableLabel("ignore_silent_mode", "Ignore silent mode"),
            values.getInt("use_device_sound_profiles") == 0,
            settingsCopy("When off, sound and vibration follow your phone's sound profile.",
                "Если выключить, звук и вибрация будут зависеть от звукового профиля телефона."),
        ) { patch("use_device_sound_profiles", if (it) 0 else 1) }
        if (Build.VERSION.SDK_INT >= 34) {
            val full = remember(accessVersion) { context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent() }
            SettingsLink(settingsCopy("Full-screen alarm", "Полноэкранный сигнал"),
                if (full) settingsCopy("Allowed", "Разрешён") else settingsCopy(
                    "Android may only show a notification on the lock screen.",
                    "На заблокированном экране Android может показать только уведомление."),
            ) { system(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT) }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            val exact = remember(accessVersion) { PlatformAlarm.exactAllowed(context) }
            // Android 13+ grants USE_EXACT_ALARM at install time, without a user toggle.
            if (Build.VERSION.SDK_INT <= 32 || !exact) SettingsLink(
                settingsCopy("Exact alarms", "Точные будильники"),
                if (exact) settingsCopy("Allowed", "Разрешены") else settingsCopy("Access required", "Нужен доступ"),
            ) { system(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM) }
        }
    }
}

@Composable
private fun StopSettings(values: Bundle, patch: (String, Int) -> Unit) {
    val context = LocalContext.current
    val hasMotion = remember(context) {
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
    }
    SettingsGroup(settingsCopy("While ringing", "Во время звонка")) {
        LegacyToggle("alarm_long_click_to_stop", settingsCopy("Hold to stop or snooze",
            "Удерживать кнопку для остановки или откладывания"), values, patch)
        NotificationToggle(NotificationOptions.SWIPE, R.string.ex_alarm_swipe, R.string.ex_alarm_swipe_summary, values, patch)
    }
    if (hasMotion) SettingsGroup(settingsCopy("Gestures", "Жесты")) {
        Text(settingsCopy("Snoozes the alarm if snooze is set, otherwise stops it.",
            "При заданной отсрочке сигнал откладывается, иначе останавливается."),
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LegacyToggle("alarm_shake_to_stop", stableLabel("settings_alarm_shake_to_stop_label", "Shake device"), values, patch)
        LegacyToggle("alarm_flip_to_stop", stableLabel("settings_alarm_flip_to_stop_label", "Flip device"), values, patch)
    }
}

@Composable
private fun UpcomingSettings(values: Bundle, patch: (String, Int) -> Unit, showDialog: (String) -> Unit) {
    SettingsLink(
        settingsCopy("Show notification before alarm", "Показывать уведомление до срабатывания"),
        noticeIntervalLabel(true, values.getInt(NotificationOptions.LEAD)),
    ) { showDialog(NotificationOptions.LEAD) }
    val after = values.getInt(NotificationOptions.AFTER, -1)
    val limit = if (after > 0) settingsCopy(
        "If the next alarm is close, the wait is shortened to leave up to 5 minutes to skip it within your notice period.",
        "Если следующий сигнал близко, задержка сократится. На пропуск останется до 5 минут в пределах выбранного интервала.",
    ) else ""
    SettingsLink(
        settingsCopy("Show next alarm", "Показывать следующий будильник"),
        noticeIntervalLabel(false, after) + if (limit.isEmpty()) "" else "\n$limit",
    ) { showDialog(NotificationOptions.AFTER) }
    SettingsSwitch(settingsCopy("Swipe the notification to skip the next alarm",
        "Пропуск будильника смахиванием уведомления"), values.getInt(NotificationOptions.SKIP) != 0,
        settingsCopy(
            "Swiping skips only the next occurrence. Later repeats stay scheduled. Clear all may also skip it without a long press.",
            "Смахивание пропускает только ближайший сигнал. Команда «Очистить все уведомления» тоже может пропустить его без удержания кнопки.",
        ),
    ) { patch(NotificationOptions.SKIP, if (it) 1 else 0) }
}

@Composable
private fun EventSettings(values: Bundle, vibrator: Boolean, failures: Int, canPreview: Boolean,
                          patch: (String, Int) -> Unit, chooseTime: () -> Unit, preview: () -> Unit) {
    val context = LocalContext.current
    SettingsGroup(settingsCopy("Events and birthdays", "События и дни рождения")) {
        LegacyToggle("birthdays_notify_enabled", settingsCopy("Reminders", "Напоминания"), values, patch)
        if (values.getInt("birthdays_notify_enabled") != 0) {
            val minute = values.getInt("birthdays_notify_time_minutes").coerceIn(0, 1439)
            val time = LocalTime.of(minute / 60, minute % 60).format(
                DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"),
            )
            SettingsLink(settingsCopy("Reminder time", "Время напоминания"), time, open = chooseTime)
            LegacyToggle("birthdays_notify_sound_flag", stableLabel("sound", "Sound"), values, patch)
            if (vibrator) LegacyToggle("birthdays_notify_vibrate_flag", stableLabel("vibration", "Vibration"), values, patch)
            SettingsSlider(settingsCopy("Days in advance", "За сколько дней напоминать"),
                values.getInt("birthdays_notify_before_days").coerceIn(0, 7), 7, reset = failures,
            ) { patch("birthdays_notify_before_days", it) }
            if (values.getInt("birthdays_notify_before_days") > 0) {
                LegacyToggle("birthdays_notify_before_days_everyday", settingsCopy("Remind every day",
                    "Напоминать каждый день"), values, patch)
            }
            if (canPreview) SettingsLink(stableLabel("preview", "Preview"), open = preview)
            else SettingsLink(settingsCopy("Notification channels", "Каналы уведомлений"),
                stringResource(R.string.event_reminder_blocked), open = preview)
        }
    }
}

@Composable
private fun InterfaceDensity.label(): String = when (this) {
    InterfaceDensity.STANDARD -> settingsCopy("Standard", "Стандартный")
    InterfaceDensity.MODERATE -> settingsCopy("Moderate", "Умеренный")
    InterfaceDensity.COMPACT -> settingsCopy("Compact", "Компактный")
}

@Composable
private fun WearAlarmSetting(values: Bundle, patch: (String, Int) -> Unit, allowed: Boolean, request: () -> Unit) {
    NotificationToggle(NotificationOptions.WEAR, R.string.alarm_wear, R.string.alarm_wear_summary, values) { key, value ->
        patch(key, value)
        if (value != 0 && !allowed) request()
    }
}

@Composable
private fun NotificationToggle(
    key: String, title: Int, detail: Int, values: Bundle, change: (String, Int) -> Unit,
) {
    SettingsSwitch(stringResource(title), values.getInt(key) != 0, stringResource(detail)) {
        change(key, if (it) 1 else 0)
    }
}

@Composable
private fun SettingsSwitch(title: String, checked: Boolean, detail: String? = null, enabled: Boolean = true, change: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = change),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun LegacyToggle(
    key: String, title: String, values: Bundle, change: (String, Int) -> Unit,
) {
    SettingsSwitch(title, values.getInt(key) != 0) { change(key, if (it) 1 else 0) }
}

@Composable
private fun SettingsChoice(title: String, selected: Boolean, choose: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = choose),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun SettingsLink(
    title: String, detail: String = "", open: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = detail.takeIf { it.isNotEmpty() }?.let { { Text(it) } },
        modifier = Modifier.clickable(role = Role.Button, onClick = open),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun SettingsSlider(title: String, value: Int, maximum: Int, reset: Int, step: Int = 1, change: (Int) -> Unit) {
    var position by remember(value, reset) { mutableIntStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, Modifier.weight(1f))
            Text(position.toString())
        }
        Slider(
            value = position.toFloat(),
            onValueChange = { position = (it / step).roundToInt() * step },
            onValueChangeFinished = { if (position != value) change(position) },
            valueRange = 0f..maximum.toFloat(),
            steps = (maximum / step - 1).coerceAtLeast(0),
        )
    }
}

@Composable
private fun LanguageFilter(title: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(
        value, change,
        label = { Text(title) },
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        singleLine = true,
    )
}

@Composable
private fun ConfirmSettings(title: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    PredictiveAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        confirmButton = { TextButton(onClick = confirm) { Text(action) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(settingsCopy("Cancel", "Отмена")) } },
    )
}

@Composable
private fun LanguageSettingsPage(onBack: () -> Unit, modifier: Modifier, density: InterfaceDensity) {
    val context = LocalContext.current
    val preferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val current = preferences.getString("locale_code", "").orEmpty()
    var search by rememberSaveable { mutableStateOf("") }
    val choices = remember(context) {
        (context.assets.locales.asList() + "en").mapNotNull { tag ->
            Locale.forLanguageTag(tag.replace('_', '-')).takeIf { it.language.isNotBlank() && it.language != "und" }
        }.distinctBy { it.toLanguageTag() }.sortedBy { it.getDisplayName(it).lowercase(it) }
    }
    val scope = rememberCoroutineScope()
    val failed = settingsCopy("Could not change language.", "Не удалось сменить язык.")
    fun choose(locale: Locale?) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                settingsMutex.withLock {
                    val previous = preferences.getString("locale_code", null)
                    try {
                        LanguageUtils.setCurrentLocaleCode(checkNotNull(context.findSettingsActivity()), locale)
                        onBack()
                    } catch (_: RuntimeException) {
                        preferences.edit().putString("locale_code", previous).apply()
                        Toast.makeText(context.applicationContext, failed, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
    SettingsPage(stableLabel("language", settingsCopy("Language", "Язык")), onBack, modifier, settings = true, density = density) {
        LanguageFilter(settingsCopy("Find a language", "Найти язык"), search) { search = it }
        SettingsGroup(settingsCopy("App language", "Язык приложения")) {
            SettingsChoice(settingsCopy("System language", "Системный язык"), current.isBlank()) { choose(null) }
            HorizontalDivider()
            for (locale in choices) {
                val name = locale.getDisplayName(locale)
                if (name.contains(search, ignoreCase = true) || locale.displayName.contains(search, ignoreCase = true)) {
                    SettingsChoice(name, current == locale.toString()) { choose(locale) }
                }
            }
        }
    }
}

internal fun logDestination(settings: Bundle): File? {
    val configured = settings.getString("log_folder").orEmpty().trim()
    if (configured.isEmpty()) return null
    val folder = File(configured).canonicalFile
    val name = settings.getString("log_filename").orEmpty().trim().ifEmpty { LOG_NAME }
    if (!UserLog.safeFilename(name)) return null
    val file = File(folder, name).canonicalFile
    if (!file.path.startsWith(folder.path + File.separator)) return null
    if (file.name != name) return null
    if (file.isFile && RandomAccessFile(file, "r").use { input ->
            val header = ByteArray(16)
            input.read(header) == header.size && header.toString(Charsets.US_ASCII) == "SQLite format 3\u0000"
        }
    ) return null
    return file
}

private fun logFile(settings: Bundle): File? = logDestination(settings)?.takeIf(File::isFile)

private fun readLog(settings: Bundle): String = runCatching {
    val selected = logFile(settings) ?: return@runCatching ""
    RandomAccessFile(selected, "r").use { input ->
        val length = input.length()
        val size = minOf(length, 256L * 1024).toInt()
        input.seek(length - size)
        val bytes = ByteArray(size)
        input.readFully(bytes)
        bytes.toString(Charsets.UTF_8)
    }
}.getOrDefault("")

private fun writableLegacyPath(uri: Uri): String? {
    if (uri.authority != "com.android.externalstorage.documents") return null
    val location = DocumentsContract.getTreeDocumentId(uri).split(':', limit = 2)
    if (location.size != 2 || location[0] != "primary") return null
    val root = Environment.getExternalStorageDirectory().canonicalFile
    val directory = File(root, location[1]).canonicalFile
    val inside = directory == root || directory.path.startsWith(root.path + File.separator)
    return directory.path.takeIf { inside && directory.isDirectory && directory.canWrite() }
}
