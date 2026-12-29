package com.miku.flix.data;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class ProgressSyncManager {

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final MediaType JSON_MEDIA = MediaType.parse("application/json; charset=utf-8");

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build();

    public static void syncInBackground(Context ctx, Runnable onDoneMainCallback) {
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> {
            try {
                LibraryRepository repo = LibraryRepository.get(appCtx);
                String base = repo.getServerUrl();
                String token = repo.getAuthToken();
                if (base.isEmpty() || token.isEmpty()) return;

                List<Models.WatchProgress> dirty = repo.getDirtyProgressItems();
                if (!dirty.isEmpty()) {
                    JSONArray arr = new JSONArray();
                    for (Models.WatchProgress wp : dirty) {
                        JSONObject o = new JSONObject();
                        o.put("progress_key", wp.progressKey);
                        o.put("anime_slug", wp.animeSlug);
                        o.put("anime_title", wp.animeTitle != null ? wp.animeTitle : wp.animeSlug);
                        o.put("thumbnail", wp.thumbnail != null ? wp.thumbnail : "");
                        o.put("season_num", wp.seasonNum);
                        o.put("episode_num", wp.episodeNum);
                        o.put("language", wp.language != null ? wp.language : "vostfr");
                        o.put("position_ms", wp.positionMs);
                        o.put("duration_ms", wp.durationMs);
                        o.put("updated_at", wp.updatedAtSec);
                        arr.put(o);
                    }
                    JSONObject bodyObj = new JSONObject();
                    bodyObj.put("items", arr);

                    Request req = new Request.Builder()
                            .url(base + "/api/mikuflix/progress")
                            .header("Authorization", "Bearer " + token)
                            .post(RequestBody.create(bodyObj.toString(), JSON_MEDIA))
                            .build();
                    try (Response resp = CLIENT.newCall(req).execute()) {
                        if (resp.isSuccessful() && resp.body() != null) {
                            repo.markAllProgressSynced();
                            applyServerItems(repo, new JSONObject(resp.body().string()).optJSONArray("items"));
                            if (onDoneMainCallback != null) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(onDoneMainCallback);
            }
                            return;
                        }
                    }
                }

                Request getReq = new Request.Builder()
                        .url(base + "/api/mikuflix/progress")
                        .header("Authorization", "Bearer " + token)
                        .get()
                        .build();
                try (Response resp = CLIENT.newCall(getReq).execute()) {
                    if (resp.isSuccessful() && resp.body() != null) {
                        JSONObject resJson = new JSONObject(resp.body().string());
                        applyServerItems(repo, resJson.optJSONArray("items"));
                    }
                }

                // Synchroniser aussi la Watchlist du compte Discord
                List<Models.AnimeItem> localWl = repo.getWatchlist();
                JSONArray wlArr = new JSONArray();
                for (Models.AnimeItem wa : localWl) {
                    JSONObject o = new JSONObject();
                    o.put("slug", wa.slug);
                    o.put("title", wa.title);
                    o.put("cover_url", wa.coverUrl != null ? wa.coverUrl : "");
                    o.put("synopsis", wa.synopsis != null ? wa.synopsis : "");
                    o.put("source_url", wa.sourceUrl != null ? wa.sourceUrl : "");
                    o.put("added_at", wa.addedAt);
                    wlArr.put(o);
                }
                JSONObject wlBody = new JSONObject();
                wlBody.put("items", wlArr);
                Request wlReq = new Request.Builder()
                        .url(base + "/api/mikuflix/watchlist")
                        .header("Authorization", "Bearer " + token)
                        .post(RequestBody.create(wlBody.toString(), JSON_MEDIA))
                        .build();
                try (Response wResp = CLIENT.newCall(wlReq).execute()) {
                    if (wResp.isSuccessful() && wResp.body() != null) {
                        JSONObject wJson = new JSONObject(wResp.body().string());
                        JSONArray srvWl = wJson.optJSONArray("items");
                        if (srvWl != null) {
                            for (int i = 0; i < srvWl.length(); i++) {
                                JSONObject wo = srvWl.optJSONObject(i);
                                if (wo == null) continue;
                                String sl = wo.optString("slug", "");
                                String tl = wo.optString("title", sl);
                                if (!sl.isEmpty() && !repo.isInWatchlist(sl)) {
                                    repo.toggleWatchlist(sl, tl, wo.optString("cover_url", ""), wo.optString("synopsis", ""), wo.optString("source_url", ""));
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // Mode hors-ligne : la progression locale reste en dirty_sync=1 et sera synchronisée plus tard
            }
            if (onDoneMainCallback != null) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(onDoneMainCallback);
            }
        });
    }

    private static void applyServerItems(LibraryRepository repo, JSONArray items) {
        if (items == null) return;
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            Models.WatchProgress wp = new Models.WatchProgress();
            wp.progressKey = o.optString("progress_key", "");
            wp.animeSlug = o.optString("anime_slug", "");
            if (wp.progressKey.isEmpty() || wp.animeSlug.isEmpty()) continue;
            wp.animeTitle = o.optString("anime_title", wp.animeSlug);
            wp.thumbnail = o.optString("thumbnail", "");
            wp.seasonNum = o.optInt("season_num", 1);
            wp.episodeNum = o.optInt("episode_num", 1);
            wp.language = o.optString("language", "vostfr");
            wp.positionMs = o.optLong("position_ms", 0);
            wp.durationMs = o.optLong("duration_ms", 0);
            wp.updatedAtSec = o.optDouble("updated_at", 0);
            repo.saveWatchProgress(wp, true);
        }
    }
}
