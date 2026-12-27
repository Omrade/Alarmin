package com.gmail.sikambr.alarmius.alarms;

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
import com.gmail.sikambr.alarmius.*;
import com.gmail.sikambr.alarmius.alarms.AlarmAlertService.StopEvent;
import com.gmail.sikambr.alarmius.tables.Tables;
import com.gmail.sikambr.alib.strange.RippleDrawable;

public class AlarmAlertActivity extends Activity {

    private TextView alertNameTextView;

    private final LocalHandler localHandler = new LocalHandler();

    private boolean snoozeExists = false;
    private int snoozeMinutes = 0;
    private int clickedButton = 0;
    private TextView snoozeTextView;

    private boolean longClickToStopFlag;
    private RippleDrawable rippleDrawable;

    private final BroadcastReceiver finishReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);

        if (Log.LOGD)
            Log.d(getClass(), "onCreate");

        // setContentView
        setContentView(R.layout.alarm_alert);

        // При глубоком сне до сюда не доходит!!!
        // Предположение: пока аккум не заряжен - работает, когда 100% - нет.
        // Эти флаги должны работать без WakeLock.acquire()
        getWindow().addFlags(
                // WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON |
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // так и не понял, нафига флаг FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
        // http://4pda.ru/forum/index.php?showtopic=642273&view=findpost&p=37922590
        // А что бы тот же датчик приближения мог экран заблокировать.

        // alertNameTextView
        alertNameTextView = ((TextView) findViewById(R.id.alarm_alert_name));

        // Buttons
        {
            ImageButton button = (ImageButton) findViewById(R.id.alarm_alert_stop_imagebutton);
            button.setOnTouchListener(new ButtonListener());
        }
        {
            snoozeTextView = (TextView) findViewById(R.id.alarm_alert_snooze_textview);
            snoozeTextView.setOnTouchListener(new ButtonListener());
        }

        // Settings Flag
        {
            String[] columns =
                    new String[]{Tables.Settings.Columns.ALARM_LONG_CLICK_TO_STOP};
            int[] values =
                    new int[]{Tables.Settings.Constraints.ALARM_LONG_CLICK_TO_STOP_DEFAULT};
            Tables.getTableIntValues(this, Tables.Settings.TABLE_NAME,
                    Tables.Settings.Constraints.VALID_WHERE, columns, values);
            longClickToStopFlag = Misc.intToBool(values[0]);
        }

        if (longClickToStopFlag) {
            View view = findViewById(R.id.main_layout);
            rippleDrawable = RippleDrawable.createRipple(view, Color.RED);
            rippleDrawable.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    stopAlert(StopEvent.SCREEN_CLICK);
                }
            });
        }

        registerReceiver(finishReceiver, new IntentFilter(Setup.INTENT_ACTION_ALARM_ALERT_ACTIVITY_FINISH));

        newAlert();

    }

    @Override
    public void onDestroy() {
        unregisterReceiver(finishReceiver);
        super.onDestroy();
    }

    public static void finishActivity(Context context) {
        context.sendBroadcast(new Intent(Setup.INTENT_ACTION_ALARM_ALERT_ACTIVITY_FINISH));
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

		/* Close dialogs and window shade */
        sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));

        AlarmInfo alarmInfo = (AlarmInfo) getIntent().getParcelableExtra(AlarmInfo.INFO_KEY);
        assert alarmInfo != null;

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

        if (rippleDrawable != null)
            rippleDrawable
                    .setColor(snoozeExists ? getResources().getColor(R.color.alarm_alert_snooze)
                            : getResources().getColor(R.color.alarm_alert_stop));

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
        setIntent(intent);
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

    private boolean isSnoozeClicked() {
        return (clickedButton != R.id.alarm_alert_stop_imagebutton);
    }

    public void stopAlert(StopEvent event) {

        localHandler.removeCallbacksAndMessages(null);

        if (UserLog.isEnabled())
            UserLog.log(getClass(), "stopAlert", event.name());

        AlarmAlertService.stopAlertExternal(this, event);
        finish();

    }

    class ButtonListener implements OnTouchListener {
        @Override
        public boolean onTouch(View v, MotionEvent event) {
            if (Log.LOGD)
                Log.d(AlarmAlertActivity.class, "onTouch", "getAction()=" + event.getAction());
            int id = v.getId();
            switch (id) {
                case R.id.main_layout:
                case R.id.alarm_alert_stop_imagebutton:
                case R.id.alarm_alert_snooze_textview:
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN: // нажатие
                            if (id == R.id.main_layout) {
                                float x = event.getX();
                                float y = event.getY();
                                int duration = 350 * 2;
                                // set
                                AnimationSet set = new AnimationSet(false);
                                set.setRepeatCount(Animation.INFINITE);
                                set.setRepeatMode(Animation.REVERSE);
                                // anims
                                set.addAnimation(new ScaleAnimation(1.0f, 1.5f, 1.0f, 1.5f, x, y));
                                set.addAnimation(new RotateAnimation(0, 360, x, y));
                                for (Animation anim : set.getAnimations()) {
                                    anim.setDuration(duration);
                                    anim.setRepeatCount(Animation.INFINITE);
                                    anim.setRepeatMode(Animation.REVERSE);
                                }
                                ;
                                v.startAnimation(set);
                            } else {
                                Animation animation =
                                        AnimationUtils.loadAnimation(AlarmAlertActivity.this,
                                                R.anim.alarm_alert_button);
                                v.startAnimation(animation);
                            }
                            return true;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            if (clickedButton == 0)
                                clickedButton = v.getId();
                            // v.clearAnimation();
                            // иначе, если событие происходит за кнопкой, то анимация продолжается и ничего
                            // не происходит
                            stopAlert(isSnoozeClicked() ? StopEvent.SNOOZE_BUTTON : StopEvent.STOP_BUTTON);
                            return true;
                    }
                    break;
            }
            return false;
        }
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
