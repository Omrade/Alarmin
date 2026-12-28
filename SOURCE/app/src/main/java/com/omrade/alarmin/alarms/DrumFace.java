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
    private final boolean expressive, dark;

    /** A component theme applies only to the rotating bands and the surrounding metalwork. */
    static final class Palette {
        final boolean expressive, dark;
        final int plate, ink;

        Palette(boolean expressive, boolean dark, int background, int foreground) {
            this.expressive = expressive;
            this.dark = dark;
            if (!expressive) {
                plate = dark ? 0xff25303a : 0xffd5d6d8;
                ink = dark ? 0xfff0f5fa : 0xff101114;
            } else if (dark) {
                boolean matching = Color.luminance(background) < .3f;
                plate = mix(matching ? background : 0xff344c72, 0xff0a131e, .35f);
                ink = matching ? mix(foreground, Color.WHITE, .40f) : 0xffeff5ff;
            } else {
                boolean matching = Color.luminance(background) >= .3f;
                plate = matching ? background : 0xffd7e3ff;
                ink = matching ? foreground : 0xff10294f;
            }
        }

        GradientDrawable housing(int corner, int stroke) {
            int base = expressive ? mix(plate, ink, .22f) : 0xff3a3b3e;
            int[] stops = dark
                    ? new int[]{mix(base, Color.WHITE, .47f), base, mix(base, Color.BLACK, .5f),
                            mix(base, Color.WHITE, .17f), base, mix(base, Color.BLACK, .54f)}
                    : new int[]{mix(base, Color.WHITE, .46f), base, mix(base, Color.BLACK, .41f), base};
            GradientDrawable frame = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, stops);
            frame.setStroke(stroke, dark ? mix(base, Color.WHITE, .27f) : mix(base, Color.BLACK, .44f));
            frame.setCornerRadius(corner);
            return frame;
        }
    }

    private static int mix(int a, int b, float t) {
        return Color.rgb(Math.round(Color.red(a) * (1 - t) + Color.red(b) * t),
                Math.round(Color.green(a) * (1 - t) + Color.green(b) * t),
                Math.round(Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }

    DrumFace(int width, int height, int step, Palette palette, float scale) {
        this(width, height, step, palette, scale, null);
    }

    DrumFace(int width, int height, int step, Palette palette, float scale, String longestLabel) {
        this.width = width;
        this.height = height;
        expressive = palette.expressive;
        dark = palette.dark;
        radius = step / PITCH;
        float half = radius * (float)Math.sin(.5f * PITCH);
        low = height * .5f - half;
        high = height * .5f + half;
        edge = Math.max(1f, step / 54f);
        ink = palette.ink;
        int base = palette.plate;
        shadow = dark ? 0xcc000000 : 0x99ffffff;
        int glint = mix(base, Color.WHITE, dark ? .18f : .7f);
        int middle = mix(base, Color.WHITE, dark ? .075f : .38f);
        int far = mix(base, Color.BLACK, dark ? .55f : .32f);
        barrel.setShader(new LinearGradient(0, 0, 0, height, new int[]{
                far, base, middle, glint, glint, middle, base, far},
                new float[]{0, .13f, .29f, .39f, .61f, .71f, .87f, 1}, Shader.TileMode.CLAMP));
        int bottom = mix(base, Color.BLACK, dark ? .28f : .31f);
        int[] glass = dark ? new int[]{glint, middle, base, bottom} : new int[]{glint, base, bottom, bottom};
        lens.setShader(new LinearGradient(0, low, 0, high, glass,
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
        if (longestLabel != null) {
            float needed = text.measureText(longestLabel);
            if (needed > width * .88f) text.setTextSize(text.getTextSize() * width * .88f / needed);
        }
        baseline = -(text.ascent() + text.descent()) / 2f;
    }

    private void drawBand(Canvas canvas) {
        canvas.drawRect(0, 0, width, height, barrel);
        canvas.drawRect(0, low, width, high, lens);
        text.setColor(0x73000000);
        canvas.drawRect(0, low - edge, width, low, text);
        canvas.drawRect(0, high - edge, width, high, text);
        text.setColor(dark ? 0x66d8eeff : 0x80ffffff);
        canvas.drawRect(0, low, width, low + edge, text);
        canvas.drawRect(0, high, width, high + edge, text);
    }

    private void drawShadows(Canvas canvas) {
        canvas.drawRect(0, 0, width, height, rail);
        canvas.drawRect(0, 0, width, height, shade);
    }

    // The launcher owns the clock glyphs. Show only the embossed edges of the adjacent
    // facets so an idle RemoteViews bitmap can never show the previous minute.
    void drawWidgetBand(Canvas canvas) {
        drawBand(canvas);
        float inset = width * .09f;
        for (int i = 0; i < 3; i++) {
            float y = low * (.21f + .12f * i);
            float left = inset + width * i * .013f;
            for (float row : new float[]{y, height - y}) {
                text.setColor(0x41000000);
                canvas.drawRect(left, row - edge * .65f, width - left, row, text);
                text.setColor(0x81ffffff);
                canvas.drawRect(left, row, width - left, row + edge * .65f, text);
            }
        }
        drawShadows(canvas);
    }

    void draw(Canvas canvas, float center, String[] labels) {
        drawBand(canvas);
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
            float visibility = dark ? (float) Math.sqrt(depth) : expressive ? depth : Math.min(1, depth * 1.16f);
            text.setAlpha(Math.round(255 * visibility));
            canvas.drawText(label, 0, baseline, text);
            canvas.restore();
        }
        drawShadows(canvas);
    }
}
