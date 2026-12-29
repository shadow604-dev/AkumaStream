package com.miku.flix.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Icônes vectorielles stylisées dessinées programmatiquement (style Lucide / Material Rounded).
 */
public final class UiIcons {

    private UiIcons() {}

    public static void setLeftIcon(TextView tv, String iconName, int sizeDp, int color) {
        if (tv == null) return;
        Drawable d = get(tv.getContext(), iconName, sizeDp, color);
        tv.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null);
        tv.setCompoundDrawablePadding(UiStyles.dp(tv.getContext(), 8));
    }

    public static ImageView makeIconView(Context ctx, String iconName, int sizeDp, int color) {
        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(get(ctx, iconName, sizeDp, color));
        return iv;
    }

    public static Drawable get(Context ctx, String name, int sizeDp, int color) {
        int px = Math.max(12, UiStyles.dp(ctx, sizeDp));
        Bitmap bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float s = px / 24f;
        c.save();
        c.scale(s, s);

        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2.1f);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setColor(color);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(color);

        switch (name) {
            case "brand": {
                Paint grad = new Paint(Paint.ANTI_ALIAS_FLAG);
                grad.setShader(new LinearGradient(0, 0, 24, 24,
                        UiStyles.COLOR_PURPLE, UiStyles.COLOR_PINK, Shader.TileMode.CLAMP));
                c.drawRoundRect(new RectF(1.5f, 1.5f, 22.5f, 22.5f), 6.5f, 6.5f, grad);

                Paint playP = new Paint(Paint.ANTI_ALIAS_FLAG);
                playP.setStyle(Paint.Style.FILL);
                playP.setColor(UiStyles.COLOR_ON_YELLOW);
                Path p = new Path();
                p.moveTo(9.2f, 7.2f);
                p.lineTo(17.4f, 12f);
                p.lineTo(9.2f, 16.8f);
                p.close();
                c.drawPath(p, playP);
                break;
            }
            case "library": {
                c.drawRoundRect(new RectF(3.5f, 3.5f, 10.5f, 10.5f), 2f, 2f, stroke);
                c.drawRoundRect(new RectF(13.5f, 3.5f, 20.5f, 10.5f), 2f, 2f, stroke);
                c.drawRoundRect(new RectF(3.5f, 13.5f, 10.5f, 20.5f), 2f, 2f, stroke);
                c.drawRoundRect(new RectF(13.5f, 13.5f, 20.5f, 20.5f), 2f, 2f, stroke);
                break;
            }
            case "search": {
                c.drawCircle(10.5f, 10.5f, 6.5f, stroke);
                c.drawLine(15.5f, 15.5f, 20.5f, 20.5f, stroke);
                break;
            }
            case "download": {
                c.drawLine(12f, 3.5f, 12f, 15.5f, stroke);
                Path arr = new Path();
                arr.moveTo(7.2f, 11f);
                arr.lineTo(12f, 15.8f);
                arr.lineTo(16.8f, 11f);
                c.drawPath(arr, stroke);
                Path tray = new Path();
                tray.moveTo(4f, 16.5f);
                tray.lineTo(4f, 19.5f);
                tray.lineTo(20f, 19.5f);
                tray.lineTo(20f, 16.5f);
                c.drawPath(tray, stroke);
                break;
            }
            case "settings": {
                c.drawCircle(12f, 12f, 3.2f, stroke);
                for (int i = 0; i < 8; i++) {
                    double ang = Math.toRadians(i * 45.0);
                    float x1 = 12f + (float) (Math.cos(ang) * 6.2f);
                    float y1 = 12f + (float) (Math.sin(ang) * 6.2f);
                    float x2 = 12f + (float) (Math.cos(ang) * 8.8f);
                    float y2 = 12f + (float) (Math.sin(ang) * 8.8f);
                    c.drawLine(x1, y1, x2, y2, stroke);
                }
                c.drawCircle(12f, 12f, 6.4f, stroke);
                break;
            }
            case "play": {
                Path p = new Path();
                p.moveTo(7f, 5.2f);
                p.lineTo(19f, 12f);
                p.lineTo(7f, 18.8f);
                p.close();
                c.drawPath(p, fill);
                break;
            }
            case "star_filled": {
                Path p = starPath();
                c.drawPath(p, fill);
                break;
            }
            case "star_outline": {
                Path p = starPath();
                c.drawPath(p, stroke);
                break;
            }
            case "check": {
                c.drawCircle(12f, 12f, 8.5f, stroke);
                Path p = new Path();
                p.moveTo(8.5f, 12.2f);
                p.lineTo(11f, 14.8f);
                p.lineTo(16f, 9.4f);
                c.drawPath(p, stroke);
                break;
            }
            case "trash": {
                c.drawLine(4.5f, 6.5f, 19.5f, 6.5f, stroke);
                c.drawLine(9.5f, 4f, 14.5f, 4f, stroke);
                Path bin = new Path();
                bin.moveTo(6.5f, 6.5f);
                bin.lineTo(7.5f, 20f);
                bin.lineTo(16.5f, 20f);
                bin.lineTo(17.5f, 6.5f);
                c.drawPath(bin, stroke);
                c.drawLine(10.2f, 10f, 10.2f, 16.5f, stroke);
                c.drawLine(13.8f, 10f, 13.8f, 16.5f, stroke);
                break;
            }
            case "quality": {
                c.drawRoundRect(new RectF(3f, 5f, 21f, 19f), 3f, 3f, stroke);
                Path p = new Path();
                p.moveTo(10f, 9f);
                p.lineTo(15.5f, 12f);
                p.lineTo(10f, 15f);
                p.close();
                c.drawPath(p, fill);
                break;
            }
            case "palette": {
                c.drawCircle(12f, 12f, 8.5f, stroke);
                c.drawCircle(8.5f, 10f, 1.3f, fill);
                c.drawCircle(12f, 7.8f, 1.3f, fill);
                c.drawCircle(15.5f, 10f, 1.3f, fill);
                c.drawCircle(14.5f, 14.8f, 1.8f, fill);
                break;
            }
            case "storage": {
                c.drawRoundRect(new RectF(6.5f, 2.8f, 17.5f, 21.2f), 2.5f, 2.5f, stroke);
                c.drawCircle(12f, 17.8f, 1.1f, fill);
                c.drawLine(10f, 5.5f, 14f, 5.5f, stroke);
                break;
            }
            case "sliders": {
                c.drawLine(4f, 7f, 20f, 7f, stroke);
                c.drawLine(4f, 12f, 20f, 12f, stroke);
                c.drawLine(4f, 17f, 20f, 17f, stroke);
                c.drawCircle(9f, 7f, 2.1f, fill);
                c.drawCircle(15f, 12f, 2.1f, fill);
                c.drawCircle(10f, 17f, 2.1f, fill);
                break;
            }
            case "discord": {
                c.drawRoundRect(new RectF(3.5f, 6.5f, 20.5f, 17.5f), 4f, 4f, stroke);
                c.drawCircle(9f, 12f, 1.6f, fill);
                c.drawCircle(15f, 12f, 1.6f, fill);
                break;
            }
            case "logout": {
                Path door = new Path();
                door.moveTo(10f, 4.5f);
                door.lineTo(5f, 4.5f);
                door.lineTo(5f, 19.5f);
                door.lineTo(10f, 19.5f);
                c.drawPath(door, stroke);
                c.drawLine(10f, 12f, 19.5f, 12f, stroke);
                Path arr = new Path();
                arr.moveTo(16f, 8.5f);
                arr.lineTo(19.5f, 12f);
                arr.lineTo(16f, 15.5f);
                c.drawPath(arr, stroke);
                break;
            }
            case "globe": {
                c.drawCircle(12f, 12f, 8.5f, stroke);
                c.drawLine(3.5f, 12f, 20.5f, 12f, stroke);
                c.drawOval(new RectF(8.2f, 3.5f, 15.8f, 20.5f), stroke);
                break;
            }
            case "fire": {
                Path bolt = new Path();
                bolt.moveTo(13.2f, 3f);
                bolt.lineTo(6f, 13.2f);
                bolt.lineTo(11.5f, 13.2f);
                bolt.lineTo(10.5f, 21f);
                bolt.lineTo(18f, 10.8f);
                bolt.lineTo(12.5f, 10.8f);
                bolt.close();
                c.drawPath(bolt, fill);
                break;
            }
            case "refresh": {
                RectF r = new RectF(4.5f, 4.5f, 19.5f, 19.5f);
                c.drawArc(r, -60f, 280f, false, stroke);
                Path arr = new Path();
                arr.moveTo(16f, 4.5f);
                arr.lineTo(19.2f, 7.2f);
                arr.lineTo(15.5f, 9f);
                c.drawPath(arr, stroke);
                break;
            }
            case "import": {
                c.drawLine(12f, 3.5f, 12f, 14.5f, stroke);
                Path arr = new Path();
                arr.moveTo(8f, 10.5f);
                arr.lineTo(12f, 14.8f);
                arr.lineTo(16f, 10.5f);
                c.drawPath(arr, stroke);
                c.drawRoundRect(new RectF(4f, 16.5f, 20f, 20.5f), 1.5f, 1.5f, stroke);
                break;
            }
        }

        c.restore();
        return new BitmapDrawable(ctx.getResources(), bmp);
    }

    private static Path starPath() {
        Path p = new Path();
        double cx = 12, cy = 12, outer = 9.0, inner = 4.2;
        for (int i = 0; i < 10; i++) {
            double r = (i % 2 == 0) ? outer : inner;
            double ang = Math.toRadians(-90 + i * 36);
            float x = (float) (cx + Math.cos(ang) * r);
            float y = (float) (cy + Math.sin(ang) * r);
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        p.close();
        return p;
    }
}
