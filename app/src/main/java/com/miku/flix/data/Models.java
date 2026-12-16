package com.miku.flix.data;

import java.util.ArrayList;
import java.util.List;

public class Models {

    public static class AnimeItem {
        public String slug;
        public String title;
        public String coverUrl;
        public String sourceUrl;
        public String synopsis;
        public int readyEpisodesCount;
        public int totalEpisodesCount;
        public boolean hasVostfr;
        public boolean hasVf;
        public long totalBytes;
        public long addedAt;
    }

    public static class EpisodeItem {
        public String id; // slug:s1:e1:vostfr
        public String animeSlug;
        public String animeTitle;
        public String coverUrl;
        public int seasonNum;
        public String seasonName;
        public int episodeNum;
        public String language; // "vostfr" or "vf"
        public String sourcePageUrl;
        public int franimeId;
        public String localPath;
        public long sizeBytes;
        public String status; // "QUEUED", "DOWNLOADING", "READY", "FAILED"
        public int progressPct;
        public String errorMsg;
    }

    public static class WatchProgress {
        public String progressKey; // slug:s1:e1
        public String animeSlug;
        public String animeTitle;
        public String thumbnail;
        public int seasonNum;
        public int episodeNum;
        public String language;
        public long positionMs;
        public long durationMs;
        public double updatedAtSec;
        public boolean dirtySync;
    }

    public static class SearchResult {
        public String slug;
        public String title;
        public String titleOriginal;
        public String coverUrl;
        public String synopsis;
        public int seasonsCount;
        public int totalEpisodes;
        public boolean hasVf;
        public boolean hasVostfr;
        public int franimeId;
        public String directUrl;
        public String status = "";
        public List<String> genres = new ArrayList<>();
        public List<String> aliases = new ArrayList<>();
    }

    public static class SeasonSource {
        public int seasonNum;
        public String seasonName;
        public int episodeCount;
        public boolean hasVostfr;
        public boolean hasVf;
        public String vostfrUrl;
        public String vfUrl;
        public String sourceType; // "franime", "animesama", "voiranime", "generic"
        public int franimeId;
        public List<String> availableLangs = new ArrayList<>();
        public java.util.Map<String, String> langUrls = new java.util.LinkedHashMap<>();
        public java.util.Map<String, Integer> langEpisodeCounts = new java.util.LinkedHashMap<>();

        public void addLanguage(String lang, String url, int epCount) {
            if (lang == null || lang.trim().isEmpty()) return;
            String norm = lang.trim().toLowerCase(java.util.Locale.ROOT);
            if (!availableLangs.contains(norm)) {
                availableLangs.add(norm);
            }
            if (url != null && !url.isEmpty()) {
                langUrls.put(norm, url);
            }
            if (epCount > 0) {
                Integer prev = langEpisodeCounts.get(norm);
                langEpisodeCounts.put(norm, prev == null ? epCount : Math.max(prev, epCount));
                if (epCount > episodeCount) episodeCount = epCount;
            }
            if ("vf".equals(norm) || norm.startsWith("vf")) {
                hasVf = true;
                if (vfUrl == null && url != null) vfUrl = url;
            } else {
                hasVostfr = true;
                if (vostfrUrl == null && url != null) vostfrUrl = url;
            }
        }

        public int getEpisodeCountForLang(String lang) {
            if (lang != null) {
                Integer c = langEpisodeCounts.get(lang.toLowerCase(java.util.Locale.ROOT));
                if (c != null && c > 0) return c;
            }
            return Math.max(1, episodeCount);
        }

        public String getUrlForLang(String lang) {
            if (lang != null) {
                String u = langUrls.get(lang.toLowerCase(java.util.Locale.ROOT));
                if (u != null && !u.isEmpty()) return u;
            }
            if ("vf".equalsIgnoreCase(lang) && vfUrl != null) return vfUrl;
            return vostfrUrl;
        }
    }

    public static String formatLangBadge(String code) {
        if (code == null || code.isEmpty()) return "🇯🇵 VOSTFR";
        String c = code.trim().toLowerCase(java.util.Locale.ROOT);
        switch (c) {
            case "vostfr": return "🇯🇵 VOSTFR";
            case "vf": return "🇫🇷 VF";
            case "vf1": return "🇫🇷 VF 1";
            case "vf2": return "🇫🇷 VF 2";
            case "vo":
            case "vj": return "🇯🇵 VO";
            case "de":
            case "vde":
            case "ger": return "🇩🇪 DE (Allemand)";
            case "en":
            case "va":
            case "vosta": return "🇬🇧 EN / VA";
            case "es":
            case "ves": return "🇪🇸 ES";
            case "it":
            case "vit": return "🇮🇹 IT";
            default: return "🗣️ " + c.toUpperCase(java.util.Locale.ROOT);
        }
    }

    public static String formatLangLabel(String code) {
        if (code == null || code.isEmpty()) return "🇯🇵 VOSTFR (Japonais sous-titré FR)";
        String c = code.trim().toLowerCase(java.util.Locale.ROOT);
        switch (c) {
            case "vostfr": return "🇯🇵 VOSTFR (Japonais sous-titré FR)";
            case "vf": return "🇫🇷 VF (Version Française)";
            case "vf1": return "🇫🇷 VF 1 (Version Française)";
            case "vf2": return "🇫🇷 VF 2 (Version Française)";
            case "vo":
            case "vj": return "🇯🇵 VO (Version Originale)";
            case "de":
            case "vde":
            case "ger": return "🇩🇪 Allemand (DE)";
            case "en":
            case "va":
            case "vosta": return "🇬🇧 Anglais (EN / VA)";
            case "es":
            case "ves": return "🇪🇸 Espagnol (ES)";
            case "it":
            case "vit": return "🇮🇹 Italien (IT)";
            default: return "🗣️ " + c.toUpperCase(java.util.Locale.ROOT);
        }
    }

    public static class ResolvedAnimeSource {
        public String slug;
        public String title;
        public String titleOriginal;
        public String coverUrl;
        public String synopsis;
        public String originUrl;
        public int franimeId;
        public List<SeasonSource> seasons = new ArrayList<>();
    }
}
