package com.gmail.sikambr.alarmius.settings;

import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.os.Bundle;
import android.view.Menu;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.TimePicker;

import com.gmail.sikambr.alarmius.CustomPreferencesActivity;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alarmius.UserLog;
import com.gmail.sikambr.alarmius.birthdays.BirthdayReceiver;
import com.gmail.sikambr.alarmius.database.DatabaseProvider;
import com.gmail.sikambr.alarmius.tables.Tables;
import com.gmail.sikambr.alib.AppUtils;
import com.gmail.sikambr.alib.CustomDialogFragment;
import com.gmail.sikambr.alib.FolderDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment.ButtonKind;
import com.gmail.sikambr.alib.MessageDialogFragment.DialogType;
import com.gmail.sikambr.alib.QuickToast;

public class SettingsActivity extends CustomPreferencesActivity implements View.OnClickListener,
		Tables.Settings {

	private CheckBox themeCheckBox;
	private CheckBox showTabsMenuCheckBox;
	private CheckBox showTabsPanelCheckBox;
	private CheckBox ignoreScreenRotationCheckBox;

	private CheckBox ignoreSilentModeCheckBox;

	private CheckBox alarmIconInStatusbarCheckBox;
	private CheckBox alarmNotifyInStatusbarCheckBox;
	private CheckBox alarmShakeToStopCheckBox;
	private CheckBox alarmFlipToStopCheckBox;
	private CheckBox alarmLongClickToStopCheckBox;
	// widgetTransp
	private TextView widgetTranspTextView;
	private SeekBar widgetTranspSeekBar;
	// voice
	private EditText voiceTtsEngineEdit;
	// Brirthdays
	private CheckBox birthdaysNotifyEnabledCheckBox;
	private LinearLayout birthdaysNotifyDetailLayout;
	private LinearLayout birthdaysNotifyTimeLayout;
	private TextView birthdaysNotifyTimeTextView;
	private int birthdaysNotifyTimeMinutes;
	private CheckBox birthdaysNotifySoundCheckBox;
	private CheckBox birthdaysNotifyVibrateCheckBox;
	private TextView birthdaysNotifyBeforeDaysTextView;
	private SeekBar birthdaysNotifyBeforeDaysSeekBar;
	private CheckBox birthdaysNotifyBeforeDaysEverydayCheckBox;
	// log
	private CheckBox logEnabledCheckBox;
	private LinearLayout logDetailLayout;
	private LinearLayout logFolderLayout;
	private TextView logFolderSummary;
	private String logFolderString;
	private EditText logFilenameEdit;

	@Override
	protected void onCreate(Bundle savedInstanceState) {

		super.onCreate(savedInstanceState);
		setAutoHideKeyboard();
		setContentView(R.layout.settings);

		displayHomeAsUp(R.drawable.action_settings);

		ignoreSilentModeCheckBox =
				(CheckBox) findViewById(R.id.settings_ignore_silent_mode_checkbox);

		themeCheckBox = (CheckBox) findViewById(R.id.settings_theme_checkbox);
		showTabsMenuCheckBox = (CheckBox) findViewById(R.id.settings_show_tabs_menu_checkbox);
		showTabsPanelCheckBox = (CheckBox) findViewById(R.id.settings_show_tabs_panel_checkbox);
		ignoreScreenRotationCheckBox = (CheckBox) findViewById(R.id.settings_ignore_screen_rotation_checkbox);

		alarmIconInStatusbarCheckBox =
				(CheckBox) findViewById(R.id.settings_alarm_icon_in_statusbar_checkbox);
		alarmNotifyInStatusbarCheckBox =
				(CheckBox) findViewById(R.id.settings_alarm_notify_in_statusbar_checkbox);
		alarmShakeToStopCheckBox =
				(CheckBox) findViewById(R.id.settings_alarm_shake_to_stop_checkbox);
		alarmFlipToStopCheckBox =
				(CheckBox) findViewById(R.id.settings_alarm_flip_to_stop_checkbox);
		alarmLongClickToStopCheckBox =
				(CheckBox) findViewById(R.id.settings_alarm_long_click_to_stop_checkbox);

		// widgetTransp
		widgetTranspTextView = (TextView) findViewById(R.id.settings_widget_transp_label);
		widgetTranspSeekBar = (SeekBar) findViewById(R.id.settings_widget_transp_seekbar);
		{
			widgetTranspSeekBar.setMax(Constraints.WIDGET_TRANSP_PARAMS.getProgressMax());
			widgetTranspSeekBar.setOnSeekBarChangeListener(new SeekBarChangeListener());
		}

		// Voice
		voiceTtsEngineEdit = (EditText) findViewById(R.id.settings_voice_tts_engine_edit);
		voiceTtsEngineEdit.setHint(R.string.by_default);

		// Brirthdays
		birthdaysNotifyEnabledCheckBox =
				(CheckBox) findViewById(R.id.settings_birthdays_notify_enabled_checkbox);
		{
			birthdaysNotifyEnabledCheckBox.setOnCheckedChangeListener(new CheckedChangeListener());
		}
		birthdaysNotifyDetailLayout =
				(LinearLayout) findViewById(R.id.settings_birthdays_notify_detail_layout);

		birthdaysNotifyTimeLayout =
				(LinearLayout) findViewById(R.id.settings_birthdays_notify_time_layout);
		{
			birthdaysNotifyTimeLayout.setOnClickListener(this);
		}
		birthdaysNotifyTimeTextView =
				(TextView) findViewById(R.id.settings_birthdays_notify_time_textview);

		birthdaysNotifySoundCheckBox =
				(CheckBox) findViewById(R.id.settings_birthdays_notify_sound_checkbox);
		birthdaysNotifyVibrateCheckBox =
				(CheckBox) findViewById(R.id.settings_birthdays_notify_vibrate_checkbox);
		birthdaysNotifyBeforeDaysTextView =
				(TextView) findViewById(R.id.settings_birthdays_notify_before_days_label);
		birthdaysNotifyBeforeDaysSeekBar =
				(SeekBar) findViewById(R.id.settings_birthdays_notify_before_days_seekbar);
		{
			birthdaysNotifyBeforeDaysSeekBar.setMax(Constraints.BIRTHDAYS_NOTIFY_BEFORE_DAYS_PARAMS
					.getProgressMax());
			birthdaysNotifyBeforeDaysSeekBar
					.setOnSeekBarChangeListener(new SeekBarChangeListener());
		}
		birthdaysNotifyBeforeDaysEverydayCheckBox =
				(CheckBox) findViewById(R.id.settings_birthdays_notify_before_days_everyday_checkbox);
		((Button) findViewById(R.id.settings_birthdays_notify_example)).setOnClickListener(this);

		// logFolder
		logEnabledCheckBox = (CheckBox) findViewById(R.id.settings_log_enabled_checkbox);
		{
			logEnabledCheckBox.setOnCheckedChangeListener(new CheckedChangeListener());
		}
		logDetailLayout = (LinearLayout) findViewById(R.id.settings_log_detail_layout);
		logFolderLayout = (LinearLayout) findViewById(R.id.settings_log_folder_layout);
		{
			logFolderLayout.setOnClickListener(this);
		}
		logFolderSummary = (TextView) findViewById(R.id.settings_log_folder_summary);
		logFilenameEdit = (EditText) findViewById(R.id.settings_log_filename_edit);
		logFilenameEdit.setHint(Constraints.LOG_FILENAME_DFFAULT);

		((Button) findViewById(R.id.log_open_action)).setOnClickListener(this);
		((Button) findViewById(R.id.log_clear_action)).setOnClickListener(this);

		/***********
		 * restore *
		 ***********/

		if (savedInstanceState != null) {
			logFolderString = savedInstanceState.getString(Columns.LOG_FOLDER);
		} else {

			int useDeviceSoundProfilesFlag = Constraints.USE_DEVICE_SOUND_PROFILES_DEFAULT;
			int themeFlag = Constraints.THEME_ID_DEFAULT;
			int showTabsMenuFlag = Constraints.SHOW_TABS_MENU_DEFAULT;
			int showTabsPanelFlag = Constraints.SHOW_TABS_PANEL_DEFAULT;
			int ignoreScreenRotationFlag = Constraints.IGNORE_SCREEN_ROTATION_DEFAULT;
			int alarmIconInStatusbarFlag = Constraints.ALARM_ICON_IN_STATUSBAR_DEFAULT;
			int alarmNotifyInStatusbarFlag = Constraints.ALARM_NOTIFY_IN_STATUSBAR_DEFAULT;
			int alarmShakeToStopFlag = Constraints.ALARM_SHAKE_TO_STOP_DEFAULT;
			int alarmFlipToStopFlag = Constraints.ALARM_FLIP_TO_STOP_DEFAULT;
			int alarmLongClickToStopFlag = Constraints.ALARM_LONG_CLICK_TO_STOP_DEFAULT;
			int widgetTranspPercent = Constraints.WIDGET_TRANSP_DEFAULT;
			// Birthday
			int birthdaysNotifyEnabledFlag = Constraints.BIRTHDAYS_NOTIFY_ENABLED_DEFAULT;
			birthdaysNotifyTimeMinutes = Constraints.BIRTHDAYS_NOTIFY_TIME_MINUTES_DEFAULT;
			int birthdaysNotifySoundFlag = Constraints.BIRTHDAYS_NOTIFY_SOUND_DEFAULT;
			int birthdaysNotifyVibrateFlag = Constraints.BIRTHDAYS_NOTIFY_VIBRATE_DEFAULT;
			int birthdaysNotifyBeforeDays = Constraints.BIRTHDAYS_NOTIFY_BEFORE_DAYS_DEFAULT;
			int birthdaysNotifyBeforeDaysEverydayFlag =
					Constraints.BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY_DEFAULT;
			// Log
			int logEnabledFlag = Constraints.LOG_ENABLED_DEFAULT;

			ContentResolver resolver = getContentResolver();

			Cursor cursor =
					resolver.query(DatabaseProvider.CONTENT_URI_SETTINGS, null,
							Constraints.VALID_WHERE, null, null);
			if (cursor != null) {
				if (cursor.moveToFirst()) {
					// @formatter:off
					themeFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.THEME_ID));
					showTabsMenuFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.SHOW_TABS_MENU));
					showTabsPanelFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.SHOW_TABS_PANEL));
					ignoreScreenRotationFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.IGNORE_SCREEN_ROTATION));
					// alarms
					useDeviceSoundProfilesFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.USE_DEVICE_SOUND_PROFILES));
					alarmIconInStatusbarFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.ALARM_ICON_IN_STATUSBAR));
					alarmNotifyInStatusbarFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.ALARM_NOTIFY_IN_STATUSBAR));
					// stop
					alarmShakeToStopFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.ALARM_SHAKE_TO_STOP));
					alarmFlipToStopFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.ALARM_FLIP_TO_STOP));
					alarmLongClickToStopFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.ALARM_LONG_CLICK_TO_STOP));
					// wifget
					widgetTranspPercent = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.WIDGET_TRANSP_PERCENT));
					// voice
					voiceTtsEngineEdit.setText(Misc.adjustString(cursor.getString(cursor.getColumnIndexOrThrow(Columns.VOICE_TTS_ENGINE))));
					// Birthday
					birthdaysNotifyEnabledFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.BIRTHDAYS_NOTIFY_ENABLED));
					birthdaysNotifyTimeMinutes = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.BIRTHDAYS_NOTIFY_TIME_MINUTES));
					birthdaysNotifySoundFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.BIRTHDAYS_NOTIFY_SOUND));
					birthdaysNotifyVibrateFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.BIRTHDAYS_NOTIFY_VIBRATE));
					birthdaysNotifyBeforeDays = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.BIRTHDAYS_NOTIFY_BEFORE_DAYS));
					birthdaysNotifyBeforeDaysEverydayFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY));
					// Log
					logEnabledFlag = cursor.getInt(cursor.getColumnIndexOrThrow(Columns.LOG_ENABLED));
					setLogFolder(cursor.getString(cursor.getColumnIndexOrThrow(Columns.LOG_FOLDER)));
					logFilenameEdit.setText(Misc.adjustString(cursor.getString(cursor.getColumnIndexOrThrow(Columns.LOG_FILENAME))));
					// @formatter:on
				}
				cursor.close();
			}

			// @formatter:off
			themeCheckBox.setChecked(Misc.intToBool(themeFlag));
			showTabsMenuCheckBox.setChecked(Misc.intToBool(showTabsMenuFlag));
			showTabsPanelCheckBox.setChecked(Misc.intToBool(showTabsPanelFlag));
			ignoreScreenRotationCheckBox.setChecked(Misc.intToBool(ignoreScreenRotationFlag));
			// Alarms
			ignoreSilentModeCheckBox.setChecked(!Misc.intToBool(useDeviceSoundProfilesFlag));
			alarmIconInStatusbarCheckBox.setChecked(Misc.intToBool(alarmIconInStatusbarFlag));
			alarmNotifyInStatusbarCheckBox.setChecked(Misc.intToBool(alarmNotifyInStatusbarFlag));
			// stop
			alarmShakeToStopCheckBox.setChecked(Misc.intToBool(alarmShakeToStopFlag));
			alarmFlipToStopCheckBox.setChecked(Misc.intToBool(alarmFlipToStopFlag));
			alarmLongClickToStopCheckBox.setChecked(Misc.intToBool(alarmLongClickToStopFlag));
			// Brirthdays
			birthdaysNotifyEnabledCheckBox.setChecked(Misc.intToBool(birthdaysNotifyEnabledFlag));
			birthdaysNotifyTimeTextView.setText(Misc.getMinutesText(this, birthdaysNotifyTimeMinutes, Misc.MINUTES_TEXT_MASK_ALL));
			birthdaysNotifySoundCheckBox.setChecked(Misc.intToBool(birthdaysNotifySoundFlag));
			birthdaysNotifyVibrateCheckBox.setChecked(Misc.intToBool(birthdaysNotifyVibrateFlag));
			birthdaysNotifyBeforeDaysSeekBar.setProgress(Constraints.BIRTHDAYS_NOTIFY_BEFORE_DAYS_PARAMS.convertValueToProgress(birthdaysNotifyBeforeDays));
			birthdaysNotifyBeforeDaysEverydayCheckBox.setChecked(Misc.intToBool(birthdaysNotifyBeforeDaysEverydayFlag));
			// widget
			widgetTranspSeekBar.setProgress(Constraints.WIDGET_TRANSP_PARAMS
					.convertValueToProgress(widgetTranspPercent));
			// log
			logEnabledCheckBox.setChecked(Misc.intToBool(logEnabledFlag));
			// @formatter:on

		}

	}

	@Override
	public boolean onCreateOptionsMenu(Menu menu) {
		getMenuInflater().inflate(R.menu.modal_action_bar, menu);
		return true;
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putString(Columns.LOG_FOLDER, getLogFolder());
	}

	@Override
	protected void viewChanged(View view) {

		// widgetTranspSeekBar
		if (view == null || view == widgetTranspSeekBar) {
			int value =
					Constraints.WIDGET_TRANSP_PARAMS.convertProgressToValue(widgetTranspSeekBar
							.getProgress());
			widgetTranspTextView.setText(getText(R.string.settings_widget_transparency) + ": "
					+ value + '%');
		}

		// birthdaysNotifyEnabledCheckBox
		if (view == null || view == birthdaysNotifyEnabledCheckBox) {
			AppUtils.setEnabledView(birthdaysNotifyDetailLayout,
					birthdaysNotifyEnabledCheckBox.isChecked());
		}

		// birthdaysNotifyBeforeDaysSeekBar
		if (view == null || view == birthdaysNotifyBeforeDaysSeekBar) {
			int value =
					Constraints.BIRTHDAYS_NOTIFY_BEFORE_DAYS_PARAMS
							.convertProgressToValue(birthdaysNotifyBeforeDaysSeekBar.getProgress());
			String s = getString(R.string.settings_birthdays_notify_before_days) + ": ";
			if (value == 0)
				s += getString(R.string.settings_birthdays_notify_before_days_no);
			else {
				s += String.valueOf(value) + ' ';
				if (value == 1)
					s += getString(R.string.day);
				else
					s += getString(R.string.days);
			}
			birthdaysNotifyBeforeDaysTextView.setText(s);
		}

		// birthdaysNotifyBeforeDaysEverydayCheckBox
		if (view == null || view == birthdaysNotifyEnabledCheckBox
				|| view == birthdaysNotifyBeforeDaysSeekBar) {
			birthdaysNotifyBeforeDaysEverydayCheckBox.setEnabled(birthdaysNotifyBeforeDaysSeekBar
					.getProgress() > 0 && birthdaysNotifyBeforeDaysSeekBar.isEnabled());
		}

		// log
		if (view == null || view == logEnabledCheckBox) {
			AppUtils.setEnabledView(logDetailLayout, logEnabledCheckBox.isChecked());
		}

	}

	@Override
	public void onClick(View v) {
		switch (v.getId()) {
		case R.id.settings_birthdays_notify_time_layout: {
			showDialog(R.id.settings_birthdays_notify_time_layout);
			break;
		}
		case R.id.settings_log_folder_layout: {
			FolderDialogFragment fragment = new FolderDialogFragment();
			fragment.setListener(this);
			fragment.setActiveFolder(getLogFolder());
			fragment.action = v.getId();
			fragment.show(getFragmentManager());
			break;
		}
		case R.id.settings_birthdays_notify_example: {
			boolean sound = true;
			boolean vibrate = true;
			if (birthdaysNotifyEnabledCheckBox.isChecked()) {
				sound = birthdaysNotifySoundCheckBox.isChecked();
				vibrate = birthdaysNotifyVibrateCheckBox.isChecked();
			}
			BirthdayReceiver.example(this, sound, vibrate);
			break;
		}
		case R.id.log_open_action: {
			UserLog.openLog(this, getLogFolder(), getLogFilename());
			break;
		}
		case R.id.log_clear_action: {
			MessageDialogFragment fragment =
					new MessageDialogFragment(getText(R.string.log_clear_confirm),
							DialogType.CONFIRMATION);
			fragment.setListener(this);
			fragment.setButton(ButtonKind.POSITIVE, android.R.string.yes);
			fragment.setButton(ButtonKind.NEGATIVE, android.R.string.no);
			fragment.action = v.getId();
			fragment.show(getFragmentManager());
			break;
		}
		}
	}

	@Override
	protected Dialog onCreateDialog(int id) {
		switch (id) {
		case R.id.settings_birthdays_notify_time_layout:
			TimePickerDialog dialog =
					new TimePickerDialog(this, new TimePickerDialog.OnTimeSetListener() {
						@Override
						public void onTimeSet(TimePicker view, int hourOfDay, int minute) {
							birthdaysNotifyTimeMinutes =
									Misc.convertTimeToMinutes(hourOfDay, minute);
							birthdaysNotifyTimeTextView.setText(Misc.getMinutesText(
									SettingsActivity.this, birthdaysNotifyTimeMinutes,
									Misc.MINUTES_TEXT_MASK_ALL));
						}
					}, Misc.convertMinutesToHour(birthdaysNotifyTimeMinutes),
							Misc.convertMinutesToMinute(birthdaysNotifyTimeMinutes),
							Misc.is24Hour(this));
			return dialog;
		}
		return super.onCreateDialog(id);
	}

	// @see CustomDialogFragment.OnClickListener#onDialogClick
	@Override
	public boolean onDialogClick(CustomDialogFragment fragment, int which) {

		if (which == DialogInterface.BUTTON_POSITIVE) {
			switch (fragment.action) {
			case R.id.settings_log_folder_layout: {
				if (!(fragment instanceof FolderDialogFragment))
					break;
				setLogFolder(((FolderDialogFragment) fragment).getActiveFolder());
				return true;
			}
			case R.id.log_clear_action: {
				UserLog.deleteLogFromUI(this, getLogFolder(), getLogFilename());
				return true;
			}
			}

		}
		return super.onDialogClick(fragment, which);
	}

	@Override
	protected boolean save() {

		// Log
		if (logEnabledCheckBox.isChecked() && !UserLog.check(getLogFolder(), getLogFilename())) {
			Misc.shakeView(logDetailLayout);
			QuickToast.show(this, getText(R.string.log_info_error));
			return false;
		}

		ContentValues values = new ContentValues();

		// @formatter:off
		values.put(Columns.THEME_ID, Misc.boolToInt(themeCheckBox.isChecked()));
		values.put(Columns.SHOW_TABS_MENU, Misc.boolToInt(showTabsMenuCheckBox.isChecked()));
		values.put(Columns.SHOW_TABS_PANEL, Misc.boolToInt(showTabsPanelCheckBox.isChecked()));
		values.put(Columns.IGNORE_SCREEN_ROTATION, Misc.boolToInt(ignoreScreenRotationCheckBox.isChecked()));
		values.put(Columns.USE_DEVICE_SOUND_PROFILES, Misc.boolToInt(!ignoreSilentModeCheckBox.isChecked()));
		values.put(Columns.ALARM_ICON_IN_STATUSBAR, Misc.boolToInt(alarmIconInStatusbarCheckBox.isChecked()));
		values.put(Columns.ALARM_NOTIFY_IN_STATUSBAR, Misc.boolToInt(alarmNotifyInStatusbarCheckBox.isChecked()));
		values.put(Columns.ALARM_SHAKE_TO_STOP, Misc.boolToInt(alarmShakeToStopCheckBox.isChecked()));
		values.put(Columns.ALARM_FLIP_TO_STOP, Misc.boolToInt(alarmFlipToStopCheckBox.isChecked()));
		values.put(Columns.ALARM_LONG_CLICK_TO_STOP, Misc.boolToInt(alarmLongClickToStopCheckBox.isChecked()));
		values.put(Columns.WIDGET_TRANSP_PERCENT, Constraints.WIDGET_TRANSP_PARAMS.convertProgressToValue(widgetTranspSeekBar.getProgress()));
		// Voice
		values.put(Columns.VOICE_TTS_ENGINE, Misc.adjustString(voiceTtsEngineEdit.getText()));
		// Brirthdays
		values.put(Columns.BIRTHDAYS_NOTIFY_ENABLED, Misc.boolToInt(birthdaysNotifyEnabledCheckBox.isChecked()));
		values.put(Columns.BIRTHDAYS_NOTIFY_TIME_MINUTES, birthdaysNotifyTimeMinutes);
		values.put(Columns.BIRTHDAYS_NOTIFY_SOUND, Misc.boolToInt(birthdaysNotifySoundCheckBox.isChecked()));
		values.put(Columns.BIRTHDAYS_NOTIFY_VIBRATE, Misc.boolToInt(birthdaysNotifyVibrateCheckBox.isChecked()));
		values.put(Columns.BIRTHDAYS_NOTIFY_BEFORE_DAYS, Constraints.BIRTHDAYS_NOTIFY_BEFORE_DAYS_PARAMS.convertProgressToValue(birthdaysNotifyBeforeDaysSeekBar.getProgress()));
		values.put(Columns.BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY, Misc.boolToInt(birthdaysNotifyBeforeDaysEverydayCheckBox.isChecked()));
		// Log
		values.put(Columns.LOG_ENABLED, Misc.boolToInt(logEnabledCheckBox.isChecked()));
		values.put(Columns.LOG_FOLDER, getLogFolder());
		values.put(Columns.LOG_FILENAME, getLogFilename());
		// @formatter:on

		SettingsValues.invalid();

		getContentResolver().update(DatabaseProvider.CONTENT_URI_SETTINGS, values,
				Constraints.VALID_WHERE, null);

		sendBroadcast(new Intent(Setup.INTENT_ACTION_SETTINGS_CHANGED));

		return true;
	}

	public String getLogFolder() {
		return logFolderString;
	}

	public void setLogFolder(String value) {
		logFolderString = value;
		if (value == null) {
			logFolderSummary.setText(getString(R.string.select_folder));
		} else {
			logFolderSummary.setText(value);
		}
	}

	public String getLogFilename() {
		return Misc.adjustString(logFilenameEdit.getText());
	}

	/*
	 * CheckedChangeListener
	 */
	class CheckedChangeListener implements CompoundButton.OnCheckedChangeListener {
		@Override
		public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
			switch (buttonView.getId()) {
			case R.id.settings_birthdays_notify_enabled_checkbox:
			case R.id.settings_log_enabled_checkbox:
				viewChanged(buttonView);
				break;
			}
		}
	}

}
