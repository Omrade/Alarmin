package com.omrade.alarmin.expressive

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// CUSTOM exists only in the picker. Stored values are minutes, including the two
// distinct "after" modes (-1 immediately, 0 when the ringing queue is empty).
private const val CUSTOM = -2
private val leadOptions = intArrayOf(0, CUSTOM, 5, 10, 15, 30, 60, 120, 180, 360, 720, 1440)
private val afterOptions = intArrayOf(-1, 0, CUSTOM, 5, 10, 15, 30, 60, 120, 180)

@Composable
internal fun noticeIntervalLabel(lead: Boolean, minutes: Int, inList: Boolean = false): String {
    if (lead && minutes == 0) return settingsCopy("Always", "Всегда")
    if (minutes == -1) return if (inList) settingsCopy("Immediately", "Сразу")
        else settingsCopy("Immediately, even while an alarm rings", "Сразу, даже во время звонка")
    if (minutes == 0) return settingsCopy("When the current alarm stops", "После завершения текущего сигнала")
    val h = minutes / 60
    val m = minutes % 60
    val duration = when {
        h == 0 && (m in 5..20 || m == 30) -> settingsCopy("$m minutes", "$m минут")
        h == 0 -> settingsCopy("$m min", "$m мин")
        m > 0 -> settingsCopy("$h h $m min", "$h ч $m мин")
        h == 1 -> settingsCopy("1 hour", "1 час")
        h in 2..4 || h == 24 -> settingsCopy("$h hours", "$h часа")
        h in 5..20 -> settingsCopy("$h hours", "$h часов")
        else -> settingsCopy("$h h", "$h ч")
    }
    return when {
        lead -> settingsCopy("$duration before", "За $duration")
        inList -> settingsCopy("After $duration", "Через $duration")
        else -> settingsCopy("$duration after the alarm stops", "Через $duration после завершения сигнала")
    }
}

@Composable
internal fun NoticeIntervalDialog(
    lead: Boolean,
    selected: Int,
    density: InterfaceDensity,
    onDismiss: () -> Unit,
    onChange: (Int) -> Unit,
) {
    var custom by rememberSaveable(lead) { mutableStateOf(false) }
    val options = if (lead) leadOptions else afterOptions
    val title = if (lead) settingsCopy("Before alarm", "До сигнала") else settingsCopy("After alarm", "После сигнала")
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
            BoxWithConstraints(Modifier.safeDrawingPadding().padding(8.dp)) {
                val twoColumns = maxWidth >= 500.dp && maxHeight < 540.dp && !custom
                val width = minOf(maxWidth, if (twoColumns) 580.dp else 380.dp)
                val space = density.listInset
                Surface(
                    modifier = Modifier.width(width).then(predictiveBackModifier(onDismiss)),
                    shape = AlertDialogDefaults.shape,
                    color = AlertDialogDefaults.containerColor,
                    tonalElevation = AlertDialogDefaults.TonalElevation,
                ) {
                    // The title scrolls with the fields so the keyboard never traps an edit
                    // in the short landscape layout. Give the picker and editor separate scroll states.
                    val editorScroll = rememberScrollState()
                    val choicesScroll = rememberScrollState()
                    Column(
                        Modifier.verticalScroll(if (custom) editorScroll else choicesScroll)
                            .padding(horizontal = space, vertical = density.listGap),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                            TextButton(onClick = onDismiss) { Text(settingsCopy("Close", "Закрыть")) }
                        }
                        if (custom) {
                            CustomInterval(lead, selected, width - space * 2 < 230.dp * LocalDensity.current.fontScale, onChange)
                        } else {
                            if (!lead) Text(
                                settingsCopy(
                                    "Immediately allows the notification during ringing. All other options wait until every alarm stops.",
                                    "«Сразу» разрешает показ во время звонка. Остальные варианты ждут завершения всех сигналов.",
                                ),
                                Modifier.padding(bottom = density.listGap),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val columns = if (twoColumns) 2 else 1
                            Column(Modifier.selectableGroup()) {
                                for (i in options.indices step columns) {
                                    Row(Modifier.fillMaxWidth()) {
                                        for (col in 0 until columns) {
                                            val item = options.getOrNull(i + col) ?: break
                                            val picked = if (item == CUSTOM) selected !in options else selected == item
                                            Row(
                                                Modifier.weight(1f).selectable(selected = picked, role = Role.RadioButton) {
                                                    if (item == CUSTOM) custom = true else {
                                                        onChange(item)
                                                        onDismiss()
                                                    }
                                                }.heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                RadioButton(selected = picked, onClick = null)
                                                Column {
                                                    Text(if (item == CUSTOM) settingsCopy("Custom interval", "Свой интервал")
                                                        else noticeIntervalLabel(lead, item, inList = true))
                                                    if (item == CUSTOM && picked) Text(
                                                        noticeIntervalLabel(lead, selected, inList = true),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun positiveInterval(hours: String, minutes: String): Int? {
    val h = hours.toIntOrNull() ?: 0
    val m = minutes.toIntOrNull() ?: 0
    if (m > 59) return null
    return (h * 60 + m).takeIf { it in 1..NotificationOptions.MAX_MINUTES }
}

@Composable
private fun CustomInterval(lead: Boolean, selected: Int, stack: Boolean, onChange: (Int) -> Unit) {
    // Keep the text above both arrangements. Saving the minutes must not reset
    // either the cursor or the other field, including during a rotation.
    var hours by rememberSaveable(lead) { mutableStateOf(if (selected >= 60) (selected / 60).toString() else "") }
    var minutes by rememberSaveable(lead) { mutableStateOf(if (selected % 60 > 0) (selected % 60).toString() else "") }
    val invalidMinute = (minutes.toIntOrNull() ?: 0) > 59
    val empty = hours.isEmpty() && minutes.isEmpty()
    val missing = !empty && !invalidMinute && positiveInterval(hours, minutes) == null
    val field: @Composable (Boolean, Modifier) -> Unit = { hour, modifier ->
        OutlinedTextField(
            if (hour) hours else minutes,
            { value ->
                val limit = if (hour) 3 else 2
                if (value.length <= limit && value.all { it in '0'..'9' }) {
                    if (hour) hours = value else minutes = value
                    positiveInterval(hours, minutes)?.let(onChange)
                }
            },
            modifier = modifier,
            label = { Text(if (hour) settingsCopy("Hours", "Часы") else settingsCopy("Minutes", "Минуты")) },
            placeholder = { Text("0") },
            singleLine = true,
            isError = missing || !hour && invalidMinute,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number, imeAction = if (hour) ImeAction.Next else ImeAction.Done,
            ),
        )
    }
    if (stack) {
        field(true, Modifier.fillMaxWidth())
        field(false, Modifier.fillMaxWidth())
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        field(true, Modifier.weight(1f))
        field(false, Modifier.weight(1f))
    }
    Text(
        when {
            invalidMinute -> settingsCopy("Enter 0 to 59 minutes.", "Введите от 0 до 59 минут.")
            missing -> settingsCopy("Enter at least one minute.", "Укажите хотя бы одну минуту.")
            else -> settingsCopy("1 min to 999 h 59 min. Changes apply immediately.",
                "От 1 мин до 999 ч 59 мин. Изменения применяются сразу.")
        },
        Modifier.padding(top = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = if (missing || invalidMinute) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        noticeIntervalLabel(lead, selected),
        Modifier.padding(vertical = 8.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    )
}
