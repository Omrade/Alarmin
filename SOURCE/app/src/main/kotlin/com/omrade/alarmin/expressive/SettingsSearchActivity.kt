package com.omrade.alarmin.expressive

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.settings.SettingsSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A short-lived search over the current settings. Only an existing section ID returns to the caller. */
class SettingsSearchActivity : ComponentActivity() {
    companion object {
        private const val SECTION = "section"
        @JvmStatic fun intent(context: Context) = Intent(context, SettingsSearchActivity::class.java)
        @JvmStatic fun selection(data: Intent?): Int =
            SettingsSection.entries.firstOrNull { it.id == data?.getIntExtra(SECTION, 0) }?.id ?: 0
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!UiSettings.advanced(this)) {
            finish()
            return
        }
        enableEdgeToEdge()
        val classic = !UiSettings.expressive(this)
        setContent {
            val screen: @Composable () -> Unit = {
                val light = MaterialTheme.colorScheme.background.luminance() > .5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
                Surface(Modifier.fillMaxSize()) { Search() }
            }
            if (classic) ClassicToolTheme(this, screen)
            else AlarminTheme(onDarkChanged = {}, content = screen)
        }
    }

    @Composable
    private fun Search() {
        var query by rememberSaveable { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        var index by remember { mutableStateOf<SettingsSearch.Index?>(null) }
        var failed by remember { mutableStateOf(false) }
        var attempt by remember { mutableIntStateOf(0) }
        LaunchedEffect(attempt) {
            failed = false
            try {
                index = withContext(Dispatchers.IO) { SettingsSearch.index(this@SettingsSearchActivity) }
            } catch (e: RuntimeException) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                failed = true
            }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val results = remember(query, index) { index?.search(query).orEmpty() }
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()
            .widthIn(max = 720.dp).padding(horizontal = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { finish() }) {
                    Icon(painterResource(R.drawable.ex_symbol_back), tr("Back", "Назад"))
                }
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    modifier = Modifier.weight(1f).padding(end = 8.dp).focusRequester(focus),
                    label = { Text(stringResource(R.string.search_settings_title)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    trailingIcon = if (query.isEmpty()) null else ({
                        IconButton(onClick = { query = ""; focus.requestFocus(); keyboard?.show() }) {
                            Icon(painterResource(R.drawable.ex_symbol_clear), stringResource(R.string.search_settings_clear))
                        }
                    }),
                )
            }
            when {
                failed -> TextButton(onClick = { attempt++ }) {
                    Text(stringResource(R.string.cs_load_failed) + " · " + stringResource(R.string.cs_retry))
                }
                query.isBlank() -> Unit
                index == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                results.isEmpty() -> Text(stringResource(R.string.search_settings_none),
                    Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> key(query) {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        items(results) { hit ->
                            Column(Modifier.fillMaxWidth().clickable {
                                val section = SettingsSection.entries.firstOrNull { it.title == hit.section }
                                if (section != null && UiSettings.advanced(this@SettingsSearchActivity)) {
                                    setResult(Activity.RESULT_OK, Intent().putExtra(SECTION, section.id))
                                    finish()
                                }
                            }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Text(hit.category, style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary)
                                Text(hit.title, style = MaterialTheme.typography.titleMedium)
                                if (!hit.detail.isNullOrBlank()) {
                                    Text(hit.detail, style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        }
    }
}
