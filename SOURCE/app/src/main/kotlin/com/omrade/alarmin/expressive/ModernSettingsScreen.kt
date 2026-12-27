package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.PlatformAlarm
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.UserLog
import com.omrade.alarmin.language.LanguageUtils
import com.omrade.alarmin.birthdays.BirthdayReceiver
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
    val sections = rememberSaveable { mutableIntStateOf(0) }
    var panel by rememberSaveable { mutableStateOf("") }
    val rootScroll = rememberScrollState()
    var dialog by rememberSaveable { mutableStateOf("") }
    var writeFailures by remember { mutableIntStateOf(0) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var logText by remember { mutableStateOf("") }
    var calendarVersion by remember { mutableStateOf(0) }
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
    fun patch(key: String, value: Any) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                settingsMutex.withLock {
                    try {
                        val before = settings ?: withContext(Dispatchers.IO) { readSettings(app) }
                        val saved = withContext(Dispatchers.IO) { storeSetting(app, before, key, value) }
                        settings = saved
                        if (before !== saved) withContext(Dispatchers.IO) { applySetting(app, key) }
                    } catch (_: Exception) {
                        settings = withContext(Dispatchers.IO) { runCatching { readSettings(app) }.getOrNull() } ?: settings
                        writeFailures++
                        Toast.makeText(app, failed, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    fun goBack() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            settingsMutex.withLock { onBack() }
        }
    }

    LaunchedEffect(Unit) {
        try {
            settingsMutex.withLock { settings = withContext(Dispatchers.IO) { readSettings(app) } }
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
    val notificationPicker = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        calendarVersion++
        if (granted) refreshNotification()
    }
    val androidSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        calendarVersion++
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
    val contactsPicker = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        calendarVersion++
        if (granted) scope.launch(Dispatchers.IO) { BirthdayReceiver.updateAll(context.applicationContext) }
    }
    val calendarPicker = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            panel = "calendar"
            calendarVersion++
        } else message = calendarAccess
    }
    val logFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            val selected = runCatching { writableLegacyPath(tree) }.getOrNull()
            if (selected == null) message = missingFolder else patch("log_folder", selected)
        }
    }
    val mayReadCalendar = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    LaunchedEffect(panel, calendarVersion) {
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
                        if (id != EventCalendar.selectedId(app)) withContext(Dispatchers.IO) { EventCalendar.select(app, id) }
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

    val densityTitle = settingsCopy("Interface density", "Плотность интерфейса")
    SettingsPage(
        stableLabel("settings", settingsCopy("Settings", "Настройки")),
        ::goBack,
        modifier,
        settings = true,
        density = density,
        // Do not clamp a restored scroll position while the rows are loading.
        scrollState = if (current == null) rememberScrollState() else rootScroll,
    ) {
        current?.let { values ->
            SettingsCategory(SettingsSection.Appearance, sections, settingsCopy("Appearance", "Оформление")) {
                SettingsLink(settingsCopy("Interface", "Интерфейс"), currentValue = "Material 3 Expressive") {
                    scope.launch {
                        settingsMutex.withLock { context.findSettingsActivity()?.let(UiSettings::choose) }
                    }
                }
                LegacyToggle(TASKS_VISIBLE, settingsCopy("Show Tasks", "Показывать раздел Задачи"), values, ::patch)
                LegacyToggle(EVENTS_VISIBLE, settingsCopy("Show Events", "Показывать раздел События"), values, ::patch)
                LegacyToggle(NEAREST_VISIBLE, settingsCopy("Show next alarm card",
                    "Показывать карточку ближайшего будильника"), values, ::patch)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                for ((value, title) in listOf(
                    "system" to settingsCopy("System theme", "Системная тема"),
                    "light" to settingsCopy("Light theme", "Светлая тема"),
                    "dark" to settingsCopy("Dark theme", "Тёмная тема"),
                )) {
                    SettingsChoice(title, values.getString(APPEARANCE_MODE) == value) { patch(APPEARANCE_MODE, value) }
                }
                if (Build.VERSION.SDK_INT >= 31) SettingsSwitch(
                    settingsCopy("Wallpaper colors", "Цвета обоев"), values.getInt(WALLPAPER_COLORS) != 0,
                ) {
                    patch(WALLPAPER_COLORS, if (it) 1 else 0)
                }
                SettingsLink(
                    densityTitle,
                    settingsCopy(
                        "Adjust how closely items are spaced and how much information fits on the screen",
                        "Настройте компактность элементов и количество информации, отображаемой на экране",
                    ),
                    currentValue = density.label(),
                ) { dialog = InterfaceDensity.KEY }
                SettingsLink(stableLabel("language", settingsCopy("Language", "Язык"))) { panel = "language" }
                SettingsSwitch(stableLabel("show_tabs_panel", "Show tab panel"), values.getInt("show_tabs_panel") != 0,
                    settingsCopy("When hidden, switch sections in More options.",
                        "Если панель скрыта, переключать разделы можно в меню «Дополнительно».")) {
                    patch("show_tabs_panel", if (it) 1 else 0)
                }
                LegacyToggle("ignore_screen_rotation", stableLabel("ignore_screen_rotation", "Ignore screen rotation"), values, ::patch)
            }
            SettingsCategory(SettingsSection.Alarms, sections, stableLabel("alarms", settingsCopy("Alarms", "Будильники"))) {
                val wake = values.getInt(NotificationOptions.WAKE) != 0
                SettingsSwitch(settingsCopy("Wake screen when the alarm rings", "Включать экран при срабатывании"), wake,
                    settingsCopy("Show the alarm immediately, regardless of sound or vibration delays.",
                        "Пробуждать экран и показывать окно будильника сразу, независимо от задержек звука и вибрации."),
                ) { patch(NotificationOptions.WAKE, if (it) 1 else 0) }
                if (wake && Build.VERSION.SDK_INT >= 34 &&
                    !context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) {
                    SettingsLink(settingsCopy("Allow full-screen alarms", "Разрешить полноэкранный сигнал"),
                        settingsCopy("Android may only show a notification on the lock screen.",
                            "На заблокированном экране Android может показать только уведомление.")) {
                        val uri = Uri.fromParts("package", context.packageName, null)
                        openSystemSettings(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, uri))
                    }
                }
                LegacyToggle("use_device_sound_profiles", stableLabel("ignore_silent_mode", "Ignore silent mode"), values, ::patch, inverted = true)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                Text(
                    settingsCopy("When saving", "При сохранении"),
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                )
                SettingsSwitch(
                    settingsCopy("Turn on new alarms automatically", "Автоматически включать новые будильники"),
                    values.getInt(NotificationOptions.AUTO_NEW) != 0,
                    settingsCopy("Turn on a new alarm as soon as you save it.",
                        "Активировать новый будильник сразу после его сохранения."),
                ) { patch(NotificationOptions.AUTO_NEW, if (it) 1 else 0) }
                SettingsSwitch(
                    settingsCopy("Turn on alarms after editing", "Автоматически включать будильники после редактирования"),
                    values.getInt(NotificationOptions.AUTO_EDIT) != 0,
                    settingsCopy("Turn on a disabled alarm when you save changes.",
                        "Активировать отключённый будильник после сохранения изменений."),
                ) { patch(NotificationOptions.AUTO_EDIT, if (it) 1 else 0) }
            }
            SettingsCategory(SettingsSection.Notifications, sections, stringResource(R.string.ex_notification_options)) {
                NotificationToggle(NotificationOptions.MESSAGE, R.string.ex_alarm_message,
                    R.string.ex_alarm_message_summary, values, ::patch)
                val upcoming = values.getInt(NotificationOptions.MESSAGE) != 0
                SettingsLink(
                    settingsCopy("Show notification before alarm", "Показывать уведомление до срабатывания"),
                    noticeIntervalLabel(true, values.getInt(NotificationOptions.LEAD)),
                    enabled = upcoming,
                ) { dialog = NotificationOptions.LEAD }
                val after = values.getInt(NotificationOptions.AFTER, -1)
                val limit = if (after > 0) settingsCopy(
                    "If the next alarm is close, the wait is shortened to leave up to 5 minutes to skip it within your notice period.",
                    "Если следующий сигнал близко, задержка сократится. На пропуск останется до 5 минут в пределах выбранного интервала.",
                ) else ""
                SettingsLink(
                    settingsCopy("Show next alarm", "Показывать следующий будильник"),
                    noticeIntervalLabel(false, after) + if (limit.isEmpty()) "" else "\n$limit",
                    enabled = upcoming,
                ) { dialog = NotificationOptions.AFTER }
                SettingsSwitch(settingsCopy("Swipe the notification to skip the next alarm",
                    "Пропуск будильника смахиванием уведомления"), values.getInt(NotificationOptions.SKIP) != 0,
                    if (upcoming) settingsCopy(
                        "Swiping skips only the next occurrence. Later repeats stay scheduled. Clear all may also skip the next alarm, even when the stop button requires a long press.",
                        "Смахивание отменяет только ближайший сигнал. Дальнейшее расписание сохранится. Команда «Очистить все уведомления» также может отменить ближайшее срабатывание будильника. Удерживать кнопку для этого не потребуется.",
                    ) else settingsCopy("Enable the upcoming alarm notification first. Swipe to skip is currently inactive.",
                        "Сначала включите «Уведомление о времени до будильника». Пока оно выключено, пропуск смахиванием не работает."),
                    enabled = upcoming,
                ) { patch(NotificationOptions.SKIP, if (it) 1 else 0) }
                NotificationToggle(NotificationOptions.SWIPE, R.string.ex_alarm_swipe,
                    R.string.ex_alarm_swipe_summary, values, ::patch)
                NotificationToggle(NotificationOptions.COUNTDOWN, R.string.ex_alarm_countdown,
                    R.string.ex_alarm_countdown_summary, values, ::patch)
            }
            SettingsCategory(SettingsSection.Stop, sections, settingsCopy("Stop and snooze", "Остановка и отсрочка")) {
                LegacyToggle("alarm_shake_to_stop", stableLabel("settings_alarm_shake_to_stop_label", "Shake to stop"), values, ::patch)
                LegacyToggle("alarm_flip_to_stop", stableLabel("settings_alarm_flip_to_stop_label", "Flip to stop"), values, ::patch)
                LegacyToggle("alarm_long_click_to_stop", stableLabel("settings_alarm_long_click_to_stop_label", "Press and hold"), values, ::patch)
            }
            SettingsCategory(SettingsSection.Widgets, sections, settingsCopy("Widgets and voice", "Виджеты и голос")) {
                SettingsSlider(
                    stableLabel("settings_widget_transparency", "Widget transparency"),
                    values.getInt("widget_transp_percent").coerceIn(0, 100),
                    maximum = 100, reset = writeFailures, step = 10,
                ) { patch("widget_transp_percent", it) }
                SettingsLink(
                    settingsCopy("Text-to-speech engine", "Синтезатор речи"),
                    values.getString("voice_tts_engine").orEmpty().ifBlank { settingsCopy("System default", "Системный") },
                ) { dialog = "voice_tts_engine" }
            }
            SettingsCategory(SettingsSection.Events, sections, settingsCopy("Event and birthday reminders", "Напоминания о событиях и днях рождения")) {
                LegacyToggle("birthdays_notify_enabled", stableLabel("settings_birthdays_notify_enabled", "Remind"), values, ::patch)
                if (values.getInt("birthdays_notify_enabled") != 0) {
                    val minute = values.getInt("birthdays_notify_time_minutes").coerceIn(0, 1439)
                    val time = LocalTime.of(minute / 60, minute % 60).format(
                        DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"),
                    )
                    SettingsLink(stableLabel("settings_birthdays_notify_time", "Time"), time) { dialog = "time" }
                    LegacyToggle("birthdays_notify_sound_flag", stableLabel("sound", "Sound"), values, ::patch)
                    LegacyToggle("birthdays_notify_vibrate_flag", stableLabel("vibration", "Vibration"), values, ::patch)
                    SettingsSlider(stableLabel("settings_birthdays_notify_before_days", "Days in advance"),
                        values.getInt("birthdays_notify_before_days").coerceIn(0, 7), 7, reset = writeFailures,
                    ) { patch("birthdays_notify_before_days", it) }
                    if (values.getInt("birthdays_notify_before_days") > 0) {
                        LegacyToggle("birthdays_notify_before_days_everyday", stableLabel("settings_birthdays_notify_before_days_everyday", "Every day"), values, ::patch)
                    }
                    SettingsLink(stableLabel("preview", "Preview")) {
                        BirthdayReceiver.example(context, values.getInt("birthdays_notify_sound_flag") != 0,
                            values.getInt("birthdays_notify_vibrate_flag") != 0)
                    }
                }
                SettingsLink(settingsCopy("Calendar", "Календарь")) {
                    if (mayReadCalendar) panel = "calendar" else calendarPicker.launch(Manifest.permission.READ_CALENDAR)
                }
            }
            SettingsCategory(SettingsSection.Log, sections, stableLabel("log_title", settingsCopy("Diagnostic log", "Диагностический журнал"))) {
                LegacyToggle("log_enabled", stableLabel("log_enabled_label", "Enable logging"), values, ::patch)
                SettingsLink(stableLabel("folder", "Folder"), values.getString("log_folder").orEmpty().ifBlank {
                    settingsCopy("App storage", "Папка приложения")
                }) { dialog = "log-folder" }
                SettingsLink(stableLabel("file", "File"), values.getString("log_filename").orEmpty().ifBlank { LOG_NAME }) {
                    dialog = "log_filename"
                }
                if (values.getInt("log_enabled") != 0) {
                    SettingsLink(stableLabel("log_open", "Open log")) {
                        scope.launch {
                            logText = withContext(Dispatchers.IO) { readLog(values) }
                            panel = "log"
                        }
                    }
                    SettingsLink(stableLabel("log_clear", "Clear log")) { dialog = "clear-log" }
                }
            }
        }
        SettingsCategory(SettingsSection.Permissions, sections, settingsCopy("Android permissions", "Разрешения Android")) {
            val notifications = context.getSystemService(NotificationManager::class.java)
            val permissionRefresh = calendarVersion
            val hasNotification = remember(permissionRefresh) { notifications.areNotificationsEnabled() }
            val hasContacts = remember(permissionRefresh) {
                context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            }
            val uri = Uri.parse("package:${context.packageName}")
            SettingsLink(
                settingsCopy("Notifications", "Уведомления"),
                if (hasNotification) settingsCopy("Allowed", "Разрешены") else settingsCopy("Access required", "Нужен доступ"),
            ) {
                if (Build.VERSION.SDK_INT >= 33 && !hasNotification && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) notificationPicker.launch(Manifest.permission.POST_NOTIFICATIONS)
                else openSystemSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }
            SettingsLink(settingsCopy("Contacts", "Контакты"),
                if (hasContacts) settingsCopy("Allowed", "Разрешены") else settingsCopy("Access required", "Нужен доступ"),
            ) {
                if (hasContacts) openSystemSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
                else contactsPicker.launch(Manifest.permission.READ_CONTACTS)
            }
            if (Build.VERSION.SDK_INT >= 34) {
                SettingsLink(settingsCopy("Full-screen alarm", "Полноэкранный сигнал"),
                    if (notifications.canUseFullScreenIntent()) settingsCopy("Allowed", "Разрешён") else settingsCopy("Access required", "Нужен доступ"),
                ) { openSystemSettings(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, uri)) }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                val exact = PlatformAlarm.exactAllowed(context)
                SettingsLink(settingsCopy("Exact alarms", "Точные будильники"),
                    if (exact) settingsCopy("Allowed", "Разрешены") else settingsCopy("Access required", "Нужен доступ"),
                ) {
                    openSystemSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri))
                }
            }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }

    when (dialog) {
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
            PredictiveAlertDialog(
                onDismissRequest = { dialog = "" },
                title = { Text(densityTitle) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                        for (option in InterfaceDensity.entries) {
                            SettingsChoice(option.label(), option == density) {
                                patch(InterfaceDensity.KEY, option.code)
                                dialog = ""
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { dialog = "" }) { Text(settingsCopy("Cancel", "Отмена")) } },
            )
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
            val title = if (voice) settingsCopy("Text-to-speech engine", "Синтезатор речи")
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
                            logFolderPicker.launch(null)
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
private fun InterfaceDensity.label(): String = when (this) {
    InterfaceDensity.STANDARD -> settingsCopy("Standard", "Стандартный")
    InterfaceDensity.MODERATE -> settingsCopy("Moderate", "Умеренный")
    InterfaceDensity.COMPACT -> settingsCopy("Compact", "Компактный")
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
    key: String, title: String, values: Bundle, change: (String, Int) -> Unit, inverted: Boolean = false,
) {
    SettingsSwitch(title, (values.getInt(key) != 0) != inverted) {
        change(key, if (it != inverted) 1 else 0)
    }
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
    title: String, detail: String = "", currentValue: String? = null, enabled: Boolean = true, open: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        overlineContent = currentValue?.let { { Text(it, color = MaterialTheme.colorScheme.primary) } },
        supportingContent = { if (detail.isNotEmpty()) Text(detail) },
        modifier = Modifier.alpha(if (enabled) 1f else .38f).clickable(enabled = enabled, onClick = open),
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
