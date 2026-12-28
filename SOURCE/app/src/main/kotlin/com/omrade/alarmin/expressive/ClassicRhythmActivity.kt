package com.omrade.alarmin.expressive

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.R
import com.omrade.alarmin.settings.SettingsValues

/** Reuse the full editor, including preview ownership. Only the calling form persists an alarm. */
class ClassicRhythmActivity : ComponentActivity() {
    companion object {
        @JvmStatic
        fun intent(context: Context, pattern: String?, strength: Int, ramp: Int): Intent =
            Intent(context, ClassicRhythmActivity::class.java)
                .putExtra("pattern", pattern.orEmpty())
                .putExtra("strength", strength)
                .putExtra("ramp", ramp)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClassicToolTheme(this) {
                Surface(Modifier.fillMaxSize()) { EditRhythm() }
            }
        }
    }

    @Composable
    private fun EditRhythm() {
        var pattern by rememberSaveable { mutableStateOf(intent.getStringExtra("pattern").orEmpty()) }
        var strength by rememberSaveable { mutableIntStateOf(intent.getIntExtra("strength", 0)) }
        var ramp by rememberSaveable { mutableIntStateOf(intent.getIntExtra("ramp", 0)) }
        var recording by rememberSaveable { mutableStateOf(false) }
        val current = Rhythm(pattern, strength, ramp)
        val update: (Rhythm) -> Unit = {
            pattern = it.pattern
            strength = it.strength
            ramp = it.ramp
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { finish() }) { Text(tr("Cancel", "Отмена")) }
                TextButton(enabled = current.problem() == null, onClick = {
                    setResult(Activity.RESULT_OK, Intent().putExtra("pattern", pattern)
                        .putExtra("strength", strength).putExtra("ramp", ramp))
                    finish()
                }) { Text(tr("Save", "Сохранить")) }
            }
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VibrationPanel(current, enabled = true, change = update, composeRhythm = { recording = true })
            }
        }
        if (recording) RhythmEditor(current, cancel = { recording = false }) {
            update(it)
            recording = false
        }
    }
}

/** Same Classic palette for the rhythm editor and the three optional clocks. */
@Composable
internal fun ClassicToolTheme(context: Context, content: @Composable () -> Unit) {
    val palette = androidx.compose.runtime.remember(context) {
        val classic = ContextThemeWrapper(context, R.style.AppTheme)
        SettingsValues.updateTheme(classic)
        fun themeColor(@AttrRes attribute: Int, @ColorInt fallback: Int): Color {
            val color = classic.obtainStyledAttributes(intArrayOf(attribute))
            return try {
                Color(color.getColor(0, fallback))
            } finally {
                color.recycle()
            }
        }
        val background = themeColor(android.R.attr.colorBackground, android.graphics.Color.BLACK)
        val accent = themeColor(android.R.attr.colorAccent, android.graphics.Color.CYAN)
        val base = if (background.luminance() < 0.5f) darkColorScheme() else lightColorScheme()
        val foreground = if (accent.luminance() > 0.4f) Color.Black else Color.White
        base.copy(background = background, surface = background,
            primary = accent, onPrimary = foreground,
            secondaryContainer = base.surfaceVariant, onSecondaryContainer = base.onSurface)
    }
    val corner = RoundedCornerShape(3.dp)
    MaterialTheme(colorScheme = palette, shapes = Shapes(corner, corner, corner, corner, corner), content = content)
}
