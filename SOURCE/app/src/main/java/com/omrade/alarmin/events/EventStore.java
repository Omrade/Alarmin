package com.omrade.alarmin.events;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import java.time.MonthDay;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Persistent event rows in the selected Alarmin working database. */
public final class EventStore {
    public static final String TABLE = "events";
    public static final Uri URI = Uri.parse("content://com.omrade.alarmin.DatabaseProvider/custom/events");
    private static final String[] COLUMNS = {"_id", "event_key", "title", "month", "day",
            "year", "yearly", "reminder", "calendar_id", "calendar_event_id", "calendar_dirty"};

    private EventStore() {}

    public static final class Event {
        public final long id;
        public final String key;
        public final String title;
        public final int month;
        public final int day;
        public final int year;
        public final boolean yearly;
        public final boolean reminder;
        public final long calendarId;
        public final long calendarEventId;
        public final boolean calendarDirty;

        public Event(long id, String key, String title, int month, int day, int year, boolean yearly,
                boolean reminder, long calendarId, long calendarEventId) {
            this(id, key, title, month, day, year, yearly, reminder, calendarId, calendarEventId, false);
        }

        public Event(long id, String key, String title, int month, int day, int year, boolean yearly,
                boolean reminder, long calendarId, long calendarEventId, boolean calendarDirty) {
            this.id = id;
            this.key = key;
            this.title = title;
            this.month = month;
            this.day = day;
            this.year = year;
            this.yearly = yearly;
            this.reminder = reminder;
            this.calendarId = calendarId;
            this.calendarEventId = calendarEventId;
            this.calendarDirty = calendarDirty;
        }

        /** A recurring provider-only DTSTART may contain a synthetic anchor year. */
        public LocalDate originalDate() {
            return year > 0 && !(id < 0 && yearly) ? LocalDate.of(year, month, day) : null;
        }
    }

    public static void createSchema(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS events ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT, event_key TEXT NOT NULL UNIQUE,"
                + "title TEXT NOT NULL CHECK(length(trim(title)) > 0),"
                + "month INTEGER NOT NULL CHECK(month BETWEEN 1 AND 12),"
                + "day INTEGER NOT NULL CHECK(day BETWEEN 1 AND 31),"
                + "year INTEGER NOT NULL CHECK(year = 0 OR year BETWEEN 1 AND 9999),"
                + "yearly INTEGER NOT NULL CHECK(yearly IN (0, 1)),"
                + "reminder INTEGER NOT NULL CHECK(reminder IN (0, 1)),"
                + "calendar_id INTEGER NOT NULL DEFAULT 0 CHECK(calendar_id >= 0),"
                + "calendar_event_id INTEGER NOT NULL DEFAULT 0 CHECK(calendar_event_id >= 0),"
                + "calendar_dirty INTEGER NOT NULL DEFAULT 0 CHECK(calendar_dirty IN (0, 1)),"
                + "CHECK(yearly = 1 OR year > 0), CHECK(calendar_event_id = 0 OR calendar_id > 0))");
    }

    public static List<Event> list(Context context) {
        List<Event> rows = new ArrayList<>();
        try (Cursor cursor = context.getContentResolver().query(URI, COLUMNS, null, null, "_id")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    Event row = read(cursor);
                    if (valid(row)) rows.add(row);
                }
            }
        }
        return rows;
    }

    public static Event get(Context context, long id) {
        return get(context.getContentResolver(), "_id=?", Long.toString(id));
    }

    private static Event get(ContentResolver resolver, String filter, String argument) {
        try (Cursor cursor = resolver.query(URI, COLUMNS, filter, new String[]{argument}, null)) {
            return cursor != null && cursor.moveToFirst() ? read(cursor) : null;
        }
    }

    public static Event save(Context context, Event event) {
        return save(context, event, event.calendarDirty);
    }

    public static Event save(Context context, Event event, boolean calendarDirty) {
        if (!valid(event) || event.id < 0 || event.calendarId < 0 || event.calendarEventId < 0
                || (event.calendarEventId > 0 && event.calendarId == 0)) {
            throw new IllegalArgumentException("Invalid event details");
        }
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put("title", event.title.trim());
        values.put("month", event.month);
        values.put("day", event.day);
        values.put("year", event.year);
        values.put("yearly", event.yearly ? 1 : 0);
        values.put("reminder", event.reminder ? 1 : 0);
        values.put("calendar_id", event.calendarId);
        values.put("calendar_event_id", event.calendarEventId);
        values.put("calendar_dirty", calendarDirty ? 1 : 0);
        String key;
        if (event.id == 0) {
            key = UUID.randomUUID().toString();
            values.put("event_key", key);
            resolver.insert(URI, values);
        } else {
            key = event.key;
            Event old = get(context, event.id);
            if (old == null || !old.key.equals(key)) {
                throw new IllegalStateException("Event is no longer in the working database");
            }
            if (resolver.update(URI, values, "_id=? AND event_key=?", args(event)) != 1) {
                throw new IllegalStateException("Could not save event");
            }
        }
        Event saved = get(resolver, "event_key=?", key);
        if (saved == null) throw new IllegalStateException("Could not read the saved event");
        return saved;
    }

    public static boolean delete(Context context, long id) {
        Event row = get(context, id);
        return row != null && delete(context, row);
    }

    public static boolean delete(Context context, Event event) {
        return context.getContentResolver().delete(URI, "_id=? AND event_key=?", args(event)) == 1;
    }

    public static boolean updateCalendarLink(Context context, long id, long calendarId, long eventId) {
        Event row = get(context, id);
        return row != null && updateCalendarLink(context, row, calendarId, eventId);
    }

    public static boolean updateCalendarLink(Context context, Event event, long calendarId, long eventId) {
        ContentValues values = new ContentValues();
        values.put("calendar_id", calendarId);
        values.put("calendar_event_id", eventId);
        values.put("calendar_dirty", 0);
        return context.getContentResolver().update(URI, values, "_id=? AND event_key=?", args(event)) == 1;
    }

    public static Event cacheCalendar(Context context, Event expected, Event remote) {
        if (!valid(remote) || expected.id != remote.id || expected.calendarId != remote.calendarId
                || remote.calendarEventId <= 0) return expected;
        ContentValues values = new ContentValues();
        values.put("title", remote.title.trim());
        values.put("month", remote.month);
        values.put("day", remote.day);
        values.put("year", remote.year);
        values.put("yearly", remote.yearly ? 1 : 0);
        values.put("calendar_event_id", remote.calendarEventId);
        String selection = "_id=? AND event_key=? AND calendar_dirty=0 AND calendar_id=? AND calendar_event_id=?"
                + " AND title=? AND month=? AND day=? AND year=? AND yearly=?";
        String[] params = {Long.toString(expected.id), expected.key, Long.toString(expected.calendarId),
                Long.toString(expected.calendarEventId), expected.title, Integer.toString(expected.month),
                Integer.toString(expected.day), Integer.toString(expected.year), expected.yearly ? "1" : "0"};
        context.getContentResolver().update(URI, values, selection, params);
        Event current = get(context, expected.id);
        return current != null && expected.key.equals(current.key) ? current : expected;
    }

    public static void refresh(Context context) {
        context.getContentResolver().notifyChange(URI, null, false);
    }

    private static String[] args(Event event) {
        return new String[]{Long.toString(event.id), event.key};
    }

    private static Event read(Cursor row) {
        return new Event(row.getLong(0), row.getString(1), row.getString(2), row.getInt(3), row.getInt(4),
                row.getInt(5), row.getInt(6) != 0, row.getInt(7) != 0, row.getLong(8), row.getLong(9),
                row.getInt(10) != 0);
    }

    private static boolean valid(Event event) {
        if (event.title == null || event.title.trim().isEmpty() || event.year < 0 || event.year > 9999
                || (!event.yearly && event.year == 0)) return false;
        return isValidDate(event.year, event.month, event.day);
    }

    public static boolean isValidDate(int year, int month, int day) {
        try {
            if (year == 0) MonthDay.of(month, day);
            else LocalDate.of(year, month, day);
            return true;
        } catch (java.time.DateTimeException invalid) {
            return false;
        }
    }
}
