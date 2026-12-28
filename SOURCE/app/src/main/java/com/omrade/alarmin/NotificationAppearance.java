package com.omrade.alarmin;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.util.Log;

/** SystemUI owns the header. Supply only the required monochrome Expressive glyph. */
public final class NotificationAppearance {
    private NotificationAppearance() {}

    public static Notification.Builder apply(Context context, Notification.Builder builder) {
        int accent = !UiSettings.expressive(context) ? 0xff478941 :
                Build.VERSION.SDK_INT >= 31 ? context.getColor(android.R.color.system_accent1_600) : 0xff6750a4;
        return builder.setSmallIcon(UiSettings.smallIcon(context))
                .setColor(accent);
    }

    /** Reuse Android's posted content and commands. Never request another full-screen launch. */
    static void refreshPosted(Context context) {
        try {
            var manager = context.getSystemService(NotificationManager.class);
            if (!manager.areNotificationsEnabled()) return;
            for (var entry : manager.getActiveNotifications()) {
                Notification previous = entry.getNotification();
                if (previous.getSmallIcon() == null || (previous.flags & Notification.FLAG_GROUP_SUMMARY) != 0)
                    continue;
                if (previous.icon == UiSettings.smallIcon(context) && previous.getLargeIcon() == null
                        && previous.largeIcon == null) continue;
                // The service owns the active alert and its full-screen intent for its whole lifetime.
                if (previous.fullScreenIntent != null || (previous.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0)
                    continue;
                try {
                    // recoverBuilder keeps the previous picture, even when the small icon is unchanged.
                    previous.largeIcon = null;
                    var builder = Notification.Builder.recoverBuilder(context, previous).setLargeIcon((Icon) null);
                    manager.notify(entry.getTag(), entry.getId(), apply(context, builder).setOnlyAlertOnce(true).build());
                } catch (RuntimeException unavailable) {
                    Log.w("Alarmin", "Cannot refresh a posted notification", unavailable);
                }
            }
        } catch (RuntimeException unavailable) {
            Log.w("Alarmin", "Cannot read posted notifications", unavailable);
        }
    }
}
