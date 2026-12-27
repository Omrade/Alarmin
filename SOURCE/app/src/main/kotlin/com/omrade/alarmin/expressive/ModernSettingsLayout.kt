package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

internal tailrec fun Context.findSettingsActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findSettingsActivity()
    else -> null
}

internal fun Context.settingsCopy(en: String, ru: String): String =
    if (resources.configuration.locales[0].language == "ru") ru else en

@Composable
internal fun settingsCopy(en: String, ru: String): String = LocalContext.current.settingsCopy(en, ru)

@Composable
internal fun stableLabel(key: String, fallback: String): String {
    val context = LocalContext.current
    val id = context.resources.getIdentifier(key, "string", context.packageName)
    return if (id == 0) fallback else context.getString(id)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier,
    animateBack: Boolean = true,
    scrollState: ScrollState = rememberScrollState(),
    settings: Boolean = false,
    density: InterfaceDensity = InterfaceDensity.STANDARD,
    content: @Composable ColumnScope.() -> Unit,
) {
    val trim = when (density) {
        InterfaceDensity.STANDARD -> 0.dp
        InterfaceDensity.MODERATE -> 2.dp
        InterfaceDensity.COMPACT -> 4.dp
    }
    Scaffold(
        modifier = modifier.then(predictiveBackModifier(onBack, animateBack)).fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (settings) {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(R.drawable.ex_symbol_back), settingsCopy("Navigate up", "На уровень выше"))
                        }
                    } else {
                        TextButton(onClick = onBack) { Text(settingsCopy("Back", "Назад")) }
                    }
                },
            )
        },
    ) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(scrollState)
                .padding(horizontal = 16.dp - trim, vertical = 12.dp - trim),
            verticalArrangement = Arrangement.spacedBy(if (settings) 6.dp - trim else 16.dp),
            content = content,
        )
    }
}

internal enum class SettingsSection { Appearance, Alarms, Notifications, Stop, Widgets, Events, Log, Permissions }

@Composable
internal fun SettingsCategory(
    section: SettingsSection,
    sections: MutableIntState,
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val bit = 1 shl section.ordinal
    val expanded = (sections.intValue and bit) != 0
    val description = if (expanded) settingsCopy("Expanded", "Развёрнуто") else settingsCopy("Collapsed", "Свёрнуто")
    val tint = MaterialTheme.colorScheme.primary
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(180), label = "Section arrow")
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            ListItem(
                modifier = Modifier.semantics { heading(); stateDescription = description }
                    .clickable(role = Role.Button) { sections.intValue = sections.intValue xor bit },
                headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium, color = tint) },
                trailingContent = {
                    Canvas(Modifier.size(24.dp).rotate(rotation)) {
                        val tip = Offset(center.x, size.height * .61f)
                        val y = size.height * .39f
                        drawLine(tint, Offset(size.width * .28f, y), tip, 2.dp.toPx(), StrokeCap.Round)
                        drawLine(tint, tip, Offset(size.width * .72f, y), 2.dp.toPx(), StrokeCap.Round)
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(190), expandFrom = Alignment.Top),
                exit = shrinkVertically(tween(160), shrinkTowards = Alignment.Top),
            ) {
                Column(Modifier.fillMaxWidth().padding(bottom = 4.dp), content = content)
            }
        }
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title,
            Modifier.padding(start = 16.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Surface(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), content = content)
        }
    }
}
