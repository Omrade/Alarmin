package com.omrade.alarmin.expressive

import android.appwidget.AppWidgetManager.*
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.clock.ClockWidgetProvider
import com.omrade.alarmin.clock.WidgetInfo
import com.omrade.alarmin.clock.WidgetCaptions
import androidx.compose.foundation.clickable
import androidx.compose.runtime.saveable.listSaver

/** The system binds an instance before configuration. Back leaves it unchanged. */
class ClockWidgetActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(EXTRA_APPWIDGET_ID, INVALID_APPWIDGET_ID)
        val response = Intent().putExtra(EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, response)
        if (intent.action != ACTION_APPWIDGET_CONFIGURE || !ClockWidgetProvider.owns(this, id)) {
            finish()
            return
        }
        enableEdgeToEdge()
        val initial = ClockWidgetProvider.style(this, id).coerceIn(0, ClockWidgetProvider.WORLD)
        val modern = UiSettings.expressive(this)
        setContent {
            val picker: @Composable () -> Unit = {
                val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
                SelectFace(id, initial) { face, seconds, city, info ->
                    if (ClockWidgetProvider.configure(this, id, face, seconds, city, info)) {
                        setResult(RESULT_OK, response)
                        finish()
                    } else Toast.makeText(this, R.string.clock_widget_failure, Toast.LENGTH_SHORT).show()
                }
            }
            if (modern) AlarminTheme(onDarkChanged = {}, content = picker)
            else ClassicToolTheme(this, picker)
        }
    }

    @Composable
    private fun SelectFace(id: Int, initial: Int, save: (Int, Boolean, String, WidgetInfo) -> Unit) {
        val labels = stringArrayResource(R.array.clock_widget_faces)
        var selected by rememberSaveable(id) { mutableIntStateOf(initial) }
        var city by rememberSaveable(id) { mutableStateOf(ClockWidgetProvider.city(this, id)) }
        var choosing by rememberSaveable { mutableStateOf(false) }
        val opacity = remember(id) { com.omrade.alarmin.clock.WidgetOpacity.read(this, id, 100) }
        if (choosing) {
            val cities by produceState<List<City>?>(null) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    catalog(this@ClockWidgetActivity, resources.configuration.locales[0])
                }
            }
            CityPicker(cities, emptyList(), { choosing = false }) { city = it.id; choosing = false }
        }
        // Keep each face's preview independent. Only Apply commits the selected draft.
        var seconds by rememberSaveable(id) {
            mutableStateOf(BooleanArray(labels.size) { ClockWidgetProvider.seconds(this, id, it) })
        }
        var captions by rememberSaveable(id, stateSaver = captionSaver) { mutableStateOf(WidgetInfo.read(this, id)) }
        var describe by rememberSaveable { mutableStateOf(false) }
        if (describe) {
            CaptionDialog(captions, selected, seconds[selected], opacity, city, { describe = false }) {
                captions = it
                describe = false
            }
        }
        val toggleLabel = stringResource(when (selected) {
            2 -> R.string.clock_widget_seconds_drum
            3 -> R.string.clock_widget_show_seconds
            else -> R.string.clock_widget_second_hand
        })
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
                Text(stringResource(R.string.clock_widget_title), Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.headlineSmall)
                Column(Modifier.weight(1f).selectableGroup().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    labels.forEachIndexed { index, label ->
                        val active = selected == index
                        val preview = remember(index) { BringIntoViewRequester() }
                        val ticking = seconds[index]
                        LaunchedEffect(active, ticking) {
                            if (active) {
                                withFrameNanos { }
                                preview.bringIntoView()
                            }
                        }
                        Surface(modifier = Modifier.bringIntoViewRequester(preview),
                            shape = MaterialTheme.shapes.large,
                            color = if (active) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().selectable(active, role = Role.RadioButton) { selected = index }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                // Toggling seconds may change the RemoteViews layout, including the number of drums.
                                key(index, ticking, if (index == ClockWidgetProvider.WORLD) city else null) {
                                    AndroidView(factory = { ctx ->
                                        ClockWidgetProvider.preview(ctx, index, 92, 64, ticking, opacity, city).apply(ctx, null)
                                    }, modifier = Modifier.size(92.dp, 64.dp).clearAndSetSemantics {})
                                }
                                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                RadioButton(active, onClick = null)
                            }
                        }
                    }
                }
                if (selected == ClockWidgetProvider.WORLD) {
                    OutlinedButton(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.widget_city))
                    }
                }
                if (selected < ClockWidgetProvider.TIMER) Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .toggleable(value = seconds[selected], role = Role.Switch) { enabled ->
                        seconds = seconds.copyOf().also { it[selected] = enabled }
                    }.semantics { contentDescription = toggleLabel }.padding(horizontal = 10.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(toggleLabel, Modifier.weight(1f).clearAndSetSemantics {},
                        style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = seconds[selected], onCheckedChange = null)
                }
                if (WidgetInfo.supported(selected)) {
                    OutlinedButton(onClick = { describe = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.widget_info_title))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { finish() }) { Text(stringResource(android.R.string.cancel)) }
                    Button(onClick = { save(selected, seconds[selected], city, captions) }) {
                        Text(stringResource(R.string.clock_widget_apply))
                    }
                }
            }
        }
    }

    @Composable
    private fun CaptionDialog(current: WidgetInfo, face: Int, seconds: Boolean, opacity: Int, city: String,
                              dismiss: () -> Unit, apply: (WidgetInfo) -> Unit) {
        var date by rememberSaveable { mutableStateOf(current.date) }
        var dateFormat by rememberSaveable { mutableIntStateOf(current.dateFormat) }
        var alarm by rememberSaveable { mutableStateOf(current.alarm) }
        var alarmFormat by rememberSaveable { mutableIntStateOf(current.alarmFormat) }
        var style by rememberSaveable { mutableIntStateOf(current.style) }
        val value = remember(date, dateFormat, alarm, alarmFormat, style) {
            WidgetInfo(date, dateFormat, alarm, alarmFormat, style)
        }
        AlertDialog(onDismissRequest = dismiss,
            title = { Text(stringResource(R.string.widget_info_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    key(value) {
                        AndroidView(factory = { ctx ->
                            ClockWidgetProvider.preview(ctx, face, 220, 116, seconds, opacity, city, value)
                                .apply(ctx, null)
                        }, modifier = Modifier.align(Alignment.CenterHorizontally)
                            .size(220.dp, 116.dp).clearAndSetSemantics {})
                    }
                    CaptionToggle(R.string.widget_info_date, date) { date = it }
                    if (date) {
                        val examples = remember { Array(8) { WidgetCaptions.dateExample(this@ClockWidgetActivity, it) } }
                        CaptionChoice(R.string.widget_info_date_format, examples, dateFormat) { dateFormat = it }
                    }
                    CaptionToggle(R.string.widget_info_alarm, alarm) { alarm = it }
                    if (alarm) {
                        CaptionChoice(R.string.widget_info_alarm_format,
                            stringArrayResource(R.array.widget_info_alarms), alarmFormat) { alarmFormat = it }
                        Text(stringResource(R.string.widget_info_hint), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (date || alarm) CaptionChoice(R.string.widget_info_style,
                        stringArrayResource(R.array.widget_info_styles), style) { style = it }
                }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } },
            confirmButton = { TextButton(onClick = { apply(value) }) { Text(stringResource(android.R.string.ok)) } })
    }
}

private val captionSaver = listSaver<WidgetInfo, Any>(
    save = { listOf(it.date, it.dateFormat, it.alarm, it.alarmFormat, it.style) },
    restore = { WidgetInfo(it[0] as Boolean, it[1] as Int, it[2] as Boolean, it[3] as Int, it[4] as Int) },
)

@Composable
private fun CaptionToggle(title: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
        .toggleable(value = checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun CaptionChoice(title: Int, items: Array<String>, index: Int, select: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { open = true }
            .padding(vertical = 6.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.labelMedium)
            Text(items[index], color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyLarge)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEachIndexed { i, label ->
                DropdownMenuItem(text = { Text(label) }, leadingIcon = { RadioButton(i == index, onClick = null) },
                    onClick = { open = false; select(i) })
            }
        }
    }
}
