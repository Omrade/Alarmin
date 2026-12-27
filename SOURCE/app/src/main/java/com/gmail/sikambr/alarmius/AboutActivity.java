package com.gmail.sikambr.alarmius;

import java.util.Locale;

import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import com.gmail.sikambr.alib.AppUtils;
import com.gmail.sikambr.alib.MessageDialogFragment;

public class AboutActivity extends CustomActivity implements View.OnClickListener {

	@Override
	protected void onCreate(Bundle savedInstanceState) {

		super.onCreate(savedInstanceState);
		setContentView(R.layout.about);

		if (Log.LOGD)
			Log.d(getClass(), "onCreate", "Locale.getDefault()=" + Locale.getDefault());

		displayHomeAsUp(R.drawable.action_about);
		setTitle(getString(R.string.about) + " " + getString(R.string.app_name));

		// Version
		((TextView) findViewById(R.id.about_version_summary))
				.setText(AppUtils.getVersionText(this));

		// setOnClickListener
		findViewById(R.id.about_email_layout).setOnClickListener(this);
		findViewById(R.id.about_google_play_layout).setOnClickListener(this);
		findViewById(R.id.about_forum_4pda_layout).setOnClickListener(this);

		if (!(Setup.for4PDA() || Setup.isDebug()))
			findViewById(R.id.about_forum_4pda_layout).setVisibility(View.GONE);

	}

	@Override
	public void onClick(View v) {
		switch (v.getId()) {
		case R.id.about_email_layout:
			Intent i = new Intent(Intent.ACTION_SEND);
			i.setType("message/rfc822");
			i.putExtra(Intent.EXTRA_EMAIL, new String[] { getString(R.string.developer_email) });
			i.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name));
			// i.putExtra(Intent.EXTRA_TEXT , "body of email");
			try {
				startActivity(Intent.createChooser(i, getText(R.string.send_mail)));
			} catch (android.content.ActivityNotFoundException e) {
				new MessageDialogFragment(getText(R.string.no_email_clients_installed))
						.show(getFragmentManager());
			}
			break;
		case R.id.about_google_play_layout:
			startActivity(new Intent(Intent.ACTION_VIEW,
					Uri.parse(getString(R.string.google_play_url))));
			break;
		case R.id.about_forum_4pda_layout:
			startActivity(new Intent(Intent.ACTION_VIEW,
					Uri.parse(getString(R.string.forum_4pda_url))));
			break;
		}
	}

	@Override
	protected void onDestroy() {
		if (Log.LOGD)
			Log.d(getClass(), "onDestroy", "Locale.getDefault()=" + Locale.getDefault());
		super.onDestroy();
	}

	@Override
	protected void onStart() {
		super.onStart();
		if (Log.LOGD)
			Log.d(getClass(), "onStart", "Locale.getDefault()=" + Locale.getDefault());
	}

	@Override
	protected void onRestart() {
		super.onRestart();
		if (Log.LOGD)
			Log.d(getClass(), "onRestart", "Locale.getDefault()=" + Locale.getDefault());
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (Log.LOGD)
			Log.d(getClass(), "onResume", "Locale.getDefault()=" + Locale.getDefault());
	}

	@Override
	protected void onPause() {
		super.onPause();
		if (Log.LOGD)
			Log.d(getClass(), "onPause", "Locale.getDefault()=" + Locale.getDefault());
	}

	@Override
	protected void onStop() {
		super.onStop();
		if (Log.LOGD)
			Log.d(getClass(), "onStop", "Locale.getDefault()=" + Locale.getDefault());
	}

	@Override
	public void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		if (Log.LOGD)
			Log.d(getClass(), "onConfigurationChanged",
					"Locale.getDefault()=" + Locale.getDefault());
	}

}
