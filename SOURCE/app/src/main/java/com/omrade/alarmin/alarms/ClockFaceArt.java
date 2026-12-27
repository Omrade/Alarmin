package com.omrade.alarmin.alarms;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import androidx.core.graphics.ColorUtils;
import java.text.NumberFormat;
import java.util.Locale;

/** Dial artwork in design units. Only the hands and selected tick move during a gesture. */
final class ClockFaceArt {
    private static final String[] ROMAN = {"XII","I","II","III","IV","V","VI","VII","VIII","IX","X","XI"};
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path hand = new Path();
    private final boolean roman, modern;
    private final int paper, ink, metal, accent;
    private final String[] numerals = new String[12];
    private Bitmap plate;

    ClockFaceArt(Locale locale, boolean roman, boolean modern, int paper, int ink, int metal, int accent) {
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

    private void paintPlate(Canvas c) {
        int dark = mix(metal, Color.BLACK, .62f);
        int light = mix(metal, Color.WHITE, .67f);
        solid(metal);
        p.setShader(new SweepGradient(0,0, new int[] {metal,light,dark,metal,light,metal,dark,light,metal},null));
        c.drawCircle(0,0,148,p);
        ring(c,148, dark, 1);
        ring(c,145, light, .65f);
        ring(c,141, dark, 1.5f);
        solid(paper);
        p.setShader(new RadialGradient(0,0,140,
                new int[]{paper,mix(paper,metal,.08f),paper,mix(paper,dark,.24f)},
                new float[]{0,.44f,.92f,1}, Shader.TileMode.CLAMP));
        c.drawCircle(0,0,140,p);
        ring(c,136,mix(ink,paper,.4f),.55f);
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
        int filigree = mix(paper, metal, modern?.42f:.76f);
        int center = mix(paper,metal,roman?.06f:modern?.12f:.25f);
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
        p.setTypeface(Typeface.create(roman || !modern ? "serif" : "sans-serif-medium",
                !roman && !modern ? Typeface.BOLD : Typeface.NORMAL));
        p.setTextAlign(Paint.Align.CENTER);
        for(int i=0;i<12;i++) {
            double theta = Math.PI*i/6;
            float radius = roman ? 107 : 105;
            float x=(float)Math.sin(theta)*radius, y=-(float)Math.cos(theta)*radius;
            if(!roman) {
                c.save();
                c.translate(x,y);
                disk(c,21,paper);
                ring(c,21,modern ? filigree : ink,.85f);
                ring(c,19.5f,filigree,.5f);
                c.restore();
            }
            solid(ink);
            p.setTextSize(roman?24:27);
            float max = roman?43:33;
            float width = p.measureText(numerals[i]);
            if(width>max) p.setTextSize(p.getTextSize()*max/width);
            c.drawText(numerals[i],x,y-(p.ascent()+p.descent())/2,p);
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

    void draw(Canvas canvas, int size, int time, boolean minutes, float fraction) {
        if(size<=0) return;
        if(plate==null || plate.getWidth()!=size) {
            plate=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
            Canvas layer=new Canvas(plate);
            layer.scale(size/300f,size/300f);
            layer.translate(150,150);
            paintPlate(layer);
        }
        canvas.drawBitmap(plate,0,0,null);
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
