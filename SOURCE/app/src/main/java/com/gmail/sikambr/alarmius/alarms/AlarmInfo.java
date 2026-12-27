package com.gmail.sikambr.alarmius.alarms;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

public class AlarmInfo extends CustomInfo implements Tables.Alarms {

	public static final String INFO_KEY = AlarmInfo.class.getSimpleName();

	private static final Uri CONTENT_URI = DatabaseProvider.CONTENT_URI_ALARMS;

	private static final int STRING_ID = R.string.alarm;

	private long currentMillisForNext;
	private long forcedNextMillis;

	private int stateId;
	private boolean lockFlag;
	private String name;
	// Time
	private int timeMinutes;
	private long startDateMillisUTC;
	private long nextMillis;
	private int offsetMillisUtcToLocal;
	private int snoozeMinutes;
	private int autostopSeconds;
	// Repeat
	private final RepeatData repeatData = new RepeatData();
	// Voice
	private boolean voiceFlag;
	private String voiceText;
	// Vibrate
	private boolean vibrateFlag;
	private int vibrateDelaySeconds;
	private String vibratePatternText;
	// Sound
	private boolean soundFlag;
	private int soundDelaySeconds;
	private int soundSourceId;
	private String soundFileUriString;
	private String soundFolder;
	private int fadeInSeconds;
	private int volumePercent;

	public AlarmInfo() {}

	public AlarmInfo(Parcel source) {
		readFromParcel(source);
	}

	public AlarmInfo(Cursor cursor) {
		readFromCursor(cursor);
	}

	public static final Parcelable.Creator<AlarmInfo> CREATOR =
			new Parcelable.Creator<AlarmInfo>() {
				public AlarmInfo createFromParcel(Parcel source) {
					return new AlarmInfo(source);
				}

				public AlarmInfo[] newArray(int size) {
					return new AlarmInfo[size];
				}
			};

	@Override
	public void refreshReceiver(Context context, String stack) {
		AlarmReceiver.updateAll(context, stack);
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
			// Time
			else if (column.equals(Columns.TIME_MINUTES))	setTimeMinutes(cursor.getInt(i));
			else if (column.equals(Columns.STARTDATE_MILLIS_UTC))setStartDateMillisUTC(cursor.getLong(i));
			else if (column.equals(Columns.NEXT_MILLIS))	setNextMillis(cursor.getLong(i));
			else if (column.equals(Columns.OFFSET_MILLIS_UTC_TO_LOCAL))	setOffsetMillisUtcToLocal(cursor.getInt(i));
			else if (column.equals(Columns.SNOOZE_MINUTES))	setSnoozeMinutes(cursor.getInt(i));
			else if (column.equals(Columns.AUTOSTOP_SECONDS))setAutostopSeconds(cursor.getInt(i));
			// Repeat
			else if (repeatData.readFromCursor(cursor, column, i));
			// Voice
			else if (column.equals(Columns.VOICE_FLAG)) 	setVoiceFlag(Misc.intToBool(cursor.getInt(i)));
			else if (column.equals(Columns.VOICE_TEXT)) 	setVoiceText(cursor.getString(i));
			// Vibrate
			else if (column.equals(Columns.VIBRATE_FLAG))			setVibrateFlag(Misc.intToBool(cursor.getInt(i)));
			else if (column.equals(Columns.VIBRATE_DELAY_SECONDS)) 	setVibrateDelaySeconds(cursor.getInt(i));
			else if (column.equals(Columns.VIBRATE_PATTERN_TEXT)) 	setVibratePatternText(cursor.getString(i));
			// Sound
			else if (column.equals(Columns.SOUND_FLAG))				setSoundFlag(Misc.intToBool(cursor.getInt(i)));
			else if (column.equals(Columns.SOUND_DELAY_SECONDS)) 	setSoundDelaySeconds(cursor.getInt(i));
			else if (column.equals(Columns.SOUND_SOURCE_ID))		setSoundSourceId(cursor.getInt(i));
			else if (column.equals(Columns.SOUND_FILE_URI))			setSoundFileUriString(cursor.getString(i));
			else if (column.equals(Columns.SOUND_FOLDER))			setSoundFolder(cursor.getString(i));
			else if (column.equals(Columns.FADE_IN_SECONDS))		setFadeInSeconds(cursor.getInt(i));
			else if (column.equals(Columns.VOLUME_PERCENT))			setVolumePercent(cursor.getInt(i));
			// @formatter:on
		}
		changeFields = 0;
	}


	@Override
	public void readFromParcel(Parcel source) {
		super.readFromParcel(source);
		//
		currentMillisForNext = source.readLong();
		// key
		stateId = source.readInt();
		lockFlag = Misc.intToBool(source.readInt());
		name = source.readString();
		// Time
		timeMinutes = source.readInt();
		startDateMillisUTC = source.readLong();
		nextMillis = source.readLong();
		offsetMillisUtcToLocal = source.readInt();
		snoozeMinutes = source.readInt();
		autostopSeconds = source.readInt();
		// Repeat
		repeatData.readFromParcel(source);
		// Voice
		voiceFlag = Misc.intToBool(source.readInt());
		voiceText = source.readString();
		// Vibrate
		vibrateFlag = Misc.intToBool(source.readInt());
		vibrateDelaySeconds = source.readInt();
		vibratePatternText = source.readString();
		// Sound
		soundFlag = Misc.intToBool(source.readInt());
		soundDelaySeconds = source.readInt();
		soundSourceId = source.readInt();
		soundFileUriString = source.readString();
		soundFolder = source.readString();
		fadeInSeconds = source.readInt();
		volumePercent = source.readInt();
	}

	@Override
	public void writeToParcel(Parcel dest, int flags) {
		super.writeToParcel(dest, flags);
		//
		dest.writeLong(currentMillisForNext);
		// key
		dest.writeInt(stateId);
		dest.writeInt(Misc.boolToInt(lockFlag));
		dest.writeString(name);
		// Time
		dest.writeInt(timeMinutes);
		dest.writeLong(startDateMillisUTC);
		dest.writeLong(nextMillis);
		dest.writeInt(offsetMillisUtcToLocal);
		dest.writeInt(snoozeMinutes);
		dest.writeInt(autostopSeconds);
		// Repeat
		repeatData.writeToParcel(dest, flags);
		// Voice
		dest.writeInt(Misc.boolToInt(voiceFlag));
		dest.writeString(voiceText);
		// Vibrate
		dest.writeInt(Misc.boolToInt(vibrateFlag));
		dest.writeInt(vibrateDelaySeconds);
		dest.writeString(vibratePatternText);
		// Sound
		dest.writeInt(Misc.boolToInt(soundFlag));
		dest.writeInt(soundDelaySeconds);
		dest.writeInt(soundSourceId);
		dest.writeString(soundFileUriString);
		dest.writeString(soundFolder);
		dest.writeInt(fadeInSeconds);
		dest.writeInt(volumePercent);
	}

	@Override
	public void setDefaultValues(Context context) {

		boolean isTemplateExist = readFromTemplate(context, CONTENT_URI);

		long currentMillis = System.currentTimeMillis();
		stateId = Constraints.STATE_DEFAULT;
		timeMinutes = Misc.convertMillisToMinutes(currentMillis);
		startDateMillisUTC = Misc.currentDateMillis(Misc.TIMEZONE_UTC);

		if (isTemplateExist)
			return;

		snoozeMinutes = Constraints.SNOOZE_DEFAULT;
		autostopSeconds = Constraints.AUTOSTOP_DEFAULT;
		// Repeat
		repeatData.setDefaultValues();
		// Voice
		voiceFlag = Misc.intToBool(Constraints.VOICE_FLAG_DEFAULT);
		//voiceText = Constraints.VOICE_TEXT_DEFAULT;
		// Vibrate
		vibrateFlag = Misc.intToBool(Constraints.VIBRATE_FLAG_DEFAULT);
		vibrateDelaySeconds = Constraints.ALERT_DELAY_DEFAULT;
		// vibratePatternText = Constraints.VIBRATE_PATTERN_TEXT_DEFAULT;
		// Sound
		soundFlag = Misc.intToBool(Constraints.SOUND_FLAG_DEFAULT);
		soundDelaySeconds = Constraints.ALERT_DELAY_DEFAULT;
		soundSourceId = Constraints.SOUND_SOURCE_DEFAULT;
		fadeInSeconds = Constraints.FADE_IN_DEFAULT;
		volumePercent = Constraints.VOLUME_DEFAULT;
		return;
	}

	public void getContentValues(ContentValues values, long currentMillis) {

		assert values != null;

		if (!isTemplating()) {
			if (isFieldChanged(ColumnEnum.STATE_ID))
				values.put(Columns.STATE_ID, getStateId());
			if (isFieldChanged(ColumnEnum.LOCK_FLAG))
				values.put(Columns.LOCK_FLAG, Misc.boolToInt(getLockFlag()));
			if (isFieldChanged(ColumnEnum.NAME))
				values.put(Columns.NAME, getName());
			if (isFieldChanged(ColumnEnum.TIME_MINUTES))
				values.put(Columns.TIME_MINUTES, getTimeMinutes());
			if (isFieldChanged(ColumnEnum.STARTDATE_MILLIS_UTC))
				values.put(Columns.STARTDATE_MILLIS_UTC, getStartDateMillisUTC());
		}
		if (isFieldChanged(ColumnEnum.SNOOZE_MINUTES))
			values.put(Columns.SNOOZE_MINUTES, getSnoozeMinutes());
		if (isFieldChanged(ColumnEnum.AUTOSTOP_SECONDS))
			values.put(Columns.AUTOSTOP_SECONDS, getAutostopSeconds());
		// Repeat
		repeatData.putContentValues(values);
		// Voice
		if (isFieldChanged(ColumnEnum.VOICE_FLAG))
			values.put(Columns.VOICE_FLAG, Misc.boolToInt(getVoiceFlag()));
		if (isFieldChanged(ColumnEnum.VOICE_TEXT))
			values.put(Columns.VOICE_TEXT, getVoiceText());
		// Vibrate
		if (isFieldChanged(ColumnEnum.VIBRATE_FLAG))
			values.put(Columns.VIBRATE_FLAG, Misc.boolToInt(getVibrateFlag()));
		if (isFieldChanged(ColumnEnum.VIBRATE_DELAY_SECONDS))
			values.put(Columns.VIBRATE_DELAY_SECONDS, getVibrateDelaySeconds());
		if (isFieldChanged(ColumnEnum.VIBRATE_PATTERN_TEXT))
			values.put(Columns.VIBRATE_PATTERN_TEXT, getVibratePatternText());
		// Sound
		if (isFieldChanged(ColumnEnum.SOUND_FLAG))
			values.put(Columns.SOUND_FLAG, Misc.boolToInt(getSoundFlag()));
		if (isFieldChanged(ColumnEnum.SOUND_DELAY_SECONDS))
			values.put(Columns.SOUND_DELAY_SECONDS, getSoundDelaySeconds());
		if (isFieldChanged(ColumnEnum.SOUND_SOURCE_ID))
			values.put(Columns.SOUND_SOURCE_ID, getSoundSourceId());
		if (isFieldChanged(ColumnEnum.SOUND_FILE_URI))
			values.put(Columns.SOUND_FILE_URI, getSoundFileUriString());
		if (isFieldChanged(ColumnEnum.SOUND_FOLDER))
			values.put(Columns.SOUND_FOLDER, getSoundFolder());
		if (isFieldChanged(ColumnEnum.FADE_IN_SECONDS))
			values.put(Columns.FADE_IN_SECONDS, getFadeInSeconds());
		if (isFieldChanged(ColumnEnum.VOLUME_PERCENT))
			values.put(Columns.VOLUME_PERCENT, getVolumePercent());

		if (!isTemplating() && getStateId() == Constraints.STATE_ON) {
			if (forcedNextMillis > 0) {
				nextMillis = forcedNextMillis;
				values.put(Columns.STATE_ID, Constraints.STATE_SNOOZE);
			} else {
				nextMillis =
						repeatData.calcNextMillis(
								Misc.convertMinutesToMillis(getTimeMinutes(),
										Misc.convertDateMillisUtcToLocal(getStartDateMillisUTC())),
								currentMillis);
			}
			values.put(Columns.NEXT_MILLIS, nextMillis);
			if (nextMillis == 0)
				values.put(Columns.STATE_ID, Constraints.STATE_OFF);
			else
				values.put(Columns.OFFSET_MILLIS_UTC_TO_LOCAL, Misc.offsetMillisUtcToLocal(nextMillis));
		}

	}

	public static AlarmInfo createByDefault(Context context) {
		return CustomInfo.createByDefault(context, AlarmInfo.class);
	}

	public static AlarmInfo createById(Context context, long id) {
		return CustomInfo.createById(context, id, AlarmInfo.class, CONTENT_URI);
	}

	public static AlarmInfo createFor(Context context, ActionKind action, long id) {
		return CustomInfo.createFor(context, action, id, AlarmInfo.class, CONTENT_URI);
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

	private boolean saveEx(Context context, boolean informUser) {

		assert context != null;

		ContentValues values = new ContentValues();

		long currentMillis = getCurrentMillisForNext();
		if (currentMillis <= 0)
			currentMillis = System.currentTimeMillis();

		getContentValues(values, currentMillis);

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
			AlarmReceiver.updateAll(context, getClass().getSimpleName() + ".saveEx()");
		}

		if (!isTemplating() && getStateId() == Constraints.STATE_ON && informUser) {
			long millis = nextMillis - System.currentTimeMillis();
			String millisText =
					Misc.distanceMillisToText(context, millis, millis > DateUtils.MINUTE_IN_MILLIS
							? Misc.Period.MINUTE : Misc.Period.SECOND);
			QuickToast.show(context,
					String.format(context.getString(R.string.alarm_set_for_fmt), millisText));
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

	public long getCurrentMillisForNext() {
		return currentMillisForNext;
	}

	public void setCurrentMillisForNext(long value) {
		this.currentMillisForNext = value;
	}

	public long getForcedNextMillis() {
		return forcedNextMillis;
	}

	public void setForcedNextMillis(long value) {
		this.forcedNextMillis = value;
	}

	public int getStateId() {
		return stateId;
	}

	public void setStateId(int value) {
		includeChangeField(ColumnEnum.STATE_ID);
		this.stateId = Constraints.StateParam.adjustStateId(value);
	}

	public boolean isActive() {
		return (stateId != Constraints.STATE_OFF);
	}

	public void toggleState() {
		setStateId(stateId != Constraints.STATE_OFF ? Constraints.STATE_OFF : Constraints.STATE_ON);
	}

	public boolean getLockFlag() {
		return lockFlag;
	}

	public void setLockFlag(boolean value) {
		includeChangeField(ColumnEnum.LOCK_FLAG);
		this.lockFlag = value;
	}

	@Override
	public String getName() {
		return name;
	}

	public String getDisplayName(Context context) {
		return (!TextUtils.isEmpty(name) ? name : context.getString(R.string.alarm));
	}

	@Override
	public void setName(CharSequence value) {
		includeChangeField(ColumnEnum.NAME);
		this.name = Misc.adjustString(value);
	}

	/********/
	/* Time */
	/********/

	public int getTimeMinutes() {
		return timeMinutes;
	}

	public void setTimeMinutes(int value) {
		includeChangeField(ColumnEnum.TIME_MINUTES);
		this.timeMinutes = Misc.adjustTimeMinutes(value);
	}

	public long getStartDateMillisUTC() {
		return startDateMillisUTC;
	}

	public long getStartDateMillisLocal() {
		return Misc.convertDateMillisUtcToLocal(getStartDateMillisUTC());
	}

	public void setStartDateMillisUTC(long value) {
		includeChangeField(ColumnEnum.STARTDATE_MILLIS_UTC);
		this.startDateMillisUTC = Misc.startDateMillis(value, Misc.TIMEZONE_UTC);
	}

	public long getNextMillis() {
		return nextMillis;
	}

	private void setNextMillis(long value) {
		// includeChangeField(ColumnEnum.TIME_MINUTES);
		this.nextMillis = value;
	}

	public int getOffsetMillisUtcToLocal() {
		return offsetMillisUtcToLocal;
	}

	private void setOffsetMillisUtcToLocal(int value) {
		// includeChangeField(ColumnEnum.TIME_MINUTES);
		this.offsetMillisUtcToLocal = value;
	}

	public void setTime(int hour, int minute) {
		setTimeMinutes(Misc.convertTimeToMinutes(hour, minute));
	}

	public int getHour() {
		return Misc.convertMinutesToHour(getTimeMinutes());
	}

	public int getMinute() {
		return Misc.convertMinutesToMinute(getTimeMinutes());
	}

	public int getSnoozeMinutes() {
		return snoozeMinutes;
	}

	public boolean isSnoozeValid() {
		return (snoozeMinutes > 0);
	}

	public void setSnoozeMinutes(int value) {
		includeChangeField(ColumnEnum.SNOOZE_MINUTES);
		this.snoozeMinutes = Constraints.SNOOZE_PARAMS.adjustValue(value);
	}

	public int getAutostopSeconds() {
		return autostopSeconds;
	}

	public void setAutostopSeconds(int value) {
		includeChangeField(ColumnEnum.AUTOSTOP_SECONDS);
		this.autostopSeconds = Constraints.AUTOSTOP_PARAMS.adjustValue(value);
	}

	public RepeatData getRepeatData() {
		return repeatData;
	}

	/*********/
	/* Voice */
	/*********/

	public boolean getVoiceFlag() {
		return voiceFlag;
	}

	public void setVoiceFlag(boolean value) {
		includeChangeField(ColumnEnum.VOICE_FLAG);
		this.voiceFlag = value;
	}

	public String getVoiceText() {
		return voiceText;
	}

	public void setVoiceText(CharSequence value) {
		includeChangeField(ColumnEnum.VOICE_TEXT);
		this.voiceText = Misc.adjustString(value);
	}
	
	public String getVoiceText(Context context) {
		if (!TextUtils.isEmpty(voiceText))
			return voiceText;
		else return getDefaultVoiceText(context);
	}
	
	public void setVoiceText(Context context, CharSequence value) {
		includeChangeField(ColumnEnum.VOICE_TEXT);
		if (getDefaultVoiceText(context).equals(value))
			value = null;
		this.voiceText = Misc.adjustString(value);
	}

	public String getDefaultVoiceText(Context context) {
		return context.getString(R.string.today) + " [time:EEEE, h:mm], [name]";
	}
	
	public String decodeVoiceText(Context context) {
		return decodeVoiceText(context, getVoiceText(context), getName());
	}
	
	public static String decodeVoiceText(Context context, CharSequence voiceText, CharSequence name) {
	
		long currentMillis = System.currentTimeMillis();
		
		String result = Misc.adjustString(voiceText);
		if (result == null)
			return null;

		Pattern pattern = Pattern.compile("\\[.*?\\]");
		Matcher matcher = pattern.matcher(result);
		
        StringBuffer buffer = new StringBuffer(result.length());
        while (matcher.find()) {
        	
        	String replacement = matcher.group();
        	
        	if ("[name]".equalsIgnoreCase(replacement)) {
        		if (name != null)
        			replacement = name.toString();
        		else replacement = "";
        	} else {
        		String[] prefixes = {"[date", "[time"};
        		for (int index = 0; index < prefixes.length; index++) {
        			String prefix = prefixes[index];
            		if (!replacement.toLowerCase().startsWith(prefix))
            			continue;
            		replacement = replacement.substring(prefix.length(), replacement.length()-1);
            		if (replacement.startsWith(":"))
            			replacement = replacement.substring(1);
            		if (replacement.trim().isEmpty()) {
            			if (index == 0)
            				replacement = Misc.getDateText(context, currentMillis);
            			else replacement = Misc.getTimeText(context, currentMillis);
            		} else {
            			// http://developer.android.com/reference/java/text/SimpleDateFormat.html
						try {
							replacement = new SimpleDateFormat(replacement).format(new Date(currentMillis));
						} catch (IllegalArgumentException e) {
							replacement = e.getLocalizedMessage();
						}
            		}
            		break;
				}
        	}
        	matcher.appendReplacement(buffer, replacement);
        }
        result = matcher.appendTail(buffer).toString();
        return result;
	}

	/***********/
	/* Vibrate */
	/***********/

	public boolean getVibrateFlag() {
		return vibrateFlag;
	}

	public void setVibrateFlag(boolean value) {
		includeChangeField(ColumnEnum.VIBRATE_FLAG);
		this.vibrateFlag = value;
	}

	public int getVibrateDelaySeconds() {
		return vibrateDelaySeconds;
	}

	public void setVibrateDelaySeconds(int value) {
		includeChangeField(ColumnEnum.VIBRATE_DELAY_SECONDS);
		this.vibrateDelaySeconds = Constraints.ALERT_DELAY_PARAMS.adjustValue(value);
	}

	public String getVibratePatternText() {
		return vibratePatternText;
	}

	public void setVibratePatternText(CharSequence value) {
		includeChangeField(ColumnEnum.VIBRATE_PATTERN_TEXT);
		this.vibratePatternText = Misc.adjustString(value);
	}

	/*********/
	/* Sound */
	/*********/

	public boolean getSoundFlag() {
		return soundFlag;
	}

	public void setSoundFlag(boolean value) {
		includeChangeField(ColumnEnum.SOUND_FLAG);
		this.soundFlag = value;
	}

	public int getSoundDelaySeconds() {
		return soundDelaySeconds;
	}

	public void setSoundDelaySeconds(int value) {
		includeChangeField(ColumnEnum.SOUND_DELAY_SECONDS);
		this.soundDelaySeconds = Constraints.ALERT_DELAY_PARAMS.adjustValue(value);
	}

	public int getSoundSourceId() {
		return soundSourceId;
	}

	public void setSoundSourceId(int value) {
		includeChangeField(ColumnEnum.SOUND_SOURCE_ID);
		this.soundSourceId = Constraints.SoundSourceParam.adjustValue(value);
	}

	public String getSoundFileUriString() {
		return soundFileUriString;
	}

	public void setSoundFileUriString(CharSequence value) {
		includeChangeField(ColumnEnum.SOUND_FILE_URI);
		this.soundFileUriString = Misc.adjustString(value);
	}

	public String getSoundFolder() {
		return soundFolder;
	}

	public void setSoundFolder(CharSequence value) {
		includeChangeField(ColumnEnum.SOUND_FOLDER);
		this.soundFolder = Misc.adjustString(value);
	}

	public int getFadeInSeconds() {
		return fadeInSeconds;
	}

	public void setFadeInSeconds(int value) {
		includeChangeField(ColumnEnum.FADE_IN_SECONDS);
		this.fadeInSeconds = Constraints.FADE_IN_PARAMS.adjustValue(value);
	}

	public int getVolumePercent() {
		return volumePercent;
	}

	public void setVolumePercent(int value) {
		includeChangeField(ColumnEnum.VOLUME_PERCENT);
		this.volumePercent = Constraints.VOLUME_PARAMS.adjustValue(value);
	}

}
