package com.miku.flix.ui;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.miku.flix.data.LibraryRepository;

public class CloudflareSessionDialog {

    @SuppressLint("SetJavaScriptEnabled")
    public static void show(Context context, String url, Runnable onValidated) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#111827"));
        root.setPadding(24, 24, 24, 24);

        TextView header = new TextView(context);
        header.setText("🍪 Validation de la session du site\nAttends que la page s'affiche normalement puis appuie sur « Valider & Continuer ».");
        header.setTextColor(Color.parseColor("#F8FAFC"));
        header.setTextSize(13f);
        header.setPadding(8, 0, 8, 18);
        root.addView(header);

        WebView webView = new WebView(context);
        LinearLayout.LayoutParams wvParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 900
        );
        webView.setLayoutParams(wvParams);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        LibraryRepository.get(context).prefs().edit().putString("webview_ua", ws.getUserAgentString()).apply();

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient());
        root.addView(webView);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, 18, 0, 0);

        Button cancelBtn = new Button(context);
        cancelBtn.setText("Fermer");

        Button okBtn = new Button(context);
        okBtn.setText("Valider & Continuer");

        actions.addView(cancelBtn);
        actions.addView(okBtn);
        root.addView(actions);

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setView(root)
                .setCancelable(true)
                .create();

        cancelBtn.setOnClickListener(v -> {
            cm.flush();
            webView.destroy();
            dialog.dismiss();
        });

        okBtn.setOnClickListener(v -> {
            cm.flush();
            webView.destroy();
            dialog.dismiss();
            if (onValidated != null) onValidated.run();
        });

        dialog.show();
        webView.loadUrl(url);
    }
}
