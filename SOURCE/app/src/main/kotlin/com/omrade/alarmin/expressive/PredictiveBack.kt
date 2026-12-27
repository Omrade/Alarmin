package com.omrade.alarmin.expressive

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

internal val LocalScreenBackEnabled = staticCompositionLocalOf { true }

private class BackMotion {
    private var fraction by mutableFloatStateOf(0f)
    private var direction = 1f
    private var returnAnimation: Job? = null

    val layer = Modifier.graphicsLayer {
        translationX = direction * fraction * 24.dp.toPx()
        alpha = 1f - fraction * 0.18f
    }

    @Composable
    fun Handle(onBack: () -> Unit, animateBack: Boolean = true) {
        val enabled by rememberUpdatedState(LocalScreenBackEnabled.current)
        val reduceMotion by rememberUpdatedState(!animateBack)
        val complete by rememberUpdatedState(onBack)
        val scope = rememberCoroutineScope()
        PredictiveBackHandler(enabled) { events ->
            returnAnimation?.cancel()
            returnAnimation = null
            fraction = 0f
            val animationsEnabled = currentCoroutineContext()[MotionDurationScale]?.scaleFactor != 0f
            try {
                events.collect { event ->
                    if (enabled && animationsEnabled && !reduceMotion) {
                        direction = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                        fraction = event.progress.coerceIn(0f, 1f)
                    }
                }
            } catch (cancelled: CancellationException) {
                if (fraction > 0f && enabled && animationsEnabled && !reduceMotion) {
                    returnAnimation = scope.launch {
                        animate(fraction, 0f, animationSpec = tween(160)) { value, _ -> fraction = value }
                    }
                } else {
                    fraction = 0f
                }
                throw cancelled
            }
            fraction = 0f
            if (enabled) complete()
        }
    }
}

@Composable
internal fun predictiveBackModifier(onBack: () -> Unit, animateBack: Boolean = true): Modifier {
    val motion = remember { BackMotion() }
    motion.Handle(onBack, animateBack)
    return motion.layer
}

@Composable
internal fun PredictiveAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    val motion = remember { BackMotion() }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            // The slot runs inside the Material dialog's window and uses its Back dispatcher.
            motion.Handle(onDismissRequest)
            confirmButton()
        },
        modifier = modifier.then(motion.layer),
        dismissButton = dismissButton,
        title = title,
        text = text,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PredictiveDatePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = remember { BackMotion() }
    DatePickerDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            motion.Handle(onDismissRequest)
            confirmButton()
        },
        modifier = motion.layer,
        dismissButton = dismissButton,
        content = content,
    )
}
