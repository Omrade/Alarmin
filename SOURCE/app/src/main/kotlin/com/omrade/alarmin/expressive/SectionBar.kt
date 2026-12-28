package com.omrade.alarmin.expressive

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Measure labels at the user's text scale. Only the labelled row can exceed a normal phone width. */
@Composable
internal fun SectionBar(tabs: List<HomeTab>, active: HomeTab, labels: Boolean, change: (HomeTab) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer) {
        BoxWithConstraints(Modifier.fillMaxWidth().windowInsetsPadding(NavigationBarDefaults.windowInsets)) {
            val width = maxWidth
            val density = LocalDensity.current
            val minWidth = if (labels) {
                val measure = androidx.compose.ui.text.rememberTextMeasurer()
                val style = MaterialTheme.typography.labelMedium
                val longest = tabs.maxOf { measure.measure(it.label(), style).size.width }
                maxOf(90.dp, with(density) { longest.toDp() } + 14.dp)
            } else 48.dp
            val scroll = rememberScrollState()
            val crowded = width < minWidth * tabs.size
            Row(Modifier.fillMaxWidth().selectableGroup().then(
                if (crowded) Modifier.horizontalScroll(scroll) else Modifier
            ), verticalAlignment = Alignment.CenterVertically) {
                tabs.forEach { item ->
                    key(item) {
                        val label = item.label()
                        val checked = active == item
                        val bring = remember { BringIntoViewRequester() }
                        LaunchedEffect(checked, width, labels, tabs) {
                            if (checked && crowded) {
                                withFrameNanos { }
                                bring.bringIntoView()
                            }
                        }
                        val space = if (crowded) Modifier.widthIn(min = minWidth) else Modifier.weight(1f)
                        Column(space.bringIntoViewRequester(bring).heightIn(min = if (labels) 72.dp else 56.dp)
                            .semantics { selected = checked }
                            .combinedClickable(role = Role.Tab, onClick = { change(item) },
                                onLongClick = { Toast.makeText(context, label, Toast.LENGTH_SHORT).show() })
                            .padding(horizontal = if (labels) 6.dp else 0.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                            Box(Modifier.width(58.dp).height(32.dp)
                                .background(if (checked) colors.secondaryContainer else colors.surfaceContainer, CircleShape),
                                contentAlignment = Alignment.Center) {
                                Icon(painterResource(item.symbol), if (labels) null else label,
                                    tint = if (checked) colors.onSecondaryContainer else colors.onSurfaceVariant)
                            }
                            if (labels) Text(label, style = MaterialTheme.typography.labelMedium,
                                color = if (checked) colors.onSurface else colors.onSurfaceVariant,
                                maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}
