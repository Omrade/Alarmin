package com.omrade.alarmin.events;

import com.omrade.alarmin.R;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.text.format.DateFormat;
import android.util.Log;
import android.widget.Toast;

import com.omrade.alarmin.birthdays.BirthdayReceiver;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.LongConsumer;

final class EventUi {
    private EventUi() {}

    static int resource(Context context, String type, String name) {
        return context.getResources().getIdentifier(name, type, context.getPackageName());
    }

    static String text(Context context, String name) {
        return context.getString(resource(context, "string", name));
    }

    static void message(Activity activity, String name) {
        Toast.makeText(activity, text(activity, name), Toast.LENGTH_LONG).show();
    }

    static boolean permitted(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean calendarReadable(Context context) {
        return permitted(context, Manifest.permission.READ_CALENDAR);
    }

    static boolean calendarWritable(Context context) {
        return calendarReadable(context) && permitted(context, Manifest.permission.WRITE_CALENDAR);
    }

    static String format(LocalDate date, boolean withYear) {
        Locale locale = Locale.getDefault();
        String pattern = DateFormat.getBestDateTimePattern(locale, withYear ? "yMMMd" : "MMMd");
        return DateTimeFormatter.ofPattern(pattern, locale).format(date);
    }

    static void chooseCalendar(Activity screen, boolean requireWritable, boolean allowNone, LongConsumer select) {
        List<EventCalendar.CalendarOption> possible = EventCalendar.calendars(screen);
        List<EventCalendar.CalendarOption> available = new ArrayList<>();
        for (EventCalendar.CalendarOption entry : possible) {
            if (!requireWritable || entry.writable) available.add(entry);
        }
        if (available.isEmpty() && (!allowNone || EventCalendar.selectedId(screen) == 0)) {
            message(screen, "event_calendar_empty");
            return;
        }
        CharSequence[] names = new CharSequence[available.size() + (allowNone ? 1 : 0)];
        for (int i = 0; i < available.size(); i++) names[i] = available.get(i).title;
        if (allowNone) names[available.size()] = text(screen, "event_calendar_disable");
        new AlertDialog.Builder(screen)
                .setTitle(text(screen, "event_calendar_choose"))
                .setItems(names, (dialog, position) -> select.accept(position == available.size() ? 0 : available.get(position).id))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    static void changed(Context context) {
        EventStore.refresh(context);
        try {
            BirthdayReceiver.updateAll(context);
        } catch (RuntimeException exception) {
            Log.w("AlarmiusEvents", "Could not recalculate event reminders", exception);
        }
    }
}
