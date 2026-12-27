package com.omrade.alarmin.alarms;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.AtomicFile;
import android.util.Log;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import com.omrade.alarmin.PlatformAlarm;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Adapts the existing sound selectors and saved URI strings to Android's document picker. */
public final class AlarmSoundDocuments {
    public static final int PICK_AUDIO_FILE = 0x321;
    public static final int PICK_AUDIO_TREE = 0x322;
    public static final int PICK_SYSTEM_SOUND = 0x323;
    private static final String TAG = "AlarmSoundDocuments";
    private static final int MAX_FOLDERS = 128;
    private static final int MAX_DOCUMENTS = 2_048;
    private static final long QUERY_TIMEOUT_MILLIS = 500;
    private static final ExecutorService QUERY_WORKER = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new SynchronousQueue<>(), task -> {
                Thread thread = new Thread(task, "Alarmin document query");
                thread.setDaemon(true);
                return thread;
            });
    private static final String[] DOCUMENT_COLUMNS = {
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_MIME_TYPE
    };

    private AlarmSoundDocuments() {}

    public static MediaPlayer createAlarmPlayer(Context context, Uri uri) {
        try {
            MediaPlayer player = PlatformAlarm.createPlayer(context, uri);
            if (player != null) {
                return player;
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not open alarm audio: " + error.getClass().getSimpleName());
        }

        // The caller retries custom sounds with the system alarm sound. Only after that
        // attempt fails do we use the private tone, without updating the chosen sound.
        if (!Settings.System.DEFAULT_ALARM_ALERT_URI.equals(uri)) {
            return null;
        }

        MediaPlayer player = null;
        boolean prepared = false;
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(PlatformAlarm.audioAttributes());
            try (FileInputStream input = new FileInputStream(privateFallbackTone(context))) {
                player.setDataSource(input.getFD());
            }
            player.prepare();
            Log.i(TAG, "Using the private fallback alarm tone");
            prepared = true;
            return player;
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "Private fallback alarm tone could not be played", error);
            return null;
        } finally {
            if (!prepared && player != null) {
                player.release();
            }
        }
    }

    private static synchronized File privateFallbackTone(Context context) throws IOException {
        File directory = context.createDeviceProtectedStorageContext().getCacheDir();
        File file = new File(directory, "alarmin-fallback-v1.wav");
        if (file.length() == AlarmFallbackWave.LENGTH) {
            return file;
        }
        AtomicFile atomic = new AtomicFile(file);
        FileOutputStream output = atomic.startWrite();
        try {
            output.write(AlarmFallbackWave.create());
            atomic.finishWrite(output);
        } catch (IOException | RuntimeException error) {
            atomic.failWrite(output);
            throw error;
        }
        if (file.length() != AlarmFallbackWave.LENGTH) {
            throw new IOException("Private alarm tone was not fully written");
        }
        return file;
    }

    public static void pickFile(Activity activity, Uri savedUri, int title,
            int systemSoundLabel, int audioFileLabel, int errorMessage) {
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setItems(new CharSequence[] {activity.getText(systemSoundLabel), activity.getText(audioFileLabel)},
                        (dialog, selected) -> {
                            if (selected == 0) {
                                startPicker(activity, ringtonePicker(activity, savedUri), PICK_SYSTEM_SOUND, errorMessage);
                            } else {
                                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                        .addCategory(Intent.CATEGORY_OPENABLE)
                                        .setType("audio/*")
                                        .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                                startPicker(activity, intent, PICK_AUDIO_FILE, errorMessage);
                            }
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static Intent ringtonePicker(Activity activity, Uri existing) {
        Uri defaultUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        Uri initial = existing == null || DocumentsContract.isDocumentUri(activity, existing)
                ? defaultUri : existing;
        return new Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, initial)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, defaultUri)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM);
    }

    public static void pickFolder(Activity activity, int errorMessage) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startPicker(activity, intent, PICK_AUDIO_TREE, errorMessage);
    }

    private static void startPicker(Activity activity, Intent intent, int request, int errorMessage) {
        try {
            activity.startActivityForResult(intent, request);
        } catch (ActivityNotFoundException | SecurityException error) {
            Log.w(TAG, "Sound picker is unavailable", error);
            Toast.makeText(activity, errorMessage, Toast.LENGTH_SHORT).show();
        }
    }

    public static Uri persistReadGrant(Context context, Intent data, int errorMessage) {
        if (data == null || data.getData() == null) {
            return null;
        }
        Uri uri = data.getData();
        try {
            context.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            return uri;
        } catch (SecurityException | IllegalArgumentException error) {
            Log.w(TAG, "Sound or folder could not be retained", error);
            Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show();
            return null;
        }
    }

    /** A tree reference in the existing sound_folder column, or null for a legacy file path. */
    public static Uri treeUri(String value) {
        if (value == null || !value.startsWith("content://")) {
            return null;
        }
        Uri uri = Uri.parse(value);
        return DocumentsContract.isTreeUri(uri) ? uri : null;
    }

    public static String displayName(Context context, Uri uri) {
        Uri document = DocumentsContract.isTreeUri(uri) && !DocumentsContract.isDocumentUri(context, uri)
                ? DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
                : uri;
        try (Cursor cursor = context.getContentResolver().query(
                document, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getString(0);
            }
        } catch (RuntimeException error) {
            Log.d(TAG, "The provider did not return a sound name", error);
        }
        return uri.getLastPathSegment();
    }

    /** Keeps late or unavailable removable storage from blocking alarm playback. */
    public static Uri chooseFolderSound(Context context, String folder) {
        if (folder == null || folder.isEmpty()) {
            return null;
        }
        Uri tree = treeUri(folder);
        return queryWithDeadline(tree == null
                ? () -> sampleLegacyAudio(Paths.get(folder))
                : () -> sampleAudio(context.getContentResolver(), tree));
    }

    private static Uri queryWithDeadline(Callable<Uri> query) {
        Future<Uri> result;
        try {
            result = QUERY_WORKER.submit(query);
        } catch (RejectedExecutionException error) {
            return null;
        }
        try {
            return result.get(QUERY_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (TimeoutException | ExecutionException error) {
            Log.w(TAG, "Selected sound folder could not be read in time", error);
        }
        result.cancel(true);
        return null;
    }

    private static Uri sampleLegacyAudio(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return null;
        }
        ArrayDeque<Path> pending = new ArrayDeque<>();
        pending.add(root);
        int folderCount = 1;
        int visited = 0;
        int audioCount = 0;
        Path selection = null;
        while (!pending.isEmpty() && visited < MAX_DOCUMENTS && !Thread.currentThread().isInterrupted()) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(pending.removeFirst())) {
                for (Path child : files) {
                    if (visited++ >= MAX_DOCUMENTS || Thread.currentThread().isInterrupted()) {
                        break;
                    }
                    if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                        if (folderCount < MAX_FOLDERS) {
                            pending.addLast(child);
                            folderCount++;
                        }
                    } else if (isAudioFile(child) && Files.isReadable(child)
                            && ThreadLocalRandom.current().nextInt(++audioCount) == 0) {
                        selection = child;
                    }
                }
            }
        }
        return selection == null ? null : Uri.fromFile(selection.toFile());
    }

    private static boolean isAudioFile(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot < 0 || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT));
        return mime != null && mime.startsWith("audio/");
    }

    private static Uri sampleAudio(ContentResolver resolver, Uri tree) {
        ArrayDeque<String> folders = new ArrayDeque<>();
        HashSet<String> seen = new HashSet<>();
        String rootId = DocumentsContract.getTreeDocumentId(tree);
        folders.add(rootId);
        seen.add(rootId);
        int visited = 0;
        int audioCount = 0;
        Uri selection = null;
        while (!folders.isEmpty() && visited < MAX_DOCUMENTS && !Thread.currentThread().isInterrupted()) {
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folders.removeFirst());
            try (Cursor cursor = resolver.query(children, DOCUMENT_COLUMNS, null, null, null)) {
                while (cursor != null && visited < MAX_DOCUMENTS
                        && !Thread.currentThread().isInterrupted() && cursor.moveToNext()) {
                    visited++;
                    String id = cursor.getString(0);
                    String mime = cursor.getString(1);
                    if (id == null || mime == null) {
                        continue;
                    }
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        if (seen.size() < MAX_FOLDERS && seen.add(id)) {
                            folders.addLast(id);
                        }
                    } else if (mime.startsWith("audio/") && ThreadLocalRandom.current().nextInt(++audioCount) == 0) {
                        selection = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    }
                }
            }
        }
        return selection;
    }
}
