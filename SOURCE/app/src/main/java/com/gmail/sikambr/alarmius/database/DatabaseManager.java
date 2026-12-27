package com.gmail.sikambr.alarmius.database;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.text.TextUtils;

import com.gmail.sikambr.alarmius.Log;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.RepeatData;
import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alarmius.UserLog;
import com.gmail.sikambr.alarmius.settings.SettingsValues;
import com.gmail.sikambr.alarmius.tables.Tables;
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
	// @formatter:on

	public static final int DATABASE_VERSION = 33;
	public static final String DATABASE_NAME = "alarmius.db";

	public static final String DEFAULT_DEBUG_FOLDER = "/mnt/extSdCard/Briefcase/Alarmius";

	private static final int CONFIG_PREFS_MODE = Context.MODE_PRIVATE;
	private static final String CONFIG_PREFS_NAME = "database";

	public static final String CONFIG_KEY_CUSTOM_ENABLED = "custom_enabled";
	public static final String CONFIG_KEY_CUSTOM_FOLDER = "custom_folder";
	public static final String CONFIG_KEY_CURRENT_FOLDER = "current_folder";

	final DatabaseHelper helper;

	// TODO А если БД битая? Не смог сказать пользователю, вылетает креш
	// "Приложение ... остановлено"
	public DatabaseManager(Context context) {
		helper = new DatabaseHelper(context, readDatabaseName(context));
	}

	public void close() {
		helper.close();
	}

	public static SharedPreferences getConfig(Context context) {
		return context.getSharedPreferences(CONFIG_PREFS_NAME, CONFIG_PREFS_MODE);
	}

	public static String readDatabaseName(Context context) {
		SharedPreferences prefs = getConfig(context);
		return getDatabaseName(context, prefs.getBoolean(CONFIG_KEY_CUSTOM_ENABLED, false),
				prefs.getString(CONFIG_KEY_CUSTOM_FOLDER, null));
	}

	public static String getDatabaseName(Context context, boolean customEnabled, String customFolder) {
		String databaseFile = DATABASE_NAME;
		if (customEnabled && !TextUtils.isEmpty(customFolder)) {
			databaseFile = new File(customFolder, databaseFile).getPath();
		}
		return databaseFile;
	}

	public static synchronized boolean checkDatabase(Activity activity, boolean customEnabled,
			String customFolder) {
		String databaseName = getDatabaseName(activity, customEnabled, customFolder);
		DatabaseHelper db = null;
		try {
			db = new DatabaseHelper(activity, databaseName);
			db.getWritableDatabase();
		} catch (Exception e) {
			UserLog.showError(activity, activity.getString(R.string.database_cannot_open_or_create)
					+ '\n' + databaseName);
			return false;
		} finally {
			if (db != null)
				db.close();
		}
		return true;
	}

	public SQLiteDatabase getWritable() {
		return helper.getWritableDatabase();
	}

	public SQLiteDatabase getReadable() {
		return helper.getReadableDatabase();
	}

	static class DatabaseHelper extends SQLiteOpenHelper {

		private final Context localContext;

		public DatabaseHelper(Context context, String databaseName) {
			super(context, databaseName, null, DATABASE_VERSION);
			this.localContext = context;

			boolean CHECK_TIME = true;
			
			if (CHECK_TIME && Log.LOGD) {

				SimpleDateFormat localFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ssZ");
				SimpleDateFormat utcFormat = (SimpleDateFormat) localFormat.clone();
				utcFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

				for (int i = 4; i < 5; i++) {
					Log.d("*** TimeZone: " + i + " ***");
					if (i < 2) {
						long millis = i * System.currentTimeMillis();
						Log.d("TimeZone: Millis=" + millis);
						Log.d("TimeZone: UTC=" + utcFormat.format(new Date(millis)));
						Log.d("TimeZone: Local=" + localFormat.format(new Date(millis)));
					} else if (i < 4) {
						SimpleDateFormat f1, f2;
						if (i % 2 == 0) {
							f1 = localFormat;
							f2 = utcFormat;
						} else {
							f2 = localFormat;
							f1 = utcFormat;
						}
						long millis = Misc.currentDateMillis(f1.getTimeZone());
						Log.d("TimeZone=" + f1.getTimeZone().getID());
						Log.d("TimeZone: Millis=" + millis);
						Log.d("TimeZone: "+ f1.getTimeZone().getID() + "=" + f1.format(new Date(millis)));
						
						millis = Misc.convertDateMillis(millis, f1.getTimeZone(), f2.getTimeZone());
						Log.d("TimeZone=" + f2.getTimeZone().getID());
						Log.d("TimeZone: Millis=" + millis);
						Log.d("TimeZone: "+ f2.getTimeZone().getID() + "=" + f2.format(new Date(millis)));
					} else if (i < 5) {
						long millis = System.currentTimeMillis();
						Log.d("TimeZone: Millis=" + millis);
						Log.d("TimeZone: " + localFormat.format(new Date(millis)));
						Log.d("TimeZone: " + utcFormat.format(new Date(millis)));
						
						TimeZone newTimeZone = TimeZone.getTimeZone("Europe/Moscow");
						SimpleDateFormat newFormat = (SimpleDateFormat) localFormat.clone();
						newFormat.setTimeZone(newTimeZone);

						Log.d("TimeZone: Millis=" + millis + "-");
						Log.d("TimeZone: " + utcFormat.format(new Date(millis)));
						Log.d("TimeZone: " + newFormat.format(new Date(millis)));
						Log.d("TimeZone: (A) " + localFormat.format(new Date(millis)));
						
						long offset = (Misc.offsetMillisUtcToLocal(millis) - newTimeZone.getOffset(millis));
						
						Log.d("TimeZone: Offset=" + offset + ", hours=" + TimeUnit.MILLISECONDS.toHours(offset) + ", minutes=" + TimeUnit.MILLISECONDS.toMinutes(offset));
						millis += offset;
						Log.d("TimeZone: Millis=" + millis + "+");
						Log.d("TimeZone: " + utcFormat.format(new Date(millis)));
						Log.d("TimeZone: (A) " + newFormat.format(new Date(millis)));
						Log.d("TimeZone: " + localFormat.format(new Date(millis)));
						
					}
				}

			}

		}

		private boolean isDatabaseEmpty(SQLiteDatabase db) {
			return (!db.rawQuery(
					String.format("select %s from %s", Tables.Alarms.Columns.ID,
							Tables.Alarms.TABLE_NAME), null).moveToFirst());
		}

		// создаем и заполняем БД
		@Override
		public void onCreate(SQLiteDatabase db) {

			for (TableInfo tableInfo : Tables.TABLE_INFO_LIST)
				tableInfo.createTable(db);

			if (Setup.isDemo()) {

				if (isDatabaseEmpty(db)) {

					int[] resNames = new int[] { R.string.demo_alarm_1, R.string.demo_alarm_2, 0 };

					int[] minutes = new int[] { 10 * 60 + 00, 12 * 60 + 0, 18 * 60 + 00 };
					int[] soundSources =
							new int[] { Tables.Alarms.Constraints.SOUND_SOURCE_FOLDER,
									Tables.Alarms.Constraints.SOUND_SOURCE_FOLDER,
									Tables.Alarms.Constraints.SOUND_SOURCE_FILE };

					ContentValues cv = new ContentValues();

					for (int j = 0; j < resNames.length; j++) {
						// при новой установке пока не нашел события, которое возникает, чтобы
						// сделать AlarmManager.set()
						// cv.put(Tables.Alarms.Columns.STATE_ID, j == 0);
						cv.put(Tables.Alarms.Columns.STATE_ID, j <= 1);
						cv.put(Tables.Alarms.Columns.NAME,
								resNames[j] != 0 ? localContext.getString(resNames[j]) : null);
						cv.put(Tables.Alarms.Columns.TIME_MINUTES, minutes[j]);
						cv.put(Tables.Alarms.Columns.NEXT_MILLIS,
								Misc.convertMinutesToMillis(minutes[j]));
						cv.put(Tables.Alarms.Columns.SNOOZE_MINUTES, 5);
						if (j <= 1) {
							cv.put(Tables.Alarms.Columns.REPEAT_ID,
									RepeatData.Constraints.REPEAT_EVERYWEEK);
						}
						cv.put(Tables.Alarms.Columns.SOUND_SOURCE_ID, soundSources[j]);
						cv.put(Tables.Alarms.Columns.SOUND_FILE_URI,
								"file:///mnt/extSdCard/Sounds/Lambada.mp3");
						cv.put(Tables.Alarms.Columns.SOUND_FOLDER, "/mnt/extSdCard/Sounds");
						db.insertOrThrow(Tables.Alarms.TABLE_NAME, null, cv);
					}
				}

			} else if (Setup.isDebug()) {

				String[] names = new String[] { "Вставай на работу", "Тренажерка", "Test odnako!" };

				int[] minutes = new int[] { 10 * 60 + 00, 12 * 60 + 0, 18 * 60 + 00 };
				int[] soundSources =
						new int[] { Tables.Alarms.Constraints.SOUND_SOURCE_FOLDER,
								Tables.Alarms.Constraints.SOUND_SOURCE_FOLDER,
								Tables.Alarms.Constraints.SOUND_SOURCE_FILE };
				// db.execSQL("delete from " + TABLE_ALARMS);
				if (!db.rawQuery(
						String.format("select %s from %s", Tables.Alarms.Columns.ID,
								Tables.Alarms.TABLE_NAME), null).moveToFirst()) {
					ContentValues cv = new ContentValues();
					for (int i = 1; i <= 1; i++) {
						for (int j = 0; j < names.length; j++) {
							// при новой установке пока не нашел события, которое возникает, чтобы
							// сделать AlarmManager.set()
							// cv.put(Tables.Alarms.Columns.STATE_ID, j == 0);
							if (Setup.isDemo())
								cv.put(Tables.Alarms.Columns.STATE_ID, j <= 1);
							String name = names[j];
							if (Setup.isDemo()) {
								switch (j) {
								case 0:
									name = localContext.getString(R.string.demo_alarm_1);
									break;
								case 1:
									name = localContext.getString(R.string.demo_alarm_2);
									break;
								default:
									name = null;
									break;
								}
							}
							cv.put(Tables.Alarms.Columns.NAME, name);
							cv.put(Tables.Alarms.Columns.TIME_MINUTES, minutes[j]);
							cv.put(Tables.Alarms.Columns.NEXT_MILLIS,
									Misc.convertMinutesToMillis(minutes[j]));
							if (Setup.isDemo()) {
								cv.put(Tables.Alarms.Columns.SNOOZE_MINUTES, 5);
								if (j <= 1) {
									cv.put(Tables.Alarms.Columns.REPEAT_ID,
											RepeatData.Constraints.REPEAT_EVERYWEEK);
								}
							} else {
								cv.put(Tables.Alarms.Columns.VIBRATE_FLAG, 0);
							}
							cv.put(Tables.Alarms.Columns.SOUND_SOURCE_ID, soundSources[j]);
							if (Setup.isDemo()) {
								cv.put(Tables.Alarms.Columns.SOUND_FILE_URI,
										"file:///mnt/extSdCard/Sounds/Lambada.mp3");
								cv.put(Tables.Alarms.Columns.SOUND_FOLDER, "/mnt/extSdCard/Sounds");
							} else {
								cv.put(Tables.Alarms.Columns.SOUND_FILE_URI,
										"file:///mnt/extSdCard/Ringtones/Гимны/Гимн СССР.mp3");
								cv.put(Tables.Alarms.Columns.SOUND_FOLDER,
										"/mnt/extSdCard/Ringtones/Гимны");
							}
							db.insertOrThrow(Tables.Alarms.TABLE_NAME, null, cv);
						}
					}
				}

				if (!db.rawQuery(
						String.format("select %s from %s where %s", Tables.Settings.Columns.ID,
								Tables.Settings.TABLE_NAME, Tables.Settings.Constraints.VALID_WHERE),
						null).moveToFirst()) {
					ContentValues cv = new ContentValues();
					cv.put(Tables.Settings.Columns.ID, Tables.Settings.Constraints.VALID_ID);
					cv.put(Tables.Settings.Columns.BIRTHDAYS_NOTIFY_ENABLED, 1);
					cv.put(Tables.Settings.Columns.BIRTHDAYS_NOTIFY_VIBRATE, 0);
					cv.put(Tables.Settings.Columns.LOG_ENABLED, 1);
					cv.put(Tables.Settings.Columns.LOG_FOLDER, DEFAULT_DEBUG_FOLDER);
					db.insertOrThrow(Tables.Settings.TABLE_NAME, null, cv);
				}

				// Тестю аднака!
				db.rawQuery("ALTER TABLE Alarms ADD COLUMN delme TEXT", null);
				onUpgrade(db, DATABASE_VERSION, DATABASE_VERSION);

			}
		}

		@Override
		public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
			for (TableInfo tableInfo : Tables.TABLE_INFO_LIST)
				tableInfo.upgradeTable(db, oldVersion, newVersion);
		}

		@Override
		public void onOpen(SQLiteDatabase db) {
			super.onOpen(db);
			SettingsValues.update(db);
			if (UserLog.isEnabled()) {
				String name = getDatabaseName();
				if (localContext != null)
					name = localContext.getDatabasePath(name).getPath();
				UserLog.log(getClass(), "onOpen", name);
			}

		}

	}
}