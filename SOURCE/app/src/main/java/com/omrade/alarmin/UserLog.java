package com.omrade.alarmin;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;

import com.omrade.alarmin.settings.SettingsValues;
import com.omrade.alarmin.tables.Tables;
import com.gmail.sikambr.alib.AppUtils;
import com.gmail.sikambr.alib.MessageDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment.DialogType;
import com.gmail.sikambr.alib.QuickToast;

public class UserLog {

	public static final String CR = "\r\n";

	public static void init(Context context) {
		SettingsValues.getValues(context);
	}

	public static synchronized boolean check(String folder, String filename) {

		folder = Misc.adjustString(folder);
		filename = Misc.adjustString(filename);

		if (folder == null) return false;
		if (filename == null)
			filename = Tables.Settings.Constraints.LOG_FILENAME_DFFAULT;

		if (!safeFilename(filename) || !new File(folder).isDirectory())
			return false;

		File logFile = new File(folder, filename);
		if (!logFile.exists())
			try {
				logFile.createNewFile();
			} catch (Exception e) {
				return false;
			}
		return logFile.canWrite();

	}

	/** Keep logs and all five rotated generations separate from database files. */
	public static boolean safeFilename(String name) {
		return name != null && name.matches("[^/\\\\\\p{Cntrl}]+\\.[lL][oO][gG]")
				&& name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 250;
	}

	public static boolean isEnabled() {
		return (SettingsValues.getDirtyValues().logEnabled || Log.LOGD);
	}

	public static String getMillisText(long millis) {
		if (millis == 0)
			return "zero time";
		SimpleDateFormat dateTimeFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ssZ");
		return dateTimeFormat.format(new Date(millis));
	}

	public static String currentTimeMillisToText() {
		SimpleDateFormat dateTimeFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSSZ");
		return dateTimeFormat.format(new Date(System.currentTimeMillis()));
	}

	public static void log(String msg) {
		_log(msg);
		if (Log.LOGD)
			Log.d(msg);
	}

	private static final int MAX_FILE_SIZE = 1024 * 1024;
	private static final int MAX_BACKUP_INDEX = 5;

	private static File getLogFile(SettingsValues values, int index) {
		return getLogFile(values.logFolder, values.logFilename, index);
	}

	private static File getLogFile(String logFolder, String logFilename, int index) {
		return new File(logFolder, logFilename + (index > 0 ? "." + index : ""));
	}

	public static synchronized void _log(String msg) {

		SettingsValues values = SettingsValues.getDirtyValues();
		
		if (!values.logEnabled || !safeFilename(values.logFilename))
			return;

		// https://stackoverflow.com/questions/2116260/logging-to-a-file-on-android
		File logFile = getLogFile(values, 0);
		try {
			if (!logFile.exists()) {
				logFile.createNewFile();
			} else if (logFile.length() > MAX_FILE_SIZE) {
				for (int i = MAX_BACKUP_INDEX - 1; i >= 0; i--) {
					File prevFile = getLogFile(values, i);
					if (prevFile.exists()) {
						File newFile = getLogFile(values, i + 1);
						if (newFile.exists()) {
							newFile.delete();
						}
						prevFile.renameTo(newFile);
					}
				}
			}

			FileWriter writer = new FileWriter(logFile, true);
			try {
				writer.append(currentTimeMillisToText() + " " + msg + CR);
			} finally {
				writer.close();
			}
			/*
			 * BufferedWriter writer = new BufferedWriter(new FileWriter(logFile, true));
			 * writer.append(getMillisText(System.currentTimeMillis()) + " " + msg + "\r\n");
			 * writer.close();
			 */
		} catch (Exception e) {
			e.printStackTrace();
		}

	}

	public static void log(String format, Object... args) {
		log(String.format(format, args));
	}

	public static void log(Class clazz, String method) {
		log(AppUtils.formatLog(clazz, method));
	}

	public static void log(Class clazz, String method, String params) {
		log(AppUtils.formatLog(clazz, method, params));
	}

	public static void log(Class clazz, String method, String params, Object... formatParams) {
		log(AppUtils.formatLog(clazz, method, String.format(params, formatParams)));
	}

	public static void log(Throwable e) {
		if (!isEnabled())
			return;
        log(android.util.Log.getStackTraceString(e));
	}

	static class StackTrace extends Throwable {
		StackTrace(){};
	}
	
	public static void logStack() {
        log(new StackTrace());
	}
	
	public static void showError(Context context, String msg, Throwable tr) {
		String text;
		if (!TextUtils.isEmpty(msg)) {
			text = msg;
			if (tr != null) {
				msg += '\n' + tr.getLocalizedMessage();
				text += '\n' + android.util.Log.getStackTraceString(tr);
			}
		} else if (tr != null) {
			msg = tr.getLocalizedMessage();
			text = android.util.Log.getStackTraceString(tr);
		} else {
			return;
		}
		Log.e(text);
		_log(text);
		if (context instanceof Activity) {
			Activity activity = (Activity) context;
			MessageDialogFragment fragment = new MessageDialogFragment();
			fragment.setType(DialogType.ERROR);
			fragment.setMessage(msg);
			fragment.show(activity.getFragmentManager());
		} else if (context != null) {
			QuickToast.show(context, msg);
		}
	}

	public static void showError(Context context, String msg) {
		showError(context, msg, null);
	}

	public static void showError(Context context, Throwable tr) {
		showError(context, null, tr);
	}
	
	public static void openLog(Context context) {
		SettingsValues values = SettingsValues.getValues(context);
		openLog(context, values.logFolder, values.logFilename);
	}

	public static void openLog(Context context, String folder, String filename) {
		Intent intent = new Intent(context, LogActivity.class);
		intent.putExtra(Tables.Settings.Columns.LOG_FOLDER, folder);
		intent.putExtra(Tables.Settings.Columns.LOG_FILENAME, filename);
		context.startActivity(intent);
	}

	public static synchronized void deleteLogFromUI(Context context) {
		SettingsValues values = SettingsValues.getValues(context);
		deleteLogFromUI(context, values.logFolder, values.logFilename);
	}

	public static synchronized void deleteLogFromUI(Context context, String folder, String filename) {

		folder = Misc.adjustString(folder);
		filename = Misc.adjustString(filename);

		if (filename == null)
			filename = Tables.Settings.Constraints.LOG_FILENAME_DFFAULT;

		if (folder == null || !safeFilename(filename)) {
			QuickToast.show(context, context.getString(R.string.folder_is_null));
			return;
		}

		if (!(new File(folder).exists())) {
			QuickToast.show(context, context.getString(R.string.folder_not_found) + '\n' + folder);
			return;
		}

		for (int i = MAX_BACKUP_INDEX; i >= 0; i--) {
			File logFile = getLogFile(folder, filename, i);
			if (logFile.exists()) {
				if (!logFile.delete()) {
					if (i == 0) {
						QuickToast.show(context, context.getString(R.string.cannot_delete_file) + '\n'
								+ logFile.getPath());
						return;
					}
				}
			} else if (i == 0) {
				QuickToast.show(context, context.getString(R.string.file_not_found) + '\n' + logFile.getPath());
				return;
			}
		}

		QuickToast.show(context, context.getString(R.string.log_clear_ok));

	}

}
