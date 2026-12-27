package com.omrade.alarmin.alarms;

import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.speech.tts.TextToSpeech;
import android.text.TextUtils;

import com.omrade.alarmin.Log;
import com.omrade.alarmin.Misc;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.UserLog;

public class AlarmVoiceService extends Service implements TextToSpeech.OnInitListener {

	volatile boolean destroying;
	final Queue<String> voiceTexts = new ConcurrentLinkedQueue<String>();

	public static final String VOICE_TEXT = "voice_text";
	public static final String VOICE_ENGINE = "voice_engine";

	private TextToSpeech textToSpeech;

	@Override
	public void onCreate() {
		super.onCreate();
		if (Log.LOGD)
			Log.d(getClass(), "onCreate");
	}

	@Override
	public void onDestroy() {
		destroying = true;
		if (Log.LOGD)
			Log.d(getClass(), "onDestroy", "[1]");
		voiceTexts.clear();
		TextToSpeech localTTS = textToSpeech;
		textToSpeech = null;
		if (localTTS != null) {
			localTTS.stop();
			localTTS.shutdown();
		}
		if (Log.LOGD)
			Log.d(getClass(), "onDestroy", "[2]");
		super.onDestroy();
	}

	public static void voice(Context context, String text, String engine) {
		context.startService(new Intent(context, AlarmVoiceService.class)
				.putExtra(VOICE_TEXT, text).putExtra(VOICE_ENGINE, engine));
	}

	public static void stop(Context context) {
		context.stopService(new Intent(context, AlarmVoiceService.class));
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		if (Log.LOGD)
			Log.d(getClass(), "onStartCommand", "[1]");
		if (!destroying && intent != null) {
			String text = intent.getStringExtra(VOICE_TEXT);
			if (!TextUtils.isEmpty(text)) {
				voiceTexts.add(text);
				if (textToSpeech == null) {
					String engine = Misc.adjustString(intent.getStringExtra(VOICE_ENGINE));
					if (Log.LOGD)
						Log.d(getClass(), "Engine", engine);
					textToSpeech = new TextToSpeech(getApplicationContext(), this, engine);
				}
			}
		}
		if (Log.LOGD)
			Log.d(getClass(), "onStartCommand", "[2]");
		return START_NOT_STICKY;
	}

	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	@Override
	public void onInit(int status) {
		if (Log.LOGD)
			Log.d(getClass(), "onInit", "[1]");
		if (status == TextToSpeech.SUCCESS) {
			if (Log.LOGD)
				Log.d(getClass(), "onInit", "before textToSpeech.setLanguage");
			// Тормозит textToSpeech.setLanguage, и подвешивает Context
			if (destroying || textToSpeech == null)
				return;
			textToSpeech.setAudioAttributes(PlatformAlarm.audioAttributes());
			int result = textToSpeech.setLanguage(Locale.getDefault());
			if (Log.LOGD)
				Log.d(getClass(), "onInit", "after textToSpeech.setLanguage");

			if (result == TextToSpeech.LANG_MISSING_DATA
					|| result == TextToSpeech.LANG_NOT_SUPPORTED) {
				if (UserLog.isEnabled())
					UserLog.log(getClass(), "Language is not available.");
			} else {
				String text;
				while (!voiceTexts.isEmpty()) {
					text = voiceTexts.poll();
					if (destroying)
						return;
					textToSpeech.speak(text, TextToSpeech.QUEUE_ADD, null, "alarmin");
				}
			}
		} else {
			if (UserLog.isEnabled())
				UserLog.log(getClass(), "Could not initialize TextToSpeech.");
		}
		if (Log.LOGD)
			Log.d(getClass(), "onInit", "[2]");
	}

}
