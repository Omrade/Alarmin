package com.gmail.sikambr.alarmius;

import java.util.Calendar;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.ToggleButton;

public class RepeatController {

	public static final int[] EVERYWEEK_EXCLUDE_IDENTS = { R.id.repeat_everyweek_exclude_0,
			R.id.repeat_everyweek_exclude_1, R.id.repeat_everyweek_exclude_2,
			R.id.repeat_everyweek_exclude_3, R.id.repeat_everyweek_exclude_4,
			R.id.repeat_everyweek_exclude_5, R.id.repeat_everyweek_exclude_6 };

	public static final int[] EVERYMONTH_INCLUDE_IDENTS = { R.id.repeat_everymonth_include_0,
			R.id.repeat_everymonth_include_1, R.id.repeat_everymonth_include_2,
			R.id.repeat_everymonth_include_3, R.id.repeat_everymonth_include_4,
			R.id.repeat_everymonth_include_5, R.id.repeat_everymonth_include_6,
			R.id.repeat_everymonth_include_7, R.id.repeat_everymonth_include_8,
			R.id.repeat_everymonth_include_9, R.id.repeat_everymonth_include_10,
			R.id.repeat_everymonth_include_11, R.id.repeat_everymonth_include_12,
			R.id.repeat_everymonth_include_13, R.id.repeat_everymonth_include_14,
			R.id.repeat_everymonth_include_15, R.id.repeat_everymonth_include_16,
			R.id.repeat_everymonth_include_17, R.id.repeat_everymonth_include_18,
			R.id.repeat_everymonth_include_19, R.id.repeat_everymonth_include_20,
			R.id.repeat_everymonth_include_21, R.id.repeat_everymonth_include_22,
			R.id.repeat_everymonth_include_23, R.id.repeat_everymonth_include_24,
			R.id.repeat_everymonth_include_25, R.id.repeat_everymonth_include_26,
			R.id.repeat_everymonth_include_27 };

	private final CustomPreferencesActivity activity;

	public final View repeatNameCategory;
	public final View repeatNameTextView;
	private final Spinner repeatNameSpinner;
	private final LinearLayout everyweekLayout;
	private final ToggleButton[] everyweekExcludeButtons;
	private final LinearLayout everymonthLayout;
	private final ToggleButton[] everymonthIncludeButtons;
	private final LinearLayout scheduleLayout;
	private final TextView scheduleWorkdaysTextView;
	private final SeekBar scheduleWorkdaysSeekBar;
	private final TextView scheduleHolidaysTextView;
	private final SeekBar scheduleHolidaysSeekBar;

	public RepeatController(CustomPreferencesActivity activity, Bundle savedInstanceState) {

		this.activity = activity;

		/*
		 * repeatName
		 */
		repeatNameCategory = activity.findViewById(R.id.repeat_name_category);
		repeatNameTextView = activity.findViewById(R.id.repeat_name_textview);

		repeatNameSpinner = (Spinner) activity.findViewById(R.id.repeat_name_spinner);
		{
			repeatNameSpinner.setOnItemSelectedListener(activity.new SpinnerItemSelectedListener());
			Misc.prepareSpinner(activity, repeatNameSpinner,
					RepeatData.Constraints.RepeatParam.getNames(activity));
		}

		/*
		 * Everyweek
		 */
		everyweekLayout = (LinearLayout) activity.findViewById(R.id.repeat_everyweek_layout);
		everyweekExcludeButtons = new ToggleButton[EVERYWEEK_EXCLUDE_IDENTS.length];
		{
			String[] weekdays = Misc.getShortWeekdays();
			int firstDayOfWeek = Calendar.getInstance().getFirstDayOfWeek();
			for (int indexDay = 0; indexDay < EVERYWEEK_EXCLUDE_IDENTS.length; indexDay++) {
				ToggleButton button =
						(ToggleButton) activity.findViewById(EVERYWEEK_EXCLUDE_IDENTS[indexDay]);
				everyweekExcludeButtons[indexDay] = button;
				int weekDay = Misc.adjustWeekDay(indexDay, firstDayOfWeek);
				button.setTag(weekDay);
				button.setTextOff(weekdays[weekDay]);
				button.setTextOn(weekdays[weekDay]);
				button.setText(weekdays[weekDay]);
			}
		}
		
		/*
		 * Everymonth
		 */
		everymonthLayout = (LinearLayout) activity.findViewById(R.id.repeat_everymonth_layout);
		everymonthIncludeButtons = new ToggleButton[EVERYMONTH_INCLUDE_IDENTS.length];
		{
			for (int indexDay = 0; indexDay < EVERYMONTH_INCLUDE_IDENTS.length; indexDay++) {
				ToggleButton button =
						(ToggleButton) activity.findViewById(EVERYMONTH_INCLUDE_IDENTS[indexDay]);
				everymonthIncludeButtons[indexDay] = button;
				button.setTag(indexDay+1);
				String s = String.valueOf(indexDay+1);
				button.setTextOff(s);
				button.setTextOn(s);
				button.setText(s);
			}
		}

		/*
		 * Schedule
		 */
		scheduleLayout = (LinearLayout) activity.findViewById(R.id.repeat_schedule_layout);
		scheduleWorkdaysTextView =
				(TextView) activity.findViewById(R.id.repeat_schedule_workdays_textview);
		scheduleWorkdaysSeekBar =
				(SeekBar) activity.findViewById(R.id.repeat_schedule_workdays_seekbar);
		{
			scheduleWorkdaysSeekBar.setMax(RepeatData.Constraints.SCHEDULE_DAYS_PARAMS
					.getProgressMax());
			scheduleWorkdaysSeekBar
					.setOnSeekBarChangeListener(activity.new SeekBarChangeListener());
		}
		scheduleHolidaysTextView =
				(TextView) activity.findViewById(R.id.repeat_schedule_holidays_textview);
		scheduleHolidaysSeekBar =
				(SeekBar) activity.findViewById(R.id.repeat_schedule_holidays_seekbar);
		{
			scheduleHolidaysSeekBar.setMax(RepeatData.Constraints.SCHEDULE_DAYS_PARAMS
					.getProgressMax());
			scheduleHolidaysSeekBar
					.setOnSeekBarChangeListener(activity.new SeekBarChangeListener());
		}

	}

	/*
	 * readFromBundle
	 */
	public void readFromBundle(Bundle savedInstanceState) {
	}

	public void writeToBundle(Bundle outState) {
	}

	/*
	 * readFromData
	 */
	public void readFromData(RepeatData repeatData) {

		repeatNameSpinner.setSelection(RepeatData.Constraints.RepeatParam.getIndexById(repeatData
				.getRepeatId()));

		// Everyweek
		for (ToggleButton button : everyweekExcludeButtons) {
			int day = (Integer) button.getTag();
			button.setChecked(repeatData.isEveryweekExclude(day));
		}
		// Everymonth
		for (ToggleButton button : everymonthIncludeButtons) {
			int day = (Integer) button.getTag();
			button.setChecked(repeatData.isEverymonthInclude(day));
		}

		// Schedule
		scheduleWorkdaysSeekBar.setProgress(RepeatData.Constraints.SCHEDULE_DAYS_PARAMS
				.convertValueToProgress(repeatData.getScheduleWorkdays()));
		scheduleHolidaysSeekBar.setProgress(RepeatData.Constraints.SCHEDULE_DAYS_PARAMS
				.convertValueToProgress(repeatData.getScheduleHolidays()));

	}

	/*
	 * viewChanged
	 */
	public void viewChanged(View view) {

		// repeatNameSpinner
		if (view == null || view == repeatNameSpinner) {
			int repeatId =
					RepeatData.Constraints.RepeatParam.getIdByIndex(repeatNameSpinner
							.getSelectedItemPosition());
			everyweekLayout.setVisibility(repeatId == RepeatData.Constraints.REPEAT_EVERYWEEK
					? View.VISIBLE : View.GONE);
			everymonthLayout.setVisibility(repeatId == RepeatData.Constraints.REPEAT_EVERYMONTH
					? View.VISIBLE : View.GONE);
			scheduleLayout.setVisibility(repeatId == RepeatData.Constraints.REPEAT_SCHEDULE
					? View.VISIBLE : View.GONE);
		}

		if (view == null || view == scheduleWorkdaysSeekBar) {
			int days =
					RepeatData.Constraints.SCHEDULE_DAYS_PARAMS
							.convertProgressToValue(scheduleWorkdaysSeekBar.getProgress());
			scheduleWorkdaysTextView.setText(activity.getString(R.string.schedule_workdays) + ": "
					+ days);
		}

		if (view == null || view == scheduleHolidaysSeekBar) {
			int days =
					RepeatData.Constraints.SCHEDULE_DAYS_PARAMS
							.convertProgressToValue(scheduleHolidaysSeekBar.getProgress());
			scheduleHolidaysTextView.setText(activity.getString(R.string.schedule_holidays) + ": "
					+ days);
		}

	}

	/*
	 * writeToData
	 */
	public void writeToData(RepeatData repeatData) {

		// repeatName
		repeatData.setRepeatId(RepeatData.Constraints.RepeatParam.getIdByIndex(repeatNameSpinner
				.getSelectedItemPosition()));

		// everyweekExcludeButtons
		for (ToggleButton button : everyweekExcludeButtons) {
			int day = (Integer) button.getTag();
			repeatData.setEveryweek(day, button.isChecked());
		}

		// everymonthIncludeButtons
		for (ToggleButton button : everymonthIncludeButtons) {
			int day = (Integer) button.getTag();
			repeatData.setEverymonth(day, button.isChecked());
		}

		// scheduleWorkdays
		repeatData.setScheduleWorkdays(RepeatData.Constraints.SCHEDULE_DAYS_PARAMS
				.convertProgressToValue(scheduleWorkdaysSeekBar.getProgress()));

		// scheduleHolidays
		repeatData.setScheduleHolidays(RepeatData.Constraints.SCHEDULE_DAYS_PARAMS
				.convertProgressToValue(scheduleHolidaysSeekBar.getProgress()));

	}

}
