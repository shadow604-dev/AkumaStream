package com.miku.flix.engine;

import android.content.Context;

import com.miku.flix.data.Models;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class AnimeSearchEngine {

    private static List<Models.SearchResult> cachedCatalog = null;
    private static Map<Integer, JSONObject> cachedObjectsById = null;
    private static long lastOnlineRefreshMs = 0;

    private static final List<String> FEATURED_KEYWORDS = Arrays.asList(
            "solo leveling", "cyberpunk", "shangri-la", "jujutsu kaisen", "demon slayer",
            "kimetsu", "frieren", "chainsaw man", "one piece", "shingeki", "attack on titan",
            "blue lock", "re:zero", "eminence in shadow", "mushoku tensei", "bleach",
            "hunter x hunter", "death note", "naruto", "vinland saga", "dr. stone", "overlord"
    );

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build();

    public static synchronized List<Models.SearchResult> ensureCatalogLoaded(Context ctx) {
        if (cachedCatalog != null && !cachedCatalog.isEmpty()) {
            maybeRefreshCatalogAsync(ctx);
            return cachedCatalog;
        }
        List<Models.SearchResult> loaded = new ArrayList<>();
        File cachedFile = new File(ctx.getFilesDir(), "franime_catalog_live.json");
        try {
            if (cachedFile.exists() && cachedFile.length() > 10000) {
                try (InputStream is = new FileInputStream(cachedFile)) {
                    loaded = parseFranimeCatalogJson(readStream(is));
                }
            }
        } catch (Exception ignored) {
        }

        if (loaded.isEmpty()) {
            try (InputStream is = ctx.getAssets().open("franime_catalog.json")) {
                loaded = parseFranimeCatalogJson(readStream(is));
            } catch (Exception ignored) {
            }
        }

        cachedCatalog = loaded;
        maybeRefreshCatalogAsync(ctx);
        return cachedCatalog;
    }

    private static void maybeRefreshCatalogAsync(Context ctx) {
        long now = System.currentTimeMillis();
        if (now - lastOnlineRefreshMs < 3600_000L) return;
        lastOnlineRefreshMs = now;
        final Context appCtx = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                Request req = new Request.Builder()
                        .url("https://api.franime.fr/api/animes/")
                        .header("User-Agent", "Mozilla/5.0")
                        .build();
                try (Response r = HTTP.newCall(req).execute()) {
                    if (r.isSuccessful() && r.body() != null) {
                        String raw = r.body().string();
                        List<Models.SearchResult> fresh = parseFranimeCatalogJson(raw);
                        if (fresh.size() > 100) {
                            File out = new File(appCtx.getFilesDir(), "franime_catalog_live.json");
                            try (FileOutputStream fos = new FileOutputStream(out)) {
                                fos.write(raw.getBytes(StandardCharsets.UTF_8));
                            }
                            synchronized (AnimeSearchEngine.class) {
                                cachedCatalog = fresh;
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }).start();
    }

    private static String readStream(InputStream is) throws Exception {
        StringBuilder sb = new StringBuilder();
        BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        char[] buf = new char[8192];
        int n;
        while ((n = br.read(buf)) != -1) sb.append(buf, 0, n);
        return sb.toString();
    }

    private static List<Models.SearchResult> parseFranimeCatalogJson(String raw) throws Exception {
        JSONArray arr = new JSONArray(raw);
        List<Models.SearchResult> list = new ArrayList<>(arr.length());
        Map<Integer, JSONObject> objMap = new java.util.HashMap<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            int fid = o.optInt("id", 0);
            if (fid > 0) objMap.put(fid, o);
            Models.SearchResult sr = new Models.SearchResult();
            sr.franimeId = fid;
            sr.title = o.optString("title", "").trim();
            sr.titleOriginal = o.optString("titleO", "").trim();
            if (sr.title.isEmpty()) sr.title = sr.titleOriginal;
            if (sr.title.isEmpty()) continue;

            sr.slug = slugify(sr.titleOriginal.isEmpty() ? sr.title : sr.titleOriginal);
            sr.coverUrl = o.optString("poster", o.optString("affiche", ""));
            sr.synopsis = o.optString("description", "");
            sr.hasVf = o.optBoolean("has_vf", false) || (o.has("updatedDateVF") && !o.isNull("updatedDateVF") && !o.optString("updatedDateVF", "").trim().isEmpty());
            sr.hasVostfr = o.optBoolean("has_vo", false);
            sr.status = o.optString("status", "").trim();
            JSONArray genresArr = o.optJSONArray("themes");
            if (genresArr == null) genresArr = o.optJSONArray("genres");
            if (genresArr != null) {
                for (int g = 0; g < genresArr.length(); g++) {
                    String gn = genresArr.optString(g, "").trim();
                    if (!gn.isEmpty()) sr.genres.add(gn);
                }
            }

            sr.aliases.add(sr.title);
            if (!sr.titleOriginal.isEmpty()) sr.aliases.add(sr.titleOriginal);
            JSONObject titlesObj = o.optJSONObject("titles");
            if (titlesObj != null) {
                addIfPresent(sr.aliases, titlesObj.optString("en_jp", ""));
                addIfPresent(sr.aliases, titlesObj.optString("en_us", ""));
                addIfPresent(sr.aliases, titlesObj.optString("fr_fr", ""));
            }

            JSONArray saisons = o.optJSONArray("saisons");
            if (saisons != null) {
                sr.seasonsCount = saisons.length();
                int tot = 0;
                for (int s = 0; s < saisons.length(); s++) {
                    JSONObject so = saisons.optJSONObject(s);
                    if (so != null) {
                        JSONArray epsArr = so.optJSONArray("episodes");
                        int cnt = so.optInt("episodes_count", 0);
                        if (cnt == 0 && epsArr != null) {
                            cnt = epsArr.length();
                        }
                        if ((!sr.hasVf || !sr.hasVostfr) && epsArr != null) {
                            for (int e = 0; e < epsArr.length(); e++) {
                                JSONObject eo = epsArr.optJSONObject(e);
                                JSONObject langObj = eo != null ? eo.optJSONObject("lang") : null;
                                if (langObj == null) continue;
                                if (!sr.hasVf) {
                                    JSONObject vfObj = langObj.optJSONObject("vf");
                                    JSONArray lecs = vfObj != null ? vfObj.optJSONArray("lecteurs") : null;
                                    if (lecs != null && lecs.length() > 0) sr.hasVf = true;
                                }
                                if (!sr.hasVostfr) {
                                    JSONObject voObj = langObj.optJSONObject("vo");
                                    if (voObj == null) voObj = langObj.optJSONObject("vostfr");
                                    JSONArray lecs = voObj != null ? voObj.optJSONArray("lecteurs") : null;
                                    if (lecs != null && lecs.length() > 0) sr.hasVostfr = true;
                                }
                                if (sr.hasVf && sr.hasVostfr) break;
                            }
                        }
                        tot += cnt;
                    }
                }
                sr.totalEpisodes = tot;
            } else {
                sr.seasonsCount = 1;
            }
            list.add(sr);
        }
        synchronized (AnimeSearchEngine.class) {
            cachedObjectsById = objMap;
        }
        return list;
    }

    public static JSONObject getFranimeCatalogObjectById(Context ctx, int franimeId) {
        if (franimeId <= 0) return null;
        ensureCatalogLoaded(ctx);
        synchronized (AnimeSearchEngine.class) {
            return cachedObjectsById != null ? cachedObjectsById.get(franimeId) : null;
        }
    }

    private static void addIfPresent(List<String> list, String v) {
        if (v != null && !v.trim().isEmpty() && !list.contains(v.trim())) {
            list.add(v.trim());
        }
    }

    public static String slugify(String input) {
        if (input == null) return "anime";
        String s = input.toLowerCase(Locale.ROOT)
                .replaceAll("[àáâãäå]", "a")
                .replaceAll("[èéêë]", "e")
                .replaceAll("[ìíîï]", "i")
                .replaceAll("[òóôõö]", "o")
                .replaceAll("[ùúûü]", "u")
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        return s.isEmpty() ? "anime" : s;
    }

    public static String normalizeSearch(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    public static List<Models.SearchResult> getPopularAnimes(Context ctx, int limit) {
        List<Models.SearchResult> catalog = ensureCatalogLoaded(ctx);
        Map<String, Models.SearchResult> picked = new LinkedHashMap<>();
        for (String kw : FEATURED_KEYWORDS) {
            String nkw = normalizeSearch(kw);
            for (Models.SearchResult sr : catalog) {
                if (picked.size() >= limit) break;
                if (normalizeSearch(sr.title).contains(nkw) || normalizeSearch(sr.titleOriginal).contains(nkw)) {
                    picked.put(sr.slug, sr);
                    break;
                }
            }
        }
        for (int i = catalog.size() - 1; i >= 0 && picked.size() < limit; i--) {
            Models.SearchResult sr = catalog.get(i);
            if (sr.coverUrl != null && sr.coverUrl.startsWith("http")) {
                picked.putIfAbsent(sr.slug, sr);
            }
        }
        return new ArrayList<>(picked.values());
    }

    public static List<Models.SearchResult> searchAnimes(Context ctx, String query) {
        return searchAnimes(ctx, query, "ALL");
    }

    public static List<Models.SearchResult> searchAnimes(Context ctx, String query, String filterMode) {
        String q = query == null ? "" : query.trim();
        String fm = filterMode == null ? "ALL" : filterMode.trim();
        if (q.isEmpty()) {
            if ("ALL".equalsIgnoreCase(fm)) return getPopularAnimes(ctx, 160);
            List<Models.SearchResult> catalog = ensureCatalogLoaded(ctx);
            List<Models.SearchResult> filtered = new ArrayList<>();
            for (int i = catalog.size() - 1; i >= 0 && filtered.size() < 160; i--) {
                Models.SearchResult sr = catalog.get(i);
                if (matchesFilter(sr, fm)) filtered.add(sr);
            }
            return filtered;
        }

        List<Models.SearchResult> catalog = ensureCatalogLoaded(ctx);
        String nq = normalizeSearch(q);
        String[] tokens = q.toLowerCase(Locale.ROOT).split("\\s+");

        List<Models.SearchResult> exactOrPrefix = new ArrayList<>();
        List<Models.SearchResult> partial = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();

        for (Models.SearchResult sr : catalog) {
            boolean match = false;
            boolean strong = false;
            for (String alias : sr.aliases) {
                String na = normalizeSearch(alias);
                if (na.equals(nq) || na.startsWith(nq)) {
                    match = true;
                    strong = true;
                    break;
                }
                if (na.contains(nq)) {
                    match = true;
                } else {
                    String low = alias.toLowerCase(Locale.ROOT);
                    boolean allTok = true;
                    for (String t : tokens) {
                        if (!t.isEmpty() && !low.contains(t)) {
                            allTok = false;
                            break;
                        }
                    }
                    if (allTok) match = true;
                }
            }
            if (match && !seen.containsKey(sr.slug) && matchesFilter(sr, fm)) {
                seen.put(sr.slug, true);
                if (strong) exactOrPrefix.add(sr);
                else partial.add(sr);
            }
        }

        List<Models.SearchResult> combined = new ArrayList<>(exactOrPrefix);
        combined.addAll(partial);

        // Complément en direct via Anime-Sama pour les séries/animés absents de FRAnime
        if (q.length() >= 2 && ("ALL".equalsIgnoreCase(fm) || "VF".equalsIgnoreCase(fm) || "VOSTFR".equalsIgnoreCase(fm))) {
            List<Models.SearchResult> asOnline = searchAnimeSamaOnline(ctx, q, 12);
            for (Models.SearchResult a : asOnline) {
                if (!seen.containsKey(a.slug)) {
                    seen.put(a.slug, true);
                    combined.add(a);
                }
            }
        }

        // Complément en direct via AniList GraphQL pour les animés très récents hors catalogue
        if (combined.size() < 12) {
            List<Models.SearchResult> online = searchAniListOnline(q, 10);
            for (Models.SearchResult o : online) {
                if (!seen.containsKey(o.slug)) {
                    seen.put(o.slug, true);
                    combined.add(o);
                }
            }
        }

        return combined.size() > 50 ? combined.subList(0, 50) : combined;
    }

    private static boolean matchesFilter(Models.SearchResult sr, String fm) {
        if (fm == null || fm.isEmpty() || "ALL".equalsIgnoreCase(fm)) return true;
        if ("VF".equalsIgnoreCase(fm)) return sr.hasVf;
        if ("VOSTFR".equalsIgnoreCase(fm)) return sr.hasVostfr;
        if ("ONGOING".equalsIgnoreCase(fm)) {
            String st = sr.status != null ? sr.status.toLowerCase(Locale.ROOT) : "";
            return st.contains("cours") || st.contains("ongoing");
        }
        if ("FINISHED".equalsIgnoreCase(fm)) {
            String st = sr.status != null ? sr.status.toLowerCase(Locale.ROOT) : "";
            return st.contains("termin") || st.contains("fini");
        }
        if (fm.startsWith("GENRE:")) {
            String target = fm.substring(6).trim().toLowerCase(Locale.ROOT);
            for (String g : sr.genres) {
                if (g.toLowerCase(Locale.ROOT).contains(target)) return true;
            }
            return false;
        }
        return true;
    }

    public static Models.SearchResult findInCatalogByIdOrSlug(Context ctx, int franimeId, String slugOrTitle) {
        List<Models.SearchResult> catalog = ensureCatalogLoaded(ctx);
        if (franimeId > 0) {
            for (Models.SearchResult sr : catalog) {
                if (sr.franimeId == franimeId) return sr;
            }
        }
        if (slugOrTitle != null && !slugOrTitle.isEmpty()) {
            String target = normalizeSearch(slugOrTitle);
            for (Models.SearchResult sr : catalog) {
                for (String al : sr.aliases) {
                    if (normalizeSearch(al).equals(target)) return sr;
                }
            }
        }
        return null;
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, int[]> AS_COUNT_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    private static List<Models.SearchResult> searchAnimeSamaOnline(Context ctx, String query, int limit) {
        List<Models.SearchResult> out = new ArrayList<>();
        try {
            String searchUrl = "https://anime-sama.tv/catalogue/?search=" + android.net.Uri.encode(query);
            Request req = new Request.Builder()
                    .url(searchUrl)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
                    .header("Referer", "https://anime-sama.tv/")
                    .build();
            String html = null;
            try (Response resp = HTTP.newCall(req).execute()) {
                if (resp.isSuccessful() && resp.body() != null) {
                    html = resp.body().string();
                }
            }
            if ((html == null || !html.contains("as-carte-oeuvre")) && ctx != null) {
                html = WebViewFetcher.fetchText(ctx, searchUrl, "https://anime-sama.tv/", 8);
            }
            if (html == null || html.isEmpty()) return out;

            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                    "data-url=[\"'](/catalogue/([a-z0-9-]+)/?)[\"'][^>]*data-nom=[\"']([^\"']+)[\"'](?:[^>]*data-img=[\"']([^\"']+)[\"'])?",
                    java.util.regex.Pattern.CASE_INSENSITIVE
            ).matcher(html);
            while (m.find() && out.size() < limit) {
                String relUrl = m.group(1).trim();
                String slug = m.group(2).trim().toLowerCase(Locale.ROOT);
                String title = m.group(3).trim();
                String img = m.group(4) != null ? m.group(4).trim() : "";

                Models.SearchResult sr = new Models.SearchResult();
                sr.slug = slug;
                sr.title = title;
                sr.titleOriginal = title;
                sr.coverUrl = img;
                sr.directUrl = "https://anime-sama.tv" + (relUrl.endsWith("/") ? relUrl : (relUrl + "/"));
                sr.hasVostfr = true;
                sr.hasVf = true;
                sr.status = "Anime-Sama";
                sr.aliases.add(title);
                sr.aliases.add(slug.replace("-", " "));
                int[] cachedCounts = AS_COUNT_CACHE.get(slug);
                if (cachedCounts != null) {
                    sr.seasonsCount = cachedCounts[0];
                    sr.totalEpisodes = cachedCounts[1];
                }
                out.add(sr);
            }

            // Enrichir en parallèle le nombre de saisons et d'épisodes pour les cartes Anime-Sama non encore en cache
            List<Models.SearchResult> toProbe = new ArrayList<>();
            for (Models.SearchResult sr : out) {
                if (sr.seasonsCount == 0 && sr.totalEpisodes == 0) toProbe.add(sr);
            }
            if (!toProbe.isEmpty()) {
                java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
                List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
                for (Models.SearchResult sr : toProbe) {
                    futures.add(pool.submit(() -> {
                        try {
                            Request catReq = new Request.Builder()
                                    .url(sr.directUrl)
                                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
                                    .header("Referer", "https://anime-sama.tv/")
                                    .build();
                            String catHtml = null;
                            try (Response cr = HTTP.newCall(catReq).execute()) {
                                if (cr.isSuccessful() && cr.body() != null) catHtml = cr.body().string();
                            }
                            if (catHtml == null && ctx != null) {
                                catHtml = WebViewFetcher.fetchText(ctx, sr.directUrl, "https://anime-sama.tv/", 5);
                            }
                            if (catHtml == null) return;
                            java.util.Set<String> sParts = new java.util.LinkedHashSet<>();
                            java.util.regex.Matcher mp = java.util.regex.Pattern.compile(
                                    "panneauAnime\\s*\\(\\s*[\"'][^\"']+[\"']\\s*,\\s*[\"']([^\"']+)[\"']\\s*\\)"
                            ).matcher(catHtml);
                            while (mp.find()) {
                                String p = mp.group(1).trim().toLowerCase(Locale.ROOT);
                                if (p.startsWith("http") || !p.contains("/")) continue;
                                String sp = p.split("/")[0].trim();
                                if (sp.contains("film") || sp.contains("oav") || sp.contains("scan") || sp.equals("url")) continue;
                                sParts.add(sp);
                            }
                            int totalEp = 0;
                            for (String sp : sParts) {
                                int cnt = UniversalAnimeExtractor.probeAnimeSamaEpisodeCount(ctx, "anime-sama.tv", sr.slug, sp, "vostfr");
                                if (cnt <= 0) cnt = UniversalAnimeExtractor.probeAnimeSamaEpisodeCount(ctx, "anime-sama.tv", sr.slug, sp, "vf");
                                totalEp += cnt;
                            }
                            sr.seasonsCount = sParts.size();
                            sr.totalEpisodes = totalEp;
                            if (sr.seasonsCount > 0 || sr.totalEpisodes > 0) {
                                AS_COUNT_CACHE.put(sr.slug, new int[]{sr.seasonsCount, sr.totalEpisodes});
                            }
                        } catch (Exception ignored) {
                        }
                    }));
                }
                pool.shutdown();
                try {
                    pool.awaitTermination(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static List<Models.SearchResult> searchAniListOnline(String q, int limit) {
        List<Models.SearchResult> out = new ArrayList<>();
        try {
            String gql = "query ($s: String, $n: Int) { Page(page: 1, perPage: $n) { media(search: $s, type: ANIME) { title { romaji english } coverImage { large } episodes description(asHtml: false) } } }";
            JSONObject payload = new JSONObject();
            payload.put("query", gql);
            JSONObject vars = new JSONObject();
            vars.put("s", q);
            vars.put("n", limit);
            payload.put("variables", vars);

            Request req = new Request.Builder()
                    .url("https://graphql.anilist.co")
                    .post(RequestBody.create(payload.toString(), MediaType.parse("application/json; charset=utf-8")))
                    .build();
            try (Response r = HTTP.newCall(req).execute()) {
                if (!r.isSuccessful() || r.body() == null) return out;
                JSONObject root = new JSONObject(r.body().string());
                JSONObject data = root.optJSONObject("data");
                if (data == null) return out;
                JSONObject page = data.optJSONObject("Page");
                if (page == null) return out;
                JSONArray media = page.optJSONArray("media");
                if (media == null) return out;
                for (int i = 0; i < media.length(); i++) {
                    JSONObject m = media.optJSONObject(i);
                    if (m == null) continue;
                    JSONObject t = m.optJSONObject("title");
                    String romaji = t != null ? t.optString("romaji", "") : "";
                    String eng = t != null ? t.optString("english", "") : "";
                    String bestTitle = !eng.isEmpty() ? eng : romaji;
                    if (bestTitle.isEmpty()) continue;

                    Models.SearchResult sr = new Models.SearchResult();
                    sr.title = bestTitle;
                    sr.titleOriginal = romaji;
                    sr.slug = slugify(!romaji.isEmpty() ? romaji : bestTitle);
                    JSONObject cov = m.optJSONObject("coverImage");
                    sr.coverUrl = cov != null ? cov.optString("large", "") : "";
                    sr.synopsis = m.optString("description", "");
                    sr.seasonsCount = 1;
                    sr.totalEpisodes = Math.max(1, m.optInt("episodes", 12));
                    sr.hasVostfr = true;
                    sr.hasVf = false;
                    addIfPresent(sr.aliases, romaji);
                    addIfPresent(sr.aliases, eng);
                    out.add(sr);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
