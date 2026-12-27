package com.gmail.sikambr.alarmius;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;


abstract public class CustomReceiver extends BroadcastReceiver {
	@Override
	public void onReceive(Context context, Intent intent) {

		String action = intent.getAction();
		UserLog.init(context);
		if (UserLog.isEnabled())
			UserLog.log(getClass(), "onReceive", "[1] " + Misc.getActionLastSegment(action));

		receive(context, intent);

		if (UserLog.isEnabled())
			UserLog.log(getClass(), "onReceive", "[2] " + Misc.getActionLastSegment(action));

	}
	abstract public void receive(Context context, Intent intent);
}
