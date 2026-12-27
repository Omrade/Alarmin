package com.omrade.alarmin.birthdays;

import android.Manifest;
import android.content.Context;
import android.content.CursorLoader;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Event;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A read-only view of contact event data rows. IDs identify rows, not display names. */
public final class BirthdayContactEvents {
    private static final String[] CONTACT_COLUMNS = {"_id", "contact_id", "lookup", "display_name",
            "data1", "data2", "data3"};
    private static final String[] OUTPUT_COLUMNS = {"_id", "contact_id", "lookup", "display_name",
            "data1", "data2", "data3", "next_millis", "age"};

    private BirthdayContactEvents() {}

    public static Cursor query(Context context) {
        return query(context, false);
    }

    private static Cursor query(Context context, boolean birthdaysOnly) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        MatrixCursor result = new MatrixCursor(OUTPUT_COLUMNS);
        List<ContactEvent> rows = read(context, birthdaysOnly);
        if (rows == null) return result;
        rows.sort(Comparator.comparing((ContactEvent row) -> row.date.nextOnOrAfter(today))
                .thenComparingLong(row -> row.id));
        for (ContactEvent row : rows) {
            long next = row.date.nextOnOrAfter(today).atStartOfDay(zone).toInstant().toEpochMilli();
            result.addRow(new Object[]{row.id, row.contactId, row.lookup, row.name, row.dateText,
                    row.type, row.label, next, row.date.ageOn(today)});
        }
        result.setNotificationUri(context.getContentResolver(), ContactsContract.Data.CONTENT_URI);
        return result;
    }

    static List<ContactEvent> read(Context context, boolean birthdaysOnly) {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) return null;
        String selection = ContactsContract.Data.MIMETYPE + "=?";
        String[] arguments = {Event.CONTENT_ITEM_TYPE};
        if (birthdaysOnly) {
            selection += " AND " + Event.TYPE + "=?";
            arguments = new String[]{Event.CONTENT_ITEM_TYPE, Integer.toString(Event.TYPE_BIRTHDAY)};
        }
        try (Cursor cursor = context.getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                CONTACT_COLUMNS, selection, arguments, null)) {
            if (cursor == null) return null;
            List<ContactEvent> rows = new ArrayList<>();
            while (cursor.moveToNext()) {
                String dateText = cursor.getString(4);
                ContactEventDate date = ContactEventDate.parse(dateText);
                if (date != null) rows.add(new ContactEvent(cursor, dateText, date));
            }
            return rows;
        } catch (SecurityException exception) {
            // Permission may have been revoked since checkSelfPermission.
            return null;
        }
    }

    public static CursorLoader birthdayLoader(Context context) {
        return new CursorLoader(context) {
            private final ForceLoadContentObserver observer = new ForceLoadContentObserver();

            @Override
            public Cursor loadInBackground() {
                Cursor cursor = query(getContext(), true);
                cursor.registerContentObserver(observer);
                return cursor;
            }
        };
    }

    static final class ContactEvent {
        final long id;
        final long contactId;
        final String lookup;
        final String name;
        final String dateText;
        final int type;
        final String label;
        final ContactEventDate date;

        ContactEvent(Cursor cursor, String dateText, ContactEventDate date) {
            id = cursor.getLong(0);
            contactId = cursor.getLong(1);
            lookup = cursor.getString(2);
            name = cursor.getString(3) == null ? "" : cursor.getString(3);
            this.dateText = dateText;
            type = cursor.getInt(5);
            label = cursor.getString(6);
            this.date = date;
        }
    }
}
