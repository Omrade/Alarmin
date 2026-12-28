package com.omrade.alarmin.expressive

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import com.omrade.alarmin.NavSection
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings
import kotlin.math.roundToInt

/** Keep the six rows mounted while dragging, including those outside the scroll viewport.
 * Positions are relative to the unchanged layout. Only a completed drop writes a preference. */
private class SectionDrag(val from: Int, val scrollStart: Int, heights: IntArray) {
    private val tops = IntArray(heights.size + 1).apply {
        for (i in heights.indices) this[i + 1] = this[i] + heights[i]
    }
    private val height = heights[from]
    var travel by mutableFloatStateOf(0f)
    val viewportCenter get() = tops[from] + height * .5f - scrollStart + travel

    fun destination(scroll: Int): Int {
        val center = viewportCenter + scroll
        return tops.indexOfLast { it <= center }.coerceIn(0, tops.lastIndex - 1)
    }

    fun shift(index: Int, scroll: Int): Int {
        val to = destination(scroll)
        return when {
            index == from -> (travel + scroll - scrollStart).roundToInt()
            index > from && index <= to -> -height
            index < from && index >= to -> height
            else -> 0
        }
    }
}

class NavigationOrderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val classic = !UiSettings.expressive(this)
        setContent {
            if (classic) ClassicToolTheme(this) {
                val dark = MaterialTheme.colorScheme.background.luminance() < .5f
                SideEffect { bars(dark) }
                OrderScreen(true)
            } else AlarminTheme(onDarkChanged = ::bars) { OrderScreen(false) }
        }
    }

    private fun bars(dark: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun OrderScreen(classic: Boolean) {
        var order by remember { mutableStateOf(NavSection.order(this).toList()) }
        var shown by remember { mutableStateOf(NavSection.visibleOrder(this).toSet()) }
        val heights = remember { mutableMapOf<NavSection, Int>() }
        val scroll = rememberScrollState()
        var drag by remember { mutableStateOf<SectionDrag?>(null) }
        val haptic = LocalHapticFeedback.current
        val density = LocalDensity.current
        val colors = MaterialTheme.colorScheme

        fun refresh() {
            order = NavSection.order(this).toList()
            shown = NavSection.visibleOrder(this).toSet()
        }

        fun move(item: NavSection, to: Int): Boolean {
            if (to !in order.indices || !NavSection.move(this, item, to)) return false
            refresh()
            return true
        }

        // Keep the dragged row under the finger when a short landscape window scrolls.
        LaunchedEffect(drag, density) {
            val current = drag ?: return@LaunchedEffect
            val band = with(density) { 48.dp.toPx() }
            val speed = with(density) { 480.dp.toPx() }
            var last = withFrameNanos { it }
            while (drag === current) {
                val now = withFrameNanos { it }
                val edge = minOf(band, scroll.viewportSize * .3f)
                val center = current.viewportCenter
                val distance = when {
                    edge <= 0f || current.travel == 0f -> 0f
                    center < edge -> center - edge
                    center > scroll.viewportSize - edge -> center - scroll.viewportSize + edge
                    else -> 0f
                }
                if (distance != 0f) {
                    val seconds = ((now - last) / 1e9f).coerceAtMost(.05f)
                    scroll.scrollBy((distance / edge).coerceIn(-1f, 1f) * speed * seconds)
                }
                last = now
            }
        }

        Scaffold(topBar = {
            TopAppBar(title = { Text(stringResource(R.string.nav_order_title)) }, navigationIcon = {
                IconButton(onClick = { finish() }) {
                    Icon(painterResource(R.drawable.ex_symbol_back), tr("Back", "Назад"))
                }
            })
        }) { inset ->
            Box(Modifier.fillMaxSize().padding(inset), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 12.dp)
                    .verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
                    order.forEachIndexed { index, item ->
                        key(item) {
                            val title = stringResource(item.title)
                            val visible = item in shown
                            val moving = drag?.from == index
                            val handle = Modifier.pointerInput(item, order) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        val sizes = IntArray(order.size) { heights.getValue(order[it]) }
                                        drag = SectionDrag(index, scroll.value, sizes)
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragCancel = { drag = null },
                                    onDragEnd = {
                                        val to = drag?.destination(scroll.value)
                                        drag = null
                                        if (to != null && to != index) move(item, to)
                                    },
                                    onDrag = { change, delta ->
                                        change.consume()
                                        drag?.let { it.travel += delta.y }
                                    },
                                )
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth().onSizeChanged { heights[item] = it.height }
                                    .zIndex(if (moving) 1f else 0f)
                                    .offset { IntOffset(0, drag?.shift(index, scroll.value) ?: 0) }
                                    .padding(vertical = 2.dp),
                                shape = MaterialTheme.shapes.medium,
                                color = when {
                                    moving -> colors.secondaryContainer
                                    classic -> colors.surface
                                    else -> colors.surfaceContainer
                                },
                                shadowElevation = if (moving) 5.dp else 0.dp,
                            ) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    MoveHandle(title, index, order.size, handle) { move(item, it) }
                                    Icon(painterResource(item.icon(this@NavigationOrderActivity)), null,
                                        Modifier.size(24.dp), tint = when {
                                            classic -> Color.Unspecified
                                            visible -> colors.primary
                                            else -> colors.onSurfaceVariant
                                        })
                                    Text(title, Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.bodyLarge)
                                    val toggle = stringResource(R.string.nav_order_show, title)
                                    Switch(checked = visible, enabled = drag == null,
                                        modifier = Modifier.semantics { contentDescription = toggle },
                                        onCheckedChange = { enabled ->
                                            if (!item.setVisible(this@NavigationOrderActivity, enabled)) {
                                                Toast.makeText(this@NavigationOrderActivity,
                                                    R.string.nav_order_last, Toast.LENGTH_SHORT).show()
                                            }
                                            refresh()
                                        })
                                }
                            }
                        }
                    }
                    TextButton(onClick = {
                        NavSection.resetOrder(this@NavigationOrderActivity)
                        refresh()
                    }, enabled = drag == null, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.nav_order_reset), textAlign = TextAlign.Center)
                    }
                    Text(stringResource(R.string.nav_order_help), Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun MoveHandle(title: String, index: Int, count: Int, handle: Modifier, move: (Int) -> Boolean) {
    var menu by remember { mutableStateOf(false) }
    val up = stringResource(R.string.nav_order_up)
    val down = stringResource(R.string.nav_order_down)
    val position = stringResource(R.string.nav_order_position, index + 1, count)
    Box(handle) {
        IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp).semantics {
            stateDescription = position
            customActions = buildList {
                if (index > 0) add(CustomAccessibilityAction(up) { move(index - 1) })
                if (index < count - 1) add(CustomAccessibilityAction(down) { move(index + 1) })
            }
        }) {
            Icon(painterResource(R.drawable.nav_drag_handle), stringResource(R.string.nav_order_move, title))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(up) }, enabled = index > 0, onClick = {
                menu = false
                move(index - 1)
            })
            DropdownMenuItem(text = { Text(down) }, enabled = index < count - 1, onClick = {
                menu = false
                move(index + 1)
            })
        }
    }
}
