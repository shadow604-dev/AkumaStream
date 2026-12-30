package com.miku.flix.data;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class LibraryRepository extends SQLiteOpenHelper {

    private static final String DB_NAME = "mikuflix_local.db";
    private static final int DB_VERSION = 2;
    private static final String PREFS_NAME = "mikuflix_prefs";
    private static final String DEFAULT_SERVER_URL = "http://shadow604.ddns.net:5000";

    private static LibraryRepository instance;
    private final Context appContext;

    public static synchronized LibraryRepository get(Context ctx) {
        if (instance == null) {
            instance = new LibraryRepository(ctx.getApplicationContext());
        }
        return instance;
    }

    private LibraryRepository(Context ctx) {
        super(ctx, DB_NAME, null, DB_VERSION);
        this.appContext = ctx;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS animes (" +
                "slug TEXT PRIMARY KEY," +
                "title TEXT NOT NULL," +
                "cover_url TEXT," +
                "source_url TEXT," +
                "synopsis TEXT," +
                "added_at INTEGER NOT NULL)");

        db.execSQL("CREATE TABLE IF NOT EXISTS episodes (" +
                "id TEXT PRIMARY KEY," +
                "anime_slug TEXT NOT NULL," +
                "anime_title TEXT," +
                "cover_url TEXT," +
                "season_num INTEGER NOT NULL," +
                "season_name TEXT," +
                "episode_num INTEGER NOT NULL," +
                "language TEXT NOT NULL," +
                "source_page_url TEXT," +
                "franime_id INTEGER DEFAULT 0," +
                "local_path TEXT," +
                "size_bytes INTEGER DEFAULT 0," +
                "status TEXT NOT NULL," +
                "progress_pct INTEGER DEFAULT 0," +
                "error_msg TEXT)");

        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ep_anime ON episodes(anime_slug, season_num, episode_num)");

        db.execSQL("CREATE TABLE IF NOT EXISTS watch_progress (" +
                "progress_key TEXT PRIMARY KEY," +
                "anime_slug TEXT NOT NULL," +
                "anime_title TEXT," +
                "thumbnail TEXT," +
                "season_num INTEGER NOT NULL," +
                "episode_num INTEGER NOT NULL," +
                "language TEXT DEFAULT 'vostfr'," +
                "position_ms INTEGER NOT NULL DEFAULT 0," +
                "duration_ms INTEGER NOT NULL DEFAULT 0," +
                "updated_at REAL NOT NULL," +
                "dirty_sync INTEGER DEFAULT 1)");

        db.execSQL("CREATE TABLE IF NOT EXISTS watchlist (" +
                "slug TEXT PRIMARY KEY," +
                "title TEXT NOT NULL," +
                "cover_url TEXT," +
                "synopsis TEXT," +
                "source_url TEXT," +
                "added_at INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
    }

    public SharedPreferences prefs() {
        return appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getServerUrl() {
        String u = prefs().getString("server_url", DEFAULT_SERVER_URL);
        if (u == null || u.trim().isEmpty()) return DEFAULT_SERVER_URL;
        return u.trim().replaceAll("/+$", "");
    }

    public void setServerUrl(String url) {
        prefs().edit().putString("server_url", url == null ? DEFAULT_SERVER_URL : url.trim().replaceAll("/+$", "")).apply();
    }

    public String getAuthToken() {
        return prefs().getString("auth_token", "");
    }

    public String getAuthUserId() {
        return prefs().getString("auth_user_id", "");
    }

    public String getAuthUsername() {
        return prefs().getString("auth_username", "");
    }

    public String getAuthAvatarUrl() {
        return prefs().getString("auth_avatar_url", "");
    }

    public boolean isLoggedIn() {
        String t = getAuthToken();
        return t != null && !t.isEmpty();
    }

    public void setAuthUser(String token, String userId, String username, String avatarUrl) {
        prefs().edit()
                .putString("auth_token", token != null ? token : "")
                .putString("auth_user_id", userId != null ? userId : "")
                .putString("auth_username", username != null ? username : "")
                .putString("auth_avatar_url", avatarUrl != null ? avatarUrl : "")
                .apply();
    }

    public void clearAuth() {
        prefs().edit()
                .remove("auth_token")
                .remove("auth_user_id")
                .remove("auth_username")
                .remove("auth_avatar_url")
                .apply();
    }

    public int getPreferredQualityHeight() {
        return prefs().getInt("preferred_height", 1080);
    }

    public void setPreferredQualityHeight(int h) {
        prefs().edit().putInt("preferred_height", h).apply();
    }

    public boolean isOnboardingDone() {
        return prefs().getBoolean("onboarding_done", false);
    }

    public void setOnboardingDone(boolean done) {
        prefs().edit().putBoolean("onboarding_done", done).apply();
    }

    public String getPreferredLanguage() {
        return prefs().getString("preferred_lang", "vostfr");
    }

    public void setPreferredLanguage(String lang) {
        prefs().edit().putString("preferred_lang", lang != null ? lang : "vostfr").apply();
    }

    public boolean isAutoPlayNext() {
        return prefs().getBoolean("auto_play_next", true);
    }

    public void setAutoPlayNext(boolean enabled) {
        prefs().edit().putBoolean("auto_play_next", enabled).apply();
    }

    public boolean isAutoSkipIntro() {
        return prefs().getBoolean("auto_skip_intro", false);
    }

    public void setAutoSkipIntro(boolean enabled) {
        prefs().edit().putBoolean("auto_skip_intro", enabled).apply();
    }

    public String getAppTheme() {
        return prefs().getString("app_theme", "blue");
    }

    public void setAppTheme(String theme) {
        prefs().edit().putString("app_theme", theme != null ? theme : "blue").apply();
    }

    public boolean isAutoDeleteWatched() {
        return prefs().getBoolean("auto_delete_watched", true);
    }

    public void setAutoDeleteWatched(boolean enabled) {
        prefs().edit().putBoolean("auto_delete_watched", enabled).apply();
    }

    public boolean isDefaultZoomFullscreen() {
        return prefs().getBoolean("default_zoom_fullscreen", true);
    }

    public void setDefaultZoomFullscreen(boolean enabled) {
        prefs().edit().putBoolean("default_zoom_fullscreen", enabled).apply();
    }

    public File getEpisodesBaseDir() {
        File base = appContext.getExternalFilesDir("episodes");
        if (base == null) {
            base = new File(appContext.getFilesDir(), "episodes");
        }
        if (!base.exists()) base.mkdirs();
        return base;
    }

    public synchronized boolean isInWatchlist(String slug) {
        if (slug == null || slug.isEmpty()) return false;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM watchlist WHERE slug = ? LIMIT 1", new String[]{slug})) {
            return c.moveToFirst();
        }
    }

    public synchronized boolean toggleWatchlist(String slug, String title, String coverUrl, String synopsis, String sourceUrl) {
        if (slug == null || slug.isEmpty()) return false;
        if (isInWatchlist(slug)) {
            removeFromWatchlist(slug);
            return false;
        }
        ContentValues cv = new ContentValues();
        cv.put("slug", slug);
        cv.put("title", title != null ? title : slug);
        cv.put("cover_url", coverUrl != null ? coverUrl : "");
        cv.put("synopsis", synopsis != null ? synopsis : "");
        cv.put("source_url", sourceUrl != null ? sourceUrl : "");
        cv.put("added_at", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("watchlist", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        return true;
    }

    public synchronized void removeFromWatchlist(String slug) {
        if (slug == null || slug.isEmpty()) return;
        getWritableDatabase().delete("watchlist", "slug = ?", new String[]{slug});
    }

    public synchronized List<Models.AnimeItem> getWatchlist() {
        List<Models.AnimeItem> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT slug, title, cover_url, synopsis, source_url, added_at FROM watchlist ORDER BY added_at DESC", null)) {
            while (c.moveToNext()) {
                Models.AnimeItem a = new Models.AnimeItem();
                a.slug = c.getString(0);
                a.title = c.getString(1);
                a.coverUrl = c.getString(2);
                a.synopsis = c.getString(3);
                a.sourceUrl = c.getString(4);
                a.addedAt = c.getLong(5);
                out.add(a);
            }
        }
        return out;
    }

    public synchronized void upsertAnime(String slug, String title, String coverUrl, String sourceUrl, String synopsis) {
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.rawQuery("SELECT added_at, cover_url, synopsis FROM animes WHERE slug = ?", new String[]{slug});
        long addedAt = System.currentTimeMillis();
        String existingCover = null;
        String existingSynopsis = null;
        if (c.moveToFirst()) {
            addedAt = c.getLong(0);
            existingCover = c.getString(1);
            existingSynopsis = c.getString(2);
        }
        c.close();

        ContentValues cv = new ContentValues();
        cv.put("slug", slug);
        cv.put("title", title != null && !title.isEmpty() ? title : slug);
        cv.put("cover_url", (coverUrl != null && !coverUrl.isEmpty()) ? coverUrl : existingCover);
        cv.put("source_url", sourceUrl);
        cv.put("synopsis", (synopsis != null && !synopsis.isEmpty()) ? synopsis : existingSynopsis);
        cv.put("added_at", addedAt);
        db.insertWithOnConflict("animes", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public static String buildEpisodeId(String slug, int seasonNum, int epNum, String lang) {
        String normLang = (lang != null && !lang.trim().isEmpty())
                ? lang.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "")
                : "vostfr";
        if (normLang.isEmpty()) normLang = "vostfr";
        return slug + ":s" + seasonNum + ":e" + epNum + ":" + normLang;
    }

    public static String buildProgressKey(String slug, int seasonNum, int epNum) {
        return slug + ":s" + seasonNum + ":e" + epNum;
    }

    public synchronized void upsertEpisode(Models.EpisodeItem ep) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("id", ep.id);
        cv.put("anime_slug", ep.animeSlug);
        cv.put("anime_title", ep.animeTitle);
        cv.put("cover_url", ep.coverUrl);
        cv.put("season_num", ep.seasonNum);
        cv.put("season_name", ep.seasonName != null ? ep.seasonName : ("Saison " + ep.seasonNum));
        cv.put("episode_num", ep.episodeNum);
        cv.put("language", ep.language);
        cv.put("source_page_url", ep.sourcePageUrl);
        cv.put("franime_id", ep.franimeId);
        cv.put("local_path", ep.localPath);
        cv.put("size_bytes", ep.sizeBytes);
        cv.put("status", ep.status);
        cv.put("progress_pct", ep.progressPct);
        cv.put("error_msg", ep.errorMsg);
        db.insertWithOnConflict("episodes", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized void updateEpisodeProgress(String epId, String status, int pct, String localPath, long sizeBytes, String errorMsg) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("status", status);
        cv.put("progress_pct", pct);
        if (localPath != null) cv.put("local_path", localPath);
        if (sizeBytes > 0) cv.put("size_bytes", sizeBytes);
        cv.put("error_msg", errorMsg);
        db.update("episodes", cv, "id = ?", new String[]{epId});
    }

    public synchronized List<Models.AnimeItem> getLibraryAnimes(String searchFilter) {
        SQLiteDatabase db = getReadableDatabase();
        String q = (searchFilter == null) ? "" : searchFilter.trim().toLowerCase(Locale.ROOT);
        Map<String, Models.AnimeItem> map = new LinkedHashMap<>();

        Cursor ca = db.rawQuery("SELECT slug, title, cover_url, source_url, synopsis, added_at FROM animes ORDER BY added_at DESC", null);
        while (ca.moveToNext()) {
            Models.AnimeItem a = new Models.AnimeItem();
            a.slug = ca.getString(0);
            a.title = ca.getString(1);
            a.coverUrl = ca.getString(2);
            a.sourceUrl = ca.getString(3);
            a.synopsis = ca.getString(4);
            a.addedAt = ca.getLong(5);
            if (!q.isEmpty() && !a.title.toLowerCase(Locale.ROOT).contains(q) && !a.slug.contains(q)) {
                continue;
            }
            map.put(a.slug, a);
        }
        ca.close();

        Cursor ce = db.rawQuery("SELECT anime_slug, language, status, size_bytes, local_path FROM episodes", null);
        while (ce.moveToNext()) {
            String slug = ce.getString(0);
            Models.AnimeItem a = map.get(slug);
            if (a == null) continue;
            String lang = ce.getString(1);
            String st = ce.getString(2);
            long sz = ce.getLong(3);
            String path = ce.getString(4);
            a.totalEpisodesCount++;
            if ("READY".equals(st) && path != null && new File(path).exists()) {
                a.readyEpisodesCount++;
                a.totalBytes += sz;
                if ("vf".equalsIgnoreCase(lang)) a.hasVf = true;
                else a.hasVostfr = true;
            }
        }
        ce.close();

        return new ArrayList<>(map.values());
    }

    public synchronized Models.AnimeItem getAnime(String slug) {
        for (Models.AnimeItem item : getLibraryAnimes(null)) {
            if (item.slug.equals(slug)) return item;
        }
        return null;
    }

    public synchronized List<Models.EpisodeItem> getEpisodesForAnime(String slug) {
        SQLiteDatabase db = getReadableDatabase();
        List<Models.EpisodeItem> list = new ArrayList<>();
        Cursor c = db.rawQuery(
                "SELECT id, anime_slug, anime_title, cover_url, season_num, season_name, episode_num, language, source_page_url, franime_id, local_path, size_bytes, status, progress_pct, error_msg " +
                        "FROM episodes WHERE anime_slug = ? ORDER BY season_num ASC, episode_num ASC, language ASC",
                new String[]{slug}
        );
        while (c.moveToNext()) {
            list.add(readEpisodeCursor(c));
        }
        c.close();
        return list;
    }

    public synchronized List<Models.EpisodeItem> getActiveOrQueuedDownloads() {
        SQLiteDatabase db = getReadableDatabase();
        List<Models.EpisodeItem> list = new ArrayList<>();
        Cursor c = db.rawQuery(
                "SELECT id, anime_slug, anime_title, cover_url, season_num, season_name, episode_num, language, source_page_url, franime_id, local_path, size_bytes, status, progress_pct, error_msg " +
                        "FROM episodes WHERE status IN ('DOWNLOADING', 'QUEUED', 'FAILED') ORDER BY CASE status WHEN 'DOWNLOADING' THEN 0 WHEN 'QUEUED' THEN 1 ELSE 2 END, season_num ASC, episode_num ASC",
                null
        );
        while (c.moveToNext()) {
            list.add(readEpisodeCursor(c));
        }
        c.close();
        return list;
    }

    public synchronized Models.EpisodeItem getEpisodeById(String id) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT id, anime_slug, anime_title, cover_url, season_num, season_name, episode_num, language, source_page_url, franime_id, local_path, size_bytes, status, progress_pct, error_msg " +
                        "FROM episodes WHERE id = ?",
                new String[]{id}
        );
        Models.EpisodeItem item = null;
        if (c.moveToFirst()) item = readEpisodeCursor(c);
        c.close();
        return item;
    }

    public synchronized List<Models.EpisodeItem> getReadyVariants(String slug, int seasonNum, int epNum) {
        SQLiteDatabase db = getReadableDatabase();
        List<Models.EpisodeItem> list = new ArrayList<>();
        Cursor c = db.rawQuery(
                "SELECT id, anime_slug, anime_title, cover_url, season_num, season_name, episode_num, language, source_page_url, franime_id, local_path, size_bytes, status, progress_pct, error_msg " +
                        "FROM episodes WHERE anime_slug = ? AND season_num = ? AND episode_num = ? AND status = 'READY'",
                new String[]{slug, String.valueOf(seasonNum), String.valueOf(epNum)}
        );
        while (c.moveToNext()) {
            Models.EpisodeItem ep = readEpisodeCursor(c);
            if (ep.localPath != null && new File(ep.localPath).exists()) {
                list.add(ep);
            }
        }
        c.close();
        return list;
    }

    public synchronized Models.EpisodeItem findNextReadyEpisode(String slug, int seasonNum, int epNum, String preferredLang) {
        List<Models.EpisodeItem> all = getEpisodesForAnime(slug);
        Models.EpisodeItem fallback = null;
        for (Models.EpisodeItem ep : all) {
            if (!"READY".equals(ep.status) || ep.localPath == null || !new File(ep.localPath).exists()) continue;
            boolean isNext = (ep.seasonNum == seasonNum && ep.episodeNum > epNum) || (ep.seasonNum > seasonNum);
            if (!isNext) continue;
            if (fallback == null) {
                fallback = ep;
            }
            if (ep.seasonNum == fallback.seasonNum && ep.episodeNum == fallback.episodeNum && ep.language.equalsIgnoreCase(preferredLang)) {
                return ep;
            }
            if (ep.seasonNum > fallback.seasonNum || ep.episodeNum > fallback.episodeNum) {
                break;
            }
        }
        return fallback;
    }

    private Models.EpisodeItem readEpisodeCursor(Cursor c) {
        Models.EpisodeItem ep = new Models.EpisodeItem();
        ep.id = c.getString(0);
        ep.animeSlug = c.getString(1);
        ep.animeTitle = c.getString(2);
        ep.coverUrl = c.getString(3);
        ep.seasonNum = c.getInt(4);
        ep.seasonName = c.getString(5);
        ep.episodeNum = c.getInt(6);
        ep.language = c.getString(7);
        ep.sourcePageUrl = c.getString(8);
        ep.franimeId = c.getInt(9);
        ep.localPath = c.getString(10);
        ep.sizeBytes = c.getLong(11);
        ep.status = c.getString(12);
        ep.progressPct = c.getInt(13);
        ep.errorMsg = c.getString(14);
        return ep;
    }

    private static void deleteLocalMedia(String localPath) {
        if (localPath == null) return;
        File f = new File(localPath);
        if ("playlist.m3u8".equals(f.getName()) && f.getParentFile() != null) {
            File dir = f.getParentFile();
            File[] children = dir.listFiles();
            if (children != null) {
                for (File c : children) c.delete();
            }
            dir.delete();
        } else if (f.exists()) {
            f.delete();
        }
    }

    public synchronized void deleteEpisodeFileAndRecord(String epId) {
        com.miku.flix.engine.EpisodeDownloadService.cancelEpisode(epId);
        Models.EpisodeItem ep = getEpisodeById(epId);
        if (ep != null) deleteLocalMedia(ep.localPath);
        getWritableDatabase().delete("episodes", "id = ?", new String[]{epId});
    }

    public synchronized void deleteAnimeCompletely(String slug) {
        com.miku.flix.engine.EpisodeDownloadService.cancelAnime(slug);
        for (Models.EpisodeItem ep : getEpisodesForAnime(slug)) {
            com.miku.flix.engine.EpisodeDownloadService.cancelEpisode(ep.id);
            deleteLocalMedia(ep.localPath);
        }
        File dir = new File(getEpisodesBaseDir(), slug);
        if (dir.exists()) {
            File[] children = dir.listFiles();
            if (children != null) {
                for (File ch : children) ch.delete();
            }
            dir.delete();
        }
        SQLiteDatabase db = getWritableDatabase();
        db.delete("episodes", "anime_slug = ?", new String[]{slug});
        db.delete("animes", "slug = ?", new String[]{slug});
    }

    public synchronized void saveWatchProgress(Models.WatchProgress wp, boolean fromServer) {
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.rawQuery("SELECT updated_at FROM watch_progress WHERE progress_key = ?", new String[]{wp.progressKey});
        if (c.moveToFirst()) {
            double existingTs = c.getDouble(0);
            if (existingTs > wp.updatedAtSec) {
                c.close();
                return;
            }
        }
        c.close();

        ContentValues cv = new ContentValues();
        cv.put("progress_key", wp.progressKey);
        cv.put("anime_slug", wp.animeSlug);
        cv.put("anime_title", wp.animeTitle);
        cv.put("thumbnail", wp.thumbnail);
        cv.put("season_num", wp.seasonNum);
        cv.put("episode_num", wp.episodeNum);
        cv.put("language", wp.language != null ? wp.language : "vostfr");
        cv.put("position_ms", wp.positionMs);
        cv.put("duration_ms", wp.durationMs);
        cv.put("updated_at", wp.updatedAtSec);
        cv.put("dirty_sync", fromServer ? 0 : 1);
        db.insertWithOnConflict("watch_progress", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized Models.WatchProgress getWatchProgress(String progressKey) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT progress_key, anime_slug, anime_title, thumbnail, season_num, episode_num, language, position_ms, duration_ms, updated_at, dirty_sync " +
                        "FROM watch_progress WHERE progress_key = ?",
                new String[]{progressKey}
        );
        Models.WatchProgress wp = null;
        if (c.moveToFirst()) wp = readProgressCursor(c);
        c.close();
        return wp;
    }

    public synchronized boolean isEpisodeWatched(String animeSlug, int seasonNum, int episodeNum) {
        String key = buildProgressKey(animeSlug, seasonNum, episodeNum);
        Models.WatchProgress wp = getWatchProgress(key);
        return wp != null && wp.durationMs > 0 && (wp.positionMs * 100L / wp.durationMs) >= 90;
    }

    public synchronized void setEpisodeWatched(Models.EpisodeItem ep, boolean watched) {
        if (ep == null) return;
        String key = buildProgressKey(ep.animeSlug, ep.seasonNum, ep.episodeNum);
        SQLiteDatabase db = getWritableDatabase();
        if (!watched) {
            db.delete("watch_progress", "progress_key = ?", new String[]{key});
            return;
        }
        Models.WatchProgress existing = getWatchProgress(key);
        long dur = (existing != null && existing.durationMs > 0) ? existing.durationMs : 1_500_000L;
        Models.WatchProgress wp = new Models.WatchProgress();
        wp.progressKey = key;
        wp.animeSlug = ep.animeSlug;
        wp.animeTitle = ep.animeTitle;
        wp.thumbnail = ep.coverUrl;
        wp.seasonNum = ep.seasonNum;
        wp.episodeNum = ep.episodeNum;
        wp.language = ep.language;
        wp.durationMs = dur;
        wp.positionMs = dur;
        wp.updatedAtSec = System.currentTimeMillis() / 1000.0;
        saveWatchProgress(wp, false);
        if (isAutoDeleteWatched()) {
            deleteEpisodeFileAndRecord(ep.id);
        }
    }

    public synchronized int purgeWatchedLocalFiles() {
        int removed = 0;
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT id, anime_slug, season_num, episode_num FROM episodes WHERE status = 'READY'", null);
        java.util.List<String> toDelete = new java.util.ArrayList<>();
        while (c.moveToNext()) {
            String id = c.getString(0);
            String slug = c.getString(1);
            int sNum = c.getInt(2);
            int eNum = c.getInt(3);
            if (isEpisodeWatched(slug, sNum, eNum)) {
                toDelete.add(id);
            }
        }
        c.close();
        for (String id : toDelete) {
            deleteEpisodeFileAndRecord(id);
            removed++;
        }
        return removed;
    }

    public synchronized int getUnwatchedReadyCount(String animeSlug) {
        java.util.Set<String> seenEp = new java.util.HashSet<>();
        int unwatched = 0;
        for (Models.EpisodeItem ep : getEpisodesForAnime(animeSlug)) {
            if (!"READY".equals(ep.status)) continue;
            String k = ep.seasonNum + ":" + ep.episodeNum;
            if (seenEp.add(k)) {
                if (!isEpisodeWatched(animeSlug, ep.seasonNum, ep.episodeNum)) {
                    unwatched++;
                }
            }
        }
        return unwatched;
    }

    public synchronized Models.WatchProgress getLatestProgressForAnime(String slug) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT progress_key, anime_slug, anime_title, thumbnail, season_num, episode_num, language, position_ms, duration_ms, updated_at, dirty_sync " +
                        "FROM watch_progress WHERE anime_slug = ? ORDER BY updated_at DESC LIMIT 1",
                new String[]{slug}
        );
        Models.WatchProgress wp = null;
        if (c.moveToFirst()) wp = readProgressCursor(c);
        c.close();
        return wp;
    }

    public synchronized List<Models.WatchProgress> getContinueWatchingList() {
        SQLiteDatabase db = getReadableDatabase();
        List<Models.WatchProgress> out = new ArrayList<>();
        Map<String, Boolean> seenAnime = new LinkedHashMap<>();
        Cursor c = db.rawQuery(
                "SELECT progress_key, anime_slug, anime_title, thumbnail, season_num, episode_num, language, position_ms, duration_ms, updated_at, dirty_sync " +
                        "FROM watch_progress ORDER BY updated_at DESC LIMIT 100",
                null
        );
        while (c.moveToNext()) {
            Models.WatchProgress wp = readProgressCursor(c);
            if (wp.positionMs < 4000) continue;
            if (wp.durationMs > 0 && wp.positionMs >= wp.durationMs * 0.95) continue;
            if (seenAnime.containsKey(wp.animeSlug)) continue;
            if (getReadyVariants(wp.animeSlug, wp.seasonNum, wp.episodeNum).isEmpty()) continue;
            seenAnime.put(wp.animeSlug, true);
            out.add(wp);
        }
        c.close();
        return out;
    }

    public synchronized List<Models.WatchProgress> getDirtyProgressItems() {
        SQLiteDatabase db = getReadableDatabase();
        List<Models.WatchProgress> out = new ArrayList<>();
        Cursor c = db.rawQuery(
                "SELECT progress_key, anime_slug, anime_title, thumbnail, season_num, episode_num, language, position_ms, duration_ms, updated_at, dirty_sync " +
                        "FROM watch_progress WHERE dirty_sync = 1 ORDER BY updated_at DESC LIMIT 150",
                null
        );
        while (c.moveToNext()) out.add(readProgressCursor(c));
        c.close();
        return out;
    }

    public synchronized List<Models.WatchProgress> getWatchedHistoryAnimes() {
        SQLiteDatabase db = getReadableDatabase();
        List<Models.WatchProgress> out = new ArrayList<>();
        Map<String, Boolean> seenAnime = new LinkedHashMap<>();
        Cursor c = db.rawQuery(
                "SELECT progress_key, anime_slug, anime_title, thumbnail, season_num, episode_num, language, position_ms, duration_ms, updated_at, dirty_sync " +
                        "FROM watch_progress ORDER BY updated_at DESC LIMIT 300",
                null
        );
        while (c.moveToNext()) {
            Models.WatchProgress wp = readProgressCursor(c);
            if (wp.animeSlug == null || wp.animeSlug.isEmpty()) continue;
            if (wp.positionMs < 4000) continue;
            if (seenAnime.containsKey(wp.animeSlug)) continue;
            seenAnime.put(wp.animeSlug, true);
            out.add(wp);
        }
        c.close();
        return out;
    }

    public synchronized void clearWatchHistoryForAnime(String slug) {
        if (slug == null || slug.isEmpty()) return;
        getWritableDatabase().delete("watch_progress", "anime_slug = ?", new String[]{slug});
    }

    public synchronized void markAllProgressSynced() {
        ContentValues cv = new ContentValues();
        cv.put("dirty_sync", 0);
        getWritableDatabase().update("watch_progress", cv, "dirty_sync = 1", null);
    }

    private Models.WatchProgress readProgressCursor(Cursor c) {
        Models.WatchProgress wp = new Models.WatchProgress();
        wp.progressKey = c.getString(0);
        wp.animeSlug = c.getString(1);
        wp.animeTitle = c.getString(2);
        wp.thumbnail = c.getString(3);
        wp.seasonNum = c.getInt(4);
        wp.episodeNum = c.getInt(5);
        wp.language = c.getString(6);
        wp.positionMs = c.getLong(7);
        wp.durationMs = c.getLong(8);
        wp.updatedAtSec = c.getDouble(9);
        wp.dirtySync = c.getInt(10) == 1;
        return wp;
    }

    public synchronized String exportBackupJson() throws Exception {
        org.json.JSONObject root = new org.json.JSONObject();
        root.put("app", "AkumaStream");
        root.put("version", 1);
        root.put("exported_at", System.currentTimeMillis());

        org.json.JSONObject prefsObj = new org.json.JSONObject();
        prefsObj.put("preferred_lang", getPreferredLanguage());
        prefsObj.put("preferred_quality", getPreferredQualityHeight());
        prefsObj.put("auto_play_next", isAutoPlayNext());
        prefsObj.put("auto_skip_intro", isAutoSkipIntro());
        root.put("prefs", prefsObj);

        org.json.JSONArray wlArr = new org.json.JSONArray();
        for (Models.AnimeItem w : getWatchlist()) {
            org.json.JSONObject wo = new org.json.JSONObject();
            wo.put("slug", w.slug);
            wo.put("title", w.title);
            wo.put("cover_url", w.coverUrl);
            wo.put("synopsis", w.synopsis);
            wo.put("source_url", w.sourceUrl);
            wo.put("added_at", w.addedAt);
            wlArr.put(wo);
        }
        root.put("watchlist", wlArr);

        org.json.JSONArray wpArr = new org.json.JSONArray();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT progress_key, anime_slug, anime_title, thumbnail, season_num, episode_num, language, position_ms, duration_ms, updated_at, dirty_sync FROM watch_progress",
                null
        );
        while (c.moveToNext()) {
            Models.WatchProgress wp = readProgressCursor(c);
            org.json.JSONObject po = new org.json.JSONObject();
            po.put("progress_key", wp.progressKey);
            po.put("anime_slug", wp.animeSlug);
            po.put("anime_title", wp.animeTitle);
            po.put("thumbnail", wp.thumbnail);
            po.put("season_num", wp.seasonNum);
            po.put("episode_num", wp.episodeNum);
            po.put("language", wp.language);
            po.put("position_ms", wp.positionMs);
            po.put("duration_ms", wp.durationMs);
            po.put("updated_at", wp.updatedAtSec);
            wpArr.put(po);
        }
        c.close();
        root.put("watch_progress", wpArr);
        return root.toString(2);
    }

    public synchronized int[] importBackupJson(String rawJson) throws Exception {
        org.json.JSONObject root = new org.json.JSONObject(rawJson);
        org.json.JSONObject prefsObj = root.optJSONObject("prefs");
        if (prefsObj != null) {
            if (prefsObj.has("preferred_lang")) setPreferredLanguage(prefsObj.optString("preferred_lang", "vostfr"));
            if (prefsObj.has("preferred_quality")) setPreferredQualityHeight(prefsObj.optInt("preferred_quality", 1080));
            if (prefsObj.has("auto_play_next")) setAutoPlayNext(prefsObj.optBoolean("auto_play_next", true));
            if (prefsObj.has("auto_skip_intro")) setAutoSkipIntro(prefsObj.optBoolean("auto_skip_intro", false));
        }

        int wlCount = 0;
        org.json.JSONArray wlArr = root.optJSONArray("watchlist");
        if (wlArr != null) {
            SQLiteDatabase db = getWritableDatabase();
            for (int i = 0; i < wlArr.length(); i++) {
                org.json.JSONObject wo = wlArr.optJSONObject(i);
                if (wo == null) continue;
                String slug = wo.optString("slug", "").trim();
                if (slug.isEmpty()) continue;
                ContentValues cv = new ContentValues();
                cv.put("slug", slug);
                cv.put("title", wo.optString("title", slug));
                cv.put("cover_url", wo.optString("cover_url", ""));
                cv.put("synopsis", wo.optString("synopsis", ""));
                cv.put("source_url", wo.optString("source_url", ""));
                cv.put("added_at", wo.optLong("added_at", System.currentTimeMillis()));
                db.insertWithOnConflict("watchlist", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                wlCount++;
            }
        }

        int wpCount = 0;
        org.json.JSONArray wpArr = root.optJSONArray("watch_progress");
        if (wpArr != null) {
            for (int i = 0; i < wpArr.length(); i++) {
                org.json.JSONObject po = wpArr.optJSONObject(i);
                if (po == null) continue;
                Models.WatchProgress wp = new Models.WatchProgress();
                wp.progressKey = po.optString("progress_key", "");
                wp.animeSlug = po.optString("anime_slug", "");
                if (wp.progressKey.isEmpty() || wp.animeSlug.isEmpty()) continue;
                wp.animeTitle = po.optString("anime_title", wp.animeSlug);
                wp.thumbnail = po.optString("thumbnail", "");
                wp.seasonNum = po.optInt("season_num", 1);
                wp.episodeNum = po.optInt("episode_num", 1);
                wp.language = po.optString("language", "vostfr");
                wp.positionMs = po.optLong("position_ms", 0);
                wp.durationMs = po.optLong("duration_ms", 0);
                wp.updatedAtSec = po.optDouble("updated_at", System.currentTimeMillis() / 1000.0);
                saveWatchProgress(wp, true);
                wpCount++;
            }
        }
        return new int[]{wlCount, wpCount};
    }
}
