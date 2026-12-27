package com.gmail.sikambr.alarmius.tasks;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.text.format.DateUtils;

import com.gmail.sikambr.alarmius.CustomReceiver;
import com.gmail.sikambr.alarmius.MainActivity;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alarmius.UserLog;
import com.gmail.sikambr.alarmius.database.DatabaseProvider;
import com.gmail.sikambr.alarmius.tables.Tables;

public class TaskReceiver extends CustomReceiver implements Tables.Tasks {

	@Override
	public void receive(Context context, Intent intent) {

		notify(context,
				new long[] { intent.getLongExtra(Columns.ID, Constraints.VALUE_INVALID_ID) });

	}

	public static synchronized void updateAll(Context context) {

		assert context != null;
		ContentResolver resolver = context.getContentResolver();
		assert resolver != null;

		Intent intent = new Intent(Setup.INTENT_ACTION_TASK_ALERT);

		long taskId = -1;
		long nextMillis = 0;
		{ // set id and get alertMillis
			Cursor cursor =
					resolver.query(TABLE_CONTENT_URI, new String[] { Columns.ID,
							Columns.NOTIFY_NEXT_MILLIS }, Constraints.WHERE_ACTIVE_NOTIFY_TASKS,
							null, Constraints.ORDER_ACTIVE_NOTIFY_TASKS);
			if (cursor != null) {
				if (cursor.moveToFirst()) {
					taskId = cursor.getLong(0);
					nextMillis = cursor.getLong(1);
					intent.putExtra(Columns.ID, taskId);
				}
				cursor.close();
			}
		}

		PendingIntent pendingIntent =
				PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_CANCEL_CURRENT);

		if (nextMillis != 0) {
			Misc.setTimer(
					context,
					nextMillis,
					pendingIntent,
					TaskReceiver.class,
					String.format("task=#%d, time=%s, VERSION.SDK=%d", taskId,
							UserLog.getMillisText(nextMillis), Build.VERSION.SDK_INT));
		} else {
			Misc.cancelTimer(context, pendingIntent, TaskReceiver.class);
		}

	}

	private static synchronized void notify(Context context, long[] idents) {

		assert context != null;

		ContentResolver resolver = context.getContentResolver();
		assert resolver != null;

		NotificationManager notifyManager =
				(NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
		assert notifyManager != null;

		if (idents == null || idents.length == 0)
			return;

		if (UserLog.isEnabled())
			UserLog.log(TaskReceiver.class, "show()", "task=#" + idents[0]);

		try {

			StringBuilder identsText = new StringBuilder();
			for (Long id : idents) {
				if (identsText.length() > 0)
					identsText.append(',');
				identsText.append(id);
			}

			Uri uri = Uri.withAppendedPath(DatabaseProvider.CONTENT_URI_CUSTOM, TABLE_NAME);

			Cursor cursor =
					resolver.query(uri, null, Columns.ID + " in (" + identsText.toString() + ")",
							null, null);

			if (cursor != null) {

				if (cursor.moveToFirst()) {

					long currentMillis =
							Misc.startMinuteMillis(System.currentTimeMillis())
									+ DateUtils.MINUTE_IN_MILLIS;

					Notification.Builder notifyBuilder = createNotifyBuilder(context);
					
					do {
						TaskInfo info = new TaskInfo(cursor);

						if (info.getStateId() == Constraints.STATE_DONE)
							continue;

						updateNotifyBuilder(context, notifyBuilder, info);
						notifyManager.notify(Long.toString(info.getId()), Setup.NOTIFY_TASK,
								notifyBuilder.getNotification());
						
						ContentValues values = new ContentValues();

						if (info.getRepeatData().getRepeatId() == Constraints.REPEAT_OFF) {
							values.put(Columns.STATE_ID, Constraints.STATE_DONE);
						} else if (info.getRepeatData().getRepeatId() == Constraints.REPEAT_DISPOSABLE) {
							info.delete(context);
							continue;
						} else {
							info.setStateId(Constraints.STATE_ACTIVE);
							info.getContentValues(values, currentMillis);
						}

						resolver.update(uri, values, Columns.ID + "=?",
								new String[] { Long.toString(info.getId()) });

					} while (cursor.moveToNext());
				}
				cursor.close();
			}

		} finally {
			updateAll(context);
			resolver.notifyChange(TABLE_CONTENT_URI, null, false);
		}

	}

	/*
	 * createNotifyBuilder
	 */
	private static Notification.Builder createNotifyBuilder(Context context) {
		// @formatter:off
		return new Notification.Builder(context)
				.setWhen(0)
				.setAutoCancel(false)
				.setSmallIcon(R.drawable.notify_task);
		// @formatter:on
	}

	private static void updateNotifyBuilder(Context context, Notification.Builder notifyBuilder,
			TaskInfo info) {

		int notifyDefault = 0;
		if (info.isNotifySoundFlag())
			notifyDefault |= Notification.DEFAULT_SOUND;
		if (info.isNotifyVibrateFlag())
			notifyDefault |= Notification.DEFAULT_VIBRATE;
		notifyBuilder.setDefaults(notifyDefault);
		
		String name = info.getName();
		if (TextUtils.isEmpty(name))
			name = TaskInfo.getDefaultName(context, info.getId());
		notifyBuilder.setTicker(name);
		notifyBuilder.setContentTitle(name);
		notifyBuilder.setContentText(Misc.getDateTimeText(context, info.getNotifyNextMillis()));
		notifyBuilder.setContentIntent(MainActivity.PageParam.TASKS.createStartActivityPendingIntent(context));
		
	}

	/*
	 * example
	 */
	public static void example(Context context, TaskInfo info) {

		Notification.Builder notifyBuilder = createNotifyBuilder(context);
		updateNotifyBuilder(context, notifyBuilder, info);

		NotificationManager notifyManager =
				(NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);

		notifyManager.notify(Long.toString(0), Setup.NOTIFY_TASK,
				notifyBuilder.getNotification());

	}

}
