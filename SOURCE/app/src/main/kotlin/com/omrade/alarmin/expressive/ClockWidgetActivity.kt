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
                SelectFace(id, initial) { face, seconds, city ->
                    if (ClockWidgetProvider.configure(this, id, face, seconds, city)) {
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
    private fun SelectFace(id: Int, initial: Int, save: (Int, Boolean, String) -> Unit) {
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
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { finish() }) { Text(stringResource(android.R.string.cancel)) }
                    Button(onClick = { save(selected, seconds[selected], city) }) {
                        Text(stringResource(R.string.clock_widget_apply))
                    }
                }
            }
        }
    }
}
