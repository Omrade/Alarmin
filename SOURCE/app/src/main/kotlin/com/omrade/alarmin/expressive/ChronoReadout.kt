package com.omrade.alarmin.expressive

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.omrade.alarmin.alarms.ChronoFace

internal val LocalChronoStyle = compositionLocalOf { 0 }

/** An optional face for the same monotonic reading. The digital caption owns accessibility. */
@Composable
internal fun ChronoReadout(millis: Long, countdown: Boolean) {
    val style = LocalChronoStyle.current
    if (style == 0) return
    val palette = MaterialTheme.colorScheme
    val modern = !LocalClassicClock.current
    val analog = style <= 2
    // ClassicToolTheme resolves the Activity's live background. ChronoFace chooses the
    // independent analog or mechanical finish from that brightness and the saved preference.
    val paper = if (modern) palette.surfaceContainerHigh.toArgb() else palette.background.toArgb()
    val ink = palette.onSurface.toArgb()
    val metal = if (analog) palette.tertiary.toArgb() else palette.onSurfaceVariant.toArgb()
    val accent = palette.primary.toArgb()
    val compact = LocalConfiguration.current.screenHeightDp < 540
    val height = if (compact) 150.dp else if (analog) 212.dp else 168.dp
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        AndroidView(factory = { ChronoFace(it) }, modifier = Modifier.widthIn(max = 420.dp)
            .fillMaxWidth().height(height).clearAndSetSemantics {}, update = {
            it.display(style, modern, millis, countdown, paper, ink, metal, accent)
        })
    }
}
