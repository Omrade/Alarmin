package com.omrade.alarmin.alarms;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.View;
import com.omrade.alarmin.UiSettings;

import java.text.NumberFormat;

/** A read-only duration display. Its owner supplies time and accessible text. */
public final class ChronoFace extends View {
    private static final int CLOCK = 1, ROMAN = 2, WHEELS = 3, DRUMS = 4;
    private static final int MIDDLE = 4;
    private static final int ROLL_MS = 160;
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path clip = new Path();
    private final String[] digits = new String[60];
    private final String[] hours = new String[2 * MIDDLE + 1];
    private NumberFormat numbers;
    private ClockFaceArt face;
    private GradientDrawable housing;
    private DrumFace drum, hourDrum;
    private DrumFace.Palette drumPalette;
    private int style, paper, ink, metal, accent;
    private boolean modern, countdown, rebuild = true;
    private long millis, seconds, hourBase = -1, rollStart;
    private int direction;
    private float scale, size, hourSize, corner, line;
    private int left, top, bandWidth, bandHeight, gap, inset, step;

    public ChronoFace(Context context) {
        super(context);
        text.setTextAlign(Paint.Align.CENTER);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void display(int style, boolean modern, long millis, boolean countdown,
                        int paper, int ink, int metal, int accent) {
        rebuild |= this.style != style || this.modern != modern || this.paper != paper
                || this.ink != ink || this.metal != metal || this.accent != accent;
        this.style = style;
        this.modern = modern;
        this.paper = paper;
        this.ink = ink;
        this.metal = metal;
        this.accent = accent;
        long value = Math.max(0L, millis);
        if (style == CLOCK || style == ROMAN) {
            if (rebuild || this.millis != value) {
                this.millis = value;
                invalidate();
            }
            return;
        }

        // Avoid adding 999 to millis: a very long stopwatch run must not wrap or lose digits.
        long next = value / 1000 + (countdown && value % 1000 != 0 ? 1 : 0);
        if (!rebuild && next == seconds && countdown == this.countdown) return;
        int delta = countdown ? -1 : 1;
        boolean roll = !rebuild && this.countdown == countdown && next - seconds == delta
                && isShown() && ValueAnimator.areAnimatorsEnabled();
        direction = roll ? delta : 0;
        if (roll) rollStart = SystemClock.uptimeMillis();
        this.countdown = countdown;
        seconds = next;
        invalidate();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        // Returning from settings may change the component palette even while time is paused.
        if (visibility == VISIBLE) {
            rebuild = true;
            invalidate();
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        rebuild = true;
    }

    @Override protected void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        numbers = null;
        rebuild = true;
        invalidate();
    }

    private void prepare(int width, int height) {
        rebuild = false;
        direction = 0;
        face = null;
        drum = hourDrum = null;
        housing = null;
        hourBase = -1;
        var configuration = getResources().getConfiguration();
        var locale = configuration.getLocales().get(0);
        if (style == CLOCK || style == ROMAN) {
            face = ClockFaceArt.create(getContext(), locale, style == ROMAN, modern, paper, ink, metal, accent);
            return;
        }
        if (numbers == null) {
            numbers = NumberFormat.getIntegerInstance(locale);
            numbers.setGroupingUsed(false);
            numbers.setMinimumIntegerDigits(2);
            for (int i = 0; i < digits.length; ++i) digits[i] = numbers.format(i);
        }
        float density = getResources().getDisplayMetrics().density;
        scale = Math.min(1.25f, configuration.fontScale);
        boolean mechanical = style == DRUMS;
        int w = Math.min(width, Math.round(height * 2.45f));
        int h = Math.min(height, Math.round(w * .86f));
        inset = mechanical ? Math.round((modern ? 5 : 3) * density) : 0;
        gap = mechanical ? Math.round((modern ? 5 : 4) * density) : Math.min(w / 12, Math.round(24 * density));
        bandWidth = Math.max(1, (w - inset * 2 - gap * 2) / 3);
        bandHeight = Math.max(1, h - inset * 2);
        w = bandWidth * 3 + gap * 2 + inset * 2;
        left = (width - w) / 2;
        top = (height - h) / 2;
        line = Math.max(1f, 2 * density);
        if (mechanical) {
            step = Math.max(1, Math.round(bandHeight / 4.25f));
            int radius = Math.round(density * (modern ? 22 : 3));
            boolean dark = UiSettings.darkComponent(getContext(), true, Color.luminance(paper) < .3f);
            drumPalette = new DrumFace.Palette(modern, dark, paper, ink);
            housing = drumPalette.housing(radius, Math.max(1, Math.round(density)));
            housing.setBounds(0, 0, w, h);
            clip.rewind();
            clip.addRoundRect(0, 0, w, h, radius, radius, Path.Direction.CW);
            drum = new DrumFace(bandWidth, bandHeight, step, drumPalette, scale);
        } else {
            step = Math.max(1, bandHeight / 3);
            corner = Math.min(step * .38f, 17 * density);
            size = Math.min(bandWidth * .65f, Math.min(step * .82f, (modern ? 40 : 35) * density * scale));
            text.setTypeface(Typeface.create(modern ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        }
    }

    // Center a small label window on the true elapsed hour, not a 12/24-hour clock index.
    private void prepareHours(long value) {
        hourBase = value;
        for (int i = 0; i < hours.length; ++i) {
            long hour = value + i - MIDDLE;
            hours[i] = hour < 0 ? "" : hour < 60 ? digits[(int) hour] : numbers.format(hour);
        }
        String longest = hours[hours.length - 1];
        if (drum != null) {
            hourDrum = longest.length() <= 2 ? drum
                    : new DrumFace(bandWidth, bandHeight, step, drumPalette, scale, longest);
        } else {
            text.setTextSize(size);
            hourSize = size * Math.min(1f, bandWidth * .88f / text.measureText(longest));
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || style < CLOCK || style > DRUMS) return;
        if (rebuild) prepare(w, h);
        canvas.save();
        if (face != null) {
            int side = Math.min(w, h);
            canvas.translate((w - side) / 2f, (h - side) / 2f);
            face.drawDuration(canvas, side, millis);
        } else {
            if (hourBase != seconds / 3600) prepareHours(seconds / 3600);
            canvas.translate(left, top);
            if (housing != null) {
                housing.draw(canvas);
                canvas.clipPath(clip);
                canvas.translate(inset, inset);
            }
            drawRolling(canvas);
        }
        canvas.restore();
    }

    private void drawRolling(Canvas canvas) {
        // Only a finite UI transition uses uptime. The owner remains the single time source.
        float offset = 0;
        if (direction != 0) {
            float remaining = 1f - (SystemClock.uptimeMillis() - rollStart) / (float) ROLL_MS;
            if (remaining > 0) {
                offset = -direction * remaining * remaining;
                postInvalidateOnAnimation();
            } else direction = 0;
        }
        long previous = seconds - direction;
        float hour = MIDDLE + (previous / 3600 == hourBase ? 0 : offset);
        float minute = seconds / 60 % 60 + (previous / 60 == seconds / 60 ? 0 : offset);
        float second = seconds % 60 + offset;
        column(canvas, 0, hour, hours, hourDrum);
        column(canvas, 1, minute, digits, drum);
        column(canvas, 2, second, digits, drum);
    }

    private void column(Canvas canvas, int index, float center, String[] labels, DrumFace art) {
        canvas.save();
        canvas.translate(index * (bandWidth + gap), 0);
        if (style == WHEELS && index > 0) {
            text.setColor(metal);
            text.setTextSize(Math.min(size * .8f, gap * 1.6f));
            canvas.drawText(":", -gap / 2f, (bandHeight - text.ascent() - text.descent()) / 2f, text);
        }
        canvas.clipRect(0, 0, bandWidth, bandHeight);
        if (art != null) art.draw(canvas, center, labels);
        else wheel(canvas, center, labels, index == 0 ? hourSize : size);
        canvas.restore();
    }

    /** Same three-row perspective and focus treatment as the standard alarm wheels. */
    private void wheel(Canvas canvas, float center, String[] labels, float fontSize) {
        float mid = bandHeight * .5f;
        float y = mid - step * .5f;
        if (modern) {
            text.setColor(paper);
            canvas.drawRoundRect(0, y, bandWidth, y + step, corner, corner, text);
        } else {
            text.setColor(accent);
            text.setStrokeWidth(line);
            canvas.drawLine(0, y, bandWidth, y, text);
            canvas.drawLine(0, y + step, bandWidth, y + step, text);
        }
        int first = Math.round(center) - 2;
        for (int i = first; i <= first + 4; ++i) {
            float distance = i - center;
            float abs = Math.abs(distance);
            if (abs >= 1.65f) continue;
            text.setTextSize(fontSize * (1f - .37f * Math.min(1f, abs)));
            text.setColor(abs < .5f ? ink : metal);
            text.setAlpha(Math.round(text.getAlpha() * Math.min(1f, (1.65f - abs) * 1.5f)));
            float baseline = mid + distance * step - (text.ascent() + text.descent()) / 2f;
            canvas.drawText(labels[Math.floorMod(i, labels.length)], bandWidth / 2f, baseline, text);
        }
    }
}
