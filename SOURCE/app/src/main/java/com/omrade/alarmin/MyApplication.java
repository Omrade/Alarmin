package com.omrade.alarmin;

import android.app.Application;
import android.content.res.Configuration;

import com.omrade.alarmin.language.LanguageUtils;

public class MyApplication extends Application {

	Thread.UncaughtExceptionHandler saveHandler;

	@Override
	public void onCreate() {
		super.onCreate();
		
		if (Log.LOGD)
			Log.d(getClass(), "onCreate");

		UiSettings.initializeAppearance(this);
		UiSettings.applyIcon(this);
        LanguageUtils.appOnCreate(this);
		
		// Exception
		// Можно при объявлении проинить, но вдруг в следующих версия Андроид позже проинитит
		saveHandler = Thread.getDefaultUncaughtExceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
			@Override
			public void uncaughtException(Thread thread, Throwable e) {
				if (UserLog.isEnabled())
					UserLog.log(e);
				if (saveHandler == null) {
					e.printStackTrace();
					System.exit(1);
				}
				saveHandler.uncaughtException(thread, e);
			}
		});
	}

	@Override
	public void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		if (Log.LOGD)
			Log.d(getClass(), "onConfigurationChanged");
		LanguageUtils.appOnConfigurationChanged(this);
	}

}
