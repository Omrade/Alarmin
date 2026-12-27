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
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings

/** The parent Scaffold already excludes the bars, insets and navigation rail. */
@Composable
internal fun AddList(
    modifier: Modifier,
    label: String,
    add: () -> Unit,
    content: @Composable (bottomPadding: Dp) -> Unit,
) {
    val compact = UiSettings.iconOnly(LocalContext.current)
    SubcomposeLayout(modifier = modifier.fillMaxSize()) { constraints ->
        // Only the scrollable tail needs clearance. Measure the actual action (including
        // its margins) so a wrapped label or a large font also clears the last card.
        val button = subcompose("action") {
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
        }.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val clearance = button.height.toDp()
        val list = subcompose("list") {
            Box(Modifier.fillMaxSize()) { content(clearance) }
        }.single().measure(constraints)
        layout(list.width, list.height) {
            list.placeRelative(0, 0)
            button.placeRelative(list.width - button.width, list.height - button.height)
        }
    }
}
