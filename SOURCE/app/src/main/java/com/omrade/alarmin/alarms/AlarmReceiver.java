package com.omrade.alarmin.alarms;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.util.Log;

import com.omrade.alarmin.CustomReceiver;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.Setup;
import com.omrade.alarmin.ShowAlarms;
import com.omrade.alarmin.database.DatabaseProvider;
import com.omrade.alarmin.tables.Tables;

/** The single live registration for the earliest pending occurrence in the selected database. */
public class AlarmReceiver extends CustomReceiver implements Tables.Alarms {
    private static final String LOG = "AlarminReceiver";
    static final String GENERATION = "alarm_generation";

    @Override public void receive(Context context, Intent intent) {
        if (!DirectBoot.unlocked(context)) return;
        String action = intent.getAction();
        if (Setup.INTENT_ACTION_ALARM_ALERT_ON_TIMER.equals(action)) {
            synchronized (AlarmReceiver.class) {
                try {
                    if (!PlatformAlarm.generation(context).equals(intent.getStringExtra(GENERATION))) return;
                    PlatformAlarm.consumeTimer(intent);
                    long primary = intent.getLongExtra(Columns.ID, Constraints.VALUE_INVALID_ID);
                    dispatch(context, intent, primary);
                    // Collect equal deadlines now. Re-arming a past timestamp for each one would
                    // let Android delay them and could leave the following alarm unscheduled.
                    for (long id : PlatformAlarm.coincidentAlarmIds(context, TABLE_CONTENT_URI, intent, primary)) {
                        dispatch(context, intent, id);
                    }
                    // Delivery claims change the nearest card before the service writes the row.
                    context.getContentResolver().notifyChange(TABLE_CONTENT_URI, null, false);
                } finally {
                    updateAll(context, action);
                }
            }
        } else if (Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            DirectBoot.timezoneChanged(context);
            context.getContentResolver().notifyChange(DatabaseProvider.CONTENT_URI_ALARMS, null, false);
            updateAll(context, action);
        } else if (Setup.INTENT_ACTION_ALARM_UPDATE_STATUSBAR_AND_WIDGETS.equals(action)) {
            refreshPresentation(context);
        }
    }

    private static void dispatch(Context context, Intent intent, long id) {
        if (id <= 0) return;
        try (Cursor row = context.getContentResolver().query(TABLE_CONTENT_URI, null,
                "_id=?", new String[]{Long.toString(id)}, null)) {
            if (row == null || !row.moveToFirst()) return;
            AlarmInfo info = new AlarmInfo(row);
            long time = info.getNextMillis();
            if (!PlatformAlarm.claimDelivery(intent, id, time, info.getStateId())) return;
            PlatformAlarm.holdForService(context);
            if (!AlarmAlertService.tryStartAlertExternal(context, info)) {
                PlatformAlarm.rejectDelivery(context, id, time);
            }
        }
    }

    public static synchronized void updateAll(Context context, String sender) {
        if (!DirectBoot.unlocked(context)) return;
        DirectBoot.prepareUnlocked(context);
        long id = -1, time = 0;
        try (Cursor rows = context.getContentResolver().query(TABLE_CONTENT_URI,
                new String[]{Columns.ID, Columns.NEXT_MILLIS},
                "_id>0 AND state_id IN (1,2) AND next_millis>0", null, "next_millis,_id")) {
            if (rows == null) {
                Log.w(LOG, "Pending alarm query unavailable. Existing registration retained.");
                return;
            }
            if (PlatformAlarm.findNext(rows)) {
                id = rows.getLong(0);
                time = rows.getLong(1);
            }
        }
        Intent alarm = new Intent(context, AlarmReceiver.class)
                .setAction(Setup.INTENT_ACTION_ALARM_ALERT_ON_TIMER)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra(Columns.ID, id)
                .putExtra(GENERATION, PlatformAlarm.generation(context));
        PlatformAlarm.setDeliveryTime(alarm, time);
        // Keep the operation itself intact. Only its extras may have changed for the same deadline.
        PendingIntent operation = PendingIntent.getBroadcast(context, 0, alarm,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (time > 0) PlatformAlarm.schedule(context, time, ShowAlarms.pending(context), operation);
        else PlatformAlarm.cancelTimer(context, operation);
        refreshPresentation(context);
    }

    public static synchronized void refreshPresentation(Context context) {
        if (!DirectBoot.unlocked(context)) return;
        PlatformAlarm.refreshUpcoming(context);
        try {
            AlarmWidgetProvider.updateAllWidgets(context);
        } catch (RuntimeException unavailable) {
            Log.w(LOG, "Widget refresh unavailable", unavailable);
        }
    }
}
