package com.omrade.alarmin;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.provider.AlarmClock;
import com.omrade.alarmin.alarms.DirectBoot;

/** Unprivileged navigation only. Never forward a caller's component, extras, grants or flags. */
public final class ShowAlarms extends Activity {
    private static Intent list(Context context) {
        return RouterActivity.intent(context, 0).setAction(AlarmClock.ACTION_SHOW_ALARMS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    public static PendingIntent pending(Context context) {
        return PendingIntent.getActivity(context, 4184, list(context), PendingIntent.FLAG_IMMUTABLE);
    }

    public static boolean consume(Activity activity) {
        Intent request = activity.getIntent();
        if (request == null || !AlarmClock.ACTION_SHOW_ALARMS.equals(request.getAction())) return false;
        activity.setIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClass(activity, activity.getClass()));
        return true;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            Intent request = getIntent();
            if (request != null && AlarmClock.ACTION_SHOW_ALARMS.equals(request.getAction())
                    && DirectBoot.unlocked(this)) startActivity(list(this));
        } finally {
            finish();
        }
    }
}
