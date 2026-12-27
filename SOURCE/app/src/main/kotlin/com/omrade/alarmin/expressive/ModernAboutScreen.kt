package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.style.TextDecoration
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
    fun openLink(url: String) {
        failed = try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            false
        } catch (_: ActivityNotFoundException) {
            true
        } catch (_: SecurityException) {
            true
        }
    }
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
                Credit(stringResource(R.string.about_fork_role), stringResource(R.string.about_fork_name)) {
                    openLink(context.getString(R.string.about_fork_url))
                }
                Credit(stringResource(R.string.about_original_role), stringResource(R.string.about_original_name)) {
                    openLink(context.getString(R.string.about_original_url))
                }
            }
        }
        TextButton(onClick = { confirmForum = true }) {
            Text(stringResource(R.string.forum_4pda_label))
        }
        if (failed) Text(
            stringResource(R.string.about_no_handler),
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
                    openLink(forum)
                }) { Text(stableLabel("open", settingsCopy("Open", "Открыть"))) }
            },
            dismissButton = { TextButton(onClick = { confirmForum = false }) { Text(settingsCopy("Cancel", "Отмена")) } },
        )
    }
}

@Composable
private fun Credit(role: String, name: String, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClickLabel = "GitHub", onClick = onClick),
        headlineContent = { Text(role, fontWeight = FontWeight.Bold) },
        supportingContent = {
            Text(name, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
