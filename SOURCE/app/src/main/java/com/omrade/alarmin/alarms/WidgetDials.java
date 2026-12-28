package com.omrade.alarmin.alarms;

import android.content.Context;
import android.os.Build;
import android.widget.RemoteViews;
import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import com.omrade.alarmin.clock.WidgetOpacity;
import java.util.Locale;

/** Static plates only. The host's AnalogClock owns local time, hand rotation and ticks. */
public final class WidgetDials {
    private WidgetDials() {}

    public static RemoteViews create(Context context, int style, int widthDp, int heightDp,
                                     boolean seconds, int opacity) {
        int alpha = WidgetOpacity.alpha(opacity);
        // Separate layout IDs force fresh hand resources when switching between families.
        if (style == 4) {
            var views = new RemoteViews(context.getPackageName(), seconds
                    ? R.layout.widget_dial_material_seconds : R.layout.widget_dial_material);
            // The layered vector contains only the two background colours. Marks and
            // hands are siblings, so changing the plate cannot attenuate either of them.
            views.setInt(R.id.widget_dial_plate, "setImageAlpha", alpha);
            return views;
        }
        boolean dark = UiSettings.darkComponent(context, false, UiSettings.appDark(context));
        // Hand drawables on pre-31 hosts are supplied by the layout at inflation time.
        int layout = dark ? R.layout.widget_dial_classic_dark : R.layout.widget_dial_classic;
        if (seconds) layout = dark ? R.layout.widget_dial_classic_dark_seconds : R.layout.widget_dial_classic_seconds;
        var views = new RemoteViews(context.getPackageName(), layout);
        if (seconds && Build.VERSION.SDK_INT < 31) {
            views.setTextColor(R.id.widget_dial_second, context.getColor(
                    dark ? R.color.widget_second_classic_dark : R.color.widget_second_classic));
        }
        var resources = context.getResources();
        Locale locale = resources.getConfiguration().getLocales().get(0);
        // Option dimensions describe a range of launcher sizes. Use them only for raster detail.
        // One ARGB plate stays at or below 900 KiB even for a 600 dp cell. Hands are narrow vectors.
        int hint = Math.min(widthDp, heightDp);
        int sideDp = hint > 0 ? Math.max(128, Math.min(600, hint)) : 220;
        int px = Math.min(480, Math.round(sideDp * resources.getDisplayMetrics().density * 1.25f));
        var art = ClockFaceArt.classic(context, locale, style == 1, dark);
        views.setImageViewBitmap(R.id.widget_dial_plate, art.plate(px, alpha));
        return views;
    }
}
