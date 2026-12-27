package com.gmail.sikambr.alarmius.tables;

import android.database.sqlite.SQLiteDatabase;

import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alib.db.ColumnInfo;
import com.gmail.sikambr.alib.db.TableInfo;

interface SettingsTable {

	public static final String TABLE_NAME = "settings";

	public interface Structure extends Columns, Constraints {

		// @formatter:off
		public static final ColumnInfo[] COLUMNS = new ColumnInfo[]
			{ new ColumnInfo(ID, "INTEGER", "PRIMARY KEY NOT NULL CHECK(" + ID + "=" + VALID_ID + ") DEFAULT " + VALID_ID)
			// Public
			, new ColumnInfo(THEME_ID, "INTEGER", "NOT NULL DEFAULT " + THEME_ID_DEFAULT)
			, new ColumnInfo(SHOW_TABS_MENU, "INTEGER", "NOT NULL DEFAULT " + SHOW_TABS_MENU_DEFAULT)
			, new ColumnInfo(SHOW_TABS_PANEL, "INTEGER", "NOT NULL DEFAULT " + SHOW_TABS_PANEL_DEFAULT)
			, new ColumnInfo(IGNORE_SCREEN_ROTATION, "INTEGER", "NOT NULL DEFAULT " + IGNORE_SCREEN_ROTATION_DEFAULT)
			// Sound
			, new ColumnInfo(USE_DEVICE_SOUND_PROFILES, "INTEGER", "NOT NULL DEFAULT " + USE_DEVICE_SOUND_PROFILES_DEFAULT)
			// Alarm Statusbar
			, new ColumnInfo(ALARM_ICON_IN_STATUSBAR, "INTEGER", "NOT NULL DEFAULT " + ALARM_ICON_IN_STATUSBAR_DEFAULT)
			, new ColumnInfo(ALARM_NOTIFY_IN_STATUSBAR, "INTEGER", "NOT NULL DEFAULT " + ALARM_NOTIFY_IN_STATUSBAR_DEFAULT)
			// Alarm Stop
			, new ColumnInfo(ALARM_SHAKE_TO_STOP, "INTEGER", "NOT NULL DEFAULT " + ALARM_SHAKE_TO_STOP)
			, new ColumnInfo(ALARM_FLIP_TO_STOP, "INTEGER", "NOT NULL DEFAULT " + ALARM_FLIP_TO_STOP_DEFAULT)
			, new ColumnInfo(ALARM_LONG_CLICK_TO_STOP, "INTEGER", "NOT NULL DEFAULT " + ALARM_LONG_CLICK_TO_STOP_DEFAULT)
			// Widget
			, new ColumnInfo(WIDGET_TRANSP_PERCENT, "BYTE", "NOT NULL DEFAULT " + WIDGET_TRANSP_DEFAULT)
			// Voice
			, new ColumnInfo(VOICE_TTS_ENGINE, "TEXT")
			// Birthdays
			, new ColumnInfo(BIRTHDAYS_NOTIFY_ENABLED, "INTEGER", "NOT NULL DEFAULT " + BIRTHDAYS_NOTIFY_ENABLED_DEFAULT)
			, new ColumnInfo(BIRTHDAYS_NOTIFY_TIME_MINUTES, "INTEGER", "NOT NULL DEFAULT " + BIRTHDAYS_NOTIFY_TIME_MINUTES_DEFAULT)
			, new ColumnInfo(BIRTHDAYS_NOTIFY_SOUND, "INTEGER", "NOT NULL DEFAULT " + BIRTHDAYS_NOTIFY_SOUND_DEFAULT)
			, new ColumnInfo(BIRTHDAYS_NOTIFY_VIBRATE, "INTEGER", "NOT NULL DEFAULT " + BIRTHDAYS_NOTIFY_VIBRATE_DEFAULT)
			, new ColumnInfo(BIRTHDAYS_NOTIFY_BEFORE_DAYS, "INTEGER", "NOT NULL DEFAULT " + BIRTHDAYS_NOTIFY_BEFORE_DAYS_DEFAULT)
			, new ColumnInfo(BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY, "INTEGER", "NOT NULL DEFAULT " + BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY_DEFAULT)
			// Log
			, new ColumnInfo(LOG_ENABLED, "INTEGER", "NOT NULL DEFAULT " + LOG_ENABLED_DEFAULT)
			, new ColumnInfo(LOG_FOLDER, "TEXT")
			, new ColumnInfo(LOG_FILENAME, "TEXT")
			// Insert Datetime
			, new ColumnInfo(INSERT_DATETIME, "DATETIME", "NOT NULL DEFAULT (datetime('now', 'localtime'))")
			};

		public static final TableInfo TABLE_INFO = new TableInfo(TABLE_NAME, COLUMNS, new TableCorrector());
		public static final String[] COLUMN_NAMES = TABLE_INFO.getColumnNames();
		// @formatter:on

	}

	public interface Columns {
		public static final String ID = CustomTable.Columns.ID;
		// Public
		public static final String THEME_ID = "theme_id";
		public static final String SHOW_TABS_MENU = "show_tabs_menu";
		public static final String SHOW_TABS_PANEL = "show_tabs_panel";
		public static final String IGNORE_SCREEN_ROTATION = "ignore_screen_rotation";
		// Alarms
		public static final String USE_DEVICE_SOUND_PROFILES = "use_device_sound_profiles";
		public static final String ALARM_ICON_IN_STATUSBAR = "alarm_icon_in_statusbar";
		public static final String ALARM_NOTIFY_IN_STATUSBAR = "alarm_notify_in_statusbar";
		public static final String ALARM_SHAKE_TO_STOP = "alarm_shake_to_stop";
		public static final String ALARM_FLIP_TO_STOP = "alarm_flip_to_stop";
		public static final String ALARM_LONG_CLICK_TO_STOP = "alarm_long_click_to_stop";
		// Widget
		public static final String WIDGET_TRANSP_PERCENT = "widget_transp_percent";
		// Voice
		public static final String VOICE_TTS_ENGINE = "voice_tts_engine";
		// Birthdays
		public static final String BIRTHDAYS_NOTIFY_ENABLED = "birthdays_notify_enabled";
		public static final String BIRTHDAYS_NOTIFY_TIME_MINUTES = "birthdays_notify_time_minutes";
		public static final String BIRTHDAYS_NOTIFY_SOUND = "birthdays_notify_sound_flag";
		public static final String BIRTHDAYS_NOTIFY_VIBRATE = "birthdays_notify_vibrate_flag";
		public static final String BIRTHDAYS_NOTIFY_BEFORE_DAYS = "birthdays_notify_before_days";
		public static final String BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY =
				"birthdays_notify_before_days_everyday";
		// Log
		public static final String LOG_ENABLED = "log_enabled";
		public static final String LOG_FOLDER = "log_folder";
		public static final String LOG_FILENAME = "log_filename";
		// Insert Datetime
		public static final String INSERT_DATETIME = CustomTable.Columns.INSERT_DATETIME;
	}

	public enum ColumnEnum {
		// @formatter:off
		ID(Columns.ID),
		// Public
		THEME_ID(Columns.THEME_ID),
		SHOW_TABS_MENU(Columns.SHOW_TABS_MENU),
		SHOW_TABS_PANEL(Columns.SHOW_TABS_PANEL),
		IGNORE_SCREEN_ROTATION(Columns.IGNORE_SCREEN_ROTATION),
		// Alarms
		USE_DEVICE_SOUND_PROFILES(Columns.USE_DEVICE_SOUND_PROFILES),
		ICON_IN_STATUSBAR(Columns.ALARM_ICON_IN_STATUSBAR),
		NOTIFY_IN_STATUSBAR(Columns.ALARM_NOTIFY_IN_STATUSBAR),
		SHAKE_TO_STOP(Columns.ALARM_SHAKE_TO_STOP),
		FLIP_TO_STOP(Columns.ALARM_FLIP_TO_STOP),
		LONG_CLICK_TO_STOP(Columns.ALARM_LONG_CLICK_TO_STOP),
		// Widget
		WIDGET_TRANSP_PERCENT(Columns.WIDGET_TRANSP_PERCENT),
		// Voice
		VOICE_TTS_ENGINE(Columns.VOICE_TTS_ENGINE),
		// Birthdays
		BIRTHDAYS_NOTIFY_ENABLED(Columns.BIRTHDAYS_NOTIFY_ENABLED),
		BIRTHDAYS_NOTIFY_TIME_MINUTES(Columns.BIRTHDAYS_NOTIFY_TIME_MINUTES),
		BIRTHDAYS_NOTIFY_SOUND(Columns.BIRTHDAYS_NOTIFY_SOUND),
		BIRTHDAYS_NOTIFY_VIBRATE(Columns.BIRTHDAYS_NOTIFY_VIBRATE),
		BIRTHDAYS_NOTIFY_BEFORE_DAYS(Columns.BIRTHDAYS_NOTIFY_BEFORE_DAYS),
		BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY(Columns.BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY),
		// Log
		LOG_ENABLED(Columns.LOG_ENABLED),
		LOG_FOLDER(Columns.LOG_FOLDER),
		LOG_FILENAME(Columns.LOG_FILENAME);
		// @formatter:on
		public final String columnName;
		public final ColumnInfo columnInfo;
		public final int columnIndex;

		ColumnEnum(String columnName) {
			this.columnName = columnName;
			this.columnIndex = Structure.TABLE_INFO.getColumnIndexOrThrow(columnName);
			this.columnInfo = Structure.TABLE_INFO.getColumns()[columnIndex];
		}

	}

	public interface Constraints extends CustomTable.Constraints {

		// Id
		public static final int VALID_ID = 1;

		public static final String VALID_WHERE = Columns.ID + "=" + VALID_ID;
		// Public
		public static final int THEME_ID_DEFAULT = 0;
		public static final int SHOW_TABS_MENU_DEFAULT = 1;
		public static final int SHOW_TABS_PANEL_DEFAULT = 1;
		public static final int IGNORE_SCREEN_ROTATION_DEFAULT = 0;
		// Alarms
		public static final int USE_DEVICE_SOUND_PROFILES_DEFAULT = 0;
		public static final int ALARM_ICON_IN_STATUSBAR_DEFAULT = 1;
		public static final int ALARM_NOTIFY_IN_STATUSBAR_DEFAULT = 0;
		public static final int ALARM_SHAKE_TO_STOP_DEFAULT = 1;
		public static final int ALARM_FLIP_TO_STOP_DEFAULT = 1;
		public static final int ALARM_LONG_CLICK_TO_STOP_DEFAULT = 1;
		// Widget Tranparent
		public static final int WIDGET_TRANSP_MIN = 0;
		public static final int WIDGET_TRANSP_MAX = 100;
		public static final int WIDGET_TRANSP_STEP = 10;
		public static final int WIDGET_TRANSP_DEFAULT = 50;
		public static final IntStepParams WIDGET_TRANSP_PARAMS = new IntStepParams(
				WIDGET_TRANSP_MIN, WIDGET_TRANSP_MAX, WIDGET_TRANSP_STEP);

		// Birthdays
		public static final int BIRTHDAYS_NOTIFY_ENABLED_DEFAULT = 1;
		public static final int BIRTHDAYS_NOTIFY_TIME_MINUTES_DEFAULT = 11 * 60;
		public static final int BIRTHDAYS_NOTIFY_SOUND_DEFAULT = 1;
		public static final int BIRTHDAYS_NOTIFY_VIBRATE_DEFAULT = 1;
		public static final int BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY_DEFAULT = 1;
		// BIRTHDAYS_NOTIFY_BEFORE_DAYS
		public static final int BIRTHDAYS_NOTIFY_BEFORE_DAYS_MIN = 0;
		public static final int BIRTHDAYS_NOTIFY_BEFORE_DAYS_MAX = (!Setup.isDebug() ? 7 : 20);
		public static final int BIRTHDAYS_NOTIFY_BEFORE_DAYS_DEFAULT = 0;
		public static final IntStepParams BIRTHDAYS_NOTIFY_BEFORE_DAYS_PARAMS = new IntStepParams(
				BIRTHDAYS_NOTIFY_BEFORE_DAYS_MIN, BIRTHDAYS_NOTIFY_BEFORE_DAYS_MAX);
		// Log
		public static final int LOG_ENABLED_DEFAULT = 0;
		public static final String LOG_FILENAME_DFFAULT = "alarmius.log";

	}

	class TableCorrector implements TableInfo.Corrector {
		@Override
		public void onBeforeUpgrade(SQLiteDatabase db, int oldVersion, int newVersion,
				TableInfo tableInfo) {
			if (oldVersion < 21) {
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.ICON_IN_STATUSBAR.columnInfo,
						"icon_in_statusbar");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.NOTIFY_IN_STATUSBAR.columnInfo,
						"notify_in_statusbar");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.SHAKE_TO_STOP.columnInfo,
						"shake_to_stop");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.FLIP_TO_STOP.columnInfo,
						"turn_to_stop");
			}
		}
	}

}
