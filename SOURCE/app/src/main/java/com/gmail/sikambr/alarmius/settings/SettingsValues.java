package com.gmail.sikambr.alarmius.settings;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import android.view.ContextThemeWrapper;
import com.gmail.sikambr.alarmius.Log;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.UserLog;
import com.gmail.sikambr.alarmius.database.DatabaseProvider;
import com.gmail.sikambr.alarmius.tables.Tables;

public class SettingsValues implements Tables.Settings {

	private static final SettingsValues values = new SettingsValues();

	private boolean inited = false;
	public int themeId;
	public boolean showTabsMenu;
	public boolean showTabsPanel;
	public boolean ignoreScreenRotation;
	public boolean logEnabled;
	public String logFolder;
	public String logFilename;

	private static String[] COLUMNS = new String[] { Columns.THEME_ID, Columns.SHOW_TABS_MENU,
			Columns.SHOW_TABS_PANEL, Columns.IGNORE_SCREEN_ROTATION, Columns.LOG_ENABLED,
			Columns.LOG_FOLDER, Columns.LOG_FILENAME };

	public static void invalid() {
		values.inited = false;
	}

	public static SettingsValues getDirtyValues() {
		return values;
	}

	public static void updateTheme(ContextThemeWrapper context) {
		SettingsValues values = SettingsValues.getValues(context);
		switch (values.themeId) {
			case 1: context.setTheme(android.R.style.Theme_Holo);
				break;
		}
	}

	public static SettingsValues getValues(Context context) {
		if (values.inited)
			return values;
		if (Log.LOGD)
			Log.d(SettingsValues.class, "init", "settingsData.inited=" + values.inited);
		ContentResolver resolver = context.getContentResolver();
		if (values.inited) {
			if (Log.LOGD)
				Log.d(SettingsValues.class, "init[2]", "already inited");
			return values;
		}
		if (resolver != null) {
			values.updateFromCursor(resolver.query(DatabaseProvider.CONTENT_URI_SETTINGS, COLUMNS,
					Constraints.VALID_WHERE, null, null));
		}
		return values;
	}

	public static void update(SQLiteDatabase db) {
		if (Log.LOGD)
			Log.d(UserLog.class, "update");
		values.updateFromCursor(db.query(TABLE_NAME, COLUMNS, Constraints.VALID_WHERE, null, null,
				null, null));
	}

	private synchronized void updateFromCursor(Cursor cursor) {
		if (Log.LOGD)
			Log.d(UserLog.class, "updateFromCursor");
		inited = false;
		themeId = Constraints.THEME_ID_DEFAULT;
		showTabsMenu = Misc.intToBool(Constraints.SHOW_TABS_MENU_DEFAULT);
		showTabsPanel = Misc.intToBool(Constraints.SHOW_TABS_PANEL_DEFAULT);
		ignoreScreenRotation = Misc.intToBool(Constraints.IGNORE_SCREEN_ROTATION_DEFAULT);
		logEnabled = false;
		if (cursor != null) {
			if (cursor.moveToFirst()) {
				int i = 0;
				themeId = cursor.getInt(i++);
				showTabsMenu = Misc.intToBool(cursor.getInt(i++));
				showTabsPanel = Misc.intToBool(cursor.getInt(i++));
				ignoreScreenRotation = Misc.intToBool(cursor.getInt(i++));
				logEnabled = Misc.intToBool(cursor.getInt(i++));
				logFolder = Misc.adjustString(cursor.getString(i++));
				logFilename = Misc.adjustString(cursor.getString(i++));
				if (logFilename == null)
					logFilename = Constraints.LOG_FILENAME_DFFAULT;
				if (logEnabled && !UserLog.check(logFolder, logFilename))
					logEnabled = false;
			}
			cursor.close();
		}
		inited = true;
	}

}
