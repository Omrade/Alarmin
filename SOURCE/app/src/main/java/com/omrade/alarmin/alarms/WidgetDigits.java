package com.omrade.alarmin.alarms;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.widget.RemoteViews;

import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;

/** The host's TextClocks keep time. Only the empty mechanical housing crosses Binder. */
public final class WidgetDigits {
    private WidgetDigits() {}

    public static RemoteViews create(Context context, int style, int widthDp, int heightDp) {
        if (style == 3) return new RemoteViews(context.getPackageName(), R.layout.widget_digit_modern);
        if (style != 2) throw new IllegalArgumentException("Unknown digital clock style");
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_digit_mechanical);
        boolean dark = UiSettings.darkComponent(context, true, UiSettings.appDark(context));
        var palette = new DrumFace.Palette(false, dark, 0, 0);
        views.setImageViewBitmap(R.id.widget_digit_housing, housing(context, palette, widthDp, heightDp));
        views.setTextColor(R.id.widget_digit_hour, palette.ink);
        views.setTextColor(R.id.widget_digit_minute, palette.ink);
        views.setTextColor(R.id.widget_digit_period, palette.ink);
        return views;
    }

    private static Bitmap housing(Context context, DrumFace.Palette palette, int widthDp, int heightDp) {
        float preferred = widthDp > 0 && heightDp > 0 ? (float) widthDp / heightDp : 2f;
        float ratio = Math.max(1.42f, Math.min(2.6f, preferred));
        // A bounded raster per size. The intrinsic 600 dp width and adjustViewBounds let
        // the launcher fit the plate without stretching, even when its size hints are stale.
        float density = context.getResources().getDisplayMetrics().density;
        float target = Math.max(160f, (widthDp > 0 ? widthDp : 180f) * density);
        int width = Math.round(Math.min(target, (float) Math.sqrt(64_000f * ratio)));
        int height = Math.round(width / ratio);
        Bitmap plate = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        plate.setDensity(Math.round(width * DisplayMetrics.DENSITY_DEFAULT / 600f));
        Canvas canvas = new Canvas(plate);
        int rim = Math.max(3, Math.round(height * .045f));
        int gap = Math.max(6, Math.round(width * .045f));
        int bandWidth = (width - 2 * rim - gap) / 2;
        int bandHeight = height - 2 * rim;
        int step = Math.round(height * .54f);
        GradientDrawable frame = palette.housing(rim, Math.max(1, rim / 4));
        frame.setBounds(0, 0, width, height);
        frame.draw(canvas);
        DrumFace band = new DrumFace(bandWidth, bandHeight, step, palette, 1f);
        for (int x : new int[]{rim, width - rim - bandWidth}) {
            canvas.save();
            canvas.translate(x, rim);
            band.drawWidgetBand(canvas);
            canvas.restore();
        }
        Paint detail = new Paint(Paint.ANTI_ALIAS_FLAG);
        float size = gap * .22f;
        for (float y : new float[]{height * .435f, height * .565f}) {
            detail.setColor(0xff141517);
            canvas.drawCircle(width * .5f, y + size * .2f, size * 1.25f, detail);
            detail.setColor(0xffe6e8ed);
            canvas.drawCircle(width * .5f, y, size, detail);
        }
        return plate;
    }
}
