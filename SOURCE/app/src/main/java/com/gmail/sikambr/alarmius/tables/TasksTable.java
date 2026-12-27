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

interface TasksTable {

	public static final Uri TABLE_CONTENT_URI = DatabaseProvider.CONTENT_URI_TASKS;
	public static final int TABLE_LOADER_ID = Setup.LOADER_TASKS;

	public static final String TABLE_NAME = "tasks";
	
	public interface Structure extends Columns, Constraints {

		// @formatter:off
		public static final ColumnInfo[] COLUMNS = new ColumnInfo[] 
			{ new ColumnInfo(ID, "INTEGER", "PRIMARY KEY AUTOINCREMENT NOT NULL")
			, new ColumnInfo(STATE_ID, "INTEGER", "NOT NULL DEFAULT " + STATE_DEFAULT)
			, new ColumnInfo(LOCK_FLAG, "INTEGER", "NOT NULL DEFAULT " + LOCK_FLAG_DEFAULT)
			, new ColumnInfo(NAME, "TEXT")
			// Notify
			, new ColumnInfo(NOTIFY_FLAG, "INTEGER", "NOT NULL DEFAULT " + NOTIFY_FLAG_DEFAULT)
			, new ColumnInfo(NOTIFY_START_MILLIS, "LONG", "NOT NULL DEFAULT " + Misc.currentMinuteMillis())
			, new ColumnInfo(NOTIFY_NEXT_MILLIS, "LONG", "NOT NULL DEFAULT " + NOTIFY_NEXT_MILLIS_DEFAULT)
			// Sound and Vibrate
			, new ColumnInfo(NOTIFY_SOUND_FLAG, "INTEGER", "NOT NULL DEFAULT " + NOTIFY_SOUND_FLAG)
			, new ColumnInfo(NOTIFY_VIBRATE_FLAG, "INTEGER", "NOT NULL DEFAULT " + NOTIFY_VIBRATE_FLAG)
			// Repeat
			, new ColumnInfo(REPEAT_ID, "INTEGER", "NOT NULL DEFAULT " + REPEAT_DEFAULT)
			, new ColumnInfo(EVERYWEEK_EXCLUDE_MASK, "INTEGER", "NOT NULL DEFAULT " + EVERYWEEK_EXCLUDE_MASK_DEFAULT)
			, new ColumnInfo(EVERYMONTH_INCLUDE_MASK, "INTEGER", "NOT NULL DEFAULT " + EVERYMONTH_INCLUDE_MASK_DEFAULT)
			, new ColumnInfo(SCHEDULE_WORKDAYS, "INTEGER", "NOT NULL DEFAULT " + SCHEDULE_WORKDAYS_DEFAULT)
			, new ColumnInfo(SCHEDULE_HOLIDAYS, "INTEGER", "NOT NULL DEFAULT " + SCHEDULE_HOLIDAYS_DEFAULT)
			// Insert_datetime
			, new ColumnInfo(INSERT_DATETIME, "DATETIME", "NOT NULL DEFAULT (datetime('now', 'localtime'))")
			};

		public static final TableInfo TABLE_INFO = new TableInfo(TABLE_NAME, COLUMNS, new TableCorrector());
		public static final String[] COLUMN_NAMES = TABLE_INFO.getColumnNames();
		// @formatter:on

	}

	public interface Columns {
		// @formatter:off
		public static final String ID = CustomTable.Columns.ID;
		public static final String STATE_ID = "state_id";
		public static final String LOCK_FLAG = CustomTable.Columns.LOCK_FLAG;
		public static final String NAME = CustomTable.Columns.NAME;
		// Notify
		public static final String NOTIFY_FLAG = "notify_flag";
		public static final String NOTIFY_START_MILLIS = "notify_start_millis";
		public static final String NOTIFY_NEXT_MILLIS = "notify_next_millis";
		// Sound and Vibrate
		public static final String NOTIFY_SOUND_FLAG = "notify_sound_flag";
		public static final String NOTIFY_VIBRATE_FLAG = "notify_vibrate_flag";
		// Repeat
		public static final String REPEAT_ID = RepeatData.Columns.REPEAT_ID;
		public static final String EVERYWEEK_EXCLUDE_MASK = RepeatData.Columns.EVERYWEEK_EXCLUDE_MASK;
		public static final String EVERYMONTH_INCLUDE_MASK = RepeatData.Columns.EVERYMONTH_INCLUDE_MASK;
		public static final String SCHEDULE_WORKDAYS = RepeatData.Columns.SCHEDULE_WORKDAYS;
		public static final String SCHEDULE_HOLIDAYS = RepeatData.Columns.SCHEDULE_HOLIDAYS;
		// Insert_Datetime
		public static final String INSERT_DATETIME = CustomTable.Columns.INSERT_DATETIME;
		// @formatter:on
	}

	public enum ColumnEnum {
		// @formatter:off
		ID(Columns.ID), 
		STATE_ID(Columns.STATE_ID),
		LOCK_FLAG(Columns.LOCK_FLAG),
		NAME(Columns.NAME), 
		NOTIFY_FLAG(Columns.NOTIFY_FLAG), 
		NOTIFY_START_MILLIS(Columns.NOTIFY_START_MILLIS), 
		NOTIFY_NEXT_MILLIS(Columns.NOTIFY_NEXT_MILLIS),
		NOTIFY_SOUND_FLAG(Columns.NOTIFY_SOUND_FLAG), 
		NOTIFY_VIBRATE_FLAG(Columns.NOTIFY_VIBRATE_FLAG), 
		REPEAT_ID(Columns.REPEAT_ID), 
		EVERYWEEK_EXCLUDE_MASK(Columns.EVERYWEEK_EXCLUDE_MASK),
		EVERYMONTH_INCLUDE_MASK(Columns.EVERYMONTH_INCLUDE_MASK),
		SCHEDULE_WORKDAYS(Columns.SCHEDULE_WORKDAYS), 
		SCHEDULE_HOLIDAYS(Columns.SCHEDULE_HOLIDAYS);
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
		public static final int STATE_DONE = 0;
		public static final int STATE_ACTIVE = 1;
		public static final int STATE_DEFAULT = STATE_DONE;

		public static final String WHERE_LIST_TASKS = Columns.ID + ">0";
		public static final String ORDER_LIST_TASKS = Columns.STATE_ID + " desc, "
				+ Columns.NOTIFY_FLAG + ", " + Columns.NOTIFY_NEXT_MILLIS;
		
		public static final String WHERE_ACTIVE_NOTIFY_TASKS = Columns.STATE_ID + ">" + STATE_DONE
				+ " and " + Columns.NOTIFY_FLAG + "=1";
		public static final String ORDER_ACTIVE_NOTIFY_TASKS = Columns.STATE_ID + " desc, "
				+ Columns.NOTIFY_FLAG + " desc," + Columns.NOTIFY_NEXT_MILLIS;

		public enum StateParam {
			// @formatter:off
			DONE(STATE_DONE, R.drawable.list_task_state_done, 0), 
			ACTIVE(STATE_ACTIVE, R.drawable.list_task_state_active, Color.GREEN);
			// @formatter:off
			public final int stateId;
			private final int color;
			public final int drawableId;

			StateParam(int id, int drawableId, int color) {
				this.stateId = id;
				this.drawableId = drawableId;
				this.color = color;
			}

			public boolean isActive() {
				return stateId == STATE_ACTIVE;
			}

			public int getColor(boolean notifyFlag) {
				if (stateId == STATE_ACTIVE && !notifyFlag)
					return Color.CYAN;
				return color;
			}
			
			public static StateParam getParam(int id) {
				for (StateParam param : values()) {
					if (param.stateId == id)
						return param;
				}
				return DONE;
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

		}

		// Notify
		public static final int NOTIFY_FLAG_DEFAULT = 1;
		public static final int NOTIFY_NEXT_MILLIS_DEFAULT = 0;
		public static final int NOTIFY_SOUND_FLAG_DEFAULT = 1;
		public static final int NOTIFY_VIBRATE_FLAG_DEFAULT = 1;

	}

	class TableCorrector implements TableInfo.Corrector {
		@Override
		public void onBeforeUpgrade(SQLiteDatabase db, int oldVersion, int newVersion,
				TableInfo tableInfo) {
			/*
			if (oldVersion < 23) {
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.SOUND_DELAY_SECONDS.columnInfo,
						"tone_delay_seconds");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.SOUND_SOURCE_ID.columnInfo,
						"tone_source_id");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.SOUND_FILE_URI.columnInfo,
						"tone_uri");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.SOUND_FOLDER.columnInfo,
						"tone_folder");
				tableInfo.addColumnBeforeUpgrade(db, ColumnEnum.FADE_IN_SECONDS.columnInfo,
						"fade_seconds");
			}*/
		}
	}

}
