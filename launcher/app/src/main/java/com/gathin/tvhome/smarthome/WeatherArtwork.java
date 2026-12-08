package com.gathin.tvhome.smarthome;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Picture;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** Filled, softly coloured weather art for the TV header. Recorded once; no animation or downloads. */
final class WeatherArtwork extends Drawable {
    private final Picture artwork = new Picture();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int opacity = 255;

    WeatherArtwork(WeatherInfo.Kind kind) {
        Canvas canvas = artwork.beginRecording(64, 64);
        switch (kind) {
            case SUN: sun(canvas, 32, 32, 1); break;
            case MOON: moon(canvas, 0, 0, 1); break;
            case PARTLY:
                sun(canvas, 43, 21, .68f); cloud(canvas, 0, 9, 1, false); break;
            case PARTLY_NIGHT:
                moon(canvas, 18, -6, .75f); cloud(canvas, 0, 9, 1, false); break;
            case CLOUD:
                cloud(canvas, -1, -3, .92f, true); cloud(canvas, 6, 9, .92f, false); break;
            case FOG:
                cloud(canvas, 0, -3, 1, false);
                stroke(0xFFB5CADB, 3.5f);
                canvas.drawLine(13, 48, 49, 48, paint);
                canvas.drawLine(19, 56, 55, 56, paint); break;
            case WIND: wind(canvas); break;
            case EXCEPTIONAL:
                wind(canvas);
                fill(0xFFFFCF7D); canvas.drawCircle(49, 47, 8, paint);
                stroke(0xFF765724, 2.5f); canvas.drawLine(49, 42, 49, 47, paint);
                fill(0xFF765724); canvas.drawCircle(49, 51, 1.4f, paint); break;
            default:
                cloud(canvas, 0, -6, 1, false);
                if (kind == WeatherInfo.Kind.THUNDER || kind == WeatherInfo.Kind.THUNDER_RAIN) {
                    Path bolt = new Path();
                    bolt.moveTo(34, 34); bolt.lineTo(24, 49); bolt.lineTo(33, 49);
                    bolt.lineTo(29, 62); bolt.lineTo(46, 43); bolt.lineTo(36, 43);
                    bolt.lineTo(42, 34); bolt.close();
                    gradient(34, 62, 0xFFFFE997, 0xFFFFBA42); canvas.drawPath(bolt, paint);
                    if (kind == WeatherInfo.Kind.THUNDER_RAIN) drops(canvas, true);
                } else if (kind == WeatherInfo.Kind.SNOW) {
                    snowflake(canvas, 22, 52); snowflake(canvas, 44, 52);
                } else if (kind == WeatherInfo.Kind.SLEET) {
                    drops(canvas, true); snowflake(canvas, 43, 52);
                } else if (kind == WeatherInfo.Kind.HAIL) {
                    gradient(44, 61, 0xFFDCEFFF, 0xFF8CBEEA);
                    for (int i = 0; i < 3; i++) canvas.drawCircle(20 + i * 12, 49 + (i % 2) * 7, 3.3f, paint);
                } else drops(canvas, kind != WeatherInfo.Kind.POURING);
        }
        artwork.endRecording();
    }

    private void sun(Canvas canvas, float x, float y, float scale) {
        canvas.save(); canvas.translate(x, y); canvas.scale(scale, scale);
        stroke(0xFFFFD076, 3.6f);
        for (int i = 0; i < 8; i++) {
            canvas.save(); canvas.rotate(i * 45);
            canvas.drawLine(0, -19, 0, -24, paint); canvas.restore();
        }
        gradient(-14, 14, 0xFFFFE7A8, 0xFFFFBF55);
        canvas.drawCircle(0, 0, 13.5f, paint);
        canvas.restore();
    }

    private void moon(Canvas canvas, float x, float y, float scale) {
        canvas.save(); canvas.translate(x, y); canvas.scale(scale, scale);
        Path moon = new Path(), cutout = new Path();
        moon.addCircle(29, 33, 21, Path.Direction.CW);
        cutout.addCircle(39, 23, 21, Path.Direction.CW);
        moon.op(cutout, Path.Op.DIFFERENCE);
        gradient(10, 55, 0xFFD4D9FF, 0xFF94A9F1); canvas.drawPath(moon, paint);
        star(canvas, 48, 14, 5, 0xFFE0E7FF);
        star(canvas, 54, 31, 3.3f, 0xFFBBCBFF);
        canvas.restore();
    }

    private void cloud(Canvas canvas, float x, float y, float scale, boolean back) {
        canvas.save(); canvas.translate(x, y); canvas.scale(scale, scale);
        Path cloud = new Path();
        cloud.addCircle(20, 32, 11, Path.Direction.CW);
        cloud.addCircle(33, 25, 14, Path.Direction.CW);
        cloud.addCircle(48, 33, 10, Path.Direction.CW);
        cloud.addRoundRect(new RectF(10, 30, 58, 44), 7, 7, Path.Direction.CW);
        gradient(11, 45, back ? 0xFFB7C9D9 : 0xFFFAFCFF, back ? 0xFF8FAABD : 0xFFC9DCEB);
        canvas.drawPath(cloud, paint); canvas.restore();
    }

    private void drops(Canvas canvas, boolean sparse) {
        stroke(0xFF86C6F2, 4);
        if (sparse) {
            canvas.drawLine(21, 43, 17, 51, paint);
            canvas.drawLine(38, 48, 34, 57, paint);
            canvas.drawLine(51, 42, 47, 50, paint);
        } else {
            for (int i = 0; i < 5; i++) canvas.drawLine(17 + i * 9, 43 + (i % 2) * 5,
                    12 + i * 9, 54 + (i % 2) * 5, paint);
        }
    }

    private void snowflake(Canvas canvas, float x, float y) {
        stroke(0xFFB7E0FF, 2.6f);
        canvas.save(); canvas.translate(x, y);
        for (int i = 0; i < 3; i++) {
            canvas.drawLine(-6, 0, 6, 0, paint); canvas.rotate(60);
        }
        canvas.restore();
    }

    private void wind(Canvas canvas) {
        stroke(0xFFBED9EE, 4);
        Path upper = new Path(); upper.moveTo(9, 24); upper.lineTo(42, 24);
        upper.cubicTo(58, 24, 54, 9, 44, 13); canvas.drawPath(upper, paint);
        Path middle = new Path(); middle.moveTo(7, 34); middle.lineTo(49, 34);
        middle.cubicTo(62, 34, 59, 49, 49, 46); canvas.drawPath(middle, paint);
        canvas.drawLine(16, 45, 37, 45, paint);
    }

    private void star(Canvas canvas, float x, float y, float r, int color) {
        Path star = new Path(); star.moveTo(x, y - r); star.lineTo(x + r * .3f, y - r * .3f);
        star.lineTo(x + r, y); star.lineTo(x + r * .3f, y + r * .3f);
        star.lineTo(x, y + r); star.lineTo(x - r * .3f, y + r * .3f);
        star.lineTo(x - r, y); star.lineTo(x - r * .3f, y - r * .3f); star.close();
        fill(color); canvas.drawPath(star, paint);
    }

    private void fill(int color) {
        paint.setShader(null); paint.setStyle(Paint.Style.FILL); paint.setColor(color);
    }
    private void stroke(int color, float width) {
        fill(color); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
    }
    private void gradient(float y1, float y2, int top, int bottom) {
        fill(top); paint.setShader(new LinearGradient(0, y1, 0, y2, top, bottom, Shader.TileMode.CLAMP));
    }

    @Override public void draw(Canvas canvas) {
        int save = canvas.save();
        canvas.translate(getBounds().left, getBounds().top);
        canvas.scale(getBounds().width() / 64f, getBounds().height() / 64f);
        if (opacity < 255) canvas.saveLayerAlpha(0, 0, 64, 64, opacity);
        canvas.drawPicture(artwork);
        canvas.restoreToCount(save);
    }
    @Override public void setAlpha(int alpha) { opacity = Math.max(0, Math.min(255, alpha)); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { /* Artwork intentionally keeps its own colours. */ }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public int getIntrinsicWidth() { return 64; }
    @Override public int getIntrinsicHeight() { return 64; }
}
