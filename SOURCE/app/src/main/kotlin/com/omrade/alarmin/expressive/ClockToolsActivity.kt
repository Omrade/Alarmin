package com.omrade.alarmin.expressive

import android.content.SharedPreferences
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.clock.ClockTool

internal val LocalClassicClock = staticCompositionLocalOf { false }

/** Observe the persisted shell-specific value, including Classic’s native menu and Settings. */
@Composable
internal fun rememberClockStyle(tool: ClockTool?): Int {
    if (tool == null || tool == ClockTool.WORLD) return 0
    val context = LocalContext.current
    var style by remember(tool, context) { mutableIntStateOf(tool.style(context)) }
    DisposableEffect(tool, context) {
        val prefs = UiSettings.prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == tool.styleKey(context)) style = tool.style(context)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        style = tool.style(context)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return style
}

class ClockToolsActivity : ComponentActivity() {
    companion object { const val EXTRA_TOOL = "tool" }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        StopwatchKeys.dispatch(this, event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        StopwatchKeys.dispatch(this, event) || super.onKeyUp(keyCode, event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tool = ClockTool.entries.firstOrNull { it.key == intent.getStringExtra(EXTRA_TOOL) }
        if (tool == null) {
            finish()
            return
        }
        enableEdgeToEdge()
        val classic = !UiSettings.expressive(this)
        setContent {
            CompositionLocalProvider(LocalClassicClock provides classic) {
                if (classic) ClassicToolTheme(this) {
                    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    SideEffect { bars(dark) }
                    Content(tool)
                } else AlarminTheme(onDarkChanged = ::bars) { Content(tool) }
            }
        }
    }

    private fun bars(dark: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Content(tool: ClockTool) {
        val style = rememberClockStyle(tool)
        CompositionLocalProvider(LocalChronoStyle provides style) { ToolScreen(tool, style) }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun ToolScreen(tool: ClockTool, style: Int) {
        Scaffold(
            topBar = {
                TopAppBar(title = { Text(stringResource(tool.title)) }, navigationIcon = {
                    IconButton(onClick = { finish() }) {
                        Icon(painterResource(R.drawable.ex_symbol_back), tr("Back", "Назад"))
                    }
                }, actions = {
                    val history = if (tool == ClockTool.STOPWATCH) rememberHistoryAction() else null
                    history?.Button()
                    ClockStyleMenu(tool, style)
                    if (history != null) Box {
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }) {
                            Icon(painterResource(R.drawable.ex_symbol_more), tr("More options", "Дополнительно"))
                        }
                        DropdownMenu(menu, { menu = false }) { history.Entries { menu = false } }
                    }
                })
            }
        ) { inset ->
            Box(Modifier.fillMaxSize().padding(inset).consumeWindowInsets(inset).imePadding()) {
                ClockBody(tool)
            }
        }
    }
}

@Composable
internal fun ClockStyleMenu(tool: ClockTool, style: Int) {
    val context = LocalContext.current
    if (tool != ClockTool.WORLD) Box {
        var expanded by remember { mutableStateOf(false) }
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.chrono_style_icon), stringResource(R.string.chrono_style))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            stringArrayResource(R.array.chrono_styles).forEachIndexed { index, label ->
                DropdownMenuItem(modifier = Modifier.semantics { selected = style == index },
                    text = { Text(label) }, leadingIcon = {
                    RadioButton(selected = style == index, onClick = null)
                }, onClick = {
                    expanded = false
                    tool.setStyle(context, index)
                })
            }
        }
    }
}

@Composable
internal fun ClockBody(tool: ClockTool) {
    when (tool) {
        ClockTool.TIMER -> TimerScreen()
        ClockTool.STOPWATCH -> StopwatchScreen()
        ClockTool.WORLD -> WorldTimeScreen()
    }
}

/** Classic pager pages share the clock state with direct notification entry. */
@Composable
internal fun EmbeddedClock(tool: ClockTool, classic: Boolean) {
    val context = LocalContext.current
    val style = rememberClockStyle(tool)
    CompositionLocalProvider(LocalClassicClock provides classic, LocalChronoStyle provides style) {
        ClassicToolTheme(context) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().imePadding()) {
                    if (tool == ClockTool.TIMER) Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End) {
                        val history = if (tool == ClockTool.STOPWATCH) rememberHistoryAction() else null
                    history?.Button()
                    ClockStyleMenu(tool, style)
                    if (history != null) Box {
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }) {
                            Icon(painterResource(R.drawable.ex_symbol_more), tr("More options", "Дополнительно"))
                        }
                        DropdownMenu(menu, { menu = false }) { history.Entries { menu = false } }
                    }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) { ClockBody(tool) }
                }
            }
        }
    }
}
