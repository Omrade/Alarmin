package com.omrade.alarmin.alarms;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.widget.RemoteViews;

import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import com.omrade.alarmin.clock.WidgetOpacity;

/** The host's TextClocks keep time. Only the empty mechanical housing crosses Binder. */
public final class WidgetDigits {
    private WidgetDigits() {}

    public static RemoteViews create(Context context, int style, int widthDp, int heightDp,
                                     boolean seconds, int opacity) {
        int alpha = WidgetOpacity.alpha(opacity);
        // Different layout IDs force a fresh inflation when seconds are turned off. There is
        // then no seconds clock (including a hidden one) left ticking in the host process.
        if (style == 3) {
            var views = new RemoteViews(context.getPackageName(), seconds
                    ? R.layout.widget_digit_modern_seconds : R.layout.widget_digit_modern);
            // The seconds capsule is part of the same surface, not the live TextClock.
            views.setInt(R.id.widget_digit_surface, "setImageAlpha", alpha);
            return views;
        }
        if (style != 2) throw new IllegalArgumentException("Unknown digital clock style");
        RemoteViews views = new RemoteViews(context.getPackageName(), seconds
                ? R.layout.widget_digit_mechanical_seconds : R.layout.widget_digit_mechanical);
        boolean dark = UiSettings.darkComponent(context, true, UiSettings.appDark(context));
        var palette = new DrumFace.Palette(false, dark, 0, 0);
        views.setImageViewBitmap(R.id.widget_digit_housing, housing(context, palette, widthDp, heightDp, seconds, alpha));
        views.setTextColor(R.id.widget_digit_hour, palette.ink);
        views.setTextColor(R.id.widget_digit_minute, palette.ink);
        views.setTextColor(R.id.widget_digit_period, palette.ink);
        if (seconds) views.setTextColor(R.id.widget_digit_seconds, palette.ink);
        return views;
    }

    private static Bitmap housing(Context context, DrumFace.Palette palette, int widthDp, int heightDp,
                                  boolean seconds, int alpha) {
        int count = seconds ? 3 : 2;
        float preferred = widthDp > 0 && heightDp > 0 ? (float) widthDp / heightDp : count;
        float ratio = Math.max(.71f * count, Math.min(1.3f * count, preferred));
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
        // Each seconds-mode cell has the same inset on both sides. The centres line up
        // with the three equal TextClock weights even if the launcher rescales this image.
        int gap = seconds ? 2 * rim : Math.max(6, Math.round(width * .045f));
        int bandWidth = (width - 2 * rim - (count - 1) * gap) / count;
        int bandHeight = height - 2 * rim;
        int step = Math.round(height * .54f);
        GradientDrawable frame = palette.housing(rim, Math.max(1, rim / 4));
        frame.setBounds(0, 0, width, height);
        frame.draw(canvas);
        DrumFace band = new DrumFace(bandWidth, bandHeight, step, palette, 1f);
        Paint detail = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < count; i++) {
            int x = Math.round(rim + (width - 2f * rim - bandWidth) * i / (count - 1));
            canvas.save();
            canvas.translate(x, rim);
            band.drawWidgetBand(canvas);
            if (seconds && i == 2) drawFold(canvas, detail, bandWidth, bandHeight);
            canvas.restore();
        }
        // Fade the completed housing once, including its shadows, rails and hinge.
        // Punctuation belongs to the time display and stays opaque with the digits.
        if (alpha < 255) canvas.drawColor(alpha << 24, PorterDuff.Mode.DST_IN);
        for (int i = 1; i < count; i++) {
            float centre = (float) width * i / count;
            float size = gap * .22f;
            for (float y : new float[]{height * .435f, height * .565f}) {
                detail.setColor(0xff141517);
                canvas.drawCircle(centre, y + size * .2f, size * 1.25f, detail);
                detail.setColor(0xffe6e8ed);
                canvas.drawCircle(centre, y, size, detail);
            }
        }
        return plate;
    }

    // TextClock exposes no tick callback to RemoteViews. A static split flap and hinge
    // under the moving value cannot drift out of phase like an independent ViewFlipper.
    private static void drawFold(Canvas canvas, Paint paint, int width, int height) {
        float middle = height * .5f;
        float edge = Math.max(1f, height / 115f);
        paint.setColor(0x49000000);
        canvas.drawRect(0, middle - edge, width, middle, paint);
        paint.setColor(0x52ffffff);
        canvas.drawRect(0, middle, width, middle + edge, paint);
        float pin = Math.min(width * .041f, height * .045f);
        for (float x : new float[]{pin, width - pin}) {
            paint.setColor(0xff1d242d);
            canvas.drawRoundRect(x - pin, middle - pin * 1.6f, x + pin, middle + pin * 1.6f, edge, edge, paint);
            paint.setColor(0xffc7cfda);
            canvas.drawRoundRect(x - pin * .6f, middle - pin, x + pin * .6f, middle, edge, edge, paint);
        }
    }
}
