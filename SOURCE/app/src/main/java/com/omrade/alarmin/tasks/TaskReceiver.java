package com.omrade.alarmin.tasks;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;
import android.widget.Toast;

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

	public static boolean canPost(Context context, boolean sound, boolean vibrate) {
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (manager == null || !manager.areNotificationsEnabled()) return false;
		// Same four channel IDs as ReminderNotifications.create(). A missing channel
		// is created on first use, but Android preserves a user's channel block.
		String id = ReminderNotifications.channelId(true, sound, vibrate);
		android.app.NotificationChannel channel = manager.getNotificationChannel(id);
		return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
	}

	static boolean publishReminder(Context context, TaskInfo info) {
		return post(context, info, info.getId(), info.getNotifyNextMillis());
	}

	public static void example(Context context, TaskInfo info) {
		try {
			// A detached draft has no saved next date, or still holds the old occurrence.
			long due = info.nextReminder(System.currentTimeMillis());
			if (due > 0) {
				if (!post(context, info, 0L, due))
					Toast.makeText(context, R.string.task_notifications_blocked, Toast.LENGTH_LONG).show();
				return;
			}
		} catch (RuntimeException error) {
			android.util.Log.w("AlarminTasks", "Cannot preview reminder", error);
		}
		Toast.makeText(context, R.string.task_preview_failed, Toast.LENGTH_LONG).show();
	}

	private static boolean post(Context context, TaskInfo info, long id, long due) {
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (!canPost(context, info.isNotifySoundFlag(), info.isNotifyVibrateFlag())) return false;
		Notification.Builder notifyBuilder = ReminderNotifications.create(context, true,
				info.isNotifySoundFlag(), info.isNotifyVibrateFlag());
		String name = info.getName();
		if (TextUtils.isEmpty(name))
			name = TaskInfo.getDefaultName(context, info.getId());
		notifyBuilder.setContentTitle(name);
		notifyBuilder.setContentText(Misc.getDateTimeText(context, due));
		notifyBuilder.setContentIntent(PendingIntent.getActivity(context, Setup.NOTIFY_TASK,
				RouterActivity.intent(context, 1), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
		manager.notify(Long.toString(id), Setup.NOTIFY_TASK, notifyBuilder.build());
		return canPost(context, info.isNotifySoundFlag(), info.isNotifyVibrateFlag());
	}
}
