package com.omrade.alarmin.expressive

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.alarms.AlarmWidgetProvider
import com.omrade.alarmin.clock.ClockWidgetProvider
import com.omrade.alarmin.clock.WidgetOpacity
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Select a bound instance, not a provider or a shared face. No user alarm data in the list. */
class WidgetOpacityActivity : ComponentActivity() {
    private data class Entry(val id: Int, val label: String, val face: Int, val percent: Int)

    private fun entries(): List<Entry> {
        val manager = AppWidgetManager.getInstance(this)
        val faces = resources.getStringArray(R.array.clock_widget_faces)
        val clocks = manager.getAppWidgetIds(ComponentName(this, ClockWidgetProvider::class.java))
        val alarms = manager.getAppWidgetIds(ComponentName(this, AlarmWidgetProvider::class.java))
        val result = mutableListOf<Entry>()
        for (id in clocks) {
            val face = ClockWidgetProvider.style(this, id)
            if (face !in faces.indices) continue
            val label = when {
                face == ClockWidgetProvider.WORLD -> faces[face] + " · " + ClockWidgetProvider.cityLabel(this, id)
                ClockWidgetProvider.seconds(this, id, face) -> faces[face] + " · " + getString(R.string.clock_widget_seconds_on)
                else -> faces[face]
            }
            result.add(Entry(id, label, face, WidgetOpacity.read(this, id, 100)))
        }
        if (alarms.isNotEmpty()) {
            val fallback = AlarmWidgetProvider.defaultOpacity(this)
            for (id in alarms) result.add(Entry(id, getString(R.string.widget_next_alarm), -1,
                WidgetOpacity.read(this, id, fallback)))
        }
        return result.sortedBy { it.id }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initial = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        setContent {
            val screen: @Composable () -> Unit = {
                val light = MaterialTheme.colorScheme.background.luminance() > .5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
                var widgets by remember { mutableStateOf(entries()) }
                var selected by rememberSaveable { mutableIntStateOf(initial) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { widgets = entries() }
                val current = widgets.firstOrNull { it.id == selected }
                fun back() {
                    if (current == null || initial != 0) finish()
                    else {
                        selected = 0
                        widgets = entries()
                    }
                }
                BackHandler(current != null) { back() }
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(horizontal = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = ::back) {
                                Icon(painterResource(R.drawable.ex_symbol_back), tr("Back", "Назад"))
                            }
                            Text(stringResource(R.string.widget_opacity), style = MaterialTheme.typography.titleLarge)
                        }
                        if (current != null) {
                            key(current.id) {
                                Adjust(current) {
                                    // A failed update can also mean the host is temporarily unavailable.
                                    val remaining = try { entries() } catch (_: RuntimeException) { widgets }
                                    val removed = remaining.none { it.id == current.id }
                                    if (removed) selected = 0
                                    widgets = remaining
                                    val message = if (removed) R.string.clock_widget_removed else R.string.clock_widget_failure
                                    Toast.makeText(this@WidgetOpacityActivity, message, Toast.LENGTH_SHORT).show()
                                }
                            }
                        } else if (widgets.isEmpty()) {
                            Text(stringResource(R.string.widget_empty), Modifier.padding(12.dp))
                        } else {
                            Text(stringResource(R.string.widget_select), Modifier.padding(12.dp))
                            LazyColumn {
                                items(widgets, key = { it.id }) { item ->
                                    Row(Modifier.fillMaxWidth().clickable { selected = item.id }
                                        .padding(12.dp).heightIn(min = 40.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text("ID " + item.id + " · " + item.label, Modifier.weight(1f))
                                        Text(item.percent.toString() + "%", Modifier.padding(start = 12.dp),
                                            style = MaterialTheme.typography.titleMedium)
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            }
            if (UiSettings.expressive(this)) AlarminTheme(onDarkChanged = {}, content = screen)
            else ClassicToolTheme(this, screen)
        }
    }

    @Composable
    private fun Adjust(item: Entry, failed: () -> Unit) {
        var percent by remember(item) { mutableIntStateOf(item.percent) }
        var published by remember(item) { mutableIntStateOf(item.percent) }
        val name = stringResource(R.string.widget_opacity)
        fun publish() {
            if (percent == published) return
            if (WidgetOpacity.set(this, item.id, percent)) published = percent
            else {
                percent = published
                failed()
            }
        }
        // Coalesce drag events so bitmap widgets never cross Binder on every pointer event.
        // Taps, completed gestures and accessibility changes flush the final value immediately.
        LaunchedEffect(item) {
            snapshotFlow { percent }.collect { publish(); delay(100) }
        }
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { publish() }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.widget_opacity_title, item.id, item.label, percent),
                style = MaterialTheme.typography.titleMedium)
            Box(Modifier.fillMaxWidth().height(184.dp).background(Brush.linearGradient(
                listOf(Color(0xff3f536e), Color(0xff8e85a8), Color(0xffc7aa8f))),
                MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
                val wide = item.face !in listOf(0, 1, 4)
                val width = if (wide) 248 else 160
                val height = if (wide) 116 else 160
                key(published) {
                    AndroidView(factory = { ctx ->
                        val preview = if (item.face < 0) AlarmWidgetProvider.preview(ctx, published)
                            else ClockWidgetProvider.preview(ctx, item.face, width, height,
                                ClockWidgetProvider.seconds(ctx, item.id, item.face),
                                published, ClockWidgetProvider.city(ctx, item.id),
                                com.omrade.alarmin.clock.WidgetInfo.read(ctx, item.id))
                        preview.apply(ctx, null)
                    }, modifier = Modifier.size(width.dp, height.dp).clearAndSetSemantics {})
                }
            }
            Slider(value = percent.toFloat(), onValueChange = { percent = it.roundToInt() },
                valueRange = 0f..100f, onValueChangeFinished = ::publish,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = name })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (value in listOf(0, 25, 50, 75, 100)) {
                    TextButton(onClick = { percent = value; publish() },
                        modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) {
                        Text("$value%")
                    }
                }
            }
            Text(stringResource(R.string.widget_instant), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
