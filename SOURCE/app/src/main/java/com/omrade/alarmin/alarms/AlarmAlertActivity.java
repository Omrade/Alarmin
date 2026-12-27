package com.omrade.alarmin.alarms;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.text.format.DateUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnTouchListener;
import android.view.WindowManager;
import android.view.animation.*;
import android.widget.ImageButton;
import android.widget.TextView;
import com.omrade.alarmin.*;
import com.omrade.alarmin.alarms.AlarmAlertService.StopEvent;
import com.omrade.alarmin.tables.Tables;
import androidx.core.content.ContextCompat;

public class AlarmAlertActivity extends Activity {

    private TextView alertNameTextView;

    private final LocalHandler localHandler = new LocalHandler();

    private boolean snoozeExists = false;
    private int snoozeMinutes = 0;
    private boolean modern;
    private TextView snoozeTextView;



    private final BroadcastReceiver finishReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (PlatformAlarm.belongsToScreen(AlarmAlertActivity.this, intent)) finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);

        if (Log.LOGD)
            Log.d(getClass(), "onCreate");

        PlatformAlarm.configureAlarmWindow(this);
        ContextCompat.registerReceiver(this, finishReceiver,
            new IntentFilter(Setup.INTENT_ACTION_ALARM_ALERT_ACTIVITY_FINISH), ContextCompat.RECEIVER_NOT_EXPORTED);
        bindControls();
        newAlert();
    }

    private void bindControls() {
        modern = UiSettings.expressive(this);
        setContentView(modern ? R.layout.expressive_alarm_alert : R.layout.alarm_alert);
        alertNameTextView = findViewById(R.id.alarm_alert_name);
        int icon = UiSettings.launcherIcon(this);
        int size = UiSettings.dp(this, 28);
        var badge = getDrawable(icon);
        if (badge != null) {
            badge.setBounds(0, 0, size, size);
            alertNameTextView.setCompoundDrawablesRelative(badge, null, null, null);
            alertNameTextView.setCompoundDrawablePadding(UiSettings.dp(this, 8));
        }
        snoozeTextView = findViewById(R.id.alarm_alert_snooze_textview);
        bind(findViewById(R.id.alarm_alert_stop_imagebutton), StopEvent.STOP_BUTTON);
        bind(snoozeTextView, StopEvent.SNOOZE_BUTTON);
        if (!modern && DirectBoot.longPressFor(this)) {
            View background = findViewById(R.id.main_layout);
            background.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x66ff5555), null, null));
            background.setOnLongClickListener(v -> { stopAlert(StopEvent.SCREEN_CLICK); return true; });
        }
    }

    private void bind(View v, StopEvent event) {
        if (!modern && DirectBoot.longPressFor(this)) {
            v.setOnLongClickListener(button -> { stopAlert(event); return true; });
        } else {
            v.setOnClickListener(button -> stopAlert(event));
        }
    }

    @Override public void onDestroy() {
        localHandler.removeCallbacksAndMessages(null);
        unregisterReceiver(finishReceiver);
        super.onDestroy();
    }

    public static void finishActivity(Context context) {
        PlatformAlarm.finishAlertActivity(context);
    }

    private void updateTimeText() {
        long currentMillis = System.currentTimeMillis();

        long nextMillis =
                Misc.startMinuteMillis(currentMillis) + DateUtils.MINUTE_IN_MILLIS + 2
                        * DateUtils.SECOND_IN_MILLIS;
        localHandler.sendEmptyMessageDelayed(LocalHandler.UPDATE_TIME_TEXT, nextMillis
                - currentMillis);
        if (Log.LOGD)
            Log.d(getClass(), "updateTimeText", "nextMillis = " + UserLog.getMillisText(nextMillis));

        int currentMinutes = Misc.convertMillisToMinutes(currentMillis);
        ((TextView) findViewById(R.id.alarm_alert_time_text)).setText(Misc.getMinutesText(this,
                currentMinutes, Misc.MINUTES_TEXT_MASK_TIME));
        ((TextView) findViewById(R.id.alarm_alert_time_ampm)).setText(Misc.getMinutesText(this,
                currentMinutes, Misc.MINUTES_TEXT_MASK_AMPM));
    }

    private void newAlert() {
        localHandler.removeCallbacksAndMessages(null);
        AlarmInfo alarmInfo = (AlarmInfo) getIntent().getParcelableExtra(AlarmInfo.INFO_KEY);
        if (alarmInfo == null) { finish(); return; }

        if (UserLog.isEnabled()) {
            UserLog.log(getClass(), "newAlert", "[1] alarm=#%d, time=%s", alarmInfo.getId(),
                    UserLog.getMillisText(alarmInfo.getNextMillis()));
        }

        updateTimeText();

        // alart_name
        alertNameTextView.setText(alarmInfo.getDisplayName(this));

        // Snooze
        if (alarmInfo.getSnoozeMinutes() != Tables.Alarms.Constraints.SNOOZE_OFF) {
            if (!snoozeExists) {
                snoozeExists = true;
                snoozeMinutes = alarmInfo.getSnoozeMinutes();
            } else if (snoozeMinutes > 0 && snoozeMinutes != alarmInfo.getSnoozeMinutes()) {
                snoozeMinutes = 0;
            }
            snoozeTextView.setText(snoozeMinutes <= 0 ? "zZ" : "" + snoozeMinutes);
        }
        snoozeTextView.setVisibility(snoozeExists ? View.VISIBLE : View.GONE);

        if (UserLog.isEnabled()) {
            UserLog.log(getClass(), "newAlert", "[2] alarm=#%d, time=%s", alarmInfo.getId(),
                    UserLog.getMillisText(alarmInfo.getNextMillis()));
        }

    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (Log.LOGD)
            Log.d(getClass(), "onNewIntent");
        if (!PlatformAlarm.belongsToScreen(this, intent)) {
            snoozeExists = false;
            snoozeMinutes = 0;
        }
        setIntent(intent);
        PlatformAlarm.configureAlarmWindow(this);
        bindControls();
        newAlert();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (UserLog.isEnabled())
            UserLog.log(getClass(), "onStart");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (modern != UiSettings.expressive(this)) {
            bindControls();
            newAlert();
        }
        DirectBoot.screenResumed(this);
        if (UserLog.isEnabled())
            UserLog.log(getClass(), "onResume");
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (UserLog.isEnabled())
            UserLog.log(getClass(), "onPause", "hasWindowFocus()=" + hasWindowFocus());
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (UserLog.isEnabled())
            UserLog.log(getClass(), "onStop");

    }

    @Override
    public void onBackPressed() {
        stopAlert(StopEvent.BACK_BUTTON);
    }

    public void stopAlert(StopEvent event) {

        localHandler.removeCallbacksAndMessages(null);

        if (UserLog.isEnabled())
            UserLog.log(getClass(), "stopAlert", event.name());

        AlarmAlertService.stopAlertExternal(this, event);
        finish();

    }

    class LocalHandler extends Handler {

        public static final int UPDATE_TIME_TEXT = 10;

        @Override
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case UPDATE_TIME_TEXT: {
                    updateTimeText();
                    break;
                }
            }
        }
    }

    ;

}
