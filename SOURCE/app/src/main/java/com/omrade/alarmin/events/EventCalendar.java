package com.omrade.alarmin.events;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;

import java.time.Instant;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Bridges explicitly selected calendars through Android's own provider. */
public final class EventCalendar {
    private static final String SETTINGS = "event_calendar";
    private static final String SELECTED = "selected";
    private static final String ACTIVE = Events.DELETED + "=0";
    private static final String OWNED = Events.CALENDAR_ID + "=? AND " + Events.CUSTOM_APP_PACKAGE
            + "=? AND " + Events.CUSTOM_APP_URI + "=?";
    private static final String OWNED_ROW = ACTIVE + " AND " + OWNED + " AND " + Events._ID + "=?";
    private static final String[] EVENT_COLUMNS = {Events._ID, Events.CALENDAR_ID, Events.TITLE,
            Events.DTSTART, Events.ALL_DAY, Events.RRULE, Events.RDATE, Events.EXDATE, Events.EXRULE,
            Events.ORIGINAL_ID, Events.CUSTOM_APP_PACKAGE, Events.CUSTOM_APP_URI};

    private EventCalendar() {}

    public static final class CalendarOption {
        public final long id;
        public final String title;
        public final boolean writable;

        CalendarOption(long id, String title, boolean writable) {
            this.id = id;
            this.title = title;
            this.writable = writable;
        }
    }

    public static long selectedId(Context context) {
        return context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).getLong(SELECTED, 0);
    }

    public static void select(Context context, long id) {
        if (id < 0 || (id > 0 && calendars(context).stream().noneMatch(calendar -> calendar.id == id))) {
            throw new IllegalStateException("Calendar is not available");
        }
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putLong(SELECTED, id).apply();
    }

    private static boolean canRead(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    public static List<CalendarOption> calendars(Context context) {
        if (!canRead(context)) return Collections.emptyList();
        boolean canWrite = context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR)
                == PackageManager.PERMISSION_GRANTED;
        String[] columns = {Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME,
                Calendars.ACCOUNT_TYPE, Calendars.CALENDAR_ACCESS_LEVEL};
        List<CalendarOption> options = new ArrayList<>();
        try (Cursor rows = context.getContentResolver().query(Calendars.CONTENT_URI, columns,
                Calendars.CALENDAR_ACCESS_LEVEL + ">=?", new String[]{Integer.toString(Calendars.CAL_ACCESS_READ)},
                Calendars.CALENDAR_DISPLAY_NAME)) {
            if (rows == null) return options;
            while (rows.moveToNext()) {
                String name = rows.getString(1);
                String account = rows.getString(2);
                if (account != null && !account.isEmpty() && !"LOCAL".equals(rows.getString(3))) {
                    name = name + " · " + account;
                }
                options.add(new CalendarOption(rows.getLong(0), name,
                        canWrite && rows.getInt(4) >= Calendars.CAL_ACCESS_CONTRIBUTOR));
            }
        } catch (IllegalArgumentException | SecurityException unavailable) {
            return Collections.emptyList();
        }
        return options;
    }

    /** Read only the chosen calendar. Appointment times, series exceptions and complex rules stay in Calendar. */
    public static List<EventStore.Event> listSelected(Context context) {
        long calendar = selectedId(context);
        if (calendar == 0 || !canRead(context)) return Collections.emptyList();
        List<EventStore.Event> events = new ArrayList<>();
        try (Cursor rows = context.getContentResolver().query(Events.CONTENT_URI, EVENT_COLUMNS,
                ACTIVE + " AND " + Events.CALENDAR_ID + "=? AND " + Events.ALL_DAY + "=1",
                new String[]{Long.toString(calendar)}, Events.DTSTART)) {
            if (rows == null) return events;
            while (rows.moveToNext()) {
                EventStore.Event event = fromProvider(context, rows, null);
                if (event != null) events.add(event);
            }
        } catch (IllegalArgumentException | SecurityException unavailable) {
            return Collections.emptyList();
        }
        return events;
    }

    /** Refresh a previously linked row; a missing provider/account never erases the local copy. */
    public static EventStore.Event refreshLinked(Context context, EventStore.Event event) {
        if (event.calendarDirty || event.calendarId == 0 || event.calendarEventId == 0
                || event.calendarId != selectedId(context)
                || !canRead(context)) return event;
        try {
            long ownedId = findOwned(context, event);
            if (ownedId == 0) return event;
            try (Cursor rows = context.getContentResolver().query(Events.CONTENT_URI, EVENT_COLUMNS,
                    OWNED_ROW, ownerArgs(context, event, ownedId), null)) {
                if (rows == null || !rows.moveToFirst()) return event;
                EventStore.Event updated = fromProvider(context, rows, event);
                if (updated != null && (event.calendarEventId != ownedId || event.year != updated.year
                        || event.month != updated.month || event.day != updated.day
                        || event.yearly != updated.yearly || !Objects.equals(event.title, updated.title))) {
                    return EventStore.cacheCalendar(context, event, updated);
                }
            }
        } catch (IllegalArgumentException | IllegalStateException | SecurityException unavailable) {
            return event;
        }
        return event;
    }

    /** Saving a restored or hidden calendar link is not consent to switch the selected calendar. */
    public static void saveLink(Context context, EventStore.Event event, boolean chosenInEditor) {
        if (chosenInEditor) select(context, event.calendarId);
        EventStore.Event mirror = push(context, event);
        if (!EventStore.updateCalendarLink(context, event, mirror.calendarId, mirror.calendarEventId)) {
            throw new IllegalStateException("Local calendar binding changed");
        }
    }

    private static EventStore.Event push(Context context, EventStore.Event event) {
        requireWritable(context, event);
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = values(context, event);
        long existing = findOwned(context, event);
        if (existing == 0) {
            if (event.calendarEventId != 0) throw new IllegalStateException("The linked event is unavailable");
            Uri inserted = resolver.insert(Events.CONTENT_URI, values);
            if (inserted == null) throw new IllegalStateException("Calendar rejected the new event");
            existing = ContentUris.parseId(inserted);
        } else {
            int changed = resolver.update(Events.CONTENT_URI, values, OWNED_ROW,
                    ownerArgs(context, event, existing));
            if (changed != 1) throw new IllegalStateException("The linked event changed while saving");
        }
        return new EventStore.Event(event.id, event.key, event.title, event.month, event.day, event.year,
                event.yearly, event.reminder, event.calendarId, existing);
    }

    public static boolean remove(Context context, EventStore.Event event) {
        requireWritable(context, event);
        long existing = findOwned(context, event);
        if (existing == 0) throw new IllegalStateException("The linked event is unavailable");
        return context.getContentResolver().delete(Events.CONTENT_URI, OWNED_ROW,
                ownerArgs(context, event, existing)) == 1;
    }

    private static void requireWritable(Context context, EventStore.Event event) {
        if (event.id <= 0 || event.key == null || event.key.isEmpty() || event.calendarId <= 0
                || event.calendarId != selectedId(context)
                || calendars(context).stream().noneMatch(calendar -> calendar.id == event.calendarId && calendar.writable)) {
            throw new IllegalStateException("The chosen calendar is not writable");
        }
    }

    private static long findOwned(Context context, EventStore.Event event) {
        try (Cursor rows = context.getContentResolver().query(Events.CONTENT_URI, new String[]{Events._ID},
                ACTIVE + " AND " + OWNED, ownerArgs(context, event), null)) {
            if (rows == null) throw new IllegalStateException("Calendar provider unavailable");
            if (!rows.moveToFirst()) return 0;
            long id = rows.getLong(0);
            if (rows.moveToNext()) throw new IllegalStateException("The calendar contains duplicate links");
            return id;
        }
    }

    private static String[] ownerArgs(Context context, EventStore.Event event) {
        return new String[]{Long.toString(event.calendarId), context.getPackageName(), marker(context, event)};
    }

    private static String[] ownerArgs(Context context, EventStore.Event event, long id) {
        return new String[]{Long.toString(event.calendarId), context.getPackageName(), marker(context, event),
                Long.toString(id)};
    }

    private static String marker(Context context, EventStore.Event event) {
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".event")
                .appendPath(event.key).build().toString();
    }

    private static ContentValues values(Context context, EventStore.Event event) {
        LocalDate anchor;
        if (event.year > 0) {
            anchor = LocalDate.of(event.year, event.month, event.day);
        } else {
            MonthDay monthDay = MonthDay.of(event.month, event.day);
            LocalDate today = LocalDate.now();
            int year = today.getYear();
            while (!monthDay.isValidYear(year) || monthDay.atYear(year).isBefore(today)) year++;
            anchor = monthDay.atYear(year);
        }
        ContentValues values = new ContentValues();
        values.put(Events.CALENDAR_ID, event.calendarId);
        values.put(Events.TITLE, event.title);
        values.put(Events.ALL_DAY, 1);
        values.put(Events.EVENT_TIMEZONE, "UTC");
        values.put(Events.EVENT_END_TIMEZONE, "UTC");
        values.put(Events.DTSTART, utc(anchor));
        if (event.yearly) {
            values.put(Events.RRULE, "FREQ=YEARLY;BYMONTH=" + event.month + ";BYMONTHDAY=" + event.day);
            values.put(Events.DURATION, "P1D");
            values.putNull(Events.DTEND);
        } else {
            values.putNull(Events.RRULE);
            values.putNull(Events.DURATION);
            values.put(Events.DTEND, utc(anchor.plusDays(1)));
        }
        values.put(Events.CUSTOM_APP_PACKAGE, context.getPackageName());
        values.put(Events.CUSTOM_APP_URI, marker(context, event));
        return values;
    }

    private static long utc(LocalDate day) {
        return day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    private static EventStore.Event fromProvider(Context context, Cursor row, EventStore.Event cache) {
        if (row.getInt(4) != 1 || row.isNull(3) || nonempty(row.getString(6)) || nonempty(row.getString(7))
                || nonempty(row.getString(8)) || row.getLong(9) != 0) return null;
        LocalDate day = Instant.ofEpochMilli(row.getLong(3)).atOffset(ZoneOffset.UTC).toLocalDate();
        if (day.getYear() < 1 || day.getYear() > 9999) return null;
        String rule = row.getString(5);
        boolean yearly = nonempty(rule);
        if (yearly && !yearlyRule(rule, day)) return null;
        long id = row.getLong(0);
        String title = row.getString(2);
        if (title == null || title.trim().isEmpty()) return null;
        String key = cache == null ? ownedKey(context, row.getString(10), row.getString(11)) : cache.key;
        return new EventStore.Event(cache == null ? -id : cache.id, key,
                title, day.getMonthValue(), day.getDayOfMonth(),
                cache != null && cache.year == 0 && yearly ? 0 : day.getYear(), yearly,
                cache != null && cache.reminder, row.getLong(1), id);
    }

    private static String ownedKey(Context context, String packageName, String encoded) {
        if (!context.getPackageName().equals(packageName) || encoded == null) return null;
        Uri uri = Uri.parse(encoded);
        if (!"content".equals(uri.getScheme()) || !(context.getPackageName() + ".event").equals(uri.getAuthority())
                || uri.getPathSegments().size() != 1 || uri.getQuery() != null || uri.getFragment() != null) {
            return null;
        }
        String key = uri.getLastPathSegment();
        try {
            return UUID.fromString(key).toString().equals(key) ? key : null;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static boolean nonempty(String value) {
        return value != null && !value.isEmpty();
    }

    private static boolean yearlyRule(String rule, LocalDate day) {
        boolean yearly = false;
        for (String part : rule.toUpperCase(Locale.ROOT).split(";")) {
            if ("FREQ=YEARLY".equals(part)) {
                yearly = true;
            } else if (!part.equals("INTERVAL=1") && !part.equals("BYMONTH=" + day.getMonthValue())
                    && !part.equals("BYMONTHDAY=" + day.getDayOfMonth())) {
                return false;
            }
        }
        return yearly;
    }
}
