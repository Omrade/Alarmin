package com.gmail.sikambr.alarmius.alarms;

import java.text.SimpleDateFormat;
import java.util.Date;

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

public class AlarmReceiver extends CustomReceiver implements Tables.Alarms {

	@Override
	public void receive(Context context, Intent intent) {

		String action = intent.getAction();

		if (action.equals(Setup.INTENT_ACTION_ALARM_ALERT_ON_TIMER)) {
			long id = intent.getLongExtra(Columns.ID, Constraints.VALUE_INVALID_ID);
			if (id < 1) {
				if (UserLog.isEnabled())
					UserLog.log(getClass(), "onReceive", "id < 1");
			}
			AlarmInfo alarmInfo = AlarmInfo.createById(context, id);
			if (alarmInfo == null) {
				if (UserLog.isEnabled())
					UserLog.log(getClass(), "onReceive", "AlarmInfo (" + id + ") not found");
                updateAll(context, action);
				return;
			}

			AlarmAlertService.startAlertExternal(context, alarmInfo);
			
		} else if (action.equals(Setup.INTENT_ACTION_ALARM_UPDATE_STATUSBAR_AND_WIDGETS)) {

			updateStatusBarAndWidgets(context);
			
		} else if (action.equals(Intent.ACTION_TIMEZONE_CHANGED)) {

			Uri uri = DatabaseProvider.CONTENT_URI_TIMEZONE_CHANGED;

			assert context != null;
			ContentResolver resolver = context.getContentResolver();
			assert resolver != null;

			ContentValues values = new ContentValues();
			int offset = Misc.offsetMillisUtcToLocal(System.currentTimeMillis());
			values.put(Columns.NEXT_MILLIS, String.format("%s+(%d-%s)", Columns.NEXT_MILLIS,
					offset, Columns.OFFSET_MILLIS_UTC_TO_LOCAL));
			
			resolver.update(uri, values, Constraints.WHERE_ACTIVE_ALARMS, null);
			
			resolver.notifyChange(DatabaseProvider. CONTENT_URI_ALARMS, null, false);
			updateAll(context, action);
			
		} 

	}

	public static void updateAll(Context context, String stack) {
		updateAlertTimer(context, stack);
	}

	private static synchronized void updateStatusBarAndWidgets(Context context, long alertMillis, String alarmName) {

		/*
		 * context.stopService(new Intent(context, AlarmNotifyService.class)); if (alertMillis > 0
		 * && Misc.getTableIntValue(context, Tables.Settings.TABLE_NAME,
		 * Tables.Settings.Constraints.SQL_WHERE_REC,
		 * Tables.Settings.Columns.ALARM_ICON_IN_STATUSBAR,
		 * Tables.Settings.Constraints.ALARM_ICON_IN_STATUSBAR_DEFAULT) ==
		 * Tables.Settings.Constraints.VALUE_BOOLEAN_TRUE) { context.startService(new
		 * Intent(context, AlarmNotifyService.class).putExtra(Tables.Alarms.Columns.ALERT_MILLIS,
		 * alertMillis)); } else { NotificationManager notificationManager = (NotificationManager)
		 * context .getSystemService(Context.NOTIFICATION_SERVICE);
		 * notificationManager.cancel(Consts.NOTIFICATION_ALARM_ACTIVE); }
		 */


		Intent intent = new Intent(Setup.INTENT_ACTION_ALARM_UPDATE_STATUSBAR_AND_WIDGETS);
		PendingIntent uodaterIntent =
				PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_CANCEL_CURRENT);
		
		NotificationManager notifyManager =
				(NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
		assert notifyManager != null;

		// Timer
		if (alertMillis == 0) {
			notifyManager.cancel(Setup.NOTIFY_ALARM_ACTIVE);
		} else {
			Misc.setTimer(context, Misc.nextDateMillis() + 5 * DateUtils.SECOND_IN_MILLIS,
					uodaterIntent, AlarmReceiver.class, Setup.INTENT_ACTION_ALARM_UPDATE_STATUSBAR_AND_WIDGETS,
					false);
		}

		// updateAllWidgets
		AlarmWidgetProvider.updateAllWidgets(context);

		// updateStatusBar
		if (alertMillis == 0) {
			Misc.cancelTimer(context, uodaterIntent, AlarmReceiver.class, "updateStatusBarAndWidgets");
		} else {
			if (Tables.getTableIntValue(context, Tables.Settings.TABLE_NAME,
					Tables.Settings.Constraints.VALID_WHERE,
					Tables.Settings.Columns.ALARM_ICON_IN_STATUSBAR,
					Tables.Settings.Constraints.ALARM_ICON_IN_STATUSBAR_DEFAULT) != Tables.Settings.Constraints.VALUE_BOOLEAN_TRUE) {
				notifyManager.cancel(Setup.NOTIFY_ALARM_ACTIVE);
				return;
			}

			String alertMillisText = Misc.getFriendlyDateAtTimeText(context, alertMillis);
			if (Setup.isDebug())
				alertMillisText += " [" + new SimpleDateFormat("Z").format(new Date(alertMillis)) + "]";

			// @formatter:off
			Notification.Builder builder = new Notification.Builder(context)
					.setWhen(0)
					.setSmallIcon(R.drawable.notify_alarm)
					.setContentTitle(!TextUtils.isEmpty(alarmName) ? alarmName : context.getText(R.string.alarm))
					.setContentText(alertMillisText)
					.setOngoing(true)
					.setOnlyAlertOnce(true)
					.setContentIntent(MainActivity.PageParam.ALARMS.createStartActivityPendingIntent(context));
			// @formatter:on

			Notification notification = builder.getNotification();
//			notification.fullScreenIntent = alarmIntend;
			// notification.flags |= Notification.FLAG_NO_CLEAR; => .setOngoing(true)

			notifyManager.notify(Setup.NOTIFY_ALARM_ACTIVE, notification);
		}

	}

	private static void updateStatusBarAndWidgets(Context context) {

		assert context != null;
		ContentResolver resolver = context.getContentResolver();
		assert resolver != null;

		//long alarmId = -1;
		long alertMillis = 0;
		String alarmName = null;
		{ // set id and get alertMillis
			Cursor cursor =
					resolver.query(TABLE_CONTENT_URI, new String[] { Columns.ID,
							Columns.NEXT_MILLIS, Columns.NAME }, Constraints.WHERE_ACTIVE_ALARMS,
							null, Constraints.ORDER_ACTIVE_ALARMS);
			if (cursor != null) {
				if (cursor.moveToFirst()) {
					//alarmId = cursor.getLong(0);
					alertMillis = cursor.getLong(1);
					alarmName = cursor.getString(2);
				}
				cursor.close();
			}
		}

		updateStatusBarAndWidgets(context, alertMillis, alarmName);

	}

	private static synchronized void updateAlertTimer(Context context, String sender) {

		assert context != null;
		ContentResolver resolver = context.getContentResolver();
		assert resolver != null;

		Intent intent = new Intent(Setup.INTENT_ACTION_ALARM_ALERT_ON_TIMER);

		long alarmId = -1;
		long alertMillis = 0;
		String alarmName = null;
		{ // set id and get alertMillis
			Cursor cursor =
					resolver.query(TABLE_CONTENT_URI, new String[] { Columns.ID,
							Columns.NEXT_MILLIS, Columns.NAME }, Constraints.WHERE_ACTIVE_ALARMS,
							null, Constraints.ORDER_ACTIVE_ALARMS);
			if (cursor != null) {
				if (cursor.moveToFirst()) {
					alarmId = cursor.getLong(0);
					alertMillis = cursor.getLong(1);
					alarmName = cursor.getString(2);
					intent.putExtra(Columns.ID, alarmId);
				}
				cursor.close();
			}
		}

		PendingIntent pendingIntent =
				PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_CANCEL_CURRENT);

		if (alertMillis != 0) {

			String msg = String.format("alarm=#%d, time=%s, VERSION.SDK=%d",
					alarmId,
					UserLog.getMillisText(alertMillis),
					Build.VERSION.SDK_INT);
			if (sender != null)
				msg += ", sender=" + sender;

			Misc.setTimer(context, alertMillis, pendingIntent, AlarmReceiver.class, msg);

		} else {
			Misc.cancelTimer(context, pendingIntent, AlarmReceiver.class, "updateAlertTimer");
		}

		updateStatusBarAndWidgets(context, alertMillis, alarmName);

	}

}
