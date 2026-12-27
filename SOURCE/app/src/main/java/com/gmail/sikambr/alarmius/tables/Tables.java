package com.gmail.sikambr.alarmius.tables;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import com.gmail.sikambr.alarmius.database.DatabaseProvider;
import com.gmail.sikambr.alib.db.TableInfo;

public class Tables {

	public interface Settings extends SettingsTable {
	};

	public interface Alarms extends AlarmsTable {
	};

	public interface Tasks extends TasksTable {
	};

	public interface Birthdays extends BirthdaysTable {
	};

	public static final TableInfo[] TABLE_INFO_LIST =
			new TableInfo[] { Alarms.Structure.TABLE_INFO, Tasks.Structure.TABLE_INFO,
					Settings.Structure.TABLE_INFO };

	/*
	 * getTableStringValue
	 */
	public static String getTableStringValue(Context context, String tableName, String where,
									   String fieldName, String defaultValue) {
		String readValue = defaultValue;

		if (context == null)
			return readValue;
		ContentResolver resolver = context.getContentResolver();
		if (resolver == null)
			return readValue;

		Cursor cursor =
				resolver.query(
						Uri.withAppendedPath(DatabaseProvider.CONTENT_URI_CUSTOM, tableName),
						new String[] { fieldName }, where, null, null);
		if (cursor != null) {
			if (cursor.moveToFirst())
				readValue = cursor.getString(0);
			cursor.close();
		}
		return readValue;
	}

	/*
	 * getTableIntValue
	 */
	public static int getTableIntValue(Context context, String tableName, String where,
			String fieldName, int defaultValue) {

		int readValue = defaultValue;

		if (context == null)
			return readValue;
		ContentResolver resolver = context.getContentResolver();
		if (resolver == null)
			return readValue;

		Cursor cursor =
				resolver.query(
						Uri.withAppendedPath(DatabaseProvider.CONTENT_URI_CUSTOM, tableName),
						new String[] { fieldName }, where, null, null);
		if (cursor != null) {
			if (cursor.moveToFirst())
				readValue = cursor.getInt(0);
			cursor.close();
		}

		return readValue;

	}

	/*
	 * getTableIntValues
	 */
	public static void getTableIntValues(Context context, String tableName, String where,
			String[] columns, int[] values) {

		if (context == null)
			return;
		ContentResolver resolver = context.getContentResolver();
		if (resolver == null)
			return;

		Cursor cursor =
				resolver.query(
						Uri.withAppendedPath(DatabaseProvider.CONTENT_URI_CUSTOM, tableName),
						columns, where, null, null);
		if (cursor != null) {
			if (cursor.moveToFirst())
				for (int i = 0; i < values.length; i++) {
					values[i] = cursor.getInt(cursor.getColumnIndexOrThrow(columns[i]));
				}
			cursor.close();
		}
	}

}
