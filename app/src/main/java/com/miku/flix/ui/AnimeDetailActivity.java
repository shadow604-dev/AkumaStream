package com.miku.flix.ui;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.miku.flix.data.LibraryRepository;
import com.miku.flix.data.Models;
import com.miku.flix.engine.AnimeSearchEngine;
import com.miku.flix.engine.EpisodeDownloadService;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class AnimeDetailActivity extends AppCompatActivity {

    private String animeSlug;
    private int selectedSeason = -1;
    private String selectedLanguage = "vostfr";
    private LinearLayout rootContent;

    private final BroadcastReceiver dlReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            renderDetail();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiStyles.applyTheme(LibraryRepository.get(this).getAppTheme());
        UiStyles.applySystemBars(this);
        String prefLang = LibraryRepository.get(this).getPreferredLanguage();
        if ("vf".equalsIgnoreCase(prefLang)) selectedLanguage = "vf";
        else selectedLanguage = "vostfr";
        animeSlug = getIntent().getStringExtra("anime_slug");
        if (animeSlug == null || animeSlug.isEmpty()) {
            finish();
            return;
        }

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(UiStyles.COLOR_BG);

        int padH = UiStyles.dp(this, 16);
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(padH, UiStyles.dp(this, 14), padH, UiStyles.dp(this, 14));
        topBar.setBackgroundColor(UiStyles.COLOR_BAR);

        TextView back = new TextView(this);
        back.setText("← Bibliothèque");
        back.setTextColor(UiStyles.COLOR_TEXT);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 8), UiStyles.dp(this, 12), UiStyles.dp(this, 8));
        back.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 10));
        back.setOnClickListener(v -> finish());
        topBar.addView(back);

        View spacer = new View(this);
        topBar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView btnDeleteAnime = new TextView(this);
        btnDeleteAnime.setText("🗑️ Tout supprimer");
        btnDeleteAnime.setTextColor(Color.parseColor("#FCA5A5"));
        btnDeleteAnime.setTextSize(12.5f);
        btnDeleteAnime.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 8), UiStyles.dp(this, 12), UiStyles.dp(this, 8));
        btnDeleteAnime.setBackground(UiStyles.roundedBg(this, Color.parseColor("#3F151B"), Color.parseColor("#7F1D1D"), 10));
        btnDeleteAnime.setOnClickListener(v -> confirmDeleteAnime());
        topBar.addView(btnDeleteAnime);

        outer.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        rootContent = new LinearLayout(this);
        rootContent.setOrientation(LinearLayout.VERTICAL);
        rootContent.setPadding(padH, UiStyles.dp(this, 16), padH, UiStyles.dp(this, 30));
        scroll.addView(rootContent);
        outer.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(outer);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(EpisodeDownloadService.ACTION_DOWNLOAD_UPDATED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(dlReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(dlReceiver, filter);
        }
        renderDetail();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(dlReceiver);
        } catch (Exception ignored) {
        }
    }

    private void renderDetail() {
        LibraryRepository repo = LibraryRepository.get(this);
        Models.AnimeItem anime = repo.getAnime(animeSlug);
        if (anime == null) {
            finish();
            return;
        }
        List<Models.EpisodeItem> allEps = repo.getEpisodesForAnime(animeSlug);
        rootContent.removeAllViews();

        // Hero Section (Poster + Infos)
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);

        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, 0, 12));
        hero.addView(poster, new LinearLayout.LayoutParams(UiStyles.dp(this, 115), UiStyles.dp(this, 165)));
        if (anime.coverUrl != null && anime.coverUrl.startsWith("http")) {
            Glide.with(this).load(anime.coverUrl).into(poster);
        }

        LinearLayout heroInfo = new LinearLayout(this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setPadding(UiStyles.dp(this, 14), 0, 0, 0);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(anime.title);
        tvTitle.setTextColor(UiStyles.COLOR_TEXT);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        heroInfo.addView(tvTitle);

        TextView tvMeta = new TextView(this);
        tvMeta.setText(anime.readyEpisodesCount + " épisode(s) prêt(s) hors-ligne • " + UiStyles.formatBytes(anime.totalBytes));
        UiIcons.setLeftIcon(tvMeta, "storage", 14, UiStyles.COLOR_MUTED);
        tvMeta.setTextColor(UiStyles.COLOR_MUTED);
        tvMeta.setTextSize(13f);
        tvMeta.setGravity(Gravity.CENTER_VERTICAL);
        tvMeta.setPadding(0, UiStyles.dp(this, 8), 0, UiStyles.dp(this, 10));
        heroInfo.addView(tvMeta);

        TextView btnMoreDl = new TextView(this);
        btnMoreDl.setText("Télécharger saison / langue");
        UiIcons.setLeftIcon(btnMoreDl, "download", 14, UiStyles.COLOR_PURPLE);
        btnMoreDl.setTextColor(UiStyles.COLOR_TEXT);
        btnMoreDl.setTextSize(12.5f);
        btnMoreDl.setTypeface(Typeface.DEFAULT_BOLD);
        btnMoreDl.setGravity(Gravity.CENTER_VERTICAL);
        btnMoreDl.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 9), UiStyles.dp(this, 12), UiStyles.dp(this, 9));
        btnMoreDl.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_PURPLE, 10));
        btnMoreDl.setOnClickListener(v -> triggerAddMoreEpisodes(anime));
        heroInfo.addView(btnMoreDl);

        final boolean[] inWl = new boolean[]{repo.isInWatchlist(anime.slug)};
        TextView btnWl = new TextView(this);
        btnWl.setText(inWl[0] ? "Dans ma Watchlist" : "Ajouter à la Watchlist");
        UiIcons.setLeftIcon(btnWl, inWl[0] ? "star_filled" : "star_outline", 15, inWl[0] ? Color.parseColor("#FACC15") : UiStyles.COLOR_MUTED);
        btnWl.setTextColor(inWl[0] ? Color.parseColor("#FACC15") : UiStyles.COLOR_TEXT);
        btnWl.setTextSize(12.5f);
        btnWl.setTypeface(Typeface.DEFAULT_BOLD);
        btnWl.setGravity(Gravity.CENTER_VERTICAL);
        btnWl.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 8), UiStyles.dp(this, 12), UiStyles.dp(this, 8));
        btnWl.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 10));
        LinearLayout.LayoutParams wlLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlLp.topMargin = UiStyles.dp(this, 8);
        btnWl.setOnClickListener(v -> {
            inWl[0] = repo.toggleWatchlist(anime.slug, anime.title, anime.coverUrl, anime.synopsis, anime.sourceUrl);
            btnWl.setText(inWl[0] ? "Dans ma Watchlist" : "Ajouter à la Watchlist");
            UiIcons.setLeftIcon(btnWl, inWl[0] ? "star_filled" : "star_outline", 15, inWl[0] ? Color.parseColor("#FACC15") : UiStyles.COLOR_MUTED);
            btnWl.setTextColor(inWl[0] ? Color.parseColor("#FACC15") : UiStyles.COLOR_TEXT);
            Toast.makeText(this, inWl[0] ? "Ajouté à ta Watchlist" : "Retiré de la Watchlist", Toast.LENGTH_SHORT).show();
        });
        heroInfo.addView(btnWl, wlLp);

        hero.addView(heroInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        rootContent.addView(hero);

        // Bouton principal Lecture / Reprendre style Netflix
        Models.WatchProgress latestWp = repo.getLatestProgressForAnime(animeSlug);
        Models.EpisodeItem resumeTarget = findResumeTarget(allEps, latestWp);
        if (resumeTarget != null) {
            TextView btnPlay = new TextView(this);
            String label;
            if (latestWp != null && latestWp.seasonNum == resumeTarget.seasonNum && latestWp.episodeNum == resumeTarget.episodeNum && latestWp.positionMs > 3000) {
                label = "Reprendre S" + resumeTarget.seasonNum + " • Ép. " + String.format(Locale.US, "%02d", resumeTarget.episodeNum)
                        + " (" + UiStyles.formatTimeMs(latestWp.positionMs) + ") • " + resumeTarget.language.toUpperCase(Locale.ROOT);
            } else {
                label = "Lecture S" + resumeTarget.seasonNum + " • Ép. " + String.format(Locale.US, "%02d", resumeTarget.episodeNum)
                        + " (" + resumeTarget.language.toUpperCase(Locale.ROOT) + ")";
            }
            btnPlay.setText(label);
            UiIcons.setLeftIcon(btnPlay, "play", 16, UiStyles.COLOR_ON_YELLOW);
            btnPlay.setTextColor(UiStyles.COLOR_ON_YELLOW);
            btnPlay.setTextSize(14.5f);
            btnPlay.setTypeface(Typeface.DEFAULT_BOLD);
            btnPlay.setGravity(Gravity.CENTER);
            btnPlay.setPadding(UiStyles.dp(this, 16), UiStyles.dp(this, 13), UiStyles.dp(this, 16), UiStyles.dp(this, 13));
            btnPlay.setBackground(UiStyles.gradientButtonBg(this, UiStyles.COLOR_PURPLE, UiStyles.COLOR_PINK, 12));
            LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            playLp.topMargin = UiStyles.dp(this, 16);
            final String playId = resumeTarget.id;
            btnPlay.setOnClickListener(v -> openPlayer(playId));
            rootContent.addView(btnPlay, playLp);
        }

        // Groupement des saisons et langues disponibles
        Map<Integer, String> seasonsMap = new LinkedHashMap<>();
        Set<String> availableLangs = new LinkedHashSet<>();
        for (Models.EpisodeItem ep : allEps) {
            String sLabel = ep.seasonName != null ? ep.seasonName.trim() : "";
            if (sLabel.isEmpty() || "nom".equalsIgnoreCase(sLabel)) {
                sLabel = "Saison " + ep.seasonNum;
            }
            seasonsMap.putIfAbsent(ep.seasonNum, sLabel);
            availableLangs.add(ep.language.toLowerCase(Locale.ROOT));
        }
        if (seasonsMap.isEmpty()) return;

        if (!seasonsMap.containsKey(selectedSeason)) {
            selectedSeason = seasonsMap.keySet().iterator().next();
        }
        if (!availableLangs.contains(selectedLanguage) && !availableLangs.isEmpty()) {
            selectedLanguage = availableLangs.iterator().next();
        }

        // Onglets Saisons
        HorizontalScrollView seasonScroll = new HorizontalScrollView(this);
        seasonScroll.setHorizontalScrollBarEnabled(false);
        seasonScroll.setPadding(0, UiStyles.dp(this, 18), 0, UiStyles.dp(this, 6));
        LinearLayout seasonRow = new LinearLayout(this);
        seasonRow.setOrientation(LinearLayout.HORIZONTAL);
        for (Map.Entry<Integer, String> entry : seasonsMap.entrySet()) {
            final int sNum = entry.getKey();
            boolean active = (sNum == selectedSeason);
            TextView tab = new TextView(this);
            tab.setText(entry.getValue());
            tab.setTextColor(active ? UiStyles.COLOR_ON_YELLOW : UiStyles.COLOR_MUTED);
            tab.setTypeface(Typeface.DEFAULT_BOLD);
            tab.setTextSize(13.5f);
            tab.setPadding(UiStyles.dp(this, 15), UiStyles.dp(this, 9), UiStyles.dp(this, 15), UiStyles.dp(this, 9));
            tab.setBackground(UiStyles.roundedBg(this, active ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_CARD, active ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_BORDER, 10));
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.setMarginEnd(UiStyles.dp(this, 8));
            tab.setOnClickListener(v -> {
                selectedSeason = sNum;
                renderDetail();
            });
            seasonRow.addView(tab, tLp);
        }
        seasonScroll.addView(seasonRow);
        rootContent.addView(seasonScroll);

        // Sélecteur de Langue (VOSTFR / VF)
        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        langRow.setGravity(Gravity.CENTER_VERTICAL);
        langRow.setPadding(0, UiStyles.dp(this, 8), 0, UiStyles.dp(this, 14));

        TextView langLbl = new TextView(this);
        langLbl.setText("🗣️ Langue :  ");
        langLbl.setTextColor(UiStyles.COLOR_MUTED);
        langLbl.setTextSize(13f);
        langRow.addView(langLbl);

        for (String langCode : availableLangs) {
            boolean active = langCode.equalsIgnoreCase(selectedLanguage);
            TextView lBtn = new TextView(this);
            lBtn.setText(Models.formatLangBadge(langCode));
            lBtn.setTextColor(active ? UiStyles.COLOR_ON_YELLOW : UiStyles.COLOR_MUTED);
            lBtn.setTypeface(Typeface.DEFAULT_BOLD);
            lBtn.setTextSize(12.5f);
            lBtn.setPadding(UiStyles.dp(this, 13), UiStyles.dp(this, 7), UiStyles.dp(this, 13), UiStyles.dp(this, 7));
            lBtn.setBackground(UiStyles.roundedBg(this, active ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_CARD, active ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_BORDER, 8));
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.setMarginEnd(UiStyles.dp(this, 8));
            lBtn.setOnClickListener(v -> {
                selectedLanguage = langCode;
                renderDetail();
            });
            langRow.addView(lBtn, lLp);
        }
        rootContent.addView(langRow);

        // Regrouper les épisodes de la saison sélectionnée par numéro d'épisode
        Map<Integer, List<Models.EpisodeItem>> byEpNum = new LinkedHashMap<>();
        for (Models.EpisodeItem ep : allEps) {
            if (ep.seasonNum != selectedSeason) continue;
            byEpNum.computeIfAbsent(ep.episodeNum, k -> new ArrayList<>()).add(ep);
        }

        for (Map.Entry<Integer, List<Models.EpisodeItem>> entry : byEpNum.entrySet()) {
            rootContent.addView(buildEpisodeCard(repo, entry.getKey(), entry.getValue()));
        }
        UiStyles.applyFont(rootContent);
    }

    private View buildEpisodeCard(LibraryRepository repo, int epNum, List<Models.EpisodeItem> variants) {
        Models.EpisodeItem chosen = variants.get(0);
        boolean hasVoReady = false;
        boolean hasVfReady = false;
        for (Models.EpisodeItem v : variants) {
            if ("READY".equals(v.status)) {
                if ("vf".equalsIgnoreCase(v.language)) hasVfReady = true;
                else hasVoReady = true;
            }
            if (v.language.equalsIgnoreCase(selectedLanguage)) {
                chosen = v;
            }
        }
        final Models.EpisodeItem targetEp = chosen;
        boolean isReady = "READY".equals(targetEp.status) && targetEp.localPath != null && new File(targetEp.localPath).exists();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(this, 13);
        card.setPadding(p, p, p, p);
        card.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, isReady ? UiStyles.COLOR_BORDER : Color.parseColor("#334155"), 12));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = UiStyles.dp(this, 10);
        card.setLayoutParams(cLp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        boolean watched = repo.isEpisodeWatched(targetEp.animeSlug, targetEp.seasonNum, targetEp.episodeNum);

        TextView epTitle = new TextView(this);
        epTitle.setText("Épisode " + String.format(Locale.US, "%02d", epNum) + (watched ? "  • Vu" : ""));
        if (isReady) {
            UiIcons.setLeftIcon(epTitle, "play", 13, watched ? Color.parseColor("#4ADE80") : UiStyles.COLOR_PURPLE);
        }
        epTitle.setTextColor(watched ? Color.parseColor("#4ADE80") : UiStyles.COLOR_TEXT);
        epTitle.setTextSize(15f);
        epTitle.setTypeface(Typeface.DEFAULT_BOLD);
        epTitle.setGravity(Gravity.CENTER_VERTICAL);
        left.addView(epTitle);

        TextView epSub = new TextView(this);
        if (isReady) {
            String dualTag = (hasVoReady && hasVfReady) ? "VOSTFR + VF dispo" : targetEp.language.toUpperCase(Locale.ROOT);
            epSub.setText("Hors-ligne • " + dualTag + " • " + UiStyles.formatBytes(targetEp.sizeBytes));
            epSub.setTextColor(UiStyles.COLOR_MUTED);
        } else if ("DOWNLOADING".equals(targetEp.status)) {
            epSub.setText("Téléchargement : " + targetEp.progressPct + "% (" + targetEp.language.toUpperCase(Locale.ROOT) + ")");
            epSub.setTextColor(Color.parseColor("#38BDF8"));
        } else if ("QUEUED".equals(targetEp.status)) {
            epSub.setText("En file d'attente (" + targetEp.language.toUpperCase(Locale.ROOT) + ")");
            epSub.setTextColor(UiStyles.COLOR_MUTED);
        } else {
            epSub.setText("Échec : " + (targetEp.errorMsg != null ? targetEp.errorMsg : "Erreur réseau"));
            epSub.setTextColor(Color.parseColor("#F87171"));
        }
        epSub.setTextSize(12.5f);
        epSub.setPadding(0, UiStyles.dp(this, 3), 0, 0);
        left.addView(epSub);

        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if ("FAILED".equals(targetEp.status)) {
            boolean isCf = targetEp.errorMsg != null && targetEp.errorMsg.toLowerCase(Locale.ROOT).contains("cloudflare");
            if (isCf) {
                TextView unblock = UiStyles.makeBadge(this, "🛡️ Débloquer", UiStyles.COLOR_PURPLE, UiStyles.COLOR_ON_YELLOW);
                unblock.setOnClickListener(v -> CloudflareSessionDialog.show(this, "https://anime-sama.tv/", () ->
                        EpisodeDownloadService.enqueueEpisodes(this, Collections.singletonList(targetEp))));
                row.addView(unblock);
            } else {
                TextView retry = UiStyles.makeBadge(this, "Réessayer", UiStyles.COLOR_PURPLE, UiStyles.COLOR_ON_YELLOW);
                UiIcons.setLeftIcon(retry, "refresh", 12, UiStyles.COLOR_ON_YELLOW);
                retry.setOnClickListener(v -> EpisodeDownloadService.enqueueEpisodes(this, Collections.singletonList(targetEp)));
                row.addView(retry);
            }
        }

        if (!isReady) {
            TextView streamBtn = UiStyles.makeBadge(this, "Stream", UiStyles.COLOR_PURPLE, UiStyles.COLOR_ON_YELLOW);
            UiIcons.setLeftIcon(streamBtn, "play", 11, UiStyles.COLOR_ON_YELLOW);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.setMarginStart(UiStyles.dp(this, 6));
            streamBtn.setOnClickListener(v -> {
                AlertDialog loader = UiStyles.showModernLoadingDialog(
                        this,
                        "▶ Lancement du streaming...",
                        targetEp.animeTitle + " • S" + targetEp.seasonNum + " Ép." + targetEp.episodeNum
                );
                new Thread(() -> {
                    try {
                        com.miku.flix.engine.UniversalAnimeExtractor.StreamTarget target =
                                com.miku.flix.engine.UniversalAnimeExtractor.resolveEpisodeStream(this, targetEp);
                        runOnUiThread(() -> {
                            loader.dismiss();
                            if (isFinishing() || isDestroyed()) return;
                            Intent i = new Intent(this, PlayerActivity.class);
                            i.putExtra("episode_id", targetEp.id);
                            i.putExtra("anime_slug", targetEp.animeSlug);
                            i.putExtra("anime_title", targetEp.animeTitle);
                            i.putExtra("cover_url", targetEp.coverUrl);
                            i.putExtra("season_num", targetEp.seasonNum);
                            i.putExtra("episode_num", targetEp.episodeNum);
                            i.putExtra("language", targetEp.language);
                            i.putExtra("stream_url", target.streamUrl);
                            i.putExtra("stream_referer", target.referer);
                            i.putExtra("stream_is_hls", target.isHls);
                            startActivity(i);
                        });
                    } catch (Exception e) {
                        runOnUiThread(() -> {
                            loader.dismiss();
                            Toast.makeText(this, "❌ Streaming impossible : " + e.getMessage(), Toast.LENGTH_LONG).show();
                        });
                    }
                }, "StreamResolve").start();
            });
            row.addView(streamBtn, sLp);
        }

        if (isReady) {
            TextView watchToggle = UiStyles.makeBadge(this,
                    watched ? "✓ Vu" : "○ Vu ?",
                    watched ? Color.parseColor("#14532D") : UiStyles.COLOR_ELEVATED,
                    watched ? Color.parseColor("#4ADE80") : UiStyles.COLOR_MUTED);
            LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wLp.setMarginStart(UiStyles.dp(this, 8));
            watchToggle.setOnClickListener(v -> {
                repo.setEpisodeWatched(targetEp, !watched);
                renderDetail();
            });
            row.addView(watchToggle, wLp);
        }

        ImageView delBtn = UiIcons.makeIconView(this, "trash", 16, UiStyles.COLOR_MUTED);
        delBtn.setPadding(UiStyles.dp(this, 8), UiStyles.dp(this, 6), UiStyles.dp(this, 8), UiStyles.dp(this, 6));
        delBtn.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 8));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.setMarginStart(UiStyles.dp(this, 8));
        delBtn.setOnClickListener(v -> {
            repo.deleteEpisodeFileAndRecord(targetEp.id);
            renderDetail();
        });
        row.addView(delBtn, dLp);
        card.addView(row);

        if ("DOWNLOADING".equals(targetEp.status)) {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress(targetEp.progressPct);
            LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 6));
            pbLp.topMargin = UiStyles.dp(this, 8);
            card.addView(pb, pbLp);
        }

        // Barre de progression de visionnage si entamé / vu
        Models.WatchProgress wp = repo.getWatchProgress(LibraryRepository.buildProgressKey(animeSlug, selectedSeason, epNum));
        if (wp != null && wp.positionMs > 3000) {
            long estDur = wp.durationMs > 0 ? wp.durationMs : 1_440_000L;
            int pct = (int) Math.min(100, Math.max(2, (wp.positionMs * 100L) / estDur));
            TextView watchedLbl = new TextView(this);
            watchedLbl.setText(pct >= 95 ? "✔️ Déjà vu" : ("⏱ Reprise à " + UiStyles.formatTimeMs(wp.positionMs)));
            watchedLbl.setTextColor(UiStyles.COLOR_PURPLE);
            watchedLbl.setTextSize(11.5f);
            watchedLbl.setPadding(0, UiStyles.dp(this, 6), 0, UiStyles.dp(this, 4));
            card.addView(watchedLbl);

            FrameLayout barBg = new FrameLayout(this);
            barBg.setBackgroundColor(UiStyles.COLOR_ELEVATED);
            View barFill = new View(this);
            barFill.setBackgroundColor(UiStyles.COLOR_PINK);
            int fullW = getResources().getDisplayMetrics().widthPixels - UiStyles.dp(this, 64);
            barBg.addView(barFill, new FrameLayout.LayoutParams((fullW * pct) / 100, UiStyles.dp(this, 4)));
            card.addView(barBg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 4)));
        }

        if (isReady) {
            card.setOnClickListener(v -> openPlayer(targetEp.id));
        }
        return card;
    }

    private Models.EpisodeItem findResumeTarget(List<Models.EpisodeItem> allEps, Models.WatchProgress wp) {
        List<Models.EpisodeItem> ready = new ArrayList<>();
        for (Models.EpisodeItem ep : allEps) {
            if ("READY".equals(ep.status) && ep.localPath != null && new File(ep.localPath).exists()) {
                ready.add(ep);
            }
        }
        if (ready.isEmpty()) return null;
        if (wp != null) {
            boolean finished = wp.durationMs > 0 && wp.positionMs >= wp.durationMs * 0.95;
            if (!finished) {
                for (Models.EpisodeItem ep : ready) {
                    if (ep.seasonNum == wp.seasonNum && ep.episodeNum == wp.episodeNum && ep.language.equalsIgnoreCase(wp.language)) {
                        return ep;
                    }
                }
                for (Models.EpisodeItem ep : ready) {
                    if (ep.seasonNum == wp.seasonNum && ep.episodeNum == wp.episodeNum) return ep;
                }
            } else {
                Models.EpisodeItem next = LibraryRepository.get(this).findNextReadyEpisode(animeSlug, wp.seasonNum, wp.episodeNum, wp.language);
                if (next != null) return next;
            }
        }
        return ready.get(0);
    }

    private void openPlayer(String episodeId) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("episode_id", episodeId);
        startActivity(i);
    }

    private void triggerAddMoreEpisodes(Models.AnimeItem anime) {
        if (anime.sourceUrl != null && anime.sourceUrl.startsWith("http")) {
            DownloadPickerHelper.resolveAndShowOptionsFromUrl(this, anime.sourceUrl);
            return;
        }
        Models.SearchResult sr = AnimeSearchEngine.findInCatalogByIdOrSlug(this, 0, anime.slug);
        if (sr == null) sr = AnimeSearchEngine.findInCatalogByIdOrSlug(this, 0, anime.title);
        if (sr != null) {
            DownloadPickerHelper.resolveAndShowOptionsFromSearch(this, sr);
        } else {
            List<Models.SearchResult> list = AnimeSearchEngine.searchAnimes(this, anime.title);
            if (!list.isEmpty()) {
                DownloadPickerHelper.resolveAndShowOptionsFromSearch(this, list.get(0));
            } else {
                DownloadPickerHelper.showPasteUrlDialog(this);
            }
        }
    }

    private void confirmDeleteAnime() {
        new AlertDialog.Builder(this)
                .setTitle("Supprimer cet animé ?")
                .setMessage("Tous les épisodes téléchargés sur le téléphone pour cet animé seront supprimés pour libérer l'espace.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Supprimer", (d, w) -> {
                    LibraryRepository.get(this).deleteAnimeCompletely(animeSlug);
                    Toast.makeText(this, "Animé supprimé du téléphone.", Toast.LENGTH_SHORT).show();
                    finish();
                })
                .show();
    }
}
