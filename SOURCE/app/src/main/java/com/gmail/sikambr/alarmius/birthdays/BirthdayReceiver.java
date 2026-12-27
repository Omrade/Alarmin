package com.gmail.sikambr.alarmius.birthdays;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.concurrent.TimeUnit;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.net.Uri;
import android.os.Build;
import android.preference.PreferenceManager;
import android.provider.ContactsContract;
import android.text.format.DateUtils;

import com.gmail.sikambr.alarmius.CustomReceiver;
import com.gmail.sikambr.alarmius.Log;
import com.gmail.sikambr.alarmius.MainActivity;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alarmius.UserLog;
import com.gmail.sikambr.alarmius.tables.Tables;
import com.gmail.sikambr.alib.AppUtils;

public class BirthdayReceiver extends CustomReceiver implements Tables.Birthdays {

	@Override
	public void receive(Context context, Intent intent) {
		updateAll(context);
	}

	private static final String BIRTHDAYS_LAST_DATE_PREFS = "brithdays_last_date";
	private static final String BIRTHDAYS_CALL_DATE_PREFS = "brithdays_call_date";

	public static synchronized void updateAll(Context context) {

		if (Log.LOGD)
			Log.d(BirthdayReceiver.class, "update", "[1] *************");

		assert context != null;

		String[] columns =
				new String[] { Tables.Settings.Columns.BIRTHDAYS_NOTIFY_ENABLED,
						Tables.Settings.Columns.BIRTHDAYS_NOTIFY_TIME_MINUTES,
						Tables.Settings.Columns.BIRTHDAYS_NOTIFY_SOUND,
						Tables.Settings.Columns.BIRTHDAYS_NOTIFY_VIBRATE,
						Tables.Settings.Columns.BIRTHDAYS_NOTIFY_BEFORE_DAYS,
						Tables.Settings.Columns.BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY };

		int[] values =
				new int[] { Tables.Settings.Constraints.BIRTHDAYS_NOTIFY_ENABLED_DEFAULT,
						Tables.Settings.Constraints.BIRTHDAYS_NOTIFY_TIME_MINUTES_DEFAULT,
						Tables.Settings.Constraints.BIRTHDAYS_NOTIFY_SOUND_DEFAULT,
						Tables.Settings.Constraints.BIRTHDAYS_NOTIFY_VIBRATE_DEFAULT,
						Tables.Settings.Constraints.BIRTHDAYS_NOTIFY_BEFORE_DAYS_DEFAULT,
						Tables.Settings.Constraints.BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY_DEFAULT };
		Tables.getTableIntValues(context, Tables.Settings.TABLE_NAME,
				Tables.Settings.Constraints.VALID_WHERE, columns, values);

		boolean notifyEnabled = Misc.intToBool(values[0]);
		int notifyTimeMinutes = values[1];
		boolean notifySound = Misc.intToBool(values[2]);
		boolean notifyVibrate = Misc.intToBool(values[3]);
		int notifyBeforeDays = values[4];
		boolean notifyBeforeDaysEveryday = Misc.intToBool(values[5]) && notifyBeforeDays > 0;

		if (Log.LOGD)
			Log.d(BirthdayReceiver.class, "update", "notifyEnabled=" + notifyEnabled);

		// PendingIntent
		PendingIntent pendingIntent =
				PendingIntent.getBroadcast(context, 0, new Intent(
						Setup.INTENT_ACTION_BIRTHDAY_ALERT), PendingIntent.FLAG_CANCEL_CURRENT);

		// NotificationManager
		NotificationManager notifyManager =
				(NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
		assert notifyManager != null;

		// SharedPreferences
		SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);

		if (!notifyEnabled) {
			Misc.cancelTimer(context, pendingIntent, BirthdayReceiver.class);
			// SharedPreferences.Editor.remove()
			SharedPreferences.Editor editor = prefs.edit();
			editor.remove(BIRTHDAYS_LAST_DATE_PREFS);
			editor.remove(BIRTHDAYS_CALL_DATE_PREFS);
			editor.commit();
			return;
		}

		long alertMillis = Misc.convertMinutesToMillis(notifyTimeMinutes);

		Misc.setTimer(context, alertMillis, pendingIntent, BirthdayReceiver.class, String
				.format("time=%s, VERSION.SDK=%d", UserLog.getMillisText(alertMillis),
						Build.VERSION.SDK_INT));

		if (!DateUtils.isToday(alertMillis)) {

			SimpleDateFormat formatter = new SimpleDateFormat("yyyy-MM-dd");

			long currentDateMillis = Misc.currentDateMillis();
			long lastDateMillis = currentDateMillis + notifyBeforeDays * DateUtils.DAY_IN_MILLIS;
			long firstDateMillis;
			try {
				firstDateMillis =
						formatter.parse(prefs.getString(BIRTHDAYS_LAST_DATE_PREFS, null)).getTime()
								+ DateUtils.DAY_IN_MILLIS;
				if (Log.LOGD)
					Log.d(BirthdayReceiver.class, "update",
							"SharedPreferences.getString(" + BIRTHDAYS_LAST_DATE_PREFS + ")="
									+ formatter.format(new Date(firstDateMillis)));
			} catch (Exception e) {
				firstDateMillis = currentDateMillis;
				if (Log.LOGD)
					Log.d(BirthdayReceiver.class, "update", "SharedPreferences.getString("
							+ BIRTHDAYS_LAST_DATE_PREFS + ")=none");
			}
			long callDateMillis;
			try {
				callDateMillis =
						formatter.parse(prefs.getString(BIRTHDAYS_CALL_DATE_PREFS, null)).getTime();
				if (Log.LOGD)
					Log.d(BirthdayReceiver.class, "update",
							"SharedPreferences.getString(" + BIRTHDAYS_CALL_DATE_PREFS + ")="
									+ formatter.format(new Date(callDateMillis)));
			} catch (Exception e) {
				callDateMillis = 0;
				if (Log.LOGD)
					Log.d(BirthdayReceiver.class, "update", "SharedPreferences.getString("
							+ BIRTHDAYS_CALL_DATE_PREFS + ")=none");
			}

			long count = TimeUnit.MILLISECONDS.toDays(firstDateMillis - currentDateMillis);
			if (count <= notifyBeforeDays
					|| (notifyBeforeDaysEveryday && callDateMillis < currentDateMillis)) {

				// слишком рано?
				if (count < 0) {
					if (count < -7)
						count = -7;
					firstDateMillis = currentDateMillis + (count * DateUtils.DAY_IN_MILLIS);
				} else if (notifyBeforeDaysEveryday && callDateMillis < currentDateMillis
						&& count > 0)
					firstDateMillis = currentDateMillis;

				ArrayList<ContactInfo> contactList = new ArrayList<ContactInfo>();

				String where =
						String.format("%s between '%s' and '%s'",
								Data.Constraints.QUERY_NEXT_BIRTHDAY,
								formatter.format(new Date(firstDateMillis)),
								formatter.format(new Date(lastDateMillis)));

				if (Log.LOGD)
					Log.d(BirthdayReceiver.class,
							"update",
							String.format("between %s and %s (%d)",
									formatter.format(new Date(firstDateMillis)),
									formatter.format(new Date(lastDateMillis)), notifyBeforeDays));

				ContentResolver resolver = context.getContentResolver();
				assert resolver != null;

				if (!AppUtils.hasSelfPermission(context, Manifest.permission.READ_CONTACTS)) {
					if (Log.LOGD)
						Log.d(BirthdayReceiver.class, "Denied: " + Manifest.permission.READ_CONTACTS);
				} else {

					Cursor cursor =
							resolver.query(TABLE_CONTENT_URI, new String[] { Data.Columns.START_DATE,
											Data.Columns.CONTACT_ID, Data.Columns.DISPLAY_NAME }, DatabaseUtils
											.concatenateWhere(Data.Constraints.DEFAULT_WHERE, where), null,
									Data.Constraints.DEFAULT_ORDER);

					BirthdayBuilder builder = new BirthdayBuilder(context);

					if (cursor != null) {
						if (cursor.moveToFirst()) {
							do {
								if (builder.newBirthday(cursor.getString(0)))
									contactList.add(new ContactInfo(builder, cursor.getLong(1), cursor
											.getString(2)));
							} while (cursor.moveToNext());
						}
						cursor.close();
					}
					Collections.sort(contactList);

				}

				if (Log.LOGD)
					Log.d(BirthdayReceiver.class, "update", "found " + contactList.size()
							+ " contact(s)");

				Notification.Builder notifyBuilder =
						createNotifyBuilder(context, notifySound, notifyVibrate);

				for (ContactInfo contactInfo : contactList) {

					contactInfo.updateNotifyBuilder(context, notifyBuilder);

					Intent notifyIntent = new Intent(Intent.ACTION_VIEW);
					notifyIntent.setData(Uri.withAppendedPath(
							ContactsContract.Contacts.CONTENT_URI,
							String.valueOf(contactInfo.contactId)));
					notifyBuilder.setContentIntent(PendingIntent.getActivity(context, 0,
							notifyIntent, 0));

					notifyManager.notify(Long.toString(contactInfo.contactId),
							Setup.NOTIFY_BIRTHDAY, notifyBuilder.getNotification());

				}

				SharedPreferences.Editor editor = prefs.edit();
				editor.putString(BIRTHDAYS_LAST_DATE_PREFS, formatter.format(lastDateMillis));
				editor.putString(BIRTHDAYS_CALL_DATE_PREFS, formatter.format(currentDateMillis));
				editor.commit();

			}
		}

		if (Log.LOGD)
			Log.d(BirthdayReceiver.class, "update", "[2] *************");

	}

	/*
	 * createNotifyBuilder
	 */
	private static Notification.Builder createNotifyBuilder(Context context, boolean sound,
			boolean vibrate) {
		int notifyDefault = 0;
		if (sound)
			notifyDefault |= Notification.DEFAULT_SOUND;
		if (vibrate)
			notifyDefault |= Notification.DEFAULT_VIBRATE;
		// @formatter:off
		return new Notification.Builder(context)
				.setWhen(0)
				.setAutoCancel(true)
				.setDefaults(notifyDefault)
				.setSmallIcon(R.drawable.notify_birthday);
		// @formatter:on
	}

	/*
	 * example
	 */
	public static void example(Context context, boolean sound, boolean vibrate) {

		BirthdayBuilder builder = new BirthdayBuilder(context);
		builder.newBirthday(context.getString(R.string.settings_birthdays_notify_example_date));
		ContactInfo contactInfo =
				new ContactInfo(builder, 0,
						context.getString(R.string.settings_birthdays_notify_example_fio));

		Notification.Builder notifyBuilder = createNotifyBuilder(context, sound, vibrate);

		contactInfo.updateNotifyBuilder(context, notifyBuilder);

		notifyBuilder.setContentIntent(MainActivity.PageParam.BIRHDAY.createStartActivityPendingIntent(context));

		NotificationManager notifyManager =
				(NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);

		notifyManager.notify(Long.toString(contactInfo.contactId), Setup.NOTIFY_BIRTHDAY,
				notifyBuilder.getNotification());

	}

	/*
	 * ContactInfo
	 */
	static class ContactInfo implements Comparable<ContactInfo> {
		final long birthDateMillis;
		final long nextDateMillis;
		final long contactId;
		final String displayName;
		final String detailText;

		ContactInfo(BirthdayBuilder builder, long contactId, String displayName) {
			this.birthDateMillis = builder.getBirthDateMillis();
			this.nextDateMillis = builder.getNextDateMillis();
			this.contactId = contactId;
			this.displayName = (displayName != null ? displayName : "");
			this.detailText = builder.getNotifyText();
		}

		void updateNotifyBuilder(Context context, Notification.Builder notifyBuilder) {
			notifyBuilder.setTicker(context.getString(R.string.birthday) + ": " + displayName);
			notifyBuilder.setWhen(nextDateMillis);
			notifyBuilder.setContentTitle(displayName);
			notifyBuilder.setContentText(detailText);
		}

		@Override
		public int compareTo(ContactInfo another) {
			int x;
			// Свежатина, за шторкой, вверхъ пишется
			if ((x = Long.compare(another.nextDateMillis, nextDateMillis)) == 0) {
				if ((x = displayName.compareTo(another.displayName)) == 0)
					x = Long.compare(contactId, another.contactId);
			}
			return x;
		}
	}

}
