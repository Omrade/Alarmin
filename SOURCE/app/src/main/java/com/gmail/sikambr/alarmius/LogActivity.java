package com.gmail.sikambr.alarmius;

import java.io.File;
import java.io.FileInputStream;
import java.lang.ref.WeakReference;

import android.os.AsyncTask;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.gmail.sikambr.alarmius.tables.Tables;

public class LogActivity extends CustomActivity {

	LoadTask loadTask;

	ViewGroup progressLayout;
	LinearLayout logLayout;
	TextView logText;

	@Override
	protected void onCreate(Bundle savedInstanceState) {

		super.onCreate(savedInstanceState);
		setContentView(R.layout.log);

		progressLayout = (ViewGroup) findViewById(R.id.list_content);
		for (int i = 0; i < progressLayout.getChildCount(); i++) {
			if (i == 0) // LinearLayout android:id="@+id/progressContainer
				progressLayout.getChildAt(i).setVisibility(View.VISIBLE);
			else
				progressLayout.getChildAt(i).setVisibility(View.GONE);
		}

		logLayout = (LinearLayout) findViewById(R.id.log_layout);
		logText = (TextView) findViewById(R.id.log_text);
		logText.setText(null);
		logText.setMovementMethod(LinkMovementMethod.getInstance());
		logText.setSelected(true);

		String folder =
				Misc.adjustString(getIntent().getStringExtra(Tables.Settings.Columns.LOG_FOLDER));
		String filename =
				Misc.adjustString(getIntent().getStringExtra(Tables.Settings.Columns.LOG_FILENAME));

		if (filename == null)
			filename = Tables.Settings.Constraints.LOG_FILENAME_DFFAULT;

		setTitle(new File(folder, filename).getPath());

		if (savedInstanceState == null) {
			if (folder == null)
				setLogText(getString(R.string.select_folder));
			else if (!(new File(folder).exists()))
				setLogText(getString(R.string.folder_not_found) + '\n' + folder);
			else {
				File logFile = new File(folder, filename);
				if (!logFile.exists())
					setLogText(getString(R.string.file_not_found) + '\n' + logFile.getPath());
				else {
					setLogShown(false);
					loadTask = new LoadTask(this);
					loadTask.execute(new File(folder, filename));
				}
			}
		} else {
			loadTask = (LoadTask) getLastNonConfigurationInstance();
			setLogShown(loadTask == null);
			if (loadTask != null) {
				loadTask.link(this);
			}
		}
	}

	@Override
	public Object onRetainNonConfigurationInstance() {
		if (loadTask != null)
			loadTask.unLink();
		return loadTask;
	}

	void setLogText(String text) {
		loadTask = null;
		logText.setText(text);
		setLogShown(true);
	}

	void setLogShown(boolean shown) {
		final boolean animate = true;
		if (shown) {
			if (animate) {
				progressLayout.startAnimation(AnimationUtils.loadAnimation(this,
						android.R.anim.fade_out));
				logLayout
						.startAnimation(AnimationUtils.loadAnimation(this, android.R.anim.fade_in));
			} else {
				progressLayout.clearAnimation();
				logLayout.clearAnimation();
			}
			progressLayout.setVisibility(View.GONE);
			logLayout.setVisibility(View.VISIBLE);
		} else {
			if (animate) {
				progressLayout.startAnimation(AnimationUtils.loadAnimation(this,
						android.R.anim.fade_in));
				logLayout.startAnimation(AnimationUtils
						.loadAnimation(this, android.R.anim.fade_out));
			} else {
				progressLayout.clearAnimation();
				logLayout.clearAnimation();
			}
			progressLayout.setVisibility(View.VISIBLE);
			logLayout.setVisibility(View.GONE);
		}
	}

	static class LoadTask extends AsyncTask<File, Void, String> {

		String logText;
		WeakReference<LogActivity> wrActivity;

		public LoadTask(LogActivity activity) {
			link(activity);
		}

		void link(LogActivity activity) {
			wrActivity = new WeakReference<LogActivity>(activity);
			if (logText != null)
				deliveryResultText();
		}

		void unLink() {
			wrActivity = null;
		}

		@Override
		protected String doInBackground(File... params) {

			/*
			 * try { //for debug TimeUnit.SECONDS.sleep(5); } catch (InterruptedException e) {
			 * e.printStackTrace(); }
			 */

			try {
				FileInputStream is = new FileInputStream(params[0]);
				int size = is.available();
				byte[] buffer = new byte[size];
				is.read(buffer);
				is.close();
				String s = new String(buffer);
				if (!TextUtils.isEmpty(s))
					s =
							"-= begin of log=-" + UserLog.CR + UserLog.CR + s + UserLog.CR
									+ "-= end of log=-";
				return s;
			} catch (Exception e) {
				return e.getLocalizedMessage();
			}
		}

		void outResultText(String text) {
			logText = text;
			deliveryResultText();
		}

		void deliveryResultText() {
			WeakReference<LogActivity> wr = wrActivity;
			if (wr == null)
				return;
			LogActivity activity = wr.get();
			if (activity == null)
				return;
			activity.setLogText(logText);
		}

		@Override
		protected void onPostExecute(String result) {
			super.onPostExecute(result);
			outResultText(result);
		}

		@Override
		protected void onCancelled() {
			super.onCancelled();
			outResultText("Canceled");
		}
	}

}
