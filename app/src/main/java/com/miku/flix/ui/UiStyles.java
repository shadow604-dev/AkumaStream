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

    // Thème actif (modifiable dynamiquement)
    public static int COLOR_BG = Color.parseColor("#05070B");
    public static int COLOR_BAR = Color.parseColor("#090D16");
    public static int COLOR_CARD = Color.parseColor("#0D1320");
    public static int COLOR_ELEVATED = Color.parseColor("#141D30");
    public static int COLOR_BORDER = Color.parseColor("#1E2B45");
    public static int COLOR_PURPLE = Color.parseColor("#1D4ED8"); // Accent principal
    public static int COLOR_PINK = Color.parseColor("#2563EB");   // Accent secondaire
    public static int COLOR_GOLD_DARK = Color.parseColor("#1E3A8A");
    public static int COLOR_ON_YELLOW = Color.parseColor("#FFFFFF");
    public static int COLOR_TEXT = Color.parseColor("#F8FAFC");
    public static int COLOR_MUTED = Color.parseColor("#94A3B8");

    public static void applyTheme(String themeId) {
        if (themeId == null) themeId = "blue";
        switch (themeId) {
            case "noir_or":
                COLOR_BG = Color.parseColor("#060608");
                COLOR_BAR = Color.parseColor("#0B0B0F");
                COLOR_CARD = Color.parseColor("#121217");
                COLOR_ELEVATED = Color.parseColor("#1B1B22");
                COLOR_BORDER = Color.parseColor("#2E2818");
                COLOR_PURPLE = Color.parseColor("#FACC15"); // Or vif
                COLOR_PINK = Color.parseColor("#EAB308");   // Jaune ambré
                COLOR_GOLD_DARK = Color.parseColor("#A16207");
                COLOR_ON_YELLOW = Color.parseColor("#050505"); // Texte sombre lisible sur or
                COLOR_TEXT = Color.parseColor("#FAF8F5");
                COLOR_MUTED = Color.parseColor("#A1A1AA");
                break;
            case "cyber_violet":
                COLOR_BG = Color.parseColor("#07050E");
                COLOR_BAR = Color.parseColor("#0D091A");
                COLOR_CARD = Color.parseColor("#130E24");
                COLOR_ELEVATED = Color.parseColor("#1C1536");
                COLOR_BORDER = Color.parseColor("#2E2252");
                COLOR_PURPLE = Color.parseColor("#8B5CF6");
                COLOR_PINK = Color.parseColor("#EC4899");
                COLOR_GOLD_DARK = Color.parseColor("#6D28D9");
                COLOR_ON_YELLOW = Color.parseColor("#FFFFFF");
                COLOR_TEXT = Color.parseColor("#F8FAFC");
                COLOR_MUTED = Color.parseColor("#A5B4FC");
                break;
            case "emerald":
                COLOR_BG = Color.parseColor("#040A08");
                COLOR_BAR = Color.parseColor("#08120E");
                COLOR_CARD = Color.parseColor("#0D1B15");
                COLOR_ELEVATED = Color.parseColor("#13281F");
                COLOR_BORDER = Color.parseColor("#1C3D2F");
                COLOR_PURPLE = Color.parseColor("#10B981");
                COLOR_PINK = Color.parseColor("#059669");
                COLOR_GOLD_DARK = Color.parseColor("#047857");
                COLOR_ON_YELLOW = Color.parseColor("#04120B");
                COLOR_TEXT = Color.parseColor("#F2FBF7");
                COLOR_MUTED = Color.parseColor("#86EFAC");
                break;
            case "crimson":
                COLOR_BG = Color.parseColor("#0A0506");
                COLOR_BAR = Color.parseColor("#12090B");
                COLOR_CARD = Color.parseColor("#1A0D10");
                COLOR_ELEVATED = Color.parseColor("#261217");
                COLOR_BORDER = Color.parseColor("#3F1D24");
                COLOR_PURPLE = Color.parseColor("#EF4444");
                COLOR_PINK = Color.parseColor("#DC2626");
                COLOR_GOLD_DARK = Color.parseColor("#991B1B");
                COLOR_ON_YELLOW = Color.parseColor("#FFFFFF");
                COLOR_TEXT = Color.parseColor("#FEF2F2");
                COLOR_MUTED = Color.parseColor("#FCA5A5");
                break;
            case "blue":
            default:
                COLOR_BG = Color.parseColor("#05070B");
                COLOR_BAR = Color.parseColor("#090D16");
                COLOR_CARD = Color.parseColor("#0D1320");
                COLOR_ELEVATED = Color.parseColor("#141D30");
                COLOR_BORDER = Color.parseColor("#1E2B45");
                COLOR_PURPLE = Color.parseColor("#1D4ED8");
                COLOR_PINK = Color.parseColor("#2563EB");
                COLOR_GOLD_DARK = Color.parseColor("#1E3A8A");
                COLOR_ON_YELLOW = Color.parseColor("#FFFFFF");
                COLOR_TEXT = Color.parseColor("#F8FAFC");
                COLOR_MUTED = Color.parseColor("#94A3B8");
                break;
        }
    }

    public static int dp(Context ctx, int dp) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics());
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    public static void applySystemBars(Activity activity) {
        if (activity == null || activity.getWindow() == null) return;
        try {
            android.view.Window w = activity.getWindow();
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(COLOR_BAR);
            w.setNavigationBarColor(COLOR_BAR);
        } catch (Exception ignored) {
        }
    }

    public static GradientDrawable posterScrimBg() {
        return new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.parseColor("#5505070B"), Color.parseColor("#EB05070B")}
        );
    }

    public static void startShimmer(View v) {
        android.animation.ObjectAnimator anim = android.animation.ObjectAnimator.ofFloat(v, "alpha", 0.35f, 0.85f);
        anim.setDuration(750);
        anim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        anim.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        anim.start();
    }

    public static final Typeface FONT_REGULAR = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
    public static final Typeface FONT_BOLD = Typeface.create("sans-serif-condensed", Typeface.BOLD);

    public static void applyFont(View root) {
        if (root == null) return;
        if (root instanceof TextView) {
            TextView tv = (TextView) root;
            Typeface cur = tv.getTypeface();
            boolean isBold = cur != null && cur.isBold();
            tv.setTypeface(isBold ? FONT_BOLD : FONT_REGULAR);
        } else if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                applyFont(vg.getChildAt(i));
            }
        }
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
