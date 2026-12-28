package com.omrade.alarmin.events;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Event;
import android.util.Log;

import com.omrade.alarmin.R;
import com.omrade.alarmin.birthdays.BirthdayContactEvents;
import com.omrade.alarmin.birthdays.ContactEventDate;
import com.omrade.alarmin.birthdays.EventReminders;

import java.text.Collator;
import java.time.LocalDate;
import java.time.Period;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One snapshot for both screens. External dates are read-only and never enter the local database. */
public final class EventRows {
    private EventRows() {}

    public static final class Row {
        public final String key;
        public final String title;
        public final LocalDate date;
        public final LocalDate originalDate;
        public final int age;
        public final long daysUntil;
        public final EventStore.Event record;
        public final Uri source;
        public final int originLabel;
        public final int reminderLabel;
        public final String note;
        public final boolean editable;
        public final boolean calendarLinked;

        private Row(String key, String title, LocalDate date, LocalDate originalDate, int age,
                LocalDate today, EventStore.Event record, Uri source, Context context,
                int originLabel, int reminderLabel, boolean linked) {
            this.key = key;
            this.title = title;
            this.date = date;
            this.originalDate = originalDate;
            this.age = age;
            this.daysUntil = ChronoUnit.DAYS.between(today, date);
            this.record = record;
            this.source = source;
            this.originLabel = originLabel;
            this.reminderLabel = reminderLabel;
            // Keep the combined description for Classic and the read-only detail dialog.
            this.note = context.getString(originLabel) + " · " + context.getString(reminderLabel);
            this.editable = record != null && record.id > 0;
            this.calendarLinked = linked;
        }
    }

    public static List<Row> list(Context context) {
        LocalDate today = LocalDate.now();
        int enabled = EventReminders.statusLabel(context);
        List<Row> rows = new ArrayList<>();
        List<EventStore.Event> calendar;
        try {
            calendar = EventCalendar.listSelected(context);
        } catch (RuntimeException unavailable) {
            calendar = java.util.Collections.emptyList();
        }
        // Provider IDs may be reused on another phone. Only suppress a matching package + UUID.
        Set<String> owned = new HashSet<>();
        for (EventStore.Event external : calendar) {
            if (external.key != null) owned.add(binding(external));
        }
        boolean changed = false;
        Set<String> links = new HashSet<>();
        for (EventStore.Event local : EventStore.list(context)) {
            boolean linked = local.calendarId > 0 && owned.contains(binding(local));
            EventStore.Event event = linked ? EventCalendar.refreshLinked(context, local) : local;
            if (linked) links.add(binding(event));
            if (event != local && event.reminder) changed = true;
            rows.add(ofEvent(context, event, today, linked, enabled));
        }
        if (changed) {
            try {
                EventReminders.updateAll(context);
            } catch (RuntimeException unavailable) {
                Log.w("AlarminEvents", "Could not reschedule updated calendar events");
            }
        }
        for (EventStore.Event external : calendar) {
            if (external.key == null || !links.contains(binding(external))) {
                rows.add(ofEvent(context, external, today, false, enabled));
            }
        }
        try (Cursor contacts = BirthdayContactEvents.query(context)) {
            while (contacts != null && contacts.moveToNext()) {
                Row contact = contactRow(context, contacts, today, enabled);
                if (contact != null) rows.add(contact);
            }
        } catch (RuntimeException unavailable) {
            Log.w("AlarminEvents", "Could not read contact dates");
        }
        Collator order = Collator.getInstance(context.getResources().getConfiguration().getLocales().get(0));
        rows.sort(Comparator.comparing((Row row) -> row.daysUntil < 0)
                .thenComparing(row -> row.date)
                .thenComparing(row -> row.title, order)
                .thenComparing(row -> row.key));
        return rows;
    }

    private static String binding(EventStore.Event event) {
        return event.calendarId + ":" + event.key;
    }

    private static Row ofEvent(Context context, EventStore.Event event, LocalDate today,
            boolean linked, int enabled) {
        LocalDate next = EventDates.next(event, today);
        LocalDate original = event.originalDate();
        int years = event.yearly && original != null && !today.isBefore(original)
                ? Period.between(original, today).getYears() : -1;
        boolean local = event.id > 0;
        int storage;
        if (!local) storage = R.string.event_calendar_read_only;
        else if (event.calendarId == 0) storage = R.string.event_storage_local;
        else if (event.calendarDirty) storage = R.string.event_origin_pending;
        else storage = linked ? R.string.event_origin_linked : R.string.event_origin_saved;
        int reminder = !local ? R.string.event_reminder_external
                : next == null ? R.string.event_reminder_expired
                : event.reminder ? enabled : R.string.event_reminder_off;
        Uri source = local ? null : ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.calendarEventId);
        return new Row(local ? "local:" + event.key : "calendar:" + event.calendarEventId, event.title,
                next == null ? original : next, original, years, today, event, source,
                context, storage, reminder, linked);
    }

    private static Row contactRow(Context context, Cursor cursor, LocalDate today, int enabled) {
        ContactEventDate date = ContactEventDate.parse(cursor.getString(cursor.getColumnIndexOrThrow("data1")));
        if (date == null) return null;
        long id = cursor.getLong(cursor.getColumnIndexOrThrow("contact_id"));
        String lookup = cursor.getString(cursor.getColumnIndexOrThrow("lookup"));
        Uri uri = lookup == null ? null : ContactsContract.Contacts.getLookupUri(id, lookup);
        if (uri == null) uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id);
        int type = cursor.getInt(cursor.getColumnIndexOrThrow("data2"));
        String label = cursor.getString(cursor.getColumnIndexOrThrow("data3"));
        boolean birthday = type == Event.TYPE_BIRTHDAY;
        boolean anniversary = type == Event.TYPE_ANNIVERSARY;
        if (anniversary) label = context.getString(R.string.event_contact_anniversary);
        else if (type == Event.TYPE_OTHER || label == null || label.trim().isEmpty()) {
            label = context.getString(R.string.event_contact_other);
        }
        String title = cursor.getString(cursor.getColumnIndexOrThrow("display_name"));
        if (title == null || title.trim().isEmpty()) title = context.getString(R.string.event_origin_contact);
        if (!birthday) title += " · " + label;
        int age = birthday || anniversary ? date.ageOn(today) : -1;
        return new Row("contact:" + cursor.getLong(cursor.getColumnIndexOrThrow("_id")), title,
                date.nextOnOrAfter(today), date.originalDate(), age, today, null, uri, context,
                birthday ? R.string.event_origin_birthday : R.string.event_origin_contact,
                birthday ? enabled : R.string.event_reminder_external, false);
    }
}
