package com.omrade.alarmin.tasks;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;

import com.omrade.alarmin.CustomReceiver;
import com.omrade.alarmin.Misc;
import com.omrade.alarmin.R;
import com.omrade.alarmin.RouterActivity;
import com.omrade.alarmin.Setup;
import com.omrade.alarmin.birthdays.ReminderNotifications;
import com.omrade.alarmin.tables.Tables;

public class TaskReceiver extends CustomReceiver implements Tables.Tasks {

	@Override
	public void receive(Context context, Intent intent) {
		TaskReminders.receive(context, intent);
	}

	public static void updateAll(Context context) {
		TaskReminders.schedule(context);
	}

	static void publishReminder(Context context, TaskInfo info) {
		post(context, info, info.getId());
	}

	public static void example(Context context, TaskInfo info) {
		post(context, info, 0L);
	}

	private static void post(Context context, TaskInfo info, long id) {
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (!manager.areNotificationsEnabled()) return;
		Notification.Builder notifyBuilder = ReminderNotifications.create(context, true,
				info.isNotifySoundFlag(), info.isNotifyVibrateFlag());
		String name = info.getName();
		if (TextUtils.isEmpty(name))
			name = TaskInfo.getDefaultName(context, info.getId());
		notifyBuilder.setContentTitle(name);
		notifyBuilder.setContentText(Misc.getDateTimeText(context, info.getNotifyNextMillis()));
		notifyBuilder.setContentIntent(PendingIntent.getActivity(context, Setup.NOTIFY_TASK,
				RouterActivity.intent(context, 1), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
		manager.notify(Long.toString(id), Setup.NOTIFY_TASK, notifyBuilder.build());
	}
}
