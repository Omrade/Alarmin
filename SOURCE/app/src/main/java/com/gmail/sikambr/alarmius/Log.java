package com.gmail.sikambr.alarmius;

import com.gmail.sikambr.alarmius.BuildConfig;
import com.gmail.sikambr.alib.AppUtils;

public class Log {

	public static final String DEFAULT_TAG = "SIKAMBR";
	public static final boolean LOGV = BuildConfig.DEBUG;
	public static final boolean LOGD = BuildConfig.DEBUG;

	public static void v(String msg) {
		android.util.Log.v(DEFAULT_TAG, msg);
	}

	public static void d(String msg) {
		android.util.Log.d(DEFAULT_TAG, msg);
	}

	public static void d(Class clazz, String method) {
		d(AppUtils.formatLog(clazz, method));
	}

	public static void d(Class clazz, String method, String params) {
		d(AppUtils.formatLog(clazz, method, params));
	}

	public static void d(Class clazz, String method, String params, Object... formatParams) {
		d(AppUtils.formatLog(clazz, method, String.format(params, formatParams)));
	}

	public static void e(String msg) {
		android.util.Log.e(DEFAULT_TAG, msg);
	}

}
