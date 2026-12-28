package com.miku.flix.engine;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.miku.flix.data.LibraryRepository;
import com.miku.flix.ui.UiStyles;

import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class ApkAutoUpdater {

    private static final String GITHUB_VERSION_URL = "https://github.com/shadow604-dev/AkumaStream/releases/download/mikuflix-latest/mikuflix-version.json";
    private static final String GITHUB_APK_URL = "https://github.com/shadow604-dev/AkumaStream/releases/download/mikuflix-latest/AkumaStream.apk";

    private static long lastAutoCheckMs = 0L;
    private static int dismissedVersionCodeSession = -1;
    private static File pendingInstallApk = null;

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

    public static int getInstalledVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return (int) pi.getLongVersionCode();
            }
            return pi.versionCode;
        } catch (Exception e) {
            return 1;
        }
    }

    public static String getInstalledVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "1.0";
        } catch (Exception e) {
            return "1.0";
        }
    }

    public static void resumePendingInstallIfAllowed(Activity activity) {
        if (pendingInstallApk == null || !pendingInstallApk.exists()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.getPackageManager().canRequestPackageInstalls()) {
            return;
        }
        File apk = pendingInstallApk;
        pendingInstallApk = null;
        launchPackageInstaller(activity, apk);
    }

    public static void checkForUpdate(Activity activity, boolean manualTrigger) {
        long now = System.currentTimeMillis();
        if (!manualTrigger && (now - lastAutoCheckMs < 10 * 60_000L)) {
            return;
        }
        lastAutoCheckMs = now;

        final String serverBase = LibraryRepository.get(activity).getServerUrl();
        final boolean useCustomServer = !serverBase.isEmpty();
        final String versionUrl = useCustomServer ? (serverBase + "/api/mikuflix/version") : GITHUB_VERSION_URL;

        final int localCode = getInstalledVersionCode(activity);
        final String localName = getInstalledVersionName(activity);

        if (manualTrigger) {
            Toast.makeText(activity, "🔄 Recherche de mise à jour...", Toast.LENGTH_SHORT).show();
        }

        new Thread(() -> {
            try {
                Request req = new Request.Builder()
                        .url(versionUrl)
                        .header("User-Agent", "MikuFlix-Android/" + localName)
                        .get()
                        .build();
                try (Response resp = HTTP.newCall(req).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        if (manualTrigger) {
                            activity.runOnUiThread(() -> Toast.makeText(activity, "Impossible de vérifier les mises à jour (HTTP " + resp.code() + ").", Toast.LENGTH_LONG).show());
                        }
                        return;
                    }
                    JSONObject obj = new JSONObject(resp.body().string());
                    if (useCustomServer && !obj.optBoolean("ok", false)) return;
                    if (!obj.has("version_code")) return;

                    int remoteCode = obj.optInt("version_code", 1);
                    String remoteName = obj.optString("version_name", localName);
                    long sizeBytes = obj.optLong("size_bytes", 0L);
                    String fullDlUrl;
                    if (useCustomServer) {
                        String dlPath = obj.optString("download_path", "/mikuflix.apk");
                        fullDlUrl = dlPath.startsWith("http") ? dlPath : (serverBase + (dlPath.startsWith("/") ? dlPath : ("/" + dlPath)));
                    } else {
                        String dlPath = obj.optString("download_url", "");
                        fullDlUrl = dlPath.startsWith("http") ? dlPath : GITHUB_APK_URL;
                    }

                    if (remoteCode > localCode) {
                        if (!manualTrigger && remoteCode == dismissedVersionCodeSession) {
                            return;
                        }
                        activity.runOnUiThread(() -> {
                            if (activity.isFinishing() || activity.isDestroyed()) return;
                            showUpdateAvailableDialog(activity, localName, localCode, remoteName, remoteCode, sizeBytes, fullDlUrl);
                        });
                    } else if (manualTrigger) {
                        activity.runOnUiThread(() -> Toast.makeText(activity, "✅ AkumaStream est déjà à jour (v" + localName + ") !", Toast.LENGTH_LONG).show());
                    }
                }
            } catch (Exception e) {
                if (manualTrigger) {
                    activity.runOnUiThread(() -> Toast.makeText(activity, "Serveur injoignable pour la mise à jour : " + e.getMessage(), Toast.LENGTH_LONG).show());
                }
            }
        }, "MikuFlixUpdateCheck").start();
    }

    private static void showUpdateAvailableDialog(Activity activity, String localName, int localCode, String remoteName, int remoteCode, long sizeBytes, String downloadUrl) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(activity, 20);
        box.setPadding(p, p, p, p);
        box.setBackgroundColor(UiStyles.COLOR_CARD);

        TextView head = new TextView(activity);
        head.setText("🚀 Mise à jour AkumaStream disponible !");
        head.setTextColor(UiStyles.COLOR_TEXT);
        head.setTextSize(18f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(head);

        String sizeInfo = sizeBytes > 0 ? (" • " + UiStyles.formatBytes(sizeBytes)) : "";
        TextView desc = new TextView(activity);
        desc.setText("Une nouvelle version de l'application est prête à être installée :\n\n" +
                "• Version actuelle : v" + localName + " (Build #" + localCode + ")\n" +
                "• Nouvelle version : v" + remoteName + " (Build #" + remoteCode + sizeInfo + ")\n\n" +
                "Tes animés téléchargés et ta progression seront intégralement conservés.");
        desc.setTextColor(UiStyles.COLOR_MUTED);
        desc.setTextSize(13.5f);
        desc.setPadding(0, UiStyles.dp(activity, 12), 0, UiStyles.dp(activity, 6));
        box.addView(desc);

        new AlertDialog.Builder(activity)
                .setView(box)
                .setCancelable(true)
                .setNegativeButton("Plus tard", (d, w) -> dismissedVersionCodeSession = remoteCode)
                .setPositiveButton("📥 Mettre à jour", (d, w) -> downloadAndInstall(activity, downloadUrl, remoteName))
                .show();
    }

    private static void downloadAndInstall(Activity activity, String downloadUrl, String remoteName) {
        AtomicBoolean cancelled = new AtomicBoolean(false);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(activity, 20);
        box.setPadding(p, p, p, p);
        box.setBackgroundColor(UiStyles.COLOR_CARD);

        TextView tvTitle = new TextView(activity);
        tvTitle.setText("⬇️ Téléchargement d'AkumaStream v" + remoteName + "...");
        tvTitle.setTextColor(UiStyles.COLOR_TEXT);
        tvTitle.setTextSize(16f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(tvTitle);

        ProgressBar pb = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(0);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(activity, 10));
        pbLp.topMargin = UiStyles.dp(activity, 16);
        pbLp.bottomMargin = UiStyles.dp(activity, 10);
        box.addView(pb, pbLp);

        TextView tvSub = new TextView(activity);
        tvSub.setText("Connexion au serveur...");
        tvSub.setTextColor(UiStyles.COLOR_MUTED);
        tvSub.setTextSize(13f);
        box.addView(tvSub);

        AlertDialog progDialog = new AlertDialog.Builder(activity)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("Annuler", (d, w) -> cancelled.set(true))
                .create();
        progDialog.show();

        new Thread(() -> {
            File updatesDir = activity.getExternalFilesDir("updates");
            if (updatesDir == null) updatesDir = activity.getCacheDir();
            if (!updatesDir.exists()) updatesDir.mkdirs();

            File partFile = new File(updatesDir, "MikuFlix-update.apk.part");
            File apkFile = new File(updatesDir, "MikuFlix-update.apk");

            try {
                Request req = new Request.Builder()
                        .url(downloadUrl)
                        .header("User-Agent", "MikuFlix-AutoUpdater")
                        .get()
                        .build();
                try (Response resp = HTTP.newCall(req).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        throw new Exception("Erreur serveur HTTP " + resp.code());
                    }
                    long total = resp.body().contentLength();
                    long downloaded = 0L;
                    long lastUi = 0L;

                    try (InputStream is = resp.body().byteStream();
                         BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(partFile), 131072)) {
                        byte[] buf = new byte[32768];
                        int n;
                        while ((n = is.read(buf)) != -1) {
                            if (cancelled.get()) {
                                bos.close();
                                partFile.delete();
                                return;
                            }
                            bos.write(buf, 0, n);
                            downloaded += n;
                            long now = System.currentTimeMillis();
                            if (now - lastUi > 150) {
                                lastUi = now;
                                final int pct = total > 0 ? (int) Math.min(100, (downloaded * 100L) / total) : 50;
                                final String txt = UiStyles.formatBytes(downloaded) + (total > 0 ? (" / " + UiStyles.formatBytes(total) + " (" + pct + "%)") : "");
                                activity.runOnUiThread(() -> {
                                    pb.setIndeterminate(total <= 0);
                                    pb.setProgress(pct);
                                    tvSub.setText(txt);
                                });
                            }
                        }
                    }
                }

                // Vérifier la signature ZIP/APK (PK\x03\x04) et taille minimale
                if (partFile.length() < 500_000L || !isValidZipHeader(partFile)) {
                    partFile.delete();
                    throw new Exception("Fichier APK reçu incomplet ou invalide.");
                }
                if (apkFile.exists()) apkFile.delete();
                if (!partFile.renameTo(apkFile)) {
                    throw new Exception("Impossible de préparer le fichier APK.");
                }

                activity.runOnUiThread(() -> {
                    progDialog.dismiss();
                    triggerInstallOrPermission(activity, apkFile);
                });
            } catch (Exception e) {
                partFile.delete();
                if (!cancelled.get()) {
                    activity.runOnUiThread(() -> {
                        progDialog.dismiss();
                        Toast.makeText(activity, "❌ Échec mise à jour : " + e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            }
        }, "MikuFlixApkDownload").start();
    }

    private static boolean isValidZipHeader(File f) {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] hdr = new byte[4];
            if (fis.read(hdr) != 4) return false;
            return hdr[0] == 'P' && hdr[1] == 'K' && hdr[2] == 3 && hdr[3] == 4;
        } catch (Exception e) {
            return false;
        }
    }

    private static void triggerInstallOrPermission(Activity activity, File apkFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.getPackageManager().canRequestPackageInstalls()) {
            pendingInstallApk = apkFile;
            Toast.makeText(activity, "Autorise AkumaStream à installer ses mises à jour puis reviens en arrière.", Toast.LENGTH_LONG).show();
            Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(permIntent);
            return;
        }
        launchPackageInstaller(activity, apkFile);
    }

    private static void launchPackageInstaller(Activity activity, File apkFile) {
        try {
            Uri apkUri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", apkFile);
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(apkUri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(install);
        } catch (Exception e) {
            Toast.makeText(activity, "Impossible d'ouvrir l'installateur Android : " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
