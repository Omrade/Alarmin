package com.omrade.alarmin;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.util.Log;

/** SystemUI tints the small glyph. The large icon retains the selected launcher's colours. */
public final class NotificationAppearance {
    private NotificationAppearance() {}

    public static Notification.Builder apply(Context context, Notification.Builder builder) {
        int accent = !UiSettings.expressive(context) ? 0xff478941 :
                Build.VERSION.SDK_INT >= 31 ? context.getColor(android.R.color.system_accent1_600) : 0xff6750a4;
        return builder.setSmallIcon(UiSettings.smallIcon(context))
                .setLargeIcon(Icon.createWithResource(context, UiSettings.launcherIcon(context)))
                .setColor(accent);
    }

    /** Reuse Android's posted content and commands. Never request another full-screen launch. */
    static void refreshPosted(Context context) {
        try {
            var manager = context.getSystemService(NotificationManager.class);
            if (!manager.areNotificationsEnabled()) return;
            for (var entry : manager.getActiveNotifications()) {
                Notification previous = entry.getNotification();
                if (previous.getSmallIcon() == null || previous.icon == UiSettings.smallIcon(context)
                        || (previous.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                // The service owns the active alert and its full-screen intent for its whole lifetime.
                if (previous.fullScreenIntent != null || (previous.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0)
                    continue;
                var builder = Notification.Builder.recoverBuilder(context, previous);
                manager.notify(entry.getTag(), entry.getId(), apply(context, builder).setOnlyAlertOnce(true).build());
            }
        } catch (RuntimeException unavailable) {
            Log.w("Alarmin", "System did not refresh a posted notification", unavailable);
        }
    }
}
