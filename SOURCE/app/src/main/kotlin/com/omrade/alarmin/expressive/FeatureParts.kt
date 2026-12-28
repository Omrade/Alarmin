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
import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.draw.clipToBounds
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
internal fun FeatureHeading(title: String) {
    Text(title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall)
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
internal fun FeatureEditor(modifier: Modifier, close: () -> Unit, save: (() -> Unit)?,
                           enabled: Boolean = true, busy: Boolean = false,
                           content: @Composable ColumnScope.() -> Unit) {
    EditorFrame(modifier, save ?: close, enabled, busy, readOnly = save == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** Keep the action on the same axis as the list FAB. Only the form scrolls.
 * Reserve clearance along the short edge of the form, including when the IME is open.
 * Neither a switch nor a focused field can end up underneath the action. */
@Composable
internal fun EditorFrame(modifier: Modifier, action: (() -> Unit)?, enabled: Boolean = true,
                         busy: Boolean = false, readOnly: Boolean = false,
                         form: @Composable () -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize().imePadding()) {
        val beside = maxWidth > maxHeight || maxWidth >= 520.dp
        val size = 56.dp
        val end = 16.dp
        val bottom = 12.dp
        val insets = when {
            action == null -> PaddingValues(0.dp)
            beside -> PaddingValues(end = size + end + 8.dp)
            else -> PaddingValues(bottom = size + bottom + 8.dp)
        }
        Box(Modifier.fillMaxSize().padding(insets).clipToBounds()) { form() }
        if (action != null) {
            val label = if (readOnly) featureLabel("Close", "Закрыть") else featureLabel("Save", "Сохранить")
            val icon = painterResource(if (readOnly) R.drawable.ex_symbol_clear else R.drawable.ex_symbol_done)
            val button = Modifier.align(Alignment.BottomEnd).padding(end = end, bottom = bottom)
                .size(size).semantics { role = Role.Button; contentDescription = label }
            // Synchronous saves can close the editor before the next recomposition.
            // Guard against a second tap (including accessibility clicks) on the same draft.
            val lastPress = remember { mutableLongStateOf(-1000L) }
            if (enabled && !busy) {
                FloatingActionButton(
                    onClick = {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastPress.longValue > ViewConfiguration.getDoubleTapTimeout()) {
                            lastPress.longValue = now
                            action()
                        }
                    },
                    modifier = button,
                    shape = CircleShape,
                ) { Icon(icon, null) }
            } else {
                // FloatingActionButton has no disabled state. Keep its footprint without a click target.
                Surface(
                    modifier = button.semantics { disabled() }, shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .38f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        else Icon(icon, null)
                    }
                }
            }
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
