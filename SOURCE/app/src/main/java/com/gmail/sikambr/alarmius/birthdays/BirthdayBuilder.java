package com.gmail.sikambr.alarmius.birthdays;

import java.text.SimpleDateFormat;
import java.util.GregorianCalendar;
import java.util.concurrent.TimeUnit;

import android.content.Context;
import android.text.format.DateFormat;

import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;

public class BirthdayBuilder {

	final Context context;
	final SimpleDateFormat formatter = new SimpleDateFormat("yyyy-MM-dd");
	final java.text.DateFormat dateFormat;
	final GregorianCalendar calendar = new GregorianCalendar();
	final StringBuilder sb = new StringBuilder();

	private long currentDateMillis;
	private int currentYear;

	private long birthDateMillis;
	private long nextDateMillis;
	private int nextMonthCount;
	private int age;

	public BirthdayBuilder(Context context) {
		this.context = context;
		this.dateFormat = DateFormat.getDateFormat(context);
		onNewDay();
	}

	public void onNewDay() {
		// Date
		currentDateMillis = Misc.currentDateMillis();
		// Year
		calendar.setTimeInMillis(currentDateMillis);
		currentYear = calendar.get(GregorianCalendar.YEAR);
	}

	public boolean newBirthday(String birtdayText) {

		// final String DELIM = ", ";
		try {
			birthDateMillis = formatter.parse(birtdayText).getTime();
		} catch (Exception e) {
			return false;
		}

		// age
		calendar.setTimeInMillis(birthDateMillis);
		age = currentYear - calendar.get(GregorianCalendar.YEAR);
		calendar.set(GregorianCalendar.YEAR, currentYear);
		if (calendar.getTimeInMillis() < currentDateMillis)
			calendar.set(GregorianCalendar.YEAR, currentYear + 1);
		else if (calendar.getTimeInMillis() > currentDateMillis)
			age--;
		nextDateMillis = calendar.getTimeInMillis();

		// nextDate
		// sb.append(DELIM);
		nextMonthCount = (int) TimeUnit.MILLISECONDS.toDays(calendar.getTimeInMillis() - currentDateMillis);

		return true;

	}

	public String getListItemText() {

		// atartDate
		sb.setLength(0);
		sb.append(dateFormat.format(birthDateMillis));
		
		sb.append(" (");
		sb.append(age);
		sb.append(") ");
		
		switch (nextMonthCount) {
		case 0:
			sb.append(context.getString(R.string.today));
			break;
		case 1:
			sb.append(context.getString(R.string.tomorrow));
			break;
		default:
//			if (nextMonthCount < 31) {
				sb.append(nextMonthCount);
				sb.append(' ');
				sb.append(context.getString(R.string.days));
//			} else {
//				int count = nextMonthCount / 30;
//				sb.append(count);
//				sb.append(' ');
//				sb.append(context.getString(count == 1 ? R.string.month : R.string.months));
//			}
			break;
		}
		return sb.toString();
	}

	public String getNotifyText() {
		sb.setLength(0);
		sb.append(dateFormat.format(birthDateMillis));
//		sb.append(" (");
//		sb.append(age);
//		sb.append(") ");
		return sb.toString();
	}

	public long getBirthDateMillis() {
		return birthDateMillis;
	}

	public long getNextDateMillis() {
		return nextDateMillis;
	}

	public int getNextMonthCount() {
		return nextMonthCount;
	}

	public int getAge() {
		return age;
	}

}
