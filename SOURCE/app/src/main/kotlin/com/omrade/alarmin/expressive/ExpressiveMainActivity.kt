package com.omrade.alarmin.expressive

import com.omrade.alarmin.clock.ClockTool
import com.omrade.alarmin.NavSection
import com.omrade.alarmin.R
import androidx.compose.foundation.layout.consumeWindowInsets
import com.omrade.alarmin.RouterActivity
import com.omrade.alarmin.MainReceiver
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.alarms.AlarmInfo
import com.omrade.alarmin.CustomInfo

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.database.ContentObserver
import com.omrade.alarmin.database.DatabaseProvider.CONTENT_URI_SETTINGS
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.omrade.alarmin.alarms.AlarmAlertService
import com.omrade.alarmin.database.DatabaseSnapshots
import com.omrade.alarmin.settings.SettingsValues
import com.omrade.alarmin.PlatformAlarm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class HomeTab(val section: NavSection, val tool: ClockTool? = null) {
    Alarms(NavSection.ALARMS),
    Tasks(NavSection.TASKS),
    Events(NavSection.EVENTS),
    Stopwatch(NavSection.STOPWATCH, ClockTool.STOPWATCH),
    Timer(NavSection.TIMER, ClockTool.TIMER),
    World(NavSection.WORLD, ClockTool.WORLD);

    companion object {
        fun from(section: NavSection): HomeTab = entries.first { it.section == section }
    }

    val symbol: Int get() = when (this) {
        Alarms -> R.drawable.ex_nav_alarm
        Tasks -> R.drawable.ex_nav_tasks
        Events -> R.drawable.ex_nav_events
        Stopwatch -> R.drawable.ex_nav_stopwatch
        Timer -> R.drawable.ex_nav_timer
        World -> R.drawable.ex_nav_world
    }

    fun label(): String = when (this) {
        Alarms -> tr("Alarms", "Будильники")
        Tasks -> tr("Tasks", "Задачи")
        Events -> tr("Events", "События")
        Stopwatch -> tr("Stopwatch", "Секундомер")
        Timer -> tr("Timer", "Таймер")
        World -> tr("World clock", "Мировое время")
    }

}

private enum class Page(val symbol: Int) {
    Settings(R.drawable.ex_symbol_settings),
    Backup(R.drawable.ex_symbol_backup),
    About(R.drawable.ex_symbol_info);

    fun label(): String = when (this) {
        Settings -> tr("Settings", "Настройки")
        Backup -> tr("Backup and storage", "Копии и хранилище")
        About -> tr("About Alarmin", "Об Alarmin")
    }
}

class ExpressiveMainActivity : ComponentActivity() {
    // Keep SET_ALARM isolated from a manual editor already on screen. Even two
    // unassigned alarms can have equal IDs, so each request owns a fresh draft.
    private class SetAlarmRequest(val alarm: AlarmInfo)
    private val command = MutableStateFlow<SetAlarmRequest?>(null)
    private val destination = MutableStateFlow<HomeTab?>(null)
    private val settingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refreshNavigation()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        StopwatchKeys.dispatch(this, event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        StopwatchKeys.dispatch(this, event) || super.onKeyUp(keyCode, event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        else command.value = BundleCompat.getParcelable(savedInstanceState, "pendingAlarm", AlarmInfo::class.java)
            ?.let(::SetAlarmRequest)
        setContent {
            AlarminTheme(onDarkChanged = { dark ->
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }) {
                val requested by destination.collectAsStateWithLifecycle()
                val request by command.collectAsStateWithLifecycle()
                MainShell(requested) { destination.value = null }
                request?.let { current ->
                    key(current) {
                        val close = { command.value = null }
                        Dialog(onDismissRequest = close,
                            properties = DialogProperties(usePlatformDefaultWidth = false,
                                dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
                            Surface(Modifier.fillMaxSize()) {
                                AlarmsScreen(Modifier.safeDrawingPadding(), current.alarm, close)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        contentResolver.registerContentObserver(
            CONTENT_URI_SETTINGS, true, settingsObserver,
        )
        refreshNavigation()
        if (UiSettings.expressive(this) && command.value == null) PlatformAlarm.requestNotifications(this)
    }

    override fun onResume() {
        super.onResume()
        if (!UiSettings.expressive(this)) {
            startActivity(RouterActivity.intent(this, 0))
            finish()
            return
        }
        MainReceiver.onHomeResumed(this)
        AlarmAlertService.showAlertExternal(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putParcelable("pendingAlarm", command.value?.alarm)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        contentResolver.unregisterContentObserver(settingsObserver)
        super.onStop()
    }

    private fun refreshNavigation() {
        val settings = SettingsValues.getValues(this)
        val orientation = if (settings.ignoreScreenRotation) ActivityInfo.SCREEN_ORIENTATION_NOSENSOR
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (requestedOrientation != orientation) requestedOrientation = orientation
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        if (intent.getBooleanExtra("externalSetAlarm", false)) {
            val alarm = IntentCompat.getParcelableExtra(intent, AlarmInfo.INFO_KEY, AlarmInfo::class.java)
            intent.removeExtra("externalSetAlarm")
            intent.removeExtra(AlarmInfo.INFO_KEY)
            if (alarm != null && alarm.id <= 0 && !alarm.isTemplating && !alarm.isTesting) {
                command.value = SetAlarmRequest(alarm)
                return
            }
        }
        destination.value = tabFrom(intent)
    }

    private fun tabFrom(intent: Intent): HomeTab? = when (intent.action) {
        android.provider.AlarmClock.ACTION_SHOW_ALARMS -> HomeTab.Alarms
        "com.omrade.alarmin.BIRTHDAY_PAGE" -> HomeTab.Events
        else -> if (intent.hasExtra("tab")) NavSection.fromLegacy(intent.getIntExtra("tab", -1))?.let { HomeTab.from(it) } else null
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MainShell(requested: HomeTab?, consumed: () -> Unit) {
    val context = LocalContext.current
    var tab by rememberSaveable {
        mutableStateOf(requested ?: HomeTab.from(NavSection.selected(context)))
    }
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    val tabState = rememberSaveableStateHolder()
    val activity = LocalContext.current.findSettingsActivity()
    val visibleTabs = NavSection.visibleOrder(context).map { HomeTab.from(it) }
    val usePanel = visibleTabs.size > 1
    val tool = tab.tool
    val style = rememberClockStyle(tool)
    val history = if (tool == ClockTool.STOPWATCH && page == null) rememberHistoryAction() else null
    LaunchedEffect(tab, requested, visibleTabs) {
        if (requested == null && tab in visibleTabs && UiSettings.expressive(context))
            tab.section.select(context)
    }
    val workingDatabase = remember(activity, page) {
        activity?.let(DatabaseSnapshots::activeName).orEmpty()
    }
    val alarmEditor = key(workingDatabase) { rememberEditorRoute() }
    val taskEditor = key(workingDatabase) { rememberEditorRoute() }
    val eventEditor = key(workingDatabase) { rememberSaveable { mutableStateOf(false) } }
    val eventSource = remember(tab, workingDatabase) { mutableStateOf<EventSource?>(null) }
    // A null query closes the field. Leaving the tab or changing databases clears the filter.
    var query by rememberSaveable(tab, workingDatabase) { mutableStateOf<String?>(null) }
    val trash = rememberSaveable(tab, workingDatabase) { mutableStateOf(false) }
    val taskList = tab == HomeTab.Tasks && taskEditor.value == null
    val inTrash = taskList && trash.value
    val showLabels = UiSettings.sectionLabels(context)
    val eventList = tab == HomeTab.Events && !eventEditor.value
    val searching = eventList && query != null
    var menu by remember(tab, page) { mutableStateOf(false) }
    BackHandler(enabled = page == null && searching) { query = null }
    LaunchedEffect(requested, visibleTabs) {
        if (requested != null) {
            page = null
            tab = requested.takeIf { it in visibleTabs } ?: visibleTabs.first()
            consumed()
        } else if (tab !in visibleTabs) {
            tab = visibleTabs.first()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val expanded = showLabels && maxWidth >= 640.dp && visibleTabs.size <= 3 && maxHeight >= 320.dp
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                if (page == null) TopAppBar(
                    title = {
                        if (searching) EventSearchField(query.orEmpty()) { query = it }
                        else if (inTrash) Text(stringResource(R.string.a4_trash))
                        else Text("Alarmin")
                    },
                    navigationIcon = {
                        if (inTrash) IconButton(onClick = { trash.value = false }) {
                            Icon(painterResource(R.drawable.ex_symbol_back), tr("Back", "Назад"))
                        }
                        if (searching) IconButton(onClick = { query = null }) {
                            Icon(painterResource(R.drawable.ex_symbol_back), stringResource(R.string.ex_event_search_close))
                        }
                    },
                    actions = {
                        history?.Button()
                        if (tool != null) ClockStyleMenu(tool, style)
                        when {
                            taskList && !inTrash -> IconButton(onClick = {
                                taskEditor.value = EditorRoute(CustomInfo.ActionKind.TEMPLATE, 0)
                            }) {
                                Icon(painterResource(R.drawable.ex_symbol_template),
                                    stringResource(R.string.task_template_settings))
                            }
                            eventList && !searching -> IconButton(onClick = { query = "" }) {
                                Icon(painterResource(R.drawable.ex_symbol_search), stringResource(R.string.ex_event_search))
                            }
                            searching && !query.isNullOrEmpty() -> IconButton(onClick = { query = "" }) {
                                Icon(painterResource(R.drawable.ex_symbol_clear), stringResource(R.string.ex_event_search_clear))
                            }
                        }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(painterResource(R.drawable.ex_symbol_more), tr("More options", "Дополнительно"))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                history?.Entries { menu = false }
                                if (tab == HomeTab.Alarms && alarmEditor.value == null) {
                                    DropdownMenuItem(
                                        text = { Text(tr("Edit alarm template", "Изменить шаблон")) },
                                        leadingIcon = { Icon(painterResource(R.drawable.ex_symbol_alarm), null) },
                                        onClick = {
                                            menu = false
                                            alarmEditor.value = EditorRoute(CustomInfo.ActionKind.TEMPLATE, 0)
                                        },
                                    )
                                }
                                if (taskList && !inTrash) DropdownMenuItem(
                                    text = { Text(stringResource(R.string.a4_trash)) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ex_symbol_trash), null) },
                                    onClick = { menu = false; trash.value = true },
                                )
                                if (eventList) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.event_source_calendar)) },
                                        leadingIcon = { Icon(painterResource(R.drawable.ex_symbol_event), null) },
                                        onClick = { menu = false; eventSource.value = EventSource.Calendar },
                                    )
                                    if (!context.canReadContacts()) DropdownMenuItem(
                                        text = { Text(stringResource(R.string.event_source_contacts)) },
                                        onClick = { menu = false; eventSource.value = EventSource.Contacts },
                                    )
                                }
                                Page.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label()) },
                                        leadingIcon = { Icon(painterResource(option.symbol), null) },
                                        onClick = { page = option; menu = false },
                                    )
                                }
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (!expanded && page == null && usePanel) {
                    SectionBar(visibleTabs, tab, showLabels) { tab = it }
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                if (expanded && page == null && usePanel) NavigationRail {
                    visibleTabs.forEach { item ->
                        NavigationRailItem(
                            selected = item == tab,
                            onClick = { tab = item },
                            icon = { Icon(painterResource(item.symbol), if (showLabels) null else item.label()) },
                            label = if (showLabels) ({ Text(item.label()) }) else null,
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    val content = Modifier.widthIn(max = 920.dp).fillMaxWidth()
                    AnimatedContent(targetState = page, label = "Destination", modifier = content) { shown ->
                        val back = { page = null }
                        CompositionLocalProvider(LocalScreenBackEnabled provides (shown == page)) {
                            when (shown) {
                                Page.Settings -> SettingsScreen(back)
                                Page.Backup -> DatabaseScreen(back)
                                Page.About -> AboutScreen(back)
                                null -> Column(Modifier.fillMaxSize()) {
                                    NotificationStatus()
                                    // The same record ID can refer to a different item in another database.
                                    tabState.SaveableStateProvider("${tab.name}:$workingDatabase") {
                                        when (tab) {
                                            HomeTab.Alarms -> AlarmsScreen(Modifier.weight(1f), editor = alarmEditor)
                                            HomeTab.Tasks -> TasksScreen(Modifier.weight(1f), taskEditor, trash)
                                            HomeTab.Events -> EventsScreen(
                                                Modifier.weight(1f), eventEditor, query.orEmpty(), eventSource,
                                            )
                                            else -> CompositionLocalProvider(LocalChronoStyle provides style) {
                                                Box(Modifier.weight(1f).fillMaxWidth()) { ClockBody(requireNotNull(tool)) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EventSearchField(query: String, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    val hint = stringResource(R.string.ex_event_search)
    val style = MaterialTheme.typography.bodyLarge
    BasicTextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = hint },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { manager.clearFocus() }),
        textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { input ->
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    if (query.isEmpty()) Text(hint, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
            }
        },
    )
    LaunchedEffect(focus) { focus.requestFocus() }
}

@Composable
private fun NotificationStatus() {
    if (Build.VERSION.SDK_INT < 33) return
    val context = LocalContext.current
    var visible by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
    }
    LifecycleResumeEffect(context) {
        visible = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        onPauseOrDispose {}
    }
    val scope = rememberCoroutineScope()
    val grant = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        visible = !allowed
        if (allowed) scope.launch(Dispatchers.IO) { PlatformAlarm.refreshUpcoming(context.applicationContext) }
    }
    if (visible) Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Enable notifications for alarm and reminder controls.",
                "Разрешите уведомления для управления будильниками и напоминаниями."),
                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { grant.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text(tr("Allow", "Разрешить"))
            }
        }
    }
}
