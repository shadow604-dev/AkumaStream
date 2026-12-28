package com.miku.flix.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.bumptech.glide.Glide;
import com.miku.flix.data.LibraryRepository;
import com.miku.flix.data.Models;
import com.miku.flix.engine.EpisodeDownloadService;
import com.miku.flix.engine.UniversalAnimeExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class DownloadPickerHelper {

    public static void showPasteUrlDialog(Activity activity) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(activity, 20);
        box.setPadding(p, p, p, p);
        box.setBackgroundColor(UiStyles.COLOR_CARD);

        TextView title = new TextView(activity);
        title.setText("🔗 Ajouter un animé par lien");
        title.setTextColor(UiStyles.COLOR_TEXT);
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);

        TextView sub = new TextView(activity);
        sub.setText("Compatible Anime-Sama, FRAnime, VoirAnime, Crunchyroll ou lien lecteur direct.");
        sub.setTextColor(UiStyles.COLOR_MUTED);
        sub.setTextSize(13f);
        sub.setPadding(0, UiStyles.dp(activity, 6), 0, UiStyles.dp(activity, 14));
        box.addView(sub);

        EditText input = new EditText(activity);
        input.setHint("https://anime-sama.tv/catalogue/...");
        input.setHintTextColor(UiStyles.COLOR_MUTED);
        input.setTextColor(UiStyles.COLOR_TEXT);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setPadding(UiStyles.dp(activity, 12), UiStyles.dp(activity, 12), UiStyles.dp(activity, 12), UiStyles.dp(activity, 12));
        input.setBackground(UiStyles.roundedBg(activity, UiStyles.COLOR_BG, UiStyles.COLOR_BORDER, 10));
        box.addView(input);

        AlertDialog dlg = new AlertDialog.Builder(activity)
                .setView(box)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Analyser", null)
                .create();

        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String url = input.getText().toString().trim();
            if (url.isEmpty()) {
                Toast.makeText(activity, "Colle un lien valide.", Toast.LENGTH_SHORT).show();
                return;
            }
            dlg.dismiss();
            resolveAndShowOptionsFromUrl(activity, url);
        }));
        dlg.show();
    }

    public static void resolveAndShowOptionsFromUrl(Activity activity, String url) {
        AlertDialog loader = UiStyles.showModernLoadingDialog(
                activity,
                "Analyse de l'animé...",
                "Détection des saisons & langues disponibles"
        );
        new Thread(() -> {
            try {
                Models.ResolvedAnimeSource resolved = UniversalAnimeExtractor.resolveFromUrl(activity, url);
                activity.runOnUiThread(() -> {
                    loader.dismiss();
                    showDownloadConfigDialog(activity, resolved);
                });
            } catch (UniversalAnimeExtractor.CloudflareBlockedException cf) {
                activity.runOnUiThread(() -> {
                    loader.dismiss();
                    CloudflareSessionDialog.show(activity, cf.blockedUrl, () -> resolveAndShowOptionsFromUrl(activity, url));
                });
            } catch (Exception e) {
                activity.runOnUiThread(() -> {
                    loader.dismiss();
                    Toast.makeText(activity, "Erreur analyse : " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    public static void resolveAndShowOptionsFromSearch(Activity activity, Models.SearchResult sr) {
        Models.ResolvedAnimeSource cached = UniversalAnimeExtractor.getCachedResolved(sr);
        if (cached != null) {
            showDownloadConfigDialog(activity, cached);
            return;
        }
        AlertDialog loader = UiStyles.showModernLoadingDialog(
                activity,
                sr.title,
                "Recherche des saisons & lecteurs (FRAnime • Anime-Sama • VoirAnime)"
        );
        new Thread(() -> {
            try {
                Models.ResolvedAnimeSource resolved = UniversalAnimeExtractor.resolveFromSearchResult(activity, sr);
                activity.runOnUiThread(() -> {
                    loader.dismiss();
                    showDownloadConfigDialog(activity, resolved);
                });
            } catch (Exception e) {
                activity.runOnUiThread(() -> {
                    loader.dismiss();
                    Toast.makeText(activity, "Erreur : " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    public static void showDownloadConfigDialog(Activity activity, Models.ResolvedAnimeSource resolved) {
        if (resolved == null || resolved.seasons.isEmpty()) {
            Toast.makeText(activity, "Aucune saison trouvée pour cet animé.", Toast.LENGTH_SHORT).show();
            return;
        }

        LinearLayout shell = new LinearLayout(activity);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackground(UiStyles.roundedBg(activity, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 22));

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(activity, 18);
        root.setPadding(p, p, p, UiStyles.dp(activity, 10));
        scroll.addView(root);
        shell.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Hero Header avec pochette arrondie + titre + badge saisons + bouton favori
        LinearLayout headerRow = new LinearLayout(activity);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(0, 0, 0, UiStyles.dp(activity, 14));

        if (resolved.coverUrl != null && resolved.coverUrl.startsWith("http")) {
            ImageView coverIv = new ImageView(activity);
            coverIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            coverIv.setBackgroundColor(UiStyles.COLOR_ELEVATED);
            coverIv.setClipToOutline(true);
            coverIv.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), UiStyles.dp(activity, 12));
                }
            });
            Glide.with(activity).load(resolved.coverUrl).into(coverIv);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(UiStyles.dp(activity, 54), UiStyles.dp(activity, 76));
            cLp.setMarginEnd(UiStyles.dp(activity, 12));
            headerRow.addView(coverIv, cLp);
        }

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(activity);
        title.setText(resolved.title);
        title.setTextColor(UiStyles.COLOR_TEXT);
        title.setTextSize(17.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(title);

        TextView subBadge = UiStyles.makeBadge(activity,
                resolved.seasons.size() + (resolved.seasons.size() > 1 ? " saisons" : " saison"),
                UiStyles.COLOR_ELEVATED, UiStyles.COLOR_PURPLE);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = UiStyles.dp(activity, 6);
        titleCol.addView(subBadge, sbLp);

        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.setMarginEnd(UiStyles.dp(activity, 10));
        headerRow.addView(titleCol, titleLp);

        LibraryRepository wlRepo = LibraryRepository.get(activity);
        boolean inWlInit = wlRepo.isInWatchlist(resolved.slug);
        TextView btnStar = new TextView(activity);
        btnStar.setText(inWlInit ? "⭐" : "☆");
        btnStar.setTextSize(18f);
        btnStar.setTextColor(inWlInit ? Color.parseColor("#FACC15") : Color.WHITE);
        btnStar.setPadding(UiStyles.dp(activity, 11), UiStyles.dp(activity, 8), UiStyles.dp(activity, 11), UiStyles.dp(activity, 8));
        btnStar.setBackground(UiStyles.roundedBg(activity, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 14));
        btnStar.setOnClickListener(v -> {
            boolean nowIn = wlRepo.toggleWatchlist(resolved.slug, resolved.title, resolved.coverUrl, resolved.synopsis, resolved.originUrl);
            btnStar.setText(nowIn ? "⭐" : "☆");
            btnStar.setTextColor(nowIn ? Color.parseColor("#FACC15") : Color.WHITE);
            Toast.makeText(activity, nowIn ? "⭐ Ajouté à ta Watchlist !" : "Retiré de la Watchlist", Toast.LENGTH_SHORT).show();
            if (activity instanceof MainActivity) {
                ((MainActivity) activity).refreshWatchlistAndSearchStars();
            }
        });
        headerRow.addView(btnStar);
        root.addView(headerRow);

        // Carte 1 : Saisons
        LinearLayout seasonCard = new LinearLayout(activity);
        seasonCard.setOrientation(LinearLayout.VERTICAL);
        seasonCard.setPadding(UiStyles.dp(activity, 12), UiStyles.dp(activity, 10), UiStyles.dp(activity, 12), UiStyles.dp(activity, 12));
        seasonCard.setBackground(UiStyles.roundedBg(activity, Color.parseColor("#080D18"), UiStyles.COLOR_BORDER, 16));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.bottomMargin = UiStyles.dp(activity, 10);

        TextView lblSeason = new TextView(activity);
        lblSeason.setText("📺 Saison à télécharger");
        lblSeason.setTextColor(UiStyles.COLOR_TEXT);
        lblSeason.setTextSize(13f);
        lblSeason.setTypeface(Typeface.DEFAULT_BOLD);
        lblSeason.setPadding(0, 0, 0, UiStyles.dp(activity, 8));
        seasonCard.addView(lblSeason);

        android.widget.HorizontalScrollView seasonScroll = new android.widget.HorizontalScrollView(activity);
        seasonScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout seasonTabsRow = new LinearLayout(activity);
        seasonTabsRow.setOrientation(LinearLayout.HORIZONTAL);
        seasonScroll.addView(seasonTabsRow);
        seasonCard.addView(seasonScroll);
        root.addView(seasonCard, scLp);

        // Carte 2 : Langues détectées
        LinearLayout langCard = new LinearLayout(activity);
        langCard.setOrientation(LinearLayout.VERTICAL);
        langCard.setPadding(UiStyles.dp(activity, 12), UiStyles.dp(activity, 10), UiStyles.dp(activity, 12), UiStyles.dp(activity, 10));
        langCard.setBackground(UiStyles.roundedBg(activity, Color.parseColor("#080D18"), UiStyles.COLOR_BORDER, 16));
        LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lcLp.bottomMargin = UiStyles.dp(activity, 10);

        TextView lblLang = new TextView(activity);
        lblLang.setText("🗣️ Langue audio");
        lblLang.setTextColor(UiStyles.COLOR_TEXT);
        lblLang.setTextSize(13f);
        lblLang.setTypeface(Typeface.DEFAULT_BOLD);
        lblLang.setPadding(0, 0, 0, UiStyles.dp(activity, 4));
        langCard.addView(lblLang);

        RadioGroup rgLang = new RadioGroup(activity);
        langCard.addView(rgLang);
        root.addView(langCard, lcLp);

        // Carte 3 : Épisodes
        LinearLayout epCard = new LinearLayout(activity);
        epCard.setOrientation(LinearLayout.VERTICAL);
        epCard.setPadding(UiStyles.dp(activity, 12), UiStyles.dp(activity, 10), UiStyles.dp(activity, 12), UiStyles.dp(activity, 12));
        epCard.setBackground(UiStyles.roundedBg(activity, Color.parseColor("#080D18"), UiStyles.COLOR_BORDER, 16));

        TextView lblEps = new TextView(activity);
        lblEps.setText("🎞️ Épisodes détectés");
        lblEps.setTextColor(UiStyles.COLOR_TEXT);
        lblEps.setTextSize(13f);
        lblEps.setTypeface(Typeface.DEFAULT_BOLD);
        lblEps.setPadding(0, 0, 0, UiStyles.dp(activity, 8));
        epCard.addView(lblEps);

        LinearLayout quickRow = new LinearLayout(activity);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        quickRow.setPadding(0, 0, 0, UiStyles.dp(activity, 8));

        TextView btnSelectAll = new TextView(activity);
        btnSelectAll.setText("✓ Tout");
        btnSelectAll.setTextColor(UiStyles.COLOR_ON_YELLOW);
        btnSelectAll.setTextSize(12f);
        btnSelectAll.setTypeface(Typeface.DEFAULT_BOLD);
        btnSelectAll.setPadding(UiStyles.dp(activity, 12), UiStyles.dp(activity, 6), UiStyles.dp(activity, 12), UiStyles.dp(activity, 6));
        btnSelectAll.setBackground(UiStyles.roundedBg(activity, UiStyles.COLOR_PURPLE, UiStyles.COLOR_PURPLE, 12));

        TextView btnSelectNone = new TextView(activity);
        btnSelectNone.setText("✕ Aucun");
        btnSelectNone.setTextColor(UiStyles.COLOR_TEXT);
        btnSelectNone.setTextSize(12f);
        btnSelectNone.setTypeface(Typeface.DEFAULT_BOLD);
        btnSelectNone.setPadding(UiStyles.dp(activity, 12), UiStyles.dp(activity, 6), UiStyles.dp(activity, 12), UiStyles.dp(activity, 6));
        btnSelectNone.setBackground(UiStyles.roundedBg(activity, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 12));
        LinearLayout.LayoutParams noneLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noneLp.setMarginStart(UiStyles.dp(activity, 8));

        quickRow.addView(btnSelectAll);
        quickRow.addView(btnSelectNone, noneLp);
        epCard.addView(quickRow);

        LinearLayout epGridContainer = new LinearLayout(activity);
        epGridContainer.setOrientation(LinearLayout.VERTICAL);
        epCard.addView(epGridContainer);

        TextView tvSelectionSummary = new TextView(activity);
        tvSelectionSummary.setTextColor(UiStyles.COLOR_PURPLE);
        tvSelectionSummary.setTextSize(12.5f);
        tvSelectionSummary.setTypeface(Typeface.DEFAULT_BOLD);
        tvSelectionSummary.setPadding(0, UiStyles.dp(activity, 8), 0, 0);
        epCard.addView(tvSelectionSummary);
        root.addView(epCard);

        // Barre d'action arrondie en bas
        View divider = new View(activity);
        divider.setBackgroundColor(UiStyles.COLOR_BORDER);
        shell.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(activity, 1)));

        LinearLayout actionBar = new LinearLayout(activity);
        actionBar.setOrientation(LinearLayout.HORIZONTAL);
        actionBar.setPadding(p, UiStyles.dp(activity, 12), p, UiStyles.dp(activity, 14));

        TextView btnCancel = new TextView(activity);
        btnCancel.setText("Annuler");
        btnCancel.setTextColor(UiStyles.COLOR_MUTED);
        btnCancel.setTextSize(14f);
        btnCancel.setTypeface(Typeface.DEFAULT_BOLD);
        btnCancel.setGravity(Gravity.CENTER);
        btnCancel.setPadding(UiStyles.dp(activity, 14), UiStyles.dp(activity, 12), UiStyles.dp(activity, 14), UiStyles.dp(activity, 12));
        btnCancel.setBackground(UiStyles.roundedBg(activity, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 14));
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f);
        cancelLp.setMarginEnd(UiStyles.dp(activity, 8));
        actionBar.addView(btnCancel, cancelLp);

        TextView btnStream = new TextView(activity);
        btnStream.setText("▶ Stream");
        btnStream.setTextColor(Color.WHITE);
        btnStream.setTextSize(14f);
        btnStream.setTypeface(Typeface.DEFAULT_BOLD);
        btnStream.setGravity(Gravity.CENTER);
        btnStream.setPadding(UiStyles.dp(activity, 12), UiStyles.dp(activity, 12), UiStyles.dp(activity, 12), UiStyles.dp(activity, 12));
        btnStream.setBackground(UiStyles.roundedBg(activity, Color.parseColor("#1D4ED8"), Color.parseColor("#60A5FA"), 14));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f);
        stLp.setMarginEnd(UiStyles.dp(activity, 8));
        actionBar.addView(btnStream, stLp);

        TextView btnConfirmDownload = new TextView(activity);
        btnConfirmDownload.setText("📥 Télécharger");
        btnConfirmDownload.setTextColor(Color.WHITE);
        btnConfirmDownload.setTextSize(14f);
        btnConfirmDownload.setTypeface(Typeface.DEFAULT_BOLD);
        btnConfirmDownload.setGravity(Gravity.CENTER);
        btnConfirmDownload.setPadding(UiStyles.dp(activity, 12), UiStyles.dp(activity, 12), UiStyles.dp(activity, 12), UiStyles.dp(activity, 12));
        btnConfirmDownload.setBackground(UiStyles.gradientButtonBg(activity, UiStyles.COLOR_PURPLE, UiStyles.COLOR_PINK, 14));
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f);
        actionBar.addView(btnConfirmDownload, dlLp);
        shell.addView(actionBar);

        final int[] activeTabIdx = new int[]{0};
        final java.util.Map<Integer, java.util.Set<Integer>> savedEpsBySeason = new java.util.LinkedHashMap<>();
        final java.util.Set<Integer> customizedSeasons = new java.util.HashSet<>();
        final java.util.Map<Integer, Integer> savedLangCheckedBySeason = new java.util.LinkedHashMap<>();

        final java.util.Set<Integer> selectedEpisodes = new java.util.TreeSet<>();
        final List<String> currentSeasonLangs = new ArrayList<>();
        final int[] currentMaxEp = new int[]{1};
        final boolean[] isAllSeasonsMode = new boolean[]{false};
        final boolean[] suppressLangEvent = new boolean[]{false};

        final Runnable[] renderSeasonTabsRef = new Runnable[1];

        final Runnable updateSummary = () -> {
            if (renderSeasonTabsRef[0] != null) renderSeasonTabsRef[0].run();
            if (isAllSeasonsMode[0]) {
                tvSelectionSummary.setText("🔥 Toutes les saisons sélectionnées (" + resolved.seasons.size() + " saisons complètes)");
                return;
            }
            // Sauvegarder l'état courant de la saison active
            savedEpsBySeason.put(activeTabIdx[0], new java.util.TreeSet<>(selectedEpisodes));

            if (!customizedSeasons.isEmpty() && !(customizedSeasons.size() == 1 && customizedSeasons.contains(activeTabIdx[0]))) {
                StringBuilder multi = new StringBuilder("✅ Sélection multi-saisons : ");
                int totalCount = 0;
                int parts = 0;
                for (int sIdx = 0; sIdx < resolved.seasons.size(); sIdx++) {
                    java.util.Set<Integer> eps = (sIdx == activeTabIdx[0]) ? selectedEpisodes : savedEpsBySeason.get(sIdx);
                    if (eps == null || eps.isEmpty()) continue;
                    if (!customizedSeasons.contains(sIdx) && sIdx != activeTabIdx[0]) continue;
                    if (parts > 0) multi.append(" • ");
                    multi.append("S").append(resolved.seasons.get(sIdx).seasonNum).append(" (").append(eps.size()).append(" ép.)");
                    totalCount += eps.size();
                    parts++;
                }
                if (totalCount == 0) {
                    tvSelectionSummary.setText("⚠️ Aucun épisode sélectionné (touche les numéros ci-dessus)");
                } else {
                    tvSelectionSummary.setText(multi.toString());
                }
                return;
            }

            if (selectedEpisodes.isEmpty()) {
                tvSelectionSummary.setText("⚠️ Aucun épisode sélectionné (touche les numéros ci-dessus)");
            } else if (selectedEpisodes.size() == currentMaxEp[0]) {
                tvSelectionSummary.setText("✅ Toute la saison sélectionnée (" + selectedEpisodes.size() + " épisode(s))");
            } else {
                StringBuilder sb = new StringBuilder();
                int shown = 0;
                for (int ep : selectedEpisodes) {
                    if (shown > 0) sb.append(", ");
                    if (shown >= 12) {
                        sb.append("...");
                        break;
                    }
                    sb.append(ep);
                    shown++;
                }
                tvSelectionSummary.setText("✅ " + selectedEpisodes.size() + " épisode(s) sélectionné(s) : " + sb);
            }
        };

        final Runnable rebuildEpisodeGrid = () -> {
            epGridContainer.removeAllViews();
            if (isAllSeasonsMode[0]) {
                quickRow.setVisibility(android.view.View.GONE);
                lblEps.setText("🎞️ Épisodes : toutes les saisons seront téléchargées");
                updateSummary.run();
                return;
            }
            quickRow.setVisibility(android.view.View.VISIBLE);
            int maxEp = Math.max(1, currentMaxEp[0]);
            lblEps.setText("🎞️ " + maxEp + " épisode(s) — touche pour cocher, appui long pour ▶ streamer :");

            int cols = 6;
            LinearLayout row = null;
            for (int ep = 1; ep <= maxEp; ep++) {
                if ((ep - 1) % cols == 0) {
                    row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rLp.bottomMargin = UiStyles.dp(activity, 6);
                    epGridContainer.addView(row, rLp);
                }
                final int epNum = ep;
                TextView chip = new TextView(activity);
                chip.setText(String.valueOf(epNum));
                chip.setGravity(Gravity.CENTER);
                chip.setTextSize(13f);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setPadding(0, UiStyles.dp(activity, 8), 0, UiStyles.dp(activity, 8));

                Runnable styleChip = () -> {
                    boolean sel = selectedEpisodes.contains(epNum);
                    chip.setTextColor(sel ? UiStyles.COLOR_ON_YELLOW : UiStyles.COLOR_MUTED);
                    chip.setBackground(UiStyles.roundedBg(activity,
                            sel ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_BG,
                            sel ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_BORDER, 8));
                };
                styleChip.run();

                chip.setOnClickListener(v -> {
                    customizedSeasons.add(activeTabIdx[0]);
                    if (selectedEpisodes.contains(epNum)) selectedEpisodes.remove(epNum);
                    else selectedEpisodes.add(epNum);
                    styleChip.run();
                    updateSummary.run();
                });

                chip.setOnLongClickListener(v -> {
                    int sIdx = Math.max(0, Math.min(activeTabIdx[0], resolved.seasons.size() - 1));
                    Models.SeasonSource ss = resolved.seasons.get(sIdx);
                    int cId = rgLang.getCheckedRadioButtonId();
                    String lang = currentSeasonLangs.get(0);
                    if (cId >= 1000 && cId < 2000) {
                        int lIdx = cId - 1000;
                        if (lIdx >= 0 && lIdx < currentSeasonLangs.size()) lang = currentSeasonLangs.get(lIdx);
                    }
                    launchStreamingEpisode(activity, resolved, ss, epNum, lang);
                    return true;
                });

                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                cLp.setMarginEnd(UiStyles.dp(activity, 5));
                row.addView(chip, cLp);
            }
            int rem = maxEp % cols;
            if (rem != 0 && row != null) {
                for (int k = 0; k < cols - rem; k++) {
                    android.view.View spacer = new android.view.View(activity);
                    LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, 1, 1f);
                    sLp.setMarginEnd(UiStyles.dp(activity, 5));
                    row.addView(spacer, sLp);
                }
            }
            updateSummary.run();
        };

        btnSelectAll.setOnClickListener(v -> {
            customizedSeasons.add(activeTabIdx[0]);
            selectedEpisodes.clear();
            for (int i = 1; i <= currentMaxEp[0]; i++) selectedEpisodes.add(i);
            rebuildEpisodeGrid.run();
        });
        btnSelectNone.setOnClickListener(v -> {
            customizedSeasons.add(activeTabIdx[0]);
            selectedEpisodes.clear();
            rebuildEpisodeGrid.run();
        });

        final Runnable refreshForSelectedSeason = () -> {
            int selIdx = activeTabIdx[0];
            isAllSeasonsMode[0] = (resolved.seasons.size() > 1 && selIdx == resolved.seasons.size());

            // Collecter uniquement les langues réellement détectées pour la sélection
            currentSeasonLangs.clear();
            if (isAllSeasonsMode[0]) {
                for (Models.SeasonSource ss : resolved.seasons) {
                    if (!ss.availableLangs.isEmpty()) {
                        for (String l : ss.availableLangs) {
                            if (!currentSeasonLangs.contains(l)) currentSeasonLangs.add(l);
                        }
                    } else {
                        if (ss.hasVostfr && !currentSeasonLangs.contains("vostfr")) currentSeasonLangs.add("vostfr");
                        if (ss.hasVf && !currentSeasonLangs.contains("vf")) currentSeasonLangs.add("vf");
                    }
                }
            } else {
                Models.SeasonSource ss = resolved.seasons.get(Math.max(0, Math.min(selIdx, resolved.seasons.size() - 1)));
                if (!ss.availableLangs.isEmpty()) {
                    currentSeasonLangs.addAll(ss.availableLangs);
                } else {
                    if (ss.hasVostfr) currentSeasonLangs.add("vostfr");
                    if (ss.hasVf) currentSeasonLangs.add("vf");
                }
            }
            if (currentSeasonLangs.isEmpty()) currentSeasonLangs.add("vostfr");

            suppressLangEvent[0] = true;
            rgLang.clearCheck();
            rgLang.removeAllViews();
            for (int i = 0; i < currentSeasonLangs.size(); i++) {
                String code = currentSeasonLangs.get(i);
                RadioButton rb = new RadioButton(activity);
                rb.setText(Models.formatLangLabel(code));
                rb.setTextColor(UiStyles.COLOR_TEXT);
                rb.setId(1000 + i);
                rgLang.addView(rb);
            }
            if (currentSeasonLangs.size() > 1) {
                RadioButton rbAll = new RadioButton(activity);
                rbAll.setText("🌐 Toutes les langues (" + android.text.TextUtils.join(" + ", currentSeasonLangs).toUpperCase(Locale.ROOT) + ")");
                rbAll.setTextColor(UiStyles.COLOR_TEXT);
                rbAll.setId(2000);
                rgLang.addView(rbAll);
            }
            Integer prevLangChecked = savedLangCheckedBySeason.get(selIdx);
            int defaultPrefCheckId = 1000;
            String prefLang = LibraryRepository.get(activity).getPreferredLanguage();
            if ("both".equalsIgnoreCase(prefLang) && currentSeasonLangs.size() > 1) {
                defaultPrefCheckId = 2000;
            } else {
                for (int i = 0; i < currentSeasonLangs.size(); i++) {
                    if (currentSeasonLangs.get(i).equalsIgnoreCase(prefLang)) {
                        defaultPrefCheckId = 1000 + i;
                        break;
                    }
                }
            }
            int targetCheckId = (prevLangChecked != null && rgLang.findViewById(prevLangChecked) != null) ? prevLangChecked : defaultPrefCheckId;
            rgLang.check(targetCheckId);
            suppressLangEvent[0] = false;

            if (!isAllSeasonsMode[0]) {
                Models.SeasonSource ss = resolved.seasons.get(Math.max(0, Math.min(selIdx, resolved.seasons.size() - 1)));
                String activeLang = currentSeasonLangs.get(0);
                if (targetCheckId >= 1000 && targetCheckId < 2000) {
                    int lIdx = targetCheckId - 1000;
                    if (lIdx >= 0 && lIdx < currentSeasonLangs.size()) activeLang = currentSeasonLangs.get(lIdx);
                }
                currentMaxEp[0] = (targetCheckId == 2000) ? Math.max(1, ss.episodeCount) : ss.getEpisodeCountForLang(activeLang);
                selectedEpisodes.clear();
                java.util.Set<Integer> savedSet = savedEpsBySeason.get(selIdx);
                if (customizedSeasons.contains(selIdx) && savedSet != null) {
                    for (int ep : savedSet) {
                        if (ep >= 1 && ep <= currentMaxEp[0]) selectedEpisodes.add(ep);
                    }
                }
            }
            rebuildEpisodeGrid.run();
        };

        renderSeasonTabsRef[0] = () -> {
            seasonTabsRow.removeAllViews();
            int tabCount = resolved.seasons.size() + (resolved.seasons.size() > 1 ? 1 : 0);
            for (int i = 0; i < tabCount; i++) {
                final int idx = i;
                boolean active = (activeTabIdx[0] == idx);
                boolean isAll = (resolved.seasons.size() > 1 && idx == resolved.seasons.size());

                TextView tab = new TextView(activity);
                if (isAll) {
                    tab.setText("🔥 Toutes (" + resolved.seasons.size() + ")");
                } else {
                    Models.SeasonSource ss = resolved.seasons.get(idx);
                    String label = "Saison " + ss.seasonNum;
                    if (customizedSeasons.contains(idx)) {
                        java.util.Set<Integer> eps = (idx == activeTabIdx[0]) ? selectedEpisodes : savedEpsBySeason.get(idx);
                        int cnt = eps != null ? eps.size() : 0;
                        label += " (" + cnt + "/" + ss.episodeCount + ")";
                    } else {
                        label += " • " + ss.episodeCount + " ép.";
                    }
                    tab.setText(label);
                }
                tab.setTextColor(active ? UiStyles.COLOR_ON_YELLOW : UiStyles.COLOR_TEXT);
                tab.setTypeface(Typeface.DEFAULT_BOLD);
                tab.setTextSize(13f);
                tab.setPadding(UiStyles.dp(activity, 14), UiStyles.dp(activity, 9), UiStyles.dp(activity, 14), UiStyles.dp(activity, 9));
                tab.setBackground(UiStyles.roundedBg(activity,
                        active ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_ELEVATED,
                        active ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_BORDER, 10));

                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tLp.setMarginEnd(UiStyles.dp(activity, 8));
                tab.setOnClickListener(v -> {
                    if (activeTabIdx[0] == idx) return;
                    if (!isAllSeasonsMode[0]) {
                        savedEpsBySeason.put(activeTabIdx[0], new java.util.TreeSet<>(selectedEpisodes));
                        savedLangCheckedBySeason.put(activeTabIdx[0], rgLang.getCheckedRadioButtonId());
                    }
                    activeTabIdx[0] = idx;
                    refreshForSelectedSeason.run();
                });
                seasonTabsRow.addView(tab, tLp);
            }
        };

        rgLang.setOnCheckedChangeListener((group, checkedId) -> {
            if (suppressLangEvent[0] || isAllSeasonsMode[0]) return;
            savedLangCheckedBySeason.put(activeTabIdx[0], checkedId);
            int selIdx = activeTabIdx[0];
            Models.SeasonSource ss = resolved.seasons.get(Math.max(0, Math.min(selIdx, resolved.seasons.size() - 1)));
            int newMax;
            if (checkedId == 2000) {
                newMax = Math.max(1, ss.episodeCount);
            } else {
                int lIdx = checkedId - 1000;
                String lang = (lIdx >= 0 && lIdx < currentSeasonLangs.size()) ? currentSeasonLangs.get(lIdx) : currentSeasonLangs.get(0);
                newMax = ss.getEpisodeCountForLang(lang);
            }
            if (newMax != currentMaxEp[0]) {
                currentMaxEp[0] = newMax;
                if (!customizedSeasons.contains(selIdx)) {
                    selectedEpisodes.clear();
                } else {
                    java.util.Iterator<Integer> it = selectedEpisodes.iterator();
                    while (it.hasNext()) {
                        if (it.next() > newMax) it.remove();
                    }
                }
                rebuildEpisodeGrid.run();
            }
        });

        refreshForSelectedSeason.run();

        AlertDialog dlg = new AlertDialog.Builder(activity)
                .setView(shell)
                .create();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        btnCancel.setOnClickListener(v -> dlg.dismiss());
        btnStream.setOnClickListener(v -> {
            int sIdx = Math.max(0, Math.min(activeTabIdx[0], resolved.seasons.size() - 1));
            Models.SeasonSource ss = resolved.seasons.get(sIdx);
            int epNum = selectedEpisodes.isEmpty() ? 1 : selectedEpisodes.iterator().next();
            int cId = rgLang.getCheckedRadioButtonId();
            String lang = currentSeasonLangs.get(0);
            if (cId >= 1000 && cId < 2000) {
                int lIdx = cId - 1000;
                if (lIdx >= 0 && lIdx < currentSeasonLangs.size()) lang = currentSeasonLangs.get(lIdx);
            }
            launchStreamingEpisode(activity, resolved, ss, epNum, lang);
        });
        btnConfirmDownload.setOnClickListener(v -> {
            boolean hasMultiCustomized = false;
            for (int cIdx : customizedSeasons) {
                java.util.Set<Integer> eps = (cIdx == activeTabIdx[0]) ? selectedEpisodes : savedEpsBySeason.get(cIdx);
                if (eps != null && !eps.isEmpty()) {
                    hasMultiCustomized = true;
                    break;
                }
            }
            if (!isAllSeasonsMode[0] && selectedEpisodes.isEmpty() && !hasMultiCustomized) {
                Toast.makeText(activity, "Sélectionne au moins 1 épisode à télécharger.", Toast.LENGTH_SHORT).show();
                return;
            }
            dlg.dismiss();

            int selIdx = activeTabIdx[0];
            boolean allSeasons = (resolved.seasons.size() > 1 && selIdx == resolved.seasons.size());

            int checkedId = rgLang.getCheckedRadioButtonId();
            List<String> defaultLangs = new ArrayList<>();
            if (checkedId == 2000) {
                defaultLangs.addAll(currentSeasonLangs);
            } else {
                int lIdx = checkedId - 1000;
                if (lIdx >= 0 && lIdx < currentSeasonLangs.size()) {
                    defaultLangs.add(currentSeasonLangs.get(lIdx));
                } else {
                    defaultLangs.add(currentSeasonLangs.get(0));
                }
            }

            LibraryRepository repo = LibraryRepository.get(activity);
            repo.upsertAnime(resolved.slug, resolved.title, resolved.coverUrl, resolved.originUrl, resolved.synopsis);

            List<Models.EpisodeItem> toQueue = new ArrayList<>();
            if (allSeasons) {
                for (Models.SeasonSource ss : resolved.seasons) {
                    int maxE = defaultLangs.size() == 1 ? ss.getEpisodeCountForLang(defaultLangs.get(0)) : Math.max(1, ss.episodeCount);
                    for (int epNum = 1; epNum <= maxE; epNum++) {
                        for (String lang : defaultLangs) {
                            if (!ss.availableLangs.isEmpty() && !ss.availableLangs.contains(lang)) continue;
                            Models.EpisodeItem item = new Models.EpisodeItem();
                            item.id = LibraryRepository.buildEpisodeId(resolved.slug, ss.seasonNum, epNum, lang);
                            item.animeSlug = resolved.slug;
                            item.animeTitle = resolved.title;
                            item.coverUrl = resolved.coverUrl;
                            item.seasonNum = ss.seasonNum;
                            item.seasonName = ss.seasonName;
                            item.episodeNum = epNum;
                            item.language = lang;
                            item.franimeId = ss.franimeId > 0 ? ss.franimeId : resolved.franimeId;
                            item.sourcePageUrl = ss.getUrlForLang(lang);
                            toQueue.add(item);
                        }
                    }
                }
            } else {
                java.util.Set<Integer> seasonIndicesToDownload = new java.util.TreeSet<>(customizedSeasons);
                if (!selectedEpisodes.isEmpty()) seasonIndicesToDownload.add(selIdx);

                for (int sIdx : seasonIndicesToDownload) {
                    if (sIdx < 0 || sIdx >= resolved.seasons.size()) continue;
                    Models.SeasonSource ss = resolved.seasons.get(sIdx);
                    java.util.Set<Integer> epNums = (sIdx == selIdx) ? selectedEpisodes : savedEpsBySeason.get(sIdx);
                    if (epNums == null || epNums.isEmpty()) continue;

                    List<String> sLangs = new ArrayList<>();
                    Integer sLangId = (sIdx == selIdx) ? checkedId : savedLangCheckedBySeason.get(sIdx);
                    List<String> avail = !ss.availableLangs.isEmpty() ? ss.availableLangs : defaultLangs;
                    if (sLangId != null && sLangId == 2000) {
                        sLangs.addAll(avail);
                    } else if (sLangId != null && sLangId >= 1000 && (sLangId - 1000) < avail.size()) {
                        sLangs.add(avail.get(sLangId - 1000));
                    } else {
                        for (String dl : defaultLangs) {
                            if (avail.contains(dl)) sLangs.add(dl);
                        }
                        if (sLangs.isEmpty()) sLangs.add(avail.get(0));
                    }

                    for (int epNum : epNums) {
                        for (String lang : sLangs) {
                            if (!ss.availableLangs.isEmpty() && !ss.availableLangs.contains(lang)) continue;
                            Models.EpisodeItem item = new Models.EpisodeItem();
                            item.id = LibraryRepository.buildEpisodeId(resolved.slug, ss.seasonNum, epNum, lang);
                            item.animeSlug = resolved.slug;
                            item.animeTitle = resolved.title;
                            item.coverUrl = resolved.coverUrl;
                            item.seasonNum = ss.seasonNum;
                            item.seasonName = ss.seasonName;
                            item.episodeNum = epNum;
                            item.language = lang;
                            item.franimeId = ss.franimeId > 0 ? ss.franimeId : resolved.franimeId;
                            item.sourcePageUrl = ss.getUrlForLang(lang);
                            toQueue.add(item);
                        }
                    }
                }
            }

            EpisodeDownloadService.enqueueEpisodes(activity, toQueue);
            Toast.makeText(activity, "📥 " + toQueue.size() + " épisode(s) ajouté(s) aux téléchargements !", Toast.LENGTH_LONG).show();

            if (activity instanceof MainActivity) {
                ((MainActivity) activity).openDownloadsTab();
            } else {
                Intent home = new Intent(activity, MainActivity.class);
                home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                home.putExtra("open_tab", 2);
                activity.startActivity(home);
            }
        });
        dlg.show();
    }

    public static void launchStreamingEpisode(Activity activity, Models.ResolvedAnimeSource resolved, Models.SeasonSource ss, int epNum, String lang) {
        Models.EpisodeItem ep = new Models.EpisodeItem();
        ep.id = LibraryRepository.buildEpisodeId(resolved.slug, ss.seasonNum, epNum, lang);
        ep.animeSlug = resolved.slug;
        ep.animeTitle = resolved.title;
        ep.coverUrl = resolved.coverUrl;
        ep.seasonNum = ss.seasonNum;
        ep.seasonName = ss.seasonName;
        ep.episodeNum = epNum;
        ep.language = lang;
        ep.franimeId = resolved.franimeId;
        ep.sourcePageUrl = ss.getUrlForLang(lang);
        if (ep.sourcePageUrl == null || ep.sourcePageUrl.isEmpty()) ep.sourcePageUrl = resolved.originUrl;

        AlertDialog loader = UiStyles.showModernLoadingDialog(
                activity,
                "▶ Lancement du streaming...",
                resolved.title + " • S" + ss.seasonNum + " Ép." + epNum + " (" + lang.toUpperCase(Locale.ROOT) + ")"
        );
        new Thread(() -> {
            try {
                UniversalAnimeExtractor.StreamTarget target = UniversalAnimeExtractor.resolveEpisodeStream(activity, ep);
                activity.runOnUiThread(() -> {
                    loader.dismiss();
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    android.content.Intent intent = new android.content.Intent(activity, PlayerActivity.class);
                    intent.putExtra("episode_id", ep.id);
                    intent.putExtra("anime_slug", ep.animeSlug);
                    intent.putExtra("anime_title", ep.animeTitle);
                    intent.putExtra("cover_url", ep.coverUrl);
                    intent.putExtra("season_num", ep.seasonNum);
                    intent.putExtra("episode_num", ep.episodeNum);
                    intent.putExtra("language", ep.language);
                    intent.putExtra("stream_url", target.streamUrl);
                    intent.putExtra("stream_referer", target.referer);
                    intent.putExtra("stream_is_hls", target.isHls);
                    activity.startActivity(intent);
                });
            } catch (Exception e) {
                activity.runOnUiThread(() -> {
                    loader.dismiss();
                    Toast.makeText(activity, "❌ Streaming impossible : " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "StreamResolve").start();
    }

    private static List<Integer> parseEpisodeRange(String raw, int maxEp) {
        List<Integer> out = new ArrayList<>();
        int safeMax = Math.max(1, maxEp);
        if (raw == null || raw.isEmpty()) {
            for (int i = 1; i <= safeMax; i++) out.add(i);
            return out;
        }
        for (String part : raw.split("[,;\\s]+")) {
            if (part.isEmpty()) continue;
            try {
                if (part.contains("-")) {
                    String[] ab = part.split("-", 2);
                    int a = Math.max(1, Integer.parseInt(ab[0].trim()));
                    int b = Math.min(safeMax, Integer.parseInt(ab[1].trim()));
                    for (int k = a; k <= b; k++) {
                        if (!out.contains(k)) out.add(k);
                    }
                } else {
                    int v = Integer.parseInt(part.trim());
                    if (v >= 1 && v <= safeMax && !out.contains(v)) out.add(v);
                }
            } catch (Exception ignored) {
            }
        }
        if (out.isEmpty()) {
            for (int i = 1; i <= safeMax; i++) out.add(i);
        }
        return out;
    }
}
