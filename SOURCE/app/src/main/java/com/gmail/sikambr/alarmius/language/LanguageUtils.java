/*
 * LanguageUtils
 * 
 * Так и не получилось корректно перегрузить App, чтобы применить выбранный язык.
 * Одна Activity с одним языком, другая с другим, в независимости от в памяти она или нет.
 * После поворота экрана вроде как все нормализуется.
 */

package com.gmail.sikambr.alarmius.language;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Locale;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.SharedPreferences.Editor;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.preference.PreferenceManager;

import com.gmail.sikambr.alarmius.Log;
import com.gmail.sikambr.alarmius.Misc;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alarmius.database.DatabaseProvider;
import com.gmail.sikambr.alarmius.tables.Tables;

public class LanguageUtils {

	public static String currentLocaleCode = null;
	private static final String LOCALE_CODE_PREFS = "locale_code";

	public static void appOnCreate(ContextWrapper context) {
		if (!Setup.isChangeLanguageEnabled())
			return;
		SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
		currentLocaleCode = Misc.adjustString(prefs.getString(LOCALE_CODE_PREFS, null));
		updateLocale(context);
	}

	public static void appOnConfigurationChanged(ContextWrapper context) {
		updateLocale(context);
	}

	public static void setCurrentLocaleCode(Activity context, Locale locale) {
		SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
		Editor editor = prefs.edit();
		if (locale == null)
			editor.remove(LOCALE_CODE_PREFS);
		else
			editor.putString(LOCALE_CODE_PREFS, locale.toString());
		editor.commit();
		restartApp(context);
	};

	public static Locale getCurrentLocale() {
		return decodeLocaleCode(currentLocaleCode);
	}

	private static void updateLocale(ContextWrapper context) {
		Locale locale = decodeLocaleCode(currentLocaleCode);
		if (Log.LOGD)
			Log.d(LanguageUtils.class, "updateLocale", "locale=" + locale);
		if (locale == null) {
			Misc.setMaxHours(0);
			return;
		}
		Locale.setDefault(locale);
		Configuration config = new Configuration();
		config.locale = locale;
		// config.setLocale(locale);
		Resources res = context.getBaseContext().getResources();
		res.updateConfiguration(config, res.getDisplayMetrics());
		
		Misc.setMaxHours(getMaxHours(locale));
		
		if (Setup.isDemo()) {
			ContentResolver resolver = context.getContentResolver();
			ContentValues values = new ContentValues();
			for (int i = 1; i <= 2; i++) {
				switch (i) {
				case 1:
					values.put(Tables.Alarms.Columns.NAME, context.getString(R.string.demo_alarm_1));
					break;
				case 2:
					values.put(Tables.Alarms.Columns.NAME, context.getString(R.string.demo_alarm_2));
					break;
				}
				String where = Tables.Alarms.Columns.ID + '=' + i;
				resolver.update(DatabaseProvider.CONTENT_URI_ALARMS, values, where, null);
			}
		}		
		
	}
	
	// FIXME Как-то не очень, делал на скорую руку, внедрял языки
	public static int getMaxHours(Locale locale) {
		// from android.text.format.DateFormat.is24HourFormat()
        java.text.DateFormat natural =
            java.text.DateFormat.getTimeInstance(java.text.DateFormat.LONG, locale);
        if (natural instanceof SimpleDateFormat) {
            SimpleDateFormat sdf = (SimpleDateFormat) natural;
            String pattern = sdf.toPattern();
            if (pattern.indexOf('H') >= 0) {
        		return 24;
            } else {
        		return 12;
            }
        } else return 12;
	}

	public static Locale decodeLocaleCode(String localeCode) {
		localeCode = Misc.adjustString(localeCode);
		if (localeCode == null)
			return null;
		String[] list = localeCode.split("_");
		String[] codes = new String[3];
		for (int i = 0; i < codes.length; i++) {
			if (i < list.length)
				codes[i] = list[i];
			else
				codes[i] = "";
		}
		return new Locale(codes[0], codes[1], codes[2]);
	}

	/*
	 * http://stackoverflow.com/questions/2470870/force-application-to-restart-on-first-activity
	 */
	public static void restartApp(Activity context) {
		final int delay = 1000;
		/*
		 * Intent restartIntent = context.getPackageManager().getLaunchIntentForPackage(
		 * context.getPackageName());* PendingIntent intent = PendingIntent.getActivity( context, 0,
		 * restartIntent, 0);
		 */
		PendingIntent intent =
				PendingIntent.getActivity(context.getApplicationContext(), 0,
						new Intent(context.getIntent()), context.getIntent().getFlags());
		AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
		manager.set(AlarmManager.RTC, System.currentTimeMillis() + delay, intent);
		// System.exit(2);
		android.os.Process.killProcess(android.os.Process.myPid());
	}

	public static Locale[] getDemoLocales() {
		ArrayList<Locale> list = new ArrayList<Locale>();
		list.add(new Locale("af"));
		list.add(new Locale("am"));
		list.add(new Locale("ar"));
		list.add(new Locale("bg"));
		list.add(new Locale("ca"));
		list.add(new Locale("cs"));
		list.add(new Locale("da"));
		list.add(new Locale("de"));
		list.add(new Locale("el"));
		list.add(new Locale("en"));
		list.add(new Locale("es"));
		list.add(new Locale("fa"));
		list.add(new Locale("fi"));
		list.add(new Locale("fr"));
		list.add(new Locale("hi"));
		list.add(new Locale("hr"));
		list.add(new Locale("hu"));
		list.add(new Locale("it"));
		list.add(new Locale("iw"));
		list.add(new Locale("ja"));
		list.add(new Locale("ko"));
		list.add(new Locale("lt"));
		list.add(new Locale("lv"));
		list.add(new Locale("ms"));
		list.add(new Locale("nl"));
		list.add(new Locale("pl"));
		list.add(new Locale("pt"));
		list.add(new Locale("ro"));
		list.add(new Locale("ru"));
		list.add(new Locale("sk"));
		list.add(new Locale("sl"));
		list.add(new Locale("sr"));
		list.add(new Locale("sv"));
		list.add(new Locale("sw"));
		list.add(new Locale("th"));
		list.add(new Locale("tr"));
		list.add(new Locale("uk"));
		list.add(new Locale("vi"));
		list.add(new Locale("zh", "CN"));
		list.add(new Locale("zh", "TW"));
		list.add(new Locale("zu"));
		return list.toArray(new Locale[list.size()]);
	}
	
}
