package com.omrade.alarmin.expressive

import com.omrade.alarmin.R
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
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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

private enum class HomeTab(val symbol: Int) {
    Alarms(R.drawable.ex_symbol_alarm),
    Tasks(R.drawable.ex_symbol_task),
    Events(R.drawable.ex_symbol_event);

    fun label(): String = when (this) {
        Alarms -> tr("Alarms", "Будильники")
        Tasks -> tr("Tasks", "Задачи")
        Events -> tr("Events", "События")
    }

    fun visible(context: android.content.Context): Boolean = when (this) {
        Alarms -> true
        Tasks -> UiSettings.tasks(context)
        Events -> UiSettings.events(context)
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
    private val showTabsPanel = MutableStateFlow(true)
    private val settingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refreshNavigation()
    }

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
                val showPanel by showTabsPanel.collectAsStateWithLifecycle()
                val request by command.collectAsStateWithLifecycle()
                MainShell(requested, showPanel) { destination.value = null }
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
        showTabsPanel.value = settings.showTabsPanel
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
        else -> if (intent.hasExtra("tab")) HomeTab.entries.getOrNull(intent.getIntExtra("tab", 0)) else null
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MainShell(requested: HomeTab?, showPanel: Boolean, consumed: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(HomeTab.Alarms) }
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    val tabState = rememberSaveableStateHolder()
    val activity = LocalContext.current.findSettingsActivity()
    val context = LocalContext.current
    val visibleTabs = HomeTab.entries.filter { it.visible(context) }
    val usePanel = showPanel && visibleTabs.size > 1
    val workingDatabase = remember(activity, page) {
        activity?.let(DatabaseSnapshots::activeName).orEmpty()
    }
    val alarmEditor = key(workingDatabase) { rememberAlarmRoute() }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(requested, visibleTabs) {
        if (requested != null) {
            page = null
            tab = requested.takeIf { it in visibleTabs } ?: HomeTab.Alarms
            consumed()
        } else if (tab !in visibleTabs) {
            tab = HomeTab.Alarms
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val expanded = maxWidth >= 640.dp
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                if (page == null) TopAppBar(
                    title = { Text("Alarmin") },
                    actions = {
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(painterResource(R.drawable.ex_symbol_more), tr("More options", "Дополнительно"))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (!showPanel && visibleTabs.size > 1) {
                                    visibleTabs.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.label()) },
                                            leadingIcon = { Icon(painterResource(option.symbol), null) },
                                            onClick = { tab = option; menu = false },
                                        )
                                    }
                                }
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
                if (!expanded && page == null && usePanel) NavigationBar {
                    visibleTabs.forEach { item ->
                        NavigationBarItem(
                            selected = item == tab,
                            onClick = { tab = item },
                            icon = { Icon(painterResource(item.symbol), null) },
                            label = { Text(item.label()) },
                        )
                    }
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (expanded && page == null && usePanel) NavigationRail {
                    visibleTabs.forEach { item ->
                        NavigationRailItem(
                            selected = item == tab,
                            onClick = { tab = item },
                            icon = { Icon(painterResource(item.symbol), null) },
                            label = { Text(item.label()) },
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
                                            HomeTab.Tasks -> TasksScreen(Modifier.weight(1f))
                                            HomeTab.Events -> EventsScreen(Modifier.weight(1f))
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
