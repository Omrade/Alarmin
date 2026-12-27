package com.omrade.alarmin.birthdays;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.provider.Settings;

import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;

/** A channel's sound and vibration are immutable once Android creates it. */
public final class ReminderNotifications {
    private ReminderNotifications() {}

    public static String channelId(boolean task, boolean sound, boolean vibrate) {
        return (task ? "task" : "event") + (sound ? "_audio" : "_silent")
                + (vibrate ? "_vibration" : "");
    }

    public static Notification.Builder create(Context context, boolean task, boolean sound, boolean vibrate) {
        String channelId = channelId(task, sound, vibrate);
        String title = context.getString(task ? R.string.tasks : R.string.events_title)
                + " · " + context.getString(sound
                        ? vibrate ? R.string.db_sound_and_vibrate : R.string.db_sound
                        : vibrate ? R.string.db_vibrate : R.string.db_quiet);
        NotificationChannel channel = new NotificationChannel(channelId, title,
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setSound(sound ? Settings.System.DEFAULT_NOTIFICATION_URI : null,
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build());
        channel.enableVibration(vibrate);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
        return new Notification.Builder(context, channelId)
                .setSmallIcon(UiSettings.expressive(context)
                        ? UiSettings.smallIcon(context)
                        : task ? R.drawable.notify_task : R.drawable.notify_birthday)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE);
    }
}
