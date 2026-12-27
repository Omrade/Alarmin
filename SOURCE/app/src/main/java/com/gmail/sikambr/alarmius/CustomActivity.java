package com.gmail.sikambr.alarmius;

import android.Manifest;
import android.app.ActionBar;
import android.app.Activity;
import android.app.Fragment;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.res.Configuration;
import android.os.Bundle;
import android.support.v4.app.ActivityCompat;
import android.support.v4.content.ContextCompat;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;

import com.gmail.sikambr.alarmius.alarms.AlarmAlertService;
import com.gmail.sikambr.alarmius.settings.SettingsValues;
import com.gmail.sikambr.alib.AppUtils;
import com.gmail.sikambr.alib.CustomDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment;

public abstract class CustomActivity extends Activity implements
		CustomDialogFragment.OnDialogClickListener {

	protected final static int ACTION_PREVIEW = R.id.action_preview;
	protected final static int ACTION_SAVE_AS_TEMPLATE = R.id.action_save_as_template;
	protected final static int ACTION_NEGATIVE = R.id.action_negative;
	protected final static int ACTION_POSITIVE = R.id.action_positive;
	protected final static int ACTION_CLOSE = R.id.action_close;

    protected final static int PERMISSIONS_REQUEST_CODE = 128;
    public static String LAST_REQUEST_PERMISSION;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		SettingsValues.updateTheme(this);
		// MyApplication.updateLocale(this);
	}

	protected void displayHomeAsUp(int iconId) {
		// Show android.R.id.home
		ActionBar actionBar = getActionBar();
		if (actionBar != null) {
			// actionBar.setDisplayShowHomeEnabled(false); // hides logo
			// actionBar.setHomeButtonEnabled(true);
			/* не очень красиво!!! Иконка как будто маленькая */
			if (iconId == 0) {
				actionBar.setDisplayShowHomeEnabled(false); // hides logo
				actionBar.setDisplayHomeAsUpEnabled(true); // shows "up"
			} else {
				actionBar.setIcon(iconId);
				actionBar.setHomeButtonEnabled(true);
			}/**/
		}
	}

	/*
	 * setAutoHideKeyboard()
	 */
	public void setAutoHideKeyboard() {
		getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
	}

	@Override
	public void onConfigurationChanged(Configuration newConfig) {
		// TODO Auto-generated method stub
		super.onConfigurationChanged(newConfig);
	}

	@Override
	protected void onResume() {
		
		super.onResume();
		
		if (Log.LOGD)
			Log.d(getClass(), "onResume", "getChangingConfigurations()="
					+ getChangingConfigurations() + ", getRequestedOrientation()="
					+ getRequestedOrientation());
		PackageManager pm = getPackageManager();
		try {
			ActivityInfo info =
					pm.getActivityInfo(this.getComponentName(), PackageManager.GET_META_DATA);
			if ((info.configChanges & ActivityInfo.CONFIG_ORIENTATION) != 0) {
				if (SettingsValues.getDirtyValues().ignoreScreenRotation)
					setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_NOSENSOR);
				else
					setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
			}
		} catch (NameNotFoundException e) {
			e.printStackTrace();
		}
		
		AlarmAlertService.showAlertExternal(this);

        if (LAST_REQUEST_PERMISSION != null) {
            requestPermission(LAST_REQUEST_PERMISSION);
            LAST_REQUEST_PERMISSION = null;
        }
		
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item) {
		switch (item.getItemId()) {
		case android.R.id.home:
		case ACTION_CLOSE:
		case ACTION_NEGATIVE:
			finish();
			return true;
		case ACTION_POSITIVE:
			View view = getCurrentFocus();
			if (view != null)
				view.clearFocus();
			if (save())
				finish();
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	@Override
	protected void onRestoreInstanceState(Bundle state) {
		super.onRestoreInstanceState(state);
		// Fragment
		Fragment fragment =
				getFragmentManager().findFragmentByTag(CustomDialogFragment.DIALOG_FRAGMENT_TAG);
		if (fragment instanceof CustomDialogFragment) {
			((CustomDialogFragment) fragment).setListener(this);
		}
	}

	@Override
	public boolean onDialogClick(CustomDialogFragment fragment, int which) {
		return false;
	}

	protected boolean save() {
		return false;
	}

	public void requestPermission(String permission) {
        // https://developer.android.com/training/permissions/requesting.html#java

        // Here, thisActivity is the current activity
		if (ContextCompat.checkSelfPermission(this,	permission) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{permission}, PERMISSIONS_REQUEST_CODE);
		} else {
			// Permission has already been granted
		}
	}

    static {
        AppUtils.setDebugMode(Setup.isDebug());
        // MessageDialogFragment TITLE_ID
        MessageDialogFragment.ATTENTION_TITLE_ID = android.R.string.dialog_alert_title; // Attention
        MessageDialogFragment.ERROR_TITLE_ID = R.string.error;
        MessageDialogFragment.INFORMATION_TITLE_ID = R.string.information;
        MessageDialogFragment.CONFIRMATION_TITLE_ID = R.string.confirm;
    }
}
