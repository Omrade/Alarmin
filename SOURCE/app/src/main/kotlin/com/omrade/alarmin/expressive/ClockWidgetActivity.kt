package com.omrade.alarmin.expressive

import android.appwidget.AppWidgetManager.*
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
        val initial = ClockWidgetProvider.style(this, id).coerceIn(0, 4)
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
                SelectFace(initial) { face ->
                    if (ClockWidgetProvider.configure(this, id, face)) {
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
    private fun SelectFace(initial: Int, save: (Int) -> Unit) {
        var selected by rememberSaveable { mutableIntStateOf(initial) }
        val labels = stringArrayResource(R.array.clock_widget_faces)
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
                Text(stringResource(R.string.clock_widget_title), Modifier.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.headlineSmall)
                Column(Modifier.weight(1f).selectableGroup().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    labels.forEachIndexed { index, label ->
                        val active = selected == index
                        Surface(shape = MaterialTheme.shapes.large,
                            color = if (active) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().selectable(active, role = Role.RadioButton) { selected = index }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                // Render exactly the same live RemoteViews as the launcher.
                                AndroidView(factory = { ctx ->
                                    ClockWidgetProvider.preview(ctx, index, 92, 68).apply(ctx, null)
                                }, modifier = Modifier.size(92.dp, 68.dp).clearAndSetSemantics {})
                                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                RadioButton(active, onClick = null)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { finish() }) { Text(stringResource(android.R.string.cancel)) }
                    Button(onClick = { save(selected) }) { Text(stringResource(R.string.clock_widget_apply)) }
                }
            }
        }
    }
}
