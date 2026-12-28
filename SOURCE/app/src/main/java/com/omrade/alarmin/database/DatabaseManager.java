package com.omrade.alarmin.database;

import java.io.File;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.text.TextUtils;

import com.omrade.alarmin.clock.StopwatchHistory;
import com.omrade.alarmin.events.EventStore;
import com.omrade.alarmin.settings.SettingsValues;
import com.omrade.alarmin.tables.Tables;
import com.gmail.sikambr.alib.db.TableInfo;

public class DatabaseManager {

	// @formatter:off
	// -----+----+------------+
	// app  | db | date       |
	// -----+----+------------+
	// 1.0  | 8  | 09.10.2014 | + first release
	// 1.1  | 9  | 14.10.2014 | + add snooze
	// 1.2  |  - | 20.10.2014 |
	// 1.3  | 10 | 24.10.2014 | + repeat
	// 1.4  | 11 | 27.10.2014 | + tone folder + shake
	// 1.5  |  - | 29.10.2014 |
	// 1.6  | 12 | 01.11.2014 | + autostop
	// 1.7  | 13 | 03.11.2014 | + vibrate
	// 1.8  |  - | 05.11.2014 | + Выключить будильник можно перевернув экран вниз/вверх.
	// 1.9  | 14 | 20.11.2014 | + vibrate delay
	// 1.10 |  - | 22.11.2014 | * test & + mute
	// 1.12 | 15 | 04.01.2015 | + create table settings (statusbar, shake, turn)
	// 1.15 | 16 | 15.01.2015 | + table settings add widget_transp_percent
	// 1.15 | 17 | 15.01.2015 | + table alarms add tone_delay_seconds
	// 1.18 | 18 | 29.01.2015 | + table settings add log_*
	// 1.19 | 19 | 31.01.2015 | + table settings add use_device_sound_profiles
	// 1.22 | 20 | 05.02.2015 | + table settings add notify_in_statusbar
	// 1.2? | 21 | ??.02.2015 | + rename columns -> add prefix alarm_
	// 1.25 | 22 | 13.02.2015 | + table settings add alarm_long_click_to_stop
	// 1.26 | 23 | 17.02.2015 | + rename columns: tone_ -> sound_, fade -_ fade_in
	// 2.2  | 24 | 04.03.2015 | + table settings add birthdays_notify_*
	// 3.1  | 25 | 19.03.2015 | + add table tasks
	// 3.2  | 26 | 29.03.2015 | + add Alarms.vibrate_pattern_text Settings.show_tab_panel+show_tab_menu
	// 3.5  | 27 | 04.04.2015 | + add Lock_Flag + Ignore_Screen_Rotation
	// 3.11 | 28 | 14.06.2015 | + add Alarms.voice_*
	// 3.12 | 29 | 05.07.2015 | + add Alarms.STARTDATE_MILLIS_UTC
	//      | 30 | 06.07.2015 | + add Alarms.OFFSET_MILLIS_UTC_TO_LOCAL
	// 3.28 | 31 | 30.12.2015 | + add Settings.voice_tts_engine
	// 3.31 | 32 | 27.02.2016 | + add Settings.theme_id
	// 3.41 | 33 | 04.02.2018 | + add Settings.use_direct_path
	// 4184 / 4183  | 34 | local events and optional vibration/notification fields
	// Alarmin 1.0  | 35 | common schema and versioned UI snapshot
	// Alarmin 1.0  | 36 | task relationships, local due days and trash
	// Alarmin 1.0  | 37 | immutable stopwatch results and cumulative laps
	// @formatter:on

	public static final int DATABASE_VERSION = 37;
	public static final String DATABASE_NAME = "alarmin.db";
	public static final String CONFIG_KEY_CUSTOM_ENABLED = "custom_enabled";
	public static final String CONFIG_KEY_CUSTOM_FOLDER = "custom_folder";

	final DatabaseHelper helper;

	public DatabaseManager(Context context) {
		helper = new DatabaseHelper(context, DatabaseSnapshots.availableDatabaseName(readDatabaseName(context)));
	}

	public void close() {
		helper.close();
	}

	public static SharedPreferences getConfig(Context context) {
		return context.getSharedPreferences("database", Context.MODE_PRIVATE);
	}

	public static String readDatabaseName(Context context) {
		SharedPreferences prefs = getConfig(context);
		String folder = prefs.getString(CONFIG_KEY_CUSTOM_FOLDER, null);
		if (prefs.getBoolean(CONFIG_KEY_CUSTOM_ENABLED, false) && !TextUtils.isEmpty(folder))
			return new File(folder, DATABASE_NAME).getPath();
		return DATABASE_NAME;
	}

	public SQLiteDatabase getWritable() {
		return helper.getWritableDatabase();
	}

	public SQLiteDatabase getReadable() {
		return helper.getReadableDatabase();
	}

	static final class DatabaseHelper extends SQLiteOpenHelper {
		DatabaseHelper(Context context, String databaseName) {
			super(context, databaseName, null, DATABASE_VERSION,
					db -> android.util.Log.e("Alarmin", "Database corruption detected. Preserving the original file."));
		}

		@Override
		public void onCreate(SQLiteDatabase db) {
			createSchema(db);
		}

		static void createSchema(SQLiteDatabase db) {
			for (TableInfo table : Tables.TABLE_INFO_LIST)
				table.createTable(db);
			addExtensions(db, 0);
		}

		private static void addExtensions(SQLiteDatabase db, int oldVersion) {
			if (oldVersion < 36) {
				EventStore.createSchema(db);
				DatabaseSnapshots.addAlarmColumns(db);
				DatabaseSnapshots.addTaskColumns(db);
			}
			if (oldVersion < 37) StopwatchHistory.createSchema(db);
		}

		@Override
		public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
			if (oldVersion < 33 || newVersion != DATABASE_VERSION)
				throw new IllegalStateException("Unsupported database migration");
			// Preserves row 0, all scheduling fields and optional Expressive columns.
			addExtensions(db, oldVersion);
		}

		@Override
		public void onOpen(SQLiteDatabase db) {
			super.onOpen(db);
			SettingsValues.update(db);
		}
	}
}
