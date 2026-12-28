package com.omrade.alarmin.expressive

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.clock.Stopwatch
import com.omrade.alarmin.clock.StopwatchHistory
import com.omrade.alarmin.clock.StopwatchHistory.Entry
import com.omrade.alarmin.clock.StopwatchSession
import com.omrade.alarmin.database.DatabaseSnapshots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val RUN = "run"
private const val ELAPSED = "elapsed"
private const val LAPS = "laps"
private const val TAKEN = "taken"

private fun ComponentActivity.historyContent(content: @Composable () -> Unit) {
    enableEdgeToEdge()
    val classic = !UiSettings.expressive(this)
    fun bars(dark: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    setContent {
        CompositionLocalProvider(LocalClassicClock provides classic) {
            if (classic) ClassicToolTheme(this) {
                val dark = MaterialTheme.colorScheme.background.luminance() < .5f
                SideEffect { bars(dark) }
                content()
            } else AlarminTheme(onDarkChanged = ::bars, content = content)
        }
    }
}

@Composable
private fun historyDate(timestamp: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val pattern = stringResource(R.string.stopwatch_history_date)
    val formatter = remember(locale, pattern) { DateTimeFormatter.ofPattern(pattern, locale) }
    return formatter.format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()))
}

class StopwatchSaveActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runId = intent.getStringExtra(RUN)
        val taken = intent.getLongExtra(TAKEN, 0)
        val elapsed = intent.getLongExtra(ELAPSED, -1)
        val laps = intent.getIntExtra(LAPS, -1)
        if (runId.isNullOrBlank() || taken <= 0 || elapsed < 0 || laps < 0) {
            finish()
            return
        }
        historyContent {
            val database = rememberSaveable { DatabaseSnapshots.activeName(this) }
            val automatic = stringResource(R.string.stopwatch_history_auto, historyDate(taken))
            var name by rememberSaveable { mutableStateOf("") }
            var submitted by rememberSaveable { mutableStateOf<String?>(null) }
            var failed by remember { mutableStateOf(false) }
            val title = submitted
            val busy = title != null
            if (title != null) LaunchedEffect(title) {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        // Only the lap prefix and elapsed time at the original tap are saved.
                        // A new run or a different database must never supply unrelated laps.
                        val current = StopwatchSession.current(this@StopwatchSaveActivity)
                        if (current.runId != runId || database != DatabaseSnapshots.activeName(this@StopwatchSaveActivity))
                            return@runCatching null
                        val snapshot = current.watch.snapshotAt(elapsed, laps)
                        StopwatchHistory.save(this@StopwatchSaveActivity, runId, title, taken, snapshot)
                    }
                }
                if (result.isFailure) {
                    failed = true
                    submitted = null
                } else {
                    val message = when (result.getOrNull()) {
                        null -> R.string.stopwatch_history_expired
                        0L -> R.string.stopwatch_history_duplicate
                        else -> R.string.stopwatch_history_saved
                    }
                    Toast.makeText(this@StopwatchSaveActivity, message, Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
            PredictiveAlertDialog(
                onDismissRequest = { if (!busy) finish() },
                title = { Text(stringResource(R.string.watch_history_save)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(Stopwatch.time(elapsed) + " · " + stringResource(R.string.stopwatch_history_count, laps))
                        OutlinedTextField(value = name, onValueChange = { name = it.take(160) },
                            label = { Text(stringResource(R.string.stopwatch_history_name)) },
                            placeholder = { Text(automatic) }, singleLine = true,
                            enabled = !busy, modifier = Modifier.fillMaxWidth())
                        if (failed) Text(stringResource(R.string.stopwatch_history_save_error),
                            color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (submitted == null) submitted = name.trim().ifEmpty { automatic }
                    }, enabled = !busy) { Text(stringResource(R.string.stopwatch_history_save)) }
                },
                dismissButton = {
                    TextButton(onClick = { finish() }, enabled = !busy) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }
    }
}

class StopwatchHistoryActivity : ComponentActivity() {
    companion object {
        @JvmStatic fun open(context: Context) {
            context.startActivity(Intent(context, StopwatchHistoryActivity::class.java))
        }

        @JvmStatic fun save(context: Context) {
            val taken = System.currentTimeMillis()
            val current = StopwatchSession.current(context)
            if (current.watch.isEmpty || current.runId.isBlank()) return
            // Bound the Intent size even after thousands of laps.
            context.startActivity(Intent(context, StopwatchSaveActivity::class.java)
                .putExtra(RUN, current.runId)
                .putExtra(TAKEN, taken)
                .putExtra(ELAPSED, current.watch.elapsedAt(0))
                .putExtra(LAPS, current.watch.lapCount()))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        historyContent {
            var database by remember { mutableStateOf(DatabaseSnapshots.activeName(this)) }
            var reload by remember { mutableIntStateOf(0) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                database = DatabaseSnapshots.activeName(this)
                reload++
            }
            key(database) { History(database, reload) { reload++ } }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun History(database: String, reload: Int, refresh: () -> Unit) {
        var entries by remember { mutableStateOf<List<Entry>?>(null) }
        var failed by remember { mutableStateOf(false) }
        var selected by rememberSaveable { mutableLongStateOf(0L) }
        var confirm by rememberSaveable { mutableStateOf<String?>(null) }
        var deleting by remember { mutableStateOf(false) }
        val list = rememberLazyListState()
        LaunchedEffect(reload) {
            failed = false
            val result = withContext(Dispatchers.IO) {
                runCatching { StopwatchHistory.list(this@StopwatchHistoryActivity) }
            }
            entries = result.getOrNull()
            failed = result.isFailure
            if (entries?.none { it.id == selected } == true) {
                selected = 0L
                confirm = null
            }
        }
        val rows = entries
        val current = rows?.firstOrNull { it.id == selected }
        val target = current?.let { "${it.runId}/${it.id}/${it.savedAt}" }
        fun back() {
            if (deleting) return
            if (current == null) finish() else selected = 0L
        }
        BackHandler(current != null) { back() }
        Scaffold(topBar = {
            TopAppBar(
                title = { Text(stringResource(if (current == null) R.string.watch_history_open
                    else R.string.stopwatch_history_result), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = ::back) {
                        Icon(painterResource(R.drawable.ex_symbol_back), tr("Back", "Назад"))
                    }
                },
                actions = {
                    if (current != null) IconButton(onClick = { confirm = target }, enabled = !deleting) {
                        Icon(painterResource(R.drawable.ex_symbol_trash),
                            stringResource(R.string.stopwatch_history_remove))
                    }
                },
            )
        }) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                val body = Modifier.widthIn(max = 640.dp).fillMaxHeight().padding(horizontal = 16.dp)
                when {
                    failed -> Column(body, verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.stopwatch_history_load_error))
                        TextButton(onClick = refresh) { Text(stringResource(R.string.stopwatch_history_retry)) }
                    }
                    rows == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    current != null -> HistoryDetail(current, body)
                    rows.isEmpty() -> Text(stringResource(R.string.stopwatch_history_empty),
                        Modifier.align(Alignment.Center).padding(20.dp))
                    else -> LazyColumn(body, state = list, contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(rows, key = { it.id }) { row ->
                            Card(onClick = { selected = row.id }, modifier = Modifier.fillMaxWidth()) {
                                Summary(row, compact = true)
                            }
                        }
                    }
                }
            }
        }
        if (current != null && confirm != null && confirm == target) {
            PredictiveAlertDialog(
                onDismissRequest = { if (!deleting) confirm = null },
                title = { Text(stringResource(R.string.stopwatch_history_confirm)) },
                text = { Text(stringResource(R.string.stopwatch_history_question, current.title),
                    Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = {
                    TextButton(onClick = { deleting = true }, enabled = !deleting) {
                        Text(stringResource(R.string.stopwatch_history_delete), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirm = null }, enabled = !deleting) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
            if (deleting) LaunchedEffect(current.id) {
                val deleted = withContext(Dispatchers.IO) {
                    runCatching {
                        database == DatabaseSnapshots.activeName(this@StopwatchHistoryActivity) &&
                            StopwatchHistory.delete(this@StopwatchHistoryActivity, current)
                    }.getOrDefault(false)
                }
                deleting = false
                confirm = null
                if (deleted) {
                    entries = rows.orEmpty().filterNot { it.id == current.id }
                    selected = 0L
                } else {
                    Toast.makeText(this@StopwatchHistoryActivity, R.string.stopwatch_history_delete_error,
                        Toast.LENGTH_SHORT).show()
                    refresh()
                }
            }
        }
    }

    @Composable
    private fun Summary(entry: Entry, compact: Boolean) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleLarge,
                maxLines = if (compact) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            Text(historyDate(entry.savedAt), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(Stopwatch.time(entry.snapshot.elapsedAt(0)), style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary)
            val watch = entry.snapshot
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.stopwatch_history_count, watch.lapCount()))
                if (watch.lapCount() > 0) {
                    val best = remember(watch) { (0 until watch.lapCount()).minOf(watch::lapDuration) }
                    Text(stringResource(R.string.stopwatch_history_best, Stopwatch.time(best)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    @Composable
    private fun HistoryDetail(entry: Entry, modifier: Modifier) {
        val watch = entry.snapshot
        LazyColumn(modifier, contentPadding = PaddingValues(vertical = 12.dp)) {
            item { Card { Summary(entry, compact = false) } }
            if (watch.lapCount() > 0) {
                item { LapHeading() }
                items(watch.lapCount()) { i ->
                    LapResult(i + 1, watch.lapDuration(i), watch.lapTotal(i))
                }
            }
        }
    }
}
