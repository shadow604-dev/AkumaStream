package com.miku.flix.ui;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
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
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.miku.flix.data.LibraryRepository;
import com.miku.flix.data.Models;
import com.miku.flix.engine.AnimeSearchEngine;
import com.miku.flix.engine.ApkAutoUpdater;
import com.miku.flix.engine.EpisodeDownloadService;
import com.miku.flix.engine.UniversalAnimeExtractor;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity {

    private static final int TAB_LIBRARY = 0;
    private static final int TAB_SEARCH = 1;
    private static final int TAB_DOWNLOADS = 2;
    private static final int TAB_SETTINGS = 3;

    private int currentTab = TAB_LIBRARY;

    private FrameLayout rootOuterFrame;

    // Pages des 4 onglets
    private View pageLibrary;
    private View pageSearch;
    private View pageDownloads;
    private View pageSettings;

    // Onglets du bas
    private LinearLayout navTabLibrary;
    private LinearLayout navTabSearch;
    private LinearLayout navTabDownloads;
    private LinearLayout navTabSettings;
    private ImageView navIconLibrary, navIconSearch, navIconDownloads, navIconSettings;
    private TextView navLabelLibrary, navLabelSearch, navLabelDownloads, navLabelSettings;
    private View navIndicatorLibrary, navIndicatorSearch, navIndicatorDownloads, navIndicatorSettings;

    // Vues Onglet Téléchargements
    private LinearLayout downloadsTabContainer;
    private LinearLayout downloadsTabEmpty;
    private TextView btnCancelAllDownloads;
    private TextView downloadsTabCountBadge;
    private ImageView topAvatarView;
    private TextView topUsernameView;
    private LinearLayout topProfilePill;

    // Vues Onglet Bibliothèque
    private LinearLayout downloadsSection;
    private LinearLayout downloadsContainer;
    private LinearLayout continueSection;
    private LinearLayout continueHeroContainer;
    private LinearLayout continueRow;
    private LinearLayout watchlistSection;
    private LinearLayout watchlistRow;
    private LinearLayout watchedSection;
    private LinearLayout watchedRow;
    private LinearLayout libraryGridContainer;
    private TextView libraryCountBadge;
    private String currentLibraryFilter = "";

    // Vues Onglet Recherche
    private LinearLayout searchResultsContainer;
    private TextView searchSectionLabel;
    private LinearLayout searchFilterRow;
    private String activeSearchFilter = "ALL";
    private String lastSearchQuery = "";
    private final java.util.Map<String, ImageView> searchStarButtons = new java.util.HashMap<>();
    private boolean initialSearchLoaded = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService searchExec = Executors.newSingleThreadExecutor();
    private Runnable pendingSearch;

    // Vues Onglet Paramètres
    private TextView tvSettingsStorage;
    private RadioGroup rgSettingsQuality;

    private final ActivityResultLauncher<String> exportBackupLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), uri -> {
                if (uri == null) return;
                try (java.io.OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os != null) {
                        String json = LibraryRepository.get(this).exportBackupJson();
                        os.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        Toast.makeText(this, "✅ Sauvegarde exportée avec succès !", Toast.LENGTH_LONG).show();
                    }
                } catch (Exception e) {
                    Toast.makeText(this, "❌ Erreur export : " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });

    private final ActivityResultLauncher<String[]> importBackupLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                try (java.io.InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is != null) {
                        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
                        int[] counts = LibraryRepository.get(this).importBackupJson(baos.toString("UTF-8"));
                        refreshLibraryUi();
                        refreshSearchStars();
                        refreshSettingsStats();
                        Toast.makeText(this, "✅ Importé : " + counts[0] + " animé(s) Watchlist & " + counts[1] + " progression(s) !", Toast.LENGTH_LONG).show();
                    }
                } catch (Exception e) {
                    Toast.makeText(this, "❌ Erreur import : " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });

    private final BroadcastReceiver dlReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshLibraryUi();
            if (currentTab == TAB_SETTINGS) {
                refreshSettingsStats();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiStyles.applyTheme(LibraryRepository.get(this).getAppTheme());
        UiStyles.applySystemBars(this);
        requestNotifPermissionIfNeeded();
        setContentView(buildMainShell());
        int restoreTab = getIntent().getIntExtra("restore_tab", -1);
        if (restoreTab >= 0) {
            getIntent().removeExtra("restore_tab");
        } else if (savedInstanceState == null && rootOuterFrame != null) {
            UiStyles.showCrunchyrollSplash(this, rootOuterFrame);
        }

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (currentTab != TAB_LIBRARY) {
                    switchTab(TAB_LIBRARY);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        switchTab(restoreTab >= 0 ? restoreTab : TAB_LIBRARY);
        handleSharedIntent(getIntent());
        ApkAutoUpdater.checkForUpdate(this, false);
        preloadInBackground();
        DiscordAuthDialog.ensureLoggedIn(this, () -> {
            refreshTopProfilePill();
            com.miku.flix.data.ProgressSyncManager.syncInBackground(this, () -> runOnUiThread(() -> {
                refreshTopProfilePill();
                refreshLibraryUi();
                refreshSearchStars();
                refreshSettingsStats();
            }));
            refreshLibraryUi();
            refreshSettingsStats();
            if (!LibraryRepository.get(this).isOnboardingDone()) {
                OnboardingDialog.show(this, this::refreshSettingsStats);
            }
        });
    }

    private void preloadInBackground() {
        searchExec.execute(() -> {
            try {
                AnimeSearchEngine.ensureCatalogLoaded(getApplicationContext());
                List<Models.AnimeItem> wl = LibraryRepository.get(getApplicationContext()).getWatchlist();
                for (int i = 0; i < Math.min(wl.size(), 10); i++) {
                    Models.AnimeItem wa = wl.get(i);
                    Models.SearchResult sr = new Models.SearchResult();
                    sr.slug = wa.slug;
                    sr.title = wa.title;
                    sr.coverUrl = wa.coverUrl;
                    sr.synopsis = wa.synopsis;
                    sr.directUrl = wa.sourceUrl;
                    UniversalAnimeExtractor.preloadSearchResult(getApplicationContext(), sr);
                }
                List<Models.SearchResult> pop = AnimeSearchEngine.getPopularAnimes(getApplicationContext(), 8);
                for (Models.SearchResult sr : pop) {
                    UniversalAnimeExtractor.preloadSearchResult(getApplicationContext(), sr);
                }
            } catch (Exception ignored) {
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSharedIntent(intent);
    }

    private void handleSharedIntent(Intent intent) {
        if (intent != null && intent.getData() != null && "akumastream".equals(intent.getData().getScheme())) {
            DiscordAuthDialog.handleAuthDeepLink(this, intent.getData());
            intent.setData(null);
            return;
        }
        if (intent != null && intent.hasExtra("open_tab")) {
            int t = intent.getIntExtra("open_tab", -1);
            intent.removeExtra("open_tab");
            if (t >= 0 && t <= TAB_SETTINGS) {
                switchTab(t);
            }
        }
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (shared != null) {
                Matcher m = Pattern.compile("(https?://[^\\s]+)").matcher(shared);
                if (m.find()) {
                    String url = m.group(1);
                    intent.setAction(null);
                    DownloadPickerHelper.resolveAndShowOptionsFromUrl(this, url);
                }
            }
        }
    }

    private void requestNotifPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 901);
            }
        }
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
        if (LibraryRepository.get(this).isAutoDeleteWatched()) {
            LibraryRepository.get(this).purgeWatchedLocalFiles();
        }
        refreshLibraryUi();
        refreshSearchStars();
        refreshSettingsStats();
        ApkAutoUpdater.resumePendingInstallIfAllowed(this);
        ApkAutoUpdater.checkForUpdate(this, false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(dlReceiver);
        } catch (Exception ignored) {
        }
    }

    private View buildMainShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiStyles.COLOR_BG);

        // Barre supérieure épurée
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        int padH = UiStyles.dp(this, 16);
        int padV = UiStyles.dp(this, 13);
        topBar.setPadding(padH, padV, padH, padV);
        topBar.setBackgroundColor(UiStyles.COLOR_BAR);

        ImageView appLogoImg = new ImageView(this);
        appLogoImg.setImageResource(com.miku.flix.R.mipmap.ic_launcher_round);
        appLogoImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        int logoSz = UiStyles.dp(this, 42);
        LinearLayout.LayoutParams logoImgLp = new LinearLayout.LayoutParams(logoSz, logoSz);
        logoImgLp.setMarginEnd(UiStyles.dp(this, 10));
        topBar.addView(appLogoImg, logoImgLp);

        TextView logo = new TextView(this);
        logo.setText("AkumaStream");
        logo.setTextColor(UiStyles.COLOR_PURPLE);
        logo.setTextSize(21f);
        logo.setTypeface(Typeface.DEFAULT_BOLD);
        logo.setGravity(Gravity.CENTER_VERTICAL);
        UiStyles.attachShineSweep(logo, UiStyles.COLOR_PURPLE);
        topBar.addView(logo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        topProfilePill = new LinearLayout(this);
        topProfilePill.setOrientation(LinearLayout.HORIZONTAL);
        topProfilePill.setGravity(Gravity.CENTER_VERTICAL);
        topProfilePill.setPadding(UiStyles.dp(this, 8), UiStyles.dp(this, 5), UiStyles.dp(this, 12), UiStyles.dp(this, 5));
        topProfilePill.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 20));
        topProfilePill.setOnClickListener(v -> switchTab(TAB_SETTINGS));

        topAvatarView = new ImageView(this);
        int avSize = UiStyles.dp(this, 26);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(avSize, avSize);
        avLp.setMarginEnd(UiStyles.dp(this, 8));
        topProfilePill.addView(topAvatarView, avLp);

        topUsernameView = new TextView(this);
        topUsernameView.setTextColor(UiStyles.COLOR_TEXT);
        topUsernameView.setTextSize(12.5f);
        topUsernameView.setTypeface(Typeface.DEFAULT_BOLD);
        topUsernameView.setMaxLines(1);
        topUsernameView.setEllipsize(TextUtils.TruncateAt.END);
        topUsernameView.setMaxWidth(UiStyles.dp(this, 140));
        topProfilePill.addView(topUsernameView);

        topBar.addView(topProfilePill);
        refreshTopProfilePill();

        root.addView(topBar);

        View topDivider = new View(this);
        topDivider.setBackgroundColor(UiStyles.COLOR_BORDER);
        root.addView(topDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 1)));

        // Conteneur central des 4 pages
        FrameLayout centerFrame = new FrameLayout(this);
        pageLibrary = buildLibraryPage();
        pageSearch = buildSearchPage();
        pageDownloads = buildDownloadsPage();
        pageSettings = buildSettingsPage();

        centerFrame.addView(pageLibrary, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        centerFrame.addView(pageSearch, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        centerFrame.addView(pageDownloads, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        centerFrame.addView(pageSettings, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(centerFrame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Séparateur fin au-dessus de la barre d'onglets
        View divider = new View(this);
        divider.setBackgroundColor(UiStyles.COLOR_BORDER);
        root.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 1)));

        // Barre d'onglets fixe en bas (Bibliothèque | Recherche | En cours | Paramètres)
        LinearLayout bottomNav = new LinearLayout(this);
        bottomNav.setOrientation(LinearLayout.HORIZONTAL);
        bottomNav.setBackgroundColor(UiStyles.COLOR_BAR);
        bottomNav.setGravity(Gravity.CENTER);
        bottomNav.setPadding(UiStyles.dp(this, 8), UiStyles.dp(this, 6), UiStyles.dp(this, 8), UiStyles.dp(this, 8));

        navIconLibrary = new ImageView(this);
        navLabelLibrary = new TextView(this);
        navIndicatorLibrary = new View(this);
        navTabLibrary = createBottomTabItem("library", "Bibliothèque", navIconLibrary, navLabelLibrary, navIndicatorLibrary, () -> switchTab(TAB_LIBRARY));

        navIconSearch = new ImageView(this);
        navLabelSearch = new TextView(this);
        navIndicatorSearch = new View(this);
        navTabSearch = createBottomTabItem("search", "Recherche", navIconSearch, navLabelSearch, navIndicatorSearch, () -> switchTab(TAB_SEARCH));

        navIconDownloads = new ImageView(this);
        navLabelDownloads = new TextView(this);
        navIndicatorDownloads = new View(this);
        navTabDownloads = createBottomTabItem("download", "Téléchargement", navIconDownloads, navLabelDownloads, navIndicatorDownloads, () -> switchTab(TAB_DOWNLOADS));

        navIconSettings = new ImageView(this);
        navLabelSettings = new TextView(this);
        navIndicatorSettings = new View(this);
        navTabSettings = createBottomTabItem("settings", "Paramètres", navIconSettings, navLabelSettings, navIndicatorSettings, () -> switchTab(TAB_SETTINGS));

        bottomNav.addView(navTabLibrary, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bottomNav.addView(navTabSearch, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bottomNav.addView(navTabDownloads, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bottomNav.addView(navTabSettings, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        root.addView(bottomNav, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        UiStyles.applyFont(root);
        rootOuterFrame = new FrameLayout(this);
        rootOuterFrame.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return rootOuterFrame;
    }

    private LinearLayout createBottomTabItem(String iconName, String label, ImageView iconView, TextView labelView, View indicator, Runnable onClick) {
        LinearLayout tab = new LinearLayout(this);
        tab.setOrientation(LinearLayout.VERTICAL);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(UiStyles.dp(this, 6), UiStyles.dp(this, 4), UiStyles.dp(this, 6), UiStyles.dp(this, 4));

        LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(UiStyles.dp(this, 28), UiStyles.dp(this, 3));
        indLp.bottomMargin = UiStyles.dp(this, 4);
        indicator.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_PINK, 0, 3));
        tab.addView(indicator, indLp);

        iconView.setImageDrawable(UiIcons.get(this, iconName, 20, UiStyles.COLOR_MUTED));
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(UiStyles.dp(this, 22), UiStyles.dp(this, 22));
        tab.addView(iconView, icLp);

        labelView.setText(label);
        labelView.setTextSize(10.5f);
        labelView.setSingleLine(true);
        labelView.setEllipsize(TextUtils.TruncateAt.END);
        labelView.setGravity(Gravity.CENTER);
        labelView.setPadding(0, UiStyles.dp(this, 3), 0, 0);
        tab.addView(labelView);

        tab.setOnClickListener(v -> onClick.run());
        return tab;
    }

    private void switchTab(int tabIndex) {
        currentTab = tabIndex;
        View[] pages = new View[]{pageLibrary, pageSearch, pageDownloads, pageSettings};
        for (int i = 0; i < pages.length; i++) {
            View p = pages[i];
            if (i == tabIndex) {
                if (p.getVisibility() != View.VISIBLE) {
                    p.setAlpha(0.6f);
                    p.setVisibility(View.VISIBLE);
                    p.animate().alpha(1f).setDuration(150).start();
                }
            } else {
                p.setVisibility(View.GONE);
            }
        }

        styleBottomTab(tabIndex == TAB_LIBRARY, navTabLibrary, navIconLibrary, "library", navLabelLibrary, navIndicatorLibrary);
        styleBottomTab(tabIndex == TAB_SEARCH, navTabSearch, navIconSearch, "search", navLabelSearch, navIndicatorSearch);
        styleBottomTab(tabIndex == TAB_DOWNLOADS, navTabDownloads, navIconDownloads, "download", navLabelDownloads, navIndicatorDownloads);
        styleBottomTab(tabIndex == TAB_SETTINGS, navTabSettings, navIconSettings, "settings", navLabelSettings, navIndicatorSettings);

        if (tabIndex == TAB_LIBRARY || tabIndex == TAB_DOWNLOADS) {
            refreshLibraryUi();
        } else if (tabIndex == TAB_SEARCH) {
            if (!initialSearchLoaded) {
                initialSearchLoaded = true;
                triggerCatalogSearch("");
            } else {
                refreshSearchStars();
            }
        } else if (tabIndex == TAB_SETTINGS) {
            refreshSettingsStats();
        }
    }

    private void styleBottomTab(boolean active, LinearLayout container, ImageView iconView, String iconName, TextView label, View indicator) {
        indicator.setVisibility(active ? View.VISIBLE : View.INVISIBLE);
        int col = active ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_MUTED;
        iconView.setImageDrawable(UiIcons.get(this, iconName, 20, col));
        label.setTextColor(col);
        label.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        container.setBackground(active
                ? UiStyles.roundedBg(this, UiStyles.withAlpha(UiStyles.COLOR_PURPLE, 0x2E), 0, 12)
                : null);
    }

    // ==================== ONGLET 1 : BIBLIOTHÈQUE ====================

    private View buildLibraryPage() {
        int padH = UiStyles.dp(this, 16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padH, UiStyles.dp(this, 14), padH, UiStyles.dp(this, 24));
        scroll.addView(content);

        EditText filterBox = new EditText(this);
        filterBox.setHint("Filtrer mes animés téléchargés...");
        filterBox.setHintTextColor(UiStyles.COLOR_MUTED);
        filterBox.setTextColor(UiStyles.COLOR_TEXT);
        filterBox.setTextSize(14f);
        filterBox.setSingleLine(true);
        filterBox.setPadding(UiStyles.dp(this, 14), UiStyles.dp(this, 11), UiStyles.dp(this, 14), UiStyles.dp(this, 11));
        filterBox.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 10));
        filterBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                currentLibraryFilter = s.toString();
                refreshLibraryUi();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        content.addView(filterBox);

        downloadsSection = new LinearLayout(this);
        downloadsSection.setOrientation(LinearLayout.VERTICAL);
        downloadsSection.setPadding(0, UiStyles.dp(this, 16), 0, 0);
        downloadsSection.setVisibility(View.GONE);

        TextView dlHeader = new TextView(this);
        dlHeader.setText("Téléchargements en cours");
        UiIcons.setLeftIcon(dlHeader, "download", 18, UiStyles.COLOR_PURPLE);
        dlHeader.setTextColor(UiStyles.COLOR_TEXT);
        dlHeader.setTextSize(16f);
        dlHeader.setTypeface(Typeface.DEFAULT_BOLD);
        dlHeader.setGravity(Gravity.CENTER_VERTICAL);
        downloadsSection.addView(dlHeader);

        downloadsContainer = new LinearLayout(this);
        downloadsContainer.setOrientation(LinearLayout.VERTICAL);
        downloadsContainer.setPadding(0, UiStyles.dp(this, 8), 0, 0);
        downloadsSection.addView(downloadsContainer);
        content.addView(downloadsSection);

        continueSection = new LinearLayout(this);
        continueSection.setOrientation(LinearLayout.VERTICAL);
        continueSection.setPadding(0, UiStyles.dp(this, 18), 0, 0);
        continueSection.setVisibility(View.GONE);

        TextView contHeader = new TextView(this);
        contHeader.setText("Continuer à regarder");
        UiIcons.setLeftIcon(contHeader, "play", 18, UiStyles.COLOR_PURPLE);
        contHeader.setTextColor(UiStyles.COLOR_TEXT);
        contHeader.setTextSize(17f);
        contHeader.setTypeface(Typeface.DEFAULT_BOLD);
        contHeader.setGravity(Gravity.CENTER_VERTICAL);
        continueSection.addView(contHeader);

        continueHeroContainer = new LinearLayout(this);
        continueHeroContainer.setOrientation(LinearLayout.VERTICAL);
        continueHeroContainer.setPadding(0, UiStyles.dp(this, 10), 0, 0);
        continueSection.addView(continueHeroContainer);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setPadding(0, UiStyles.dp(this, 10), 0, 0);
        continueRow = new LinearLayout(this);
        continueRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(continueRow);
        continueSection.addView(hsv);
        content.addView(continueSection);

        LinearLayout libHeadRow = new LinearLayout(this);
        libHeadRow.setOrientation(LinearLayout.HORIZONTAL);
        libHeadRow.setGravity(Gravity.CENTER_VERTICAL);
        libHeadRow.setPadding(0, UiStyles.dp(this, 20), 0, UiStyles.dp(this, 12));

        TextView libTitle = new TextView(this);
        libTitle.setText("Ma Bibliothèque");
        UiIcons.setLeftIcon(libTitle, "library", 18, UiStyles.COLOR_PURPLE);
        libTitle.setTextColor(UiStyles.COLOR_TEXT);
        libTitle.setTextSize(17f);
        libTitle.setTypeface(Typeface.DEFAULT_BOLD);
        libTitle.setGravity(Gravity.CENTER_VERTICAL);
        libHeadRow.addView(libTitle);

        libraryCountBadge = UiStyles.makeBadge(this, "0", UiStyles.COLOR_PURPLE, UiStyles.COLOR_ON_YELLOW);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.setMarginStart(UiStyles.dp(this, 10));
        libHeadRow.addView(libraryCountBadge, bLp);
        content.addView(libHeadRow);

        libraryGridContainer = new LinearLayout(this);
        libraryGridContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(libraryGridContainer);

        watchlistSection = new LinearLayout(this);
        watchlistSection.setOrientation(LinearLayout.VERTICAL);
        watchlistSection.setPadding(0, UiStyles.dp(this, 20), 0, 0);
        watchlistSection.setVisibility(View.GONE);

        TextView wlHeader = new TextView(this);
        wlHeader.setText("Ma Watchlist");
        UiIcons.setLeftIcon(wlHeader, "star_filled", 18, Color.parseColor("#FACC15"));
        wlHeader.setTextColor(UiStyles.COLOR_TEXT);
        wlHeader.setTextSize(17f);
        wlHeader.setTypeface(Typeface.DEFAULT_BOLD);
        wlHeader.setGravity(Gravity.CENTER_VERTICAL);
        watchlistSection.addView(wlHeader);

        HorizontalScrollView wlHsv = new HorizontalScrollView(this);
        wlHsv.setHorizontalScrollBarEnabled(false);
        wlHsv.setPadding(0, UiStyles.dp(this, 10), 0, 0);
        watchlistRow = new LinearLayout(this);
        watchlistRow.setOrientation(LinearLayout.HORIZONTAL);
        wlHsv.addView(watchlistRow);
        watchlistSection.addView(wlHsv);
        content.addView(watchlistSection);

        watchedSection = new LinearLayout(this);
        watchedSection.setOrientation(LinearLayout.VERTICAL);
        watchedSection.setPadding(0, UiStyles.dp(this, 20), 0, 0);
        watchedSection.setVisibility(View.GONE);

        TextView wdHeader = new TextView(this);
        wdHeader.setText("Déjà vus");
        UiIcons.setLeftIcon(wdHeader, "check", 18, Color.parseColor("#10B981"));
        wdHeader.setTextColor(UiStyles.COLOR_TEXT);
        wdHeader.setTextSize(17f);
        wdHeader.setTypeface(Typeface.DEFAULT_BOLD);
        wdHeader.setGravity(Gravity.CENTER_VERTICAL);
        watchedSection.addView(wdHeader);

        HorizontalScrollView wdHsv = new HorizontalScrollView(this);
        wdHsv.setHorizontalScrollBarEnabled(false);
        wdHsv.setPadding(0, UiStyles.dp(this, 10), 0, 0);
        watchedRow = new LinearLayout(this);
        watchedRow.setOrientation(LinearLayout.HORIZONTAL);
        wdHsv.addView(watchedRow);
        watchedSection.addView(wdHsv);
        content.addView(watchedSection);

        return scroll;
    }

    private void refreshLibraryUi() {
        if (libraryGridContainer == null) return;
        LibraryRepository repo = LibraryRepository.get(this);

        List<Models.EpisodeItem> active = repo.getActiveOrQueuedDownloads();
        int liveCount = 0;
        for (Models.EpisodeItem e : active) {
            if (!"FAILED".equals(e.status)) liveCount++;
        }
        if (navLabelDownloads != null) {
            navLabelDownloads.setText(liveCount > 0 ? ("Téléch. (" + liveCount + ")") : "Téléchargement");
        }
        if (downloadsTabCountBadge != null) {
            downloadsTabCountBadge.setText(String.valueOf(active.size()));
        }
        if (btnCancelAllDownloads != null) {
            btnCancelAllDownloads.setVisibility(active.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (downloadsTabContainer != null && downloadsTabEmpty != null) {
            downloadsTabContainer.removeAllViews();
            if (active.isEmpty()) {
                downloadsTabEmpty.setVisibility(View.VISIBLE);
                downloadsTabContainer.setVisibility(View.GONE);
            } else {
                downloadsTabEmpty.setVisibility(View.GONE);
                downloadsTabContainer.setVisibility(View.VISIBLE);
                for (Models.EpisodeItem e : active) {
                    downloadsTabContainer.addView(buildDownloadRow(repo, e));
                }
            }
        }
        if (active.isEmpty()) {
            downloadsSection.setVisibility(View.GONE);
        } else {
            downloadsSection.setVisibility(View.VISIBLE);
            downloadsContainer.removeAllViews();
            int shown = Math.min(active.size(), 5);
            for (int i = 0; i < shown; i++) {
                downloadsContainer.addView(buildDownloadRow(repo, active.get(i)));
            }
            if (active.size() > shown) {
                TextView more = new TextView(this);
                more.setText("+ " + (active.size() - shown) + " autre(s) dans l'onglet ⬇️ Téléchargement");
                more.setTextColor(UiStyles.COLOR_MUTED);
                more.setTextSize(12f);
                more.setPadding(0, UiStyles.dp(this, 4), 0, 0);
                downloadsContainer.addView(more);
            }
        }

        List<Models.WatchProgress> cont = repo.getContinueWatchingList();
        if (cont.isEmpty()) {
            continueSection.setVisibility(View.GONE);
        } else {
            continueSection.setVisibility(View.VISIBLE);
            continueHeroContainer.removeAllViews();
            continueHeroContainer.addView(buildContinueHeroCard(repo, cont.get(0)));
            continueRow.removeAllViews();
            for (int i = 1; i < cont.size(); i++) {
                continueRow.addView(buildContinueCard(repo, cont.get(i)));
            }
            continueRow.setVisibility(cont.size() > 1 ? View.VISIBLE : View.GONE);
        }

        List<Models.AnimeItem> watchlist = repo.getWatchlist();
        if (watchlist.isEmpty()) {
            watchlistSection.setVisibility(View.GONE);
        } else {
            watchlistSection.setVisibility(View.VISIBLE);
            watchlistRow.removeAllViews();
            for (Models.AnimeItem wa : watchlist) {
                watchlistRow.addView(buildWatchlistCard(repo, wa));
            }
        }

        if (watchedSection != null && watchedRow != null) {
            List<Models.WatchProgress> watchedList = repo.getWatchedHistoryAnimes();
            if (watchedList.isEmpty()) {
                watchedSection.setVisibility(View.GONE);
            } else {
                watchedSection.setVisibility(View.VISIBLE);
                watchedRow.removeAllViews();
                for (Models.WatchProgress wp : watchedList) {
                    watchedRow.addView(buildWatchedHistoryCard(repo, wp));
                }
            }
        }

        List<Models.AnimeItem> animes = repo.getLibraryAnimes(currentLibraryFilter);
        libraryCountBadge.setText(String.valueOf(animes.size()));
        libraryGridContainer.removeAllViews();

        if (animes.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER);
            int p = UiStyles.dp(this, 28);
            empty.setPadding(p, p, p, p);
            empty.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 14));

            TextView tvEmpty = new TextView(this);
            tvEmpty.setText("Aucun animé téléchargé pour l'instant.\nVa dans l'onglet « Recherche » en bas pour chercher un animé et le télécharger automatiquement !");
            tvEmpty.setTextColor(UiStyles.COLOR_MUTED);
            tvEmpty.setGravity(Gravity.CENTER);
            tvEmpty.setTextSize(14f);
            empty.addView(tvEmpty);

            TextView cta = new TextView(this);
            cta.setText("Aller à la Recherche d'animés");
            UiIcons.setLeftIcon(cta, "search", 16, UiStyles.COLOR_ON_YELLOW);
            cta.setTextColor(UiStyles.COLOR_ON_YELLOW);
            cta.setGravity(Gravity.CENTER_VERTICAL);
            cta.setTypeface(Typeface.DEFAULT_BOLD);
            cta.setPadding(UiStyles.dp(this, 18), UiStyles.dp(this, 11), UiStyles.dp(this, 18), UiStyles.dp(this, 11));
            cta.setBackground(UiStyles.gradientButtonBg(this, UiStyles.COLOR_PURPLE, UiStyles.COLOR_PINK, 10));
            LinearLayout.LayoutParams ctaLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ctaLp.topMargin = UiStyles.dp(this, 16);
            cta.setOnClickListener(v -> switchTab(TAB_SEARCH));
            empty.addView(cta, ctaLp);

            libraryGridContainer.addView(empty);
            UiStyles.applyFont(pageLibrary);
            return;
        }

        for (int i = 0; i < animes.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = UiStyles.dp(this, 14);

            View c1 = buildAnimePosterCard(animes.get(i));
            LinearLayout.LayoutParams c1Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            c1Lp.setMarginEnd(UiStyles.dp(this, 7));
            row.addView(c1, c1Lp);

            if (i + 1 < animes.size()) {
                View c2 = buildAnimePosterCard(animes.get(i + 1));
                LinearLayout.LayoutParams c2Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                c2Lp.setMarginStart(UiStyles.dp(this, 7));
                row.addView(c2, c2Lp);
            } else {
                View spacer = new View(this);
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, 1, 1f);
                sLp.setMarginStart(UiStyles.dp(this, 7));
                row.addView(spacer, sLp);
            }
            libraryGridContainer.addView(row, rowLp);
        }
        UiStyles.applyFont(pageLibrary);
    }

    // ==================== ONGLET 2 : RECHERCHE ====================

    private View buildSearchPage() {
        int padH = UiStyles.dp(this, 16);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout headerBox = new LinearLayout(this);
        headerBox.setOrientation(LinearLayout.VERTICAL);
        headerBox.setPadding(padH, UiStyles.dp(this, 14), padH, UiStyles.dp(this, 8));

        LinearLayout searchPill = new LinearLayout(this);
        searchPill.setOrientation(LinearLayout.HORIZONTAL);
        searchPill.setGravity(Gravity.CENTER_VERTICAL);
        searchPill.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 4), UiStyles.dp(this, 10), UiStyles.dp(this, 4));
        searchPill.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_PURPLE, 14));

        ImageView searchIc = UiIcons.makeIconView(this, "search", 18, UiStyles.COLOR_PURPLE);
        LinearLayout.LayoutParams sicLp = new LinearLayout.LayoutParams(UiStyles.dp(this, 18), UiStyles.dp(this, 18));
        sicLp.setMarginEnd(UiStyles.dp(this, 10));
        searchPill.addView(searchIc, sicLp);

        EditText searchInput = new EditText(this);
        searchInput.setHint("Chercher un animé (Cyberpunk, Solo Leveling...)");
        searchInput.setHintTextColor(UiStyles.COLOR_MUTED);
        searchInput.setTextColor(UiStyles.COLOR_TEXT);
        searchInput.setTextSize(14.5f);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setPadding(0, UiStyles.dp(this, 9), 0, UiStyles.dp(this, 9));
        searchPill.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnClear = new TextView(this);
        btnClear.setText("✕");
        btnClear.setTextColor(UiStyles.COLOR_MUTED);
        btnClear.setTextSize(14f);
        btnClear.setTypeface(Typeface.DEFAULT_BOLD);
        btnClear.setPadding(UiStyles.dp(this, 8), UiStyles.dp(this, 4), UiStyles.dp(this, 4), UiStyles.dp(this, 4));
        btnClear.setVisibility(View.GONE);
        btnClear.setOnClickListener(v -> searchInput.setText(""));
        searchPill.addView(btnClear);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                btnClear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                if (pendingSearch != null) mainHandler.removeCallbacks(pendingSearch);
                final String q = s.toString();
                pendingSearch = () -> triggerCatalogSearch(q);
                mainHandler.postDelayed(pendingSearch, 400);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        headerBox.addView(searchPill);

        HorizontalScrollView filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterScroll.setPadding(0, UiStyles.dp(this, 10), 0, UiStyles.dp(this, 2));
        searchFilterRow = new LinearLayout(this);
        searchFilterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterScroll.addView(searchFilterRow);
        headerBox.addView(filterScroll);
        renderSearchFilterChips();

        searchSectionLabel = new TextView(this);
        searchSectionLabel.setText("Animés populaires (FRAnime • Anime-Sama • VoirAnime)");
        UiIcons.setLeftIcon(searchSectionLabel, "fire", 15, UiStyles.COLOR_PURPLE);
        searchSectionLabel.setTextColor(UiStyles.COLOR_MUTED);
        searchSectionLabel.setTextSize(13f);
        searchSectionLabel.setGravity(Gravity.CENTER_VERTICAL);
        searchSectionLabel.setPadding(0, UiStyles.dp(this, 10), 0, UiStyles.dp(this, 4));
        headerBox.addView(searchSectionLabel);

        wrap.addView(headerBox);

        ScrollView scroll = new ScrollView(this);
        searchResultsContainer = new LinearLayout(this);
        searchResultsContainer.setOrientation(LinearLayout.VERTICAL);
        searchResultsContainer.setPadding(padH, UiStyles.dp(this, 8), padH, UiStyles.dp(this, 24));
        scroll.addView(searchResultsContainer);
        wrap.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        return wrap;
    }

    private void renderSearchFilterChips() {
        if (searchFilterRow == null) return;
        searchFilterRow.removeAllViews();
        String[][] filters = new String[][]{
                {"Tous", "ALL"},
                {"VF", "VF"},
                {"VOSTFR", "VOSTFR"},
                {"En cours", "ONGOING"},
                {"Terminé", "FINISHED"},
                {"Action", "GENRE:Action"},
                {"Fantasy", "GENRE:Fantasy"},
                {"Shonen", "GENRE:Shonen"},
                {"Isekai", "GENRE:Isekai"},
                {"Comédie", "GENRE:Comédie"},
                {"Drame", "GENRE:Drame"}
        };
        for (String[] f : filters) {
            final String label = f[0];
            final String code = f[1];
            boolean active = code.equals(activeSearchFilter);
            TextView chip = new TextView(this);
            chip.setText(label);
            chip.setTextSize(12f);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setTextColor(active ? UiStyles.COLOR_ON_YELLOW : UiStyles.COLOR_MUTED);
            chip.setPadding(UiStyles.dp(this, 13), UiStyles.dp(this, 7), UiStyles.dp(this, 13), UiStyles.dp(this, 7));
            chip.setBackground(UiStyles.roundedBg(this,
                    active ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_CARD,
                    active ? UiStyles.COLOR_PURPLE : UiStyles.COLOR_BORDER, 16));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.setMarginEnd(UiStyles.dp(this, 8));
            chip.setOnClickListener(v -> {
                activeSearchFilter = code;
                renderSearchFilterChips();
                triggerCatalogSearch(lastSearchQuery);
            });
            searchFilterRow.addView(chip, cLp);
        }
    }

    private final java.util.concurrent.atomic.AtomicInteger searchSeq = new java.util.concurrent.atomic.AtomicInteger(0);

    private void triggerCatalogSearch(String q) {
        final String trimmed = q == null ? "" : q.trim();
        final int mySeq = searchSeq.incrementAndGet();
        lastSearchQuery = trimmed;
        searchSectionLabel.setText(trimmed.isEmpty() && "ALL".equals(activeSearchFilter)
                ? "Animés populaires — appuie sur une affiche pour télécharger"
                : "Recherche multi-sources" + (trimmed.isEmpty() ? "" : " pour « " + trimmed + " »") + "...");
        UiIcons.setLeftIcon(searchSectionLabel, trimmed.isEmpty() ? "fire" : "search", 15, UiStyles.COLOR_PURPLE);
        showSearchSkeleton();
        searchExec.execute(() -> {
            if (mySeq != searchSeq.get()) return;
            List<Models.SearchResult> res = AnimeSearchEngine.searchAnimes(this, trimmed, activeSearchFilter);
            mainHandler.post(() -> {
                if (mySeq != searchSeq.get()) return;
                renderSearchResults(trimmed, res);
            });
        });
    }

    private void renderSearchResults(String q, List<Models.SearchResult> items) {
        searchSectionLabel.setText(q.isEmpty()
                ? "Animés populaires (" + items.size() + ")"
                : items.size() + " résultat(s) pour « " + q + " »");
        UiIcons.setLeftIcon(searchSectionLabel, q.isEmpty() ? "fire" : "check", 15, q.isEmpty() ? UiStyles.COLOR_PURPLE : Color.parseColor("#10B981"));
        searchResultsContainer.removeAllViews();
        searchStarButtons.clear();

        if (items.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText("Aucun résultat trouvé. Tu peux aussi coller une URL avec « 🔗 Ajouter un lien » en haut !");
            tv.setTextColor(UiStyles.COLOR_MUTED);
            tv.setPadding(0, UiStyles.dp(this, 20), 0, 0);
            searchResultsContainer.addView(tv);
            return;
        }

        for (int i = 0; i < items.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = UiStyles.dp(this, 14);

            View c1 = buildSearchResultCard(items.get(i));
            LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp1.setMarginEnd(UiStyles.dp(this, 7));
            row.addView(c1, lp1);

            if (i + 1 < items.size()) {
                View c2 = buildSearchResultCard(items.get(i + 1));
                LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp2.setMarginStart(UiStyles.dp(this, 7));
                row.addView(c2, lp2);
            } else {
                View sp = new View(this);
                LinearLayout.LayoutParams lpS = new LinearLayout.LayoutParams(0, 1, 1f);
                lpS.setMarginStart(UiStyles.dp(this, 7));
                row.addView(sp, lpS);
            }
            searchResultsContainer.addView(row, rLp);
        }
        UiStyles.applyFont(searchResultsContainer);
    }

    private View buildSearchResultCard(Models.SearchResult sr) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 14));

        FrameLayout imgWrap = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(UiStyles.COLOR_ELEVATED);
        imgWrap.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 205)));
        if (sr.coverUrl != null && sr.coverUrl.startsWith("http")) {
            Glide.with(this).load(sr.coverUrl).into(iv);
        }

        LibraryRepository repo = LibraryRepository.get(this);
        boolean inWlNow = repo.isInWatchlist(sr.slug);
        ImageView btnWl = new ImageView(this);
        styleStarButton(btnWl, inWlNow);
        btnWl.setPadding(UiStyles.dp(this, 7), UiStyles.dp(this, 7), UiStyles.dp(this, 7), UiStyles.dp(this, 7));
        btnWl.setBackground(UiStyles.roundedBg(this, Color.parseColor("#B805070B"), UiStyles.COLOR_BORDER, 10));
        FrameLayout.LayoutParams wlLp = new FrameLayout.LayoutParams(UiStyles.dp(this, 32), UiStyles.dp(this, 32), Gravity.TOP | Gravity.END);
        wlLp.setMargins(0, UiStyles.dp(this, 8), UiStyles.dp(this, 8), 0);
        btnWl.setOnClickListener(v -> {
            boolean nowIn = repo.toggleWatchlist(sr.slug, sr.title, sr.coverUrl, sr.synopsis, sr.directUrl);
            styleStarButton(btnWl, nowIn);
            Toast.makeText(this, nowIn ? "Ajouté à ta Watchlist" : "Retiré de la Watchlist", Toast.LENGTH_SHORT).show();
            refreshLibraryUi();
        });
        if (sr.slug != null && !sr.slug.isEmpty()) {
            searchStarButtons.put(sr.slug, btnWl);
        }
        imgWrap.addView(btnWl, wlLp);

        View scrim = new View(this);
        scrim.setBackground(UiStyles.posterScrimBg());
        imgWrap.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 64), Gravity.BOTTOM));

        card.addView(imgWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 205)));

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
        if ("VOSTFR".equals(activeSearchFilter) && sr.hasVostfr) {
            TextView bVo = UiStyles.makeBadge(this, "VOSTFR", UiStyles.COLOR_PURPLE, UiStyles.COLOR_ON_YELLOW);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(UiStyles.dp(this, 5));
            badges.addView(bVo, lp);
        } else if (sr.hasVf) {
            TextView bVf = UiStyles.makeBadge(this, "VF", UiStyles.COLOR_PURPLE, UiStyles.COLOR_ON_YELLOW);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(UiStyles.dp(this, 5));
            badges.addView(bVf, lp);
        }
        body.addView(badges);

        card.addView(body);
        card.setOnClickListener(v -> DownloadPickerHelper.resolveAndShowOptionsFromSearch(this, sr));
        return card;
    }

    private void showSearchSkeleton() {
        if (searchResultsContainer == null) return;
        searchResultsContainer.removeAllViews();
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = UiStyles.dp(this, 14);
            for (int c = 0; c < 2; c++) {
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 14));
                View imgSkel = new View(this);
                imgSkel.setBackgroundColor(UiStyles.COLOR_ELEVATED);
                card.addView(imgSkel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 195)));
                View txtSkel = new View(this);
                txtSkel.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, 0, 6));
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(UiStyles.dp(this, 100), UiStyles.dp(this, 14));
                tLp.setMargins(UiStyles.dp(this, 10), UiStyles.dp(this, 10), UiStyles.dp(this, 10), UiStyles.dp(this, 12));
                card.addView(txtSkel, tLp);
                UiStyles.startShimmer(card);
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (c == 0) cLp.setMarginEnd(UiStyles.dp(this, 7));
                else cLp.setMarginStart(UiStyles.dp(this, 7));
                row.addView(card, cLp);
            }
            searchResultsContainer.addView(row, rLp);
        }
        UiStyles.applyFont(searchResultsContainer);
    }

    private void styleStarButton(ImageView btn, boolean inWatchlist) {
        btn.setImageDrawable(UiIcons.get(this, inWatchlist ? "star_filled" : "star_outline", 18,
                inWatchlist ? Color.parseColor("#FACC15") : Color.WHITE));
    }

    private void refreshSearchStars() {
        if (searchStarButtons.isEmpty()) return;
        LibraryRepository repo = LibraryRepository.get(this);
        for (java.util.Map.Entry<String, ImageView> en : searchStarButtons.entrySet()) {
            styleStarButton(en.getValue(), repo.isInWatchlist(en.getKey()));
        }
    }

    public void refreshWatchlistAndSearchStars() {
        if (LibraryRepository.get(this).isAutoDeleteWatched()) {
            LibraryRepository.get(this).purgeWatchedLocalFiles();
        }
        refreshLibraryUi();
        refreshSearchStars();
    }

    public void openDownloadsTab() {
        switchTab(TAB_DOWNLOADS);
    }

    // ==================== ONGLET 3 : TÉLÉCHARGEMENTS EN COURS ====================

    private View buildDownloadsPage() {
        int pad = UiStyles.dp(this, 16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, UiStyles.dp(this, 16), pad, UiStyles.dp(this, 28));
        scroll.addView(content);

        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        headRow.setPadding(0, 0, 0, UiStyles.dp(this, 14));

        TextView title = new TextView(this);
        title.setText("Téléchargements");
        UiIcons.setLeftIcon(title, "download", 20, UiStyles.COLOR_PURPLE);
        title.setTextColor(UiStyles.COLOR_TEXT);
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER_VERTICAL);
        headRow.addView(title);

        downloadsTabCountBadge = UiStyles.makeBadge(this, "0", UiStyles.COLOR_PURPLE, UiStyles.COLOR_ON_YELLOW);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.setMarginStart(UiStyles.dp(this, 10));
        headRow.addView(downloadsTabCountBadge, bLp);

        headRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        btnCancelAllDownloads = new TextView(this);
        btnCancelAllDownloads.setText("Tout annuler");
        UiIcons.setLeftIcon(btnCancelAllDownloads, "trash", 14, Color.parseColor("#FCA5A5"));
        btnCancelAllDownloads.setTextColor(Color.parseColor("#FCA5A5"));
        btnCancelAllDownloads.setGravity(Gravity.CENTER_VERTICAL);
        btnCancelAllDownloads.setTextSize(12f);
        btnCancelAllDownloads.setTypeface(Typeface.DEFAULT_BOLD);
        btnCancelAllDownloads.setPadding(UiStyles.dp(this, 11), UiStyles.dp(this, 7), UiStyles.dp(this, 11), UiStyles.dp(this, 7));
        btnCancelAllDownloads.setBackground(UiStyles.roundedBg(this, Color.parseColor("#2A0F14"), Color.parseColor("#7F1D1D"), 10));
        btnCancelAllDownloads.setVisibility(View.GONE);
        btnCancelAllDownloads.setOnClickListener(v -> {
            LibraryRepository repo = LibraryRepository.get(this);
            for (Models.EpisodeItem ep : repo.getActiveOrQueuedDownloads()) {
                repo.deleteEpisodeFileAndRecord(ep.id);
            }
            refreshLibraryUi();
            Toast.makeText(this, "Tous les téléchargements ont été annulés", Toast.LENGTH_SHORT).show();
        });
        headRow.addView(btnCancelAllDownloads);
        content.addView(headRow);

        downloadsTabContainer = new LinearLayout(this);
        downloadsTabContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(downloadsTabContainer);

        downloadsTabEmpty = new LinearLayout(this);
        downloadsTabEmpty.setOrientation(LinearLayout.VERTICAL);
        downloadsTabEmpty.setGravity(Gravity.CENTER);
        downloadsTabEmpty.setPadding(UiStyles.dp(this, 24), UiStyles.dp(this, 48), UiStyles.dp(this, 24), UiStyles.dp(this, 48));
        downloadsTabEmpty.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 16));

        ImageView emptyIcon = UiIcons.makeIconView(this, "download", 42, UiStyles.COLOR_PURPLE);
        downloadsTabEmpty.addView(emptyIcon);

        TextView emptyTitle = new TextView(this);
        emptyTitle.setText("Aucun téléchargement en cours");
        emptyTitle.setTextColor(UiStyles.COLOR_TEXT);
        emptyTitle.setTextSize(16f);
        emptyTitle.setTypeface(Typeface.DEFAULT_BOLD);
        emptyTitle.setGravity(Gravity.CENTER);
        emptyTitle.setPadding(0, UiStyles.dp(this, 10), 0, UiStyles.dp(this, 6));
        downloadsTabEmpty.addView(emptyTitle);

        TextView emptySub = new TextView(this);
        emptySub.setText("Les épisodes en cours de téléchargement ou en file d'attente apparaîtront ici avec leur progression.");
        emptySub.setTextColor(UiStyles.COLOR_MUTED);
        emptySub.setTextSize(13f);
        emptySub.setGravity(Gravity.CENTER);
        emptySub.setPadding(0, 0, 0, UiStyles.dp(this, 16));
        downloadsTabEmpty.addView(emptySub);

        TextView goSearch = new TextView(this);
        goSearch.setText("Rechercher un animé");
        UiIcons.setLeftIcon(goSearch, "search", 16, UiStyles.COLOR_ON_YELLOW);
        goSearch.setTextColor(UiStyles.COLOR_ON_YELLOW);
        goSearch.setGravity(Gravity.CENTER_VERTICAL);
        goSearch.setTextSize(13.5f);
        goSearch.setTypeface(Typeface.DEFAULT_BOLD);
        goSearch.setPadding(UiStyles.dp(this, 18), UiStyles.dp(this, 11), UiStyles.dp(this, 18), UiStyles.dp(this, 11));
        goSearch.setBackground(UiStyles.gradientButtonBg(this, UiStyles.COLOR_PURPLE, UiStyles.COLOR_PINK, 12));
        goSearch.setOnClickListener(v -> switchTab(TAB_SEARCH));
        downloadsTabEmpty.addView(goSearch);

        content.addView(downloadsTabEmpty);
        return scroll;
    }

    // ==================== ONGLET 4 : PARAMÈTRES ====================

    private View buildSettingsPage() {
        LibraryRepository repo = LibraryRepository.get(this);
        int pad = UiStyles.dp(this, 16);

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, UiStyles.dp(this, 16), pad, UiStyles.dp(this, 28));
        scroll.addView(content);

        TextView title = new TextView(this);
        title.setText("Paramètres AkumaStream");
        UiIcons.setLeftIcon(title, "settings", 20, UiStyles.COLOR_PURPLE);
        title.setTextColor(UiStyles.COLOR_TEXT);
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(0, 0, 0, UiStyles.dp(this, 14));
        content.addView(title);

        // Carte 1 : Qualité vidéo (tout en haut)
        LinearLayout cardQuality = makeSettingsCard();
        TextView qHead = new TextView(this);
        qHead.setText("Qualité de téléchargement par défaut");
        UiIcons.setLeftIcon(qHead, "quality", 17, UiStyles.COLOR_PURPLE);
        qHead.setGravity(Gravity.CENTER_VERTICAL);
        qHead.setTextColor(UiStyles.COLOR_TEXT);
        qHead.setTextSize(15f);
        qHead.setTypeface(Typeface.DEFAULT_BOLD);
        qHead.setPadding(0, 0, 0, UiStyles.dp(this, 8));
        cardQuality.addView(qHead);

        rgSettingsQuality = new RadioGroup(this);
        RadioButton q1080 = new RadioButton(this);
        q1080.setText("1080p Full HD (Qualité maximale)");
        q1080.setTextColor(UiStyles.COLOR_TEXT);
        q1080.setId(1080);

        RadioButton q720 = new RadioButton(this);
        q720.setText("720p HD (Économise l'espace du téléphone)");
        q720.setTextColor(UiStyles.COLOR_TEXT);
        q720.setId(720);

        rgSettingsQuality.addView(q1080);
        rgSettingsQuality.addView(q720);
        rgSettingsQuality.check(repo.getPreferredQualityHeight() <= 720 ? 720 : 1080);
        rgSettingsQuality.setOnCheckedChangeListener((group, checkedId) -> {
            repo.setPreferredQualityHeight(checkedId == 720 ? 720 : 1080);
            Toast.makeText(this, "Qualité définie sur " + (checkedId == 720 ? "720p" : "1080p"), Toast.LENGTH_SHORT).show();
        });
        cardQuality.addView(rgSettingsQuality);
        content.addView(cardQuality);

        // Carte 2 : Thèmes visuels
        LinearLayout cardThemes = makeSettingsCard();
        TextView thHead = new TextView(this);
        thHead.setText("Thème de l'application");
        UiIcons.setLeftIcon(thHead, "palette", 17, UiStyles.COLOR_PURPLE);
        thHead.setGravity(Gravity.CENTER_VERTICAL);
        thHead.setTextColor(UiStyles.COLOR_TEXT);
        thHead.setTextSize(15f);
        thHead.setTypeface(Typeface.DEFAULT_BOLD);
        cardThemes.addView(thHead);

        TextView thSub = new TextView(this);
        thSub.setText("Choisis les couleurs de l'interface. Le changement s'applique immédiatement.");
        thSub.setTextColor(UiStyles.COLOR_MUTED);
        thSub.setTextSize(12.5f);
        thSub.setPadding(0, UiStyles.dp(this, 4), 0, UiStyles.dp(this, 10));
        cardThemes.addView(thSub);

        String activeTheme = repo.getAppTheme();
        String[][] themes = new String[][] {
            {"noir_or", "🖤💛 Noir & Or", "#060608", "#FACC15"},
            {"blue", "💙 Bleu Nuit", "#05070B", "#1D4ED8"},
            {"cyber_violet", "💜 Cyber Violet", "#07050E", "#8B5CF6"},
            {"emerald", "💚 Émeraude", "#040A08", "#10B981"},
            {"crimson", "❤️ Crimson", "#0A0506", "#EF4444"}
        };

        for (String[] t : themes) {
            final String themeId = t[0];
            String themeLabel = t[1];
            int bgHex = Color.parseColor(t[2]);
            int accentHex = Color.parseColor(t[3]);
            boolean selected = themeId.equals(activeTheme);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 10), UiStyles.dp(this, 12), UiStyles.dp(this, 10));
            row.setBackground(UiStyles.roundedBg(this,
                    selected ? UiStyles.COLOR_ELEVATED : UiStyles.COLOR_BG,
                    selected ? accentHex : UiStyles.COLOR_BORDER,
                    10));

            View swatchBg = new View(this);
            swatchBg.setBackground(UiStyles.roundedBg(this, bgHex, accentHex, 8));
            LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(UiStyles.dp(this, 24), UiStyles.dp(this, 24));
            swLp.rightMargin = UiStyles.dp(this, 10);
            row.addView(swatchBg, swLp);

            View swatchDot = new View(this);
            swatchDot.setBackground(UiStyles.roundedBg(this, accentHex, accentHex, 10));
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(UiStyles.dp(this, 12), UiStyles.dp(this, 12));
            dotLp.rightMargin = UiStyles.dp(this, 10);
            row.addView(swatchDot, dotLp);

            TextView tvName = new TextView(this);
            tvName.setText(themeLabel + (selected ? "  ✓" : ""));
            tvName.setTextColor(selected ? accentHex : UiStyles.COLOR_TEXT);
            tvName.setTextSize(13.5f);
            tvName.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            row.addView(tvName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            row.setOnClickListener(v -> {
                if (!themeId.equals(repo.getAppTheme())) {
                    repo.setAppTheme(themeId);
                    UiStyles.applyTheme(themeId);
                    getIntent().putExtra("restore_tab", TAB_SETTINGS);
                    recreate();
                }
            });

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = UiStyles.dp(this, 8);
            cardThemes.addView(row, rowLp);
        }
        content.addView(cardThemes);

        // Carte 3 : Stockage local téléphone
        LinearLayout cardStorage = makeSettingsCard();
        TextView stHead = new TextView(this);
        stHead.setText("Stockage hors-ligne sur le téléphone");
        UiIcons.setLeftIcon(stHead, "storage", 17, UiStyles.COLOR_PURPLE);
        stHead.setGravity(Gravity.CENTER_VERTICAL);
        stHead.setTextColor(UiStyles.COLOR_TEXT);
        stHead.setTextSize(15f);
        stHead.setTypeface(Typeface.DEFAULT_BOLD);
        cardStorage.addView(stHead);

        tvSettingsStorage = new TextView(this);
        tvSettingsStorage.setTextColor(UiStyles.COLOR_PURPLE);
        tvSettingsStorage.setTextSize(13.5f);
        tvSettingsStorage.setPadding(0, UiStyles.dp(this, 6), 0, UiStyles.dp(this, 8));
        cardStorage.addView(tvSettingsStorage);

        android.widget.CheckBox cbAutoDel = new android.widget.CheckBox(this);
        cbAutoDel.setText("Supprimer automatiquement les épisodes déjà vus");
        cbAutoDel.setTextColor(UiStyles.COLOR_TEXT);
        cbAutoDel.setChecked(repo.isAutoDeleteWatched());
        cbAutoDel.setOnCheckedChangeListener((btn, checked) -> {
            repo.setAutoDeleteWatched(checked);
            if (checked) {
                int freed = repo.purgeWatchedLocalFiles();
                refreshLibraryUi();
                refreshSettingsStats();
                Toast.makeText(this, freed > 0 ? (freed + " épisode(s) déjà vu(s) supprimé(s)") : "Suppression auto activée", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Suppression auto désactivée", Toast.LENGTH_SHORT).show();
            }
        });
        cardStorage.addView(cbAutoDel);
        content.addView(cardStorage);

        // Bouton Assistant de configuration
        LinearLayout cardWizard = makeSettingsCard();
        TextView wHead = new TextView(this);
        wHead.setText("Préférences de première connexion");
        UiIcons.setLeftIcon(wHead, "sliders", 17, UiStyles.COLOR_PURPLE);
        wHead.setGravity(Gravity.CENTER_VERTICAL);
        wHead.setTextColor(UiStyles.COLOR_TEXT);
        wHead.setTextSize(15f);
        wHead.setTypeface(Typeface.DEFAULT_BOLD);
        cardWizard.addView(wHead);

        TextView btnWizard = new TextView(this);
        btnWizard.setText("Relancer l'assistant de configuration");
        UiIcons.setLeftIcon(btnWizard, "refresh", 16, UiStyles.COLOR_ON_YELLOW);
        btnWizard.setTextColor(UiStyles.COLOR_ON_YELLOW);
        btnWizard.setTypeface(Typeface.DEFAULT_BOLD);
        btnWizard.setGravity(Gravity.CENTER);
        btnWizard.setPadding(UiStyles.dp(this, 14), UiStyles.dp(this, 10), UiStyles.dp(this, 14), UiStyles.dp(this, 10));
        btnWizard.setBackground(UiStyles.gradientButtonBg(this, UiStyles.COLOR_PURPLE, UiStyles.COLOR_PINK, 10));
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wLp.topMargin = UiStyles.dp(this, 10);
        btnWizard.setOnClickListener(v -> OnboardingDialog.show(this, this::refreshSettingsStats));
        cardWizard.addView(btnWizard, wLp);
        content.addView(cardWizard);

        // Carte Sauvegarde JSON (Watchlist + Épisodes vus)
        LinearLayout cardBackup = makeSettingsCard();
        TextView bkHead = new TextView(this);
        bkHead.setText("💾 Sauvegarde (Watchlist & Épisodes vus)");
        bkHead.setTextColor(UiStyles.COLOR_TEXT);
        bkHead.setTextSize(15f);
        bkHead.setTypeface(Typeface.DEFAULT_BOLD);
        cardBackup.addView(bkHead);

        TextView bkDesc = new TextView(this);
        bkDesc.setText("Exporte ou restaure ta Watchlist, tes épisodes marqués « Vu » et tes préférences dans un fichier .json.");
        bkDesc.setTextColor(UiStyles.COLOR_MUTED);
        bkDesc.setTextSize(12.5f);
        bkDesc.setPadding(0, UiStyles.dp(this, 4), 0, UiStyles.dp(this, 10));
        cardBackup.addView(bkDesc);

        LinearLayout bkRow = new LinearLayout(this);
        bkRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView btnExport = new TextView(this);
        btnExport.setText("Exporter (.json)");
        UiIcons.setLeftIcon(btnExport, "download", 15, UiStyles.COLOR_ON_YELLOW);
        btnExport.setTextColor(UiStyles.COLOR_ON_YELLOW);
        btnExport.setTextSize(13f);
        btnExport.setTypeface(Typeface.DEFAULT_BOLD);
        btnExport.setGravity(Gravity.CENTER);
        btnExport.setPadding(UiStyles.dp(this, 10), UiStyles.dp(this, 10), UiStyles.dp(this, 10), UiStyles.dp(this, 10));
        btnExport.setBackground(UiStyles.gradientButtonBg(this, UiStyles.COLOR_PURPLE, UiStyles.COLOR_PINK, 10));
        btnExport.setOnClickListener(v -> exportBackupLauncher.launch("akumastream_backup.json"));
        LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        exLp.setMarginEnd(UiStyles.dp(this, 8));
        bkRow.addView(btnExport, exLp);

        TextView btnImport = new TextView(this);
        btnImport.setText("Importer (.json)");
        UiIcons.setLeftIcon(btnImport, "import", 15, UiStyles.COLOR_TEXT);
        btnImport.setTextColor(UiStyles.COLOR_TEXT);
        btnImport.setTextSize(13f);
        btnImport.setTypeface(Typeface.DEFAULT_BOLD);
        btnImport.setGravity(Gravity.CENTER);
        btnImport.setPadding(UiStyles.dp(this, 10), UiStyles.dp(this, 10), UiStyles.dp(this, 10), UiStyles.dp(this, 10));
        btnImport.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 10));
        btnImport.setOnClickListener(v -> importBackupLauncher.launch(new String[]{"application/json", "*/*"}));
        bkRow.addView(btnImport, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        cardBackup.addView(bkRow);
        content.addView(cardBackup);

        // Carte 5 : Session Cloudflare (Anime-Sama / VoirAnime)
        LinearLayout cardCf = makeSettingsCard();
        TextView cfHead = new TextView(this);
        cfHead.setText("🍪 Session & Cookies Anti-Bot");
        cfHead.setTextColor(UiStyles.COLOR_TEXT);
        cfHead.setTextSize(15f);
        cfHead.setTypeface(Typeface.DEFAULT_BOLD);
        cardCf.addView(cfHead);

        TextView cfDesc = new TextView(this);
        cfDesc.setText("Si un site bloque les téléchargements avec Cloudflare, valide ta session en 1 clic ci-dessous :");
        cfDesc.setTextColor(UiStyles.COLOR_MUTED);
        cfDesc.setTextSize(12.5f);
        cfDesc.setPadding(0, UiStyles.dp(this, 4), 0, UiStyles.dp(this, 10));
        cardCf.addView(cfDesc);

        TextView btnCfAs = new TextView(this);
        btnCfAs.setText("Rafraîchir session Anime-Sama");
        UiIcons.setLeftIcon(btnCfAs, "globe", 16, UiStyles.COLOR_PURPLE);
        btnCfAs.setTextColor(UiStyles.COLOR_TEXT);
        btnCfAs.setGravity(Gravity.CENTER);
        btnCfAs.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 10), UiStyles.dp(this, 12), UiStyles.dp(this, 10));
        btnCfAs.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 10));
        btnCfAs.setOnClickListener(v -> CloudflareSessionDialog.show(this, "https://anime-sama.tv/", () ->
                Toast.makeText(this, "🍪 Session Anime-Sama enregistrée !", Toast.LENGTH_SHORT).show()));
        cardCf.addView(btnCfAs);

        TextView btnCfFr = new TextView(this);
        btnCfFr.setText("Rafraîchir session FRAnime");
        UiIcons.setLeftIcon(btnCfFr, "globe", 16, UiStyles.COLOR_PURPLE);
        btnCfFr.setTextColor(UiStyles.COLOR_TEXT);
        btnCfFr.setGravity(Gravity.CENTER);
        btnCfFr.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 10), UiStyles.dp(this, 12), UiStyles.dp(this, 10));
        btnCfFr.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, UiStyles.COLOR_BORDER, 10));
        btnCfFr.setOnClickListener(v -> CloudflareSessionDialog.show(this, "https://franime.fr/", () ->
                Toast.makeText(this, "🍪 Session FRAnime enregistrée !", Toast.LENGTH_SHORT).show()));
        LinearLayout.LayoutParams cfFrLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cfFrLp.topMargin = UiStyles.dp(this, 8);
        cardCf.addView(btnCfFr, cfFrLp);

        content.addView(cardCf);

        LinearLayout cardAccount = makeSettingsCard();
        TextView hAcc = new TextView(this);
        hAcc.setText("Compte Discord");
        UiIcons.setLeftIcon(hAcc, "discord", 17, Color.parseColor("#818CF8"));
        hAcc.setGravity(Gravity.CENTER_VERTICAL);
        hAcc.setTextColor(UiStyles.COLOR_TEXT);
        hAcc.setTextSize(15f);
        hAcc.setTypeface(Typeface.DEFAULT_BOLD);
        hAcc.setPadding(0, 0, 0, UiStyles.dp(this, 6));
        cardAccount.addView(hAcc);

        TextView tvAccName = new TextView(this);
        String uname = repo.getAuthUsername();
        tvAccName.setText(repo.isLoggedIn() ? ("Connecté en tant que : " + (uname.isEmpty() ? "Discord" : uname)) : "Non connecté");
        tvAccName.setTextColor(UiStyles.COLOR_MUTED);
        tvAccName.setTextSize(13f);
        tvAccName.setPadding(0, 0, 0, UiStyles.dp(this, 10));
        cardAccount.addView(tvAccName);

        TextView btnLogout = new TextView(this);
        btnLogout.setText("Se déconnecter");
        UiIcons.setLeftIcon(btnLogout, "logout", 16, Color.parseColor("#FCA5A5"));
        btnLogout.setTextColor(Color.parseColor("#FCA5A5"));
        btnLogout.setGravity(Gravity.CENTER);
        btnLogout.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 10), UiStyles.dp(this, 12), UiStyles.dp(this, 10));
        btnLogout.setBackground(UiStyles.roundedBg(this, Color.parseColor("#3B1219"), Color.parseColor("#7F1D1D"), 10));
        btnLogout.setOnClickListener(v -> {
            repo.clearAuth();
            refreshTopProfilePill();
            tvAccName.setText("Non connecté");
            DiscordAuthDialog.showLoginRequired(this, () -> {
                String n = repo.getAuthUsername();
                tvAccName.setText("Connecté en tant que : " + (n.isEmpty() ? "Discord" : n));
                refreshTopProfilePill();
                refreshLibraryUi();
                refreshSearchStars();
                refreshSettingsStats();
            });
        });
        cardAccount.addView(btnLogout);
        content.addView(cardAccount);
        return scroll;
    }

    private LinearLayout makeSettingsCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(this, 16);
        card.setPadding(p, p, p, p);
        card.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiStyles.dp(this, 14);
        card.setLayoutParams(lp);
        return card;
    }


    private void refreshTopProfilePill() {
        if (topProfilePill == null || topAvatarView == null || topUsernameView == null) return;
        LibraryRepository repo = LibraryRepository.get(this);
        if (!repo.isLoggedIn()) {
            topUsernameView.setText("Discord");
            topAvatarView.setVisibility(View.GONE);
            return;
        }
        String uname = repo.getAuthUsername();
        topUsernameView.setText(uname != null && !uname.isEmpty() ? uname : "Discord");
        String av = repo.getAuthAvatarUrl();
        if (av != null && av.startsWith("http")) {
            if (av.contains("/a_") && av.contains(".png")) {
                av = av.replace(".png", ".gif");
            }
            topAvatarView.setVisibility(View.VISIBLE);
            Glide.with(this).load(av).circleCrop().into(topAvatarView);
        } else {
            topAvatarView.setVisibility(View.GONE);
        }
    }

    private void refreshSettingsStats() {
        if (tvSettingsStorage == null) return;
        LibraryRepository repo = LibraryRepository.get(this);

        long totalBytes = 0;
        int totalReadyEps = 0;
        List<Models.AnimeItem> list = repo.getLibraryAnimes(null);
        for (Models.AnimeItem a : list) {
            totalBytes += a.totalBytes;
            totalReadyEps += a.readyEpisodesCount;
        }
        tvSettingsStorage.setText(list.size() + " animé(s) • " + totalReadyEps + " épisode(s) hors-ligne • " + UiStyles.formatBytes(totalBytes) + " utilisés");
    }

    // ==================== CARTES COMPOSANTS ====================

    private View buildDownloadRow(LibraryRepository repo, Models.EpisodeItem ep) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(this, 12);
        card.setPadding(p, p, p, p);
        card.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiStyles.dp(this, 8);
        card.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView tv = new TextView(this);
        String stLabel;
        if ("FAILED".equals(ep.status)) {
            stLabel = "❌ Échec : " + (ep.errorMsg != null ? ep.errorMsg : "Erreur");
        } else if ("QUEUED".equals(ep.status)) {
            stLabel = "⏳ En attente";
        } else {
            EpisodeDownloadService.DownloadStats stats = EpisodeDownloadService.getStats(ep.id);
            stLabel = "⬇️ " + ep.progressPct + "%" + formatSpeedAndEta(stats);
        }
        tv.setText(ep.animeTitle + " • S" + ep.seasonNum + " Ép." + ep.episodeNum + " [" + ep.language.toUpperCase(Locale.ROOT) + "] — " + stLabel);
        tv.setTextColor("FAILED".equals(ep.status) ? Color.parseColor("#F87171") : UiStyles.COLOR_TEXT);
        tv.setTextSize(12.5f);
        top.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if ("FAILED".equals(ep.status)) {
            TextView retry = UiStyles.makeBadge(this, "🔄 Réessayer", UiStyles.COLOR_PURPLE, Color.WHITE);
            retry.setOnClickListener(v -> EpisodeDownloadService.enqueueEpisodes(this, Collections.singletonList(ep)));
            top.addView(retry);

            TextView del = UiStyles.makeBadge(this, "✕", UiStyles.COLOR_ELEVATED, UiStyles.COLOR_MUTED);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dLp.setMarginStart(UiStyles.dp(this, 6));
            del.setOnClickListener(v -> {
                repo.deleteEpisodeFileAndRecord(ep.id);
                refreshLibraryUi();
            });
            top.addView(del, dLp);
        } else {
            TextView cancelBtn = UiStyles.makeBadge(this, "✕ Annuler", UiStyles.COLOR_ELEVATED, Color.parseColor("#F87171"));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.setMarginStart(UiStyles.dp(this, 6));
            cancelBtn.setOnClickListener(v -> {
                repo.deleteEpisodeFileAndRecord(ep.id);
                refreshLibraryUi();
                Toast.makeText(this, "Téléchargement annulé", Toast.LENGTH_SHORT).show();
            });
            top.addView(cancelBtn, cLp);
        }
        card.addView(top);

        if ("DOWNLOADING".equals(ep.status)) {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress(ep.progressPct);
            LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 6));
            pbLp.topMargin = UiStyles.dp(this, 8);
            card.addView(pb, pbLp);
        }
        return card;
    }

    private String formatSpeedAndEta(EpisodeDownloadService.DownloadStats stats) {
        if (stats == null || stats.bytesPerSec <= 0) return "";
        String speed;
        if (stats.bytesPerSec >= 1024L * 1024L) {
            speed = String.format(Locale.US, "%.1f Mo/s", stats.bytesPerSec / (1024.0 * 1024.0));
        } else {
            speed = String.format(Locale.US, "%d Ko/s", Math.max(1L, stats.bytesPerSec / 1024L));
        }
        if (stats.etaSeconds <= 0) return " • " + speed;
        long s = stats.etaSeconds;
        String eta = s >= 60 ? ((s / 60) + "m" + String.format(Locale.US, "%02ds", s % 60)) : (s + "s");
        return " • " + speed + " • ~" + eta + " restantes";
    }


    private View buildWatchedHistoryCard(LibraryRepository repo, Models.WatchProgress wp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 12));
        int w = UiStyles.dp(this, 138);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(UiStyles.dp(this, 10));
        card.setLayoutParams(lp);

        FrameLayout imgBox = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(UiStyles.COLOR_ELEVATED);
        imgBox.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 182)));
        String thumb = wp.thumbnail;
        if (thumb == null || !thumb.startsWith("http")) {
            Models.AnimeItem localA = repo.getAnime(wp.animeSlug);
            if (localA != null && localA.coverUrl != null) thumb = localA.coverUrl;
        }
        if (thumb != null && thumb.startsWith("http")) {
            Glide.with(this).load(thumb).into(iv);
        }

        boolean finished = wp.durationMs > 0 && wp.positionMs >= wp.durationMs * 0.90;
        TextView epBadge = new TextView(this);
        epBadge.setText("S" + wp.seasonNum + " Ép." + wp.episodeNum + (finished ? " ✓" : ""));
        epBadge.setTextColor(finished ? Color.parseColor("#4ADE80") : Color.WHITE);
        epBadge.setTextSize(10.5f);
        epBadge.setTypeface(Typeface.DEFAULT_BOLD);
        epBadge.setPadding(UiStyles.dp(this, 6), UiStyles.dp(this, 3), UiStyles.dp(this, 6), UiStyles.dp(this, 3));
        epBadge.setBackground(UiStyles.roundedBg(this, Color.parseColor("#CC05070B"), UiStyles.COLOR_BORDER, 6));
        FrameLayout.LayoutParams ebLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        ebLp.setMargins(UiStyles.dp(this, 6), 0, 0, UiStyles.dp(this, 6));
        imgBox.addView(epBadge, ebLp);

        TextView rmBtn = new TextView(this);
        rmBtn.setText("✕");
        rmBtn.setTextColor(Color.WHITE);
        rmBtn.setTextSize(11f);
        rmBtn.setTypeface(Typeface.DEFAULT_BOLD);
        rmBtn.setPadding(UiStyles.dp(this, 7), UiStyles.dp(this, 3), UiStyles.dp(this, 7), UiStyles.dp(this, 3));
        rmBtn.setBackground(UiStyles.roundedBg(this, Color.parseColor("#AA05070B"), UiStyles.COLOR_BORDER, 8));
        FrameLayout.LayoutParams rmLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        rmLp.setMargins(0, UiStyles.dp(this, 6), UiStyles.dp(this, 6), 0);
        rmBtn.setOnClickListener(v -> {
            repo.clearWatchHistoryForAnime(wp.animeSlug);
            refreshLibraryUi();
            Toast.makeText(this, "Retiré de l'historique", Toast.LENGTH_SHORT).show();
        });
        imgBox.addView(rmBtn, rmLp);
        card.addView(imgBox);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(wp.animeTitle != null && !wp.animeTitle.isEmpty() ? wp.animeTitle : wp.animeSlug);
        tvTitle.setTextColor(UiStyles.COLOR_TEXT);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextSize(12.5f);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        int p = UiStyles.dp(this, 8);
        tvTitle.setPadding(p, p, p, p);
        card.addView(tvTitle);

        final String finalThumb = thumb;
        card.setOnClickListener(v -> {
            if (repo.getAnime(wp.animeSlug) != null) {
                Intent i = new Intent(this, AnimeDetailActivity.class);
                i.putExtra("anime_slug", wp.animeSlug);
                startActivity(i);
            } else {
                Models.SearchResult sr = new Models.SearchResult();
                sr.slug = wp.animeSlug;
                sr.title = wp.animeTitle != null ? wp.animeTitle : wp.animeSlug;
                sr.coverUrl = finalThumb;
                DownloadPickerHelper.resolveAndShowOptionsFromSearch(this, sr);
            }
        });
        return card;
    }

    private View buildWatchlistCard(LibraryRepository repo, Models.AnimeItem wa) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 12));
        int w = UiStyles.dp(this, 138);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(UiStyles.dp(this, 10));
        card.setLayoutParams(lp);

        FrameLayout imgBox = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(UiStyles.COLOR_ELEVATED);
        imgBox.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 182)));
        if (wa.coverUrl != null && wa.coverUrl.startsWith("http")) {
            Glide.with(this).load(wa.coverUrl).into(iv);
        }

        TextView rmBtn = new TextView(this);
        rmBtn.setText("✕");
        rmBtn.setTextColor(Color.WHITE);
        rmBtn.setTextSize(11f);
        rmBtn.setTypeface(Typeface.DEFAULT_BOLD);
        rmBtn.setPadding(UiStyles.dp(this, 7), UiStyles.dp(this, 3), UiStyles.dp(this, 7), UiStyles.dp(this, 3));
        rmBtn.setBackground(UiStyles.roundedBg(this, Color.parseColor("#AA05070B"), UiStyles.COLOR_BORDER, 8));
        FrameLayout.LayoutParams rmLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        rmLp.setMargins(0, UiStyles.dp(this, 6), UiStyles.dp(this, 6), 0);
        rmBtn.setOnClickListener(v -> {
            repo.removeFromWatchlist(wa.slug);
            refreshLibraryUi();
            refreshSearchStars();
            Toast.makeText(this, "Retiré de la Watchlist", Toast.LENGTH_SHORT).show();
        });
        imgBox.addView(rmBtn, rmLp);
        card.addView(imgBox);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(wa.title);
        tvTitle.setTextColor(UiStyles.COLOR_TEXT);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextSize(12.5f);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        int p = UiStyles.dp(this, 8);
        tvTitle.setPadding(p, p, p, p);
        card.addView(tvTitle);

        card.setOnClickListener(v -> {
            if (repo.getAnime(wa.slug) != null) {
                Intent i = new Intent(this, AnimeDetailActivity.class);
                i.putExtra("anime_slug", wa.slug);
                startActivity(i);
            } else {
                Models.SearchResult sr = new Models.SearchResult();
                sr.slug = wa.slug;
                sr.title = wa.title;
                sr.coverUrl = wa.coverUrl;
                sr.synopsis = wa.synopsis;
                sr.directUrl = wa.sourceUrl;
                DownloadPickerHelper.resolveAndShowOptionsFromSearch(this, sr);
            }
        });
        return card;
    }


    private View buildContinueCard(LibraryRepository repo, Models.WatchProgress wp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 12));
        int w = UiStyles.dp(this, 210);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(UiStyles.dp(this, 12));
        card.setLayoutParams(lp);

        FrameLayout imgBox = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imgBox.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 115)));
        if (wp.thumbnail != null && wp.thumbnail.startsWith("http")) {
            Glide.with(this).load(wp.thumbnail).into(iv);
        } else {
            Models.AnimeItem ai = repo.getAnime(wp.animeSlug);
            if (ai != null && ai.coverUrl != null && ai.coverUrl.startsWith("http")) {
                Glide.with(this).load(ai.coverUrl).into(iv);
            }
        }

        FrameLayout barBg = new FrameLayout(this);
        barBg.setBackgroundColor(Color.parseColor("#AA0F172A"));
        FrameLayout.LayoutParams bgLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 5), Gravity.BOTTOM);
        long estDur = wp.durationMs > 0 ? wp.durationMs : 1_440_000L;
        int pct = (int) Math.min(96, Math.max(2, (wp.positionMs * 100L) / estDur));
        View barFill = new View(this);
        barFill.setBackgroundColor(UiStyles.COLOR_PINK);
        barBg.addView(barFill, new FrameLayout.LayoutParams((w * pct) / 100, ViewGroup.LayoutParams.MATCH_PARENT));
        imgBox.addView(barBg, bgLp);
        card.addView(imgBox);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int bp = UiStyles.dp(this, 10);
        body.setPadding(bp, bp, bp, bp);

        TextView title = new TextView(this);
        title.setText(wp.animeTitle != null ? wp.animeTitle : wp.animeSlug);
        title.setTextColor(UiStyles.COLOR_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(13.5f);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(title);

        TextView sub = new TextView(this);
        sub.setText("▶ S" + wp.seasonNum + " • Ép. " + String.format(Locale.US, "%02d", wp.episodeNum) + " • " + UiStyles.formatTimeMs(wp.positionMs));
        sub.setTextColor(UiStyles.COLOR_PURPLE);
        sub.setTextSize(12f);
        sub.setPadding(0, UiStyles.dp(this, 3), 0, 0);
        body.addView(sub);
        card.addView(body);

        card.setOnClickListener(v -> {
            List<Models.EpisodeItem> variants = repo.getReadyVariants(wp.animeSlug, wp.seasonNum, wp.episodeNum);
            if (variants.isEmpty()) {
                Intent det = new Intent(this, AnimeDetailActivity.class);
                det.putExtra("anime_slug", wp.animeSlug);
                startActivity(det);
                return;
            }
            Models.EpisodeItem chosen = variants.get(0);
            for (Models.EpisodeItem cand : variants) {
                if (cand.language.equalsIgnoreCase(wp.language)) {
                    chosen = cand;
                    break;
                }
            }
            Intent play = new Intent(this, PlayerActivity.class);
            play.putExtra("episode_id", chosen.id);
            startActivity(play);
        });
        return card;
    }


    private View buildContinueHeroCard(LibraryRepository repo, Models.WatchProgress wp) {
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(UiStyles.dp(this, 12), UiStyles.dp(this, 12), UiStyles.dp(this, 12), UiStyles.dp(this, 12));
        hero.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_PURPLE, 16));

        FrameLayout imgWrap = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_ELEVATED, 0, 12));
        imgWrap.addView(iv, new FrameLayout.LayoutParams(UiStyles.dp(this, 86), UiStyles.dp(this, 118)));
        Models.AnimeItem ai = repo.getAnime(wp.animeSlug);
        String imgUrl = (ai != null && ai.coverUrl != null && ai.coverUrl.startsWith("http")) ? ai.coverUrl : wp.thumbnail;
        if (imgUrl != null && imgUrl.startsWith("http")) {
            Glide.with(this).load(imgUrl).into(iv);
        }
        LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(UiStyles.dp(this, 86), UiStyles.dp(this, 118));
        imgLp.setMarginEnd(UiStyles.dp(this, 14));
        hero.addView(imgWrap, imgLp);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);

        TextView badge = UiStyles.makeBadge(this, "REPRENDRE", UiStyles.withAlpha(UiStyles.COLOR_PURPLE, 0x33), UiStyles.COLOR_PURPLE);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.bottomMargin = UiStyles.dp(this, 6);
        info.addView(badge, bLp);

        TextView title = new TextView(this);
        title.setText(wp.animeTitle != null ? wp.animeTitle : wp.animeSlug);
        title.setTextColor(UiStyles.COLOR_TEXT);
        title.setTextSize(16f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(title);

        TextView sub = new TextView(this);
        sub.setText("S" + wp.seasonNum + " • Ép. " + String.format(Locale.US, "%02d", wp.episodeNum) + " • " + UiStyles.formatTimeMs(wp.positionMs));
        sub.setTextColor(UiStyles.COLOR_MUTED);
        sub.setTextSize(12.5f);
        sub.setPadding(0, UiStyles.dp(this, 4), 0, UiStyles.dp(this, 8));
        info.addView(sub);

        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        long estDur = wp.durationMs > 0 ? wp.durationMs : 1_440_000L;
        int pct = (int) Math.min(96, Math.max(4, (wp.positionMs * 100L) / estDur));
        pb.setProgress(pct);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 5));
        pbLp.bottomMargin = UiStyles.dp(this, 10);
        info.addView(pb, pbLp);

        TextView btnPlay = new TextView(this);
        btnPlay.setText("Reprendre la lecture");
        UiIcons.setLeftIcon(btnPlay, "play", 13, UiStyles.COLOR_ON_YELLOW);
        btnPlay.setTextColor(UiStyles.COLOR_ON_YELLOW);
        btnPlay.setTextSize(12.5f);
        btnPlay.setTypeface(Typeface.DEFAULT_BOLD);
        btnPlay.setGravity(Gravity.CENTER_VERTICAL);
        btnPlay.setPadding(UiStyles.dp(this, 14), UiStyles.dp(this, 7), UiStyles.dp(this, 14), UiStyles.dp(this, 7));
        btnPlay.setBackground(UiStyles.gradientButtonBg(this, UiStyles.COLOR_PURPLE, UiStyles.COLOR_PINK, 10));
        info.addView(btnPlay, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        hero.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.setOnClickListener(v -> {
            List<Models.EpisodeItem> variants = repo.getReadyVariants(wp.animeSlug, wp.seasonNum, wp.episodeNum);
            if (variants.isEmpty()) {
                Intent det = new Intent(this, AnimeDetailActivity.class);
                det.putExtra("anime_slug", wp.animeSlug);
                startActivity(det);
                return;
            }
            Models.EpisodeItem chosen = variants.get(0);
            for (Models.EpisodeItem cand : variants) {
                if (cand.language.equalsIgnoreCase(wp.language)) {
                    chosen = cand;
                    break;
                }
            }
            Intent play = new Intent(this, PlayerActivity.class);
            play.putExtra("episode_id", chosen.id);
            startActivity(play);
        });
        return hero;
    }

    private View buildAnimePosterCard(Models.AnimeItem anime) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiStyles.roundedBg(this, UiStyles.COLOR_CARD, UiStyles.COLOR_BORDER, 14));

        FrameLayout imgWrap = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(UiStyles.COLOR_ELEVATED);
        imgWrap.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 205)));
        if (anime.coverUrl != null && anime.coverUrl.startsWith("http")) {
            Glide.with(this).load(anime.coverUrl).into(iv);
        }

        View scrim = new View(this);
        scrim.setBackground(UiStyles.posterScrimBg());
        imgWrap.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 76), Gravity.BOTTOM));

        LinearLayout overlayBadges = new LinearLayout(this);
        overlayBadges.setOrientation(LinearLayout.HORIZONTAL);
        overlayBadges.setPadding(UiStyles.dp(this, 8), 0, UiStyles.dp(this, 8), UiStyles.dp(this, 8));
        overlayBadges.addView(UiStyles.makeBadge(this, anime.readyEpisodesCount + " ép.", Color.parseColor("#CC0D1320"), UiStyles.COLOR_TEXT));
        if (anime.hasVostfr) {
            TextView bVo = UiStyles.makeBadge(this, "VOSTFR", Color.parseColor("#CC0D1320"), UiStyles.COLOR_PURPLE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(UiStyles.dp(this, 4));
            overlayBadges.addView(bVo, lp);
        }
        if (anime.hasVf) {
            TextView bVf = UiStyles.makeBadge(this, "VF", UiStyles.COLOR_PURPLE, UiStyles.COLOR_ON_YELLOW);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(UiStyles.dp(this, 4));
            overlayBadges.addView(bVf, lp);
        }
        imgWrap.addView(overlayBadges, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        card.addView(imgWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiStyles.dp(this, 205)));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = UiStyles.dp(this, 10);
        body.setPadding(p, p, p, p);

        TextView title = new TextView(this);
        title.setText(anime.title);
        title.setTextColor(UiStyles.COLOR_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(13.5f);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(title);

        int unwatched = LibraryRepository.get(this).getUnwatchedReadyCount(anime.slug);
        TextView sz = new TextView(this);
        if (unwatched > 0) {
            sz.setText(unwatched + " à voir • " + UiStyles.formatBytes(anime.totalBytes));
            sz.setTextColor(UiStyles.COLOR_PURPLE);
        } else if (anime.readyEpisodesCount > 0) {
            sz.setText("Tout vu • " + UiStyles.formatBytes(anime.totalBytes));
            sz.setTextColor(Color.parseColor("#4ADE80"));
        } else {
            sz.setText(UiStyles.formatBytes(anime.totalBytes));
            sz.setTextColor(UiStyles.COLOR_MUTED);
        }
        sz.setTextSize(11.5f);
        sz.setPadding(0, UiStyles.dp(this, 4), 0, 0);
        body.addView(sz);

        card.addView(body);
        card.setOnClickListener(v -> {
            Intent i = new Intent(this, AnimeDetailActivity.class);
            i.putExtra("anime_slug", anime.slug);
            startActivity(i);
        });
        return card;
    }

}
