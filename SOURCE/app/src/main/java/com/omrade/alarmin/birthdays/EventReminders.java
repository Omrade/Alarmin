package com.omrade.alarmin.birthdays;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.UserManager;
import android.preference.PreferenceManager;
import android.provider.ContactsContract;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import com.omrade.alarmin.Misc;
import com.omrade.alarmin.R;
import com.omrade.alarmin.events.EventCalendar;
import com.omrade.alarmin.events.EventDates;
import com.omrade.alarmin.events.EventStore;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Schedules all enabled event reminders using the original BirthdayReceiver alarm and settings. */
public final class EventReminders {
    private static final String LOG = "AlarminEvents";
    private static final String ALERT = "com.omrade.alarmin.BIRTHDAY_ALERT";
    private static final String CONTACT_TAG = "contact-event:";
    private static final String LOCAL_TAG = "alarmin-event:";
    private static final String DATE_EXTRA = "event_date_rule";
    private static final String DELIVERY_EXTRA = "event_delivery_day";
    private static final String CONTACT_HISTORY = "brithdays_call_date";
    private static final int NOTICE_ID = 30;
    private static final int BIRTHDAY = com.omrade.alarmin.R.string.birthday;

    private EventReminders() {}

    /** Check the same settings and channel as delivery without creating a channel when merely browsing. */
    public static int statusLabel(Context context) {
        try {
            Settings settings = Settings.read(context);
            if (!settings.enabled) return R.string.event_reminder_global_off;
            return allowed(context.getSystemService(NotificationManager.class), settings)
                    ? R.string.event_reminder_on : R.string.event_reminder_blocked;
        } catch (RuntimeException unavailable) {
            return R.string.event_reminder_unknown;
        }
    }

    private static boolean allowed(NotificationManager manager, Settings settings) {
        if (manager == null || !manager.areNotificationsEnabled()) return false;
        String id = ReminderNotifications.channelId(false, settings.sound, settings.vibrate);
        NotificationChannel channel = manager.getNotificationChannel(id);
        return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    public static synchronized void onAlarm(Context context) {
        updateAll(context);
    }

    public static synchronized void updateAll(Context context) {
        UserManager users = context.getSystemService(UserManager.class);
        if (users != null && !users.isUserUnlocked()) return;

        NotificationManager notices = context.getSystemService(NotificationManager.class);
        PendingIntent operation = PendingIntent.getBroadcast(context, 0,
                new Intent(ALERT).setClass(context, BirthdayReceiver.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Settings settings = Settings.read(context);
        Map<String, Reminder> active = new HashMap<>();
        if (!settings.enabled) {
            cancelObsolete(notices, active);
            schedule(context, operation, 0);
            return;
        }

        ZonedDateTime now = ZonedDateTime.now();
        LocalDate today = now.toLocalDate();
        ZoneId zone = now.getZone();
        LocalTime time = LocalTime.ofSecondOfDay(settings.minutes * 60L);
        boolean timeReached = !now.isBefore(today.atTime(time).atZone(zone));
        LocalDate from = timeReached ? today.plusDays(1) : today;
        LocalDate next = null;
        BirthdayBuilder presenter = new BirthdayBuilder(context);
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED) {
            // Contacts can sync while Alarmin is closed, so keep the original daily check.
            next = from;
            List<BirthdayContactEvents.ContactEvent> contacts = BirthdayContactEvents.read(context, true);
            if (contacts != null) {
                for (BirthdayContactEvents.ContactEvent contact : contacts) {
                    Reminder reminder = Reminder.forContact(context, presenter, contact, today);
                    active.put(reminder.tag, reminder);
                }
            }
        }

        Set<String> calendarRows = new HashSet<>();
        for (EventStore.Event cached : EventStore.list(context)) {
            if (!cached.reminder) continue;
            boolean linked = cached.calendarEventId > 0;
            if (linked && !calendarRows.add(cached.calendarId + "/" + cached.calendarEventId)) continue;
            EventStore.Event event = linked ? EventCalendar.refreshLinked(context, cached) : cached;
            Reminder reminder = Reminder.forEvent(presenter, event, today);
            active.put(reminder.tag, reminder);
            LocalDate candidate = EventReminderPlan.firstDeliveryDay(EventDates.next(event, from),
                    from, settings.leadDays, settings.everyDay);
            if (candidate != null && (next == null || candidate.isBefore(next))) next = candidate;
        }

        schedule(context, operation, next == null ? 0
                : next.atTime(time).atZone(zone).toInstant().toEpochMilli());
        Map<String, Long> visible = cancelObsolete(notices, active);
        if (timeReached && allowed(notices, settings)) {
            postDue(context, notices, active, visible, settings, today, zone);
        }
    }

    private static void schedule(Context context, PendingIntent operation, long epoch) {
        if (epoch == 0) {
            Misc.cancelTimer(context, operation, BirthdayReceiver.class);
        } else {
            Misc.setTimer(context, epoch, operation, BirthdayReceiver.class, "event reminder");
        }
    }

    private static Map<String, Long> cancelObsolete(NotificationManager manager, Map<String, Reminder> active) {
        Map<String, Long> visible = new HashMap<>();
        for (StatusBarNotification item : manager.getActiveNotifications()) {
            String tag = item.getTag();
            if (item.getId() != NOTICE_ID || tag == null
                    || !(tag.startsWith(CONTACT_TAG) || tag.startsWith(LOCAL_TAG))) continue;
            Reminder reminder = active.get(tag);
            Notification notice = item.getNotification();
            if (reminder == null || !reminder.dateRule.equals(notice.extras.getString(DATE_EXTRA))
                    || !reminder.title.contentEquals(notice.extras.getCharSequence(Notification.EXTRA_TITLE, ""))) {
                manager.cancel(tag, NOTICE_ID);
            } else {
                visible.put(tag, notice.extras.getLong(DELIVERY_EXTRA, Long.MIN_VALUE));
            }
        }
        return visible;
    }

    private static void postDue(Context context, NotificationManager notices,
            Map<String, Reminder> active, Map<String, Long> visible, Settings settings, LocalDate today, ZoneId zone) {
        SharedPreferences history = context.getSharedPreferences("event_reminders", Context.MODE_PRIVATE);
        String oldDate = PreferenceManager.getDefaultSharedPreferences(context)
                .getString(CONTACT_HISTORY, "");
        List<Reminder> due = new ArrayList<>();
        for (Reminder reminder : active.values()) {
            if (reminder.contactUri != null && today.toString().equals(oldDate)) continue;
            if (EventReminderPlan.dueOn(reminder.occurrence, today, settings.leadDays, settings.everyDay)) {
                due.add(reminder);
            }
        }
        due.sort((first, second) -> {
            int date = first.occurrence.compareTo(second.occurrence);
            return date != 0 ? date : first.tag.compareTo(second.tag);
        });

        long todayNumber = today.toEpochDay();
        SharedPreferences.Editor updates = history.edit();
        for (Map.Entry<String, ?> item : history.getAll().entrySet()) {
            if (item.getValue() instanceof Long && (Long) item.getValue() < todayNumber - 8) {
                updates.remove(item.getKey());
            }
        }
        for (Reminder reminder : due) {
            String key = reminder.tag + "/" + reminder.occurrence;
            if (history.getLong(key, Long.MIN_VALUE) >= todayNumber) continue;
            try {
                Long postedOn = visible.get(reminder.tag);
                if (postedOn == null || postedOn != todayNumber) {
                    if (postedOn != null) {
                        // Publish the next day's reminder as a new alert even if yesterday's is still visible.
                        notices.cancel(reminder.tag, NOTICE_ID);
                    }
                    notices.notify(reminder.tag, NOTICE_ID, reminder.notification(context, settings, zone, todayNumber));
                }
                updates.putLong(key, todayNumber);
            } catch (SecurityException exception) {
                Log.w(LOG, "Event notification permission changed");
            }
        }
        updates.apply();
    }

    private static final class Settings {
        private static final Uri URI =
                Uri.parse("content://com.omrade.alarmin.DatabaseProvider/custom/settings");
        private static final String[] COLUMNS = {"birthdays_notify_enabled", "birthdays_notify_time_minutes",
                "birthdays_notify_sound_flag", "birthdays_notify_vibrate_flag",
                "birthdays_notify_before_days", "birthdays_notify_before_days_everyday"};
        boolean enabled = true;
        int minutes = 660;
        boolean sound = true;
        boolean vibrate = true;
        int leadDays;
        boolean everyDay = true;

        static Settings read(Context context) {
            Settings result = new Settings();
            try (Cursor cursor = context.getContentResolver().query(URI, COLUMNS, "_id=1", null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    result.enabled = cursor.getInt(0) != 0;
                    result.minutes = Math.max(0, Math.min(1439, cursor.getInt(1)));
                    result.sound = cursor.getInt(2) != 0;
                    result.vibrate = cursor.getInt(3) != 0;
                    result.leadDays = Math.max(0, Math.min(31, cursor.getInt(4)));
                    result.everyDay = cursor.getInt(5) != 0;
                }
            }
            return result;
        }
    }

    private static final class Reminder {
        final String tag;
        final String title;
        final String dateRule;
        final String detail;
        final LocalDate occurrence;
        final Uri contactUri;

        Reminder(String tag, String title, String dateRule, String detail,
                LocalDate occurrence, Uri contactUri) {
            this.tag = tag;
            this.title = title;
            this.dateRule = dateRule;
            this.detail = detail;
            this.occurrence = occurrence;
            this.contactUri = contactUri;
        }

        static Reminder forContact(Context context, BirthdayBuilder presenter,
                BirthdayContactEvents.ContactEvent contact, LocalDate today) {
            Uri uri = contact.lookup == null ? null : ContactsContract.Contacts.getLookupUri(contact.contactId, contact.lookup);
            if (uri == null) uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contact.contactId);
            presenter.setDate(contact.date, today);
            return new Reminder(CONTACT_TAG + contact.id, contact.name.isEmpty() ? context.getString(BIRTHDAY)
                    : contact.name, contact.dateText, presenter.getNotifyText(), contact.date.nextOnOrAfter(today), uri);
        }

        static Reminder forEvent(BirthdayBuilder presenter, EventStore.Event event, LocalDate today) {
            LocalDate occurrence = EventDates.next(event, today);
            String dateRule = event.year + "-" + event.month + "-" + event.day + "/" + event.yearly;
            String detail = "";
            if (occurrence != null) {
                // A yearless event renders only its month/day using the app locale.
                presenter.setDate(ContactEventDate.parse(event.year == 0
                        ? java.time.MonthDay.from(occurrence).toString() : occurrence.toString()), today);
                detail = presenter.getNotifyText();
            }
            return new Reminder(LOCAL_TAG + event.key, event.title, dateRule, detail, occurrence, null);
        }

        Notification notification(Context context, Settings settings, ZoneId zone, long deliveryDay) {
            Intent open = contactUri == null
                    ? com.omrade.alarmin.RouterActivity.intent(context, 2)
                    : new Intent(Intent.ACTION_VIEW, contactUri);
            Bundle extras = new Bundle();
            extras.putString(DATE_EXTRA, dateRule);
            extras.putLong(DELIVERY_EXTRA, deliveryDay);
            Notification.Builder builder = BirthdayReceiver.createNotifyBuilder(context, settings.sound, settings.vibrate)
                    .setContentTitle(title).setContentText(detail).setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setWhen(occurrence.atStartOfDay(zone).toInstant().toEpochMilli()).addExtras(extras)
                    .setOnlyAlertOnce(true);
            if (contactUri != null) builder.setTicker(context.getString(BIRTHDAY) + ": " + title);
            if (open != null) {
                builder.setContentIntent(PendingIntent.getActivity(context, NOTICE_ID, open,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            }
            return builder.build();
        }
    }
}
