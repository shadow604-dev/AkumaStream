package com.miku.flix.engine;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class AniSkipHelper {

    public static class SkipInterval {
        public final String skipType; // op, ed, recap, mixed-op, mixed-ed
        public final long startMs;
        public final long endMs;

        public SkipInterval(String skipType, long startMs, long endMs) {
            this.skipType = skipType;
            this.startMs = startMs;
            this.endMs = endMs;
        }

        public String getButtonLabel() {
            if ("recap".equalsIgnoreCase(skipType)) return "⏩ Passer le Récap";
            if ("ed".equalsIgnoreCase(skipType) || "mixed-ed".equalsIgnoreCase(skipType)) return "⏭️ Passer l'Ending";
            return "⏩ Passer l'Opening";
        }
    }

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build();

    private static File getCacheDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "aniskip_cache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static String safeKey(String s) {
        if (s == null) return "unknown";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
    }

    private static File getEpisodeCacheFile(Context ctx, String slug, int seasonNum, int epNum) {
        return new File(getCacheDir(ctx), safeKey(slug) + "_s" + seasonNum + "_e" + epNum + ".json");
    }

    private static File getMalCacheFile(Context ctx, String slug, int seasonNum) {
        return new File(getCacheDir(ctx), "mal_" + safeKey(slug) + "_s" + seasonNum + ".txt");
    }

    public static List<SkipInterval> getCachedSkips(Context ctx, String slug, int seasonNum, int epNum) {
        File f = getEpisodeCacheFile(ctx, slug, seasonNum, epNum);
        if (!f.exists() || f.length() == 0) return Collections.emptyList();
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int read = fis.read(buf);
            if (read <= 0) return Collections.emptyList();
            return parseIntervalsJson(new String(buf, 0, read, StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return Collections.emptyList();
        }
    }

    public static List<SkipInterval> fetchAndCacheSkips(Context ctx, String animeTitle, String slug, int seasonNum, int epNum) {
        File cacheFile = getEpisodeCacheFile(ctx, slug, seasonNum, epNum);
        if (cacheFile.exists() && cacheFile.length() > 4) {
            List<SkipInterval> cached = getCachedSkips(ctx, slug, seasonNum, epNum);
            if (!cached.isEmpty()) return cached;
            // Si cache vide ("[]") et de moins de 24h, éviter de spammer l'API
            if (System.currentTimeMillis() - cacheFile.lastModified() < 24 * 3600_000L) {
                return cached;
            }
        }

        try {
            int malId = resolveMalId(ctx, animeTitle, slug, seasonNum);
            if (malId <= 0) return Collections.emptyList();

            String url = "https://api.aniskip.com/v2/skip-times/" + malId + "/" + epNum
                    + "?types[]=op&types[]=ed&types[]=recap&types[]=mixed-op&types[]=mixed-ed&episodeLength=0";
            Request req = new Request.Builder()
                    .url(url)
                    .header("User-Agent", "AkumaStream-Android/1.0")
                    .build();
            try (Response r = HTTP.newCall(req).execute()) {
                if (!r.isSuccessful() || r.body() == null) {
                    if (r.code() == 404) {
                        writeString(cacheFile, "[]");
                    }
                    return Collections.emptyList();
                }
                JSONObject obj = new JSONObject(r.body().string());
                if (!obj.optBoolean("found", false)) {
                    writeString(cacheFile, "[]");
                    return Collections.emptyList();
                }
                JSONArray results = obj.optJSONArray("results");
                if (results == null || results.length() == 0) {
                    writeString(cacheFile, "[]");
                    return Collections.emptyList();
                }
                JSONArray compact = new JSONArray();
                for (int i = 0; i < results.length(); i++) {
                    JSONObject item = results.optJSONObject(i);
                    if (item == null) continue;
                    String type = item.optString("skipType", "op");
                    JSONObject inter = item.optJSONObject("interval");
                    if (inter == null) continue;
                    long startMs = (long) (inter.optDouble("startTime", 0) * 1000.0);
                    long endMs = (long) (inter.optDouble("endTime", 0) * 1000.0);
                    if (endMs <= startMs + 3000L) continue;
                    JSONObject row = new JSONObject();
                    row.put("type", type);
                    row.put("startMs", startMs);
                    row.put("endMs", endMs);
                    compact.put(row);
                }
                writeString(cacheFile, compact.toString());
                return parseIntervalsJson(compact.toString());
            }
        } catch (Exception ignored) {
            return Collections.emptyList();
        }
    }

    private static int resolveMalId(Context ctx, String animeTitle, String slug, int seasonNum) {
        File malFile = getMalCacheFile(ctx, slug, seasonNum);
        if (malFile.exists() && malFile.length() > 0) {
            try {
                String raw = readString(malFile).trim();
                int v = Integer.parseInt(raw);
                if (v > 0) return v;
            } catch (Exception ignored) {
            }
        }

        String baseTitle = (animeTitle != null && !animeTitle.trim().isEmpty())
                ? animeTitle.trim()
                : (slug != null ? slug.replace("-", " ") : "");
        if (baseTitle.isEmpty()) return 0;

        int malId = 0;
        if (seasonNum > 1) {
            malId = queryAniListMalId(baseTitle + " Season " + seasonNum);
            if (malId <= 0) malId = queryAniListMalId(baseTitle + " " + seasonNum);
        }
        if (malId <= 0) {
            malId = queryAniListMalId(baseTitle);
        }
        if (malId > 0) {
            writeString(malFile, String.valueOf(malId));
        }
        return malId;
    }

    private static int queryAniListMalId(String search) {
        try {
            String gql = "query ($s: String) { Media(search: $s, type: ANIME) { idMal } }";
            JSONObject payload = new JSONObject();
            payload.put("query", gql);
            JSONObject vars = new JSONObject();
            vars.put("s", search);
            payload.put("variables", vars);

            Request req = new Request.Builder()
                    .url("https://graphql.anilist.co")
                    .post(RequestBody.create(payload.toString(), MediaType.parse("application/json; charset=utf-8")))
                    .build();
            try (Response r = HTTP.newCall(req).execute()) {
                if (!r.isSuccessful() || r.body() == null) return 0;
                JSONObject data = new JSONObject(r.body().string()).optJSONObject("data");
                JSONObject media = data != null ? data.optJSONObject("Media") : null;
                return media != null ? media.optInt("idMal", 0) : 0;
            }
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static List<SkipInterval> parseIntervalsJson(String json) {
        List<SkipInterval> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                out.add(new SkipInterval(
                        o.optString("type", "op"),
                        o.optLong("startMs", 0),
                        o.optLong("endMs", 0)
                ));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void writeString(File f, String s) {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    private static String readString(File f) throws Exception {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int n = fis.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
        }
    }
}
