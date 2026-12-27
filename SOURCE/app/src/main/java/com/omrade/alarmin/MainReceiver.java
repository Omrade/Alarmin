package com.omrade.alarmin;

import android.content.Context;
import android.content.Intent;

import com.omrade.alarmin.alarms.AlarmReceiver;
import com.omrade.alarmin.birthdays.BirthdayReceiver;
import com.omrade.alarmin.tasks.TaskReceiver;

public class MainReceiver extends CustomReceiver {
	@Override
	public void receive(Context context, Intent intent) {
		AlarmReceiver.updateAll(context, "MainReceiver.receive()");
		TaskReceiver.updateAll(context);
		BirthdayReceiver.updateAll(context);
	}
}
