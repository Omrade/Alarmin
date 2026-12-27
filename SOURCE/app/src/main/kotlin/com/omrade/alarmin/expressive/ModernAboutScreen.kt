package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun AboutScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val version = remember(context) {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    val forum = stringResource(R.string.forum_4pda_url).replace("http://4pda.ru/", "https://4pda.to/")
    var confirmForum by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    SettingsPage(stringResource(R.string.about), onBack, modifier) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Column(Modifier.padding(24.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold)
                Text("$version · Material 3 Expressive", Modifier.padding(top = 8.dp))
                Text("GPL-3.0-or-later", Modifier.padding(top = 4.dp))
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.padding(vertical = 4.dp)) {
                Credit(settingsCopy("Original Alarmius code", "Исходный код Alarmius"),
                    stringResource(R.string.developer_name) + " (Sikambr)")
                Credit(settingsCopy("Alarmin", "Alarmin"),
                    settingsCopy("Shared alarm engine, Classic and Material 3 Expressive interfaces",
                        "Общее ядро будильника, интерфейсы Classic и Material 3 Expressive"))
                Text(
                    "Modified by Omåde",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        TextButton(onClick = { confirmForum = true }) {
            Text(stringResource(R.string.forum_4pda_label))
        }
        if (failed) Text(
            settingsCopy("No suitable application is available.", "Подходящее приложение не найдено."),
            color = MaterialTheme.colorScheme.error,
        )
    }
    if (confirmForum) {
        PredictiveAlertDialog(
            onDismissRequest = { confirmForum = false },
            title = { Text(settingsCopy("Open external application?", "Открыть внешнее приложение?")) },
            text = { Text(forum) },
            confirmButton = {
                TextButton(onClick = {
                    confirmForum = false
                    failed = try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(forum)))
                        false
                    } catch (_: ActivityNotFoundException) {
                        true
                    } catch (_: SecurityException) {
                        true
                    }
                }) { Text(stableLabel("open", settingsCopy("Open", "Открыть"))) }
            },
            dismissButton = { TextButton(onClick = { confirmForum = false }) { Text(settingsCopy("Cancel", "Отмена")) } },
        )
    }
}

@Composable
private fun Credit(role: String, name: String) {
    ListItem(
        headlineContent = { Text(role, fontWeight = FontWeight.Bold) },
        supportingContent = { Text(name, style = MaterialTheme.typography.bodyLarge) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
