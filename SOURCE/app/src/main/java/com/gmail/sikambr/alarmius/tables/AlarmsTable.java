package com.gmail.sikambr.alarmius.tables;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.net.Uri;
import android.text.format.DateUtils;

import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.RepeatData;
import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alarmius.database.DatabaseProvider;
import com.gmail.sikambr.alib.db.ColumnInfo;
import com.gmail.sikambr.alib.db.TableInfo;

interface AlarmsTable {

	public static final Uri TABLE_CONTENT_URI = DatabaseProvider.CONTENT_URI_ALARMS;
	public static final int TABLE_LOADER_ID = Setup.LOADER_ALARMS;

	public static final String TABLE_NAME = "alarms";

	public interface Columns {
		// @formatter:off
		public static final String ID = CustomTable.Columns.ID;
		public static final String STATE_ID = "state_id";
		public static final String LOCK_FLAG = CustomTable.Columns.LOCK_FLAG;
		public static final String NAME = CustomTable.Columns.NAME;
		public static final String TIME_MINUTES = "time_minutes";
		public static final String STARTDATE_MILLIS_UTC = "startdate_millis_utc";
		public static final String NEXT_MILLIS = "next_millis";
		public static final String OFFSET_MILLIS_UTC_TO_LOCAL = "offset_millis_utc_to_local";
		public static final String SNOOZE_MINUTES = "snooze_minutes";
		public static final String AUTOSTOP_SECONDS = "autostop_seconds";
		public static final String REPEAT_ID = RepeatData.Columns.REPEAT_ID;
		public static final String EVERYWEEK_EXCLUDE_MASK = RepeatData.Columns.EVERYWEEK_EXCLUDE_MASK;
		public static final String EVERYMONTH_INCLUDE_MASK = RepeatData.Columns.EVERYMONTH_INCLUDE_MASK;
		public static final String SCHEDULE_WORKDAYS = RepeatData.Columns.SCHEDULE_WORKDAYS;
		public static final String SCHEDULE_HOLIDAYS = RepeatData.Columns.SCHEDULE_HOLIDAYS;
		public static final String VOICE_FLAG = "voice_flag";
		public static final String VOICE_TEXT = "voice_text";
		public static final String VIBRATE_FLAG = "vibrate_flag";
		public static final String VIBRATE_DELAY_SECONDS = "vibrate_delay_seconds";
		public static final String VIBRATE_PATTERN_TEXT = "vibrate_pattern_text";
		public static final String SOUND_FLAG = "sound_flag";
		public static final String SOUND_DELAY_SECONDS = "sound_delay_seconds";
		public static final String SOUND_SOURCE_ID = "sound_source_id";
		public static final String SOUND_FILE_URI = "sound_file_uri";
		public static final String SOUND_FOLDER = "sound_folder";
		public static final String FADE_IN_SECONDS = "fade_in_seconds";
		public static final String VOLUME_PERCENT = "volume_percent";
		public static final String INSERT_DATETIME = CustomTable.Columns.INSERT_DATETIME;
		// @formatter:on
	}

	public interface Structure extends Columns, Constraints {

		// @formatter:off
		public static final ColumnInfo[] COLUMNS = new ColumnInfo[] 
			{ new ColumnInfo(ID, "INTEGER", "PRIMARY KEY AUTOINCREMENT NOT NULL")
			, new ColumnInfo(STATE_ID, "INTEGER", "NOT NULL DEFAULT " + STATE_DEFAULT)
			, new ColumnInfo(LOCK_FLAG, "INTEGER", "NOT NULL DEFAULT " + LOCK_FLAG_DEFAULT)
			, new ColumnInfo(NAME, "TEXT")
			// Time
			, new ColumnInfo(TIME_MINUTES, "INTEGER", "NOT NULL DEFAULT " + TIME_MINUTES_DEFAULT)
			, new ColumnInfo(STARTDATE_MILLIS_UTC, "LONG", "NOT NULL DEFAULT " + Misc.currentDateMillis(Misc.TIMEZONE_UTC))
			, new ColumnInfo(NEXT_MILLIS, "LONG", "NOT NULL DEFAULT 0")
			, new ColumnInfo(OFFSET_MILLIS_UTC_TO_LOCAL, "INTEGER", "NOT NULL DEFAULT 0")
			// Snooze
			, new ColumnInfo(SNOOZE_MINUTES, "INTEGER", "NOT NULL DEFAULT " + SNOOZE_DEFAULT)
			// Autostop
			, new ColumnInfo(AUTOSTOP_SECONDS, "INTEGER", "NOT NULL DEFAULT " + AUTOSTOP_DEFAULT)
			// Repeat
			, new ColumnInfo(REPEAT_ID, "INTEGER", "NOT NULL DEFAULT " + REPEAT_DEFAULT)
			, new ColumnInfo(EVERYWEEK_EXCLUDE_MASK, "INTEGER", "NOT NULL DEFAULT " + EVERYWEEK_EXCLUDE_MASK_DEFAULT)
			, new ColumnInfo(EVERYMONTH_INCLUDE_MASK, "INTEGER", "NOT NULL DEFAULT " + EVERYMONTH_INCLUDE_MASK_DEFAULT)
			, new ColumnInfo(SCHEDULE_WORKDAYS, "INTEGER", "NOT NULL DEFAULT " + SCHEDULE_WORKDAYS_DEFAULT)
			, new ColumnInfo(SCHEDULE_HOLIDAYS, "INTEGER", "NOT NULL DEFAULT " + SCHEDULE_HOLIDAYS_DEFAULT)
			// Voice
			, new ColumnInfo(VOICE_FLAG, "INTEGER", "NOT NULL DEFAULT " + VOICE_FLAG_DEFAULT)
			, new ColumnInfo(VOICE_TEXT, "TEXT")
			// Vibrate
			, new ColumnInfo(VIBRATE_FLAG, "INTEGER", "NOT NULL DEFAULT " + VIBRATE_FLAG_DEFAULT)
			, new ColumnInfo(VIBRATE_DELAY_SECONDS, "INTEGER", "NOT NULL DEFAULT " + ALERT_DELAY_DEFAULT)
			, new ColumnInfo(VIBRATE_PATTERN_TEXT, "TEXT")
			// Sound
			, new ColumnInfo(SOUND_FLAG, "INTEGER", "NOT NULL DEFAULT " + SOUND_FLAG_DEFAULT)
			, new ColumnInfo(SOUND_SOURCE_ID, "INTEGER", "NOT NULL DEFAULT " + SOUND_SOURCE_DEFAULT)
			, new ColumnInfo(SOUND_FILE_URI, "TEXT")
			, new ColumnInfo(SOUND_FOLDER, "TEXT")
			, new ColumnInfo(SOUND_DELAY_SECONDS, "INTEGER", "NOT NULL DEFAULT " + ALERT_DELAY_DEFAULT)
			, new ColumnInfo(FADE_IN_SECONDS, "INTEGER", "NOT NULL DEFAULT " + FADE_IN_DEFAULT)
			, new ColumnInfo(VOLUME_PERCENT, "BYTE", "NOT NULL DEFAULT " + VOLUME_DEFAULT)
			// INSERT
			, new ColumnInfo(INSERT_DATETIME, "DATETIME", "NOT NULL DEFAULT (datetime('now', 'localtime'))")
			};

		public static final TableInfo TABLE_INFO = new TableInfo(TABLE_NAME, COLUMNS, new TableCorrector());
		public static final String[] COLUMN_NAMES = TABLE_INFO.getColumnNames();
		// @formatter:on

	}

	public enum ColumnEnum {


		// @formatter:off
		ID(Columns.ID), 
		STATE_ID(Columns.STATE_ID), 
		LOCK_FLAG(Columns.LOCK_FLAG), 
		NAME(Columns.NAME), 
		TIME_MINUTES(Columns.TIME_MINUTES), 
		STARTDATE_MILLIS_UTC(Columns.STARTDATE_MILLIS_UTC),
		NEXT_MILLIS(Columns.NEXT_MILLIS), 
		OFFSET_MILLIS_UTC_TO_LOCAL(Columns.OFFSET_MILLIS_UTC_TO_LOCAL), 
		SNOOZE_MINUTES(Columns.SNOOZE_MINUTES), 
		AUTOSTOP_SECONDS(Columns.AUTOSTOP_SECONDS), 
		REPEAT_ID(Columns.REPEAT_ID), 
		EVERYWEEK_EXCLUDE_MASK(Columns.EVERYWEEK_EXCLUDE_MASK),
		EVERYMONTH_INCLUDE_MASK(Columns.EVERYMONTH_INCLUDE_MASK),
		SCHEDULE_WORKDAYS(Columns.SCHEDULE_WORKDAYS), 
		SCHEDULE_HOLIDAYS(Columns.SCHEDULE_HOLIDAYS),
		VOICE_FLAG(Columns.VOICE_FLAG), 
		VOICE_TEXT(Columns.VOICE_TEXT), 
		VIBRATE_FLAG(Columns.VIBRATE_FLAG), 
		VIBRATE_DELAY_SECONDS(Columns.VIBRATE_DELAY_SECONDS),
		VIBRATE_PATTERN_TEXT(Columns.VIBRATE_PATTERN_TEXT),
		SOUND_FLAG(Columns.SOUND_FLAG), 
		SOUND_SOURCE_ID(Columns.SOUND_SOURCE_ID),
		SOUND_FILE_URI(Columns.SOUND_FILE_URI), 
		SOUND_FOLDER(Columns.SOUND_FOLDER),
		SOUND_DELAY_SECONDS(Columns.SOUND_DELAY_SECONDS), 
		FADE_IN_SECONDS(Columns.FADE_IN_SECONDS), 
		VOLUME_PERCENT(Columns.VOLUME_PERCENT);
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

	public interface Constraints extends CustomTable.Constraints, RepeatData.Constraints {

		public final static int TEST_WITH_LOCK_SECONDS = 10;

		// State
		public static final int STATE_INVALID = -1;
		public static final int STATE_OFF = 0;
		public static final int STATE_ON = 1;
		public static final int STATE_SNOOZE = 2;
		public static final int STATE_DEFAULT = STATE_OFF;

		public static final String WHERE_LIST_ALARMS = Columns.ID + ">0";
		public static final String ORDER_LIST_ALARMS = Columns.TIME_MINUTES + ", " + Columns.ID;

		public static final String WHERE_ACTIVE_ALARMS = Columns.STATE_ID + ">" + STATE_OFF;
		public static final String ORDER_ACTIVE_ALARMS = Columns.NEXT_MILLIS + "," + Columns.ID;

		public enum StateParam {
			// @formatter:off
			OFF(STATE_OFF, R.drawable.list_alarm_state_off, 0), 
			ON(STATE_ON, R.drawable.list_alarm_state_on, Color.GREEN), 
			SNOOZE(STATE_SNOOZE, R.drawable.list_alarm_state_snooze, Color.YELLOW);
			// @formatter:off
			public final int stateId;
			public final int color;
			public final int drawableId;

			StateParam(int id, int drawableId, int color) {
				this.stateId = id;
				this.drawableId = drawableId;
				this.color = color;
			}

			public boolean isActive() {
				return stateId == STATE_ON || stateId == STATE_SNOOZE;
			}

			public static StateParam getParam(int id) {
				for (StateParam param : values()) {
					if (param.stateId == id)
						return param;
				}
				return OFF;
			}

			public static int getIndex(int id) {
				StateParam[] values = values();
				for (int i = 0; i < values.length; i++) {
					if (values[i].stateId == id)
						return i;
				}
				return 0;
			}

			public static int adjustStateId(int value) {
				for (StateParam param : values())
					if (param.stateId == value)
						return value;
				return STATE_DEFAULT;
			}
			
			public String getMinutesText(Context context, int minutes, long alertMillis, int minutesTextMask) {
				if (stateId == Tables.Alarms.Constraints.STATE_SNOOZE)
					minutes = Misc.convertMillisToMinutes(alertMillis);
				return Misc.getMinutesText(context, minutes, minutesTextMask);
			}
			
		}

		// Time
		public static final int TIME_MINUTES_DEFAULT = Misc
				.convertTimeToMinutes(12, 0);

		// Snooze
		public static final int SNOOZE_OFF = 0;
		public static final int SNOOZE_MIN = 0;
		public static final int SNOOZE_DEFAULT = SNOOZE_OFF;
//		public static final int SNOOZE_MAX = 3 * 60;
//		public static final int SNOOZE_STEP = 5;
//		public static final IntStepParams SNOOZE_PARAMS = new IntStepParams(
//				SNOOZE_MIN,
//				SNOOZE_MAX,
//				SNOOZE_STEP,
//				true);
		public static final IntArrayParams SNOOZE_PARAMS =
		new IntArrayParams(new int[]
				{ 0, 3, 5, 10, 15, 20, 30, 45
						, 60, 60+30
						, 2*60, 2*60+30
						, 3*60, 3*60+30
						, 4*60, 4*60+30
						, 5*60, 5*60+30
						, 6*60
						, 7*60
						, 8*60
						, 9*60
						, 10*60
						, 11*60
						, 12*60
				});

		// Autostop
		public static final int AUTOSTOP_OFF = 0;
		public static final int AUTOSTOP_DEFAULT = 15*60; // AUTOSTOP_OFF; забыл телефон дома и он играл непереставая
		// @formatter:off
		public static final IntArrayParams AUTOSTOP_PARAMS =
				new IntArrayParams(new int[] {
						0, 3, 5, 10, 15, 20, 24, 30, 45, 60,
						2*60, 3*60, 4*60, 5*60, 10*60, 15*60, 30*60, 60*60 });
		// @formatter:on

		// Voice
		public static final int VOICE_FLAG_DEFAULT = 0;

		// Alert Delay
		public static final int ALERT_DELAY_OFF = 0;
		public static final int ALERT_DELAY_DEFAULT = ALERT_DELAY_OFF;
		public static final IntArrayParams ALERT_DELAY_PARAMS =
				new IntArrayParams(new int[] {
						0, 3, 5, 10, 15, 20, 30, 45, 60,
						2*60, 2*60+30, 3*60, 4*60, 5*60 });

		// Vibrate
		public static final int VIBRATE_FLAG_DEFAULT = 1;
		public static final String VIBRATE_PATTERN_TEXT_DEFAULT = "1000 1000 1000 1000 1000";
		public static final long[] VIBRATE_PATTERN_LONGS_DEFAULT = new long[] { 1000L, 1000L,
				1000L, 1000L, 1000L };

		// Sound
		public static final int SOUND_FLAG_DEFAULT = 1;
		public static final int SOUND_SOURCE_FILE = 1;
		public static final int SOUND_SOURCE_FOLDER = 50;
		public static final int SOUND_SOURCE_DEFAULT = SOUND_SOURCE_FILE;

		public enum SoundSourceParam {
			// @formatter:off
			FILE(SOUND_SOURCE_FILE, R.string.file),
			FOLDER(SOUND_SOURCE_FOLDER, R.string.folder);
			// @formatter:on
			public final int id;
			public final int nameResId;

			SoundSourceParam(int id, int nameResId) {
				this.id = id;
				this.nameResId = nameResId;
			}

			public static SoundSourceParam getParam(int id) {
				for (SoundSourceParam param : values()) {
					if (param.id == id)
						return param;
				}
				return FILE;
			}

			public static int getIndexById(int id) {
				SoundSourceParam[] values = values();
				for (int i = 0; i < values.length; i++) {
					if (values[i].id == id)
						return i;
				}
				return 0;
			}

			public static int getIdByIndex(int index) {
				SoundSourceParam[] values = values();
				if (index < 0)
					index = 0;
				else if (index >= values.length)
					index = values.length - 1;
				return values[index].id;
			}

			public static int adjustValue(int value) {
				for (SoundSourceParam param : values()) {
					if (param.id == value)
						return value;
				}
				return SOUND_SOURCE_DEFAULT;
			}

			public String getName(Context context) {
				return context.getString(nameResId);
			}

			public static String[] getNames(Context context) {
				SoundSourceParam[] params = values();
				String[] names = new String[params.length];
				for (int i = 0; i < names.length; i++)
					names[i] = params[i].getName(context);
				return names;
			}

			public static int getIndexById(long id) {
				SoundSourceParam[] values = values();
				for (int i = 0; i < values.length; i++) {
					if (values[i].id == id)
						return i;
				}
				return 0;
			}

			public static SoundSourceParam getItemById(long id) {
				return SoundSourceParam.values()[getIndexById(id)];
			}

		}

		// Fade-in
		public static final int FADE_IN_OFF = 0;
		public static final int FADE_IN_MIN = 0;
		public static final int FADE_IN_MAX = 120;
		public static final int FADE_IN_STEP = 10;
		public static final int FADE_IN_DEFAULT = 30;
		public static final IntStepParams FADE_IN_PARAMS = new IntStepParams(FADE_IN_MIN,
				FADE_IN_MAX, FADE_IN_STEP);

		// Volume
		public static final int VOLUME_OFF = 0;
		public static final int VOLUME_MIN = 0;
		public static final int VOLUME_MAX = 100;
		public static final int VOLUME_STEP = 10;
		public static final int VOLUME_DEFAULT = VOLUME_MAX;
		public static final IntStepParams VOLUME_PARAMS = new IntStepParams(VOLUME_MIN, VOLUME_MAX,
				VOLUME_STEP);

	}

	class TableCorrector implements TableInfo.Corrector {
		@Override
		public void onBeforeUpgrade(SQLiteDatabase db, int oldVersion, int newVersion,
				TableInfo tableInfo) {
			if (oldVersion < 23) {
				// @formatter:off
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.SOUND_DELAY_SECONDS.columnInfo, "tone_delay_seconds");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.SOUND_SOURCE_ID.columnInfo, "tone_source_id");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.SOUND_FILE_URI.columnInfo, "tone_uri");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.SOUND_FOLDER.columnInfo, "tone_folder");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.FADE_IN_SECONDS.columnInfo, "fade_seconds");
				// @formatter:on
			}
			if (oldVersion < 25) {
				// @formatter:off
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.EVERYWEEK_EXCLUDE_MASK.columnInfo, "everyday_exclude_mask");
				// @formatter:on
			}
			if (oldVersion < 26) {
				// @formatter:off
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.NEXT_MILLIS.columnInfo, "alert_millis");
				// @formatter:on
			}
			if (oldVersion < 28) {
				// @formatter:off
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.VIBRATE_FLAG.columnInfo, "alert_mask", "(alert_mask & 2) == 2");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.SOUND_FLAG.columnInfo, "alert_mask", "(alert_mask & 1) == 1");
				// @formatter:on
			}
			if (oldVersion < 29) {
				// @formatter:off
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.STARTDATE_MILLIS_UTC.columnInfo, 
						"schedule_startdate_millis",
						"case schedule_startdate_millis when 0 then " + 
								Misc.currentDateMillis(Misc.TIMEZONE_UTC) + 
								" else schedule_startdate_millis / " + DateUtils.DAY_IN_MILLIS + " * " + DateUtils.DAY_IN_MILLIS +
								" end");
				// @formatter:on
			}
			if (oldVersion < 30) {
				// @formatter:off
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.OFFSET_MILLIS_UTC_TO_LOCAL.columnInfo, 
						Columns.ID,
						"" + Misc.offsetMillisUtcToLocal(System.currentTimeMillis()));
				// @formatter:on
			}

		}
	}

}
