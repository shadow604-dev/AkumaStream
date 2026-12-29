package com.miku.flix.engine;

import android.content.Context;
import android.net.Uri;
import android.util.Base64;
import android.webkit.CookieManager;

import com.miku.flix.data.LibraryRepository;
import com.miku.flix.data.Models;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class UniversalAnimeExtractor {

    public static class CloudflareBlockedException extends Exception {
        public final String blockedUrl;

        public CloudflareBlockedException(String url, String msg) {
            super(msg);
            this.blockedUrl = url;
        }
    }

    public static class StreamTarget {
        public String streamUrl;
        public String referer;
        public boolean isHls;
        public String playerLabel;
    }

    private static final String DEFAULT_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    private static final String[] ANIME_SAMA_DOMAINS = {"anime-sama.tv", "anime-sama.to", "anime-sama.org", "anime-sama.pw"};
    private static final String[] ANIME_SAMA_LANG_PROBES = {"vostfr", "vf", "vj", "vo", "va", "de", "vde", "es", "it"};

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

    public static String getUserAgent(Context ctx) {
        String saved = LibraryRepository.get(ctx).prefs().getString("webview_ua", null);
        return (saved != null && !saved.isEmpty()) ? saved : DEFAULT_UA;
    }

    private static String httpGet(Context ctx, String url, String referer, boolean throwOnCf) throws Exception {
        Request.Builder rb = new Request.Builder()
                .url(url)
                .header("User-Agent", getUserAgent(ctx))
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7");
        if (referer != null && !referer.isEmpty()) {
            rb.header("Referer", referer);
        }
        try {
            String cookie = CookieManager.getInstance().getCookie(url);
            if ((cookie == null || cookie.isEmpty()) && url.contains("franime.fr")) {
                cookie = CookieManager.getInstance().getCookie("https://franime.fr/");
            }
            if ((cookie == null || cookie.isEmpty()) && url.contains("anime-sama.")) {
                cookie = CookieManager.getInstance().getCookie("https://anime-sama.tv/");
            }
            if (cookie != null && !cookie.isEmpty()) {
                rb.header("Cookie", cookie);
            }
        } catch (Exception ignored) {
        }

        try (Response r = HTTP.newCall(rb.build()).execute()) {
            String body = r.body() != null ? r.body().string() : "";
            String low = body.toLowerCase(Locale.ROOT);
            boolean isCf = (r.code() == 403 || r.code() == 503) && (low.contains("just a moment") || low.contains("cf-browser-verification") || low.contains("cloudflare") || low.contains("cf-chl") || low.contains("attention required"));
            if (!r.isSuccessful() || isCf) {
                MikuLog.log(ctx, "HTTP", r.code() + (isCf ? " [CF]" : "") + " " + url);
            }
            if (isCf) {
                if (throwOnCf) {
                    throw new CloudflareBlockedException(url, "Protection Cloudflare active sur " + Uri.parse(url).getHost());
                }
                return null;
            }
            if (!r.isSuccessful()) return null;
            return body;
        } catch (CloudflareBlockedException cf) {
            throw cf;
        } catch (Exception e) {
            MikuLog.log(ctx, "HTTP", "ERR " + url + " -> " + e.getClass().getSimpleName() + ": " + e.getMessage());
            if (throwOnCf) throw e;
            return null;
        }
    }

    private static class CachedResolved {
        final Models.ResolvedAnimeSource data;
        final long ts;
        CachedResolved(Models.ResolvedAnimeSource data) {
            this.data = data;
            this.ts = System.currentTimeMillis();
        }
    }

    private static final ConcurrentHashMap<String, CachedResolved> RESOLVED_CACHE = new ConcurrentHashMap<>();
    private static final long RESOLVED_CACHE_TTL_MS = 15 * 60 * 1000L;

    private static String cacheKeyFor(Models.SearchResult sr) {
        if (sr == null) return "";
        if (sr.franimeId > 0) return "id:" + sr.franimeId;
        if (sr.slug != null && !sr.slug.isEmpty()) return "slug:" + sr.slug;
        return "title:" + (sr.title != null ? sr.title : "");
    }

    public static Models.ResolvedAnimeSource getCachedResolved(Models.SearchResult sr) {
        String k = cacheKeyFor(sr);
        if (k.isEmpty()) return null;
        CachedResolved c = RESOLVED_CACHE.get(k);
        if (c != null && (System.currentTimeMillis() - c.ts) < RESOLVED_CACHE_TTL_MS) {
            return c.data;
        }
        return null;
    }

    public static void preloadSearchResult(Context ctx, Models.SearchResult sr) {
        try {
            if (getCachedResolved(sr) == null) {
                resolveFromSearchResult(ctx, sr);
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Résout toutes les saisons et langues disponibles à partir d'un résultat de recherche (sans URL).
     * Combine FRAnime + Anime-Sama + VoirAnime automatiquement.
     */
    public static Models.ResolvedAnimeSource resolveFromSearchResult(Context ctx, Models.SearchResult sr) throws Exception {
        Models.ResolvedAnimeSource cached = getCachedResolved(sr);
        if (cached != null) return cached;

        if (sr.franimeId <= 0 && sr.directUrl != null && sr.directUrl.startsWith("http")) {
            try {
                Models.ResolvedAnimeSource directRes = resolveFromUrl(ctx, sr.directUrl);
                if (directRes != null && !directRes.seasons.isEmpty()) {
                    if ((directRes.coverUrl == null || directRes.coverUrl.isEmpty()) && sr.coverUrl != null) {
                        directRes.coverUrl = sr.coverUrl;
                    }
                    if ((directRes.title == null || directRes.title.isEmpty()) && sr.title != null) {
                        directRes.title = sr.title;
                    }
                    String k = cacheKeyFor(sr);
                    if (!k.isEmpty()) RESOLVED_CACHE.put(k, new CachedResolved(directRes));
                    return directRes;
                }
            } catch (Exception ignored) {
            }
        }

        if (sr.franimeId <= 0) {
            Models.SearchResult cat = AnimeSearchEngine.findInCatalogByIdOrSlug(ctx, 0, sr.title != null && !sr.title.isEmpty() ? sr.title : sr.slug);
            if (cat == null && sr.slug != null && !sr.slug.isEmpty()) {
                cat = AnimeSearchEngine.findInCatalogByIdOrSlug(ctx, 0, sr.slug.replace("-", " "));
            }
            if (cat != null) {
                sr = cat;
                cached = getCachedResolved(sr);
                if (cached != null) return cached;
            }
        }
        Models.ResolvedAnimeSource out = new Models.ResolvedAnimeSource();
        out.slug = sr.slug;
        out.title = sr.title;
        out.titleOriginal = sr.titleOriginal;
        out.coverUrl = sr.coverUrl;
        out.synopsis = sr.synopsis;
        out.franimeId = sr.franimeId;

        // 1. Interroger les détails FRAnime si disponible (lookup instantané en RAM)
        if (sr.franimeId > 0) {
            populateSeasonsFromFranimeCatalog(ctx, out, sr);
        }

        boolean needsAnimeSama = out.seasons.isEmpty();
        if (!needsAnimeSama) {
            for (Models.SeasonSource ss : out.seasons) {
                if (!ss.hasVostfr || !ss.hasVf) {
                    needsAnimeSama = true;
                    break;
                }
            }
        }

        // 2. Sonder Anime-Sama uniquement si FRAnime est vide ou s'il manque une langue (VF/VOSTFR)
        Set<String> slugCandidates = needsAnimeSama ? buildSlugCandidates(sr.slug, sr.title, sr.titleOriginal, sr.aliases) : java.util.Collections.emptySet();
        String workingAsDomain = null;
        String workingAsSlug = null;
        if (needsAnimeSama) {
            for (String dom : ANIME_SAMA_DOMAINS) {
                for (String cand : slugCandidates) {
                    int epCnt = probeAnimeSamaEpisodeCount(ctx, dom, cand, "saison1", "vostfr");
                    if (epCnt <= 0) epCnt = probeAnimeSamaEpisodeCount(ctx, dom, cand, "saison1", "vf");
                    if (epCnt > 0) {
                        workingAsDomain = dom;
                        workingAsSlug = cand;
                        break;
                    }
                }
                if (workingAsSlug != null) break;
            }
        }

        if (workingAsSlug != null) {
            if (out.seasons.isEmpty()) {
                discoverAnimeSamaSeasons(ctx, out, workingAsDomain, workingAsSlug);
            } else {
                // Enrichir langues et saisons supplémentaires depuis Anime-Sama
                for (Models.SeasonSource ss : out.seasons) {
                    String sPart = "saison" + ss.seasonNum;
                    if (!ss.hasVostfr) {
                        int vCnt = probeAnimeSamaEpisodeCount(ctx, workingAsDomain, workingAsSlug, sPart, "vostfr");
                        if (vCnt > 0) ss.addLanguage("vostfr", "https://" + workingAsDomain + "/catalogue/" + workingAsSlug + "/" + sPart + "/vostfr/", vCnt);
                    }
                    if (!ss.hasVf) {
                        int vfCnt = probeAnimeSamaEpisodeCount(ctx, workingAsDomain, workingAsSlug, sPart, "vf");
                        if (vfCnt > 0) ss.addLanguage("vf", "https://" + workingAsDomain + "/catalogue/" + workingAsSlug + "/" + sPart + "/vf/", vfCnt);
                    }
                }
            }
        }

        // 3. Si toujours aucune saison (ex: animé AniList absent de FRAnime & Anime-Sama), sonder VoirAnime
        if (out.seasons.isEmpty()) {
            for (String cand : slugCandidates) {
                int vaCnt = probeVoirAnimeEpisodeCount(ctx, "voiranime.rip", cand, 1, "vostfr");
                int vfCnt = probeVoirAnimeEpisodeCount(ctx, "voiranime.rip", cand, 1, "vf");
                if (vaCnt > 0 || vfCnt > 0) {
                    Models.SeasonSource ss = new Models.SeasonSource();
                    ss.seasonNum = 1;
                    ss.seasonName = "Saison 1";
                    if (vaCnt > 0) ss.addLanguage("vostfr", "https://voiranime.rip/" + cand + "/saison-1/episode-1/vostfr/", vaCnt);
                    if (vfCnt > 0) ss.addLanguage("vf", "https://voiranime.rip/" + cand + "/saison-1/episode-1/vf/", vfCnt);
                    ss.sourceType = "voiranime";
                    out.seasons.add(ss);
                    break;
                }
            }
        }

        // Fallback minimal pour permettre le téléchargement miroir
        if (out.seasons.isEmpty()) {
            Models.SeasonSource ss = new Models.SeasonSource();
            ss.seasonNum = 1;
            ss.seasonName = "Saison 1";
            int fallbackEp = Math.max(1, sr.totalEpisodes);
            if (sr.hasVostfr || !sr.hasVf) {
                ss.addLanguage("vostfr", "https://franime.fr/anime/" + sr.slug + "?s=1&ep=1&lang=vo", fallbackEp);
            }
            if (sr.hasVf) {
                ss.addLanguage("vf", "https://franime.fr/anime/" + sr.slug + "?s=1&ep=1&lang=vf", fallbackEp);
            }
            ss.sourceType = "franime";
            ss.franimeId = sr.franimeId;
            out.seasons.add(ss);
        }

        if (!out.seasons.isEmpty()) {
            String k = cacheKeyFor(sr);
            if (!k.isEmpty()) RESOLVED_CACHE.put(k, new CachedResolved(out));
        }
        return out;
    }

    /**
     * Résout n'importe quelle URL collée (Anime-Sama, FRAnime, VoirAnime, Crunchyroll ou page générique).
     */
    public static Models.ResolvedAnimeSource resolveFromUrl(Context ctx, String rawUrl) throws Exception {
        String url = rawUrl == null ? "" : rawUrl.trim();
        if (!url.startsWith("http")) {
            url = "https://" + url;
        }
        Uri uri = Uri.parse(url);
        String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";

        // 1. FRAnime
        if (host.contains("franime.")) {
            List<String> segs = uri.getPathSegments();
            String slug = segs.size() >= 2 ? segs.get(1) : (segs.size() == 1 ? segs.get(0) : "anime");
            int id = 0;
            Matcher mId = Pattern.compile("^(\\d+)(?:-(.*))?$").matcher(slug);
            if (mId.find()) {
                id = Integer.parseInt(mId.group(1));
                if (mId.group(2) != null && !mId.group(2).isEmpty()) slug = mId.group(2);
            }
            Models.SearchResult sr = AnimeSearchEngine.findInCatalogByIdOrSlug(ctx, id, slug);
            if (sr != null) {
                Models.ResolvedAnimeSource res = resolveFromSearchResult(ctx, sr);
                res.originUrl = url;
                return res;
            }
        }

        // 2. Crunchyroll -> résolution automatique via notre moteur multi-sources
        if (host.contains("crunchyroll.")) {
            List<String> segs = uri.getPathSegments();
            String slug = segs.isEmpty() ? "anime" : segs.get(segs.size() - 1);
            if ("series".equalsIgnoreCase(slug) || "watch".equalsIgnoreCase(slug)) slug = "anime";
            List<Models.SearchResult> matches = AnimeSearchEngine.searchAnimes(ctx, slug.replace("-", " "));
            if (!matches.isEmpty()) {
                Models.ResolvedAnimeSource res = resolveFromSearchResult(ctx, matches.get(0));
                res.originUrl = url;
                return res;
            }
        }

        // 3. Anime-Sama (avec bascule automatique vers anime-sama.tv si .fr/.to mort ou en transfert)
        if (host.contains("anime-sama.") || host.contains("animesama.")) {
            List<String> segs = uri.getPathSegments();
            if (segs.size() >= 2 && "catalogue".equalsIgnoreCase(segs.get(0))) {
                String slug = segs.get(1).toLowerCase(Locale.ROOT);
                Models.SearchResult catMatch = AnimeSearchEngine.findInCatalogByIdOrSlug(ctx, 0, slug);
                Models.ResolvedAnimeSource out = new Models.ResolvedAnimeSource();
                out.slug = slug;
                out.title = catMatch != null ? catMatch.title : prettifySlug(slug);
                out.coverUrl = catMatch != null ? catMatch.coverUrl : "";
                out.synopsis = catMatch != null ? catMatch.synopsis : "";
                out.franimeId = catMatch != null ? catMatch.franimeId : 0;
                out.originUrl = url;

                String activeHost = ("anime-sama.fr".equalsIgnoreCase(host) || "anime-sama.to".equalsIgnoreCase(host))
                        ? "anime-sama.tv" : host;
                String catHtml = null;
                List<String> tryHosts = new ArrayList<>();
                tryHosts.add(activeHost);
                for (String d : ANIME_SAMA_DOMAINS) {
                    if (!tryHosts.contains(d)) tryHosts.add(d);
                }
                for (String d : tryHosts) {
                    String htmlTry = httpGet(ctx, "https://" + d + "/catalogue/" + slug + "/", "https://" + d + "/", true);
                    if (htmlTry != null && !htmlTry.contains("Anime-Sama : transfert") && !htmlTry.contains("déménage sur")) {
                        activeHost = d;
                        catHtml = htmlTry;
                        break;
                    }
                }
                if (catHtml != null) {
                    if (out.coverUrl == null || out.coverUrl.isEmpty()) {
                        out.coverUrl = extractOgImage(catHtml);
                    }
                    String h1 = extractFirstRegex(catHtml, "<h4[^>]*id=[\"']titreOeuvre[\"'][^>]*>([^<]+)</h4>");
                    if (h1 != null && !h1.trim().isEmpty()) out.title = h1.trim();
                }

                discoverAnimeSamaSeasons(ctx, out, activeHost, slug, catHtml);
                if (out.seasons.isEmpty() && segs.size() >= 3) {
                    String sPart = segs.get(2);
                    int sNum = extractNumber(sPart, 1);
                    Models.SeasonSource ss = new Models.SeasonSource();
                    ss.seasonNum = sNum;
                    ss.seasonName = "Saison " + sNum;
                    ss.sourceType = "animesama";
                    for (String lProbe : ANIME_SAMA_LANG_PROBES) {
                        int cnt = probeAnimeSamaEpisodeCount(ctx, activeHost, slug, sPart, lProbe);
                        if (cnt > 0) {
                            ss.addLanguage(lProbe, "https://" + activeHost + "/catalogue/" + slug + "/" + sPart + "/" + lProbe + "/", cnt);
                        }
                    }
                    if (!ss.availableLangs.isEmpty()) out.seasons.add(ss);
                }
                if (!out.seasons.isEmpty()) return out;
            }
        }

        // 4. VoirAnime
        if (host.contains("voiranime.")) {
            List<String> segs = uri.getPathSegments();
            String slug = !segs.isEmpty() ? segs.get(0).toLowerCase(Locale.ROOT) : "anime";
            if ("anime".equals(slug) && segs.size() >= 2) slug = segs.get(1).toLowerCase(Locale.ROOT);
            slug = slug.replaceAll("-saison-\\d+.*$", "").replaceAll("-episode-\\d+.*$", "");

            Models.SearchResult catMatch = AnimeSearchEngine.findInCatalogByIdOrSlug(ctx, 0, slug);
            Models.ResolvedAnimeSource out = new Models.ResolvedAnimeSource();
            out.slug = slug;
            out.title = catMatch != null ? catMatch.title : prettifySlug(slug);
            out.coverUrl = catMatch != null ? catMatch.coverUrl : "";
            out.franimeId = catMatch != null ? catMatch.franimeId : 0;
            out.originUrl = url;

            for (int s = 1; s <= 6; s++) {
                int cntVost = probeVoirAnimeEpisodeCount(ctx, host, slug, s, "vostfr");
                int cntVf = probeVoirAnimeEpisodeCount(ctx, host, slug, s, "vf");
                if (cntVost <= 0 && cntVf <= 0) {
                    if (s >= 2) break;
                    continue;
                }
                Models.SeasonSource ss = new Models.SeasonSource();
                ss.seasonNum = s;
                ss.seasonName = "Saison " + s;
                ss.episodeCount = Math.max(cntVost, cntVf);
                ss.hasVostfr = cntVost > 0;
                ss.hasVf = cntVf > 0;
                ss.vostfrUrl = "https://" + host + "/" + slug + "/saison-" + s + "/episode-1/vostfr/";
                ss.vfUrl = "https://" + host + "/" + slug + "/saison-" + s + "/episode-1/vf/";
                ss.sourceType = "voiranime";
                out.seasons.add(ss);
            }
            if (!out.seasons.isEmpty()) return out;
        }

        // 5. Extracteur générique (page avec lecteur iframe ou lien direct .m3u8 / .mp4)
        String html = null;
        if (!url.contains(".m3u8") && !url.contains(".mp4")) {
            html = httpGet(ctx, url, url, true);
        }
        Models.ResolvedAnimeSource generic = new Models.ResolvedAnimeSource();
        generic.originUrl = url;
        String title = html != null ? extractFirstRegex(html, "<title>([^<]+)</title>") : null;
        generic.title = (title != null && !title.trim().isEmpty()) ? title.trim() : prettifySlug(uri.getLastPathSegment());
        generic.slug = AnimeSearchEngine.slugify(generic.title);
        generic.coverUrl = html != null ? extractOgImage(html) : "";

        Models.SeasonSource ss = new Models.SeasonSource();
        ss.seasonNum = 1;
        ss.seasonName = "Saison 1";
        ss.episodeCount = 1;
        ss.hasVostfr = true;
        ss.hasVf = false;
        ss.vostfrUrl = url;
        ss.sourceType = "generic";
        generic.seasons.add(ss);
        return generic;
    }

    private static void populateSeasonsFromFranimeCatalog(Context ctx, Models.ResolvedAnimeSource out, Models.SearchResult sr) {
        try {
            JSONObject matched = AnimeSearchEngine.getFranimeCatalogObjectById(ctx, sr.franimeId);
            if (matched == null) {
                String raw = httpGet(ctx, "https://api.franime.fr/api/animes/", "https://franime.fr/", false);
                if (raw != null && raw.startsWith("[")) {
                    JSONArray arr = new JSONArray(raw);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o != null && o.optInt("id") == sr.franimeId) {
                            matched = o;
                            break;
                        }
                    }
                }
            }
            if (matched != null) {
                JSONArray saisons = matched.optJSONArray("saisons");
                if (saisons != null) {
                            for (int s = 0; s < saisons.length(); s++) {
                                JSONObject so = saisons.optJSONObject(s);
                                if (so == null) continue;
                                JSONArray eps = so.optJSONArray("episodes");
                                int cnt = eps != null ? eps.length() : so.optInt("episodes_count", 0);
                                if (cnt <= 0) continue;
                                Models.SeasonSource ss = new Models.SeasonSource();
                                ss.seasonNum = s + 1;
                                ss.seasonName = so.optString("title", "Saison " + (s + 1));
                                ss.franimeId = sr.franimeId;
                                ss.sourceType = "franime";

                                if (eps != null) {
                                    java.util.Map<String, Integer> langCounts = new java.util.LinkedHashMap<>();
                                    for (int e = 0; e < eps.length(); e++) {
                                        JSONObject eo = eps.optJSONObject(e);
                                        JSONObject langObj = eo != null ? eo.optJSONObject("lang") : null;
                                        if (langObj != null) {
                                            java.util.Iterator<String> keys = langObj.keys();
                                            while (keys.hasNext()) {
                                                String rawKey = keys.next();
                                                JSONObject lVal = langObj.optJSONObject(rawKey);
                                                if (lVal != null && lVal.optJSONArray("lecteurs") != null && lVal.optJSONArray("lecteurs").length() > 0) {
                                                    String normLang = "vo".equalsIgnoreCase(rawKey) ? "vostfr" : rawKey.toLowerCase(Locale.ROOT);
                                                    Integer prev = langCounts.get(normLang);
                                                    langCounts.put(normLang, (prev == null ? 0 : prev) + 1);
                                                }
                                            }
                                        }
                                    }
                                    for (java.util.Map.Entry<String, Integer> en : langCounts.entrySet()) {
                                        String normLang = en.getKey();
                                        String apiLangParam = "vostfr".equals(normLang) ? "vo" : normLang;
                                        ss.addLanguage(normLang,
                                                "https://franime.fr/anime/" + sr.slug + "?s=" + (s + 1) + "&ep=1&lang=" + apiLangParam + "&anime_id=" + sr.franimeId,
                                                en.getValue());
                                    }
                                }
                                if (ss.availableLangs.isEmpty()) {
                                    if (sr.hasVostfr || !sr.hasVf) {
                                        ss.addLanguage("vostfr", "https://franime.fr/anime/" + sr.slug + "?s=" + (s + 1) + "&ep=1&lang=vo&anime_id=" + sr.franimeId, cnt);
                                    }
                                    if (sr.hasVf) {
                                        ss.addLanguage("vf", "https://franime.fr/anime/" + sr.slug + "?s=" + (s + 1) + "&ep=1&lang=vf&anime_id=" + sr.franimeId, cnt);
                                    }
                                }
                                if (ss.episodeCount <= 0) ss.episodeCount = cnt;
                                out.seasons.add(ss);
                            }
                            return;
                }
            }
        } catch (Exception ignored) {
        }

        // Repli sur les infos embarquées du SearchResult
        int sCount = Math.max(1, sr.seasonsCount);
        int epPerS = Math.max(1, sr.totalEpisodes / sCount);
        for (int s = 1; s <= sCount; s++) {
            Models.SeasonSource ss = new Models.SeasonSource();
            ss.seasonNum = s;
            ss.seasonName = "Saison " + s;
            ss.episodeCount = epPerS;
            ss.hasVostfr = sr.hasVostfr || !sr.hasVf;
            ss.hasVf = sr.hasVf;
            ss.franimeId = sr.franimeId;
            ss.sourceType = "franime";
            ss.vostfrUrl = "https://franime.fr/anime/" + sr.slug + "?s=" + s + "&ep=1&lang=vo&anime_id=" + sr.franimeId;
            ss.vfUrl = "https://franime.fr/anime/" + sr.slug + "?s=" + s + "&ep=1&lang=vf&anime_id=" + sr.franimeId;
            out.seasons.add(ss);
        }
    }

    private static void discoverAnimeSamaSeasons(Context ctx, Models.ResolvedAnimeSource out, String domain, String slug) throws Exception {
        discoverAnimeSamaSeasons(ctx, out, domain, slug, null);
    }

    private static void discoverAnimeSamaSeasons(Context ctx, Models.ResolvedAnimeSource out, String domain, String slug, String catHtml) throws Exception {
        // 1. Si on a le HTML catalogue, extraire tous les panneauAnime("nom", "saisonX/lang") pour détecter TOUTES les langues (vostfr, vf, de, va, etc.)
        if (catHtml != null && !catHtml.isEmpty()) {
            Matcher m = Pattern.compile("panneauAnime\\s*\\(\\s*[\"']([^\"']+)[\"']\\s*,\\s*[\"']([^\"']+)[\"']\\s*\\)").matcher(catHtml);
            java.util.Map<Integer, Models.SeasonSource> bySeason = new java.util.LinkedHashMap<>();
            while (m.find()) {
                String label = m.group(1).trim();
                String path = m.group(2).trim();
                if ("nom".equalsIgnoreCase(label) || "url".equalsIgnoreCase(path)) continue;
                if (path.startsWith("http") || !path.contains("/")) continue;
                String[] parts = path.split("/");
                if (parts.length < 2) continue;
                String sPart = parts[0].trim();
                String langPart = parts[1].trim().toLowerCase(Locale.ROOT);
                if (sPart.contains("film") || sPart.contains("oav") || sPart.contains("scan")) continue;
                int sNum = extractNumber(sPart, 1);
                int cnt = probeAnimeSamaEpisodeCount(ctx, domain, slug, sPart, langPart);
                if (cnt > 0) {
                    Models.SeasonSource ss = bySeason.get(sNum);
                    if (ss == null) {
                        ss = new Models.SeasonSource();
                        ss.seasonNum = sNum;
                        ss.seasonName = label.isEmpty() ? ("Saison " + sNum) : label;
                        ss.sourceType = "animesama";
                        bySeason.put(sNum, ss);
                    }
                    ss.addLanguage(langPart, "https://" + domain + "/catalogue/" + slug + "/" + sPart + "/" + langPart + "/", cnt);
                }
            }
            if (!bySeason.isEmpty()) {
                for (Models.SeasonSource ss : bySeason.values()) {
                    if (!ss.hasVf) {
                        int vfCnt = probeAnimeSamaEpisodeCount(ctx, domain, slug, "saison" + ss.seasonNum, "vf");
                        if (vfCnt > 0) {
                            ss.addLanguage("vf", "https://" + domain + "/catalogue/" + slug + "/saison" + ss.seasonNum + "/vf/", vfCnt);
                        }
                    }
                }
                out.seasons.addAll(bySeason.values());
                return;
            }
        }

        // 2. Sinon sonder saison1..saison10 sur les langues courantes
        int misses = 0;
        for (int s = 1; s <= 10; s++) {
            String sPart = "saison" + s;
            Models.SeasonSource ss = new Models.SeasonSource();
            ss.seasonNum = s;
            ss.seasonName = "Saison " + s;
            ss.sourceType = "animesama";
            for (String lProbe : new String[]{"vostfr", "vf", "vj", "de", "va"}) {
                int cnt = probeAnimeSamaEpisodeCount(ctx, domain, slug, sPart, lProbe);
                if (cnt > 0) {
                    ss.addLanguage(lProbe, "https://" + domain + "/catalogue/" + slug + "/" + sPart + "/" + lProbe + "/", cnt);
                }
            }
            if (!ss.availableLangs.isEmpty()) {
                misses = 0;
                out.seasons.add(ss);
            } else {
                misses++;
                if (misses >= 2) break;
            }
        }
    }

    public static int probeAnimeSamaEpisodeCount(Context ctx, String domain, String slug, String sPart, String lang) throws Exception {
        String base = "https://" + domain + "/catalogue/" + slug + "/" + sPart + "/" + lang + "/";
        String js = httpGet(ctx, base + "episodes.js", base, false);
        if (js == null || !js.contains("var eps")) {
            js = httpGet(ctx, base, "https://" + domain + "/catalogue/" + slug + "/", false);
        }
        if (js == null || !js.contains("var eps")) return 0;
        List<String> urls = extractFirstAnimeSamaArray(js);
        return urls.size();
    }

    private static int probeVoirAnimeEpisodeCount(Context ctx, String domain, String slug, int seasonNum, String lang) {
        try {
            String u = "https://" + domain + "/" + slug + "/saison-" + seasonNum + "/episode-1/" + lang + "/";
            String html = httpGet(ctx, u, "https://" + domain + "/", false);
            if (html == null) return 0;
            Matcher m = Pattern.compile("episode-(\\d+)", Pattern.CASE_INSENSITIVE).matcher(html);
            int maxEp = 0;
            while (m.find()) {
                int v = Integer.parseInt(m.group(1));
                if (v > maxEp && v < 2000) maxEp = v;
            }
            return maxEp;
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Résout le flux vidéo direct (.m3u8 ou .mp4) d'un épisode avec repli automatique FRAnime -> Anime-Sama -> VoirAnime.
     */
    public static StreamTarget resolveEpisodeStream(Context ctx, Models.EpisodeItem ep) throws Exception {
        String lang = (ep.language != null && !ep.language.trim().isEmpty())
                ? ep.language.trim().toLowerCase(Locale.ROOT)
                : "vostfr";
        MikuLog.log(ctx, "RESOLVE", "Start " + ep.animeSlug + " S" + ep.seasonNum + "E" + ep.episodeNum + " lang=" + lang + " frId=" + ep.franimeId + " src=" + ep.sourcePageUrl);
        List<String> candidateEmbeds = new ArrayList<>();
        boolean sawCloudflare = false;

        // 1. Source directe si .m3u8 / .mp4
        if (ep.sourcePageUrl != null && (ep.sourcePageUrl.contains(".m3u8") || ep.sourcePageUrl.contains(".mp4"))) {
            StreamTarget st = new StreamTarget();
            st.streamUrl = ep.sourcePageUrl;
            st.referer = ep.sourcePageUrl;
            st.isHls = ep.sourcePageUrl.contains(".m3u8");
            st.playerLabel = "Direct";
            return st;
        }

        // 2. FRAnime API directe
        int frId = ep.franimeId;
        if (frId <= 0) {
            Models.SearchResult sr = AnimeSearchEngine.findInCatalogByIdOrSlug(ctx, 0, ep.animeSlug);
            if (sr == null) sr = AnimeSearchEngine.findInCatalogByIdOrSlug(ctx, 0, ep.animeTitle);
            if (sr != null) frId = sr.franimeId;
        }
        List<String> watch2Embeds = new ArrayList<>();
        if (frId > 0) {
            String apiLang = "vostfr".equals(lang) ? "vo" : lang;
            for (int lIdx = 0; lIdx < 4; lIdx++) {
                String apiUrl = "https://api.franime.fr/api/anime/" + frId + "/" + (ep.seasonNum - 1) + "/" + (ep.episodeNum - 1) + "/" + apiLang + "/" + lIdx;
                try {
                    String cand = httpGet(ctx, apiUrl, "https://franime.fr/", true);
                    if (cand == null || cand.isEmpty()) {
                        cand = WebViewFetcher.fetchText(ctx, apiUrl, "https://franime.fr/", 8);
                    }
                    MikuLog.log(ctx, "FRANIME", "lIdx=" + lIdx + " -> " + (cand == null ? "null" : cand.substring(0, Math.min(120, cand.length()))));
                    if (cand != null) {
                        cand = cand.trim().replace("\"", "");
                        if (cand.startsWith("http") && cand.length() > 24) {
                            if (cand.contains("watch2")) watch2Embeds.add(cand);
                            else candidateEmbeds.add(cand);
                        }
                    }
                } catch (CloudflareBlockedException cf) {
                    sawCloudflare = true;
                    String wvCand = WebViewFetcher.fetchText(ctx, apiUrl, "https://franime.fr/", 10);
                    MikuLog.log(ctx, "FRANIME-WV", "lIdx=" + lIdx + " -> " + (wvCand == null ? "null" : wvCand.substring(0, Math.min(120, wvCand.length()))));
                    if (wvCand != null) {
                        wvCand = wvCand.trim().replace("\"", "");
                        if (wvCand.startsWith("http") && wvCand.length() > 24) {
                            if (wvCand.contains("watch2")) watch2Embeds.add(wvCand);
                            else candidateEmbeds.add(wvCand);
                        }
                    }
                    if (candidateEmbeds.isEmpty() && watch2Embeds.isEmpty()) break;
                } catch (Exception ignored) {
                }
            }
        }

        // 3. Anime-Sama (URL de l'épisode ou candidats de slug sur anime-sama.tv / .to / etc.)
        Set<String> slugs = buildSlugCandidates(ep.animeSlug, ep.animeTitle, null, null);
        if (ep.sourcePageUrl != null && ep.sourcePageUrl.contains("anime-sama")) {
            List<String> segs = Uri.parse(ep.sourcePageUrl).getPathSegments();
            if (segs.size() >= 2 && "catalogue".equalsIgnoreCase(segs.get(0))) {
                Set<String> prioritized = new LinkedHashSet<>();
                prioritized.add(segs.get(1));
                prioritized.addAll(slugs);
                slugs = prioritized;
            }
        }
        List<String> asLangs = new ArrayList<>();
        asLangs.add(lang);
        if ("vo".equals(lang)) asLangs.add("vostfr");
        for (String sl : slugs) {
            for (String dom : ANIME_SAMA_DOMAINS) {
                for (String asLang : asLangs) {
                    String base = "https://" + dom + "/catalogue/" + sl + "/saison" + ep.seasonNum + "/" + asLang + "/";
                    String resolvedPageBase = base;
                    String js = null;
                    try {
                        js = httpGet(ctx, base + "episodes.js", base, true);
                        if (js == null || !js.contains("var eps")) {
                            js = httpGet(ctx, base, "https://" + dom + "/catalogue/" + sl + "/", true);
                        }
                    } catch (CloudflareBlockedException cf) {
                        sawCloudflare = true;
                        js = WebViewFetcher.fetchText(ctx, base + "episodes.js", base, 10);
                        if (js == null || !js.contains("var eps")) {
                            js = WebViewFetcher.fetchText(ctx, base, "https://" + dom + "/catalogue/" + sl + "/", 10);
                        }
                    } catch (Exception ignored) {
                    }
                    if ((js == null || !js.contains("var eps")) && "anime-sama.tv".equals(dom)) {
                        // Vérifier la page catalogue pour trouver le vrai chemin panneauAnime (ex: saison2-1/vostfr, saison2hs, etc.)
                        String catHtml = httpGet(ctx, "https://" + dom + "/catalogue/" + sl + "/", "https://" + dom + "/", false);
                        if (catHtml == null) {
                            catHtml = WebViewFetcher.fetchText(ctx, "https://" + dom + "/catalogue/" + sl + "/", "https://" + dom + "/", 8);
                        }
                        if (catHtml != null) {
                            Matcher mp = Pattern.compile("panneauAnime\\s*\\(\\s*[\"']([^\"']+)[\"']\\s*,\\s*[\"']([^\"']+)[\"']\\s*\\)").matcher(catHtml);
                            List<String> foundPaths = new ArrayList<>();
                            while (mp.find()) {
                                String pPath = mp.group(2).trim();
                                if (!pPath.startsWith("http") && pPath.contains("/")) foundPaths.add(pPath);
                            }
                            MikuLog.log(ctx, "AS-CAT", sl + " paths=" + foundPaths);
                            for (String pPath : foundPaths) {
                                String lowP = pPath.toLowerCase(Locale.ROOT);
                                if (lowP.contains("saison" + ep.seasonNum) && lowP.endsWith("/" + asLang)) {
                                    String altBase = "https://" + dom + "/catalogue/" + sl + "/" + pPath + "/";
                                    String altJs = httpGet(ctx, altBase + "episodes.js", altBase, false);
                                    if (altJs == null || !altJs.contains("var eps")) {
                                        altJs = httpGet(ctx, altBase, "https://" + dom + "/catalogue/" + sl + "/", false);
                                    }
                                    if (altJs != null && altJs.contains("var eps")) {
                                        js = altJs;
                                        resolvedPageBase = altBase;
                                        break;
                                    }
                                }
                            }
                        }
                        if (js == null || !js.contains("var eps")) {
                            // Chercher le vrai slug sur anime-sama.tv/catalogue/?search=...
                            String searchUrl = "https://" + dom + "/catalogue/?search=" + Uri.encode(ep.animeTitle != null ? ep.animeTitle : sl);
                            String sHtml = httpGet(ctx, searchUrl, "https://" + dom + "/", false);
                            if (sHtml == null) {
                                sHtml = WebViewFetcher.fetchText(ctx, searchUrl, "https://" + dom + "/", 8);
                            }
                            if (sHtml != null) {
                                Matcher ms = Pattern.compile("href=[\"'](?:https?://[^\"']+)?/?catalogue/([a-z0-9-]+)", Pattern.CASE_INSENSITIVE).matcher(sHtml);
                                while (ms.find()) {
                                    String realSlug = ms.group(1).toLowerCase(Locale.ROOT);
                                    if (realSlug.equals(sl)) continue;
                                    MikuLog.log(ctx, "AS-SEARCH", "Found slug=" + realSlug);
                                    String rBase = "https://" + dom + "/catalogue/" + realSlug + "/saison" + ep.seasonNum + "/" + asLang + "/";
                                    String rJs = httpGet(ctx, rBase + "episodes.js", rBase, false);
                                    if (rJs == null || !rJs.contains("var eps")) {
                                        rJs = httpGet(ctx, rBase, "https://" + dom + "/catalogue/" + realSlug + "/", false);
                                    }
                                    if (rJs != null && rJs.contains("var eps")) {
                                        js = rJs;
                                        resolvedPageBase = rBase;
                                        break;
                                    }
                                }
                                if (js == null || !js.contains("var eps")) {
                                    MikuLog.log(ctx, "AS-SEARCH", "No match len=" + sHtml.length());
                                }
                            }
                        }
                    }
                    if (js != null && js.contains("var eps")) {
                        List<List<String>> allArrays = extractAllAnimeSamaArrays(js);
                        String jeton = extractAnimeSamaJeton(js);
                        for (List<String> arr : allArrays) {
                            if (ep.episodeNum >= 1 && ep.episodeNum <= arr.size()) {
                                String emb = arr.get(ep.episodeNum - 1);
                                if (emb != null && emb.startsWith("lien:") && jeton != null && !jeton.isEmpty()) {
                                    emb = resolveAnimeSamaLien(ctx, dom, resolvedPageBase, jeton, emb.substring(5));
                                }
                                if (emb != null && emb.startsWith("http") && !candidateEmbeds.contains(emb)) {
                                    candidateEmbeds.add(emb);
                                }
                            }
                        }
                        if (!candidateEmbeds.isEmpty()) break;
                    }
                }
                if (!candidateEmbeds.isEmpty()) break;
            }
            if (!candidateEmbeds.isEmpty()) break;
        }

        // 4. VoirAnime en renfort
        for (String sl : slugs) {
            String vaUrl = "https://voiranime.rip/" + sl + "/saison-" + ep.seasonNum + "/episode-" + ep.episodeNum + "/" + lang + "/";
            String vaHtml = httpGet(ctx, vaUrl, "https://voiranime.rip/", false);
            if (vaHtml != null) {
                Matcher mIfr = Pattern.compile("<iframe[^>]+src=[\"'](https?://[^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(vaHtml);
                while (mIfr.find()) {
                    String ifr = mIfr.group(1).trim();
                    if (!candidateEmbeds.contains(ifr)) candidateEmbeds.add(ifr);
                }
                Matcher mAns = Pattern.compile("(https?://ansembed\\.[^\"'\\s<>]+)").matcher(vaHtml);
                while (mAns.find()) {
                    String ans = mAns.group(1).trim();
                    if (!candidateEmbeds.contains(ans)) candidateEmbeds.add(0, ans);
                }
            }
            if (!candidateEmbeds.isEmpty()) break;
        }

        // 5. Pont résolution serveur (/api/mikuflix/resolve-episode) -> récupère ansembed/vidmoly directement via le serveur PC
        if (candidateEmbeds.isEmpty() || !hasDirectExternalEmbed(candidateEmbeds)) {
            StreamTarget srvEp = resolveEpisodeViaServerBridge(ctx, ep, lang, candidateEmbeds);
            if (srvEp != null && srvEp.streamUrl != null) {
                MikuLog.log(ctx, "RESOLVE", "OK via ServerEpisodeBridge: " + srvEp.streamUrl);
                return srvEp;
            }
        }

        // 6. Ajouter les lecteurs watch2 FRAnime si aucun embed externe direct n'a été trouvé
        for (String w2 : watch2Embeds) {
            if (!candidateEmbeds.contains(w2)) candidateEmbeds.add(w2);
        }

        // 6. Repli FRAnime web player direct (sniffer Chromium WebView) si aucun embed externe n'a fonctionné
        if (candidateEmbeds.isEmpty() && ep.animeSlug != null && !ep.animeSlug.isEmpty()) {
            String apiLang = "vostfr".equals(lang) ? "vo" : lang;
            String frWebUrl = "https://franime.fr/anime/" + ep.animeSlug + "?s=" + ep.seasonNum + "&ep=" + ep.episodeNum + "&lang=" + apiLang;
            if (frId > 0) frWebUrl += "&anime_id=" + frId;
            candidateEmbeds.add(frWebUrl);
        }

        // 7. Page générique si fournie directement (ignorer les URLs Anime-Sama / FRAnime déjà sondées)
        if (candidateEmbeds.isEmpty() && ep.sourcePageUrl != null && ep.sourcePageUrl.startsWith("http")
                && !ep.sourcePageUrl.contains("anime-sama.") && !ep.sourcePageUrl.contains("franime.fr")) {
            candidateEmbeds.add(ep.sourcePageUrl);
        }

        // Prioriser ansembed / sendvid / sibnet / vidmoly en tête de liste
        candidateEmbeds.sort((a, b) -> scoreEmbedPriority(b) - scoreEmbedPriority(a));
        MikuLog.log(ctx, "RESOLVE", "Embeds(" + candidateEmbeds.size() + ")=" + candidateEmbeds);

        boolean sawSibnetOnly = false;
        for (String embedUrl : candidateEmbeds) {
            boolean isFrAnimePage = embedUrl.contains("franime.fr/");
            StreamTarget resolved = isFrAnimePage ? null : extractStreamFromPlayerEmbed(ctx, embedUrl);
            if (resolved != null && resolved.streamUrl != null) {
                MikuLog.log(ctx, "RESOLVE", "OK via OkHttp: " + resolved.playerLabel + " -> " + resolved.streamUrl);
                return resolved;
            }
            // Fallback Chromium WebView sniffer pour lecteurs JS / Cloudflare / Sibnet / watch2
            Uri eu = Uri.parse(embedUrl);
            String eRef = isFrAnimePage ? "https://franime.fr/" : (eu.getScheme() + "://" + eu.getHost() + "/");
            String sniffed = WebViewFetcher.sniffVideoStream(ctx, embedUrl, eRef, 12);
            if (sniffed != null && sniffed.startsWith("EMBED:")) {
                String subEmbed = sniffed.substring(6);
                if (subEmbed.contains("sibnet.ru")) sawSibnetOnly = true;
                StreamTarget subRes = extractStreamFromPlayerEmbed(ctx, subEmbed);
                if (subRes != null && subRes.streamUrl != null) {
                    MikuLog.log(ctx, "RESOLVE", "OK via WebView->Embed: " + subEmbed + " -> " + subRes.streamUrl);
                    return subRes;
                }
                sniffed = WebViewFetcher.sniffVideoStream(ctx, subEmbed, eRef, 10);
            }
            if (embedUrl.contains("sibnet.ru")) sawSibnetOnly = true;
            if (sniffed != null && !sniffed.isEmpty() && !sniffed.startsWith("EMBED:")) {
                MikuLog.log(ctx, "RESOLVE", "OK via WebView: " + eu.getHost() + " -> " + sniffed);
                StreamTarget st = new StreamTarget();
                st.streamUrl = sniffed;
                st.referer = embedUrl;
                st.isHls = sniffed.contains(".m3u8");
                st.playerLabel = eu.getHost() + " (WebView)";
                return st;
            }
            // Fallback serveur (pour Sibnet bloqué en France si proxy configuré sur le PC)
            String targetForServer = (sniffed != null && sniffed.startsWith("EMBED:")) ? sniffed.substring(6) : embedUrl;
            if (!targetForServer.contains("franime.fr/")) {
                StreamTarget srvRes = resolveViaServerBridge(ctx, targetForServer);
                if (srvRes != null && srvRes.streamUrl != null) {
                    MikuLog.log(ctx, "RESOLVE", "OK via ServerBridge: " + srvRes.streamUrl);
                    return srvRes;
                }
            }
        }

        MikuLog.log(ctx, "RESOLVE", "FAILED sawCf=" + sawCloudflare + " embeds=" + candidateEmbeds.size());
        MikuLog.flushNow(ctx);

        if (sawCloudflare && candidateEmbeds.isEmpty()) {
            throw new Exception("Protection Cloudflare active sur la source. Ouvre Paramètres → Rafraîchir session puis réessaie.");
        }
        if (sawSibnetOnly) {
            throw new Exception("Le lecteur trouvé (sibnet.ru) est bloqué en France par ton opérateur (timeout). Essaie la VOSTFR, un autre animé ou active un VPN.");
        }
        throw new Exception("Aucun lecteur vidéo compatible trouvé pour S" + ep.seasonNum + " Ép." + ep.episodeNum + " (" + lang.toUpperCase(Locale.ROOT) + ", lecteurs testés: " + candidateEmbeds.size() + ").");
    }

    private static boolean hasDirectExternalEmbed(List<String> embeds) {
        for (String u : embeds) {
            if (u != null && !u.contains("franime.fr/")) return true;
        }
        return false;
    }

    private static StreamTarget resolveEpisodeViaServerBridge(Context ctx, Models.EpisodeItem ep, String lang, List<String> candidateEmbeds) {
        try {
            String base = LibraryRepository.get(ctx).getServerUrl();
            if (base.isEmpty()) return null;
            String apiUrl = base + "/api/mikuflix/resolve-episode?slug=" + Uri.encode(ep.animeSlug != null ? ep.animeSlug : "")
                    + "&season=" + ep.seasonNum
                    + "&ep=" + ep.episodeNum
                    + "&lang=" + Uri.encode(lang)
                    + "&franime_id=" + ep.franimeId;
            String body = httpGet(ctx, apiUrl, base + "/", false);
            if (body != null && body.startsWith("{")) {
                JSONObject obj = new JSONObject(body);
                if (obj.optBoolean("ok")) {
                    String sUrl = obj.optString("stream_url", "");
                    if (sUrl.startsWith("http") && (sUrl.contains(".m3u8") || sUrl.contains(".mp4"))) {
                        StreamTarget st = new StreamTarget();
                        st.streamUrl = sUrl;
                        st.referer = obj.optString("referer", "");
                        st.isHls = obj.optBoolean("is_hls", sUrl.contains(".m3u8"));
                        st.playerLabel = obj.optString("player", "Serveur");
                        return st;
                    }
                    String emb = obj.optString("embed_url", "");
                    if (emb.startsWith("http") && !candidateEmbeds.contains(emb)) {
                        MikuLog.log(ctx, "SRV-EP", "Added embed from server: " + emb);
                        candidateEmbeds.add(0, emb);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static StreamTarget resolveViaServerBridge(Context ctx, String embedUrl) {
        try {
            String base = LibraryRepository.get(ctx).getServerUrl();
            if (base.isEmpty()) return null;
            String apiUrl = base + "/api/mikuflix/resolve-embed?url=" + Uri.encode(embedUrl);
            String body = httpGet(ctx, apiUrl, base + "/", false);
            if (body != null && body.startsWith("{")) {
                JSONObject obj = new JSONObject(body);
                if (obj.optBoolean("ok") && obj.optString("stream_url").startsWith("http")) {
                    StreamTarget st = new StreamTarget();
                    st.streamUrl = obj.getString("stream_url");
                    st.referer = obj.optString("referer", embedUrl);
                    st.isHls = obj.optBoolean("is_hls", st.streamUrl.contains(".m3u8"));
                    st.playerLabel = "ServerBridge";
                    return st;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static int scoreEmbedPriority(String u) {
        String low = u.toLowerCase(Locale.ROOT);
        if (low.contains("ansembed")) return 100;
        if (low.contains("sendvid")) return 85;
        if (low.contains("sibnet")) return 80;
        if (low.contains("vidmoly")) return 75;
        if (low.contains("voe") || low.contains("uqload")) return 60;
        return 10;
    }

    public static StreamTarget extractStreamFromPlayerEmbed(Context ctx, String embedUrl) {
        try {
            if (embedUrl.contains(".m3u8") || embedUrl.contains(".mp4")) {
                StreamTarget st = new StreamTarget();
                st.streamUrl = embedUrl;
                st.referer = embedUrl;
                st.isHls = embedUrl.contains(".m3u8");
                st.playerLabel = "Direct";
                return st;
            }

            Uri uri = Uri.parse(embedUrl);
            String originRef = uri.getScheme() + "://" + uri.getHost() + "/";
            String refToUse = embedUrl.contains("ansembed") ? "https://anime-sama.tv/" : originRef;
            String html = httpGet(ctx, embedUrl, refToUse, false);
            if (html == null || html.isEmpty()) return null;

            // Redirection JS courte (type miroirs VOE)
            if (html.length() < 4500) {
                String redir = extractFirstRegex(html, "window\\.location\\.href\\s*=\\s*['\"](https?://[^'\"]+)['\"]");
                if (redir != null) {
                    String html2 = httpGet(ctx, redir, embedUrl, false);
                    if (html2 != null && !html2.isEmpty()) {
                        embedUrl = redir;
                        uri = Uri.parse(redir);
                        originRef = uri.getScheme() + "://" + uri.getHost() + "/";
                        html = html2;
                    }
                }
            }

            // Cas Sibnet (/v/...mp4 relatif ou absolu)
            if (embedUrl.contains("sibnet.ru")) {
                String relMp4 = extractFirstRegex(html, "src\\s*:\\s*[\"'](/v/[^\"']+\\.mp4[^\"']*)[\"']");
                if (relMp4 != null) {
                    StreamTarget st = new StreamTarget();
                    st.streamUrl = "https://video.sibnet.ru" + relMp4;
                    st.referer = embedUrl;
                    st.isHls = false;
                    st.playerLabel = "Sibnet";
                    return st;
                }
                String absMp4 = extractFirstRegex(html, "src\\s*:\\s*[\"'](https?://[^\"']+\\.mp4[^\"']*)[\"']");
                if (absMp4 != null) {
                    StreamTarget st = new StreamTarget();
                    st.streamUrl = absMp4;
                    st.referer = embedUrl;
                    st.isHls = false;
                    st.playerLabel = "Sibnet";
                    return st;
                }
            }

            // Cas VOE encodé JSON ROT13/Base64
            String voeEnc = extractFirstRegex(html, "<script[^>]*type=[\"']application/json[\"'][^>]*>\\s*\\[\"([^\"]+)\"\\]\\s*</script>");
            if (voeEnc != null) {
                String voeStream = decodeVoePayload(voeEnc);
                if (voeStream != null) {
                    StreamTarget st = new StreamTarget();
                    st.streamUrl = voeStream;
                    st.referer = originRef;
                    st.isHls = voeStream.contains(".m3u8");
                    st.playerLabel = "VOE";
                    return st;
                }
            }

            // 1. Recherche directe d'URL .m3u8 ou .mp4 dans le HTML (couvre ansembed, sendvid, vidmoly, uqload)
            String directM3u8 = extractFirstRegex(html, "(https?://[^\\s\"'<>\\\\]+\\.m3u8[^\\s\"'<>\\\\]*)");
            if (directM3u8 != null) {
                StreamTarget st = new StreamTarget();
                st.streamUrl = directM3u8.replace("\\/", "/");
                st.referer = originRef;
                st.isHls = true;
                st.playerLabel = uri.getHost();
                return st;
            }

            String directMp4 = extractFirstRegex(html, "(https?://[^\\s\"'<>\\\\]+\\.mp4[^\\s\"'<>\\\\]*)");
            if (directMp4 != null && !directMp4.contains("trailer")) {
                StreamTarget st = new StreamTarget();
                st.streamUrl = directMp4.replace("\\/", "/");
                st.referer = originRef;
                st.isHls = false;
                st.playerLabel = uri.getHost();
                return st;
            }

            // 2. Décompresseur Dean Edwards Packer : eval(function(p,a,c,k,e,d){...}('...',36,123,'...'.split('|')))
            Matcher mp = Pattern.compile("eval\\(function\\(p,a,c,k,e,[dr]\\)\\{.*?\\}\\('(.*?)',(\\d+),(\\d+),'(.*?)'\\.split\\('\\|'\\)", Pattern.DOTALL).matcher(html);
            while (mp.find()) {
                String unpacked = unpackDeanEdwards(mp.group(1), Integer.parseInt(mp.group(2)), Integer.parseInt(mp.group(3)), mp.group(4).split("\\|", -1));
                String uM3u8 = extractFirstRegex(unpacked, "(https?://[^\\s\"'<>\\\\]+\\.m3u8[^\\s\"'<>\\\\]*)");
                if (uM3u8 != null) {
                    StreamTarget st = new StreamTarget();
                    st.streamUrl = uM3u8.replace("\\/", "/");
                    st.referer = originRef;
                    st.isHls = true;
                    st.playerLabel = uri.getHost();
                    return st;
                }
                String uMp4 = extractFirstRegex(unpacked, "(https?://[^\\s\"'<>\\\\]+\\.mp4[^\\s\"'<>\\\\]*)");
                if (uMp4 != null) {
                    StreamTarget st = new StreamTarget();
                    st.streamUrl = uMp4.replace("\\/", "/");
                    st.referer = originRef;
                    st.isHls = false;
                    st.playerLabel = uri.getHost();
                    return st;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static String unpackDeanEdwards(String p, int a, int c, String[] k) {
        if (a <= 0) return p;
        Matcher m = Pattern.compile("\\b\\w+\\b").matcher(p);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String word = m.group(0);
            int idx = parseBaseN(word, a);
            if (idx >= 0 && idx < k.length && !k[idx].isEmpty()) {
                m.appendReplacement(sb, Matcher.quoteReplacement(k[idx]));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static int parseBaseN(String word, int radix) {
        String alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
        int val = 0;
        for (int i = 0; i < word.length(); i++) {
            int d = alphabet.indexOf(word.charAt(i));
            if (d < 0 || d >= radix) return -1;
            val = val * radix + d;
        }
        return val;
    }

    private static String decodeVoePayload(String input) {
        try {
            StringBuilder rot = new StringBuilder();
            for (int i = 0; i < input.length(); i++) {
                char ch = input.charAt(i);
                if (ch >= 'a' && ch <= 'z') ch = (char) ('a' + (ch - 'a' + 13) % 26);
                else if (ch >= 'A' && ch <= 'Z') ch = (char) ('A' + (ch - 'A' + 13) % 26);
                rot.append(ch);
            }
            String s = rot.toString();
            for (String pat : new String[]{"@$", "^^", "~@", "%?", "*~", "!!", "#&"}) {
                s = s.replace(pat, "");
            }
            String b1 = new String(Base64.decode(s, Base64.DEFAULT), StandardCharsets.UTF_8);
            StringBuilder shifted = new StringBuilder();
            for (int i = b1.length() - 1; i >= 0; i--) {
                shifted.append((char) (b1.charAt(i) - 3));
            }
            String jsonStr = new String(Base64.decode(shifted.toString(), Base64.DEFAULT), StandardCharsets.UTF_8);
            JSONObject obj = new JSONObject(jsonStr);
            String src = obj.optString("source", obj.optString("direct_access_url", ""));
            return src.startsWith("http") ? src : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static List<String> extractFirstAnimeSamaArray(String js) {
        List<List<String>> all = extractAllAnimeSamaArrays(js);
        return all.isEmpty() ? new ArrayList<>() : all.get(0);
    }

    private static String extractAnimeSamaJeton(String js) {
        if (js == null) return "";
        Matcher m = Pattern.compile("var\\s+epsJeton\\s*=\\s*[\"']([^\"']+)[\"']").matcher(js);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String resolveAnimeSamaLien(Context ctx, String domain, String pageRef, String jeton, String lienId) {
        try {
            String apiUrl = "https://" + domain + "/api/lien.php?j=" + Uri.encode(jeton) + "&l=" + Uri.encode(lienId);
            String body = httpGet(ctx, apiUrl, pageRef, false);
            if (body == null) {
                body = WebViewFetcher.fetchText(ctx, apiUrl, pageRef, 8);
            }
            if (body != null && body.trim().startsWith("{")) {
                JSONObject obj = new JSONObject(body.trim());
                String u = obj.optString("u", "").trim();
                if (u.startsWith("http")) {
                    MikuLog.log(ctx, "AS-LIEN", lienId + " -> " + u);
                    return u;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static List<List<String>> extractAllAnimeSamaArrays(String js) {
        List<List<String>> arrays = new ArrayList<>();
        Matcher mArr = Pattern.compile("var\\s+eps\\d+\\s*=\\s*\\[(.*?)\\];", Pattern.DOTALL).matcher(js);
        while (mArr.find()) {
            String inside = mArr.group(1);
            List<String> urls = new ArrayList<>();
            Matcher mUrl = Pattern.compile("[\"']((?:https?://|lien:)[^\"']+)[\"']").matcher(inside);
            while (mUrl.find()) {
                urls.add(mUrl.group(1).trim());
            }
            if (!urls.isEmpty()) arrays.add(urls);
        }
        // Trier pour mettre ansembed en premier si présent
        arrays.sort((a, b) -> {
            int sa = (!a.isEmpty() && a.get(0).contains("ansembed")) ? 1 : 0;
            int sb = (!b.isEmpty() && b.get(0).contains("ansembed")) ? 1 : 0;
            return sb - sa;
        });
        return arrays;
    }

    private static Set<String> buildSlugCandidates(String slug, String title, String titleOrig, List<String> aliases) {
        Set<String> set = new LinkedHashSet<>();
        if (slug != null && !slug.isEmpty()) set.add(AnimeSearchEngine.slugify(slug));
        if (titleOrig != null && !titleOrig.isEmpty()) set.add(AnimeSearchEngine.slugify(titleOrig));
        if (title != null && !title.isEmpty()) set.add(AnimeSearchEngine.slugify(title));
        if (aliases != null) {
            for (String al : aliases) {
                if (al != null && !al.isEmpty()) set.add(AnimeSearchEngine.slugify(al));
            }
        }
        return set;
    }

    private static String extractOgImage(String html) {
        String og = extractFirstRegex(html, "<meta[^>]+property=[\"']og:image[\"'][^>]+content=[\"']([^\"']+)[\"']");
        if (og == null) og = extractFirstRegex(html, "<img[^>]+id=[\"']coverOeuvre[\"'][^>]+src=[\"']([^\"']+)[\"']");
        return og != null ? og : "";
    }

    private static String extractFirstRegex(String text, String regex) {
        if (text == null) return null;
        Matcher m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static int extractNumber(String s, int def) {
        if (s == null) return def;
        Matcher m = Pattern.compile("(\\d+)").matcher(s);
        return m.find() ? Integer.parseInt(m.group(1)) : def;
    }

    public static String prettifySlug(String slug) {
        if (slug == null || slug.isEmpty()) return "Anime";
        String[] parts = slug.replace("_", "-").split("-");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.length() > 0 ? sb.toString() : "Anime";
    }
}
