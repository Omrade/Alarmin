package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
    return if (id == 0) fallback else stringResource(id)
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
    root: Boolean = false,
    density: InterfaceDensity = InterfaceDensity.STANDARD,
    actions: @Composable () -> Unit = {},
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
            if (root) {
                TopAppBar(title = { Text(title) }, actions = { actions() })
            } else TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ex_symbol_back), settingsCopy("Navigate up", "На уровень выше"))
                    }
                },
            )
        },
    ) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(scrollState)
                .padding(horizontal = 16.dp - trim, vertical = 12.dp - trim),
            verticalArrangement = Arrangement.spacedBy(if (settings) 10.dp - trim else 16.dp),
            content = content,
        )
    }
}

@Composable
internal fun SettingsModeMenu(advanced: Boolean, change: (Boolean) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.ex_symbol_more), settingsCopy("More options", "Дополнительно"))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(if (advanced) R.string.settings_simple_mode else R.string.settings_advanced_mode)) },
                onClick = {
                    expanded = false
                    change(!advanced)
                },
            )
        }
    }
}

@Composable
internal fun SettingsCategory(section: SettingsSection, open: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        ListItem(
            modifier = Modifier.clickable(role = Role.Button, onClick = open),
            headlineContent = {
                Text(stringResource(section.title), style = MaterialTheme.typography.titleMedium)
            },
            supportingContent = {
                Text(stringResource(if (section == SettingsSection.Appearance) R.string.settings_appearance_detail else section.detail))
            },
            leadingContent = {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Icon(painterResource(section.icon), null, Modifier.padding(10.dp).size(22.dp))
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title,
            Modifier.padding(start = 16.dp).semantics { heading() },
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
