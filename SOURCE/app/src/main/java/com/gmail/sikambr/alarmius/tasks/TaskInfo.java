package com.gmail.sikambr.alarmius.tasks;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;
import android.text.TextUtils;
import android.text.format.DateUtils;

import com.gmail.sikambr.alarmius.CustomInfo;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.RepeatData;
import com.gmail.sikambr.alarmius.UserLog;
import com.gmail.sikambr.alarmius.database.DatabaseProvider;
import com.gmail.sikambr.alarmius.tables.Tables;
import com.gmail.sikambr.alib.QuickToast;

public class TaskInfo extends CustomInfo implements Tables.Tasks {

	private static final Uri CONTENT_URI = DatabaseProvider.CONTENT_URI_TASKS;
	private static final Uri SILENT_URI = DatabaseProvider.CONTENT_URI_CUSTOM_TASKS;
	
	private static final int STRING_ID = R.string.task;
	
	private int stateId;
	private boolean lockFlag;
	private String name;
	// Notify
	private boolean notifyFlag;
	private long notifyStartMillis;
	private long notifyNextMillis;
	// Sound and Vibrate
	private boolean notifySoundFlag;
	private boolean notifyVibrateFlag;
	// Repeat
	private final RepeatData repeatData = new RepeatData();

	public TaskInfo() {}

	public TaskInfo(Parcel source) {
		readFromParcel(source);
	}

	public TaskInfo(Cursor cursor) {
		readFromCursor(cursor);
	}

	public static final Parcelable.Creator<TaskInfo> CREATOR =
			new Parcelable.Creator<TaskInfo>() {
				public TaskInfo createFromParcel(Parcel source) {
					return new TaskInfo(source);
				}

				public TaskInfo[] newArray(int size) {
					return new TaskInfo[size];
				}
			};

	@Override
	public void refreshReceiver(Context context, String stack) {
		TaskReceiver.updateAll(context);
	}

	@Override
	public void readFromCursor(Cursor cursor) {
		for (int i = 0; i < cursor.getColumnCount() - 1; i++) {
			String column = cursor.getColumnName(i);
			// @formatter:off
			if (column.equals(Columns.ID)) 					setId(cursor.getLong(i));
			else if (column.equals(Columns.STATE_ID))		setStateId(cursor.getInt(i));
			else if (column.equals(Columns.LOCK_FLAG))		setLockFlag(Misc.intToBool(cursor.getInt(i)));
			else if (column.equals(Columns.NAME))			setName(cursor.getString(i));
			// Notify
			else if (column.equals(Columns.NOTIFY_FLAG))			setNotifyFlag(Misc.intToBool(cursor.getInt(i)));
			else if (column.equals(Columns.NOTIFY_START_MILLIS))	setNotifyStartMillis(cursor.getLong(i));
			else if (column.equals(Columns.NOTIFY_NEXT_MILLIS))		setNotifyNextMillis(cursor.getLong(i));
			// Sound and Vibrate
			else if (column.equals(Columns.NOTIFY_SOUND_FLAG))		setNotifySoundFlag(Misc.intToBool(cursor.getInt(i)));
			else if (column.equals(Columns.NOTIFY_VIBRATE_FLAG))	setNotifyVibrateFlag(Misc.intToBool(cursor.getInt(i)));
			// Repeat
			else if (repeatData.readFromCursor(cursor, column, i));
			// @formatter:on
		}
		changeFields = 0;
	}

	@Override
	public void readFromParcel(Parcel source) {
		super.readFromParcel(source);
		stateId = source.readInt();
		lockFlag = Misc.intToBool(source.readInt());
		name = source.readString();
		// Notify
		notifyFlag = Misc.intToBool(source.readInt());
		notifyStartMillis = source.readLong();
		notifyNextMillis = source.readLong();
		// Sound and Vibrate
		notifySoundFlag = Misc.intToBool(source.readInt());
		notifyVibrateFlag = Misc.intToBool(source.readInt());
		// Repeat
		repeatData.readFromParcel(source);
	}

	@Override
	public void writeToParcel(Parcel dest, int flags) {
		super.writeToParcel(dest, flags);
		dest.writeInt(stateId);
		dest.writeInt(Misc.boolToInt(lockFlag));
		dest.writeString(name);
		// Notify
		dest.writeInt(Misc.boolToInt(notifyFlag));
		dest.writeLong(notifyStartMillis);
		dest.writeLong(notifyNextMillis);
		// Sound and Vibrate
		dest.writeInt(Misc.boolToInt(notifySoundFlag));
		dest.writeInt(Misc.boolToInt(notifyVibrateFlag));
		// Repeat
		repeatData.writeToParcel(dest, flags);
	}

	public void setDefaultValues(Context context) {

		boolean isTemplateExist = readFromTemplate(context, CONTENT_URI);

		stateId = Constraints.STATE_DEFAULT;
		notifyStartMillis = Misc.startMinuteMillis(System.currentTimeMillis());

		if (isTemplateExist)
			return;

		// Notify
		notifyFlag = Misc.intToBool(Constraints.NOTIFY_FLAG_DEFAULT);
		// Sound and Vibrate
		notifySoundFlag = Misc.intToBool(Constraints.NOTIFY_SOUND_FLAG_DEFAULT);
		notifyVibrateFlag = Misc.intToBool(Constraints.NOTIFY_VIBRATE_FLAG_DEFAULT);
		// Repeat
		repeatData.setDefaultValues();
	}

	public void getContentValues(ContentValues values, long currentTimeMillis) {

		assert values != null;

		if (!isTemplating()) {
			if (isFieldChanged(ColumnEnum.STATE_ID))
				values.put(Columns.STATE_ID, getStateId());
			if (isFieldChanged(ColumnEnum.LOCK_FLAG))
				values.put(Columns.LOCK_FLAG, Misc.boolToInt(getLockFlag()));
			if (isFieldChanged(ColumnEnum.NAME))
				values.put(Columns.NAME, getName());
		}

		// Time
		if (isFieldChanged(ColumnEnum.NOTIFY_FLAG))
			values.put(Columns.NOTIFY_FLAG, getNotifyFlag() ? 1 : 0);
		if (isFieldChanged(ColumnEnum.NOTIFY_START_MILLIS))
			values.put(Columns.NOTIFY_START_MILLIS, getNotifyStartMillis());

		// Sound and Vibrate
		if (isFieldChanged(ColumnEnum.NOTIFY_SOUND_FLAG))
			values.put(Columns.NOTIFY_SOUND_FLAG, isNotifySoundFlag() ? 1 : 0);
		if (isFieldChanged(ColumnEnum.NOTIFY_VIBRATE_FLAG))
			values.put(Columns.NOTIFY_VIBRATE_FLAG, isNotifyVibrateFlag() ? 1 : 0);

		// Repeat
		repeatData.putContentValues(values);

		if (getStateId() == Constraints.STATE_ACTIVE && getNotifyFlag()) {
			notifyNextMillis = repeatData.calcNextMillis(getNotifyStartMillis(), currentTimeMillis);
			values.put(Columns.NOTIFY_NEXT_MILLIS, notifyNextMillis);
			if (notifyNextMillis == 0)
				values.put(Columns.STATE_ID, Constraints.STATE_DONE);
		}

	}

	public static TaskInfo createByDefault(Context context) {
		return CustomInfo.createByDefault(context, TaskInfo.class);
	}

	public static TaskInfo createById(Context context, long id) {
		return CustomInfo.createById(context, id, TaskInfo.class, CONTENT_URI);
	}

	public static TaskInfo createFor(Context context, ActionKind action, long id) {
		return CustomInfo.createFor(context, action, id, TaskInfo.class, CONTENT_URI);
	}

	public static String getNameById(Context context, long id) {
		String name = CustomInfo.getNameById(context, id, CONTENT_URI);
		if (TextUtils.isEmpty(name))
			name = context.getString(STRING_ID);
		return name;
	}

	public boolean save(Context context) {
		return saveEx(context, false);
	}

	public boolean saveFromUI(Context context) {
		return saveEx(context, true);
	}

	public boolean saveEx(Context context, boolean informUser) {
		return saveEx(context, informUser, false);
	}

	public boolean saveEx(Context context, boolean informUser, boolean notifyChangeUri) {

		assert context != null;

		ContentValues values = new ContentValues();
		long currentTimeMillis = System.currentTimeMillis();

		getContentValues(values, currentTimeMillis);

		if (values.size() == 0) {
			UserLog.showError(context, context.getString(R.string.nothing_save));
			return false;
		}

		ContentResolver resolver = context.getContentResolver();
		assert resolver != null;

		boolean inserting = (getId() < 1);

		// templating
		if (isTemplating()) {
			setId(Constraints.VALUE_TEMPLATE_ID);
			values.put(Columns.ID, getId());
			String where = Columns.ID + '=' + getId();
			Cursor cursor = context.getContentResolver().query(CONTENT_URI, new String[] {Columns.ID}, where, null, null);
			inserting = true;
			if (cursor != null) {
				if (cursor.moveToFirst())
					inserting = false;
				cursor.close();
			}
		}

		try {
			Uri uri = CONTENT_URI;
			if (notifyChangeUri)
				uri = SILENT_URI;
			if (inserting) {
				uri = resolver.insert(uri, values);
				if (uri == null) {
					UserLog.showError(context, context.getString(R.string.cannot_insert_record));
					return false;
				}
				setId(ContentUris.parseId(uri));
			} else {
				String where = Columns.ID + "=" + getId();
				if (resolver.update(uri, values, where, null) == 0) {
					UserLog.showError(context,
							context.getString(R.string.cannot_update_record_fmt, getId()));
					return false;
				}
			}
		} catch (Exception e) {
			UserLog.showError(context, context.getString(R.string.cannot_save_record), e);
			return false;
		} finally {
			TaskReceiver.updateAll(context);
		}

		if (!isTemplating() && informUser && getStateId() == Constraints.STATE_ACTIVE && getNotifyFlag()) {
			long millis = notifyNextMillis - currentTimeMillis;
			String millisText =
					Misc.distanceMillisToText(context, millis, millis > DateUtils.MINUTE_IN_MILLIS
							? Misc.Period.MINUTE : Misc.Period.SECOND);
			QuickToast.show(context,
					String.format(context.getString(R.string.task_set_for_fmt), millisText));
		}

		return true;
	}

	public boolean delete(Context context) {
		return deleteEx(context, false, CONTENT_URI);
	}

	public boolean deleteFromUI(Context context) {
		return deleteEx(context, true, CONTENT_URI);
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

	public int getStateId() {
		return stateId;
	}

	public void setStateId(int value) {
		includeChangeField(ColumnEnum.STATE_ID);
		this.stateId = Constraints.StateParam.adjustStateId(value);
	}

	public void toggleState() {
		setStateId(stateId != Constraints.STATE_DONE ? Constraints.STATE_DONE
				: Constraints.STATE_ACTIVE);
	}

	public boolean getLockFlag() {
		return lockFlag;
	}

	public void setLockFlag(boolean value) {
		includeChangeField(ColumnEnum.LOCK_FLAG);
		this.lockFlag = value;
	}

	public String getName() {
		return name;
	}

	public String getDisplayName(Context context) {
		return (!TextUtils.isEmpty(name) ? name : context.getString(R.string.task));
	}

	public static String getDefaultName(Context context, long id) {
		return context.getString(R.string.task) + (id > 0 ? " #" + id : "");
	}

	public void setName(CharSequence value) {
		includeChangeField(ColumnEnum.NAME);
		this.name = Misc.adjustString(value);
	}

	/*
	 * Notify
	 */
	public boolean getNotifyFlag() {
		return notifyFlag;
	}

	public void setNotifyFlag(boolean value) {
		includeChangeField(ColumnEnum.NOTIFY_FLAG);
		this.notifyFlag = value;
	}

	public long getNotifyStartMillis() {
		return notifyStartMillis;
	}

	public void setNotifyStartMillis(long value) {
		includeChangeField(ColumnEnum.NOTIFY_START_MILLIS);
		this.notifyStartMillis = value;
	}

	public long getNotifyNextMillis() {
		return notifyNextMillis;
	}

	private void setNotifyNextMillis(long value) {
		// includeChangeField(ColumnEnum.NOTIFY_NEXT_MILLIS);
		this.notifyNextMillis = value;
	}

	/*
	 * Sound and Vibrate
	 */
	public boolean isNotifySoundFlag() {
		return notifySoundFlag;
	}

	public void setNotifySoundFlag(boolean value) {
		includeChangeField(ColumnEnum.NOTIFY_SOUND_FLAG);
		this.notifySoundFlag = value;
	}

	public boolean isNotifyVibrateFlag() {
		return notifyVibrateFlag;
	}

	public void setNotifyVibrateFlag(boolean value) {
		includeChangeField(ColumnEnum.NOTIFY_VIBRATE_FLAG);
		this.notifyVibrateFlag = value;
	}

	public RepeatData getRepeatData() {
		return repeatData;
	}

}
