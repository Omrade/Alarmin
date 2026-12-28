package com.omrade.alarmin.alarms;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.RemoteViews;

import com.omrade.alarmin.Log;
import com.omrade.alarmin.clock.WidgetOpacity;
import com.omrade.alarmin.MainActivity;
import com.omrade.alarmin.Misc;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.R;
import com.omrade.alarmin.database.DatabaseProvider;
import com.omrade.alarmin.tables.Tables;

public class AlarmWidgetProvider extends AppWidgetProvider implements Tables.Alarms {

	public static void updateAllWidgets(Context context) {
		AppWidgetManager widgetManager = AppWidgetManager.getInstance(context);
		ComponentName widgetComponent = new ComponentName(context, AlarmWidgetProvider.class);
		int[] widgetIds = widgetManager.getAppWidgetIds(widgetComponent);
		Intent update = new Intent(context, AlarmWidgetProvider.class);
		update.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, widgetIds);
		update.setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
        update.putExtra("refreshClockCaptions", true);
		context.sendBroadcast(update);
	}

	public void onReceive(Context context, Intent intent) {

		if (Log.LOGD) {
			Log.d("*** " + intent.getAction() + " ***");
			Bundle extras = intent.getExtras();
			if (extras != null) {
				for (String s : extras.keySet()) {
					Log.d(s + '=' + extras.get(s).toString());
				}
			}
		}
		// AppWidgetProvider skips onUpdate for an empty ID array. Clock-only hosts still need this.
        if (AppWidgetManager.ACTION_APPWIDGET_UPDATE.equals(intent.getAction())
                && intent.getBooleanExtra("refreshClockCaptions", false)) {
            try {
                com.omrade.alarmin.clock.ClockWidgetProvider.refreshAlarms(context);
            } catch (RuntimeException error) {
                android.util.Log.w("AlarminClocks", "Could not refresh alarm labels", error);
            }
        }
        super.onReceive(context, intent);
	}

    @Override public void onDeleted(Context context, int[] ids) {
        WidgetOpacity.deleted(context, ids);
    }

    @Override public void onRestored(Context context, int[] before, int[] after) {
        WidgetOpacity.restored(context, before, after);
    }

    public static int defaultOpacity(Context context) {
        // alpha.4 stores transparency, the inverse of background opacity.
        return 100 - Tables.getTableIntValue(context, Tables.Settings.TABLE_NAME,
                Tables.Settings.Constraints.VALID_WHERE, Tables.Settings.Columns.WIDGET_TRANSP_PERCENT,
                Tables.Settings.Constraints.WIDGET_TRANSP_DEFAULT);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {

		if (Log.LOGD)
			Log.d(getClass(), "onUpdate");

		super.onUpdate(context, appWidgetManager, appWidgetIds);

        int fallback = defaultOpacity(context);
        for (int id : appWidgetIds) {
            appWidgetManager.updateAppWidget(id, forHost(context, id, WidgetOpacity.read(context, id, fallback)));
        }
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        onUpdate(context, manager, new int[]{id});
    }

    public static RemoteViews forHost(Context context, int id, int opacity) {
        Bundle options = AppWidgetManager.getInstance(context).getAppWidgetOptions(id);
        int width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
        var views = preview(context, opacity);
        boolean tiny = width > 0 && width < 82;
        views.setViewVisibility(R.id.alarm_widget_state_image, tiny ? android.view.View.GONE : android.view.View.VISIBLE);
        views.setViewVisibility(R.id.alarm_widget_date_text, tiny ? android.view.View.GONE : android.view.View.VISIBLE);
        return views;
    }

    public static RemoteViews preview(Context context, int opacity) {
        ContentResolver resolver = context.getContentResolver();
        int widgetColor = WidgetOpacity.alpha(opacity) << 24;
        boolean modern = com.omrade.alarmin.UiSettings.expressive(context);
        if (modern) widgetColor |= 0x30274a;
        int color = 0;
		int drawableResId = Tables.Alarms.Constraints.StateParam.OFF.drawableId;
		String timeText = null;
		String timeAMPM = null;
		String dateText = null;
		long alertMillis = 0;

		try (Cursor cursor = resolver.query(DatabaseProvider.CONTENT_URI_ALARMS, new String[] {
				Columns.ID, Columns.NEXT_MILLIS, Columns.STATE_ID, Columns.TIME_MINUTES },
				"_id>0 AND state_id IN (1,2) AND next_millis>0", null, "next_millis,_id")) {
			if (cursor != null && PlatformAlarm.findNext(cursor)) {
				int stateId = cursor.getInt(2);
				int timeMinutes = cursor.getInt(3);
				alertMillis = cursor.getLong(1);
				Constraints.StateParam stateParam = Constraints.StateParam.getParam(stateId);
				color = stateParam.color;
				timeText =
						stateParam.getMinutesText(context, timeMinutes,
								alertMillis, Misc.MINUTES_TEXT_MASK_TIME);
				timeAMPM =
						stateParam.getMinutesText(context, timeMinutes,
								alertMillis, Misc.MINUTES_TEXT_MASK_AMPM);
				dateText = Misc.getFriendlyDateText(context, alertMillis);
				drawableResId = stateParam.drawableId;
			}
		}

		if (timeText == null)
			timeText = Misc.getMinutesZeroText(context);

		PendingIntent pendingIntent =
				MainActivity.PageParam.ALARMS.createStartActivityPendingIntent(context);

		RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.alarm_widget);
		views.setInt(R.id.alarm_widget_layout, "setBackgroundColor", widgetColor);
		views.setOnClickPendingIntent(R.id.alarm_widget_layout, pendingIntent);
		// image
		views.setImageViewResource(R.id.alarm_widget_state_image, modern ? R.drawable.ex_symbol_alarm : drawableResId);
        if (modern) color = alertMillis > 0 ? 0xffd5c6ff : Color.LTGRAY;
		views.setInt(R.id.alarm_widget_state_image, "setColorFilter", color);
		if (color == 0)
			color = Color.LTGRAY;
		// time_text
		views.setTextViewText(R.id.alarm_widget_time_text, timeText);
		views.setTextViewText(R.id.alarm_widget_time_ampm, timeAMPM);
		// Both surfaces are dark, independent of the host theme. Keep state colours on the icon.
        int ink = modern ? context.getColor(R.color.widget_alarm_time) : context.getColor(R.color.widget_alarm_classic);
        views.setTextColor(R.id.alarm_widget_time_text, ink);
        views.setTextColor(R.id.alarm_widget_time_ampm, ink);
        views.setViewVisibility(R.id.alarm_widget_time_ampm,
                android.text.TextUtils.isEmpty(timeAMPM) ? android.view.View.GONE : android.view.View.VISIBLE);
		// alert_time_text
		views.setTextViewText(R.id.alarm_widget_date_text, dateText != null ? dateText
				: context.getString(R.string.app_name));
		views.setTextColor(R.id.alarm_widget_date_text,
                modern || Color.luminance(color) > .27f ? color : 0xffdedede);
        return views;
    }
}
