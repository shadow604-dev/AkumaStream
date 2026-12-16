package com.miku.flix.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.miku.flix.data.LibraryRepository;

public class OnboardingDialog {

    public static void show(Activity activity, Runnable onCompleted) {
        LibraryRepository repo = LibraryRepository.get(activity);

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundColor(UiStyles.COLOR_BG);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(activity, 20);
        root.setPadding(p, p, p, p);
        scroll.addView(root);

        TextView title = new TextView(activity);
        title.setText("🎬 Bienvenue sur AkumaStream");
        title.setTextColor(UiStyles.COLOR_TEXT);
        title.setTextSize(21f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(activity);
        sub.setText("Configure tes préférences en 10 secondes (modifiables à tout moment dans Paramètres).");
        sub.setTextColor(UiStyles.COLOR_MUTED);
        sub.setTextSize(13f);
        sub.setPadding(0, UiStyles.dp(activity, 6), 0, UiStyles.dp(activity, 16));
        root.addView(sub);

        // 1. Langue préférée
        LinearLayout cardLang = makeSectionCard(activity);
        TextView hLang = makeSectionHeader(activity, "🗣️ Langue audio préférée");
        cardLang.addView(hLang);

        RadioGroup rgLang = new RadioGroup(activity);
        RadioButton rbVf = new RadioButton(activity);
        rbVf.setId(1);
        rbVf.setText("🇫🇷 VF (Version Française en priorité)");
        rbVf.setTextColor(UiStyles.COLOR_TEXT);

        RadioButton rbVo = new RadioButton(activity);
        rbVo.setId(2);
        rbVo.setText("🇯🇵 VO / VOSTFR (Japonais sous-titré FR)");
        rbVo.setTextColor(UiStyles.COLOR_TEXT);

        RadioButton rbBoth = new RadioButton(activity);
        rbBoth.setId(3);
        rbBoth.setText("🌐 Les deux (VF + VOSTFR dans le lecteur)");
        rbBoth.setTextColor(UiStyles.COLOR_TEXT);

        rgLang.addView(rbVf);
        rgLang.addView(rbVo);
        rgLang.addView(rbBoth);

        String curLang = repo.getPreferredLanguage();
        if ("vf".equalsIgnoreCase(curLang)) rgLang.check(1);
        else if ("both".equalsIgnoreCase(curLang)) rgLang.check(3);
        else rgLang.check(2);
        cardLang.addView(rgLang);
        root.addView(cardLang);

        // 2. Qualité vidéo par défaut
        LinearLayout cardQual = makeSectionCard(activity);
        TextView hQual = makeSectionHeader(activity, "🎞️ Qualité de téléchargement");
        cardQual.addView(hQual);

        RadioGroup rgQual = new RadioGroup(activity);
        RadioButton rb1080 = new RadioButton(activity);
        rb1080.setId(1080);
        rb1080.setText("1080p Full HD (Qualité maximale)");
        rb1080.setTextColor(UiStyles.COLOR_TEXT);

        RadioButton rb720 = new RadioButton(activity);
        rb720.setId(720);
        rb720.setText("720p HD (Plus rapide & économise l'espace)");
        rb720.setTextColor(UiStyles.COLOR_TEXT);

        rgQual.addView(rb1080);
        rgQual.addView(rb720);
        rgQual.check(repo.getPreferredQualityHeight() <= 720 ? 720 : 1080);
        cardQual.addView(rgQual);
        root.addView(cardQual);

        // 3. Options du lecteur
        LinearLayout cardPlayer = makeSectionCard(activity);
        TextView hPlayer = makeSectionHeader(activity, "⚙️ Options du lecteur vidéo");
        cardPlayer.addView(hPlayer);

        CheckBox cbAutoNext = new CheckBox(activity);
        cbAutoNext.setText("⏭️ Passer automatiquement à l'épisode suivant");
        cbAutoNext.setTextColor(UiStyles.COLOR_TEXT);
        cbAutoNext.setChecked(repo.isAutoPlayNext());
        cardPlayer.addView(cbAutoNext);

        CheckBox cbZoom = new CheckBox(activity);
        cbZoom.setText("⛶ Plein écran bord-à-bord par défaut");
        cbZoom.setTextColor(UiStyles.COLOR_TEXT);
        cbZoom.setChecked(repo.isDefaultZoomFullscreen());
        cardPlayer.addView(cbZoom);
        root.addView(cardPlayer);

        TextView btnStart = new TextView(activity);
        btnStart.setText("🚀 Enregistrer et commencer");
        btnStart.setTextColor(Color.WHITE);
        btnStart.setTextSize(15f);
        btnStart.setTypeface(Typeface.DEFAULT_BOLD);
        btnStart.setGravity(Gravity.CENTER);
        btnStart.setPadding(UiStyles.dp(activity, 16), UiStyles.dp(activity, 14), UiStyles.dp(activity, 16), UiStyles.dp(activity, 14));
        btnStart.setBackground(UiStyles.gradientButtonBg(activity, UiStyles.COLOR_PURPLE, UiStyles.COLOR_PINK, 12));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = UiStyles.dp(activity, 8);
        root.addView(btnStart, bLp);

        AlertDialog dlg = new AlertDialog.Builder(activity)
                .setView(scroll)
                .setCancelable(false)
                .create();

        btnStart.setOnClickListener(v -> {
            int selLangId = rgLang.getCheckedRadioButtonId();
            String lang = (selLangId == 1) ? "vf" : (selLangId == 3 ? "both" : "vostfr");
            int qual = rgQual.getCheckedRadioButtonId() == 720 ? 720 : 1080;

            repo.setPreferredLanguage(lang);
            repo.setPreferredQualityHeight(qual);
            repo.setAutoPlayNext(cbAutoNext.isChecked());
            repo.setDefaultZoomFullscreen(cbZoom.isChecked());
            repo.setOnboardingDone(true);

            dlg.dismiss();
            Toast.makeText(activity, "✅ Préférences enregistrées (" + lang.toUpperCase() + " • " + qual + "p)", Toast.LENGTH_SHORT).show();
            if (onCompleted != null) onCompleted.run();
        });

        dlg.show();
    }

    private static LinearLayout makeSectionCard(Activity activity) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(activity, 14);
        card.setPadding(p, p, p, p);
        card.setBackground(UiStyles.roundedBg(activity, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiStyles.dp(activity, 12);
        card.setLayoutParams(lp);
        return card;
    }

    private static TextView makeSectionHeader(Activity activity, String text) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextColor(UiStyles.COLOR_TEXT);
        tv.setTextSize(14.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, 0, 0, UiStyles.dp(activity, 6));
        return tv;
    }
}
