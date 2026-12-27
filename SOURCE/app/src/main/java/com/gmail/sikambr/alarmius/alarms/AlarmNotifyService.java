package com.gmail.sikambr.alarmius.alarms;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Message;
import android.text.format.DateUtils;

import com.gmail.sikambr.alarmius.Log;
import com.gmail.sikambr.alarmius.MainActivity;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alarmius.tables.Tables;

public class AlarmNotifyService extends Service {

    private Handler notifyHandler = new LocalHandler();

    private NotificationManager mNM;
    private long alertMillis;

    @Override
    public void onCreate() {
        super.onCreate();
        if (Log.LOGD)
            Log.d(getClass(), "onCreate");
        mNM = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (Log.LOGD)
            Log.d(getClass(), "onDestroy");
        if (mNM != null)
            mNM.cancel(Setup.NOTIFY_ALARM_ACTIVE);
        if (notifyHandler != null)
            notifyHandler.removeCallbacksAndMessages(null);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (Log.LOGD)
            Log.d(getClass(), "onStartCommand()", "flags=" + flags + " startId="
                    + startId);
        // Process.killProcess(Process.myPid());
        alertMillis = intent.getLongExtra(Tables.Alarms.Columns.NEXT_MILLIS, 0);
        notifyHandler.sendEmptyMessage(0);
        return super.onStartCommand(intent, flags, startId);
    }

    class LocalHandler extends Handler {

        Notification.Builder builder;

        @Override
        public void handleMessage(Message msg) {

            Context context = AlarmNotifyService.this;

            String contentText;
            long distanceMillis = alertMillis - System.currentTimeMillis();
            long delayMillis;
            if (distanceMillis <= DateUtils.SECOND_IN_MILLIS) {
                contentText = "";// context.getString(R.string.alarm_alert_statusbar);
                delayMillis = 0;
                if (Log.LOGD)
                    Log.d(getClass(), "Handler.handleMessage");
            } else {
                Misc.Period period;
                if (distanceMillis <= DateUtils.MINUTE_IN_MILLIS + DateUtils.SECOND_IN_MILLIS * 5) {
                    period = Misc.Period.SECOND;
                    if (distanceMillis > DateUtils.SECOND_IN_MILLIS * 20)
                        delayMillis = DateUtils.SECOND_IN_MILLIS * 10;
                    else if (distanceMillis > DateUtils.SECOND_IN_MILLIS * 10)
                        delayMillis = DateUtils.SECOND_IN_MILLIS * 5;
                    else
                        delayMillis = DateUtils.SECOND_IN_MILLIS;
                } else if (distanceMillis <= DateUtils.HOUR_IN_MILLIS + DateUtils.MINUTE_IN_MILLIS
                        * 2) {
                    period = Misc.Period.MINUTE;
                    delayMillis = DateUtils.MINUTE_IN_MILLIS;
                } else {
                    period = Misc.Period.HOUR;
                    delayMillis = DateUtils.HOUR_IN_MILLIS;
                }
                contentText = Misc.distanceMillisToText(context, distanceMillis, period);
                if (Log.LOGD)
                    Log.d(getClass(),
                            "Handler.handleMessage",
                            Misc.distanceMillisToText(context, distanceMillis) + " delay="
                                    + Misc.distanceMillisToText(context, delayMillis));

            }

            if (builder == null) {
                // @formatter:off
				builder = new Notification.Builder(context)
					.setWhen(alertMillis)
					.setSmallIcon(R.drawable.notify_alarm)
					.setContentTitle(context.getText(R.string.app_name))
					.setOngoing(true)
					.setOnlyAlertOnce(true)
					.setContentIntent(MainActivity.PageParam.ALARMS.createStartActivityPendingIntent(context));
				// @formatter:on
            }

            builder.setContentText(contentText);

            mNM.notify(Setup.NOTIFY_ALARM_ACTIVE, builder.getNotification());

            if (delayMillis <= 0)
                stopSelf();
            else
                sendEmptyMessageDelayed(0, delayMillis);

        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

}
