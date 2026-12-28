package com.omrade.alarmin.database;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentProviderClient;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;

import com.omrade.alarmin.clock.StopwatchHistory;
import com.omrade.alarmin.alarms.DirectBoot;
import com.omrade.alarmin.alarms.AlarmInfo;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONException;
import org.json.JSONObject;

public final class DatabaseSnapshots {
    private static final String TAG = "AlarminDatabase";
    private static final String DATABASE = DatabaseManager.DATABASE_NAME;
    private static final String OLD_DATABASE = "alarmius.db";
    private static final String RECOVERY_DATABASE = "alarmin-storage-recovery.db";
    private static final String LOCATIONS = "database_locations";
    private static final String SNAPSHOT_TYPE = "application/vnd.sqlite3";
    private static final String GENERATION_PREFIX = "alarmin-copy-";
    private static final int LEGACY_SCHEMA_VERSION = 33;
    private static final int SCHEMA_VERSION = DatabaseManager.DATABASE_VERSION;
    private static final long MAX_BACKUP_BYTES = 128L * 1024 * 1024;
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static boolean recoveryNoticeShown;

    private static final String[] ALARM_COLUMNS = {
        "_id", "state_id", "lock_flag", "name", "time_minutes", "startdate_millis_utc", "next_millis",
        "offset_millis_utc_to_local", "snooze_minutes", "autostop_seconds", "repeat_id",
        "everyweek_exclude_mask", "everymonth_include_mask", "schedule_workdays", "schedule_holidays",
        "voice_flag", "voice_text", "vibrate_flag", "vibrate_delay_seconds", "vibrate_pattern_text",
        "sound_flag", "sound_source_id", "sound_file_uri", "sound_folder", "sound_delay_seconds",
        "fade_in_seconds", "volume_percent", "insert_datetime"
    };
    private static final String[] TASK_COLUMNS = {
        "_id", "state_id", "lock_flag", "name", "notify_flag", "notify_start_millis", "notify_next_millis",
        "notify_sound_flag", "notify_vibrate_flag", "repeat_id", "everyweek_exclude_mask",
        "everymonth_include_mask", "schedule_workdays", "schedule_holidays", "insert_datetime"
    };
    // Separate from the original projection: snapshots 33–35 have no task metadata.
    private static final String[] TASK_METADATA = {
        "parent_id", "due_day", "trashed_at", "trashed_by"
    };
    private static final String[] SETTINGS_COLUMNS = {
        "_id", "theme_id", "show_tabs_menu", "show_tabs_panel", "ignore_screen_rotation",
        "use_device_sound_profiles", "alarm_icon_in_statusbar", "alarm_notify_in_statusbar",
        "alarm_shake_to_stop", "alarm_flip_to_stop", "alarm_long_click_to_stop", "widget_transp_percent",
        "voice_tts_engine", "birthdays_notify_enabled", "birthdays_notify_time_minutes",
        "birthdays_notify_sound_flag", "birthdays_notify_vibrate_flag", "birthdays_notify_before_days",
        "birthdays_notify_before_days_everyday", "log_enabled", "log_folder", "log_filename", "insert_datetime"
    };
    private static final String[] EVENT_COLUMNS = {"_id", "event_key", "title", "month", "day",
        "year", "yearly", "reminder", "calendar_id", "calendar_event_id", "calendar_dirty"};

    private static final String[] HISTORY_COLUMNS = {"_id", "run_id", "title", "saved_at", "snapshot"};

    private DatabaseSnapshots() {}

    public static final class WorkingCopy {
        public final String folder;
        public final String label;
        public final boolean external;
        private final String tree;

        private WorkingCopy(String folder, String label, String tree) {
            this.folder = folder;
            this.label = label;
            this.tree = tree;
            this.external = tree != null;
        }
    }

    public static final class FolderChoice {
        public final String label;
        public final boolean exists;
        public final boolean writable;

        private FolderChoice(String label, boolean exists, boolean writable) {
            this.label = label;
            this.exists = exists;
            this.writable = writable;
        }
    }

    private static final class TreeDocument {
        final Uri uri;
        final String name;
        final String type;
        final int flags;
        final long size;

        TreeDocument(Uri uri, Cursor row) {
            this.uri = uri;
            name = row.getString(1);
            type = row.getString(2);
            flags = row.getInt(3);
            size = row.isNull(4) ? -1 : row.getLong(4);
        }
    }

    private static final class InvalidSnapshotException extends IOException {
        InvalidSnapshotException(Exception cause) {
            super("The document is not a complete Alarmin database snapshot", cause);
        }
    }

    private static final String[] DOCUMENT_FIELDS = {Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE};

    public static WorkingCopy[] workingCopies(Context context) {
        List<WorkingCopy> copies = new ArrayList<>();
        for (Map.Entry<String, ?> item : locations(context).getAll().entrySet()) {
            try {
                if (!(item.getValue() instanceof String) || !new File(item.getKey(), DATABASE).isFile()) continue;
                JSONObject entry = new JSONObject((String) item.getValue());
                copies.add(new WorkingCopy(item.getKey(), entry.getString("label"),
                        entry.has("tree") ? entry.getString("tree") : null));
            } catch (JSONException malformed) {
                Log.w(TAG, "Ignoring an unreadable working-copy registry entry");
            }
        }
        copies.sort((first, second) -> {
            int order = first.label.compareToIgnoreCase(second.label);
            return order != 0 ? order : first.folder.compareTo(second.folder);
        });
        return copies.toArray(new WorkingCopy[0]);
    }

    public static FolderChoice inspectFolder(Context context, Uri tree) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        persistTreeAccess(resolver, tree);
        TreeDocument root = readTreeRoot(resolver, tree);
        boolean writable = (root.flags & Document.FLAG_DIR_SUPPORTS_CREATE) != 0
                && resolver.getPersistedUriPermissions().stream().anyMatch(
                        grant -> tree.equals(grant.getUri()) && grant.isWritePermission());
        List<TreeDocument> files = readChildren(resolver, tree);
        return new FolderChoice(root.name, knownFolder(context, tree) != null || !databaseCandidates(files).isEmpty(), writable);
    }

    /**
     * The live database is always a credential-protected SQLite file. The selected
     * document tree contains independently verified restore points.
     */
    public static String prepareFolder(Context context, Uri tree, boolean create, String sourceName)
            throws IOException {
        if (!BUSY.compareAndSet(false, true)) throw new IOException("Backup in progress");
        try {
            ContentResolver resolver = context.getContentResolver();
            TreeDocument root = readTreeRoot(resolver, tree);
            List<TreeDocument> files = readChildren(resolver, tree);
            List<TreeDocument> candidates = databaseCandidates(files);
            WorkingCopy known = knownFolder(context, tree);
            if (!create && known != null) return known.folder;
            if (create && (known != null || !candidates.isEmpty())) {
                throw new IOException("The folder already contains a database");
            }

            if (!create) {
                IOException incomplete = new IOException("The folder has no complete database snapshot");
                for (TreeDocument candidate : candidates) {
                    boolean managed = !DATABASE.equals(candidate.name) && !OLD_DATABASE.equals(candidate.name);
                    if (hasPendingJournal(files, candidate.name)) {
                        if (!managed) {
                            throw new IOException("Close the source database or export a consistent snapshot first");
                        }
                        continue;
                    }
                    String restored;
                    try {
                        restored = restoreDatabase(context, candidate.uri);
                    } catch (InvalidSnapshotException invalid) {
                        if (!managed) throw invalid;
                        incomplete.addSuppressed(invalid);
                        continue;
                    }
                    return registerRestored(context, restored, root.name, tree);
                }
                throw incomplete;
            }

            Path directory = newWorkingDirectory(context);
            Path snapshot = directory.resolve("export.db");
            boolean registered = false;
            try {
                if (sourceName != null) {
                    snapshotDatabase(context, sourceName, snapshot);
                } else {
                    createEmptyDatabase(context, snapshot);
                }
                if (!databaseCandidates(readChildren(resolver, tree)).isEmpty()) {
                    throw new IOException("A database has appeared in the folder");
                }
                try (SQLiteDatabase source = openReadOnly(snapshot.toFile())) {
                    writeDatabase(context, source, directory.resolve(DATABASE), false);
                }
                importNotificationOptions(context, snapshot);
                publishFolderSnapshot(resolver, root.uri, snapshot);
                String folder = registerPrepared(context, directory.toString(), root.name, tree);
                registered = true;
                return folder;
            } finally {
                SQLiteDatabase.deleteDatabase(snapshot.toFile());
                if (!registered) deletePrivateCopy(directory);
            }
        } finally {
            BUSY.set(false);
        }
    }

    public static String saveWorkingCopyToFolder(Context context, String sourceName, String folder) throws IOException {
        if (!BUSY.compareAndSet(false, true)) throw new IOException("Backup in progress");
        Path directory = null;
        try {
            WorkingCopy copy = null;
            for (WorkingCopy entry : workingCopies(context)) {
                if (entry.folder.equals(folder)) {
                    copy = entry;
                    break;
                }
            }
            if (copy == null || copy.tree == null || !new File(folder, DATABASE).getPath().equals(sourceName)) {
                throw new IOException("An active working copy with an external folder is required");
            }
            ContentResolver resolver = context.getContentResolver();
            TreeDocument root = readTreeRoot(resolver, Uri.parse(copy.tree));
            directory = Files.createTempDirectory(context.getCacheDir().toPath(), "database-export-");
            Path snapshot = directory.resolve(DATABASE);
            snapshotDatabase(context, sourceName, snapshot);
            return publishFolderSnapshot(resolver, root.uri, snapshot);
        } finally {
            try {
                if (directory != null) deletePrivateCopy(directory);
            } finally {
                BUSY.set(false);
            }
        }
    }

    private static SharedPreferences locations(Context context) {
        return context.getSharedPreferences(LOCATIONS, Context.MODE_PRIVATE);
    }

    private static WorkingCopy knownFolder(Context context, Uri tree) {
        for (WorkingCopy copy : workingCopies(context)) {
            if (tree.toString().equals(copy.tree)) return copy;
        }
        return null;
    }

    private static String registerPrepared(Context context, String folder, String label, Uri tree) throws IOException {
        try {
            JSONObject entry = new JSONObject().put("label", label);
            if (tree != null) entry.put("tree", tree.toString());
            if (!locations(context).edit().putString(folder, entry.toString()).commit()) {
                throw new IOException("Cannot record the working copy");
            }
            return folder;
        } catch (JSONException error) {
            throw new IOException("Cannot record the working copy", error);
        }
    }

    private static String restoreRegistered(Context context, Uri document, String label, Uri tree) throws IOException {
        return registerRestored(context, restoreDatabase(context, document), label, tree);
    }

    private static String registerRestored(Context context, String folder, String label, Uri tree) throws IOException {
        try {
            return registerPrepared(context, folder, label, tree);
        } catch (IOException failure) {
            deletePrivateCopy(new File(folder).toPath());
            throw failure;
        }
    }

    private static String displayName(ContentResolver resolver, Uri document) {
        try (Cursor metadata = resolver.query(document, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (metadata != null && metadata.moveToFirst() && !metadata.isNull(0)) return metadata.getString(0);
        } catch (RuntimeException noMetadata) {
            Log.d(TAG, "Import document does not expose a display name");
        }
        return DATABASE;
    }

    private static void persistTreeAccess(ContentResolver resolver, Uri tree) {
        int read = Intent.FLAG_GRANT_READ_URI_PERMISSION;
        try {
            resolver.takePersistableUriPermission(tree, read | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException readOnly) {
            resolver.takePersistableUriPermission(tree, read);
        }
    }

    private static TreeDocument readTreeRoot(ContentResolver resolver, Uri tree) throws IOException {
        if (!DocumentsContract.isTreeUri(tree)) throw new IOException("A SAF document tree is required");
        Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        TreeDocument folder = readDocument(resolver, root);
        if (!Document.MIME_TYPE_DIR.equals(folder.type)) throw new IOException("The selected document is not a folder");
        return folder;
    }

    private static TreeDocument readDocument(ContentResolver resolver, Uri document) throws IOException {
        try (Cursor metadata = resolver.query(document, DOCUMENT_FIELDS, null, null, null)) {
            if (metadata != null && metadata.moveToFirst() && !metadata.isNull(1)) {
                return new TreeDocument(document, metadata);
            }
        }
        throw new IOException("The document metadata is unavailable");
    }

    private static List<TreeDocument> readChildren(ContentResolver resolver, Uri tree) throws IOException {
        String rootId = DocumentsContract.getTreeDocumentId(tree);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId);
        List<TreeDocument> files = new ArrayList<>();
        try (Cursor listing = resolver.query(children, DOCUMENT_FIELDS, null, null, null)) {
            if (listing == null || listing.getExtras().getBoolean(DocumentsContract.EXTRA_LOADING, false)) {
                throw new IOException("The folder listing is unavailable");
            }
            while (listing.moveToNext()) {
                if (!listing.isNull(0) && !listing.isNull(1)) {
                    Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, listing.getString(0));
                    files.add(new TreeDocument(document, listing));
                }
            }
        }
        return files;
    }

    private static List<TreeDocument> databaseCandidates(List<TreeDocument> files) {
        List<TreeDocument> databases = new ArrayList<>();
        for (TreeDocument file : files) {
            if (!Document.MIME_TYPE_DIR.equals(file.type)
                    && (DATABASE.equals(file.name) || OLD_DATABASE.equals(file.name) || file.name.matches("(?:alarmin|alarmius)-copy-[0-9]{13}-[0-9a-f]{32}\\.db"))) {
                databases.add(file);
            }
        }
        databases.sort((first, second) -> {
            int source = Boolean.compare(first.name.equals(DATABASE) || first.name.equals(OLD_DATABASE),
                    second.name.equals(DATABASE) || second.name.equals(OLD_DATABASE));
            if (source != 0) return source;
            // Both prefixes have the same timestamp syntax after "-copy-".
            int left = first.name.indexOf("-copy-");
            int right = second.name.indexOf("-copy-");
            return left < 0 || right < 0 ? first.name.compareTo(second.name)
                    : second.name.substring(right).compareTo(first.name.substring(left));
        });
        return databases;
    }

    private static boolean hasPendingJournal(List<TreeDocument> files, String database) {
        for (TreeDocument file : files) {
            if (file.size != 0 && (file.name.equals(database + "-wal") || file.name.equals(database + "-journal"))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Publish only files created by this call. Inventing a new checkpoint name on
     * each save permits providers without an atomic document replacement contract.
     */
    private static String publishFolderSnapshot(ContentResolver resolver, Uri root, Path snapshot) throws IOException {
        List<TreeDocument> siblings = readChildren(resolver, root);
        Set<String> existing = new HashSet<>();
        for (TreeDocument file : siblings) existing.add(DocumentsContract.getDocumentId(file.uri));
        String random = UUID.randomUUID().toString().replace("-", "");
        String name = GENERATION_PREFIX + System.currentTimeMillis() + "-" + random + ".db";
        Uri pending = createFreshDocument(resolver, root, existing, "alarmin-pending-" + random + ".tmp");
        Uri target = null;
        boolean complete = false;
        try {
            byte[] fingerprint = writeVerifiedDocument(resolver, snapshot, pending);
            if ((readDocument(resolver, pending).flags & Document.FLAG_SUPPORTS_RENAME) != 0) {
                target = DocumentsContract.renameDocument(resolver, pending, name);
                if (target == null) throw new IOException("The provider could not commit the verified database");
                if (existing.contains(DocumentsContract.getDocumentId(target))) {
                    target = null;
                    throw new IOException("The provider returned an existing document during publication");
                }
                pending = null;
                checkDocumentFingerprint(resolver, target, fingerprint);
            } else {
                // A fresh generation is safe to verify independently of all older snapshots.
                existing.add(DocumentsContract.getDocumentId(pending));
                target = createFreshDocument(resolver, root, existing, name);
                writeVerifiedDocument(resolver, snapshot, target);
            }
            String actual = readDocument(resolver, target).name;
            if (!actual.equals(name)) throw new IOException("The provider changed the database filename");
            complete = true;
            return actual;
        } finally {
            if (pending != null) deleteCreatedDocument(resolver, pending);
            if (!complete && target != null) deleteCreatedDocument(resolver, target);
        }
    }

    private static Uri createFreshDocument(ContentResolver resolver, Uri root, Set<String> existing, String name)
            throws IOException {
        Uri created = DocumentsContract.createDocument(resolver, root, SNAPSHOT_TYPE, name);
        if (created == null || existing.contains(DocumentsContract.getDocumentId(created))) {
            throw new IOException("The provider did not create a new database document");
        }
        return created;
    }

    private static void deleteCreatedDocument(ContentResolver resolver, Uri document) {
        try {
            DocumentsContract.deleteDocument(resolver, document);
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "The provider could not clean up a newly created snapshot");
        }
    }

    // Options belong to the selected working copy. Never write into a live SQLite
    // file to change these switches or require a schema migration on upgrade.
    public static SharedPreferences notificationPreferences(Context context) {
        SharedPreferences config = context.getSharedPreferences("database", Context.MODE_PRIVATE);
        String folder = config.getBoolean("custom_enabled", false)
                ? config.getString("custom_folder", "") : "";
        return notificationPreferences(context, folder);
    }

    private static SharedPreferences notificationPreferences(Context context, String folder) {
        String suffix = folder == null || folder.isEmpty() ? "default"
                : UUID.nameUUIDFromBytes(folder.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        return context.getSharedPreferences("alarm_notifications_" + suffix, Context.MODE_PRIVATE);
    }

    private static final String SKIP = "alarm_skip_upcoming";
    private static final String WAKE = "alarm_wake_screen";
    private static final String AUTO_NEW = "alarm_auto_new";
    private static final String AUTO_EDIT = "alarm_auto_edit";
    private static final String LEAD = "alarm_notice_lead";
    private static final String AFTER = "alarm_notice_after";
    private static final String STRENGTH = "vibration_strength_percent";
    private static final String RAMP = "vibration_ramp_seconds";

    public static boolean skipUpcomingEnabled(Context context) {
        return notificationPreferences(context).getBoolean(SKIP, false);
    }

    // The device-protected mirror contains a single switch, never a name, path or schedule.
    public static void syncWakePreference(Context context) {
        boolean enabled = notificationPreferences(context).getBoolean(WAKE, true);
        context.createDeviceProtectedStorageContext().getSharedPreferences("alarm_window", 0)
                .edit().putBoolean(WAKE, enabled).apply();
    }

    public static boolean wakeEnabled(Context context) {
        try {
            if (DirectBoot.unlocked(context)) return notificationPreferences(context).getBoolean(WAKE, true);
            return context.createDeviceProtectedStorageContext().getSharedPreferences("alarm_window", 0)
                    .getBoolean(WAKE, true);
        } catch (RuntimeException unavailable) {
            return true;
        }
    }

    private static SQLiteDatabase alarmDatabase(ContentProviderClient client) {
        if (client == null || !(client.getLocalContentProvider() instanceof DatabaseProvider))
            throw new IllegalStateException("Local alarm database unavailable");
        return ((DatabaseProvider) client.getLocalContentProvider()).getSchedulingDatabase();
    }

    // Row 0 is the user template. No column is added by reading or saving an alarm.
    public static int[] vibration(Context context, long id) {
        if (id < 0 || !DirectBoot.unlocked(context)) return new int[2];
        try (ContentProviderClient client = context.getContentResolver()
                .acquireContentProviderClient(DatabaseProvider.CONTENT_URI_ALARMS)) {
            SQLiteDatabase db = alarmDatabase(client);
            try (Cursor row = db.rawQuery("SELECT * FROM alarms WHERE _id=?", new String[]{Long.toString(id)})) {
                int level = row.getColumnIndex(STRENGTH);
                int ramp = row.getColumnIndex(RAMP);
                if (level >= 0 && ramp >= 0 && row.moveToFirst()) {
                    int percent = row.getInt(level), seconds = row.getInt(ramp);
                    if (percent >= 0 && percent <= 100 && seconds >= 0 && seconds <= 120)
                        return new int[]{percent, seconds};
                }
            }
        }
        return new int[2];
    }

    private static final class Edit {
        final AlarmInfo owner;
        final int strength, seconds;
        final boolean preserveOccurrence;
        Edit(AlarmInfo alarm, int level, int ramp, boolean preserve) {
            owner = alarm;
            strength = level;
            seconds = ramp;
            preserveOccurrence = preserve;
        }
    }
    private static final ThreadLocal<Edit> editing = new ThreadLocal<>();

    public static boolean saveAlarm(Context context, AlarmInfo alarm, int strength, int seconds) {
        return saveAlarm(context, alarm, strength, seconds, false);
    }

    public static boolean saveAlarm(Context context, AlarmInfo alarm, int strength, int seconds,
            boolean preserveOccurrence) {
        if (strength < 0 || strength > 100 || seconds < 0 || seconds > 120 || editing.get() != null) return false;
        if (preserveOccurrence && alarm.getId() <= 0) return false;
        try {
            editing.set(new Edit(alarm, strength, seconds, preserveOccurrence));
            // The provider commits the new values and alarm together, including clones and templates.
            return alarm.save(context);
        } catch (RuntimeException error) {
            Log.w(TAG, "Cannot save alarm options", error);
            return false;
        } finally {
            editing.remove();
        }
    }

    public static void includeVibration(AlarmInfo alarm, ContentValues values) {
        Edit draft = editing.get();
        if (draft != null && draft.owner == alarm) {
            if (draft.preserveOccurrence) {
                // getContentValues calculates a fresh date even on a rename. Keep the
                // committed occurrence, including a skip or snooze made during editing.
                values.remove("state_id");
                values.remove("next_millis");
                values.remove("offset_millis_utc_to_local");
            } else if (values.containsKey("next_millis") && values.getAsLong("next_millis") <= 0) {
                // The core could not find a valid date. Do not silently disable an active alarm.
                throw new IllegalArgumentException("No valid future alarm occurrence");
            }
            values.put(STRENGTH, draft.strength);
            values.put(RAMP, draft.seconds);
        }
    }

    // Only the exported copy can carry this optional field. Older Alarmin
    // settings readers use named projections and accept additional columns.
    private static final String OPTION_FIELD = "expressive_notification_flags";
    // Bits 0..2 are the existing switches. Bits 3..4 encode list density in
    // exported copies only. Unset bits in 4180 backups mean standard spacing.
    private static final String DENSITY_KEY = "interface_density";
    private static final int DENSITY_SHIFT = 3;
    private static final String[] OPTION_KEYS = {
        "alarm_time_message", "alarm_card_countdown", "alarm_swipe_to_stop"
    };

    private static boolean hasColumn(SQLiteDatabase database, String table, String field) {
        try (Cursor columns = database.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            while (columns.moveToNext()) {
                if (field.equals(columns.getString(1))) return true;
            }
        }
        return false;
    }

    private static void addInteger(SQLiteDatabase db, String table, String field, int fallback) {
        if (!hasColumn(db, table, field))
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + field + " INTEGER DEFAULT " + fallback);
    }

    static void addAlarmColumns(SQLiteDatabase db) {
        addInteger(db, "alarms", STRENGTH, 0);
        addInteger(db, "alarms", RAMP, 0);
    }

    // SQLiteOpenHelper wraps onCreate/onUpgrade, including user_version, in one transaction.
    // Avoid rebuilding any table. A conflicting extension or I/O failure rolls back the migration.
    static void addTaskColumns(SQLiteDatabase db) {
        for (String column : TASK_METADATA)
            db.execSQL("ALTER TABLE tasks ADD COLUMN " + column + " INTEGER NOT NULL DEFAULT 0");
    }

    private static final String INVALID_TASK =
            "SELECT 1 FROM tasks t LEFT JOIN tasks p ON t.parent_id=p._id WHERE "
            + "typeof(t.parent_id)<>'integer' OR typeof(t.due_day)<>'integer' OR "
            + "typeof(t.trashed_at)<>'integer' OR typeof(t.trashed_by)<>'integer' OR "
            + "t.parent_id<0 OR t.trashed_at<0 OR t.due_day NOT BETWEEN -719162 AND 2932896 OR "
            + "(t._id=0 AND (t.parent_id<>0 OR t.due_day<>0 OR t.trashed_at<>0)) OR "
            + "(t.parent_id<>0 AND (p._id IS NULL OR p.parent_id<>0 OR (t.trashed_at=0 AND p.trashed_at<>0))) OR "
            + "(t.trashed_at=0 AND t.trashed_by<>0) OR "
            + "(t.trashed_at<>0 AND t.trashed_by<>t._id AND "
            + "(t.parent_id=0 OR t.trashed_by<>t.parent_id OR p.trashed_at<>t.trashed_at)) LIMIT 1";

    private static final String[] UI_OPTIONS = {"expressive", "tasks", "events", "nearest"};
    private static final String APPEARANCE = "alarmin_expressive";
    private static final String MODE = "appearance_mode";
    private static final String COLORS = "wallpaper_colors";
    private static final String PENDING_UI = "pending_restore_ui";

    private static final String[] EXPORTED_OPTIONS = {
        OPTION_FIELD, SKIP, WAKE, AUTO_NEW, AUTO_EDIT, LEAD, AFTER,
        "alarmin_expressive", "alarmin_tasks", "alarmin_events", "alarmin_nearest",
        MODE, COLORS, "calendar_selected", "calendar_origin", "locale_code"
    };

    /** These fields exist in exported snapshots only, never on a live settings row. */
    private static void writeNotificationOptions(Context context, SQLiteDatabase database) {
        SharedPreferences prefs = notificationPreferences(context);
        SharedPreferences ui = UiSettings.prefs(context);
        SharedPreferences appearance = context.getSharedPreferences(APPEARANCE, Context.MODE_PRIVATE);
        int density = prefs.getInt(DENSITY_KEY, 0);
        int flags = density == 1 || density == 2 ? density << DENSITY_SHIFT : 0;
        for (int i = 0; i < OPTION_KEYS.length; i++) {
            if (prefs.getBoolean(OPTION_KEYS[i], false)) flags |= 1 << i;
        }
        ContentValues options = new ContentValues();
        options.put(OPTION_FIELD, flags);
        options.put(SKIP, prefs.getBoolean(SKIP, false));
        options.put(WAKE, prefs.getBoolean(WAKE, true));
        options.put(AUTO_NEW, prefs.getBoolean(AUTO_NEW, false));
        options.put(AUTO_EDIT, prefs.getBoolean(AUTO_EDIT, false));
        options.put(LEAD, prefs.getInt(LEAD, 0));
        options.put(AFTER, prefs.getInt(AFTER, -1));
        for (String key : UI_OPTIONS) options.put("alarmin_" + key, ui.getBoolean(key, false));
        options.put(MODE, appearance.getString(MODE, "system"));
        options.put(COLORS, appearance.getBoolean(COLORS, true));
        String locale = android.preference.PreferenceManager.getDefaultSharedPreferences(context)
                .getString("locale_code", "");
        options.put("locale_code", locale);
        SharedPreferences calendar = context.getSharedPreferences("event_calendar", Context.MODE_PRIVATE);
        long selected = calendar.getLong("selected", 0);
        options.put("calendar_selected", selected);
        // Calendar provider row IDs are local to this installation. Never bind a different
        // device's account simply because two providers returned the same number.
        if (selected > 0) {
            String origin = calendar.getString("origin", null);
            if (origin == null) {
                origin = UUID.randomUUID().toString();
                if (!calendar.edit().putString("origin", origin).commit()) throw new IllegalStateException("Calendar preferences");
            }
            options.put("calendar_origin", origin);
        }
        for (String name : EXPORTED_OPTIONS) {
            String type = MODE.equals(name) || "calendar_origin".equals(name) || "locale_code".equals(name) ? " TEXT" : " INTEGER";
            database.execSQL("ALTER TABLE settings ADD COLUMN " + name + type);
        }
        database.execSQL("INSERT OR IGNORE INTO settings (_id) VALUES (1)");
        if (database.update("settings", options, "_id=1", null) != 1)
            throw new IllegalStateException("Missing settings row");
    }

    private static int snapshotOption(Cursor row, String name, int min, int max, int fallback) throws IOException {
        int index = row.getColumnIndex(name);
        if (index < 0 || row.isNull(index)) return fallback;
        long value = row.getLong(index);
        if (row.getType(index) != Cursor.FIELD_TYPE_INTEGER || value < min || value > max)
            throw new IOException("Invalid snapshot setting: " + name);
        return (int)value;
    }

    /** Stage in the new copy's own namespace. Browsing a file never changes the active profile. */
    private static void importNotificationOptions(Context context, Path snapshot) throws IOException {
        SharedPreferences.Editor edit = notificationPreferences(context, snapshot.getParent().toString()).edit();
        try (SQLiteDatabase database = openReadOnly(snapshot.toFile());
             Cursor row = database.rawQuery("SELECT * FROM settings WHERE _id=1", null)) {
            if (!row.moveToFirst()) return;
            int flags = snapshotOption(row, OPTION_FIELD, 0, 23, 0);
            for (int i = 0; i < OPTION_KEYS.length; i++) edit.putBoolean(OPTION_KEYS[i], (flags & (1 << i)) != 0);
            edit.putInt(DENSITY_KEY, flags >>> DENSITY_SHIFT);
            for (String key : new String[]{SKIP, WAKE, AUTO_NEW, AUTO_EDIT})
                edit.putBoolean(key, snapshotOption(row, key, 0, 1, WAKE.equals(key) ? 1 : 0) == 1);
            edit.putInt(LEAD, snapshotOption(row, LEAD, 0, 59999, 0));
            edit.putInt(AFTER, snapshotOption(row, AFTER, -1, 59999, -1));
            if (database.getVersion() >= 35 && row.getColumnIndex(MODE) >= 0) {
                String mode = row.getString(row.getColumnIndexOrThrow(MODE));
                if (!"light".equals(mode) && !"dark".equals(mode) && !"system".equals(mode))
                    throw new IOException("Invalid appearance mode");
                edit.putString(MODE, mode);
                edit.putBoolean(COLORS, snapshotOption(row, COLORS, 0, 1, 1) == 1);
                for (String key : UI_OPTIONS)
                    edit.putBoolean("alarmin_" + key, snapshotOption(row, "alarmin_" + key, 0, 1, 0) == 1);
                String origin = row.getString(row.getColumnIndexOrThrow("calendar_origin"));
                long selection = row.getLong(row.getColumnIndexOrThrow("calendar_selected"));
                SharedPreferences calendar = context.getSharedPreferences("event_calendar", Context.MODE_PRIVATE);
                if (selection == 0 || (selection > 0 && origin != null && origin.equals(calendar.getString("origin", null))))
                    edit.putLong("calendar_selected", selection);
                int languageIndex = row.getColumnIndex("locale_code");
                if (languageIndex >= 0 && !row.isNull(languageIndex)) {
                    String locale = row.getString(languageIndex);
                    if (!locale.matches("(?:[a-zA-Z]{2,3}(?:_[a-zA-Z0-9]{2,8}){0,2})?"))
                        throw new IOException("Invalid locale");
                    edit.putString("locale_code", locale);
                }
                edit.putBoolean(PENDING_UI, true);
            }
        }
        if (!edit.commit()) throw new IOException("Cannot restore notification preferences");
    }

    private static void applyImportedAppearance(Activity activity) {
        SharedPreferences prefs = notificationPreferences(activity);
        if (!prefs.getBoolean(PENDING_UI, false)) return;
        SharedPreferences.Editor ui = UiSettings.prefs(activity).edit();
        for (String key : UI_OPTIONS) ui.putBoolean(key, prefs.getBoolean("alarmin_" + key, false));
        ui.apply();
        activity.getSharedPreferences(APPEARANCE, Context.MODE_PRIVATE).edit()
                .putString(MODE, prefs.getString(MODE, "system"))
                .putBoolean(COLORS, prefs.getBoolean(COLORS, true)).apply();
        if (prefs.contains("calendar_selected"))
            activity.getSharedPreferences("event_calendar", Context.MODE_PRIVATE).edit()
                    .putLong("selected", prefs.getLong("calendar_selected", 0L)).apply();
        try {
            UiSettings.applyIcon(activity);
            if (prefs.contains("locale_code")) {
                String locale = prefs.getString("locale_code", "");
                String previous = android.preference.PreferenceManager.getDefaultSharedPreferences(activity)
                        .getString("locale_code", "");
                if (!locale.equals(previous)) {
                    com.omrade.alarmin.language.LanguageUtils.setCurrentLocaleCode(activity,
                            com.omrade.alarmin.language.LanguageUtils.decodeLocaleCode(locale));
                }
            }
            prefs.edit().remove(PENDING_UI).apply();
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Database restored but launcher or locale settings could not be applied", unavailable);
        }
    }

    public static String activeName(Activity activity) {
        return DatabaseProvider.getCurrentDatabaseName(activity);
    }

    public static boolean canExport(String name) {
        return !RECOVERY_DATABASE.equals(name);
    }

    public static int activeVersion(Context context, String name) {
        File selected = context.getDatabasePath(name);
        if (!selected.isFile()) return SCHEMA_VERSION;
        try (SQLiteDatabase database = openReadOnly(selected)) {
            return database.getVersion();
        }
    }

    public static void exportToDocument(Context context, String sourceName, Uri target) throws IOException {
        if (!BUSY.compareAndSet(false, true)) throw new IOException("Backup in progress");
        try {
            exportDatabase(context, sourceName, target);
        } finally {
            BUSY.set(false);
        }
    }

    public static String prepareDocument(Context context, Uri document) throws IOException {
        requireDocument(document);
        if (!BUSY.compareAndSet(false, true)) throw new IOException("Backup in progress");
        try {
            String label = displayName(context.getContentResolver(), document);
            return restoreRegistered(context, document, label, null);
        } finally {
            BUSY.set(false);
        }
    }

    public static void validateWorkingDatabase(Context context, boolean custom, String folder) throws IOException {
        if (custom && !locations(context).contains(folder)) throw new IOException("Unknown working copy");
        File selected = custom ? new File(folder, DATABASE) : context.getDatabasePath(DATABASE);
        if (custom || selected.isFile()) {
            if (!selected.isFile() || !selected.canWrite()) throw new IOException("Working database unavailable");
            verifySnapshot(selected);
        }
    }

    /** Activates a validated copy on the caller's main thread. */
    public static void selectWorkingDatabase(Activity activity, boolean custom, String folder) throws IOException {
        if (!BUSY.compareAndSet(false, true)) throw new IOException("Backup in progress");
        try {
            if (custom && (!locations(activity).contains(folder) || !new File(folder, DATABASE).canWrite())) throw new IOException("Working database unavailable");
            SharedPreferences config = activity.getSharedPreferences("database", Context.MODE_PRIVATE);
            boolean previousCustom = config.getBoolean("custom_enabled", false);
            String previousFolder = Objects.toString(config.getString("custom_folder", ""), "");
            if (previousCustom == custom && previousFolder.equals(folder) && canExport(activeName(activity))) return;
            preservePreviousCopy(activity, previousFolder);
            PlatformAlarm.invalidateUpcoming(activity);
            DirectBoot.beginDatabaseChange(activity, custom, folder);
            boolean replaced = false;
            try {
                if (!config.edit().putBoolean("custom_enabled", custom).putString("custom_folder", folder).commit()) {
                    throw new IOException("Cannot save the database choice");
                }
                DatabaseProvider.reopenDatabase(activity);
                DirectBoot.rebaseAfterDatabaseChange(activity);
                replaced = true;
            } catch (IOException | RuntimeException error) {
                if (config.edit().putBoolean("custom_enabled", previousCustom)
                        .putString("custom_folder", previousFolder).commit()) {
                    try {
                        DatabaseProvider.reopenDatabase(activity);
                    } catch (RuntimeException rollbackError) {
                        error.addSuppressed(rollbackError);
                    }
                }
                throw error;
            } finally {
                DirectBoot.endChange(activity, replaced);
                if (replaced) applyImportedAppearance(activity);
                syncWakePreference(activity);
                PlatformAlarm.refreshUpcoming(activity);
            }
        } finally {
            BUSY.set(false);
        }
    }

    private static void preservePreviousCopy(Context context, String folder) throws IOException {
        File previous = new File(folder);
        if (previous.isAbsolute() && new File(previous, DATABASE).isFile() && !locations(context).contains(folder)) {
            String label = previous.getName();
            registerPrepared(context, folder, label.isEmpty() ? DATABASE : label, null);
        }
    }

    public static String availableDatabaseName(String preferredName) {
        File requested = new File(preferredName);
        if (!requested.isAbsolute()) {
            return preferredName;
        }
        File directory = requested.getParentFile();
        if (directory != null && directory.canWrite() && requested.isFile()
                && requested.canRead() && requested.canWrite()) {
            return preferredName;
        }

        // Leave the user preference and both the default and original custom files in place.
        Log.w(TAG, "The configured database is unavailable; opening a separate recovery database");
        return RECOVERY_DATABASE;
    }

    public static boolean showRecoveryNotice(Activity activity, Class<?> storageScreen, String currentName) {
        if (!RECOVERY_DATABASE.equals(currentName) || recoveryNoticeShown) {
            return false;
        }
        recoveryNoticeShown = true;
        new AlertDialog.Builder(activity)
                .setTitle(R.string.db_backup)
                .setMessage(R.string.db_recovery)
                .setPositiveButton(R.string.db_restore, (dialog, button) -> activity.startActivity(new Intent(activity, storageScreen)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        return true;
    }

    private static void exportDatabase(Context context, String sourceName, Uri target) throws IOException {
        Path temporaryDirectory = Files.createTempDirectory(context.getCacheDir().toPath(), "database-export-");
        Path snapshot = temporaryDirectory.resolve(DATABASE);
        try {
            snapshotDatabase(context, sourceName, snapshot);
            writeVerifiedDocument(context.getContentResolver(), snapshot, target);
        } finally {
            deletePrivateCopy(temporaryDirectory);
        }
    }

    private static Path newWorkingDirectory(Context context) throws IOException {
        Path root = context.getNoBackupFilesDir().toPath().resolve("database-restores");
        Files.createDirectories(root);
        return Files.createTempDirectory(root, "copy-");
    }

    private static void deletePrivateCopy(Path directory) throws IOException {
        SQLiteDatabase.deleteDatabase(directory.resolve(DATABASE).toFile());
        Files.deleteIfExists(directory);
    }

    private static void createEmptyDatabase(Context context, Path snapshot) throws IOException {
        writeDatabase(context, null, snapshot, false);
    }

    private static void snapshotDatabase(Context context, String sourceName, Path snapshot) throws IOException {
        if (!canExport(sourceName)) throw new IOException("No active user database is available");
        try (ContentProviderClient client = context.getContentResolver()
                .acquireContentProviderClient(DatabaseProvider.CONTENT_URI_ALARMS)) {
            SQLiteDatabase database = alarmDatabase(client);
            if (!new File(database.getPath()).equals(context.getDatabasePath(sourceName)))
                throw new IOException("The active database changed");
            // A single transaction sees the committed rows, including WAL frames. No
            // VACUUM INTO dependency, no file copy while SQLite has outstanding writes.
            database.beginTransactionNonExclusive();
            try {
                writeDatabase(context, database, snapshot, true);
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
        }
    }

    /** Only app-defined DDL is ever opened as a writable working database. */
    private static void writeDatabase(Context context, SQLiteDatabase source, Path target,
            boolean export) throws IOException {
        if (Files.exists(target)) throw new IOException("Working file already exists");
        try (SQLiteDatabase out = SQLiteDatabase.openOrCreateDatabase(target.toFile(), null)) {
            out.beginTransaction();
            try {
                DatabaseManager.DatabaseHelper.createSchema(out);
                if (source != null) {
                    copyTable(context, source, out, "alarms", ALARM_COLUMNS, export);
                    copyTable(context, source, out, "tasks", TASK_COLUMNS, export);
                    copyTable(context, source, out, "settings", SETTINGS_COLUMNS, export);
                    if (source.getVersion() >= 34)
                        copyTable(context, source, out, "events", EVENT_COLUMNS, export);
                    if (source.getVersion() >= 37)
                        copyTable(context, source, out, StopwatchHistory.TABLE, HISTORY_COLUMNS, export);
                }
                if (export) writeNotificationOptions(context, out);
                out.setVersion(SCHEMA_VERSION);
                out.setTransactionSuccessful();
            } finally {
                out.endTransaction();
            }
        }
        syncSnapshot(target);
        verifySnapshot(target.toFile());
    }

    private static void copyTable(Context context, SQLiteDatabase from, SQLiteDatabase to, String table,
            String[] required, boolean export) throws IOException {
        List<String> projection = new ArrayList<>(Arrays.asList(required));
        if ("tasks".equals(table) && from.getVersion() >= 36)
            projection.addAll(Arrays.asList(TASK_METADATA));
        if ("alarms".equals(table)) {
            for (String column : new String[]{STRENGTH, RAMP})
                if (hasColumn(from, table, column)) projection.add(column);
        }
        try (Cursor rows = from.query(table, projection.toArray(new String[0]), null, null, null, null, "_id")) {
            while (rows.moveToNext()) {
                ContentValues values = new ContentValues(projection.size());
                for (int i = 0; i < projection.size(); i++) {
                    String column = projection.get(i);
                    switch (rows.getType(i)) {
                        case Cursor.FIELD_TYPE_NULL:
                            values.putNull(column);
                            break;
                        case Cursor.FIELD_TYPE_INTEGER:
                            values.put(column, rows.getLong(i));
                            break;
                        case Cursor.FIELD_TYPE_STRING:
                            String value = rows.getString(i);
                            // The old schema used these column names as literal DEFAULT values.
                            if (value.equals(column) && ("notify_sound_flag".equals(column)
                                    || "notify_vibrate_flag".equals(column) || "alarm_shake_to_stop".equals(column))) {
                                values.put(column, 1);
                            } else if (TEXT_COLUMNS.contains(column)) {
                                values.put(column, value);
                            } else throw new IOException("Invalid field type in " + table + "." + column);
                            break;
                        default:
                            throw new IOException("Unsupported field type in " + table + "." + column);
                    }
                }
                if (values.getAsLong("_id") < 0) throw new IOException("Invalid record identifier");
                if (!export && "settings".equals(table)) {
                    String filename = values.getAsString("log_filename");
                    if (filename != null && !com.omrade.alarmin.UserLog.safeFilename(filename))
                        values.put("log_filename", "alarmin.log");
                    if (values.getAsString("log_folder") != null || values.getAsInteger("log_enabled") == 1)
                        values.put("log_folder", context.getFilesDir().getAbsolutePath());
                }
                if ("events".equals(table) && !com.omrade.alarmin.events.EventStore.isValidDate(
                        values.getAsInteger("year"), values.getAsInteger("month"), values.getAsInteger("day")))
                    throw new IOException("Invalid event date");
                if ("alarms".equals(table)) {
                    snapshotOption(rows, STRENGTH, 0, 100, 0);
                    snapshotOption(rows, RAMP, 0, 120, 0);
                    snapshotOption(rows, "time_minutes", 0, 1439, 0);
                    snapshotOption(rows, "state_id", 0, 2, 0);
                }
                to.insertOrThrow(table, null, values);
            }
        }
        // Keep the high-water mark, too. Stale notification intents must never
        // point at a newly inserted record that reused a deleted ID.
        if ("settings".equals(table) || !hasColumn(from, "sqlite_sequence", "seq")) return;
        try (Cursor seq = from.rawQuery("SELECT seq FROM sqlite_sequence WHERE name=?", new String[]{table})) {
            if (!seq.moveToFirst()) return;
            long previous = seq.getLong(0);
            if (previous < 0 || previous == Long.MAX_VALUE || seq.moveToNext())
                throw new IOException("Invalid sequence counter");
            to.execSQL("INSERT INTO sqlite_sequence(name,seq) SELECT ?,? WHERE NOT EXISTS "
                    + "(SELECT 1 FROM sqlite_sequence WHERE name=?)", new Object[]{table, previous, table});
            to.execSQL("UPDATE sqlite_sequence SET seq=max(seq,?) WHERE name=?", new Object[]{previous, table});
        }
    }

    private static final Set<String> TEXT_COLUMNS = new HashSet<>(Arrays.asList("name", "insert_datetime",
            "voice_text", "vibrate_pattern_text", "sound_file_uri", "sound_folder", "voice_tts_engine",
            "log_folder", "log_filename", "title", "event_key", "run_id", "snapshot"));

    private static void syncSnapshot(Path snapshot) throws IOException {
        try (FileChannel channel = FileChannel.open(snapshot, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private static byte[] writeVerifiedDocument(ContentResolver resolver, Path snapshot, Uri target) throws IOException {
        requireDocument(target);
        if (Files.size(snapshot) > MAX_BACKUP_BYTES) throw new IOException("Backup exceeds 128 MiB");
        MessageDigest sourceHash = sha256();
        try (DigestInputStream input = new DigestInputStream(Files.newInputStream(snapshot), sourceHash);
             OutputStream output = resolver.openOutputStream(target, "wt")) {
            if (output == null) throw new IOException("Document provider returned no output stream");
            copy(input, output);
            output.flush();
            if (output instanceof FileOutputStream) {
                FileOutputStream file = (FileOutputStream) output;
                try {
                    if (OsConstants.S_ISREG(Os.fstat(file.getFD()).st_mode)) file.getFD().sync();
                } catch (ErrnoException statFailure) {
                    throw new IOException("Could not verify the output descriptor", statFailure);
                }
            }
        }
        byte[] fingerprint = sourceHash.digest();
        checkDocumentFingerprint(resolver, target, fingerprint);
        return fingerprint;
    }

    private static void checkDocumentFingerprint(ContentResolver resolver, Uri target, byte[] expected) throws IOException {
        MessageDigest savedHash = sha256();
        try (InputStream source = resolver.openInputStream(target)) {
            if (source == null) throw new IOException("Saved document could not be read for verification");
            copy(new DigestInputStream(source, savedHash), null);
        }
        if (!MessageDigest.isEqual(expected, savedHash.digest())) {
            throw new IOException("Saved snapshot did not match the exported snapshot");
        }
    }

    private static void requireDocument(Uri document) throws IOException {
        if (document == null || !ContentResolver.SCHEME_CONTENT.equals(document.getScheme()))
            throw new IOException("Select a document through the Android system picker");
    }

    private static String restoreDatabase(Context context, Uri document) throws IOException {
        requireDocument(document);
        Path directory = newWorkingDirectory(context);
        Path snapshot = directory.resolve("incoming.db");
        boolean complete = false;
        try {
            try (InputStream input = context.getContentResolver().openInputStream(document);
                 FileOutputStream output = new FileOutputStream(snapshot.toFile())) {
                if (input == null) {
                    throw new IOException("Document provider returned no input stream");
                }
                copy(input, output);
                output.getFD().sync();
            }
            try {
                verifySnapshot(snapshot.toFile());
                try (SQLiteDatabase source = openReadOnly(snapshot.toFile())) {
                    writeDatabase(context, source, directory.resolve(DATABASE), false);
                }
                importNotificationOptions(context, snapshot);
            } catch (IOException | RuntimeException invalid) {
                throw new InvalidSnapshotException(invalid);
            }
            complete = true;
            return directory.toString();
        } finally {
            SQLiteDatabase.deleteDatabase(snapshot.toFile());
            if (!complete) {
                deletePrivateCopy(directory);
            }
        }
    }

    private static SQLiteDatabase openReadOnly(File file) {
        SQLiteDatabase result = SQLiteDatabase.openDatabase(file.getPath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                database -> Log.w(TAG, "SQLite reported a corrupt database"));
        try {
            result.execSQL("PRAGMA trusted_schema=OFF");
            return result;
        } catch (RuntimeException error) {
            result.close();
            throw error;
        }
    }

    private static void verifySnapshot(File file) throws IOException {
        try (SQLiteDatabase database = openReadOnly(file)) {
            int version = database.getVersion();
            if (version < LEGACY_SCHEMA_VERSION || version > SCHEMA_VERSION) {
                throw new IOException("The snapshot requires schema version 33 to 37");
            }
            try (Cursor metadata = database.rawQuery("SELECT type, name, sql FROM sqlite_master", null)) {
                while (metadata.moveToNext()) {
                    String type = metadata.getString(0);
                    String name = metadata.getString(1);
                    String sql = metadata.getString(2);
                    boolean expectedTable = Arrays.asList("alarms", "tasks", "settings", "android_metadata",
                            "sqlite_sequence").contains(name) || (version >= 34 && "events".equals(name))
                            || (version >= 37 && StopwatchHistory.TABLE.equals(name));
                    if ("table".equals(type) && expectedTable && sql != null
                            && sql.regionMatches(true, 0, "CREATE TABLE", 0, 12)) {
                        continue;
                    }
                    if (!"index".equals(type) || sql != null) {
                        throw new IOException("Unexpected schema objects in the selected database");
                    }
                }
            }
            verifyColumns(database, "alarms", ALARM_COLUMNS);
            verifyColumns(database, "tasks", TASK_COLUMNS);
            if (version >= 36) {
                try (Cursor invalid = database.rawQuery(INVALID_TASK, null)) {
                    if (invalid.moveToFirst()) throw new IOException("Invalid task metadata or hierarchy");
                }
            }
            verifyColumns(database, "settings", SETTINGS_COLUMNS);
            if (version >= 34) verifyColumns(database, "events", EVENT_COLUMNS);
            if (version >= 37) {
                verifyColumns(database, StopwatchHistory.TABLE, HISTORY_COLUMNS);
                try {
                    StopwatchHistory.validate(database);
                } catch (IllegalArgumentException invalid) {
                    throw new IOException("Invalid stopwatch history", invalid);
                }
            }
            try (Cursor check = database.rawQuery("PRAGMA integrity_check", null)) {
                if (!check.moveToFirst() || !"ok".equals(check.getString(0)) || check.moveToNext()) {
                    throw new IOException("SQLite integrity check failed");
                }
            }
        }
    }

    private static void verifyColumns(SQLiteDatabase database, String table, String[] expected) throws IOException {
        Set<String> columns = new HashSet<>();
        try (Cursor actual = database.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            while (actual.moveToNext()) {
                String name = actual.getString(1);
                if ("_id".equals(name) && (!"INTEGER".equalsIgnoreCase(actual.getString(2)) || actual.getInt(5) != 1)) {
                    throw new IOException("Wrong primary key for " + table);
                }
                columns.add(name);
            }
        }
        Set<String> known = new HashSet<>(Arrays.asList(expected));
        if ("tasks".equals(table) && database.getVersion() >= 36)
            known.addAll(Arrays.asList(TASK_METADATA));
        if (!columns.containsAll(known)) throw new IOException("Missing required columns in " + table);
        if ("alarms".equals(table)) known.addAll(Arrays.asList(STRENGTH, RAMP));
        if ("settings".equals(table)) {
            known.addAll(Arrays.asList(EXPORTED_OPTIONS).subList(0, database.getVersion() < 35
                    ? 7 : EXPORTED_OPTIONS.length));
        }
        if (!known.containsAll(columns)) throw new IOException("Unsupported extension in " + table);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("No SHA-256 support", error);
        }
    }

    private static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        long total = 0;
        for (int count; (count = input.read(buffer)) != -1; ) {
            if ((total += count) > MAX_BACKUP_BYTES) throw new IOException("Backup exceeds 128 MiB");
            if (output != null) {
                output.write(buffer, 0, count);
            }
        }
    }

}
