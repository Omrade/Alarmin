package com.omrade.alarmin.alarms;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import androidx.core.graphics.ColorUtils;
import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import java.text.NumberFormat;
import java.util.Locale;

/** Dial artwork in design units. Only the hands and selected tick move during a gesture. */
final class ClockFaceArt {
    private static final String[] ROMAN = {"XII","I","II","III","IV","V","VI","VII","VIII","IX","X","XI"};
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path hand = new Path();
    private final boolean roman, modern, dark;
    private final int paper, ink, metal, accent;
    private final String[] numerals = new String[12];
    private Bitmap plate;
    private int plateAlpha;

    /** Keep the host's dynamic colours when compatible, otherwise use Alarmin's opposite scheme. */
    static ClockFaceArt create(Context context, Locale locale, boolean roman, boolean modern,
                               int paper, int ink, int metal, int accent) {
        boolean hostDark = Color.luminance(paper) < .3f;
        boolean dark = UiSettings.darkComponent(context, false, hostDark);
        if (!modern) return classic(context, locale, roman, dark);
        if (hostDark != dark) {
            return dark
                    ? new ClockFaceArt(locale, roman, true, 0xff272d39, 0xffe3e7f2, 0xfff5c967, 0xffb3cafa)
                    : new ClockFaceArt(locale, roman, true, 0xffe5e9f3, 0xff171b25, 0xff785900, 0xff3b557c);
        }
        return new ClockFaceArt(locale, roman, true, paper, ink, metal, accent);
    }

    static ClockFaceArt classic(Context context, Locale locale, boolean roman, boolean dark) {
        return new ClockFaceArt(locale, roman, false,
                context.getColor(dark ? R.color.widget_dial_dark_paper : R.color.widget_dial_paper),
                context.getColor(dark ? R.color.widget_dial_dark_ink : R.color.widget_dial_ink),
                context.getColor(dark ? R.color.widget_dial_dark_metal : R.color.widget_dial_metal),
                context.getColor(dark ? R.color.widget_dial_dark_accent : R.color.widget_dial_accent));
    }

    private ClockFaceArt(Locale locale, boolean roman, boolean modern, int paper, int ink, int metal, int accent) {
        this.dark = Color.luminance(paper) < .3f;
        this.roman = roman;
        this.modern = modern;
        this.paper = paper;
        this.ink = ink;
        this.metal = metal;
        this.accent = accent;
        var numbers = NumberFormat.getIntegerInstance(locale);
        for (int i=0; i<12; i++) numerals[i] = roman ? ROMAN[i] : numbers.format(i==0 ? 12 : i);
    }

    private static int mix(int a, int b, float weight) { return ColorUtils.blendARGB(a,b,weight); }

    private void solid(int color) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
    }

    private void ring(Canvas c, float radius, int color, float thickness) {
        solid(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(thickness);
        c.drawCircle(0,0,radius,p);
    }

    private void disk(Canvas c, float radius, int color) {
        solid(color);
        c.drawCircle(0,0,radius,p);
    }

    private void paintPlate(Canvas c, int alpha) {
        int bronze = dark && modern ? mix(metal, 0xffc68d50, .55f) : metal;
        int shadow = mix(bronze, Color.BLACK, dark ? .78f : .62f);
        int light = mix(bronze, Color.WHITE, dark ? .49f : .67f);
        solid(metal);
        p.setShader(new SweepGradient(0,0, new int[] {bronze,light,shadow,bronze,light,bronze,shadow,light,bronze},null));
        c.drawCircle(0,0,148,p);
        ring(c,148, dark ? bronze : shadow, 1);
        ring(c,145, light, .65f);
        ring(c,141, shadow, 1.5f);
        solid(paper);
        p.setShader(new RadialGradient(0,0,140,
                new int[]{paper,mix(paper,bronze,dark ? .05f : .08f),paper,
                        dark ? mix(paper,Color.BLACK,.46f) : mix(paper,shadow,.24f)},
                new float[]{0,.44f,.92f,1}, Shader.TileMode.CLAMP));
        c.drawCircle(0,0,140,p);
        ring(c,136,mix(ink,paper,.4f),.55f);
        if (alpha == 255) paintTicks(c);
        int filigree = mix(paper, bronze, dark ? .54f : modern ? .42f : .76f);
        int center = mix(paper, bronze, dark ? .055f : roman ? .06f : modern ? .12f : .25f);
        disk(c,roman?85:81,center);
        ring(c,roman?85:81,metal,1.2f);
        ring(c,roman?82:78,metal,.5f);
        if(roman) {
            // A linked border of paired leaves around the movement.
            for(int i=0;i<24;i++) {
                solid(filigree);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(.9f);
                c.drawOval(-8,-81,8,-75,p);
                c.drawCircle(0,-73,i%2==0?3.5f:1.6f,p);
                if (i%2==0) {
                    c.drawLine(0,-70,0,-65,p);
                    c.drawCircle(0,-64,1.3f,p);
                }
                c.rotate(15);
            }
        } else {
            for(int i=0;i<36;i++) {
                solid(filigree);
                p.setStrokeWidth(.7f);
                c.drawLine(0,-18,0,i%3==0?-65:-56,p);
                if(i%3==0) {
                    p.setStyle(Paint.Style.STROKE);
                    c.drawOval(-9,-75,9,-59,p);
                }
                c.rotate(10);
            }
            ring(c,49,filigree,.75f);
            ring(c,51,filigree,.75f);
        }
        if (!roman) {
            for (int i = 0; i < 12; i++) {
                double theta = Math.PI * i / 6;
                c.save();
                c.translate((float) Math.sin(theta) * 105, -(float) Math.cos(theta) * 105);
                disk(c, 21, paper);
                ring(c, 21, modern ? filigree : ink, .85f);
                ring(c, 19.5f, filigree, .5f);
                c.restore();
            }
        }
        // The entire plate, including each numeral's medallion, is decoration. Fade
        // it in place once so overlapping rings have the same opacity as the paper.
        // On opaque plates keep the original drawing order, also used by the editors.
        if (alpha < 255) {
            c.drawColor(alpha << 24, PorterDuff.Mode.DST_IN);
            paintTicks(c);
        }
        p.setTypeface(Typeface.create(roman || !modern ? "serif" : "sans-serif-medium",
                !roman && !modern ? Typeface.BOLD : Typeface.NORMAL));
        p.setTextAlign(Paint.Align.CENTER);
        for(int i=0;i<12;i++) {
            double theta = Math.PI*i/6;
            float radius = roman ? 107 : 105;
            float x=(float)Math.sin(theta)*radius, y=-(float)Math.cos(theta)*radius;
            solid(ink);
            p.setTextSize(roman?24:27);
            float max = roman?43:33;
            float width = p.measureText(numerals[i]);
            if(width>max) p.setTextSize(p.getTextSize()*max/width);
            float baseline = y - (p.ascent() + p.descent()) / 2;
            if (alpha < 255) {
                // A contrasting hairline only under the glyph edge keeps thin serifs
                // legible on a wallpaper close to the ink colour.
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.6f);
                p.setColor(ColorUtils.setAlphaComponent(paper, 255 - alpha));
                c.drawText(numerals[i], x, baseline, p);
                solid(ink);
            }
            c.drawText(numerals[i], x, baseline, p);
        }
    }

    private void paintTicks(Canvas c) {
        for(int i=0;i<60;i++) {
            boolean hour = i%5==0;
            solid(ink);
            if (roman && hour) {
                c.drawCircle(0,-132,2.4f,p);
                solid(metal);
                c.drawCircle(-.45f,-132.6f,1.15f,p);
            } else {
                p.setStrokeWidth(hour?2.45f:1.15f);
                c.drawLine(0,-134,0,hour?-127:-130,p);
            }
            c.rotate(6);
        }
    }

    private void selectedHour(Canvas c, float angle, boolean active) {
        c.save();
        c.rotate(angle);
        // Keep the numeral upright. A sector leaves room for the wider Roman lettering.
        int outline = active ? accent : mix(paper,ink,.55f);
        float stroke = active ? 2.4f : 1.6f;
        solid(ColorUtils.setAlphaComponent(outline, active ? (modern ? 46 : 36) : 26));
        if (roman) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(38);
            c.drawArc(-106,-106,106,106,-104,28,false,p);
            solid(outline);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            c.drawArc(-124,-124,124,124,-103,26,false,p);
        } else {
            c.translate(0,-105);
            c.drawCircle(0,0,20,p);
            ring(c,20,outline,stroke);
        }
        c.restore();
    }

    private void needle(Canvas c,float angle,float length,boolean active,boolean hour) {
        c.save();
        c.rotate(angle);
        int color = active ? accent : ink;
        float width = hour ? 3f : 2f;
        // Narrow arrowhead and an open counterweight, inspired by a mechanical clock.
        hand.rewind();
        hand.moveTo(0,-length);
        hand.lineTo(-width*1.6f,-length+14);
        hand.lineTo(-width*.65f,-length+13);
        hand.lineTo(-width,10);
        hand.lineTo(width,10);
        hand.lineTo(width*.65f,-length+13);
        hand.lineTo(width*1.6f,-length+14);
        hand.close();
        if (dark) {
            // A recessed edge separates light hands from the bright numerals they pass over.
            solid(paper);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.4f);
            c.drawPath(hand, p);
        }
        solid(color);
        c.drawPath(hand,p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        c.drawCircle(0,16,6,p);
        if (roman || !modern) {
            solid(color);
            c.drawCircle(0,-length*.63f,hour ? 8 : 6,p);
            solid(paper);
            c.drawCircle(0,-length*.63f,hour ? 4.7f : 3.25f,p);
        }
        c.restore();
    }

    /** Static art only. Widget hosts provide live hands instead of the editor selection. */
    Bitmap plate(int size) { return plate(size, 255); }

    Bitmap plate(int size, int alpha) {
        if (plate == null || plate.getWidth() != size || plateAlpha != alpha) {
            plateAlpha = alpha;
            plate=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
            Canvas layer=new Canvas(plate);
            layer.scale(size/300f,size/300f);
            layer.translate(150,150);
            paintPlate(layer, alpha);
        }
        return plate;
    }

    /** A duration has no selected marker. Reduce each hand before converting to float. */
    void drawDuration(Canvas canvas, int size, long millis) {
        canvas.drawBitmap(plate(size), 0, 0, null);
        canvas.save();
        canvas.scale(size / 300f, size / 300f);
        canvas.translate(150, 150);
        needle(canvas, (float) ((millis % 43_200_000L) / 120_000.0), 83, false, true);
        needle(canvas, (millis % 3_600_000L) / 10_000f, 125, false, false);
        canvas.rotate((millis % 60_000L) * .006f);
        // Keep the seconds hand visible even when all three hands coincide.
        solid(paper);
        p.setStrokeWidth(3.2f);
        canvas.drawLine(0, -134, 0, 24, p);
        solid(accent);
        p.setStrokeWidth(1.7f);
        canvas.drawLine(0, -134, 0, 24, p);
        canvas.drawCircle(0, 24, 3.5f, p);
        disk(canvas, 9, ink);
        disk(canvas, 6, metal);
        disk(canvas, 3, paper);
        canvas.restore();
    }

    void draw(Canvas canvas, int size, int time, boolean minutes, float fraction) {
        if(size<=0) return;
        canvas.drawBitmap(plate(size),0,0,null);
        canvas.save();
        canvas.scale(size/300f,size/300f);
        canvas.translate(150,150);
        float h=(time%720+fraction)*.5f, m=(time%60+fraction)*6;
        float selected=(time/60%12)*30;
        selectedHour(canvas,selected,!minutes);
        canvas.save();
        canvas.rotate(minutes?m:selected);
        solid(paper);
        canvas.drawCircle(0,-132,6.6f,p);
        solid(accent);
        canvas.drawCircle(0,-132,5.3f,p);
        canvas.restore();
        if(minutes) {
            needle(canvas,h,83,false,true);
            needle(canvas,m,125,true,false);
        } else {
            needle(canvas,m,125,false,false);
            needle(canvas,h,83,true,true);
        }
        disk(canvas,9,ink);
        disk(canvas,6,metal);
        disk(canvas,3,paper);
        canvas.restore();
    }
}
