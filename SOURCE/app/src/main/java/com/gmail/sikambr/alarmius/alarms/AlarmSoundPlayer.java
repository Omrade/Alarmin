package com.gmail.sikambr.alarmius.alarms;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.media.MediaPlayer;
import android.media.MediaPlayer.OnErrorListener;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.MediaStore;
import android.text.TextUtils;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.UserLog;
import com.gmail.sikambr.alarmius.tables.Tables;
import com.gmail.sikambr.alib.FileUtils;
import com.gmail.sikambr.alib.QuickToast;

import java.io.File;
import java.util.Random;
import java.util.Timer;
import java.util.TimerTask;

public class AlarmSoundPlayer implements Tables.Alarms {

	private MediaPlayer mediaPlayer;

	// Android: How to create fade-in/fade-out sound effects for any music file that my app plays?
	// http://stackoverflow.com/questions/6884590/android-how-to-create-fade-in-fade-out-sound-effects-for-any-music-file-that-my
	private final int fadeDuration;
	private int currentVolume;
	public String soundDisplayName;

	private final static int INT_VOLUME_MAX = 100;
	private final static int INT_VOLUME_MIN = 0;
	private final static float FLOAT_VOLUME_MAX = 1;
	private final static float FLOAT_VOLUME_MIN = 0;

	private AlarmSoundPlayer(MediaPlayer player, int fadeIn, String soundName) {
		fadeDuration = fadeIn;
		this.soundDisplayName = soundName;
		mediaPlayer = player;
		mediaPlayer.setLooping(true);
		// if (Misc.isDebugMode()) mediaPlayer.setVolume(0.2f, 0.2f);
		mediaPlayer.setOnErrorListener(new OnErrorListener() {
			public boolean onError(MediaPlayer mp, int what, int extra) {
				AlarmSoundPlayer.this.release();
				return true;
			}
		});
	}

	public static AlarmSoundPlayer create(Context context, AlarmInfo alarmInfo) {

		MediaPlayer player = null;
		Constraints.SoundSourceParam sourceParam =
				Constraints.SoundSourceParam.getParam(alarmInfo.getSoundSourceId());
		String soundName = null;

		Uri uri = null;
		switch (sourceParam) {
		case FILE:
			uri = FileUtils.getValidFileUri(context, alarmInfo.getSoundFileUriString());
			break;
		case FOLDER: {
			String folder = FileUtils.adjustFilePath(context, alarmInfo.getSoundFolder());
			if (TextUtils.isEmpty(folder))
				break;
			if (!(new File(folder)).exists()) {
				QuickToast.show(context, context.getString(R.string.folder_not_found) + '\n' + folder);
				break;
			}
			ContentResolver resolver = context.getContentResolver();
			assert resolver != null;
			// @formatter:off
				Cursor cursor = resolver.query(
					MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
					new String[] {MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.IS_MUSIC},
					MediaStore.Audio.Media.DATA + " like " + DatabaseUtils.sqlEscapeString(folder + '%'),
					// MediaStore.Audio.Media.IS_MUSIC + "!= 0" - на некоторых файлах, 
					// например /mnt/extSdCard/Ringtones/Операция Ы-Налетай торопись.mp3
					// возвращает 0
					null,
					null);
				// @formatter:on
			if (cursor != null) {
				try {
					/*
					 * if (Log.LOGD && cursor.moveToFirst()) do { Log.d(cursor.getString(1)+ "-" +
					 * cursor.getString(0)); } while (cursor.moveToNext());
					 */
					int count = cursor.getCount();
					if (count > 0) {
						Random random = new Random();
						cursor.moveToPosition(random.nextInt(count));
						File file = new File(cursor.getString(0));
						uri = Uri.fromFile(file);
						soundName = file.getName();
					}
				} finally {
					cursor.close();
				}
			}
			if (uri == null) {
				QuickToast.show(context,
						context.getString(R.string.folder_not_contain_sound_files) + '\n' + folder);
				break;
			}
			break;
		}
		}
		if (uri != null && !Misc.mediaUriExists(context, uri)) {
			QuickToast.show(context, context.getString(R.string.file_not_found) + '\n' + uri.getPath());
			uri = null;
		}
		player =
				MediaPlayer.create(
						context,
						uri != null ? uri : RingtoneManager
								.getDefaultUri(RingtoneManager.TYPE_ALARM));
		if (player == null && uri != null) {
			QuickToast.show(context,
					context.getString(R.string.cannot_load_sound_file) + '\n' + uri.getPath());
			player =
					MediaPlayer.create(context,
							RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
		}

		if (player == null) {
			UserLog.showError(context, "Cannot create MediaPlayer");
			return null;
		}

		return new AlarmSoundPlayer(player, alarmInfo.getFadeInSeconds() * 1000, soundName);

	}

	public void release() {
		if (mediaPlayer != null) {
			MediaPlayer mp = mediaPlayer;
			mediaPlayer = null;
			mp.reset();
			mp.release();
		}
	}

	public void start() {

		// Set current volume, depending on fade or not
		if (fadeDuration > 0)
			currentVolume = INT_VOLUME_MIN;
		else
			currentVolume = INT_VOLUME_MAX;

		updateVolume(0);

		// Play music
		if (!mediaPlayer.isPlaying())
			mediaPlayer.start();

		// Start increasing volume in increments
		if (fadeDuration > 0) {
			final Timer timer = new Timer(true);
			TimerTask timerTask = new TimerTask() {
				@Override
				public void run() {
					updateVolume(1);
					if (mediaPlayer == null || currentVolume == INT_VOLUME_MAX) {
						timer.cancel();
						timer.purge();
					}
				}
			};

			// calculate delay, cannot be zero, set to 1 if zero
			int delay = fadeDuration / INT_VOLUME_MAX;
			if (delay == 0)
				delay = 1;

			timer.schedule(timerTask, delay, delay);
		}
	}

	public void pause(int fadeDuration) {
		// Set current volume, depending on fade or not
		if (fadeDuration > 0)
			currentVolume = INT_VOLUME_MAX;
		else
			currentVolume = INT_VOLUME_MIN;

		updateVolume(0);

		// Start increasing volume in increments
		if (fadeDuration > 0) {
			final Timer timer = new Timer(true);
			TimerTask timerTask = new TimerTask() {
				@Override
				public void run() {
					updateVolume(-1);
					if (mediaPlayer == null || currentVolume == INT_VOLUME_MIN) {
						// Pause music
						if (mediaPlayer != null && mediaPlayer.isPlaying())
							mediaPlayer.pause();
						timer.cancel();
						timer.purge();
					}
				}
			};

			// calculate delay, cannot be zero, set to 1 if zero
			int delay = fadeDuration / INT_VOLUME_MAX;
			if (delay == 0)
				delay = 1;

			timer.schedule(timerTask, delay, delay);
		}
	}

	private void updateVolume(int change) {
		// increment or decrement depending on type of fade
		currentVolume = currentVolume + change;

		// ensure iVolume within boundaries
		if (currentVolume < INT_VOLUME_MIN)
			currentVolume = INT_VOLUME_MIN;
		else if (currentVolume > INT_VOLUME_MAX)
			currentVolume = INT_VOLUME_MAX;

		// convert to float value
		float fVolume =
				1 - ((float) Math.log(INT_VOLUME_MAX - currentVolume) / (float) Math
						.log(INT_VOLUME_MAX));

		// ensure fVolume within boundaries
		if (fVolume < FLOAT_VOLUME_MIN)
			fVolume = FLOAT_VOLUME_MIN;
		else if (fVolume > FLOAT_VOLUME_MAX)
			fVolume = FLOAT_VOLUME_MAX;

		if (mediaPlayer != null)
			mediaPlayer.setVolume(fVolume, fVolume);
	}
}
