package com.omrade.alarmin.clock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/** Non-exported. Alarm and notification commands are immutable and scoped to one run. */
public final class TimerReceiver extends BroadcastReceiver {
    static final String EXPIRE = "com.omrade.alarmin.TIMER_EXPIRE";
    static final String STOP = "com.omrade.alarmin.TIMER_STOP";

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (EXPIRE.equals(action) || STOP.equals(action)) {
            Uri data = intent.getData();
            if (data == null) return;
            String token = data.getLastPathSegment();
            if (EXPIRE.equals(action)) TimerEngine.expire(context, token);
            else if (TimerEngine.read(context).phase == TimerEngine.FINISHED) TimerEngine.reset(context, token);
        } else {
            TimerEngine.restore(context, action);
        }
    }
}
