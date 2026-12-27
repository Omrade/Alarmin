package com.gmail.sikambr.alarmius;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import com.gmail.sikambr.alib.QuickToast;

import java.util.Map;
import java.util.TreeMap;

public class PermissionsActivity extends CustomActivity implements View.OnClickListener {

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);
        setContentView(R.layout.permissions);

        displayHomeAsUp(R.drawable.action_permissions);

        ((TextView) findViewById(R.id.manufactorer_name)).setText(MANUFACTURER_CODE + " " + MANUFACTURER_NAME);

        // Autostart
        Button autostartApplyButton = findViewById(R.id.permissions_autostart_set);
        autostartApplyButton.setEnabled(MANUFACTURER_NAME != null);
        autostartApplyButton.setOnClickListener(this);

        findViewById(R.id.permissions_show_on_lock_screen).setOnClickListener(this);
        findViewById(R.id.permissions_display_popup_windows).setOnClickListener(this);
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.permissions_autostart_set:
                addAutoStartup();
                break;
            case R.id.permissions_show_on_lock_screen: {
                /*
                https://stackoverflow.com/a/69172170/3766526
                 */
                Context context = this;
                Intent intent = new Intent();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    intent.setAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    intent.setData(Uri.fromParts("package", context.getPackageName(), null));
                } else if (Build.VERSION.SDK_INT > Build.VERSION_CODES.N_MR1) {
                    intent.setAction("android.settings.APP_NOTIFICATION_SETTINGS");
                    intent.putExtra("app_package", context.getPackageName());
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    intent.setAction("android.settings.APP_NOTIFICATION_SETTINGS");
                    intent.putExtra("app_package", context.getPackageName());
                    intent.putExtra("app_uid", context.getApplicationInfo().uid);
                } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.KITKAT) {
                    intent.setAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    intent.addCategory(Intent.CATEGORY_DEFAULT);
                    intent.setData(Uri.parse("package:" + context.getPackageName()));
                } else {
                    return;
                }
                context.startActivity(intent);
                break;
            }
            case R.id.permissions_display_popup_windows: {
                /*
                https://stackoverflow.com/a/59223123/3766526
                https://stackoverflow.com/questions/46173460/why-in-android-8-method-settings-candrawoverlays-returns-false-when-user-has
                https://stackoverflow.com/questions/59645936/displaying-popup-windows-while-running-in-the-background
                 */
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                break;
            }
        }
    }

    private final String MANUFACTURER_CODE = android.os.Build.MANUFACTURER != null ? android.os.Build.MANUFACTURER : "unknown";
    private final Map<String, ComponentName> MANUFACTURER_MAP = new TreeMap<String, ComponentName>(String.CASE_INSENSITIVE_ORDER) {{
        put("xiaomi", new ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"));
        put("oppo", new ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"));
        put("vivo", new ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"));
        put("Letv", new ComponentName("com.letv.android.letvsafe", "com.letv.android.letvsafe.AutobootManageActivity"));
        put("Honor", new ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"));
    }};
    private final ComponentName MANUFACTURER_NAME = MANUFACTURER_MAP.get(MANUFACTURER_CODE);

    private void addAutoStartup() {
        try {
            Intent intent = new Intent();
            intent.setComponent(MANUFACTURER_NAME);
            startActivity(intent);
        } catch (Exception e) {
            UserLog.log(e);
            QuickToast.show(this, String.valueOf(e));
        }
    }

}
