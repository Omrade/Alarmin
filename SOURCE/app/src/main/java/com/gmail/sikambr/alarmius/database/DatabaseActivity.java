package com.gmail.sikambr.alarmius.database;

import java.io.File;

import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.SharedPreferences.Editor;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Menu;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import com.gmail.sikambr.alarmius.CustomActivity;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alib.AppUtils;
import com.gmail.sikambr.alib.CustomDialogFragment;
import com.gmail.sikambr.alib.FolderDialogFragment;
import com.gmail.sikambr.alib.QuickToast;

public class DatabaseActivity extends CustomActivity {

	private TextView currentFolderTextView;
	private Switch customEnabledSwitch;
	private LinearLayout customFolderLayout;
	private TextView customFolderTextView;
	private String customFolderString;

	@Override
	protected void onCreate(Bundle savedInstanceState) {

		super.onCreate(savedInstanceState);
		setContentView(R.layout.database);

		displayHomeAsUp(R.drawable.action_database);

		customEnabledSwitch = (Switch) findViewById(R.id.database_custom_enabled_switch);
		customFolderLayout = (LinearLayout) findViewById(R.id.database_custom_folder_layout);
		customFolderTextView = (TextView) findViewById(R.id.database_custom_folder_summary);
		currentFolderTextView = (TextView) findViewById(R.id.database_current_folder_summary);

		if (savedInstanceState == null) {

			// Current: Folder
			String currentDatabaseName = DatabaseProvider.getCurrentDatabaseName(this);
			currentDatabaseName = new File(currentDatabaseName).getParent();
			if (currentDatabaseName == null) {
				currentDatabaseName = getString(R.string.by_default);
			}
			currentFolderTextView.setText(currentDatabaseName);
			// Current: Version
			((TextView) findViewById(R.id.database_current_version_summary)).setText(String
					.valueOf(DatabaseManager.DATABASE_VERSION));

			SharedPreferences prefs = DatabaseManager.getConfig(this);
			// Custom: Enabled
			customEnabledSwitch.setChecked(prefs.getBoolean(
					DatabaseManager.CONFIG_KEY_CUSTOM_ENABLED, false));
			// Custom: Folder
			customFolderString = prefs.getString(DatabaseManager.CONFIG_KEY_CUSTOM_FOLDER, null);
			if (Setup.isDebug() && TextUtils.isEmpty(customFolderString))
				customFolderString = DatabaseManager.DEFAULT_DEBUG_FOLDER;
			if (!TextUtils.isEmpty(customFolderString))
				customFolderTextView.setText(customFolderString);
			else
				customFolderTextView.setText(getText(R.string.select_folder));

		}

		// setOnClickListener
		customFolderLayout.setOnClickListener(new ClickListener());
		customEnabledSwitch.setOnCheckedChangeListener(new CheckedChangeListener());

	}

	@Override
	protected void onResume() {
		super.onResume();
		customEnabledChanged();
	}

	@Override
	public boolean onCreateOptionsMenu(Menu menu) {
		getMenuInflater().inflate(R.menu.modal_action_bar, menu);
		return true;
	}

	private void customEnabledChanged() {
		AppUtils.setEnabledView(customFolderLayout, customEnabledSwitch.isChecked());
	}

	class ClickListener implements View.OnClickListener {
		@Override
		public void onClick(View v) {
			switch (v.getId()) {
			case R.id.database_custom_folder_layout:
				FolderDialogFragment fragment = new FolderDialogFragment();
				fragment.setListener(DatabaseActivity.this);
				fragment.setActiveFolder(customFolderString);
				fragment.action = R.id.database_custom_folder_layout;
				fragment.show(getFragmentManager());
				break;
			}
		}
	}

	class CheckedChangeListener implements CompoundButton.OnCheckedChangeListener {
		@Override
		public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
			switch (buttonView.getId()) {
			case R.id.database_custom_enabled_switch:
				// customEnabledSwitch.toggle();
				customEnabledChanged();
				break;
			}
		}
	}

	// @see CustomDialogFragment.OnClickListener#onDialogClick
	@Override
	public boolean onDialogClick(CustomDialogFragment fragment, int which) {

		if (which == DialogInterface.BUTTON_POSITIVE) {
			switch (fragment.action) {
			case R.id.database_custom_folder_layout:
				if (!(fragment instanceof FolderDialogFragment))
					break;
				customFolderString = ((FolderDialogFragment) fragment).getActiveFolder();
				customFolderTextView.setText(customFolderString);
				return true;
			}
		}
		return super.onDialogClick(fragment, which);

	}

	@Override
	protected boolean save() {

		SharedPreferences config = DatabaseManager.getConfig(this);
		boolean newCustomEnabled = customEnabledSwitch.isChecked();
		String newCustomFolder = customFolderString == null ? "" : customFolderString;

		if (config.getBoolean(DatabaseManager.CONFIG_KEY_CUSTOM_ENABLED, false) != newCustomEnabled
				|| !newCustomFolder.equals(config.getString(
						DatabaseManager.CONFIG_KEY_CUSTOM_FOLDER, null))) {
			if (newCustomEnabled) {
				if (newCustomFolder.isEmpty()) {
					Misc.shakeView(customFolderTextView);
					QuickToast.show(this, getText(R.string.select_folder));
					return false;
				}
				if (!DatabaseManager.checkDatabase(this, newCustomEnabled, newCustomFolder)) {
					return false;
				}
			}
			Editor editor = config.edit();
			editor.putBoolean(DatabaseManager.CONFIG_KEY_CUSTOM_ENABLED, newCustomEnabled);
			editor.putString(DatabaseManager.CONFIG_KEY_CUSTOM_FOLDER, newCustomFolder);
			editor.commit();
			DatabaseProvider.reopenDatabase(this);
		}
		return true;
	}

}
