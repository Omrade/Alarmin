package com.omrade.alarmin.expressive

import android.app.Activity
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.omrade.alarmin.R
import com.omrade.alarmin.clock.StopwatchOptions

/** Scoped to one focused window and to the resumed stopwatch page within it. */
internal class StopwatchKeys(
    private val options: StopwatchOptions,
    private val press: (Int) -> Unit,
) {
    private val pressedAt = LongArray(3) { -1L }

    private fun handle(event: KeyEvent, button: Int): Boolean {
        if (!options.enabled() || !options.assigned(button)) return false
        // Consume both halves and all repeats of an assigned key, even when this phase
        // has no command. A new physical press is never rejected by a debounce timer.
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (!event.isCanceled && event.repeatCount == 0 &&
                pressedAt[button] != event.downTime) {
                pressedAt[button] = event.downTime
                press(button)
            }
            KeyEvent.ACTION_UP -> pressedAt[button] = -1L
        }
        return true
    }

    companion object {
        @JvmStatic
        fun dispatch(activity: Activity, event: KeyEvent): Boolean {
            val button = when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> StopwatchOptions.UP
                KeyEvent.KEYCODE_VOLUME_DOWN -> StopwatchOptions.DOWN
                else -> return false
            }
            if (!activity.hasWindowFocus() || activity.isFinishing || activity.isDestroyed) return false
            val keys = activity.window.decorView.getTag(R.id.stopwatch_handler) as? StopwatchKeys
            return keys?.handle(event, button) == true
        }
    }
}

@Composable
internal fun StopwatchKeyHandler(options: StopwatchOptions, press: (Int) -> Unit) {
    if (!LocalScreenBackEnabled.current) return // departing page during AnimatedContent
    val window = LocalContext.current.findSettingsActivity()?.window ?: return
    val currentPress by rememberUpdatedState(press)
    LifecycleResumeEffect(window, options) {
        val root = window.decorView
        val keys = StopwatchKeys(options) { currentPress(it) }
        root.setTag(R.id.stopwatch_handler, keys)
        onPauseOrDispose {
            if (root.getTag(R.id.stopwatch_handler) === keys) root.setTag(R.id.stopwatch_handler, null)
        }
    }
}
