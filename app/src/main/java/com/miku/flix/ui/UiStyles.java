package com.miku.flix.ui;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.miku.flix.R;

import java.util.Locale;

public class UiStyles {

    // Thème Bleu foncé & Noir
    public static final int COLOR_BG = Color.parseColor("#05070B");
    public static final int COLOR_BAR = Color.parseColor("#090D16");
    public static final int COLOR_CARD = Color.parseColor("#0D1320");
    public static final int COLOR_ELEVATED = Color.parseColor("#141D30");
    public static final int COLOR_BORDER = Color.parseColor("#1E2B45");
    public static final int COLOR_PURPLE = Color.parseColor("#1D4ED8"); // Bleu foncé principal
    public static final int COLOR_PINK = Color.parseColor("#2563EB");   // Bleu accent
    public static final int COLOR_GOLD_DARK = Color.parseColor("#1E3A8A");
    public static final int COLOR_ON_YELLOW = Color.parseColor("#FFFFFF");
    public static final int COLOR_TEXT = Color.parseColor("#F8FAFC");
    public static final int COLOR_MUTED = Color.parseColor("#94A3B8");

    public static int dp(Context ctx, int dp) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics());
    }

    public static GradientDrawable roundedBg(Context ctx, int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(ctx, radiusDp));
        if (strokeColor != 0) {
            gd.setStroke(dp(ctx, 1), strokeColor);
        }
        return gd;
    }

    public static GradientDrawable gradientButtonBg(Context ctx, int c1, int c2, int radiusDp) {
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        gd.setCornerRadius(dp(ctx, radiusDp));
        return gd;
    }

    public static TextView makeBadge(Context ctx, String text, int bgColor, int textColor) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(11f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(ctx, 8), dp(ctx, 3), dp(ctx, 8), dp(ctx, 3));
        tv.setBackground(roundedBg(ctx, bgColor, 0, 6));
        return tv;
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0) return "0 Mo";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1024.0) {
            return String.format(Locale.FRENCH, "%.2f Go", mb / 1024.0);
        }
        return String.format(Locale.FRENCH, "%.0f Mo", mb);
    }

    public static String formatTimeMs(long ms) {
        long totalSec = Math.max(0, ms / 1000L);
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    /**
     * Modale de chargement avec le sprite samouraï pixel-art centré (Bleu foncé & Noir).
     */
    public static AlertDialog showModernLoadingDialog(Activity activity, String titleText, String subtitleText) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = dp(activity, 22);
        card.setPadding(p, p, p, p);
        GradientDrawable bg = roundedBg(activity, COLOR_CARD, COLOR_PURPLE, 18);
        bg.setStroke(dp(activity, 1), Color.parseColor("#882563EB"));
        card.setBackground(bg);

        ImageView imgSamurai = new ImageView(activity);
        imgSamurai.setImageResource(R.drawable.samurai_blue);
        imgSamurai.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(dp(activity, 112), dp(activity, 112));
        imgLp.bottomMargin = dp(activity, 12);
        card.addView(imgSamurai, imgLp);

        ObjectAnimator floatAnim = ObjectAnimator.ofFloat(imgSamurai, "translationY", -dp(activity, 4), dp(activity, 4));
        floatAnim.setDuration(900L);
        floatAnim.setRepeatCount(ValueAnimator.INFINITE);
        floatAnim.setRepeatMode(ValueAnimator.REVERSE);
        floatAnim.setInterpolator(new AccelerateDecelerateInterpolator());
        floatAnim.start();

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(titleText);
        tvTitle.setTextColor(Color.parseColor("#60A5FA"));
        tvTitle.setTextSize(16f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        card.addView(tvTitle);

        TextView tvSub = new TextView(activity);
        tvSub.setText(subtitleText);
        tvSub.setTextColor(COLOR_MUTED);
        tvSub.setTextSize(12.5f);
        tvSub.setGravity(Gravity.CENTER);
        tvSub.setPadding(0, dp(activity, 6), 0, 0);
        card.addView(tvSub);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(card)
                .setCancelable(false)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        dialog.setOnDismissListener(d -> floatAnim.cancel());
        dialog.show();
        return dialog;
    }
}
