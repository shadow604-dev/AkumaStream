package com.miku.flix.engine;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.webkit.CookieManager;

import androidx.core.app.NotificationCompat;

import com.miku.flix.data.LibraryRepository;
import com.miku.flix.data.Models;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class EpisodeDownloadService extends Service {

    public static final String ACTION_DOWNLOAD_UPDATED = "com.miku.flix.ACTION_DOWNLOAD_UPDATED";
    private static final String CHANNEL_ID = "mikuflix_downloads";
    private static final int NOTIF_ID = 4201;

    private static final ConcurrentLinkedQueue<String> QUEUE = new ConcurrentLinkedQueue<>();
    private static final AtomicBoolean WORKER_RUNNING = new AtomicBoolean(false);

    private final OkHttpClient http = createOptimizedHttpClient();

    private static OkHttpClient createOptimizedHttpClient() {
        okhttp3.Dispatcher dispatcher = new okhttp3.Dispatcher();
        dispatcher.setMaxRequests(40);
        dispatcher.setMaxRequestsPerHost(16);
        return new OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectionPool(new okhttp3.ConnectionPool(16, 2, TimeUnit.MINUTES))
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build();
    }

    public static class DownloadStats {
        public final long bytesPerSec;
        public final long etaSeconds;
        public DownloadStats(long bytesPerSec, long etaSeconds) {
            this.bytesPerSec = bytesPerSec;
            this.etaSeconds = etaSeconds;
        }
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, DownloadStats> LIVE_STATS = new java.util.concurrent.ConcurrentHashMap<>();

    public static DownloadStats getStats(String epId) {
        return epId != null ? LIVE_STATS.get(epId) : null;
    }

    private static final java.util.Set<String> CANCELLED_EPISODES = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private static final java.util.Set<String> CANCELLED_ANIMES = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    private static class DownloadCancelledException extends Exception {
        DownloadCancelledException() { super("Téléchargement annulé"); }
    }

    public static void cancelEpisode(String epId) {
        if (epId != null) {
            CANCELLED_EPISODES.add(epId);
            QUEUE.remove(epId);
        }
    }

    public static void cancelAnime(String animeSlug) {
        if (animeSlug != null) {
            CANCELLED_ANIMES.add(animeSlug);
        }
    }

    private static boolean isCancelled(LibraryRepository repo, Models.EpisodeItem ep) {
        if (ep == null) return true;
        if (CANCELLED_EPISODES.contains(ep.id) || CANCELLED_ANIMES.contains(ep.animeSlug)) return true;
        return repo.getEpisodeById(ep.id) == null;
    }

    private static void checkCancelled(LibraryRepository repo, Models.EpisodeItem ep) throws DownloadCancelledException {
        if (isCancelled(repo, ep)) {
            throw new DownloadCancelledException();
        }
    }

    public static void enqueueEpisodes(Context ctx, List<Models.EpisodeItem> episodes) {
        LibraryRepository repo = LibraryRepository.get(ctx);
        for (Models.EpisodeItem ep : episodes) {
            CANCELLED_EPISODES.remove(ep.id);
            if (ep.animeSlug != null) CANCELLED_ANIMES.remove(ep.animeSlug);
            Models.EpisodeItem existing = repo.getEpisodeById(ep.id);
            if (existing != null && "READY".equals(existing.status) && existing.localPath != null && new File(existing.localPath).exists()) {
                continue;
            }
            ep.status = "QUEUED";
            ep.progressPct = 0;
            ep.errorMsg = null;
            repo.upsertEpisode(ep);
            if (!QUEUE.contains(ep.id)) {
                QUEUE.offer(ep.id);
            }
        }
        Intent svc = new Intent(ctx, EpisodeDownloadService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(svc);
        } else {
            ctx.startService(svc);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification notif = buildNotification("Préparation des téléchargements...", 0, true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_ID, notif);
        }

        // Réintégrer les épisodes restés en QUEUED si redémarrage
        LibraryRepository repo = LibraryRepository.get(this);
        for (Models.EpisodeItem ep : repo.getActiveOrQueuedDownloads()) {
            if ("QUEUED".equals(ep.status) && !QUEUE.contains(ep.id)) {
                QUEUE.offer(ep.id);
            }
        }

        if (WORKER_RUNNING.compareAndSet(false, true)) {
            new Thread(this::processQueueLoop, "MikuFlixDownloadWorker").start();
        }
        return START_NOT_STICKY;
    }

    private void processQueueLoop() {
        LibraryRepository repo = LibraryRepository.get(this);
        ExecutorService epPool = Executors.newFixedThreadPool(2);
        try {
            List<Future<?>> running = new ArrayList<>();
            while (true) {
                String epId = QUEUE.poll();
                if (epId == null) {
                    if (running.isEmpty()) break;
                    boolean anyDone = false;
                    for (int i = running.size() - 1; i >= 0; i--) {
                        if (running.get(i).isDone()) {
                            running.remove(i);
                            anyDone = true;
                        }
                    }
                    if (!anyDone) {
                        try {
                            Thread.sleep(150);
                        } catch (InterruptedException ignored) {
                        }
                    }
                    continue;
                }
                Models.EpisodeItem ep = repo.getEpisodeById(epId);
                if (isCancelled(repo, ep)) continue;
                if ("READY".equals(ep.status) && ep.localPath != null && new File(ep.localPath).exists()) {
                    continue;
                }
                running.add(epPool.submit(() -> downloadSingleEpisode(repo, ep)));
                while (running.size() >= 2) {
                    for (int i = running.size() - 1; i >= 0; i--) {
                        if (running.get(i).isDone()) running.remove(i);
                    }
                    if (running.size() >= 2) {
                        try {
                            Thread.sleep(150);
                        } catch (InterruptedException ignored) {
                        }
                    }
                }
            }
        } finally {
            epPool.shutdownNow();
            WORKER_RUNNING.set(false);
            broadcastUpdate();
            stopForeground(true);
            stopSelf();
        }
    }

    private void downloadSingleEpisode(LibraryRepository repo, Models.EpisodeItem ep) {
        String label = ep.animeTitle + " • S" + ep.seasonNum + " Ép." + ep.episodeNum + " (" + ep.language.toUpperCase(Locale.ROOT) + ")";
        repo.updateEpisodeProgress(ep.id, "DOWNLOADING", 1, null, 0, null);
        updateNotification(label, 1, true);
        broadcastUpdate();

        File animeDir = new File(repo.getEpisodesBaseDir(), ep.animeSlug);
        if (!animeDir.exists()) animeDir.mkdirs();

        try {
            checkCancelled(repo, ep);
            File finalFile = null;
            Exception localErr = null;
            try {
                UniversalAnimeExtractor.StreamTarget target = UniversalAnimeExtractor.resolveEpisodeStream(this, ep);
                checkCancelled(repo, ep);
                if (target.isHls) {
                    finalFile = downloadHlsToLocalFile(repo, ep, target, animeDir, label);
                } else {
                    finalFile = downloadProgressiveMp4(repo, ep, target, animeDir, label);
                }
            } catch (DownloadCancelledException cancelled) {
                throw cancelled;
            } catch (Exception ex) {
                localErr = ex;
            }
            if (finalFile == null) {
                checkCancelled(repo, ep);
                finalFile = tryDownloadViaServerBridge(repo, ep, animeDir, label);
                if (finalFile == null && localErr != null) {
                    throw localErr;
                }
            }
            checkCancelled(repo, ep);
            long totalSize = computeEpisodeDiskBytes(finalFile);
            repo.updateEpisodeProgress(ep.id, "READY", 100, finalFile.getAbsolutePath(), totalSize, null);
            broadcastUpdate();
            final String titleCopy = ep.animeTitle;
            final String slugCopy = ep.animeSlug;
            final int sCopy = ep.seasonNum;
            final int eCopy = ep.episodeNum;
            new Thread(() -> AniSkipHelper.fetchAndCacheSkips(getApplicationContext(), titleCopy, slugCopy, sCopy, eCopy), "AniSkipPrefetch").start();
        } catch (DownloadCancelledException cancelled) {
            MikuLog.log(this, "DL", "Download cancelled & cleaned: " + ep.id);
            broadcastUpdate();
        } catch (Exception e) {
            if (!isCancelled(repo, ep)) {
                repo.updateEpisodeProgress(ep.id, "FAILED", 0, null, 0, e.getMessage());
            }
            broadcastUpdate();
        } finally {
            LIVE_STATS.remove(ep.id);
        }
    }

    private File tryDownloadViaServerBridge(LibraryRepository repo, Models.EpisodeItem ep, File animeDir, String label) throws Exception {
        String base = repo.getServerUrl();
        if (base.isEmpty()) return null;

        org.json.JSONObject payload = new org.json.JSONObject();
        payload.put("slug", ep.animeSlug != null ? ep.animeSlug : "");
        payload.put("title", ep.animeTitle != null ? ep.animeTitle : "");
        payload.put("season_num", ep.seasonNum);
        payload.put("episode_num", ep.episodeNum);
        payload.put("language", ep.language != null ? ep.language : "vostfr");
        payload.put("franime_id", ep.franimeId);
        payload.put("source_url", ep.sourcePageUrl != null ? ep.sourcePageUrl : "");
        payload.put("quality", repo.getPreferredQualityHeight() <= 720 ? "720p" : "1080p");

        okhttp3.RequestBody body = okhttp3.RequestBody.create(
                payload.toString(),
                okhttp3.MediaType.parse("application/json; charset=utf-8")
        );
        Request startReq = new Request.Builder()
                .url(base + "/api/mikuflix/download-episode")
                .post(body)
                .build();

        String jobId;
        String status;
        String dlPath = "";
        try (Response r = http.newCall(startReq).execute()) {
            if (!r.isSuccessful() || r.body() == null) {
                MikuLog.log(this, "SRV-DL", "Server unavailable HTTP " + r.code() + " -> fallback local");
                return null;
            }
            org.json.JSONObject res = new org.json.JSONObject(r.body().string());
            if (!res.optBoolean("ok")) return null;
            jobId = res.optString("job_id", "");
            status = res.optString("status", "");
            dlPath = res.optString("download_url", "");
        } catch (Exception netEx) {
            MikuLog.log(this, "SRV-DL", "Server unreachable (" + netEx.getMessage() + ") -> fallback local");
            return null;
        }

        MikuLog.log(this, "SRV-DL", "Job started jobId=" + jobId + " status=" + status);
        long deadline = System.currentTimeMillis() + 360_000L;
        while (!"ready".equals(status) && System.currentTimeMillis() < deadline) {
            checkCancelled(repo, ep);
            if ("failed".equals(status)) {
                break;
            }
            Thread.sleep(2000);
            checkCancelled(repo, ep);
            Request stReq = new Request.Builder()
                    .url(base + "/api/mikuflix/download-status?job_id=" + android.net.Uri.encode(jobId))
                    .build();
            try (Response sr = http.newCall(stReq).execute()) {
                if (sr.isSuccessful() && sr.body() != null) {
                    org.json.JSONObject sj = new org.json.JSONObject(sr.body().string());
                    status = sj.optString("status", status);
                    dlPath = sj.optString("download_url", dlPath);
                    int srvPct = sj.optInt("progress", 0);
                    int uiPct = Math.max(2, Math.min(60, (srvPct * 60) / 100));
                    repo.updateEpisodeProgress(ep.id, "DOWNLOADING", uiPct, null, 0, null);
                    updateNotification(label + " (Serveur " + srvPct + "%)", uiPct, false);
                    broadcastUpdate();
                    if ("failed".equals(status)) {
                        String srvErr = sj.optString("error", "Échec serveur");
                        MikuLog.log(this, "SRV-DL", "Server job failed: " + srvErr);
                        return null;
                    }
                }
            } catch (Exception ignored) {
            }
        }

        if ("ready".equals(status) && dlPath != null && !dlPath.isEmpty()) {
            String fullDlUrl = dlPath.startsWith("http") ? dlPath : (base + dlPath);
            MikuLog.log(this, "SRV-DL", "Transferring to phone: " + fullDlUrl);
            UniversalAnimeExtractor.StreamTarget srvTarget = new UniversalAnimeExtractor.StreamTarget();
            srvTarget.streamUrl = fullDlUrl;
            srvTarget.referer = base + "/";
            srvTarget.isHls = false;
            srvTarget.playerLabel = "Serveur";
            return downloadProgressiveMp4(repo, ep, srvTarget, animeDir, label);
        }
        return null;
    }

    private File downloadProgressiveMp4(LibraryRepository repo, Models.EpisodeItem ep, UniversalAnimeExtractor.StreamTarget target, File animeDir, String label) throws Exception {
        String baseName = String.format(Locale.US, "s%02d_ep%03d_%s", ep.seasonNum, ep.episodeNum, ep.language.toLowerCase(Locale.ROOT));
        File partFile = new File(animeDir, baseName + ".mp4.part");
        File destFile = new File(animeDir, baseName + ".mp4");

        Request req = buildMediaRequest(target.streamUrl, target.referer);
        try (Response r = http.newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null) {
                throw new Exception("Échec HTTP " + r.code() + " sur le flux MP4");
            }
            long total = r.body().contentLength();
            long downloaded = 0;
            long lastBroadcast = 0;
            long startMs = System.currentTimeMillis();

            try (InputStream is = r.body().byteStream();
                 BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(partFile), 524288)) {
                byte[] buf = new byte[131072];
                int n;
                while ((n = is.read(buf)) != -1) {
                    checkCancelled(repo, ep);
                    bos.write(buf, 0, n);
                    downloaded += n;
                    long now = System.currentTimeMillis();
                    if (now - lastBroadcast > 700) {
                        lastBroadcast = now;
                        long elapsedMs = Math.max(1L, now - startMs);
                        long bps = (downloaded * 1000L) / elapsedMs;
                        long eta = (total > downloaded && bps > 0) ? ((total - downloaded) / bps) : -1;
                        LIVE_STATS.put(ep.id, new DownloadStats(bps, eta));
                        int pct = total > 0 ? (int) Math.min(99, (downloaded * 100L) / total) : 50;
                        repo.updateEpisodeProgress(ep.id, "DOWNLOADING", pct, null, downloaded, null);
                        updateNotification(label, pct, total <= 0);
                        broadcastUpdate();
                    }
                }
            }
        } catch (DownloadCancelledException ce) {
            partFile.delete();
            throw ce;
        }
        if (partFile.length() < 16384) {
            partFile.delete();
            throw new Exception("Fichier vidéo téléchargé vide ou invalide.");
        }
        if (destFile.exists()) destFile.delete();
        if (!partFile.renameTo(destFile)) {
            throw new Exception("Impossible d'enregistrer le fichier final.");
        }
        return destFile;
    }

    private File downloadHlsToLocalFile(LibraryRepository repo, Models.EpisodeItem ep, UniversalAnimeExtractor.StreamTarget target, File animeDir, String label) throws Exception {
        String masterBody = fetchText(target.streamUrl, target.referer);
        String mediaPlaylistUrl = target.streamUrl;
        String mediaBody = masterBody;

        if (masterBody.contains("#EXT-X-STREAM-INF")) {
            int prefHeight = repo.getPreferredQualityHeight();
            mediaPlaylistUrl = selectBestVariantUrl(target.streamUrl, masterBody, prefHeight);
            mediaBody = fetchText(mediaPlaylistUrl, target.referer);
        }

        String initMapUrl = null;
        String keyUrl = null;
        byte[] customIv = null;
        List<String> segmentUrls = new ArrayList<>();
        List<String> segmentExtInf = new ArrayList<>();
        String pendingExtInf = "#EXTINF:6.0,";

        String[] lines = mediaBody.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF:")) {
                pendingExtInf = line;
            } else if (line.startsWith("#EXT-X-MAP:")) {
                String u = extractAttr(line, "URI");
                if (u != null) initMapUrl = resolveRelativeUrl(mediaPlaylistUrl, u);
            } else if (line.startsWith("#EXT-X-KEY:")) {
                if (line.contains("METHOD=AES-128")) {
                    String ku = extractAttr(line, "URI");
                    if (ku != null) keyUrl = resolveRelativeUrl(mediaPlaylistUrl, ku);
                    String ivHex = extractRawAttr(line, "IV");
                    if (ivHex != null && ivHex.startsWith("0x") && ivHex.length() >= 34) {
                        customIv = hexToBytes(ivHex.substring(2, 34));
                    }
                }
            } else if (!line.startsWith("#")) {
                segmentUrls.add(resolveRelativeUrl(mediaPlaylistUrl, line));
                segmentExtInf.add(pendingExtInf);
                pendingExtInf = "#EXTINF:6.0,";
            }
        }

        if (segmentUrls.isEmpty()) {
            throw new Exception("Playlist HLS vide.");
        }

        byte[] aesKey = (keyUrl != null) ? fetchBytes(keyUrl, target.referer) : null;
        String baseName = String.format(Locale.US, "s%02d_ep%03d_%s", ep.seasonNum, ep.episodeNum, ep.language.toLowerCase(Locale.ROOT));

        // Si fMP4 (EXT-X-MAP), concaténer en .mp4 ; sinon sauvegarder en playlist.m3u8 locale + segments .ts (100% seekable avec durée exacte dans ExoPlayer!)
        if (initMapUrl != null) {
            File partFile = new File(animeDir, baseName + ".mp4.part");
            File destFile = new File(animeDir, baseName + ".mp4");
            ExecutorService pool = Executors.newFixedThreadPool(5);
            try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(partFile), 524288)) {
                bos.write(fetchBytes(initMapUrl, target.referer));
                int totalSegs = segmentUrls.size();
                long writtenBytes = 0;
                long lastBroadcast = 0;
                long startMs = System.currentTimeMillis();
                final int window = 6;
                List<Future<byte[]>> windowFutures = new ArrayList<>(totalSegs);
                int nextSubmit = 0;
                while (nextSubmit < Math.min(totalSegs, window)) {
                    windowFutures.add(submitHlsSegmentTask(pool, nextSubmit, segmentUrls.get(nextSubmit), aesKey, customIv, target.referer));
                    nextSubmit++;
                }
                for (int i = 0; i < totalSegs; i++) {
                    checkCancelled(repo, ep);
                    byte[] segData = windowFutures.get(i).get();
                    windowFutures.set(i, null);
                    if (nextSubmit < totalSegs) {
                        windowFutures.add(submitHlsSegmentTask(pool, nextSubmit, segmentUrls.get(nextSubmit), aesKey, customIv, target.referer));
                        nextSubmit++;
                    }
                    bos.write(segData);
                    writtenBytes += segData.length;
                    int doneCount = i + 1;
                    int pct = Math.min(99, Math.max(2, (doneCount * 100) / totalSegs));
                    long now = System.currentTimeMillis();
                    if (now - lastBroadcast > 500 || doneCount == totalSegs) {
                        lastBroadcast = now;
                        long elapsedMs = Math.max(1L, now - startMs);
                        long bps = (writtenBytes * 1000L) / elapsedMs;
                        long eta = (doneCount > 0 && totalSegs > doneCount) ? ((elapsedMs * (totalSegs - doneCount)) / (doneCount * 1000L)) : -1;
                        LIVE_STATS.put(ep.id, new DownloadStats(bps, eta));
                        repo.updateEpisodeProgress(ep.id, "DOWNLOADING", pct, null, writtenBytes, null);
                        updateNotification(label, pct, false);
                        broadcastUpdate();
                    }
                }
            } catch (DownloadCancelledException ce) {
                partFile.delete();
                throw ce;
            } finally {
                pool.shutdownNow();
            }
            if (partFile.length() < 16384) {
                partFile.delete();
                throw new Exception("Flux HLS téléchargé incomplet.");
            }
            if (destFile.exists()) destFile.delete();
            if (!partFile.renameTo(destFile)) {
                throw new Exception("Impossible de finaliser le fichier vidéo.");
            }
            return destFile;
        }

        File hlsDir = new File(animeDir, baseName + "_hls");
        if (!hlsDir.exists()) hlsDir.mkdirs();
        StringBuilder localM3u8 = new StringBuilder();
        localM3u8.append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:15\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n");

        ExecutorService pool = Executors.newFixedThreadPool(5);
        long writtenBytes = 0;
        try {
            int totalSegs = segmentUrls.size();
            long lastBroadcast = 0;
            long startMs = System.currentTimeMillis();
            final int window = 6;
            List<Future<byte[]>> windowFutures = new ArrayList<>(totalSegs);
            int nextSubmit = 0;
            while (nextSubmit < Math.min(totalSegs, window)) {
                windowFutures.add(submitHlsSegmentTask(pool, nextSubmit, segmentUrls.get(nextSubmit), aesKey, customIv, target.referer));
                nextSubmit++;
            }
            for (int segIdx = 0; segIdx < totalSegs; segIdx++) {
                checkCancelled(repo, ep);
                byte[] segData = windowFutures.get(segIdx).get();
                windowFutures.set(segIdx, null);
                if (nextSubmit < totalSegs) {
                    windowFutures.add(submitHlsSegmentTask(pool, nextSubmit, segmentUrls.get(nextSubmit), aesKey, customIv, target.referer));
                    nextSubmit++;
                }
                String segFileName = String.format(Locale.US, "seg_%05d.ts", segIdx);
                File segFile = new File(hlsDir, segFileName);
                try (FileOutputStream fos = new FileOutputStream(segFile)) {
                    fos.write(segData);
                }
                writtenBytes += segData.length;
                localM3u8.append(segmentExtInf.get(segIdx)).append("\n");
                localM3u8.append(segFileName).append("\n");

                int doneCount = segIdx + 1;
                int pct = Math.min(99, Math.max(2, (doneCount * 100) / totalSegs));
                long now = System.currentTimeMillis();
                if (now - lastBroadcast > 500 || doneCount == totalSegs) {
                    lastBroadcast = now;
                    long elapsedMs = Math.max(1L, now - startMs);
                    long bps = (writtenBytes * 1000L) / elapsedMs;
                    long eta = (doneCount > 0 && totalSegs > doneCount) ? ((elapsedMs * (totalSegs - doneCount)) / (doneCount * 1000L)) : -1;
                    LIVE_STATS.put(ep.id, new DownloadStats(bps, eta));
                    repo.updateEpisodeProgress(ep.id, "DOWNLOADING", pct, null, writtenBytes, null);
                    updateNotification(label, pct, false);
                    broadcastUpdate();
                }
            }
        } catch (DownloadCancelledException ce) {
            File[] children = hlsDir.listFiles();
            if (children != null) {
                for (File c : children) c.delete();
            }
            hlsDir.delete();
            throw ce;
        } finally {
            pool.shutdownNow();
        }

        if (writtenBytes < 16384) {
            throw new Exception("Flux HLS téléchargé incomplet.");
        }
        localM3u8.append("#EXT-X-ENDLIST\n");
        File playlistFile = new File(hlsDir, "playlist.m3u8");
        try (FileOutputStream pfos = new FileOutputStream(playlistFile)) {
            pfos.write(localM3u8.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return playlistFile;
    }

    private static long computeEpisodeDiskBytes(File finalFile) {
        if (finalFile == null) return 0L;
        if ("playlist.m3u8".equals(finalFile.getName()) && finalFile.getParentFile() != null) {
            long sum = 0L;
            File[] children = finalFile.getParentFile().listFiles();
            if (children != null) {
                for (File c : children) sum += c.length();
            }
            return sum;
        }
        return finalFile.length();
    }

    private String selectBestVariantUrl(String masterUrl, String masterBody, int preferredHeight) {
        String[] lines = masterBody.split("\\r?\\n");
        String bestUrl = null;
        int bestScore = Integer.MIN_VALUE;

        for (int i = 0; i < lines.length - 1; i++) {
            String line = lines[i].trim();
            if (!line.startsWith("#EXT-X-STREAM-INF:")) continue;
            String nextUrl = null;
            for (int k = i + 1; k < lines.length; k++) {
                String cand = lines[k].trim();
                if (!cand.isEmpty() && !cand.startsWith("#")) {
                    nextUrl = resolveRelativeUrl(masterUrl, cand);
                    break;
                }
            }
            if (nextUrl == null) continue;

            int height = 720;
            Matcher mr = Pattern.compile("RESOLUTION=\\d+x(\\d+)").matcher(line);
            if (mr.find()) height = Integer.parseInt(mr.group(1));

            int bw = 1000000;
            Matcher mb = Pattern.compile("BANDWIDTH=(\\d+)").matcher(line);
            if (mb.find()) bw = Integer.parseInt(mb.group(1));

            int score;
            if (height <= preferredHeight) {
                score = 10000 + height * 10 + (bw / 250000);
            } else {
                score = 5000 - (height - preferredHeight) * 10;
            }
            if (score > bestScore) {
                bestScore = score;
                bestUrl = nextUrl;
            }
        }
        return bestUrl != null ? bestUrl : masterUrl;
    }

    private Request buildMediaRequest(String url, String referer) {
        Request.Builder rb = new Request.Builder()
                .url(url)
                .header("User-Agent", UniversalAnimeExtractor.getUserAgent(this))
                .header("Accept", "*/*");
        if (referer != null && !referer.isEmpty()) {
            rb.header("Referer", referer);
        }
        try {
            String ck = CookieManager.getInstance().getCookie(url);
            if (ck != null && !ck.isEmpty()) rb.header("Cookie", ck);
        } catch (Exception ignored) {
        }
        return rb.build();
    }

    private String fetchText(String url, String referer) throws Exception {
        try (Response r = http.newCall(buildMediaRequest(url, referer)).execute()) {
            if (!r.isSuccessful() || r.body() == null) {
                throw new Exception("HTTP " + r.code() + " sur la playlist vidéo");
            }
            return r.body().string();
        }
    }

    private Future<byte[]> submitHlsSegmentTask(ExecutorService pool, int segIndex, String segUrl, byte[] keyRef, byte[] ivRef, String referer) {
        return pool.submit(() -> {
            byte[] raw = fetchBytesWithRetry(segUrl, referer, 3);
            if (keyRef != null && keyRef.length == 16) {
                byte[] iv = ivRef != null ? ivRef : buildSequenceIv(segIndex);
                Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyRef, "AES"), new IvParameterSpec(iv));
                return cipher.doFinal(raw);
            }
            return raw;
        });
    }

    private byte[] fetchBytesWithRetry(String url, String referer, int attempts) throws Exception {
        Exception last = null;
        for (int a = 0; a < attempts; a++) {
            try {
                return fetchBytes(url, referer);
            } catch (Exception e) {
                last = e;
                Thread.sleep(400L * (a + 1));
            }
        }
        throw last != null ? last : new Exception("Échec téléchargement segment");
    }

    private byte[] fetchBytes(String url, String referer) throws Exception {
        try (Response r = http.newCall(buildMediaRequest(url, referer)).execute()) {
            if (!r.isSuccessful() || r.body() == null) {
                throw new Exception("HTTP " + r.code());
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (InputStream is = r.body().byteStream()) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
            }
            return baos.toByteArray();
        }
    }

    private static String resolveRelativeUrl(String baseUrl, String target) {
        if (target.startsWith("http://") || target.startsWith("https://")) return target;
        Uri base = Uri.parse(baseUrl);
        if (target.startsWith("/")) {
            return base.getScheme() + "://" + base.getAuthority() + target;
        }
        int slash = baseUrl.indexOf('?');
        String cleanBase = slash >= 0 ? baseUrl.substring(0, slash) : baseUrl;
        int lastSlash = cleanBase.lastIndexOf('/');
        String dir = lastSlash >= 0 ? cleanBase.substring(0, lastSlash + 1) : cleanBase + "/";
        return dir + target;
    }

    private static String extractAttr(String line, String key) {
        Matcher m = Pattern.compile(key + "=\"([^\"]+)\"").matcher(line);
        return m.find() ? m.group(1) : null;
    }

    private static String extractRawAttr(String line, String key) {
        Matcher m = Pattern.compile(key + "=([^,\\s]+)").matcher(line);
        return m.find() ? m.group(1) : null;
    }

    private static byte[] buildSequenceIv(int seq) {
        byte[] iv = new byte[16];
        iv[12] = (byte) ((seq >> 24) & 0xFF);
        iv[13] = (byte) ((seq >> 16) & 0xFF);
        iv[14] = (byte) ((seq >> 8) & 0xFF);
        iv[15] = (byte) (seq & 0xFF);
        return iv;
    }

    private static byte[] hexToBytes(String hex) {
        byte[] out = new byte[16];
        for (int i = 0; i < 16; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private void broadcastUpdate() {
        Intent b = new Intent(ACTION_DOWNLOAD_UPDATED);
        b.setPackage(getPackageName());
        sendBroadcast(b);
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Téléchargements AkumaStream", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String title, int pct, boolean indeterminate) {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("AkumaStream • Téléchargement")
                .setContentText(title + (indeterminate ? "" : (" (" + pct + "%)")))
                .setProgress(100, pct, indeterminate)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void updateNotification(String title, int pct, boolean indeterminate) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification(title, pct, indeterminate));
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
