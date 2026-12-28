package com.omrade.alarmin.tasks;

import android.app.NotificationManager;
import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.omrade.alarmin.Setup;
import com.omrade.alarmin.database.DatabaseProvider;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Shared actions for Classic and Expressive. The task template (_id=0) is never a parent or target. */
public final class TaskActions {
    private TaskActions() {}

    public static boolean today(Context context, long id) {
        if (id <= 0) return false;
        ContentValues day = new ContentValues();
        day.put("due_day", LocalDate.now().toEpochDay());
        return context.getContentResolver().update(DatabaseProvider.CONTENT_URI_TASKS, day,
                "_id=? AND lock_flag=0", args(id)) == 1;
    }

    public static boolean trash(Context context, long id) {
        if (id <= 0) return false;
        return change(context, true, (db, cancel) -> {
            try (Cursor rows = db.rawQuery("SELECT _id,lock_flag FROM tasks WHERE trashed_at=0 "
                    + "AND (_id=? OR parent_id=?)", pair(id))) {
                while (rows.moveToNext()) {
                    if (rows.getInt(1) != 0) return false;
                    cancel.add(rows.getLong(0));
                }
            }
            if (!cancel.contains(id)) return false;
            ContentValues removed = new ContentValues();
            removed.put("trashed_at", System.currentTimeMillis());
            removed.put("trashed_by", id);
            return db.update("tasks", removed, "trashed_at=0 AND (_id=? OR parent_id=?)", pair(id))
                    == cancel.size();
        });
    }

    public static boolean restore(Context context, long id) {
        if (id <= 0) return false;
        return change(context, true, (db, ignored) -> {
            long parent;
            try (Cursor row = db.rawQuery("SELECT parent_id FROM tasks WHERE _id=? AND trashed_at>0", args(id))) {
                if (!row.moveToFirst()) return false;
                parent = row.getLong(0);
            }
            ContentValues clear = new ContentValues();
            clear.put("trashed_at", 0);
            clear.put("trashed_by", 0);
            if (parent == 0) {
                // Leave children that were already in the bin before this group was deleted.
                return db.update("tasks", clear, "trashed_by=? AND trashed_at>0", args(id)) > 0;
            }
            // Restoring just a child also makes its parent visible. Leave siblings in the bin.
            if (db.update("tasks", clear, "_id=? AND trashed_at>0", args(parent)) == 1)
                db.execSQL("UPDATE tasks SET trashed_by=_id WHERE trashed_by=?", new Object[]{parent});
            return db.update("tasks", clear, "_id=? AND trashed_at>0", args(id)) == 1;
        });
    }

    public static boolean purge(Context context, long id) {
        if (id <= 0) return false;
        return change(context, false, (db, ignored) -> {
            if (db.delete("tasks", "_id=? AND trashed_at>0", args(id)) != 1) return false;
            db.delete("tasks", "parent_id=? AND trashed_at>0", args(id));
            return true;
        });
    }

    public static boolean emptyTrash(Context context) {
        return change(context, false, (db, ignored) -> db.delete("tasks", "_id>0 AND trashed_at>0", null) > 0);
    }

    private static String[] args(long id) { return new String[]{Long.toString(id)}; }
    private static String[] pair(long id) { return new String[]{Long.toString(id), Long.toString(id)}; }

    private interface Edit {
        boolean apply(SQLiteDatabase db, List<Long> cancel);
    }

    private static boolean change(Context context, boolean activeChanged, Edit edit) {
        // Use the receiver's lock so an already queued delivery cannot post after cancellation.
        synchronized (TaskReminders.class) {
            ContentResolver resolver = context.getContentResolver();
            List<Long> cancel = new ArrayList<>();
            try (ContentProviderClient client = resolver.acquireContentProviderClient(DatabaseProvider.CONTENT_URI_TASKS)) {
                if (client == null || !(client.getLocalContentProvider() instanceof DatabaseProvider provider))
                    return false;
                SQLiteDatabase db = provider.getSchedulingDatabase();
                db.beginTransaction();
                try {
                    if (!edit.apply(db, cancel)) return false;
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
            }
            resolver.notifyChange(DatabaseProvider.CONTENT_URI_TASK_TRASH, null, false);
            if (!activeChanged) return true;
            resolver.notifyChange(DatabaseProvider.CONTENT_URI_TASKS, null, false);
            TaskReceiver.updateAll(context);
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null)
                for (long id : cancel) manager.cancel(Long.toString(id), Setup.NOTIFY_TASK);
            return true;
        }
    }
}
