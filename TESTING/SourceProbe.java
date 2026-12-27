package com.omrade.alarmin.qa;

import android.Manifest;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Build;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Event;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/** No real provider lookups, permission changes, account access, calendar selection or persisted files. */
public final class SourceProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String[] CONTACT = {"_id", "contact_id", "lookup", "display_name", "data1", "data2", "data3"};
    private static final Uri LOCAL = Uri.parse("content://" + APP + ".DatabaseProvider/custom/events");
    private static final Uri OPTIONS = Uri.parse("content://" + APP + ".DatabaseProvider/custom/settings");
    private static final LocalDate LEAP = LocalDate.of(2028, 2, 29);

    /** Only the app resources/class loader are needed from the base context. */
    private static final class Sandbox extends ContextWrapper {
        private ContentResolver synthetic;
        boolean contacts, calendar, write;
        long selected = 7L;
        Sandbox(Context app) { super(app); }
        @Override public Context getApplicationContext() { return this; }
        @Override public ContentResolver getContentResolver() {
            if (synthetic == null) throw new AssertionError("Unexpected provider access in cursor-only tests");
            return synthetic;
        }
        @Override public int checkSelfPermission(String permission) {
            boolean granted = synthetic != null && (contacts && Manifest.permission.READ_CONTACTS.equals(permission)
                    || calendar && Manifest.permission.READ_CALENDAR.equals(permission)
                    || write && Manifest.permission.WRITE_CALENDAR.equals(permission));
            return granted ? PackageManager.PERMISSION_GRANTED : PackageManager.PERMISSION_DENIED;
        }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            check("event_calendar".equals(name), "Unexpected preferences");
            return (SharedPreferences) Proxy.newProxyInstance(getClassLoader(),
                    new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> {
                        if ("getLong".equals(method.getName()) && "selected".equals(args[0])) return selected;
                        throw new AssertionError("Unexpected preference operation");
                    });
        }
    }

    /** Unregistered provider with a strict URI allowlist. SQL selection is applied by in-memory SQLite. */
    private static final class Memory extends ContentProvider {
        final SQLiteDatabase db;
        int contactsRead, calendarRead;
        Memory(SQLiteDatabase db) {
            this.db = db;
            db.execSQL("CREATE TABLE calendars (_id INTEGER PRIMARY KEY, " + Calendars.CALENDAR_DISPLAY_NAME
                    + " TEXT, account_name TEXT, account_type TEXT, " + Calendars.CALENDAR_ACCESS_LEVEL + " INTEGER)");
            db.execSQL("INSERT INTO calendars VALUES(7,'QA A','QA','LOCAL',"
                    + Calendars.CAL_ACCESS_CONTRIBUTOR + "),(8,'QA B','QA','LOCAL'," + Calendars.CAL_ACCESS_READ + ")");
            db.execSQL("CREATE TABLE appointments (_id INTEGER PRIMARY KEY, calendar_id INTEGER, title TEXT, "
                    + "dtstart INTEGER, dtend INTEGER, allDay INTEGER, rrule TEXT, rdate TEXT, exdate TEXT, "
                    + "exrule TEXT, original_id INTEGER, customAppPackage TEXT, customAppUri TEXT, duration TEXT, "
                    + "eventTimezone TEXT, eventEndTimezone TEXT, deleted INTEGER DEFAULT 0)");
            db.execSQL("CREATE TABLE dates (_id INTEGER PRIMARY KEY, contact_id INTEGER, lookup TEXT, "
                    + "display_name TEXT, data1 TEXT, data2 INTEGER, data3 TEXT, mimetype TEXT)");
            for (int i = 1; i <= 4; i++) {
                db.execSQL("INSERT INTO dates VALUES(?,?,?,?,?,?,?,?)", new Object[]{i, 55, "qa", "QA",
                        i == 3 ? "--02-31" : "--02-29", i == 2 ? Event.TYPE_ANNIVERSARY : Event.TYPE_BIRTHDAY,
                        null, i == 4 ? "invalid" : Event.CONTENT_ITEM_TYPE});
            }
        }
        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return null; }

        private String writable(Uri uri) {
            if (Events.CONTENT_URI.equals(uri)) return "appointments";
            if (LOCAL.equals(uri)) return "events";
            throw new AssertionError("Unexpected provider write");
        }

        @Override public Cursor query(Uri uri, String[] columns, String filter, String[] args, String order) {
            if (OPTIONS.equals(uri)) {
                MatrixCursor cursor = new MatrixCursor(columns);
                cursor.addRow(new Object[]{0, 660, 0, 0, 0, 0});
                return cursor;
            }
            String table;
            if (ContactsContract.Data.CONTENT_URI.equals(uri)) {
                contactsRead++;
                table = "dates";
            } else if (LOCAL.equals(uri)) {
                table = "events";
            } else {
                calendarRead++;
                table = Calendars.CONTENT_URI.equals(uri) ? "calendars" : writable(uri);
            }
            return db.query(table, columns, filter, args, null, null, order);
        }

        @Override public Uri insert(Uri uri, ContentValues values) {
            return ContentUris.withAppendedId(uri, db.insertOrThrow(writable(uri), null, values));
        }
        @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
            return db.update(writable(uri), values, where, args);
        }
        @Override public int delete(Uri uri, String where, String[] args) {
            return db.delete(writable(uri), where, args);
        }
    }

    private final Sandbox context;
    private final Class<?> calendar, contacts, rows, store, event;

    private SourceProbe(Context app) throws Exception {
        check(APP.equals(app.getPackageName()), "Expected Alarmin target context");
        context = new Sandbox(app);
        calendar = load("events.EventCalendar");
        contacts = load("birthdays.BirthdayContactEvents");
        rows = load("events.EventRows");
        store = load("events.EventStore");
        event = load("events.EventStore$Event");
    }

    private Class<?> load(String name) throws Exception {
        return Class.forName(APP + "." + name, true, context.getClassLoader());
    }

    private static void check(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }

    private static Method method(Class<?> cls, String name, Class<?>... types) throws Exception {
        Method method = cls.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }

    private static Object field(Object row, String name) throws Exception {
        return row.getClass().getField(name).get(row);
    }

    private Object call(Class<?> cls, String name) throws Exception {
        return method(cls, name, Context.class).invoke(null, context);
    }

    private Object apply(Class<?> cls, String name, Object item) throws Exception {
        return method(cls, name, Context.class, event).invoke(null, context, item);
    }

    private Object candidate(long id, String key, String title, long calendarId, long remote) throws Exception {
        return event.getConstructor(long.class, String.class, String.class, int.class, int.class, int.class,
                boolean.class, boolean.class, long.class, long.class)
                .newInstance(id, key, title, 2, 29, 0, true, false, calendarId, remote);
    }

    private void cursorCases() throws Exception {
        // With contact access denied query() returns an empty cursor before registering any observer.
        try (Cursor denied = (Cursor) call(contacts, "query")) {
            check(denied.getCount() == 0, "Contact access denial");
        }
        check(((List<?>) call(calendar, "listSelected")).isEmpty(), "Calendar access denial");
        Method convert = method(rows, "contactRow", Context.class, Cursor.class, LocalDate.class, int.class);
        int note = context.getResources().getIdentifier("event_reminder_off", "string", APP);
        try (MatrixCursor cursor = new MatrixCursor(CONTACT)) {
            cursor.addRow(new Object[]{1, 21, "qa", "QA", "--0229", Event.TYPE_BIRTHDAY, null});
            cursor.addRow(new Object[]{2, 21, null, "QA", "2000-02-29T23:59:00-03:00", Event.TYPE_ANNIVERSARY, null});
            cursor.addRow(new Object[]{3, 21, null, "QA", "2023-02-29", Event.TYPE_OTHER, null});
            LocalDate today = LocalDate.of(2027, 6, 1);
            check(cursor.moveToFirst(), "Contact fixture");
            Object birthday = convert.invoke(null, context, cursor, today, note);
            check(LEAP.equals(field(birthday, "date")) && field(birthday, "originalDate") == null
                    && Integer.valueOf(-1).equals(field(birthday, "age"))
                    && Boolean.FALSE.equals(field(birthday, "editable")), "Yearless leap birthday");
            cursor.moveToNext();
            Object anniversary = convert.invoke(null, context, cursor, today, note);
            check(LEAP.equals(field(anniversary, "date")) && Integer.valueOf(27).equals(field(anniversary, "age"))
                    && !field(anniversary, "key").equals(field(birthday, "key")), "Civil anniversary and row identity");
            cursor.moveToNext();
            check(convert.invoke(null, context, cursor, today, note) == null, "Invalid birthday accepted");
        }

        String key = UUID.randomUUID().toString();
        Object local = candidate(1, key, "QA", 7, 0);
        ContentValues data = (ContentValues) apply(calendar, "values", local);
        String rule = "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=29";
        check(rule.equals(data.getAsString(Events.RRULE)) && "P1D".equals(data.getAsString(Events.DURATION))
                && "UTC".equals(data.getAsString(Events.EVENT_TIMEZONE)), "Yearly event payload");
        Method read = method(calendar, "fromProvider", Context.class, Cursor.class, event);
        var columns = calendar.getDeclaredField("EVENT_COLUMNS");
        columns.setAccessible(true);
        try (MatrixCursor cursor = new MatrixCursor((String[]) columns.get(null))) {
            for (String recurrence : new String[]{rule, null, "FREQ=WEEKLY", "FREQ=YEARLY;INTERVAL=2"}) {
                cursor.addRow(new Object[]{99, 7, "QA", LEAP.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
                        1, recurrence, null, null, null, null, APP, data.getAsString(Events.CUSTOM_APP_URI)});
            }
            cursor.moveToFirst();
            Object parsed = read.invoke(null, context, cursor, null);
            check(key.equals(field(parsed, "key")) && Long.valueOf(-99).equals(field(parsed, "id"))
                    && Integer.valueOf(0).equals(field(read.invoke(null, context, cursor, local), "year")),
                    "Owner marker or hidden year was lost");
            cursor.moveToNext();
            check(Boolean.FALSE.equals(field(read.invoke(null, context, cursor, null), "yearly")), "Single event");
            while (cursor.moveToNext()) check(read.invoke(null, context, cursor, null) == null, "Complex rule accepted");
        }
    }

    private void providers() throws Exception {
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            method(store, "createSchema", SQLiteDatabase.class).invoke(null, db);
            Memory memory = new Memory(db);
            ProviderInfo info = new ProviderInfo();
            info.authority = APP + ".qa.memory";
            memory.attachInfo(context, info);
            context.synthetic = ContentResolver.wrap(memory);

            // read() covers the app query and filtering without query()'s system observer registration.
            Method read = method(contacts, "read", Context.class, boolean.class);
            context.contacts = true;
            check(((List<?>) read.invoke(null, context, false)).size() == 2, "Contact filtering");
            check(((List<?>) read.invoke(null, context, true)).size() == 1, "Birthdays only");
            context.contacts = false;
            check(read.invoke(null, context, false) == null && memory.contactsRead == 2, "Contact denial queried data");

            context.calendar = context.write = true;
            List<?> choices = (List<?>) call(calendar, "calendars");
            check(choices.size() == 2 && Boolean.TRUE.equals(field(choices.get(0), "writable"))
                    && Boolean.FALSE.equals(field(choices.get(1), "writable")), "Read-only calendar");
            Object local = apply(store, "save", candidate(0, null, "QA local", 7, 0));
            String key = (String) field(local, "key");
            long id = (Long) field(local, "id");
            Method saveLink = method(calendar, "saveLink", Context.class, event, boolean.class);
            Method get = method(store, "get", Context.class, long.class);
            saveLink.invoke(null, context, local, false);
            Object linked = get.invoke(null, context, id);
            long remote = (Long) field(linked, "calendarEventId");
            check(remote > 0 && Boolean.FALSE.equals(field(linked, "calendarDirty")), "Local link");
            saveLink.invoke(null, context, candidate(id, key, "QA renamed", 7, remote), false);
            Object renamed = get.invoke(null, context, id);
            check(Long.valueOf(remote).equals(field(renamed, "calendarEventId")), "Update duplicated link");
            for (int i = 0; i < 6; i++) {
                ContentValues v = (ContentValues) apply(calendar, "values", linked);
                v.put(Events.CUSTOM_APP_PACKAGE, "qa.unrelated");
                v.put(Events.TITLE, "QA external " + i);
                if (i == 1) v.put(Events.CALENDAR_ID, 8);
                if (i == 2) v.put(Events.ALL_DAY, 0);
                if (i == 3) v.put(Events.DELETED, 1);
                if (i == 4) v.put(Events.RRULE, "FREQ=WEEKLY");
                if (i == 5) v.put(Events.EXDATE, "20280229");
                memory.insert(Events.CONTENT_URI, v);
            }
            List<?> merged = (List<?>) call(rows, "list");
            check(merged.size() == 2, "Calendar filter or local duplicate");
            for (Object row : merged) {
                boolean own = (Boolean) field(row, "editable");
                check((own ? "QA renamed" : "QA external 0").equals(field(row, "title"))
                        && Boolean.valueOf(own).equals(field(row, "calendarLinked")), "Ownership or cache refresh");
            }
            for (boolean selected : new boolean[]{true, false}) {
                context.write = !selected;
                context.selected = selected ? 7L : 8L;
                try {
                    apply(calendar, "remove", linked);
                    throw new AssertionError("Write denial or selected calendar ignored");
                } catch (InvocationTargetException denied) {
                    if (!(denied.getCause() instanceof IllegalStateException)) throw denied;
                }
            }
            context.selected = 7L;
            context.write = true;
            check((Boolean) apply(calendar, "remove", linked), "Owned removal failed");
            List<?> external = (List<?>) call(calendar, "listSelected");
            check(external.size() == 1 && "QA external 0".equals(field(external.get(0), "title")),
                    "Unrelated event affected");
            int before = memory.calendarRead;
            context.calendar = false;
            List<?> fallback = (List<?>) call(rows, "list");
            check(fallback.size() == 1 && "QA renamed".equals(field(fallback.get(0), "title"))
                    && Boolean.FALSE.equals(field(fallback.get(0), "calendarLinked"))
                    && memory.calendarRead == before && memory.contactsRead == 2, "Offline cached record");
        } finally {
            context.synthetic = null;
        }
    }

    public static String run(Context app) throws Exception {
        SourceProbe test = new SourceProbe(app);
        test.cursorCases();
        String result = "PASS synthetic contact/calendar cursors, leap dates, recurrence rules, denied access";
        if (Build.VERSION.SDK_INT >= 29) {
            test.providers();
            result += ", in-memory provider queries, linking, ownership, updates, removal and offline cache";
        } else {
            result += ", provider exercise skipped below API 29";
        }
        Log.i("AlarminProbe", result);
        return result;
    }
}
