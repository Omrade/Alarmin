package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    SettingsPage(stringResource(R.string.about), onBack, modifier, root = true) {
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
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                val forkUrl = stringResource(R.string.about_fork_url)
                val originalUrl = stringResource(R.string.about_original_url)
                val profileUrl = stringResource(R.string.about_profile_url)
                val github = stringResource(R.string.about_github)
                val forum = stringResource(R.string.about_profile_role)
                Text(stringResource(R.string.about_fork_role), fontWeight = FontWeight.Bold)
                FlowRow {
                    Row(Modifier.sizeIn(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.about_fork_name), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.about_arrow), Modifier.padding(horizontal = 8.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AboutLink(github) { openLink(forkUrl) }
                        Text(stringResource(R.string.about_separator), Modifier.padding(horizontal = 8.dp))
                        AboutLink(forum) { openLink(profileUrl) }
                    }
                }
                Text(stringResource(R.string.about_original_role), Modifier.padding(top = 8.dp),
                    fontWeight = FontWeight.Bold)
                AboutLink(stringResource(R.string.about_original_name), github) { openLink(originalUrl) }
                Text(stringResource(R.string.about_license), Modifier.padding(top = 4.dp))
            }
        }
        if (failed) Text(
            stringResource(R.string.about_no_handler),
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun AboutLink(name: String, site: String = name, onClick: () -> Unit) {
    Box(
        modifier = Modifier.clickable(onClickLabel = site, onClick = onClick).sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(name, style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
    }
}
