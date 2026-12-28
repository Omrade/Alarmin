package com.omrade.alarmin.expressive

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue

/** Edit a numeric duration as one unit. Never feed an integer's formatted text back to the IME mid-edit. */
@Composable
internal fun DurationDigits(
    value: String,
    maximum: Int,
    modifier: Modifier,
    enabled: Boolean = true,
    label: String? = null,
    hint: String? = null,
    placeholder: String? = null,
    clockPart: Boolean = false,
    isError: Boolean = false,
    shape: Shape = MaterialTheme.shapes.extraSmall,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    imeAction: ImeAction = ImeAction.Done,
    onChange: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    var editing by remember { mutableStateOf<TextFieldValue?>(null) }
    val formatted = if (clockPart) value.padStart(2, '0') else value
    val field = editing ?: TextFieldValue(formatted)
    OutlinedTextField(
        value = field,
        onValueChange = { next ->
            val text = next.text
            // A tap can send a cursor move just after focus. Keep the initial selection,
            // then append digits at the end. Still allow an explicit Select All.
            if (text == field.text) {
                if (editing != null && !next.selection.collapsed && next.selection.length == text.length)
                    editing = next
            } else if (text.length <= maximum.toString().length && text.all { it.isDigit() } &&
                (text.isEmpty() || (text.toIntOrNull() ?: Int.MAX_VALUE) <= maximum)) {
                if (editing != null) editing = next.copy(selection = TextRange(text.length))
                onChange(if (clockPart && editing == null) text.padStart(2, '0') else text)
            }
        },
        modifier = modifier.onFocusChanged { state ->
            if (state.isFocused) {
                if (editing == null) editing = TextFieldValue(formatted, TextRange(0, formatted.length))
            } else {
                // A restored one-digit draft can arrive without a focused IME after rotation.
                val raw = editing?.text ?: value
                editing = null
                if (clockPart && raw.length < 2) onChange(raw.padStart(2, '0'))
            }
        },
        enabled = enabled, isError = isError, shape = shape, singleLine = true, textStyle = textStyle,
        label = label?.let { { Text(it) } },
        supportingText = hint?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
    )
}
