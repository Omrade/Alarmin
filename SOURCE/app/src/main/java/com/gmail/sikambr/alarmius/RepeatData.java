package com.gmail.sikambr.alarmius;

import java.util.Calendar;
import java.util.concurrent.TimeUnit;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.os.Parcel;
import android.text.format.DateUtils;

import com.gmail.sikambr.alarmius.tables.CustomTable;

public class RepeatData implements CustomTable {

	private int changeFields = 0;

	private int repeatId;
	private int everyweekExcludeMask;
	private int everymonthIncludeMask;
	private int scheduleWorkdays;
	private int scheduleHolidays;

	enum ColumnEnum {
		REPEAT_ID, EVERYWEEK_EXCLUDE_MASK, EVERYMONTH_INCLUDE_MASK, SCHEDULE_WORKDAYS,
		SCHEDULE_HOLIDAYS
	};

	public interface Columns {
		public static final String REPEAT_ID = "repeat_id";
		public static final String EVERYWEEK_EXCLUDE_MASK = "everyweek_exclude_mask";
		public static final String EVERYMONTH_INCLUDE_MASK = "everymonth_include_mask";
		public static final String SCHEDULE_WORKDAYS = "schedule_workdays";
		public static final String SCHEDULE_HOLIDAYS = "schedule_holidays";
	}

	public interface Constraints {

		public static final int REPEAT_OFF = 0;
		public static final int REPEAT_DISPOSABLE = 25;
		public static final int REPEAT_EVERYDAY = 50;
		public static final int REPEAT_EVERYWEEK = 100;
		public static final int REPEAT_EVERYMONTH = 150;
		public static final int REPEAT_SCHEDULE = 200;
		public static final int REPEAT_DEFAULT = REPEAT_OFF;

		// @formatter:off
		public enum RepeatParam {
			OFF(REPEAT_OFF, R.string.repeat_no),
			DISPOSABLE(REPEAT_DISPOSABLE, R.string.repeat_disposable),
			EVERYDAY(REPEAT_EVERYDAY, R.string.repeat_everyday),
			EVERYWEEK(REPEAT_EVERYWEEK, R.string.repeat_everyweek),
			EVERYMONTH(REPEAT_EVERYMONTH, R.string.repeat_everymonth),
			SCHEDULE(REPEAT_SCHEDULE, R.string.repeat_schedule);
			public final int id;
			public final int nameId;
			RepeatParam(int id, int nameId) {
				this.id = id;
				this.nameId = nameId;
			}
			public static RepeatParam getParam(int id) {
				for (RepeatParam param : values()) {
					if (param.id == id)
						return param;
				}
				return OFF;
			}
			public static int getIndexById(int id) {
				RepeatParam[] values = values();
				for (int i = 0; i < values.length; i++) {
					if (values[i].id == id)
						return i;
				}
				return 0;
			}
			public static int getIdByIndex(int index) {
				RepeatParam[] values = values();
				if (index < 0) index = 0;
				else if (index >= values.length) index = values.length-1;
				return values[index].id;
			}
			public static int adjustValue(int value) {
				for (RepeatParam param : values()) {
					if (param.id == value)
						return value;
				}
				return REPEAT_DEFAULT;
			}
			public String getName(Context context) {
				return context.getString(nameId);
			}
			public static String[] getNames(Context context) {
				RepeatParam[] params = values();
				String[] names = new String[params.length];
				for (int i = 0; i < names.length; i++)
					names[i] = params[i].getName(context);
				return names;
			}
		}
		// @formatter:on

		// Everyweek
		public static final int EVERYWEEK_EXCLUDE_INDEX_MIN = 0;
		public static final int EVERYWEEK_EXCLUDE_INDEX_MAX = 6;
		public static final int EVERYWEEK_EXCLUDE_MASK_MIN = 0;
		public static final int EVERYWEEK_EXCLUDE_MASK_MAX = Misc.getSignBits(7) - 1;
		public static final int EVERYWEEK_EXCLUDE_MASK_DEFAULT =
				(1 << (Calendar.SUNDAY - 1) | 1 << (Calendar.SATURDAY - 1));

		// Everymonth
		public static final int EVERYMONTH_DAY_MIN = 1;
		public static final int EVERYMONTH_DAY_MAX = 28;
		public static final int EVERYMONTH_INDEX_MIN = EVERYMONTH_DAY_MIN - 1;
		public static final int EVERYMONTH_INDEX_MAX = EVERYMONTH_DAY_MAX - 1;
		public static final int EVERYMONTH_INCLUDE_MASK_ALL = Misc.getSignBits(EVERYMONTH_DAY_MAX);
		public static final int EVERYMONTH_INCLUDE_MASK_DEFAULT = 1;

		// Schedule
		public static final int SCHEDULE_DAYS_MIN = 1;
		public static final int SCHEDULE_DAYS_MAX = 14;
		public static final int SCHEDULE_WORKDAYS_DEFAULT = 5;
		public static final int SCHEDULE_HOLIDAYS_DEFAULT = 2;
		public static final CustomTable.Constraints.IntStepParams SCHEDULE_DAYS_PARAMS =
				new CustomTable.Constraints.IntStepParams(SCHEDULE_DAYS_MIN, SCHEDULE_DAYS_MAX);

	}

	public RepeatData() {}

	public void readFromParcel(Parcel source) {
		changeFields = source.readInt();
		repeatId = source.readInt();
		everyweekExcludeMask = source.readInt();
		everymonthIncludeMask = source.readInt();
		scheduleWorkdays = source.readInt();
		scheduleHolidays = source.readInt();
	}

	public void writeToParcel(Parcel dest, int flags) {
		dest.writeInt(changeFields);
		dest.writeInt(repeatId);
		dest.writeInt(everyweekExcludeMask);
		dest.writeInt(everymonthIncludeMask);
		dest.writeInt(scheduleWorkdays);
		dest.writeInt(scheduleHolidays);
	}

	public boolean readFromCursor(Cursor cursor, String column, int index) {
		int saveChangeFields = changeFields;
		// @formatter:off
		if (column.equals(Columns.REPEAT_ID))					setRepeatId(cursor.getInt(index));
		else if (column.equals(Columns.EVERYWEEK_EXCLUDE_MASK)) setEveryweekExcludeMask(cursor.getInt(index));
		else if (column.equals(Columns.EVERYMONTH_INCLUDE_MASK))setEverymonthIncludeMask(cursor.getInt(index));
		else if (column.equals(Columns.SCHEDULE_WORKDAYS)) 		setScheduleWorkdays(cursor.getInt(index));
		else if (column.equals(Columns.SCHEDULE_HOLIDAYS)) 		setScheduleHolidays(cursor.getInt(index));
		else return false;
		// @formatter:on
		changeFields = saveChangeFields;
		return true;
	}

	public void setDefaultValues() {
		repeatId = Constraints.REPEAT_DEFAULT;
		everyweekExcludeMask = Constraints.EVERYWEEK_EXCLUDE_MASK_DEFAULT;
		everymonthIncludeMask = Constraints.EVERYMONTH_INCLUDE_MASK_DEFAULT;
		scheduleWorkdays = Constraints.SCHEDULE_WORKDAYS_DEFAULT;
		scheduleHolidays = Constraints.SCHEDULE_HOLIDAYS_DEFAULT;
	}

	public long calcNextMillis(long startMillis, long currentMillis) {
		
		// startCalendar
		Calendar startCalendar = Calendar.getInstance();
		startCalendar.setTimeInMillis(startMillis);
		
		// nextCalendar
		Calendar nextCalendar = Calendar.getInstance();
		nextCalendar.setTimeInMillis(startMillis > currentMillis ? startMillis : currentMillis);
		Misc.clearSecondFields(nextCalendar);
		nextCalendar.set(Calendar.HOUR_OF_DAY, startCalendar.get(Calendar.HOUR_OF_DAY));
		nextCalendar.set(Calendar.MINUTE, startCalendar.get(Calendar.MINUTE));

		while (nextCalendar.getTimeInMillis() <= currentMillis) {
			nextCalendar.add(Calendar.DAY_OF_MONTH, 1); // +1 day
		}

		switch (getRepeatId()) {
		case Constraints.REPEAT_EVERYDAY: {
			return nextCalendar.getTimeInMillis();
		}
		case Constraints.REPEAT_EVERYWEEK: {
			for (int i = 0; i < 60; i++) {
				if (!isEveryweekExclude(nextCalendar.get(Calendar.DAY_OF_WEEK)))
					return nextCalendar.getTimeInMillis();
				nextCalendar.add(Calendar.DAY_OF_MONTH, 1); // +1 day
			}
			break;
		}
		case Constraints.REPEAT_EVERYMONTH: {
			for (int i = 0; i < 60; i++) {
				if (isEverymonthInclude(nextCalendar.get(Calendar.DAY_OF_MONTH)))
					return nextCalendar.getTimeInMillis();
				nextCalendar.add(Calendar.DAY_OF_MONTH, 1); // +1 day
			}
			break;
		}
		case Constraints.REPEAT_SCHEDULE: {
			long startDateMillis = Misc.startDateMillis(startMillis, Misc.TIMEZONE_UTC);
			for (int i = 0; i < 60; i++) {
				long days =
						TimeUnit.MILLISECONDS.toDays(
								Misc.startDateMillis(nextCalendar.getTimeInMillis(), Misc.TIMEZONE_UTC)
								- startDateMillis);
				if (days < 0) {
					nextCalendar.add(Calendar.DAY_OF_MONTH, (int)-days); // +1 day
					return nextCalendar.getTimeInMillis();
				}
				long mod = (days % (scheduleWorkdays + scheduleHolidays));
				if (mod < scheduleWorkdays)
					return nextCalendar.getTimeInMillis();
				nextCalendar.add(Calendar.DAY_OF_MONTH, 1); // +1 day
			}
			break;
		}
		default:
			return nextCalendar.getTimeInMillis();
		}

		return 0;
	}

	public void putContentValues(ContentValues values) {
		if (isFieldChanged(ColumnEnum.REPEAT_ID))
			values.put(Columns.REPEAT_ID, getRepeatId());
		if (isFieldChanged(ColumnEnum.EVERYWEEK_EXCLUDE_MASK))
			values.put(Columns.EVERYWEEK_EXCLUDE_MASK,
					adjustEveryweekExcludeMask(getEveryweekExcludeMask()));
		if (isFieldChanged(ColumnEnum.EVERYMONTH_INCLUDE_MASK))
			values.put(Columns.EVERYMONTH_INCLUDE_MASK,
					adjustEverymonthIncludeMask(getEverymonthIncludeMask()));
		if (isFieldChanged(ColumnEnum.SCHEDULE_WORKDAYS))
			values.put(Columns.SCHEDULE_WORKDAYS, getScheduleWorkdays());
		if (isFieldChanged(ColumnEnum.SCHEDULE_HOLIDAYS))
			values.put(Columns.SCHEDULE_HOLIDAYS, getScheduleHolidays());
	}

	private void includeChangeField(ColumnEnum column) {
		assert column != null;
		changeFields |= (1 << column.ordinal());
	}

	private boolean isFieldChanged(ColumnEnum column) {
		assert column != null;
		int mask = 1 << column.ordinal();
		return ((changeFields & mask) == mask);
	}

	public int getRepeatId() {
		return repeatId;
	}

	public void setRepeatId(int value) {
		includeChangeField(ColumnEnum.REPEAT_ID);
		this.repeatId = Constraints.RepeatParam.adjustValue(value);
	}

	/*
	 * Everyweek
	 */
	public int getEveryweekExcludeMask() {
		return everyweekExcludeMask;
	}

	public void setEveryweekExcludeMask(int value) {
		includeChangeField(ColumnEnum.EVERYWEEK_EXCLUDE_MASK);
		everyweekExcludeMask = adjustEveryweekExcludeMask(value);
	}

	public void setEveryweek(int weekday, boolean exclude) {
		if (weekday < 1 || weekday > 7)
			return;
		includeChangeField(ColumnEnum.EVERYWEEK_EXCLUDE_MASK);
		if (exclude)
			everyweekExcludeMask |= 1 << (weekday - 1);
		else
			everyweekExcludeMask &= ~(1 << (weekday - 1));
	}

	public boolean isEveryweekExclude(int weekday) {
		return isEveryweekExclude(everyweekExcludeMask, weekday);
	}

	public static boolean isEveryweekExclude(int mask, int weekday) {
		return ((mask & (1 << (weekday - 1))) != 0);
	}

	public static int adjustEveryweekExcludeMask(int value) {
		if (value < Constraints.EVERYWEEK_EXCLUDE_MASK_MIN)
			value = Constraints.EVERYWEEK_EXCLUDE_MASK_MIN;
		else if (value > Constraints.EVERYWEEK_EXCLUDE_MASK_MAX)
			value = Constraints.EVERYWEEK_EXCLUDE_MASK_MAX;
		return value;
	}

	/*
	 * Everymonth
	 */
	public int getEverymonthIncludeMask() {
		return everymonthIncludeMask;
	}

	public void setEverymonthIncludeMask(int value) {
		includeChangeField(ColumnEnum.EVERYMONTH_INCLUDE_MASK);
		everymonthIncludeMask = adjustEverymonthIncludeMask(value);
	}

	public void setEverymonth(int day, boolean exclude) {
		if (day < 1 || day > 31)
			return;
		includeChangeField(ColumnEnum.EVERYMONTH_INCLUDE_MASK);
		if (exclude)
			everymonthIncludeMask |= 1 << (day - 1);
		else
			everymonthIncludeMask &= ~(1 << (day - 1));
	}

	public boolean isEverymonthInclude(int day) {
		return isEverymonthInclude(everymonthIncludeMask, day);
	}

	public static boolean isEverymonthInclude(int mask, int day) {
		return ((mask & (1 << (day - 1))) != 0);
	}

	public static int adjustEverymonthIncludeMask(int value) {
		// if (value < Constraints.EVERYMONTH_INCLUDE_MASK_MIN)
		// value = Constraints.EVERYMONTH_INCLUDE_MASK_MIN;
		// else if (value > Constraints.EVERYMONTH_INCLUDE_MASK_MAX)
		// value = Constraints.EVERYMONTH_INCLUDE_MASK_MAX;
		if (value == 0 || (value & Constraints.EVERYMONTH_INCLUDE_MASK_ALL) == 0)
			value = Constraints.EVERYMONTH_INCLUDE_MASK_DEFAULT;
		return value;
	}

	/*
	 * Workdays
	 */
	public int getScheduleWorkdays() {
		return scheduleWorkdays;
	}

	public void setScheduleWorkdays(int value) {
		includeChangeField(ColumnEnum.SCHEDULE_WORKDAYS);
		this.scheduleWorkdays = Constraints.SCHEDULE_DAYS_PARAMS.adjustValue(value);
	}

	/*
	 * Holidays
	 */
	public int getScheduleHolidays() {
		return scheduleHolidays;
	}

	public void setScheduleHolidays(int value) {
		includeChangeField(ColumnEnum.SCHEDULE_HOLIDAYS);
		this.scheduleHolidays = Constraints.SCHEDULE_DAYS_PARAMS.adjustValue(value);
	}

	/*
	 * ExtraInfoColumns
	 */
	public static class ExtraInfoColumns {
		final int repeatIdIndex;
		final int everyweekExcludeMaskIndex;
		final int everymonthIncludeMaskIndex;
		final int scheduleWorkdaysIndex;
		final int scheduleHolidaysIndex;
		final int firstDayOfWeek = Calendar.getInstance().getFirstDayOfWeek();
		final String[] weekdaysStrings = Misc.getShortWeekdays();

		public ExtraInfoColumns(int repeatIdIndex, int everyweekExcludeMaskIndex,
				int everymonthIncludeMaskIndex, int scheduleWorkdaysIndex, int scheduleHolidaysIndex) {
			this.repeatIdIndex = repeatIdIndex;
			this.everyweekExcludeMaskIndex = everyweekExcludeMaskIndex;
			this.everymonthIncludeMaskIndex = everymonthIncludeMaskIndex;
			this.scheduleWorkdaysIndex = scheduleWorkdaysIndex;
			this.scheduleHolidaysIndex = scheduleHolidaysIndex;
		}
	}

	/*
	 * addExtraInfo
	 */
	public static void addExtraInfo(Context context, StringBuilder buffer, Cursor cursor,
			ExtraInfoColumns colums) {

		final String KEY_DELIM = ": ";
		
		int repeatId = cursor.getInt(colums.repeatIdIndex);
		if (repeatId == Constraints.REPEAT_OFF || repeatId == Constraints.REPEAT_DISPOSABLE)
			return;

		switch (cursor.getInt(colums.repeatIdIndex)) {

		// Everyday
		case Constraints.REPEAT_EVERYDAY: {
			buffer.append(Constraints.RepeatParam.EVERYDAY.getName(context));
			buffer.append(Misc.EXTRA_TEXT_DELIM);
			break;
		}
		
		// Everyweek
		case Constraints.REPEAT_EVERYWEEK: {
			int excludeMask = cursor.getInt(colums.everyweekExcludeMaskIndex);
			int indexPrev = -1;
			int indexOut = -1;
			
			buffer.append(Constraints.RepeatParam.EVERYWEEK.getName(context));
			buffer.append(KEY_DELIM);
			
			for (int indexDay = 0; indexDay < 7; indexDay++) {
				int weekDay = Misc.adjustWeekDay(indexDay, colums.firstDayOfWeek);
				if (!RepeatData.isEveryweekExclude(excludeMask, weekDay)) {
					if (indexPrev == -1) {
						indexPrev = indexDay;
						indexOut = indexDay;
						buffer.append(colums.weekdaysStrings[weekDay]);
					} else if (indexPrev == (indexDay - 1)) {
						indexPrev++;
					} else {
						if (indexOut < indexPrev) {
							buffer.append('-');
							buffer.append(colums.weekdaysStrings[Misc.adjustWeekDay(indexPrev,
									colums.firstDayOfWeek)]);
						}
						buffer.append(Misc.EXTRA_TEXT_DELIM);
						buffer.append(colums.weekdaysStrings[weekDay]);
						indexPrev = indexDay;
						indexOut = indexDay;
					}
				}
			}
			if (indexPrev != -1) {
				if (indexOut < indexPrev) {
					buffer.append('-');
					buffer.append(colums.weekdaysStrings[Misc.adjustWeekDay(indexPrev,
							colums.firstDayOfWeek)]);
				}
				buffer.append(Misc.EXTRA_TEXT_DELIM);
			}
			break;
		}
		
		// Everymonth
		case Constraints.REPEAT_EVERYMONTH: {
			int includeMask = cursor.getInt(colums.everymonthIncludeMaskIndex);
			int dayPrev = -1;
			int dayOut = -1;

			buffer.append(Constraints.RepeatParam.EVERYMONTH.getName(context));
			buffer.append(KEY_DELIM);
			
			for (int day = Constraints.EVERYMONTH_DAY_MIN; day <= Constraints.EVERYMONTH_DAY_MAX; day++) {
				if (RepeatData.isEverymonthInclude(includeMask, day)) {
					if (dayPrev == -1) {
						dayPrev = day;
						dayOut = day;
						buffer.append(day);
					} else if (dayPrev == (day - 1)) {
						dayPrev++;
					} else {
						if (dayOut < dayPrev) {
							buffer.append('-');
							buffer.append(dayPrev);
						}
						buffer.append(Misc.EXTRA_TEXT_DELIM);
						buffer.append(day);
						dayPrev = day;
						dayOut = day;
					}
				}
			}
			if (dayPrev != -1) {
				if (dayOut < dayPrev) {
					buffer.append('-');
					buffer.append(dayPrev);
				}
				buffer.append(Misc.EXTRA_TEXT_DELIM);
			}
			break;
		}
		// Schedule
		case Constraints.REPEAT_SCHEDULE: {
			buffer.append(Constraints.RepeatParam.SCHEDULE.getName(context));
			buffer.append(KEY_DELIM);
			buffer.append(cursor.getInt(colums.scheduleWorkdaysIndex));
			buffer.append('/');
			buffer.append(cursor.getInt(colums.scheduleHolidaysIndex));
			buffer.append(Misc.EXTRA_TEXT_DELIM);
			break;
		}
		}

	}

}
