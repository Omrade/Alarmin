package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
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
                TopAppBar(title = { Text(title) })
            } else TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge) },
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
            verticalArrangement = Arrangement.spacedBy(if (settings) 10.dp - trim else 16.dp),
            content = content,
        )
    }
}

internal enum class SettingsSection(
    val icon: Int, val en: String, val ru: String, val summaryEn: String, val summaryRu: String,
) {
    Appearance(R.drawable.ex_symbol_dark, "Appearance", "Оформление",
        "Interface, theme, add button and language", "Интерфейс, тема, кнопка добавления и язык"),
    Alarms(R.drawable.ex_symbol_alarm, "Alarms", "Будильники",
        "Template, sound, vibration and activation", "Шаблон, звук, вибрация и включение"),
    Stop(R.drawable.ex_symbol_repeat, "Stop and snooze", "Остановка и откладывание",
        "Hold the button or swipe a ringing alarm", "Удержание кнопки и смахивание при звонке"),
    Notifications(R.drawable.ex_symbol_info, "Notifications", "Уведомления",
        "Notice period, skip and countdown", "Время показа, пропуск сигнала и отсчёт"),
    Events(R.drawable.ex_symbol_event, "Tasks and events", "Задачи и события",
        "Sections, reminders, contacts and calendar", "Разделы, напоминания, контакты и календарь"),
    Widgets(R.drawable.ex_symbol_sound, "Widgets and voice", "Виджеты и голос",
        "Widget transparency and speech", "Прозрачность виджета и синтез речи"),
    Data(R.drawable.ex_symbol_backup, "Data and log", "Данные и журнал",
        "Backups, import and diagnostics", "Резервные копии, импорт и диагностика"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsMode(advanced: Boolean, change: (Boolean) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        for (index in 0..1) {
            val value = index == 1
            SegmentedButton(
                selected = advanced == value,
                onClick = { if (advanced != value) change(value) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
                label = { Text(if (value) settingsCopy("Advanced", "Расширенный") else settingsCopy("Simple", "Простой")) },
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
                Text(settingsCopy(section.en, section.ru), style = MaterialTheme.typography.titleMedium)
            },
            supportingContent = { Text(settingsCopy(section.summaryEn, section.summaryRu)) },
            leadingContent = {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Icon(painterResource(section.icon), null, Modifier.padding(10.dp).size(22.dp))
                }
            },
            trailingContent = {
                Icon(painterResource(R.drawable.ex_symbol_back), null, Modifier.size(18.dp).rotate(180f))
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
