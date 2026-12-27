package com.omrade.alarmin;

import android.content.ContentProviderClient;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import java.time.Instant;
import java.time.ZoneId;
import com.omrade.alarmin.database.DatabaseProvider;

/** Reinterprets a pending regular alarm in the device's new time zone. */
public final class AlarmTimezone {
    private static final Uri ALARMS = Uri.parse("content://com.omrade.alarmin.DatabaseProvider/custom/alarms");
    private static final String PENDING_TIME = "next_millis";
    private static final String SAVED_OFFSET = "offset_millis_utc_to_local";

    private AlarmTimezone() {}

    public static void rebase(Context context, ZoneId zone) {
        try (ContentProviderClient client = context.getContentResolver().acquireContentProviderClient(ALARMS)) {
            if (client == null || !(client.getLocalContentProvider() instanceof DatabaseProvider)) {
                throw new IllegalStateException("Local alarm database unavailable");
            }
            SQLiteDatabase database = ((DatabaseProvider) client.getLocalContentProvider()).getSchedulingDatabase();
            database.beginTransaction();
            try {
                rebase(database, zone);
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
        }
    }

    private static void rebase(SQLiteDatabase database, ZoneId zone) {
        try (Cursor rows = database.query("alarms", new String[]{"_id", PENDING_TIME, SAVED_OFFSET, "time_minutes"},
                "_id>0 AND state_id=1 AND next_millis>0", null, null, null, "_id")) {
            while (rows.moveToNext()) {
                long id = rows.getLong(0);
                long oldTime = rows.getLong(1);
                // A delivered occurrence keeps its identity until the queue commits its result.
                if (PlatformAlarm.isDelivering(id, oldTime)) continue;
                int oldOffset = rows.getInt(2);
                int minute = rows.getInt(3);
                long newTime = ScheduleCalendar.rebaseAlarm(oldTime, oldOffset, minute, zone);
                int newOffset = zone.getRules().getOffset(Instant.ofEpochMilli(newTime)).getTotalSeconds() * 1_000;
                if (oldTime == newTime && oldOffset == newOffset) {
                    continue;
                }
                ContentValues values = new ContentValues(2);
                values.put(PENDING_TIME, newTime);
                values.put(SAVED_OFFSET, newOffset);
                database.update("alarms", values,
                        "_id=? AND state_id=1 AND next_millis=? AND offset_millis_utc_to_local=? AND time_minutes=?",
                        new String[]{Long.toString(id), Long.toString(oldTime), Integer.toString(oldOffset),
                                Integer.toString(minute)});
            }
        }
    }
}
