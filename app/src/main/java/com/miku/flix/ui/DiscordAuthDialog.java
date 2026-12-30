package com.miku.flix.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.miku.flix.data.LibraryRepository;
import com.miku.flix.data.ProgressSyncManager;

import org.json.JSONObject;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class DiscordAuthDialog {

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build();

    private static Dialog activeDialog;
    private static Runnable activeCallback;

    public static void ensureLoggedIn(Activity activity, Runnable onAuthenticated) {
        LibraryRepository repo = LibraryRepository.get(activity);
        if (repo.isLoggedIn()) {
            if (onAuthenticated != null) onAuthenticated.run();
            return;
        }
        showLoginRequired(activity, onAuthenticated);
    }

    public static void showLoginRequired(Activity activity, Runnable onAuthenticated) {
        FrameLayout root = new FrameLayout(activity);
        GradientDrawable bgGrad = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{UiStyles.withAlpha(UiStyles.COLOR_PURPLE, 0x30), UiStyles.COLOR_BG, UiStyles.COLOR_BG}
        );
        root.setBackground(bgGrad);

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        int padH = UiStyles.dp(activity, 24);
        content.setPadding(padH, UiStyles.dp(activity, 48), padH, UiStyles.dp(activity, 32));

        // Espace souple haut
        content.addView(new View(activity), new LinearLayout.LayoutParams(1, 0, 1f));

        // Logo entouré d'un halo aux couleurs du thème
        FrameLayout logoHalo = new FrameLayout(activity);
        GradientDrawable haloBg = new GradientDrawable();
        haloBg.setShape(GradientDrawable.OVAL);
        haloBg.setColor(UiStyles.withAlpha(UiStyles.COLOR_PURPLE, 0x22));
        haloBg.setStroke(UiStyles.dp(activity, 2), UiStyles.COLOR_PURPLE);
        logoHalo.setBackground(haloBg);

        ImageView logoImg = new ImageView(activity);
        logoImg.setImageResource(com.miku.flix.R.mipmap.ic_launcher_round);
        logoImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        logoHalo.addView(logoImg, new FrameLayout.LayoutParams(UiStyles.dp(activity, 88), UiStyles.dp(activity, 88), Gravity.CENTER));
        content.addView(logoHalo, new LinearLayout.LayoutParams(UiStyles.dp(activity, 108), UiStyles.dp(activity, 108)));

        TextView appTitle = new TextView(activity);
        appTitle.setText("AKUMASTREAM");
        appTitle.setTextColor(UiStyles.COLOR_TEXT);
        appTitle.setTextSize(26f);
        appTitle.setTypeface(UiStyles.FONT_BOLD);
        appTitle.setLetterSpacing(0.14f);
        appTitle.setGravity(Gravity.CENTER);
        appTitle.setPadding(0, UiStyles.dp(activity, 18), 0, UiStyles.dp(activity, 6));
        UiStyles.attachShineSweep(appTitle, UiStyles.COLOR_TEXT);
        content.addView(appTitle);

        TextView subBadge = UiStyles.makeBadge(activity, "STREAMING & HORS-LIGNE",
                UiStyles.withAlpha(UiStyles.COLOR_PURPLE, 0x2E), UiStyles.COLOR_PURPLE);
        content.addView(subBadge);

        TextView desc = new TextView(activity);
        desc.setText("Connecte ton compte Discord pour débloquer l'application et synchroniser ton profil.");
        desc.setTextColor(UiStyles.COLOR_MUTED);
        desc.setTextSize(14f);
        desc.setGravity(Gravity.CENTER);
        desc.setPadding(UiStyles.dp(activity, 8), UiStyles.dp(activity, 16), UiStyles.dp(activity, 8), UiStyles.dp(activity, 24));
        content.addView(desc);

        // Carte des avantages
        LinearLayout perksCard = new LinearLayout(activity);
        perksCard.setOrientation(LinearLayout.VERTICAL);
        int cp = UiStyles.dp(activity, 18);
        perksCard.setPadding(cp, cp, cp, cp);
        perksCard.setBackground(UiStyles.roundedBg(activity, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 18));

        addPerkRow(activity, perksCard, "star_filled", Color.parseColor("#FACC15"),
                "Watchlist synchronisée", "Retrouve tes animés favoris sur tous tes appareils.");
        addPerkRow(activity, perksCard, "check", Color.parseColor("#4ADE80"),
                "Progression & déjà vus", "Reprends chaque épisode exactement où tu t'es arrêté.");
        addPerkRow(activity, perksCard, "download", UiStyles.COLOR_PURPLE,
                "Téléchargement hors-ligne", "Regarde tes séries en 1080p même sans connexion.");

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = UiStyles.dp(activity, 24);
        content.addView(perksCard, cardLp);

        // Espace souple bas
        content.addView(new View(activity), new LinearLayout.LayoutParams(1, 0, 1f));

        TextView tvStatus = new TextView(activity);
        tvStatus.setTextColor(Color.parseColor("#93C5FD"));
        tvStatus.setTextSize(13f);
        tvStatus.setGravity(Gravity.CENTER);
        tvStatus.setPadding(0, 0, 0, UiStyles.dp(activity, 12));
        tvStatus.setVisibility(View.GONE);
        content.addView(tvStatus);

        TextView btnLogin = new TextView(activity);
        btnLogin.setText("Se connecter avec Discord");
        UiIcons.setLeftIcon(btnLogin, "discord", 22, Color.WHITE);
        btnLogin.setTextColor(Color.WHITE);
        btnLogin.setTextSize(16f);
        btnLogin.setTypeface(UiStyles.FONT_BOLD);
        btnLogin.setGravity(Gravity.CENTER);
        btnLogin.setPadding(UiStyles.dp(activity, 20), UiStyles.dp(activity, 16), UiStyles.dp(activity, 20), UiStyles.dp(activity, 16));
        btnLogin.setBackground(UiStyles.gradientButtonBg(activity, Color.parseColor("#5865F2"), Color.parseColor("#4752C4"), 14));
        content.addView(btnLogin, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView foot = new TextView(activity);
        foot.setText("Authentification sécurisée via Discord OAuth2");
        foot.setTextColor(UiStyles.COLOR_MUTED);
        foot.setTextSize(11.5f);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, UiStyles.dp(activity, 12), 0, 0);
        content.addView(foot);

        scroll.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        UiStyles.applyFont(root);

        Dialog dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(root);
        dlg.setCancelable(false);
        if (dlg.getWindow() != null) {
            Window w = dlg.getWindow();
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(UiStyles.COLOR_BG));
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(UiStyles.COLOR_BG);
            w.setNavigationBarColor(UiStyles.COLOR_BG);
        }

        final AtomicBoolean polling = new AtomicBoolean(false);
        activeDialog = dlg;
        activeCallback = onAuthenticated;
        dlg.setOnDismissListener(d -> {
            polling.set(false);
            if (activeDialog == dlg) {
                activeDialog = null;
                activeCallback = null;
            }
        });

        btnLogin.setOnClickListener(v -> {
            String base = LibraryRepository.get(activity).getServerUrl();
            if (base.isEmpty()) {
                Toast.makeText(activity, "Serveur non configuré.", Toast.LENGTH_LONG).show();
                return;
            }
            btnLogin.setEnabled(false);
            tvStatus.setVisibility(android.view.View.VISIBLE);
            tvStatus.setText("⏳ Ouverture de Discord...");
            polling.set(true);

            new Thread(() -> {
                try {
                    Request startReq = new Request.Builder()
                            .url(base + "/api/mikuflix/auth/discord/start")
                            .get()
                            .build();
                    String state;
                    String authUrl;
                    try (Response r = HTTP.newCall(startReq).execute()) {
                        if (!r.isSuccessful() || r.body() == null) {
                            throw new Exception("Serveur HTTP " + r.code());
                        }
                        JSONObject obj = new JSONObject(r.body().string());
                        if (!obj.optBoolean("ok")) throw new Exception(obj.optString("error", "Erreur serveur"));
                        state = obj.getString("state");
                        authUrl = obj.getString("auth_url");
                    }

                    activity.runOnUiThread(() -> {
                        tvStatus.setText("🌐 Valide la connexion dans ton navigateur puis reviens ici...");
                        try {
                            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)));
                        } catch (Exception ex) {
                            Toast.makeText(activity, "Impossible d'ouvrir le navigateur : " + ex.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });

                    long deadline = System.currentTimeMillis() + 180_000L;
                    while (polling.get() && System.currentTimeMillis() < deadline) {
                        Thread.sleep(1500);
                        if (!polling.get() || activity.isFinishing() || activity.isDestroyed()) return;
                        Request pollReq = new Request.Builder()
                                .url(base + "/api/mikuflix/auth/poll?state=" + Uri.encode(state))
                                .get()
                                .build();
                        try (Response pr = HTTP.newCall(pollReq).execute()) {
                            if (pr.isSuccessful() && pr.body() != null) {
                                JSONObject pj = new JSONObject(pr.body().string());
                                String st = pj.optString("status", "pending");
                                if ("ok".equals(st)) {
                                    String tok = pj.getString("token");
                                    JSONObject user = pj.optJSONObject("user");
                                    String uid = user != null ? user.optString("id", "") : "";
                                    String uname = user != null ? user.optString("username", "Discord") : "Discord";
                                    String av = user != null ? user.optString("avatar_url", "") : "";
                                    LibraryRepository.get(activity).setAuthUser(tok, uid, uname, av);
                                    polling.set(false);
                                    activity.runOnUiThread(() -> {
                                        if (dlg.isShowing()) dlg.dismiss();
                                        Toast.makeText(activity, "✅ Connecté : " + uname, Toast.LENGTH_SHORT).show();
                                        ProgressSyncManager.syncInBackground(activity, onAuthenticated);
                                        if (onAuthenticated != null) onAuthenticated.run();
                                    });
                                    return;
                                } else if ("error".equals(st) || "expired".equals(st)) {
                                    throw new Exception(pj.optString("error", "Session expirée"));
                                }
                            }
                        }
                    }
                    throw new Exception("Délai expiré");
                } catch (Exception e) {
                    polling.set(false);
                    activity.runOnUiThread(() -> {
                        btnLogin.setEnabled(true);
                        tvStatus.setText("❌ " + e.getMessage() + " — Réessaie.");
                    });
                }
            }, "DiscordOAuthPoll").start();
        });

        dlg.show();
    }

    public static void handleAuthDeepLink(Activity activity, Uri data) {
        if (data == null || !"akumastream".equals(data.getScheme()) || !"auth".equals(data.getHost())) return;
        String tok = data.getQueryParameter("token");
        if (tok == null || tok.isEmpty()) return;
        String uid = data.getQueryParameter("uid");
        String uname = data.getQueryParameter("uname");
        String av = data.getQueryParameter("av");
        LibraryRepository.get(activity).setAuthUser(tok, uid != null ? uid : "", uname != null ? uname : "Discord", av != null ? av : "");
        Dialog d = activeDialog;
        Runnable cb = activeCallback;
        activeDialog = null;
        activeCallback = null;
        activity.runOnUiThread(() -> {
            if (d != null && d.isShowing()) {
                try {
                    d.dismiss();
                } catch (Exception ignored) {
                }
            }
            Toast.makeText(activity, "✅ Connecté : " + (uname != null ? uname : "Discord"), Toast.LENGTH_SHORT).show();
            ProgressSyncManager.syncInBackground(activity, cb);
            if (cb != null) cb.run();
        });
    }

    private static void addPerkRow(Activity activity, LinearLayout parent, String iconName, int iconColor, String title, String subtitle) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiStyles.dp(activity, 8), 0, UiStyles.dp(activity, 8));

        FrameLayout icBox = new FrameLayout(activity);
        icBox.setBackground(UiStyles.roundedBg(activity, UiStyles.withAlpha(iconColor, 0x22), 0, 10));
        ImageView ic = UiIcons.makeIconView(activity, iconName, 18, iconColor);
        icBox.addView(ic, new FrameLayout.LayoutParams(UiStyles.dp(activity, 18), UiStyles.dp(activity, 18), Gravity.CENTER));
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(UiStyles.dp(activity, 38), UiStyles.dp(activity, 38));
        icLp.setMarginEnd(UiStyles.dp(activity, 14));
        row.addView(icBox, icLp);

        LinearLayout txt = new LinearLayout(activity);
        txt.setOrientation(LinearLayout.VERTICAL);

        TextView tvT = new TextView(activity);
        tvT.setText(title);
        tvT.setTextColor(UiStyles.COLOR_TEXT);
        tvT.setTextSize(14f);
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        txt.addView(tvT);

        TextView tvS = new TextView(activity);
        tvS.setText(subtitle);
        tvS.setTextColor(UiStyles.COLOR_MUTED);
        tvS.setTextSize(12f);
        tvS.setPadding(0, UiStyles.dp(activity, 2), 0, 0);
        txt.addView(tvS);

        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row);
    }
}
