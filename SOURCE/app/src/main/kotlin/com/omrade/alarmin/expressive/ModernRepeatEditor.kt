package com.omrade.alarmin.expressive

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.RepeatData
import java.text.DateFormatSymbols

data class RepeatOptions(
    val repeatId: Int,
    val weeklyExcludeMask: Int,
    val monthlyIncludeMask: Int,
    val workDays: Int,
    val restDays: Int,
) {
    constructor(source: RepeatData) : this(
        source.repeatId, source.everyweekExcludeMask, source.everymonthIncludeMask,
        source.scheduleWorkdays, source.scheduleHolidays,
    )

    fun applyTo(target: RepeatData) {
        target.repeatId = repeatId
        target.everyweekExcludeMask = weeklyExcludeMask
        target.everymonthIncludeMask = monthlyIncludeMask
        target.scheduleWorkdays = workDays
        target.scheduleHolidays = restDays
    }

    companion object {
        const val ONCE = 0
        const val DISPOSABLE = 25
        const val DAILY = 50
        const val WEEKLY = 100
        const val MONTHLY = 150
        const val SHIFTS = 200
    }
}

@Composable
internal fun featureLabel(en: String, ru: String): String =
    if (LocalConfiguration.current.locales[0].language == "ru") ru else en

@Composable
fun repeatLabel(id: Int): String = when (id) {
    RepeatOptions.DISPOSABLE -> featureLabel("Once, then delete", "Один раз с удалением")
    RepeatOptions.DAILY -> featureLabel("Every day", "Ежедневно")
    RepeatOptions.WEEKLY -> featureLabel("Days of the week", "По дням недели")
    RepeatOptions.MONTHLY -> featureLabel("Days of the month", "По дням месяца")
    RepeatOptions.SHIFTS -> featureLabel("Shift schedule", "Посменный график")
    else -> featureLabel("Once", "Один раз")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModernRepeatEditor(value: RepeatOptions, onChange: (RepeatOptions) -> Unit, modifier: Modifier = Modifier,
                       enabled: Boolean = true) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(featureLabel("Repeat", "Повтор"), style = MaterialTheme.typography.titleMedium)
            Box {
                var open by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { open = true }, enabled = enabled) { Text(repeatLabel(value.repeatId)) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    listOf(RepeatOptions.ONCE, RepeatOptions.DISPOSABLE, RepeatOptions.DAILY,
                        RepeatOptions.WEEKLY, RepeatOptions.MONTHLY, RepeatOptions.SHIFTS).forEach { id ->
                        DropdownMenuItem(text = { Text(repeatLabel(id)) }, onClick = {
                            onChange(value.copy(repeatId = id))
                            open = false
                        })
                    }
                }
            }
            when (value.repeatId) {
                RepeatOptions.WEEKLY -> {
                    val locale = LocalConfiguration.current.locales[0]
                    val names = remember(locale) { DateFormatSymbols(locale).shortWeekdays }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // The persistent mask is Sunday-based and marks excluded days.
                        listOf(1, 2, 3, 4, 5, 6, 0).forEach { day ->
                            val mask = 1 shl day
                            FilterChip(value.weeklyExcludeMask and mask == 0,
                                { onChange(value.copy(weeklyExcludeMask = value.weeklyExcludeMask xor mask)) },
                                { Text(names[day + 1]) }, enabled = enabled)
                        }
                    }
                }
                RepeatOptions.MONTHLY -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..28).forEach { date ->
                        val mask = 1 shl (date - 1)
                        FilterChip(value.monthlyIncludeMask and mask != 0,
                            { onChange(value.copy(monthlyIncludeMask = value.monthlyIncludeMask xor mask)) },
                            { Text(date.toString()) }, enabled = enabled)
                    }
                }
                RepeatOptions.SHIFTS -> FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RepeatDaysChoice(featureLabel("Work days", "Рабочие дни"), value.workDays, enabled) {
                        onChange(value.copy(workDays = it))
                    }
                    RepeatDaysChoice(featureLabel("Days off", "Выходные"), value.restDays, enabled) {
                        onChange(value.copy(restDays = it))
                    }
                }
            }
        }
    }
}

@Composable
private fun RepeatDaysChoice(title: String, days: Int, enabled: Boolean, choose: (Int) -> Unit) {
    Box {
        var open by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { open = true }, enabled = enabled) { Text("$title · $days") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (1..14).forEach { count ->
                DropdownMenuItem(text = { Text(count.toString()) }, onClick = {
                    choose(count)
                    open = false
                })
            }
        }
    }
}
