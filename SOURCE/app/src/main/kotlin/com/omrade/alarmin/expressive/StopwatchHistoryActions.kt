package com.omrade.alarmin.expressive

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.view.Menu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.omrade.alarmin.MainActivity
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.clock.StopwatchHistory
import com.omrade.alarmin.clock.StopwatchOptions
import com.omrade.alarmin.clock.StopwatchSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Both menus observe the stored run, never the rapidly changing frame time. */
internal data class HistoryAction(val save: Boolean = false, val show: Boolean = false) {
    val title get() = if (save) R.string.watch_history_save else R.string.watch_history_open
    val icon get() = if (save) R.drawable.ic_watch_save else R.drawable.ic_watch_history
    fun invoke(context: Context) {
        if (save) StopwatchHistoryActivity.save(context) else StopwatchHistoryActivity.open(context)
    }
}

private class ActionObserver(
    private val context: Context,
    private val owner: LifecycleOwner,
    private val change: (HistoryAction) -> Unit,
) : DefaultLifecycleObserver, SharedPreferences.OnSharedPreferenceChangeListener {
    private val watch = context.getSharedPreferences("alarmin_stopwatch", Context.MODE_PRIVATE)
    private val options = StopwatchOptions(context)
    private var query: Job? = null

    override fun onResume(owner: LifecycleOwner) {
        watch.registerOnSharedPreferenceChangeListener(this)
        UiSettings.prefs(context).registerOnSharedPreferenceChangeListener(this)
        refresh()
    }

    override fun onPause(owner: LifecycleOwner) = detach()

    fun detach() {
        query?.cancel()
        watch.unregisterOnSharedPreferenceChangeListener(this)
        UiSettings.prefs(context).unregisterOnSharedPreferenceChangeListener(this)
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        if (key == null || key == "state" || key == StopwatchOptions.HISTORY) refresh()
    }

    private fun refresh() {
        query?.cancel()
        val show = options.historyButton()
        // A running watch always has a new elapsed time, including immediately after a save.
        val run = StopwatchSession.current(context)
        if (run.running) {
            change(HistoryAction(true, show))
            return
        }
        query = owner.lifecycleScope.launch {
            val action = withContext(Dispatchers.IO) {
                try {
                    if (run.watch.isEmpty) HistoryAction(false, show && StopwatchHistory.any(context))
                    else HistoryAction(!StopwatchHistory.contains(context, run.runId, run.watch), show)
                } catch (error: RuntimeException) {
                    Log.w("Alarmin", "Unable to check stopwatch history", error)
                    HistoryAction(!run.watch.isEmpty, show && !run.watch.isEmpty)
                }
            }
            change(action)
        }
    }
}

/** The Classic pager retains its original action bar and overflow menu. */
class ClassicHistoryMenu(private val activity: MainActivity) {
    private var menu: Menu? = null
    private var action = HistoryAction()
    private var active = false
    private val observer = ActionObserver(activity, activity) {
        if (it != action) {
            action = it
            render()
        }
    }

    fun attach(menu: Menu) {
        this.menu = menu
        menu.findItem(R.id.action_watch_button).setOnMenuItemClickListener { action.invoke(activity); true }
        menu.findItem(R.id.action_watch_save).setOnMenuItemClickListener { StopwatchHistoryActivity.save(activity); true }
        menu.findItem(R.id.action_watch_history).setOnMenuItemClickListener { StopwatchHistoryActivity.open(activity); true }
        render()
    }

    fun activate(selected: Boolean) {
        if (selected == active) return
        active = selected
        if (selected) activity.lifecycle.addObserver(observer)
        else {
            activity.lifecycle.removeObserver(observer)
            observer.detach()
            action = HistoryAction()
        }
        render()
    }

    private fun render() {
        val actions = menu ?: return
        actions.findItem(R.id.action_watch_button).apply {
            isVisible = active && action.show
            if (isVisible) {
                setTitle(action.title)
                contentDescription = activity.getString(action.title)
                setIcon(action.icon)
            }
        }
        actions.findItem(R.id.action_watch_history).isVisible = active
        actions.findItem(R.id.action_watch_save).isVisible = active && action.save && !action.show
    }
}

@Composable
internal fun rememberHistoryAction(): HistoryAction {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    var action by remember(context) { mutableStateOf(HistoryAction()) }
    DisposableEffect(context, owner) {
        val observer = ActionObserver(context, owner) { action = it }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            observer.detach()
        }
    }
    return action
}

@Composable
internal fun HistoryAction.Button() {
    val context = LocalContext.current
    if (show) IconButton(onClick = { invoke(context) }) {
        Icon(painterResource(icon), stringResource(title))
    }
}

@Composable
internal fun HistoryAction.Entries(close: () -> Unit) {
    val context = LocalContext.current
    if (!show && save) DropdownMenuItem(
        text = { Text(stringResource(R.string.watch_history_save)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_watch_save), null) },
        onClick = { close(); StopwatchHistoryActivity.save(context) },
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.watch_history_open)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_watch_history), null) },
        onClick = { close(); StopwatchHistoryActivity.open(context) },
    )
}
