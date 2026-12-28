package com.omrade.alarmin.alarms;

import android.content.Context;
import android.widget.RemoteViews;
import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import java.util.Locale;

/** Static plates only. The host's AnalogClock owns local time, hand rotation and minute ticks. */
public final class WidgetDials {
    private WidgetDials() {}

    public static RemoteViews create(Context context, int style, int widthDp, int heightDp) {
        // Separate layout IDs force fresh hand resources when switching between families.
        if (style == 4) {
            var views = new RemoteViews(context.getPackageName(), R.layout.widget_dial_material);
            views.setImageViewResource(R.id.widget_dial_plate, R.drawable.widget_dial_material_face);
            return views;
        }
        boolean dark = UiSettings.darkComponent(context, false, UiSettings.appDark(context));
        // Hand drawables on pre-31 hosts are supplied by the layout at inflation time.
        var views = new RemoteViews(context.getPackageName(),
                dark ? R.layout.widget_dial_classic_dark : R.layout.widget_dial_classic);
        var resources = context.getResources();
        Locale locale = resources.getConfiguration().getLocales().get(0);
        // Option dimensions describe a range of launcher sizes. Use them only for raster detail.
        // One ARGB plate stays at or below 900 KiB even for a 600 dp cell. Hands are narrow vectors.
        int hint = Math.min(widthDp, heightDp);
        int sideDp = hint > 0 ? Math.max(128, Math.min(600, hint)) : 220;
        int px = Math.min(480, Math.round(sideDp * resources.getDisplayMetrics().density * 1.25f));
        var art = ClockFaceArt.classic(context, locale, style == 1, dark);
        views.setImageViewBitmap(R.id.widget_dial_plate, art.plate(px));
        return views;
    }
}
