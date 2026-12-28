package com.omrade.alarmin.clock;

import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import com.omrade.alarmin.database.DatabaseProvider;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/** Immutable stopwatch snapshots in the currently selected Alarmin database. */
public final class StopwatchHistory {
    public static final String TABLE = "stopwatch_history";
    private static final Uri URI = Uri.withAppendedPath(DatabaseProvider.CONTENT_URI_CUSTOM, TABLE);
    private static final String[] COLUMNS = {"_id", "run_id", "title", "saved_at", "snapshot"};

    private StopwatchHistory() {}

    public static void createSchema(SQLiteDatabase db) {
        // A table with this name in an older database is a migration conflict.
        db.execSQL("CREATE TABLE stopwatch_history ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT CHECK(_id>0),"
                + "run_id TEXT NOT NULL CHECK(length(run_id)=36),"
                + "title TEXT NOT NULL CHECK(length(trim(title))>0),"
                + "saved_at INTEGER NOT NULL CHECK(typeof(saved_at)='integer' AND saved_at>0),"
                + "snapshot TEXT NOT NULL CHECK(length(snapshot)>0),"
                + "UNIQUE(run_id,snapshot))");
    }

    public static final class Entry {
        public final long id, savedAt;
        public final String runId, title;
        public final Stopwatch snapshot;

        private Entry(Cursor row) {
            id = row.getLong(0);
            runId = row.getString(1);
            title = row.getString(2);
            savedAt = row.getLong(3);
            String encoded = row.getString(4);
            snapshot = Stopwatch.restore(encoded, 0, -1);
            // restore() tolerates broken preferences. A database import must instead
            // reject the whole copy if even one result would be altered or discarded.
            if (id <= 0 || id == Long.MAX_VALUE || savedAt <= 0
                    || row.getType(3) != Cursor.FIELD_TYPE_INTEGER
                    || row.getType(1) != Cursor.FIELD_TYPE_STRING || !normalize(runId).equals(runId)
                    || row.getType(2) != Cursor.FIELD_TYPE_STRING || title.trim().isEmpty() || title.indexOf(0) >= 0
                    || row.getType(4) != Cursor.FIELD_TYPE_STRING || !snapshot.historyValue().equals(encoded)) {
                throw new IllegalArgumentException("Invalid stopwatch history entry");
            }
        }
    }

    private static String normalize(String runId) {
        if (runId == null || runId.length() != 36) throw new IllegalArgumentException("Invalid run ID");
        String canonical = UUID.fromString(runId).toString();
        if (!canonical.equalsIgnoreCase(runId)) throw new IllegalArgumentException("Invalid run ID");
        return canonical;
    }

    public static void validate(SQLiteDatabase db) {
        try (Cursor rows = db.query(TABLE, COLUMNS, null, null, null, null, null)) {
            while (rows.moveToNext()) new Entry(rows);
        }
    }

    public static List<Entry> list(Context context) {
        List<Entry> result = new ArrayList<>();
        try (Cursor rows = context.getContentResolver().query(URI, COLUMNS, null, null, "saved_at DESC,_id DESC")) {
            if (rows == null) throw new IllegalStateException("History unavailable");
            while (rows.moveToNext()) result.add(new Entry(rows));
        }
        return result;
    }

    public static boolean any(Context context) {
        return exists(context, null, null);
    }

    public static boolean contains(Context context, String runId, Stopwatch snapshot) {
        if (runId == null || runId.isEmpty() || snapshot == null || snapshot.isRunning() || snapshot.isEmpty())
            return false;
        return matches(context, normalize(runId), snapshot.historyValue());
    }

    private static boolean matches(Context context, String runId, String encoded) {
        return exists(context, "run_id=? AND snapshot=?", new String[]{runId, encoded});
    }

    private static boolean exists(Context context, String where, String[] args) {
        try (Cursor row = context.getContentResolver().query(URI, new String[]{"_id"}, where, args, "_id LIMIT 1")) {
            if (row == null) throw new IllegalStateException("History unavailable");
            return row.moveToFirst();
        }
    }

    public static long save(Context context, String runId, String title, long savedAt, Stopwatch snapshot) {
        if (savedAt <= 0 || snapshot == null) throw new IllegalArgumentException("Invalid stopwatch result");
        String key = normalize(runId);
        String encoded = snapshot.historyValue();
        String name = title == null ? "" : title.trim();
        if (name.isEmpty()) {
            var locale = context.getResources().getConfiguration().getLocales().get(0);
            name = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, locale)
                    .format(new Date(savedAt));
        }
        if (name.indexOf(0) >= 0) throw new IllegalArgumentException("Invalid title");
        if (matches(context, key, encoded)) return 0;
        var values = new ContentValues();
        values.put("run_id", key);
        values.put("title", name);
        values.put("saved_at", savedAt);
        values.put("snapshot", encoded);
        try {
            Uri saved = context.getContentResolver().insert(URI, values);
            if (saved == null) throw new IllegalStateException("Could not save stopwatch history");
            return ContentUris.parseId(saved);
        } catch (SQLiteConstraintException conflict) {
            // A concurrent save may have won the unique key since the first check.
            if (matches(context, key, encoded)) return 0;
            throw conflict;
        }
    }

    /** The selected database might have changed while the confirmation dialog was open. */
    public static boolean delete(Context context, Entry entry) {
        return entry != null && context.getContentResolver().delete(URI,
                "_id=? AND run_id=? AND saved_at=? AND title=? AND snapshot=?",
                new String[]{Long.toString(entry.id), entry.runId, Long.toString(entry.savedAt), entry.title,
                        entry.snapshot.historyValue()}) == 1;
    }

    public static boolean delete(Context context, long id) {
        return id > 0 && context.getContentResolver().delete(URI, "_id=?", new String[]{Long.toString(id)}) == 1;
    }
}
