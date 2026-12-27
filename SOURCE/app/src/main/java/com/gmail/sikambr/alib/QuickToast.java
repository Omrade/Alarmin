package com.gmail.sikambr.alib;

import java.lang.ref.WeakReference;

import android.content.Context;
import android.widget.Toast;

public class QuickToast {

	private static WeakReference<Toast> lastToastRef = null;
	private static WeakReference<Context> lastContextRef = null;

	public static synchronized void show(Context context, CharSequence text) {
		Toast toast = null;
		Context appContext = context.getApplicationContext();
		if (appContext != null)
			context = appContext;
		if (lastToastRef == null || (toast = lastToastRef.get()) == null || lastContextRef == null
				|| lastContextRef.get() == null || lastContextRef.get() != context) {
			if (AppUtils.isDebugMode())
				text = "NEW: " + text;
			toast = Toast.makeText(context, text, Toast.LENGTH_SHORT);
			lastToastRef = new WeakReference<Toast>(toast);
			lastContextRef = new WeakReference<Context>(context);
		} else {
			if (AppUtils.isDebugMode())
				text = "OLD: " + text;
			toast.setText(text);
		}
		toast.show();
	}

}
