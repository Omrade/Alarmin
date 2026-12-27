package com.omrade.alarmin;

import android.content.Context;
import android.content.Intent;

import com.omrade.alarmin.alarms.AlarmReceiver;
import com.omrade.alarmin.birthdays.BirthdayReceiver;
import com.omrade.alarmin.tasks.TaskReceiver;

public class MainReceiver extends CustomReceiver {
    private static final java.util.concurrent.Executor reminders =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private static java.util.Set<String> previousBlocks;

    // Permission and channel changes can happen outside either shell. A task may
    // have fallen due while notifications were denied, even with its tab hidden.
    public static void onHomeResumed(Context context) {
        Context app = context.getApplicationContext();
        reminders.execute(() -> {
            try {
                android.app.NotificationManager manager = app.getSystemService(android.app.NotificationManager.class);
                java.util.Set<String> blocks = new java.util.HashSet<>();
                if (!manager.areNotificationsEnabled()) blocks.add("all");
                for (android.app.NotificationChannel channel : manager.getNotificationChannels()) {
                    String id = channel.getId();
                    if ((id.startsWith("task_") || id.startsWith("event_"))
                            && channel.getImportance() == android.app.NotificationManager.IMPORTANCE_NONE) {
                        blocks.add(id);
                    }
                }
                TaskReceiver.updateAll(app);
                if (blocks.equals(previousBlocks)) return;
                BirthdayReceiver.updateAll(app);
                previousBlocks = blocks;
            } catch (RuntimeException error) {
                android.util.Log.w("Alarmin", "Reminder access refresh failed", error);
            }
        });
    }

    @Override
    public void receive(Context context, Intent intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            NotificationAppearance.refreshPosted(context);
        }
        AlarmReceiver.updateAll(context, "MainReceiver.receive()");
        TaskReceiver.updateAll(context);
        BirthdayReceiver.updateAll(context);
    }
}
