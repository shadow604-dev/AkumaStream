package com.miku.flix.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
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

    private static AlertDialog activeDialog;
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
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(activity, 24);
        box.setPadding(p, p, p, p);
        box.setBackground(UiStyles.roundedBg(activity, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 18));

        TextView icon = new TextView(activity);
        icon.setText("🔐");
        icon.setTextSize(36f);
        icon.setGravity(Gravity.CENTER);
        box.addView(icon);

        TextView title = new TextView(activity);
        title.setText("Connexion Discord requise");
        title.setTextColor(UiStyles.COLOR_TEXT);
        title.setTextSize(19f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, UiStyles.dp(activity, 10), 0, UiStyles.dp(activity, 8));
        box.addView(title);

        TextView desc = new TextView(activity);
        desc.setText("Connecte-toi avec ton compte Discord pour accéder à AkumaStream et synchroniser ta Watchlist et tes épisodes déjà vus.");
        desc.setTextColor(UiStyles.COLOR_MUTED);
        desc.setTextSize(13.5f);
        desc.setGravity(Gravity.CENTER);
        desc.setPadding(0, 0, 0, UiStyles.dp(activity, 18));
        box.addView(desc);

        TextView tvStatus = new TextView(activity);
        tvStatus.setTextColor(Color.parseColor("#93C5FD"));
        tvStatus.setTextSize(12.5f);
        tvStatus.setGravity(Gravity.CENTER);
        tvStatus.setPadding(0, 0, 0, UiStyles.dp(activity, 12));
        tvStatus.setVisibility(android.view.View.GONE);
        box.addView(tvStatus);

        TextView btnLogin = new TextView(activity);
        btnLogin.setText("Se connecter avec Discord");
        UiIcons.setLeftIcon(btnLogin, "discord", 20, Color.WHITE);
        btnLogin.setTextColor(Color.WHITE);
        btnLogin.setTextSize(15f);
        btnLogin.setTypeface(Typeface.DEFAULT_BOLD);
        btnLogin.setGravity(Gravity.CENTER);
        btnLogin.setPadding(UiStyles.dp(activity, 16), UiStyles.dp(activity, 14), UiStyles.dp(activity, 16), UiStyles.dp(activity, 14));
        btnLogin.setBackground(UiStyles.roundedBg(activity, Color.parseColor("#5865F2"), Color.parseColor("#818CF8"), 12));
        box.addView(btnLogin, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dlg = new AlertDialog.Builder(activity)
                .setView(box)
                .setCancelable(false)
                .create();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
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
        AlertDialog d = activeDialog;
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
}
