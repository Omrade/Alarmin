package com.omrade.alarmin.expressive

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.clock.ClockTool

internal val LocalClassicClock = staticCompositionLocalOf { false }

class ClockToolsActivity : ComponentActivity() {
    companion object { const val EXTRA_TOOL = "tool" }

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
        var style by remember(tool) { mutableIntStateOf(tool.style(this)) }
        CompositionLocalProvider(LocalChronoStyle provides style) {
            ToolScreen(tool) {
                tool.setStyle(this, it)
                style = it
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun ToolScreen(tool: ClockTool, changeStyle: (Int) -> Unit) {
        Scaffold(
            topBar = {
                TopAppBar(title = { Text(stringResource(tool.title)) }, navigationIcon = {
                    IconButton(onClick = { finish() }) {
                        Icon(painterResource(R.drawable.ex_symbol_back), tr("Back", "Назад"))
                    }
                }, actions = {
                    ClockStyleMenu(tool, changeStyle)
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
internal fun ClockStyleMenu(tool: ClockTool, changeStyle: (Int) -> Unit) {
    if (tool != ClockTool.WORLD) Box {
        var expanded by remember { mutableStateOf(false) }
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.chrono_style_icon), stringResource(R.string.chrono_style))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            stringArrayResource(R.array.chrono_styles).forEachIndexed { index, label ->
                DropdownMenuItem(text = { Text(label) }, leadingIcon = {
                    RadioButton(selected = LocalChronoStyle.current == index, onClick = null)
                }, onClick = {
                    expanded = false
                    changeStyle(index)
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
    val context = androidx.compose.ui.platform.LocalContext.current
    var style by remember(tool) { mutableIntStateOf(tool.style(context)) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        style = tool.style(context)
    }
    CompositionLocalProvider(LocalClassicClock provides classic, LocalChronoStyle provides style) {
        ClassicToolTheme(context) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().imePadding()) {
                    if (tool != ClockTool.WORLD) Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End) {
                        ClockStyleMenu(tool) {
                            tool.setStyle(context, it)
                            style = it
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) { ClockBody(tool) }
                }
            }
        }
    }
}
