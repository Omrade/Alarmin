package com.omrade.alarmin.tasks;

import java.util.Calendar;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import android.app.DatePickerDialog;

import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.TimePicker;

import com.omrade.alarmin.CustomInfo.ActionKind;
import com.omrade.alarmin.CustomPreferencesActivity;
import com.omrade.alarmin.Log;
import com.omrade.alarmin.Misc;
import com.omrade.alarmin.R;
import com.omrade.alarmin.RepeatController;
import com.omrade.alarmin.Setup;
import com.omrade.alarmin.tables.Tables;
import com.gmail.sikambr.alib.AppUtils;
import com.gmail.sikambr.alib.CalendarViewFragment;
import com.gmail.sikambr.alib.CustomDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment.ButtonKind;
import com.gmail.sikambr.alib.MessageDialogFragment.DialogType;

public class TaskInfoActivity extends CustomPreferencesActivity implements View.OnClickListener,
		Tables.Tasks {

	private final static int ICON_ID = R.drawable.action_task;

	private ActionKind actionKind;
	private long taskId;
	private long parentId, dueDay;
	private TextView dueText;
	private boolean lockFlag;
	private EditText nameEdit;
	// Notify
	private MenuItem notifyPreviewMenuItem;
	private CheckBox notifyFlagCheckBox;
	private long notifyStartMillis;
	private LinearLayout notifyDetailLayout;
	private LinearLayout notifyDateLayout;
	private TextView notifyDateTextView;
	private LinearLayout notifyTimeLayout;
	private TextView notifyTimeTextView;
	// Sound and Vibrate
	private CheckBox notifySoundFlagCheckBox;
	private CheckBox notifyVibrateFlagCheckBox;
	// Repeat
	private RepeatController repeatController;

	@Override
	protected void onCreate(Bundle savedInstanceState) {

		super.onCreate(savedInstanceState);
		setAutoHideKeyboard();
		setContentView(R.layout.task_info);

		displayHomeAsUp(R.drawable.action_task);

		nameEdit = (EditText) findViewById(R.id.name_edit);
		dueText = findViewById(R.id.task_due_text);
		findViewById(R.id.task_due_layout).setOnClickListener(v -> chooseDueDay());

		/*
		 * Notify
		 */
		notifyFlagCheckBox = (CheckBox) findViewById(R.id.task_notify_enabled_checkbox);
		{
			notifyFlagCheckBox.setOnCheckedChangeListener(new CheckedChangeListener());
		}
		notifyDetailLayout = (LinearLayout) findViewById(R.id.task_notify_detail_layout);
		// Date
		notifyDateLayout = (LinearLayout) findViewById(R.id.task_notify_date_layout);
		{
			notifyDateLayout.setOnClickListener(this);
		}
		notifyDateTextView = (TextView) findViewById(R.id.task_notify_date_textview);
		// Time
		notifyTimeLayout = (LinearLayout) findViewById(R.id.task_notify_time_layout);
		{
			notifyTimeLayout.setOnClickListener(this);
		}
		notifyTimeTextView = (TextView) findViewById(R.id.task_notify_time_textview);

		/*
		 * Sound and Vibrate
		 */
		notifySoundFlagCheckBox = (CheckBox) findViewById(R.id.task_notify_sound_checkbox);
		notifyVibrateFlagCheckBox = (CheckBox) findViewById(R.id.task_notify_vibrate_checkbox);

		/*
		 * Repeat
		 */
		repeatController = new RepeatController(this, savedInstanceState);
		repeatController.repeatNameTextView.setVisibility(View.VISIBLE);

		/*
		 * Restore
		 */
		if (savedInstanceState != null) {
			actionKind =
					ActionKind
							.convertFrom(savedInstanceState.getSerializable(TaskInfo.ACTION_KIND));
			taskId = savedInstanceState.getLong(Columns.ID);
			parentId = savedInstanceState.getLong(Columns.PARENT_ID);
			dueDay = savedInstanceState.getLong(Columns.DUE_DAY);
			lockFlag = savedInstanceState.getBoolean(Columns.LOCK_FLAG);
			repeatController.readFromBundle(savedInstanceState);
			notifyStartMillis = savedInstanceState.getLong(Columns.NOTIFY_START_MILLIS);
		} else {

			Intent intent = getIntent();

			actionKind = ActionKind.convertFrom(intent.getSerializableExtra(TaskInfo.ACTION_KIND));

			TaskInfo info = (TaskInfo) (intent.getParcelableExtra(TaskInfo.INFO_KEY));
			if (info == null)
				info =
						TaskInfo.createFor(this, actionKind,
								intent.getLongExtra(Columns.ID, Constraints.VALUE_INSERT_ID));
			if (info == null)
				throw new NullPointerException("Info is null");

			taskId = info.getId();
			parentId = info.getParentId();
			dueDay = info.getDueDay();
			lockFlag = info.getLockFlag();

			// Name
			nameEdit.setText(info.getName());

			// Notify
			notifyFlagCheckBox.setChecked(info.getNotifyFlag());
			notifyStartMillis = info.getNotifyStartMillis();

			// Sound and Vibrate
			notifySoundFlagCheckBox.setChecked(info.isNotifySoundFlag());
			notifyVibrateFlagCheckBox.setChecked(info.isNotifyVibrateFlag());

			// Repeat
			repeatController.readFromData(info.getRepeatData());

		}

		nameEdit.setHint(TaskInfo.getDefaultName(this, taskId));
		if (actionKind == ActionKind.ADD && parentId != 0) setTitle(R.string.task_add_child);
		showDueDay();

		int iconId = ICON_ID;
		if (actionKind == ActionKind.TEMPLATE) {
			iconId = R.drawable.action_template;
			nameEdit.setText(getString(R.string.template));
			((LinearLayout) findViewById(R.id.key_layout)).setVisibility(View.GONE);
		} else if (lockFlag) {
			iconId = R.drawable.action_lock;
			AppUtils.setEnabledView(findViewById(R.id.main_layout), false);
		}
		displayHomeAsUp(iconId);

		if (Setup.isDebug())
			setTitle(getTitle() + " #" + taskId);

	}

	private void chooseDueDay() {
		LocalDate day = dueDay == 0 ? LocalDate.now() : LocalDate.ofEpochDay(dueDay);
		DatePickerDialog picker = new DatePickerDialog(this, (view, year, month, date) -> {
			dueDay = LocalDate.of(year, month + 1, date).toEpochDay();
			showDueDay();
		}, day.getYear(), day.getMonthValue() - 1, day.getDayOfMonth());
		picker.setButton(DialogInterface.BUTTON_NEUTRAL, getString(R.string.task_no_due), (dialog, which) -> {
			dueDay = 0;
			showDueDay();
		});
		picker.show();
	}

	private void showDueDay() {
		dueText.setText(dueDay == 0 ? getString(R.string.task_no_due) :
				LocalDate.ofEpochDay(dueDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)));
	}

	public static void show(Context context, ActionKind action, long id) {
		TaskInfo info = TaskInfo.createFor(context, action, id);
		if (info == null)
			return;
		if (action == ActionKind.ADD && id > 0) info.setParentId(id);
		Intent intent = new Intent(context, TaskInfoActivity.class);
		intent.putExtra(TaskInfo.INFO_KEY, info);
		intent.putExtra(TaskInfo.ACTION_KIND, action);
		context.startActivity(intent);
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putSerializable(TaskInfo.ACTION_KIND, actionKind);
		outState.putLong(Columns.ID, taskId);
		outState.putLong(Columns.PARENT_ID, parentId);
		outState.putLong(Columns.DUE_DAY, dueDay);
		outState.putBoolean(Columns.LOCK_FLAG, lockFlag);
		repeatController.writeToBundle(outState);
		outState.putLong(Columns.NOTIFY_START_MILLIS, notifyStartMillis);
	}

	@Override
	public boolean onCreateOptionsMenu(Menu menu) {
		getMenuInflater().inflate(R.menu.modal_action_bar, menu);

		// Preview
		notifyPreviewMenuItem = menu.findItem(ACTION_PREVIEW);
		updateNotifyPreviewMenu();

		menu.findItem(ACTION_SAVE_AS_TEMPLATE).setVisible(!lockFlag && actionKind != ActionKind.TEMPLATE);
		menu.findItem(ACTION_NEGATIVE).setVisible(!lockFlag);
		menu.findItem(ACTION_POSITIVE).setVisible(!lockFlag);
		menu.findItem(ACTION_CLOSE).setVisible(lockFlag);

		return true;
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item) {
		switch (item.getItemId()) {
		case ACTION_PREVIEW: {
			TaskReceiver.example(this, createInfo());
			return true;
		}
		case ACTION_SAVE_AS_TEMPLATE:
			MessageDialogFragment fragment =
					MessageDialogFragment.newInstance(getText(R.string.save_as_template_confirm),
							DialogType.CONFIRMATION);
			fragment.setListener(this);
			fragment.setButton(ButtonKind.POSITIVE, android.R.string.yes);
			fragment.setButton(ButtonKind.NEGATIVE, android.R.string.no);
			fragment.action = ACTION_SAVE_AS_TEMPLATE;
			fragment.show(getFragmentManager());
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	@Override
	protected void viewChanged(View view) {

		if (view == null || view == notifyFlagCheckBox) {
			// AppUtils.setEnabledView(notifyDetailLayout, !lockFlag &&
			// notifyFlagCheckBox.isChecked());
			notifyDetailLayout.setVisibility(notifyFlagCheckBox.isChecked() ? View.VISIBLE
					: View.GONE);
			updateNotifyPreviewMenu();
		}

		// notifyStartMillis
		if (view == null || view == notifyDateLayout)
			notifyDateTextView.setText(Misc.getDateText(this, notifyStartMillis));
		if (view == null || view == notifyTimeLayout)
			notifyTimeTextView.setText(Misc.getTimeText(this, notifyStartMillis));

		// repeat
		repeatController.viewChanged(view);

	}

	private void updateNotifyPreviewMenu() {
		if (notifyPreviewMenuItem != null) {
			// notifyPreviewMenuItem.setEnabled(); Плохо дисаблится, почти не видно что недоступно
			notifyPreviewMenuItem.setVisible(notifyFlagCheckBox.isChecked());
		}
	}

	@Override
	public void onClick(View v) {
		switch (v.getId()) {
		case R.id.task_notify_date_layout: {
//			showDialog(R.id.task_notify_date_layout);
			CalendarViewFragment fragment = new CalendarViewFragment();
			fragment.setListener(this);
			fragment.setTodayTextId(R.string.today);
			fragment.setDateMillis(Misc.startDateMillis(notifyStartMillis));
			fragment.action = v.getId();
			fragment.show(getFragmentManager());
			break;
		}
		case R.id.task_notify_time_layout: {
			// A cached TimePickerDialog captures the date from the first opening.
			removeDialog(R.id.task_notify_time_layout);
			showDialog(R.id.task_notify_time_layout);
			break;
		}
		}
	}

	@Override
	protected Dialog onCreateDialog(int id) {

		switch (id) {
		case R.id.task_notify_time_layout: {
			final Calendar calendar = Calendar.getInstance();
			calendar.setTimeInMillis(notifyStartMillis);
			TimePickerDialog dialog =
					new TimePickerDialog(this, new TimePickerDialog.OnTimeSetListener() {
						@Override
						public void onTimeSet(TimePicker view, int hourOfDay, int minute) {
							calendar.set(Calendar.HOUR_OF_DAY, hourOfDay);
							calendar.set(Calendar.MINUTE, minute);
							notifyStartMillis = calendar.getTimeInMillis();
							viewChanged(notifyTimeLayout);
						}
					}, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE),
							Misc.is24Hour(this));
			return dialog;
		}
		}

		return super.onCreateDialog(id);
	}

	@Override
	public boolean onDialogClick(CustomDialogFragment fragment, int which) {

        if (which == DialogInterface.BUTTON_POSITIVE) {
            switch (fragment.action) {
                case ACTION_SAVE_AS_TEMPLATE: {
                    TaskInfo info = createInfo();
                    if (!info.saveEditor(this, ActionKind.TEMPLATE))
                        android.widget.Toast.makeText(this, R.string.error, android.widget.Toast.LENGTH_SHORT).show();
                    break;
                }
                case R.id.task_notify_date_layout: {
                    if (!(fragment instanceof CalendarViewFragment))
                        break;
                    Calendar calendar = Calendar.getInstance();
                    calendar.setTimeInMillis(notifyStartMillis);
                    int hourOfDay = calendar.get(Calendar.HOUR_OF_DAY);
                    int minute = calendar.get(Calendar.MINUTE);
                    calendar.setTimeInMillis(((CalendarViewFragment) fragment).getDateMillis());
                    calendar.set(Calendar.HOUR_OF_DAY, hourOfDay);
                    calendar.set(Calendar.MINUTE, minute);
                    notifyStartMillis = calendar.getTimeInMillis();
                    viewChanged(notifyDateLayout);
                    return true;
                }
            }
        }
        return super.onDialogClick(fragment, which);
    }

	private TaskInfo createInfo() {

		TaskInfo info = TaskInfo.createByDefault(this);

		info.setTemplating(actionKind == ActionKind.TEMPLATE);

		info.setId(taskId);
		info.setParentId(parentId);
		info.setDueDay(dueDay);
		info.setName(nameEdit.getText());

		// Notify
		info.setNotifyFlag(notifyFlagCheckBox.isChecked());
		info.setNotifyStartMillis(notifyStartMillis);

		// Sound and Vibrate
		info.setNotifySoundFlag(notifySoundFlagCheckBox.isChecked());
		info.setNotifyVibrateFlag(notifyVibrateFlagCheckBox.isChecked());

		// Repeat
		repeatController.writeToData(info.getRepeatData());

		return info;

	}

	@Override
	protected boolean save() {
		if (createInfo().saveEditor(this, actionKind)) return true;
		android.widget.Toast.makeText(this, R.string.error, android.widget.Toast.LENGTH_SHORT).show();
		return false;
	}

	/*
	 * CheckedChangeListener
	 */
	class CheckedChangeListener implements CompoundButton.OnCheckedChangeListener {
		@Override
		public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
			if (Log.LOGD)
				Log.d(getClass(), "CheckedChangeListener", "isChecked=" + isChecked
						+ ", button.isChecked()=" + buttonView.isChecked());
			switch (buttonView.getId()) {
			case R.id.task_notify_enabled_checkbox:
				viewChanged(buttonView);
				break;
			}
		}
	}

}
