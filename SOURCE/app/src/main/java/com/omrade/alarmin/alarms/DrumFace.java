package com.omrade.alarmin.alarms;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;

/** A rotating band inside a fixed, shaded window. Cached paints are rebuilt only on resize. */
final class DrumFace {
    private static final float PITCH = .45f; // angular separation of successive numbers in radians
    private final Paint barrel = new Paint(), lens = new Paint(), shade = new Paint(), rail = new Paint();
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final int ink, shadow;
    private final float width, height, radius, low, high, baseline, edge;
    private final boolean expressive;

    static GradientDrawable housing(boolean expressive, int plate, int accent, int corner, int stroke) {
        int base = expressive ? mix(plate, accent, .22f) : 0xff3a3b3e;
        GradientDrawable frame = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{mix(base, Color.WHITE, .46f), base, mix(base, Color.BLACK, .41f), base});
        frame.setStroke(stroke, mix(base, Color.BLACK, .44f));
        frame.setCornerRadius(corner);
        return frame;
    }

    private static int mix(int a, int b, float t) {
        return Color.rgb(Math.round(Color.red(a) * (1 - t) + Color.red(b) * t),
                Math.round(Color.green(a) * (1 - t) + Color.green(b) * t),
                Math.round(Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }

    DrumFace(int width, int height, int step, boolean expressive, int plate, int selected, float scale) {
        this.width = width;
        this.height = height;
        this.expressive = expressive;
        radius = step / PITCH;
        float half = radius * (float)Math.sin(.5f * PITCH);
        low = height * .5f - half;
        high = height * .5f + half;
        edge = Math.max(1f, step / 54f);
        ink = expressive ? selected : 0xff101114;
        int base = expressive ? plate : 0xffd5d6d8;
        boolean light = Color.luminance(base) > .3;
        shadow = light ? 0x99ffffff : 0x88000000;
        int glint = mix(base, Color.WHITE, light ? .7f : .16f);
        int middle = mix(base, Color.WHITE, light ? .38f : .05f);
        int far = mix(base, Color.BLACK, light ? .32f : .25f);
        barrel.setShader(new LinearGradient(0, 0, 0, height, new int[]{
                far, base, middle, glint, glint, middle, base, far},
                new float[]{0, .13f, .29f, .39f, .61f, .71f, .87f, 1}, Shader.TileMode.CLAMP));
        int bottom = mix(base, Color.BLACK, light ? .31f : .14f);
        lens.setShader(new LinearGradient(0, low, 0, high, new int[]{glint, base, bottom, bottom},
                new float[]{0, .36f, .90f, 1}, Shader.TileMode.CLAMP));
        shade.setShader(new LinearGradient(0, 0, 0, height, new int[]{
                0xc8000000, 0x30000000, 0x00000000, 0x00000000, 0x30000000, 0xc8000000},
                new float[]{0, .06f, .15f, .85f, .94f, 1}, Shader.TileMode.CLAMP));
        rail.setShader(new LinearGradient(0, 0, width, 0, new int[]{
                0x88000000, 0x16000000, 0x00000000, 0x00000000, 0x18000000, 0x88000000},
                new float[]{0, .023f, .075f, .925f, .977f, 1}, Shader.TileMode.CLAMP));
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create(expressive ? "sans-serif-medium" : "sans-serif-condensed",
                expressive ? Typeface.NORMAL : Typeface.BOLD));
        text.setTextSize(Math.min(width * .65f, step * Math.min(.9f, .82f * scale)));
        baseline = -(text.ascent() + text.descent()) / 2f;
    }

    void draw(Canvas canvas, float center, String[] labels) {
        canvas.drawRect(0, 0, width, height, barrel);
        canvas.drawRect(0, low, width, high, lens);
        text.setColor(0x73000000);
        canvas.drawRect(0, low - edge, width, low, text);
        canvas.drawRect(0, high - edge, width, high, text);
        text.setColor(0x80ffffff);
        canvas.drawRect(0, low, width, low + edge, text);
        canvas.drawRect(0, high, width, high + edge, text);
        // A cylindrical projection compresses both the spacing and the glyphs near the edges.
        int nearest = Math.round(center);
        for (int i = nearest - 3; i <= nearest + 3; i++) {
            float angle = (i - center) * PITCH;
            float depth = (float)Math.cos(angle);
            if (depth < .10f) continue;
            float y = height / 2 + radius * (float)Math.sin(angle);
            String label = labels[Math.floorMod(i, labels.length)];
            canvas.save();
            canvas.translate(width / 2, y);
            canvas.scale(1 - .09f * (1 - depth), depth);
            text.setColor(shadow);
            canvas.drawText(label, 0, baseline + edge, text);
            text.setColor(ink);
            text.setAlpha(Math.round(255 * (expressive ? depth : Math.min(1, depth * 1.16f))));
            canvas.drawText(label, 0, baseline, text);
            canvas.restore();
        }
        canvas.drawRect(0, 0, width, height, rail);
        canvas.drawRect(0, 0, width, height, shade);
    }
}
