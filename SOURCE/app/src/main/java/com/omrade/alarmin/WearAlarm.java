package com.omrade.alarmin;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.Log;

import com.omrade.alarmin.alarms.DirectBoot;
import com.omrade.alarmin.alarms.RingControl;
import com.omrade.alarmin.database.DatabaseSnapshots;

import java.util.Date;

/** Optional ordinary notification mirrored by Android. The foreground card still owns playback. */
final class WearAlarm {
    private static final String CHANNEL = "alarmin_wear_alarm";
    private static final String STOP = "com.omrade.alarmin.WEAR_STOP";
    private static final String SNOOZE = "com.omrade.alarmin.WEAR_SNOOZE";
    private static final String SESSION = "wear_session";
    private static final String LOG = "AlarminWear";

    // Access only on the main thread. A watch may deliver an action after the next alarm has started.
    private static WearAlarm active;
    private static int nextId = (int) android.os.SystemClock.elapsedRealtime();
    private final int id = ++nextId;
    private final RingControl.Item item;
    private final PendingIntent stop, snooze;

    static boolean posted() { return active != null; }

    private WearAlarm(Context context, Uri token, RingControl.Item head) {
        item = head;
        stop = action(context, token, STOP);
        snooze = head.snoozeAllowed ? action(context, token, SNOOZE) : null;
    }

    private PendingIntent action(Context context, Uri token, String action) {
        Intent intent = new Intent(context, PlatformAlarm.StopReceiver.class)
                .setData(token).setAction(action).putExtra(SESSION, id)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        return PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private static boolean enabled(Context context) {
        try {
            return DirectBoot.unlocked(context) && DatabaseSnapshots.notificationPreferences(context)
                    .getBoolean(PlatformAlarm.WEAR, false);
        } catch (RuntimeException unavailable) {
            Log.w(LOG, "Wear OS preference unavailable", unavailable);
            return false;
        }
    }

    static void refresh(Context context, Uri token) {
        if (!enabled(context)) {
            clear(context);
            try {
                removeOrphans(context.getSystemService(NotificationManager.class));
            } catch (RuntimeException unavailable) {
                Log.w(LOG, "Could not remove previous Wear OS notification", unavailable);
            }
        } else if (active == null && token != null) {
            publish(context, token);
        }
    }

    private static void removeOrphans(NotificationManager manager) {
        for (var entry : manager.getActiveNotifications()) {
            if (CHANNEL.equals(entry.getTag())) manager.cancel(CHANNEL, entry.getId());
        }
    }

    static void publish(Context context, Uri token) {
        if (!enabled(context)) return;
        try {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (!manager.areNotificationsEnabled()) return;
            removeOrphans(manager);
            for (RingControl.Item head : RingControl.active(context)) {
                if (!head.ringing) continue;
                active = new WearAlarm(context, token, head);
                active.show(context, manager);
                return;
            }
        } catch (RuntimeException unavailable) {
            clear(context);
            Log.w(LOG, "Wear OS notification unavailable", unavailable);
        }
    }

    private void show(Context context, NotificationManager manager) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, context.getText(R.string.alarm_wear_channel),
                NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
        if (manager.getNotificationChannel(CHANNEL).getImportance() == NotificationManager.IMPORTANCE_NONE) {
            clear(context);
            return;
        }
        // No deleteIntent. Clearing the mirrored card must never stop or skip an alarm.
        Notification.Builder card = NotificationAppearance.apply(context, new Notification.Builder(context, CHANNEL))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentTitle(TextUtils.isEmpty(item.name) ? context.getText(R.string.alarm) : item.name)
                .setContentText(DateFormat.getTimeFormat(context).format(new Date(item.time)))
                .setWhen(item.time).setShowWhen(false)
                // Also expire if the process dies before the service clears its controls.
                .setTimeoutAfter(item.autostopSeconds > 0 ? item.autostopSeconds * 1000L : 3_600_000L)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, context.getText(R.string.ex_ring_stop), stop).build());
        if (snooze != null) {
            card.addAction(new Notification.Action.Builder(null, context.getText(R.string.ex_ring_snooze), snooze).build());
        }
        manager.notify(CHANNEL, id, card.build());
    }

    /** StopReceiver has already verified the random URI belonging to the current ringing session. */
    static boolean handle(Context context, Intent intent) {
        boolean delay = SNOOZE.equals(intent.getAction());
        if (!delay && !STOP.equals(intent.getAction())) return false;
        WearAlarm card = active;
        if (card != null && intent.getIntExtra(SESSION, -1) == card.id && enabled(context)) {
            if (delay) RingControl.snooze(context, card.item, 0);
            else RingControl.dismiss(context, card.item);
        }
        return true;
    }

    static void clear(Context context) {
        WearAlarm card = active;
        active = null;
        if (card == null) return;
        try {
            context.getSystemService(NotificationManager.class).cancel(CHANNEL, card.id);
            card.stop.cancel();
            if (card.snooze != null) card.snooze.cancel();
        } catch (RuntimeException unavailable) {
            Log.w(LOG, "Could not clear Wear OS controls", unavailable);
        }
    }
}
