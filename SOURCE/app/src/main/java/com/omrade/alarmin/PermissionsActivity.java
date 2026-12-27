package com.omrade.alarmin;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

public class PermissionsActivity extends CustomActivity {
    @Override protected void onResume() {
        super.onResume();
        displayHomeAsUp(0);
        boolean ru = "ru".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
        ScrollView scroll = new ScrollView(this);
        LinearLayout items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(items);
        Uri app = Uri.fromParts("package", getPackageName(), null);
        NotificationManager nm = getSystemService(NotificationManager.class);
        entry(items, ru ? "Уведомления" : "Notifications", nm.areNotificationsEnabled(),
                new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        if (Build.VERSION.SDK_INT >= 31) entry(items, ru ? "Точные будильники" : "Exact alarms",
                getSystemService(AlarmManager.class).canScheduleExactAlarms(), new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app));
        if (Build.VERSION.SDK_INT >= 34) entry(items, ru ? "Полноэкранный сигнал" : "Full-screen alarm",
                nm.canUseFullScreenIntent(), new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app));
        entry(items, ru ? "Настройки приложения" : "App settings", null,
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app));
        setContentView(scroll);
    }
    private void entry(LinearLayout layout, String label, Boolean allowed, Intent intent) {
        Button action = new Button(this);
        action.setText((allowed == null ? "" : allowed ? "✓  " : "○  ") + label);
        action.setAllCaps(false);
        action.setOnClickListener(v -> {
            try { startActivity(intent); }
            catch (RuntimeException unavailable) {
                android.widget.Toast.makeText(this, R.string.error, android.widget.Toast.LENGTH_LONG).show();
            }
        });
        layout.addView(action, -1, -2);
    }
}
