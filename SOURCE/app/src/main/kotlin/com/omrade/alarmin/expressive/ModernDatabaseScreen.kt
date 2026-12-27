package com.omrade.alarmin.expressive

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.database.DatabaseSnapshots
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.RouterActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WORKING_DB = "alarmin.db"
private data class DbLocation(
    val name: String,
    val version: Int,
    val customFolder: String,
    val activeCopy: DatabaseSnapshots.WorkingCopy?,
    val copies: List<DatabaseSnapshots.WorkingCopy>,
)

@Composable
fun DatabaseScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = context.findSettingsActivity()
    val scope = rememberCoroutineScope()
    var location by remember { mutableStateOf<DbLocation?>(null) }
    var stagedFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var newFolderUri by rememberSaveable { mutableStateOf<String?>(null) }
    var newFolderLabel by rememberSaveable { mutableStateOf("") }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var feedback by rememberSaveable { mutableStateOf<String?>(null) }
    var failure by rememberSaveable { mutableStateOf(false) }
    val readError = settingsCopy("The working database could not be read.", "Не удалось прочитать рабочую базу.")
    val operationError = settingsCopy(
        "The database operation failed. Check the selected file or storage access.",
        "Не удалось завершить операцию. Проверьте выбранный файл или доступ к хранилищу.",
    )
    val folderWriteError = settingsCopy(
        "The folder could not be written. Your working database is still stored on this device.",
        "Не удалось записать копию в папку. Рабочая база сохранена на устройстве.",
    )

    suspend fun refreshLocation() {
        val screen = activity ?: return
        location = withContext(Dispatchers.IO) {
            val name = DatabaseSnapshots.activeName(screen)
            val config = screen.getSharedPreferences("database", Context.MODE_PRIVATE)
            val copies = DatabaseSnapshots.workingCopies(screen).toList()
            val active = copies.firstOrNull { name == "${it.folder}/$WORKING_DB" }
            DbLocation(name, DatabaseSnapshots.activeVersion(screen, name),
                config.getString("custom_folder", "").orEmpty(), active, copies)
        }
    }

    fun operation(success: String?, errorMessage: String = operationError, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        feedback = null
        scope.launch {
            try {
                action()
                if (success != null) feedback = success
                failure = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("AlarminDatabase", "Database operation failed: ${error.javaClass.simpleName}")
                feedback = errorMessage
                failure = true
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(activity) {
        try {
            refreshLocation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            feedback = readError
            failure = true
        }
    }

    val exportSuccess = settingsCopy("Backup saved and verified.", "Резервная копия сохранена и проверена.")
    val importSuccess = settingsCopy(
        "Copy verified. Choose Apply to make it the working database.",
        "Копия проверена. Нажмите «Применить», чтобы сделать её рабочей базой.",
    )
    val app = context.applicationContext
    val folderWriteSuccess = settingsCopy(
        "Verified copy saved in the selected folder.",
        "Проверенная копия сохранена в выбранной папке.",
    )
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.sqlite3")) { target ->
        val source = location?.name
        if (target != null && source != null) operation(exportSuccess) {
            withContext(Dispatchers.IO) { DatabaseSnapshots.exportToDocument(context.applicationContext, source, target) }
        }
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { document ->
        if (document != null) operation(importSuccess) {
            stagedFolder = withContext(Dispatchers.IO) { DatabaseSnapshots.prepareDocument(app, document) }
            refreshLocation()
        }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            operation(null) {
                val choice = withContext(Dispatchers.IO) { DatabaseSnapshots.inspectFolder(app, tree) }
                if (!choice.exists && !choice.writable) {
                    throw java.io.IOException("No database in a read-only folder")
                }
                if (choice.exists) {
                    stagedFolder = withContext(Dispatchers.IO) {
                        DatabaseSnapshots.prepareFolder(app, tree, false, null)
                    }
                    refreshLocation()
                    feedback = importSuccess
                } else {
                    newFolderLabel = choice.label
                    newFolderUri = tree.toString()
                }
            }
        }
    }
    fun createFolderDatabase(source: String?) {
        val tree = newFolderUri?.let(Uri::parse) ?: return
        newFolderUri = null
        operation(importSuccess, folderWriteError) {
            stagedFolder = withContext(Dispatchers.IO) {
                DatabaseSnapshots.prepareFolder(app, tree, true, source)
            }
            refreshLocation()
        }
    }
    val close = {
        if (!busy) {
            if (stagedFolder != null) pending = "discard" else onBack()
        }
    }
    SettingsPage(stableLabel("database", settingsCopy("Database", "База данных")), close, modifier, animateBack = !busy) {
        SettingsGroup(settingsCopy("Working database", "Рабочая база")) {
            val selected = location
            ListItem(
                headlineContent = {
                    Text(when {
                        selected == null -> settingsCopy("Current storage", "Текущее хранилище")
                        !DatabaseSnapshots.canExport(selected.name) -> settingsCopy("Recovery storage", "Режим восстановления")
                        selected.name == WORKING_DB -> settingsCopy("Default storage", "Папка по умолчанию")
                        selected.activeCopy != null -> selected.activeCopy.label
                        else -> selected.name
                    })
                },
                supportingContent = {
                    if (selected != null) {
                        val schema = settingsCopy("Schema ${selected.version}", "Схема ${selected.version}")
                        if (selected.activeCopy?.external == true) {
                            Text("$schema · " + settingsCopy("Working copy on this device", "Рабочая копия на устройстве"))
                        } else {
                            Text(schema)
                        }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            if (selected != null && selected.name != WORKING_DB) {
                TextButton(onClick = { pending = "default" }, enabled = !busy) {
                    Text(settingsCopy("Return to the default database", "Вернуться к базе по умолчанию"))
                }
            } else if (selected != null && selected.customFolder.isNotBlank() &&
                selected.copies.none { it.folder == selected.customFolder }
            ) {
                TextButton(onClick = { pending = "previous" }, enabled = !busy) {
                    Text(settingsCopy("Switch to the previous copy", "Переключиться на предыдущую копию"))
                }
            }
            val activeCopy = selected?.activeCopy
            if (selected != null && activeCopy?.external == true) {
                TextButton(onClick = {
                    operation(folderWriteSuccess, folderWriteError) {
                        withContext(Dispatchers.IO) {
                            DatabaseSnapshots.saveWorkingCopyToFolder(app, selected.name, activeCopy.folder)
                        }
                    }
                }, enabled = !busy) {
                    Text(settingsCopy("Save verified copy to folder", "Сохранить проверенную копию в папку"))
                }
            }
            selected?.copies?.filter { it.folder != activeCopy?.folder }?.forEach { copy ->
                TextButton(onClick = {
                    stagedFolder = copy.folder
                    pending = "apply"
                }, enabled = !busy) {
                    Text(settingsCopy("Switch to ${copy.label}", "Переключиться на ${copy.label}"))
                }
            }
        }
        SettingsGroup(settingsCopy("Backup and restore", "Резервное копирование")) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        runCatching { exportPicker.launch("alarmin-backup.db") }
                            .onFailure { feedback = operationError; failure = true }
                    },
                    enabled = !busy && location?.let { DatabaseSnapshots.canExport(it.name) } == true,
                ) { Text(settingsCopy("Save verified backup", "Сохранить резервную копию")) }
                OutlinedButton(
                    onClick = {
                        runCatching { importPicker.launch(arrayOf("*/*")) }
                            .onFailure { feedback = operationError; failure = true }
                    },
                    enabled = !busy,
                ) { Text(settingsCopy("Choose backup file", "Выбрать файл копии")) }
                OutlinedButton(
                    onClick = {
                        runCatching { folderPicker.launch(null) }
                            .onFailure { feedback = operationError; failure = true }
                    },
                    enabled = !busy,
                ) { Text(settingsCopy("Choose working folder", "Выбрать рабочую папку")) }
                if (stagedFolder != null) {
                    Button(onClick = { pending = "apply" }, enabled = !busy) {
                        Text(settingsCopy("Apply prepared copy", "Применить подготовленную копию"))
                    }
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        feedback?.let {
            Text(it, color = if (failure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
    }
    pending?.let { destination ->
        val applied = settingsCopy("Working database changed.", "Рабочая база изменена.")
        PredictiveAlertDialog(
            onDismissRequest = { pending = null },
            title = {
                Text(if (destination == "discard") settingsCopy("Leave without activating?", "Выйти без активации?")
                else settingsCopy("Switch working database?", "Переключить рабочую базу?"))
            },
            text = { Text(
                if (destination == "discard") settingsCopy(
                    "The current database remains active.", "Текущая база останется рабочей.",
                ) else settingsCopy(
                    "Alarmin will reload settings, records and schedules from the chosen database.",
                    "Alarmin загрузит настройки, записи и расписания из выбранной базы.",
                ),
            ) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    if (destination == "discard") {
                        stagedFolder = null
                        onBack()
                    } else if (activity != null) operation(applied) {
                        val folder = when (destination) {
                            "apply" -> checkNotNull(stagedFolder)
                            else -> location?.customFolder.orEmpty()
                        }
                        val custom = destination != "default"
                        withContext(Dispatchers.IO) {
                            DatabaseSnapshots.validateWorkingDatabase(context.applicationContext, custom, folder)
                        }
                        DatabaseSnapshots.selectWorkingDatabase(activity, custom, folder)
                        stagedFolder = null
                        if (!UiSettings.expressive(activity)) {
                            activity.startActivity(RouterActivity.intent(activity, 0))
                            activity.finish()
                        } else refreshLocation()
                    }
                }) { Text(stableLabel("done", settingsCopy("Apply", "Применить"))) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(settingsCopy("Cancel", "Отмена")) } },
        )
    }
    if (newFolderUri != null) {
        PredictiveAlertDialog(
            onDismissRequest = { newFolderUri = null },
            title = { Text(newFolderLabel) },
            text = { Text(settingsCopy(
                "Create a new database or save a copy of the current one. Alarmin uses a private working copy on this device.",
                "Создайте новую базу или сохраните копию текущей. Alarmin будет работать с приватной копией на устройстве.",
            )) },
            confirmButton = {
                TextButton(onClick = { createFolderDatabase(null) }) {
                    Text(settingsCopy("Create empty database", "Создать пустую базу"))
                }
            },
            dismissButton = {
                Column {
                    val source = location?.name
                    if (source != null && DatabaseSnapshots.canExport(source)) {
                        TextButton(onClick = { createFolderDatabase(source) }) {
                            Text(settingsCopy("Copy current database", "Скопировать текущую базу"))
                        }
                    }
                    TextButton(onClick = { newFolderUri = null }) { Text(settingsCopy("Cancel", "Отмена")) }
                }
            },
        )
    }
}
