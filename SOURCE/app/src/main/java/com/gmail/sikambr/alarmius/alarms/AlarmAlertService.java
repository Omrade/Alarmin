package com.gmail.sikambr.alarmius.alarms;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.Queue;
import java.util.concurrent.TimeUnit;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.database.Cursor;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.text.TextUtils;
import android.text.format.DateUtils;

import com.gmail.sikambr.alarmius.Log;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alarmius.UserLog;
import com.gmail.sikambr.alarmius.database.DatabaseProvider;
import com.gmail.sikambr.alarmius.tables.Tables;

public class AlarmAlertService extends Service implements Tables.Alarms {

	static final String EVENT_KEY = "event";
	
	ServiceHandler serviceHandler = new ServiceHandler();
	final Queue<AlertInfo> alertQueue = new LinkedList<AlertInfo>();

	public enum StopEvent {
		UNKNOWN, BACK_BUTTON, STOP_BUTTON, SNOOZE_BUTTON, SCREEN_CLICK, AUTOSTOP, SHAKE, FLIP
	};

	private boolean stopped;

	private Integer saveVolume = null;
	private AlarmSoundPlayer soundPlayer;
	private Vibrator vibratorService;
	private String vibratePatternText;

	private boolean useDeviceSoundProfilesFlag;
	private boolean shakeToStopFlag;
	private boolean flipToStopFlag;
	private String voiceTtsEngine;

	private SensorListener sensorListener;
	
	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override
        public void onReceive(Context context, Intent intent) {
			String action = intent.getAction();
			if (action.equals(Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_STOP)) {
				StopEvent event = (StopEvent) intent.getSerializableExtra(EVENT_KEY);
	            stopAlert(event);
			} else if (action.equals(Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_CHECK)) {
				if (!alertQueue.isEmpty())
					startActivity(getAlertActivityIntent(alertQueue.element().getAlarmInfo()));
			} else if (action.equals(Setup.INTENT_ACTION_DATABASE_REOPENED)) {
				stopSelf();
			}
		}
	};

	@Override
	public void onCreate() {
		super.onCreate();
		if (Log.LOGD)
			Log.d(getClass(), "onCreate");

		UserLog.init(this);

        IntentFilter filter = new IntentFilter();
        filter.addAction(Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_STOP);
        filter.addAction(Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_CHECK);
        registerReceiver(receiver, filter);
		
	}

	@Override
	public void onDestroy() {
		if (UserLog.isEnabled())
			UserLog.log(getClass(), "onDestroy", "[1]");
        unregisterReceiver(receiver);
		AlarmWakeLock.release();
		relaxResources();
		super.onDestroy();
		if (UserLog.isEnabled())
			UserLog.log(getClass(), "onDestroy", "[2]");
	}

	private void loadSettings() {
		if (Log.LOGD)
			Log.d(getClass(), "loadSettings");
		// Settings Flag
		{
			String[] columns =
					new String[] { Tables.Settings.Columns.USE_DEVICE_SOUND_PROFILES,
							Tables.Settings.Columns.ALARM_SHAKE_TO_STOP,
							Tables.Settings.Columns.ALARM_FLIP_TO_STOP };
			int[] intValues =
					new int[] { Tables.Settings.Constraints.USE_DEVICE_SOUND_PROFILES_DEFAULT,
							Tables.Settings.Constraints.ALARM_SHAKE_TO_STOP_DEFAULT,
							Tables.Settings.Constraints.ALARM_FLIP_TO_STOP_DEFAULT };
			Tables.getTableIntValues(this, Tables.Settings.TABLE_NAME,
					Tables.Settings.Constraints.VALID_WHERE, columns, intValues);
			useDeviceSoundProfilesFlag = Misc.intToBool(intValues[0]);
			shakeToStopFlag = Misc.intToBool(intValues[1]);
			flipToStopFlag = Misc.intToBool(intValues[2]);

			voiceTtsEngine = Tables.getTableStringValue(this, Tables.Settings.TABLE_NAME,
					Tables.Settings.Constraints.VALID_WHERE, Tables.Settings.Columns.VOICE_TTS_ENGINE, null);

		}

	}

	@Override
	public IBinder onBind(Intent intent) {
		if (Log.LOGD)
			Log.d(getClass(), "onBind");
		return null;
	}

	public int onStartCommand(Intent intent, int flags, int startId) {

		if (UserLog.isEnabled())
			UserLog.log(getClass(), "onStartCommand", "[1]");

		AlarmInfo alarmInfo = (AlarmInfo) intent.getParcelableExtra(AlarmInfo.INFO_KEY);
		if (alarmInfo == null || alertQueue.contains(alarmInfo)) {
			if (UserLog.isEnabled())
				UserLog.log(getClass(), "onStartCommand", "[2] alarmInfo is null or already containts");
			stopServiceDelayed();
			return START_NOT_STICKY;
		}

		boolean isFirst = alertQueue.isEmpty();
		alertQueue.add(new AlertInfo(startId, alarmInfo));
		if (isFirst) {
			loadSettings();
			newAlert();
		}

		if (UserLog.isEnabled())
			UserLog.log(getClass(), "onStartCommand", "[2]");

		return START_REDELIVER_INTENT;
	}

	private void stopServiceDelayed() {
		serviceHandler.sendEmptyMessageDelayed(ServiceHandler.STOP_SELF,
				TimeUnit.SECONDS.toMillis(5));
	}
	
	public static void startAlertExternal(Context context, AlarmInfo alarmInfo) {
		AlarmWakeLock.acquireIfNeed(context);
		Intent intent = new Intent(context, AlarmAlertService.class);
		intent.putExtra(AlarmInfo.INFO_KEY, alarmInfo);
		if (Build.VERSION.SDK_INT >= 26) {
			context.startForegroundService(intent);
		} else {
			context.startService(intent);
		}
	}
	
	public static void showAlertExternal(Context context) {
		context.sendBroadcast(new Intent(Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_CHECK));
	}
	
	private Intent getAlertActivityIntent(AlarmInfo alarmInfo) {
		Intent intent = new Intent(this, AlarmAlertActivity.class);
		intent.putExtra(AlarmInfo.INFO_KEY, alarmInfo);
		intent.setFlags(Intent.FLAG_ACTIVITY_NO_HISTORY | Intent.FLAG_ACTIVITY_NEW_TASK);
		return intent;
	}

	private void newAlert() {

		if (UserLog.isEnabled())
			UserLog.log(getClass(), "newAlert", "[1]");

		relaxResources();

		if (alertQueue.isEmpty()) {
			if (UserLog.isEnabled())
				UserLog.log(getClass(), "newAlert", "[2] - alertQueue.isEmpty()");
			AlarmWakeLock.release();
			stopServiceDelayed();
			return;
		}

		stopped = false;
		AlarmWakeLock.acquireIfNeed(this);

		AlarmInfo alarmInfo = alertQueue.element().getAlarmInfo();
		
		Intent alertIntent = getAlertActivityIntent(alarmInfo);
		
		NotificationManager notifyManager =
				(NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
		assert notifyManager != null;

		String name = alarmInfo.getName();
		if (TextUtils.isEmpty(name))
			name = getString(R.string.alarm);

		// @formatter:off
		Notification.Builder builder = new Notification.Builder(this)
				.setWhen(System.currentTimeMillis())
				.setSmallIcon(R.drawable.notify_alarm_alert)
				.setTicker(name)
				.setContentTitle(name)
				.setContentIntent(PendingIntent.getActivity(this, 0, alertIntent, PendingIntent.FLAG_UPDATE_CURRENT));
		// @formatter:on

		startForeground(Setup.NOTIFY_ALARM_ALERTING, builder.getNotification());
		startActivity(alertIntent);

		// Autostop
		long autostopMillis = alarmInfo.getAutostopSeconds() * DateUtils.SECOND_IN_MILLIS;
		if (autostopMillis <= 0)
			autostopMillis = DateUtils.HOUR_IN_MILLIS;
		serviceHandler.sendEmptyMessageDelayed(ServiceHandler.AUTOSTOP, autostopMillis);

		// Alert
		boolean voiceFlag = alarmInfo.getVoiceFlag();
		boolean soundFlag = alarmInfo.getSoundFlag();
		boolean vibrateFlag = alarmInfo.getVibrateFlag();

		// Volume
		AudioManager audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
		assert audioManager != null;

		// Use device sound profiles
		if (useDeviceSoundProfilesFlag) {
			switch (audioManager.getRingerMode()) {
			// case AudioManager.RINGER_MODE_NORMAL:
			// break;
			case AudioManager.RINGER_MODE_VIBRATE:
				voiceFlag = false;
				soundFlag = false;
				break;
			case AudioManager.RINGER_MODE_SILENT:
				voiceFlag = false;
				soundFlag = false;
				vibrateFlag = false;
				break;
			}
		}

		// Voice
		if (voiceFlag) {
			AlarmVoiceService.voice(this, alarmInfo.decodeVoiceText(this), voiceTtsEngine);
			// Thread thread = new Thread(new VoiceRunnable(this, alarmInfo.getDecodedVoiceText()));
			// thread.start(); // запускаем
			// voiceRepeatAfterSeconds = alarmInfo.getVoiceRepeatAfterSeconds();
			// textToSpeech = new TextToSpeech(this, new TextToSpeechInitListener());
			// localHandler.sendEmptyMessage(LocalHandler.VOICE);
		}

		// Sound
		if (soundFlag && soundPlayer == null) {

			if (saveVolume == null)
				saveVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);

			int volume =
					audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
							* alarmInfo.getVolumePercent() / 100;
			audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0);

			soundPlayer = AlarmSoundPlayer.create(this, alarmInfo);
			serviceHandler.sendEmptyMessageDelayed(ServiceHandler.SOUND,
					alarmInfo.getSoundDelaySeconds() * DateUtils.SECOND_IN_MILLIS);
		}

		// Vibrator
		vibratePatternText = alarmInfo.getVibratePatternText();
		if (vibrateFlag && vibratorService == null) {
			vibratorService = ((Vibrator) getSystemService(VIBRATOR_SERVICE));
			serviceHandler.sendEmptyMessageDelayed(ServiceHandler.VIBRATE,
					alarmInfo.getVibrateDelaySeconds() * DateUtils.SECOND_IN_MILLIS);
		}

		if (sensorListener == null)
			sensorListener = new SensorListener();
		else sensorListener.init();


		if (UserLog.isEnabled()) {
			UserLog.log(getClass(), "newAlert", "[2] alarm=#%d, time=%s", alarmInfo.getId(),
					UserLog.getMillisText(alarmInfo.getNextMillis()));
		}

	}

	void relaxResources() {

		if (UserLog.isEnabled())
			UserLog.log(getClass(), "relaxResources", "[1] - begin");

		if (sensorListener != null) {
			sensorListener.unregister();
			sensorListener = null;
		}

		serviceHandler.removeCallbacksAndMessages(null);
		if (UserLog.isEnabled())
			UserLog.log(getClass(), "relaxResources", "serviceHandler.removeCallbacksAndMessages");

		AlarmAlertActivity.finishActivity(this);
		if (UserLog.isEnabled())
			UserLog.log(getClass(), "relaxResources", "AlarmAlertActivity.finishActivity");

		AlarmVoiceService.stop(this);
		if (UserLog.isEnabled())
			UserLog.log(getClass(), "relaxResources", "AlarmVoiceService.stop");

		if (soundPlayer != null) {
			soundPlayer.release();
			if (UserLog.isEnabled())
				UserLog.log(getClass(), "relaxResources", "soundPlayer.release");
			soundPlayer = null;
		}

		if (saveVolume != null) {
			AudioManager audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
			if (UserLog.isEnabled())
				UserLog.log(getClass(), "relaxResources", "getSystemService(AUDIO_SERVICE)");
			if (audioManager != null) {
				audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, saveVolume, 0);
				if (UserLog.isEnabled())
					UserLog.log(getClass(), "relaxResources", "audioManager.setStreamVolume");
				saveVolume = null;
			}
		}

		// Vibrator
		if (vibratorService != null) {
			vibratorService.cancel();
			if (UserLog.isEnabled())
				UserLog.log(getClass(), "relaxResources", "vibratorService.cancel");
			vibratorService = null;
		}

		stopForeground(true);
		if (UserLog.isEnabled())
			UserLog.log(getClass(), "relaxResources", "stopForeground(true)");

		if (UserLog.isEnabled())
			UserLog.log(getClass(), "relaxResources", "[2] - end");

	}

	public void stopAlert(StopEvent event) {

		if (event == null)
			event = StopEvent.UNKNOWN;

		stopped = true;

		if (UserLog.isEnabled())
			UserLog.log(getClass(), "stopAlert [1] - " + event.name());

		AlertInfo alertInfo = alertQueue.poll();

		if (alertInfo != null && !alertInfo.getAlarmInfo().isTesting()) {

			boolean snooze = (event != StopEvent.STOP_BUTTON);

			ContentResolver resolver = getContentResolver();
			assert resolver != null;

			try {

				Uri uri = Uri.withAppendedPath(DatabaseProvider.CONTENT_URI_CUSTOM, TABLE_NAME);

				Cursor cursor =
						resolver.query(uri, null, Columns.ID + "="
								+ alertInfo.getAlarmInfo().getId(), null, null);

				if (cursor != null) {

					if (cursor.moveToFirst()) {

						long currentMillis =
								Misc.startMinuteMillis(System.currentTimeMillis())
										+ DateUtils.MINUTE_IN_MILLIS;

						do {
							AlarmInfo info = new AlarmInfo(cursor);

							if (info.getStateId() == Constraints.STATE_OFF)
								continue;

							ContentValues values = new ContentValues();

							if (snooze && info.getSnoozeMinutes() > 0) {
								values.put(Columns.STATE_ID, Constraints.STATE_SNOOZE);
								long alertMillis =
										currentMillis + info.getSnoozeMinutes()
												* DateUtils.MINUTE_IN_MILLIS;
								values.put(Columns.NEXT_MILLIS, alertMillis);
							} else if (info.getRepeatData().getRepeatId() == Constraints.REPEAT_OFF) {
								values.put(Columns.STATE_ID, Constraints.STATE_OFF);
							} else if (info.getRepeatData().getRepeatId() == Constraints.REPEAT_DISPOSABLE) {
								info.delete(this);
								continue;
							} else {
								info.setStateId(Constraints.STATE_ON);
								info.getContentValues(values, System.currentTimeMillis() + 1
										* DateUtils.MINUTE_IN_MILLIS);
							}

							resolver.update(uri, values, Columns.ID + "=?",
									new String[] { Long.toString(info.getId()) });

						} while (cursor.moveToNext());
					}
					cursor.close();
				}

			} finally {
				AlarmReceiver.updateAll(this, getClass().getSimpleName() + ".stopAlert()");
				resolver.notifyChange(TABLE_CONTENT_URI, null, false);
			}

		}

		newAlert();

		if (UserLog.isEnabled())
			UserLog.log(getClass(), "stopAlert [2] - " + event.name());

	}

	public static void stopAlertExternal(Context context, StopEvent event) {
		Intent intent = new Intent(Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_STOP);
		intent.putExtra(EVENT_KEY, event);
		context.sendBroadcast(intent);
	}
	
	static class AlertInfo {
		private final int startId;
		private final AlarmInfo alarmInfo;

		AlertInfo(int startId, AlarmInfo alarmInfo) {
			this.startId = startId;
			this.alarmInfo = alarmInfo;
		}

		public int getStartId() {
			return startId;
		}

		public AlarmInfo getAlarmInfo() {
			return alarmInfo;
		}
	}

	class ServiceHandler extends Handler {

		public static final int STOP_SELF = 10;
		public static final int AUTOSTOP = 20;
		public static final int SOUND = 30;
		public static final int VIBRATE = 40;

		@Override
		public void handleMessage(Message msg) {

			switch (msg.what) {
			case STOP_SELF: {
				if (Log.LOGD)
					Log.d(getClass(), "STOP_SELF - alertQueue.isEmpty()=" + alertQueue.isEmpty());
				if (alertQueue.isEmpty())
					stopSelf();
				break;
			}
			case AUTOSTOP: {
				if (Log.LOGD)
					Log.d("*** autostop ***");
				stopAlert(StopEvent.AUTOSTOP);
				break;
			}
			case SOUND: {
				if (Log.LOGD)
					Log.d(getClass(), "handleMessage(SOUND) - soundPlayer is null="
							+ (soundPlayer == null));
				if (soundPlayer == null)
					return;
				soundPlayer.start();
				break;
			}
			case VIBRATE: {
				if (Log.LOGD)
					Log.d(getClass(), "handleMessage(SOUND) - vibrator is null="
							+ (vibratorService == null));
				if (vibratorService == null)
					return;

				long[] pattern = null;

				if (!TextUtils.isEmpty(vibratePatternText)) {
					String[] strList = vibratePatternText.split("\\D");
					if (strList != null) {
						ArrayList<Long> longs = new ArrayList<Long>();
						for (String s : strList) {
							try {
								longs.add(Long.parseLong(s));
							} catch (Exception e) {
							}
						}
						if (longs.size() > 0) {
							pattern = new long[longs.size()];
							for (int i = 0; i < longs.size(); i++)
								pattern[i] = longs.get(i);
						}
					}
				}

				if (pattern == null || pattern.length == 0)
					pattern = Tables.Alarms.Constraints.VIBRATE_PATTERN_LONGS_DEFAULT;

				vibratorService.vibrate(pattern, 0);
				break;
			}
			}
		}
	};

	class SensorListener implements SensorEventListener {

		private static final int SHAKE_FORCE_THRESHOLD = 700;
		private static final int SHAKE_TIME_THRESHOLD = 100;
		private static final int SHAKE_TIMEOUT = 500;
		private static final int SHAKE_DURATION = 1000;
		private static final int SHAKE_COUNT = 5;

		private float[] accelerometrValues = { -1.0f, -1.0f, -1.0f };
		private long shakeLastTime;
		private int shakeCount = 0;
		private long shakeLastShake;
		private long shakeLastForce;

		private int screenPosition = 0;
		private float[] rotationMatrix = new float[16];
		private float[] orientationValues = new float[3];

		private final SensorManager sensorManager;

		public SensorListener() {

			sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);

			if (shakeToStopFlag || flipToStopFlag) {
				sensorManager.registerListener(this,
						sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER),
						SensorManager.SENSOR_DELAY_GAME); // Иначе не чувствительно
			}
			if (flipToStopFlag) {
				sensorManager.registerListener(this,
						sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD),
						SensorManager.SENSOR_DELAY_UI);
			}

		}

		public void unregister() {
			if (sensorManager != null)
				sensorManager.unregisterListener(this);
		}

		public void init() {
			shakeCount = 0;
			screenPosition = 0;
		}

		@Override
		public void onSensorChanged(SensorEvent event) {

			if (stopped)
				return;

			switch (event.sensor.getType()) {
			case Sensor.TYPE_ACCELEROMETER: {

				long nowMillis = System.currentTimeMillis();
				if ((nowMillis - shakeLastForce) > SHAKE_TIMEOUT)
					shakeCount = 0;
				if ((nowMillis - shakeLastTime) > SHAKE_TIME_THRESHOLD) {
					long diff = nowMillis - shakeLastTime;
					float speed =
							Math.abs(event.values[0] + event.values[1] + event.values[2]
									- accelerometrValues[0] - accelerometrValues[1]
									- accelerometrValues[2])
									/ diff * 10000;
					if (speed > SHAKE_FORCE_THRESHOLD) {
						if ((++shakeCount >= SHAKE_COUNT)
								&& (nowMillis - shakeLastShake > SHAKE_DURATION)) {
							if (Log.LOGD)
								Log.d("mShakeCount = " + shakeCount);
							shakeLastShake = nowMillis;
							shakeCount = 0;
							if (shakeToStopFlag)
								stopAlert(StopEvent.SHAKE);
						}
						shakeLastForce = nowMillis;
					}
					shakeLastTime = nowMillis;
					accelerometrValues[0] = event.values[0];
					accelerometrValues[1] = event.values[1];
					accelerometrValues[2] = event.values[2];
				}
				break;
			}
			case Sensor.TYPE_MAGNETIC_FIELD: {
				// Получаем матрицу поворота
				if (SensorManager.getRotationMatrix(rotationMatrix, null, accelerometrValues,
						event.values)) {
					// Получаем данные ориентации устройства в пространстве
					SensorManager.getOrientation(rotationMatrix, orientationValues);
					int degrees = Math.abs((int) Math.toDegrees(orientationValues[2]));
					int newPosition;
					final int degreesOffset = 20;
					if (degrees < degreesOffset)
						newPosition = 1;
					else if (degrees > 180 - degreesOffset)
						newPosition = -1;
					else
						newPosition = 0;
					if (Log.LOGD)
						Log.d("-=FLIP=- degrees = " + degrees + ", newPosition = " + newPosition + ". screenPosition = " + screenPosition);
					if (screenPosition == 0)
						screenPosition = newPosition;
					else if (screenPosition + newPosition == 0) {
						screenPosition = 0;
						if (flipToStopFlag)
							stopAlert(StopEvent.FLIP);
					}
				}
				break;
			}
			}

		}

		@Override
		public void onAccuracyChanged(Sensor sensor, int accuracy) {}

	};

	static class AlarmWakeLock {

		private static PowerManager.WakeLock wakeLock;

		static void acquireIfNeed(Context context) {
			if (wakeLock != null) {
				if (UserLog.isEnabled())
					UserLog.log(AlarmWakeLock.class, "acquireIfNeed", " - already locked");
				return;
			}
			acquire(context);
		}

//		@SuppressLint("InvalidWakeLockTag")
		static void acquire(Context context) {

			if (UserLog.isEnabled())
				UserLog.log(AlarmWakeLock.class, "acquire", "[1] begin");

			release();

			context = context.getApplicationContext();
			if (UserLog.isEnabled())
				UserLog.log(AlarmWakeLock.class, "context.getApplicationContext");

			PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
			if (UserLog.isEnabled())
				UserLog.log(AlarmWakeLock.class, "acquire", "getSystemService(POWER_SERVICE).isScreenOn()=" + pm.isScreenOn());

			// В будильниках вместо FULL_WAKE_LOCK -> SCREEN_BRIGHT_WAKE_LOCK

			// PowerManager.SCREEN_BRIGHT_WAKE_LOCK deprecated
			// use {@link android.view.WindowManager.LayoutParams#FLAG_KEEP_SCREEN_ON} instead

			wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, Log.DEFAULT_TAG);
			wakeLock.acquire();

			if (UserLog.isEnabled())
				UserLog.log(AlarmWakeLock.class, "acquire", "[2] pm.isScreenOn()=" + pm.isScreenOn());

		}

		static void release() {
			if (wakeLock != null) {
				wakeLock.release();
				if (UserLog.isEnabled())
					UserLog.log(AlarmWakeLock.class, "release");
				wakeLock = null;
			}
		}

	}

}
