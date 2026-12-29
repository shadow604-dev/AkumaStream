package com.miku.flix.ui;

import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.miku.flix.data.Models;
import com.miku.flix.engine.AnimeSearchEngine;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SearchExploreActivity extends AppCompatActivity {

    private LinearLayout resultsContainer;
    private TextView sectionLabel;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService searchExec = Executors.newSingleThreadExecutor();
    private Runnable pendingSearch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiStyles.applyTheme(com.miku.flix.data.LibraryRepository.get(this).getAppTheme());
        UiStyles.applySystemBars(this);
        setContentView(buildView());
        triggerSearch("");
    }

    private View buildView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiStyles.COLOR_BG);

        int padH = UiStyles.dp(this, 16);
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(padH, UiStyles.dp(this, 14), padH, UiStyles.dp(this, 14));
        topBar.setBackgroundColor(Color.parseColor("#0F172A"));

        TextView back = new TextView(this);
        back.setText("← Retour");
        back.setTextColor(UiStyles.COLOR_TEXT);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 8), UiStyles.dp(this, 12), UiStyles.dp(this, 8));
        back.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 10));
        back.setOnClickListener(v -> finish());
        topBar.addView(back);

        TextView head = new TextView(this);
        head.setText("Rechercher & Télécharger");
        UiIcons.setLeftIcon(head, "search", 18, UiStyles.COLOR_TEXT);
        head.setPadding(UiStyles.dp(this, 10), 0, 0, 0);
        head.setTextColor(UiStyles.COLOR_TEXT);
        head.setTextSize(17f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        topBar.addView(head, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView pasteBtn = new TextView(this);
        pasteBtn.setText("🔗 Lien");
        pasteBtn.setTextColor(UiStyles.COLOR_TEXT);
        pasteBtn.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 8), UiStyles.dp(this, 12), UiStyles.dp(this, 8));
        pasteBtn.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 10));
        pasteBtn.setOnClickListener(v -> DownloadPickerHelper.showPasteUrlDialog(this));
        topBar.addView(pasteBtn);

        root.addView(topBar);

        LinearLayout searchWrap = new LinearLayout(this);
        searchWrap.setOrientation(LinearLayout.VERTICAL);
        searchWrap.setPadding(padH, UiStyles.dp(this, 14), padH, UiStyles.dp(this, 8));

        EditText searchInput = new EditText(this);
        searchInput.setHint("Tape le nom d'un animé (ex: Cyberpunk, Solo Leveling)...");
        searchInput.setHintTextColor(UiStyles.COLOR_MUTED);
        searchInput.setTextColor(UiStyles.COLOR_TEXT);
        searchInput.setTextSize(14.5f);
        searchInput.setSingleLine(true);
        searchInput.setPadding(UiStyles.dp(this, 14), UiStyles.dp(this, 12), UiStyles.dp(this, 14), UiStyles.dp(this, 12));
        searchInput.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_PURPLE, 12));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (pendingSearch != null) mainHandler.removeCallbacks(pendingSearch);
                final String q = s.toString();
                pendingSearch = () -> triggerSearch(q);
                mainHandler.postDelayed(pendingSearch, 400);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchWrap.addView(searchInput);

        sectionLabel = new TextView(this);
        sectionLabel.setText("🔥 Animés populaires (FRAnime • Anime-Sama • VoirAnime)");
        sectionLabel.setTextColor(UiStyles.COLOR_MUTED);
        sectionLabel.setTextSize(13f);
        sectionLabel.setPadding(0, UiStyles.dp(this, 10), 0, UiStyles.dp(this, 4));
        searchWrap.addView(sectionLabel);

        root.addView(searchWrap);

        ScrollView scroll = new ScrollView(this);
        resultsContainer = new LinearLayout(this);
        resultsContainer.setOrientation(LinearLayout.VERTICAL);
        resultsContainer.setPadding(padH, UiStyles.dp(this, 8), padH, UiStyles.dp(this, 28));
        scroll.addView(resultsContainer);

        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    private final java.util.concurrent.atomic.AtomicInteger searchSeq = new java.util.concurrent.atomic.AtomicInteger(0);

    private void triggerSearch(String q) {
        final String trimmed = q == null ? "" : q.trim();
        final int mySeq = searchSeq.incrementAndGet();
        sectionLabel.setText(trimmed.isEmpty()
                ? "🔥 Animés populaires — appuie sur une affiche pour télécharger"
                : "🔎 Recherche en cours pour « " + trimmed + " »...");
        searchExec.execute(() -> {
            if (mySeq != searchSeq.get()) return;
            List<Models.SearchResult> res = AnimeSearchEngine.searchAnimes(this, trimmed);
            mainHandler.post(() -> {
                if (mySeq != searchSeq.get()) return;
                renderResults(trimmed, res);
            });
        });
    }

    private void renderResults(String q, List<Models.SearchResult> items) {
        sectionLabel.setText(q.isEmpty()
                ? "🔥 Animés populaires (" + items.size() + ")"
                : "✅ " + items.size() + " résultat(s) trouvé(s) pour « " + q + " »");
        resultsContainer.removeAllViews();

        if (items.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText("Aucun résultat trouvé. Tu peux aussi coller directement un lien avec le bouton « 🔗 Lien » en haut !");
            tv.setTextColor(UiStyles.COLOR_MUTED);
            tv.setPadding(0, UiStyles.dp(this, 24), 0, 0);
            resultsContainer.addView(tv);
            return;
        }

        for (int i = 0; i < items.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = UiStyles.dp(this, 14);

            View c1 = buildResultCard(items.get(i));
            LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp1.setMarginEnd(UiStyles.dp(this, 7));
            row.addView(c1, lp1);

            if (i + 1 < items.size()) {
                View c2 = buildResultCard(items.get(i + 1));
                LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp2.setMarginStart(UiStyles.dp(this, 7));
                row.addView(c2, lp2);
            } else {
                View sp = new View(this);
                LinearLayout.LayoutParams lpS = new LinearLayout.LayoutParams(0, 1, 1f);
                lpS.setMarginStart(UiStyles.dp(this, 7));
                row.addView(sp, lpS);
            }
            resultsContainer.addView(row, rLp);
        }
    }

    private View buildResultCard(Models.SearchResult sr) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 14));

        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(UiStyles.COLOR_ELEVATED);
        card.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 205)));
        if (sr.coverUrl != null && sr.coverUrl.startsWith("http")) {
            Glide.with(this).load(sr.coverUrl).into(iv);
        }

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(this, 10);
        body.setPadding(p, p, p, p);

        TextView title = new TextView(this);
        title.setText(sr.title);
        title.setTextColor(UiStyles.COLOR_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(13.5f);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(title);

        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.setPadding(0, UiStyles.dp(this, 6), 0, 0);

        String countLabel = (sr.seasonsCount > 0 || sr.totalEpisodes > 0)
                ? (sr.seasonsCount + " S • " + sr.totalEpisodes + " ép.")
                : (sr.status != null && !sr.status.isEmpty() ? sr.status : "Catalogue");
        badges.addView(UiStyles.makeBadge(this, countLabel, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_MUTED));
        if (sr.hasVf) {
            TextView bVf = UiStyles.makeBadge(this, "VF", Color.parseColor("#831843"), Color.parseColor("#FBCFE8"));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(UiStyles.dp(this, 5));
            badges.addView(bVf, lp);
        }
        body.addView(badges);

        card.addView(body);
        card.setOnClickListener(v -> DownloadPickerHelper.resolveAndShowOptionsFromSearch(this, sr));
        return card;
    }
}
