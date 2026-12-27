package com.omrade.alarmin.birthdays;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import com.omrade.alarmin.CustomReceiver;
import com.omrade.alarmin.R;
import com.omrade.alarmin.RouterActivity;
import com.omrade.alarmin.Setup;

public class BirthdayReceiver extends CustomReceiver {
    @Override public void receive(Context context, Intent intent) {
        if (Setup.INTENT_ACTION_BIRTHDAY_ALERT.equals(intent.getAction())) EventReminders.onAlarm(context);
    }

    public static void updateAll(Context context) {
        EventReminders.updateAll(context);
    }

    static Notification.Builder createNotifyBuilder(Context context, boolean sound, boolean vibrate) {
        return ReminderNotifications.create(context, false, sound, vibrate);
    }

    public static void example(Context context, boolean sound, boolean vibrate) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return;
        BirthdayBuilder presenter = new BirthdayBuilder(context);
        presenter.newBirthday(context.getString(R.string.settings_birthdays_notify_example_date));
        Notification.Builder builder = createNotifyBuilder(context, sound, vibrate)
                .setContentTitle(context.getString(R.string.settings_birthdays_notify_example_fio))
                .setContentText(presenter.getNotifyText())
                .setWhen(presenter.getNextDateMillis())
                .setContentIntent(PendingIntent.getActivity(context, Setup.NOTIFY_BIRTHDAY,
                        RouterActivity.intent(context, 2), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        manager.notify("0", Setup.NOTIFY_BIRTHDAY, builder.build());
    }
}
