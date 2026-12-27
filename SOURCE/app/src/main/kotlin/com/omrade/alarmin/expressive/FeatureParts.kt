package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal class FeatureCardSpacing(val taskInset: Dp, val taskGap: Dp, val eventInset: Dp, val eventGap: Dp)

private val standardSpacing = FeatureCardSpacing(8.dp, 3.dp, 12.dp, 4.dp)
private val moderateSpacing = FeatureCardSpacing(5.dp, 2.dp, 8.dp, 2.dp)
private val compactSpacing = FeatureCardSpacing(2.dp, 0.dp, 4.dp, 0.dp)

internal val InterfaceDensity.featureSpacing: FeatureCardSpacing
    get() = when (this) {
        InterfaceDensity.STANDARD -> standardSpacing
        InterfaceDensity.MODERATE -> moderateSpacing
        InterfaceDensity.COMPACT -> compactSpacing
    }

@Composable
internal fun InlineFeatureDetails(summary: String, accent: String?, accentStyle: TextStyle, note: String?, gap: Dp) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(gap)) {
        Text(summary, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (accent != null) Text(accent, Modifier.alignByBaseline(), style = accentStyle,
            color = MaterialTheme.colorScheme.primary)
        if (note != null) Text(note, Modifier.alignByBaseline(), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun featureRevision(vararg uris: Uri, permissionFlags: Int = 0,
                             minuteClock: MutableLongState? = null): MutableIntState {
    val context = LocalContext.current.applicationContext
    val revision = remember { mutableIntStateOf(0) }
    val sources = uris.toList()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        minuteClock?.longValue = System.currentTimeMillis()
        revision.intValue++
    }
    LifecycleStartEffect(context, sources, permissionFlags, minuteClock) {
        val handler = Handler(Looper.getMainLooper())
        val refresh = Runnable {
            minuteClock?.longValue = System.currentTimeMillis()
            revision.intValue++
        }
        var watching = true
        fun refreshOnce() {
            if (watching) {
                handler.removeCallbacks(refresh)
                handler.post(refresh)
            }
        }
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) = refreshOnce()
        }
        var observed = false
        sources.forEach { uri ->
            try {
                context.contentResolver.registerContentObserver(uri, true, observer)
                observed = true
            } catch (_: SecurityException) {
                // Calendar or Contacts access can be revoked while the application is open.
            }
        }
        val clock = object : BroadcastReceiver() {
            private var recheckZone = false

            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_TIME_TICK && !recheckZone) {
                    minuteClock?.longValue = System.currentTimeMillis()
                } else {
                    // The manifest receiver can rebase next_millis directly in SQLite after our
                    // timezone broadcast. Re-read once on the next tick, never poll every minute.
                    recheckZone = intent.action == Intent.ACTION_TIMEZONE_CHANGED
                    refreshOnce()
                }
            }
        }
        val actions = IntentFilter().apply {
            if (minuteClock != null) addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction("com.omrade.alarmin.DATABASE_REOPENED")
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context, clock, actions, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onStopOrDispose {
            watching = false
            handler.removeCallbacks(refresh)
            if (observed) context.contentResolver.unregisterContentObserver(observer)
            context.unregisterReceiver(clock)
        }
    }
    return revision
}

@Composable
internal fun FeatureHeading(title: String, action: String? = null, onAction: () -> Unit = {}) {
    if (LocalConfiguration.current.fontScale > 1.25f) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (action != null) FeatureAdd(action, onAction)
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            if (action != null) FeatureAdd(action, onAction)
        }
    }
}

@Composable
private fun FeatureAdd(action: String, onAction: () -> Unit) {
    FilledTonalButton(onClick = onAction) {
        Icon(painterResource(R.drawable.ex_symbol_add), contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(action)
    }
}

@Composable
internal fun FeatureToggle(title: String, checked: Boolean, change: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = change, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = title })
    }
}

@Composable
internal fun FeatureEditorActions(close: () -> Unit, save: (() -> Unit)?, enabled: Boolean = true,
                                  busy: Boolean = false) {
    HorizontalDivider()
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        TextButton(onClick = close, enabled = !busy) {
            Text(if (save == null) featureLabel("Close", "Закрыть") else featureLabel("Cancel", "Отмена"))
        }
        if (save != null) Button(onClick = save, enabled = enabled && !busy) {
            Text(featureLabel("Save", "Сохранить"))
        }
    }
}

@Composable
internal fun FeatureConfirm(title: String, detail: String, label: String, cancel: () -> Unit, commit: () -> Unit) {
    PredictiveAlertDialog(
        onDismissRequest = cancel,
        title = { Text(title) },
        text = { Text(detail) },
        confirmButton = { TextButton(onClick = commit) { Text(label) } },
        dismissButton = { TextButton(onClick = cancel) { Text(featureLabel("Cancel", "Отмена")) } },
    )
}

@Composable
internal fun featureDate(date: LocalDate, includeYear: Boolean = true): String {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale, includeYear) {
        val key = locale to includeYear
        featureDateFormatters[key] ?: run {
            val skeleton = if (includeYear) "yMMMd" else "MMMd"
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)
            DateTimeFormatter.ofPattern(pattern, locale).also { featureDateFormatters.put(key, it) }
        }
    }
    return remember(date, formatter) { formatter.format(date) }
}

private val featureDateFormatters = LruCache<Pair<Locale, Boolean>, DateTimeFormatter>(8)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeatureDateDialog(initial: LocalDate, close: () -> Unit, choose: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        yearRange = minOf(1900, initial.year)..maxOf(2100, initial.year),
    )
    PredictiveDatePickerDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton(enabled = state.selectedDateMillis != null, onClick = {
                state.selectedDateMillis?.let { choose(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()) }
            }) { Text(featureLabel("Apply", "Готово")) }
        },
        dismissButton = { TextButton(onClick = close) { Text(featureLabel("Cancel", "Отмена")) } },
    ) { DatePicker(state) }
}

@Composable
internal fun FeatureTimeDialog(initial: LocalTime, close: () -> Unit, choose: (LocalTime) -> Unit) {
    AdaptiveTimeDialog(initial.hour * 60 + initial.minute, featureLabel("Reminder time", "Время напоминания"),
        featureLabel("Apply", "Готово"), onDismiss = close) {
        choose(LocalTime.of(it / 60, it % 60))
    }
}
