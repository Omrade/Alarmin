package com.omrade.alarmin;

import java.io.File;
import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import android.Manifest;
import android.R.bool;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import com.gmail.sikambr.alib.FileUtils;


public class Misc {

	public static final String EXTRA_TEXT_DELIM = ", ";

	/*
	 * Wakeup
	 */
	public static void setTimer(Context context, long millis, PendingIntent operation) {
		setTimer(context, millis, operation, null, null); 
	}
	public static void setTimer(Context context, long millis, PendingIntent operation, Class clazz, 
			String log) {
		setTimer(context, millis, operation, clazz, log, true); 
	}

	public static void setTimer(Context context, long millis, PendingIntent operation, Class clazz, 
			String log, boolean wakeup) {
		AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
		assert am != null;

		int type = wakeup ? AlarmManager.RTC_WAKEUP : AlarmManager.RTC;
        try {
            if (wakeup) am.setExactAndAllowWhileIdle(type, millis, operation);
            else am.setExact(type, millis, operation);
        } catch (SecurityException denied) {
            am.setAndAllowWhileIdle(type, millis, operation);
        }

        if (clazz == null)
			return;
		if (UserLog.isEnabled())
			UserLog.log(clazz, "AlarmManager.set()", log);
	}
	
	public static void cancelTimer(Context context, PendingIntent operation) {
		cancelTimer(context, operation, null);
	}

    public static void cancelTimer(Context context, PendingIntent operation, Class clazz) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        assert am != null;
        am.cancel(operation);
        if (clazz == null)
            return;
        if (UserLog.isEnabled())
            UserLog.log(clazz, "AlarmManager.cancel()");
    }

    public static void cancelTimer(Context context, PendingIntent operation, Class clazz, String suffix) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        assert am != null;
        am.cancel(operation);
        if (clazz == null)
            return;
        if (UserLog.isEnabled()) {
			String msg = "AlarmManager.cancel()";
			if (suffix != null) {
				if (!suffix.startsWith(" ")) {
					msg += " ";
				}
				msg = msg + suffix;
			}
			UserLog.log(clazz, msg);
		}
	}

	/*
	 * http://developer.android.com/reference/java/text/SimpleDateFormat.html E/EE/EEE:Tue,
	 * EEEE:Tuesday, EEEEE:T c/cc/ccc:Tue, cccc:Tuesday, ccccc:T
	 * 
	 * Не работает 5-ти символьный формат, так называемый tinyWeekdayNames *
	 * 
	 * 1E 2EE 3EEE 4EEEE 5EEEEE 6EEEEEE 1c 2cc 3ccc 4cccc 5ccccc 6cccccc 1пн 2пн 3пн 4понедельник
	 * 5понедельник 6понедельник 1Пн 2Пн 3Пн 4Понедельник 5Понедельник 6Понедельник 1Mon 2Mon 3Mon
	 * 4Monday 5Monday 6Monday 1Mon 2Mon 3Mon 4Monday 5Monday 6Monday
	 */
	public static String[] getShortWeekdays() {
		return new DateFormatSymbols().getShortWeekdays();
	}

	public static String getActionLastSegment(String action) {
		if (TextUtils.isEmpty(action))
			return action;
		int separatorIndex = action.lastIndexOf('.');
		return (separatorIndex < 0 ? action : action.substring(separatorIndex + 1, action.length()));
	}

	/**
	 * generateViewId adapted from View.java, Copyright (C) 2006 The Android Open Source Project, Apache-2.0.
	 */
	private static final AtomicInteger sNextGeneratedId = new AtomicInteger(1);

	public static int generateViewId() {
		for (;;) {
			final int result = sNextGeneratedId.get();
			// aapt-generated IDs have the high byte nonzero; clamp to the range under that.
			int newValue = result + 1;
			if (newValue > 0x00FFFFFF)
				newValue = 1; // Roll over to 1, not 0.
			if (sNextGeneratedId.compareAndSet(result, newValue)) {
				return result;
			}
		}
	}

	public static void shakeView(View v) {
		if (v == null)
			return;
		Animation shake = AnimationUtils.loadAnimation(v.getContext(), R.anim.shake);
		v.startAnimation(shake);
	}

	public static boolean intToBool(int value) {
		return (value == 1);
	}

	public static int boolToInt(boolean value) {
		return value ? 1 : 0;
	}

	public static int parseInt(String string, int defaultValue) {
		try {
			return Integer.parseInt(string);
		} catch (Exception e) {
			return defaultValue;
		}
	}

	public static boolean mediaUriExists(Context context, Uri uri) {
		if (uri == null)
			return false;
		if (ContentResolver.SCHEME_FILE.equals(uri.getScheme())) {
			return ((new File(uri.getPath())).exists());
		}
		final String[] COLUMNS = { MediaStore.MediaColumns.DATA };
		try {
			Cursor cursor = context.getContentResolver().query(uri, COLUMNS, null, null, null);
			try {
				if (cursor != null && cursor.getCount() == 1) {
					cursor.moveToFirst();
					return new File(cursor.getString(0)).exists();
				}
			} finally {
				if (cursor != null)
					cursor.close();
			}
        } catch (java.lang.SecurityException e) {
            MainActivity.LAST_REQUEST_PERMISSION = Manifest.permission.READ_EXTERNAL_STORAGE;
            context.startActivity(new Intent(context, MainActivity.class));
		} catch (Exception e) {
            return false;
        }
		return false;
	}

	public static void prepareSpinner(Context context, Spinner spinner, String[] list) {
		ArrayAdapter<String> adapter =
				new ArrayAdapter<String>(context, android.R.layout.simple_spinner_item, list);
		adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
		spinner.setAdapter(adapter);
	}

	public static String adjustString(CharSequence chars) {
		String s = null;
		if (chars != null) {
			s = chars.toString();
			s = s.trim();
			if (s.isEmpty())
				s = null;
		}
		return s;
	}

	public static int adjustWeekDay(int indexDay, int firstDayOfWeek) {
		indexDay += firstDayOfWeek;
		if (indexDay > 7)
			indexDay -= 7;
		return indexDay;
	}

	public static int getSignBits(int bitCount) {
		int value = 0;
		for (int i = 0; i < bitCount; i++) {
			value += 1 << i;
		}
		return value;
	}

	/*
	 * Minutes
	 */
	private static final int MIN_TIME_MINUTES = 0;
	private static final int MAX_TIME_MINUTES = 23 * 60 + 59;

	public static int adjustTimeMinutes(int minutes) {
		// @formatter: off
		if (minutes < MIN_TIME_MINUTES)
			minutes = 0;
		else if (minutes > MAX_TIME_MINUTES)
			minutes = MAX_TIME_MINUTES;
		// @formatter: on
		return minutes;
	}

	/*
	 * convertTimeToMillis
	 */
	public static long convertTimeToMillis(int hour, int minute) {
		Calendar c = Calendar.getInstance();
		c.set(1970, 0, 1, hour, minute);
		return c.getTimeInMillis();
	}

	/*
	 * convertMillisToMinutes
	 */
	public static int convertMillisToMinutes(long millis) {
		Calendar c = Calendar.getInstance();
		c.setTimeInMillis(millis);
		return convertTimeToMinutes(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
	}

	/*
	 * currentDateMinutes
	 */
	public static long currentDateMillis() {
		return startDateMillis(System.currentTimeMillis());
	}
	
	public static long currentDateMillis(TimeZone timezone) {
		return startDateMillis(System.currentTimeMillis(), timezone);
	}
	
	/*
	 * currentMinuteMillis
	 */
	public static long currentMinuteMillis() {
		return startMinuteMillis(System.currentTimeMillis());
	}

	/*
	 * currentTimeMinutes
	 */
	public static int currentTimeMinutes() {
		return convertMillisToMinutes(System.currentTimeMillis());
	}

	/*
	 * convertMinutesToMillis
	 */
	public static long convertMinutesToMillis(int minutes) {
		return convertMinutesToMillis(minutes, System.currentTimeMillis());
	}
	
	public static long convertMinutesToMillis(int minutes, long currentMillis) {
		Calendar c = Calendar.getInstance();
		c.setTimeInMillis(currentMillis);
		clearSecondFields(c);
		c.set(Calendar.HOUR_OF_DAY, convertMinutesToHour(minutes));
		c.set(Calendar.MINUTE, convertMinutesToMinute(minutes));
		long millis = c.getTimeInMillis();
		if (millis < currentMillis) {
			c.add(Calendar.DAY_OF_MONTH, 1); // +1 day
			millis = c.getTimeInMillis();
		}
		return millis;
	}

	/*
	 * convertTimeToMinutes
	 */
	public static int convertTimeToMinutes(int hour, int minute) {
		if (hour < 0)
			hour = 0;
		else if (hour > 23)
			hour = 23;
		if (minute < 0)
			minute = 0;
		else if (minute > 59)
			minute = 59;
		return hour * 60 + minute;
	}

	/*
	 * convertMinutesToHour
	 */
	public static int convertMinutesToHour(int minutes) {
		return adjustTimeMinutes(minutes) / 60;
	}

	/*
	 * convertMinutesToMinute
	 */
	public static int convertMinutesToMinute(int minutes) {
		return adjustTimeMinutes(minutes) % 60;
	}
	
	public static void clearTimeFields(Calendar c) {
		c.set(Calendar.HOUR_OF_DAY, 0);
		c.set(Calendar.MINUTE, 0);
		c.set(Calendar.SECOND, 0);
		c.set(Calendar.MILLISECOND, 0);
	}
	
	public static void clearSecondFields(Calendar c) {
		c.set(Calendar.SECOND, 0);
		c.set(Calendar.MILLISECOND, 0);
	}

	public static long startDateMillis(long millis) {
		return startDateMillis(millis, TimeZone.getDefault());
	}

	public static long nextDateMillis() {
		return nextDateMillis(System.currentTimeMillis());
	}
	
	public static long nextDateMillis(long millis) {
		Calendar c = Calendar.getInstance();
		c.setTimeInMillis(millis);
		c.add(Calendar.DAY_OF_MONTH, 1); // +1 day
		clearTimeFields(c);
		return c.getTimeInMillis();
	}
	
	public static long startDateMillis(long millis, TimeZone timezone) {
		Calendar c = Calendar.getInstance(timezone);
		c.setTimeInMillis(millis);
		clearTimeFields(c);
		return c.getTimeInMillis();
	}

    public static final TimeZone TIMEZONE_UTC = TimeZone.getTimeZone("UTC");
	
	public static long convertDateMillis(long millis, TimeZone fromTimeZone, TimeZone toTimeZone) {
		Calendar c1 = Calendar.getInstance(fromTimeZone);
		Calendar c2 = Calendar.getInstance(toTimeZone);
		c1.setTimeInMillis(millis);
		c2.set(Calendar.YEAR, c1.get(Calendar.YEAR));
		c2.set(Calendar.MONTH, c1.get(Calendar.MONTH));
		c2.set(Calendar.DAY_OF_MONTH, c1.get(Calendar.DAY_OF_MONTH));
		clearTimeFields(c2);
		return c2.getTimeInMillis();
	}
	
	public static long convertDateMillisLocalToUtc(long millis) {
		return convertDateMillis(millis, TimeZone.getDefault(), TIMEZONE_UTC);
	}
	
	public static long convertDateMillisUtcToLocal(long millis) {
		return convertDateMillis(millis, TIMEZONE_UTC, TimeZone.getDefault());
	}
	
	public static int offsetMillisUtcToLocal(long millis) {
		return (int) TimeZone.getDefault().getOffset(millis);
	}

	/*
	 * startMinuteMillis
	 */
	public static long startMinuteMillis(long millis) {
		final long truncator = DateUtils.MINUTE_IN_MILLIS;
		return millis / truncator * truncator;
	}

	/*
	 * is24Hour
	 */
	static int maxHours = 0;

	public static void setMaxHours(int value) {
		maxHours = value;
	}

	public static boolean is24Hour(Context context) {
		switch (maxHours) {
		case 12:
			return false;
		case 24:
			return true;
		}
		return DateFormat.is24HourFormat(context);
	}

	/*
	 * getMinutesZeroText
	 */
	public static String getMinutesZeroText(Context context) {
		return is24Hour(context) ? "00:00" : "0:00";
	}

	public static final int MINUTES_TEXT_MASK_TIME = 1 << 0;
	public static final int MINUTES_TEXT_MASK_AMPM = 1 << 1;
	public static final int MINUTES_TEXT_MASK_ALL = MINUTES_TEXT_MASK_TIME | MINUTES_TEXT_MASK_AMPM;

	/*
	 * getMinutesText
	 */
	public static String getMinutesText(Context context, int minutes, int mask) {
		minutes = adjustTimeMinutes(minutes);
		int h = minutes / 60;
		int m = minutes % 60;
		if (is24Hour(context)) {
			if ((mask & MINUTES_TEXT_MASK_TIME) != 0)
				return String.format("%02d:%02d", h, m);
		} else {
			// FIXME Оптимизировать получение AM/PM
			String[] mAmPmStrings = new DateFormatSymbols().getAmPmStrings();
			String ampm = h < 12 ? mAmPmStrings[Calendar.AM] : mAmPmStrings[Calendar.PM];
			if ((mask & MINUTES_TEXT_MASK_TIME) != 0) {
				// https://ru.wikipedia.org/wiki/12-часовой_формат_времени
				if (h > 12)
					h -= 12;
				else if (h == 0)
					h = 12;
				if ((mask & MINUTES_TEXT_MASK_AMPM) == 0)
					return String.format("%d:%02d", h, m);
				else
					return String.format("%d:%02d %s", h, m, ampm);
			} else if ((mask & MINUTES_TEXT_MASK_AMPM) != 0)
				return ampm;
		}
		return null;
	}

	public static String getTimeText(Context context, long millis) {
		return DateFormat.getTimeFormat(context).format(new Date(millis));
	}

	public static String getDateText(Context context, long millis) {
		return DateFormat.getDateFormat(context).format(new Date(millis));
	}
	
	public static String getDateTimeText(Context context, long millis) {
		Date date = new Date(millis);
		return DateFormat.getDateFormat(context).format(date) + " "
				+ DateFormat.getTimeFormat(context).format(date);
	}

	public static String getFriendlyDateText(Context context, long millis) {
		return getFriendlyDateText(context, millis, System.currentTimeMillis());
	}

	public static final int DAYS_TODAY = 0;
	public static final int DAYS_TOMORROW = 1;

	public static int getBetweenDaysFromCurrent(long toMillis) {
		return getBetweenDays(System.currentTimeMillis(), toMillis);
	}

	/*
	  Warning!!! Не учитывается перевод времени. Например:
	  26.02.2016 (UTC +02:00) Восточная Еврова или Хельсинки
	  Переход в 4:00 с 26 на 27.
	  и 27 будет (UTC +03:00)
	  В результате (startDateMillis(toMillis) - startDateMillis(fromMillis) вернёт на 1 час меньше.
	  Будильник, заведенный на 28.03.2016 будет показывать
	   	 26.02.2016 18:00 - Завтра, 6:00
	   	 27.02.2016 18:00 - Сегодня, 6:00 <= Хотя уже время как-будто прошло.
	 */
	public static int getBetweenDays(long fromMillis, long toMillis) {
		toMillis = startDateMillis(toMillis);
		fromMillis = startDateMillis(fromMillis);
		int offset = (offsetMillisUtcToLocal(fromMillis) - offsetMillisUtcToLocal(toMillis));
		return (int) ((toMillis - fromMillis - offset)  / DateUtils.DAY_IN_MILLIS);
	}

	static String getDateWidthWeekText(Context context, Date date) {
		java.text.DateFormat dateFormat = DateFormat.getDateFormat(context);
		if (dateFormat instanceof SimpleDateFormat) {
			String pattern = ((SimpleDateFormat) dateFormat).toPattern();
			if (!pattern.contains("E"))
				dateFormat = new SimpleDateFormat("EEE, " + pattern);
		}
		return dateFormat.format(date);
	}

	public static String getFriendlyDateText(Context context, long millis, long currentMillis) {
		switch (getBetweenDays(currentMillis, millis)) {
			case DAYS_TODAY:
				return context.getString(R.string.today);
			case DAYS_TOMORROW:
				return context.getString(R.string.tomorrow);
			default:
				return getDateWidthWeekText(context, new Date(millis));
		}
	}

	public static String getFriendlyDateAtTimeText(Context context, long millis) {
		return getFriendlyDateAtTimeText(context, millis, System.currentTimeMillis());
	}
	
	public static String getFriendlyDateAtTimeText(Context context, long millis, long currentMillis) {
		Date date = new Date(millis);
		switch (getBetweenDays(currentMillis, millis)) {
			case DAYS_TODAY:
				return context.getString(R.string.today_at_time_fmt,
						DateFormat.getTimeFormat(context).format(date));
			case DAYS_TOMORROW:
				return context.getString(R.string.tomorrow_at_time_fmt,
						DateFormat.getTimeFormat(context).format(date));
			default: {
                return context.getString(R.string.date_time_fmt,
                        getDateWidthWeekText(context, date),
                        DateFormat.getTimeFormat(context).format(date));
            }
		}
	}

	/**
	 * Перечислимый тип для определения миллисекунд.
	 */
	public enum Period {
		// @formatter:off
		DAY(R.string.day, R.string.days, 24 * 60 * 60 * 1000), 
		HOUR(R.string.hour, R.string.hours, 60 * 60 * 1000), 
		MINUTE(R.string.minute, R.string.minutes, 60 * 1000), 
		SECOND(R.string.second, R.string.seconds, 1000);
		// @formatter:on
		final int singular, plural;
		final int millis;

		Period(int singular, int plural, int millis) {
			this.singular = singular;
			this.plural = plural;
			this.millis = millis;
		}
	}

	/**
	 * Преобразует миллисекунды в текстовую строку. <br>
	 * Например: timeMillisToText(1390533006537) преобразуется в "16094 days 3 hours 10 min 6 sec"
	 */
	public static String distanceMillisToText(Context context, long millis) {
		return distanceMillisToText(context, millis, null);
	}

	/*
	 * distanceMillisToText
	 */
	public static String distanceMillisToText(Context context, long millis, Period detailLevel) {
		if (detailLevel == null)
			detailLevel = Period.SECOND;
		StringBuilder s = new StringBuilder();
		for (Period p : Period.values()) {
			long value = millis / p.millis;
			if (value != 0 && (p.ordinal() <= detailLevel.ordinal())) {
				s.append(String.valueOf(value) + " "
						+ context.getString(value == 1 ? p.singular : p.plural) + " ");
				millis %= p.millis;
			}
		}
		if (s.length() > 0)
			s.setLength(s.length() - 1);
		else
			s.append("0 " + context.getString(detailLevel.singular));

		return s.toString();
	}

}
