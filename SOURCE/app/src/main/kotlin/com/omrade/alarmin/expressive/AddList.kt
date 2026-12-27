package com.omrade.alarmin.expressive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings

/** The parent Scaffold already excludes the bars, insets and navigation rail. */
@Composable
internal fun AddList(
    modifier: Modifier,
    label: String,
    add: () -> Unit,
    content: @Composable () -> Unit,
) {
    val compact = UiSettings.iconOnly(LocalContext.current)
    Layout(modifier = modifier.fillMaxSize(), content = {
        Box { content() }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            val action = Modifier.semantics { contentDescription = label }
            if (compact) {
                FloatingActionButton(onClick = add, modifier = action, shape = CircleShape) {
                    Icon(painterResource(R.drawable.ex_symbol_add), null)
                }
            } else {
                ExtendedFloatingActionButton(onClick = add, modifier = action,
                    icon = { Icon(painterResource(R.drawable.ex_symbol_add), null) },
                    text = { Text(label) })
            }
        }
    }) { children, constraints ->
        // Measure the localized button first, including its margins and scaled text.
        // On wide screens reserve a side lane when there is still room for a full card.
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val button = children[1].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val side = width > height && width - button.width >= 344.dp.roundToPx()
        val list = children[0].measure(if (side) Constraints.fixed(width - button.width, height)
            else Constraints.fixed(width, (height - button.height).coerceAtLeast(0)))
        layout(width, height) {
            list.placeRelative(0, 0)
            button.placeRelative(width - button.width, height - button.height)
        }
    }
}
