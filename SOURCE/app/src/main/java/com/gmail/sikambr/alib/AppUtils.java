package com.gmail.sikambr.alib;

import java.util.Map;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.SharedPreferences.Editor;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.support.v4.app.ActivityCompat;
import android.support.v4.content.ContextCompat;

public class AppUtils {

	private static boolean debugMode = false;

	static boolean isDebugMode() {
		return debugMode;
	}

	public static void setDebugMode(boolean debugMode) {
		AppUtils.debugMode = debugMode;
	}

	public static boolean isKitKatOrLater() {
		return Build.VERSION.SDK_INT >= 19;
	}

	public static boolean isMarshmallowOrLater() {
		return Build.VERSION.SDK_INT >= 23;
	}

	public static boolean hasSelfPermission(Context context, String permission) {

		if (!isMarshmallowOrLater()) {
			return true;
		}

		// http://developer.android.com/intl/ru/training/permissions/requesting.html
        // %ANDROID_SDK_%\samples\android-23\system\RuntimePermissions\Application\src\main\java\com\example\android\system\runtimepermissions\PermissionUtil.java
        // http://inthecheesefactory.com/blog/things-you-need-to-know-about-android-m-permission-developer-edition/en
        // https://androidhub.intel.com/posts/blundell/You_have_permission_to.html

        return (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED);

	}

	public static String getVersionText(Context context) {
		PackageInfo packageInfo;
		try {
			packageInfo = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
		} catch (NameNotFoundException e) {
			return "unknown version";
		}
		return packageInfo.versionName + '.' + packageInfo.versionCode;
	}

	// @formatter:off
	public static String formatLog(Class clazz, String method) {
		return formatLog(clazz, method, null);
	}
	public static String formatLog(Class clazz, String method, String params) {
		String msg = clazz.getSimpleName();
		// method
		if (!TextUtils.isEmpty(method))
			msg += '.' + method + (method.charAt(method.length() - 1) == ')' ? "" : "()");
		// params
		if (!TextUtils.isEmpty(params))
			msg += ' ' + params;
		return msg;
	}
	public static String formatLog(Class clazz, String method, String params, Object... formatParams) {
		return formatLog(clazz, method, params, String.format(params, formatParams));
	}
	// @formatter:on	

	public static void setEnabledView(View view, boolean enabled) {
		if (view == null)
			return;
		view.setEnabled(enabled);
		if (view instanceof ViewGroup) {
			ViewGroup group = (ViewGroup) view;
			for (int i = 0; i < group.getChildCount(); i++) {
				setEnabledView(group.getChildAt(i), enabled);
			}
		}
	}

	public static void copySharedPreferences(SharedPreferences sourcePreferences,
			SharedPreferences targetPreferences) {
		Editor targetEditor = targetPreferences.edit();
		targetEditor.clear();
		for (Map.Entry<String, ?> entry : sourcePreferences.getAll().entrySet()) {
			String key = entry.getKey();
			Object value = entry.getValue();
			if (value instanceof Boolean)
				targetEditor.putBoolean(key, ((Boolean) value).booleanValue());
			else if (value instanceof Float)
				targetEditor.putFloat(key, ((Float) value).floatValue());
			else if (value instanceof Integer)
				targetEditor.putInt(key, ((Integer) value).intValue());
			else if (value instanceof Long)
				targetEditor.putLong(key, ((Long) value).longValue());
			else if (value instanceof String)
				targetEditor.putString(key, ((String) value));
		}
		targetEditor.commit();
	}

}
