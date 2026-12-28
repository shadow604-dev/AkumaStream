package com.miku.flix.engine;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.miku.flix.data.LibraryRepository;

import org.json.JSONTokener;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fallback Chromium WebView hors-écran pour contourner le TLS fingerprinting Cloudflare
 * et intercepter les flux .m3u8 / .mp4 générés dynamiquement par les lecteurs JS (Sibnet, Vidmoly, etc.).
 */
public class WebViewFetcher {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    @SuppressLint("SetJavaScriptEnabled")
    public static String fetchText(Context ctx, String url, String referer, int timeoutSec) {
        if (ctx == null || url == null || Looper.myLooper() == Looper.getMainLooper()) return null;

        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<String> result = new AtomicReference<>(null);
        final AtomicReference<WebView> wvRef = new AtomicReference<>(null);
        final AtomicBoolean done = new AtomicBoolean(false);

        MAIN.post(() -> {
            try {
                WebView wv = new WebView(ctx.getApplicationContext());
                wvRef.set(wv);
                WebSettings ws = wv.getSettings();
                ws.setJavaScriptEnabled(true);
                ws.setDomStorageEnabled(true);
                String ua = LibraryRepository.get(ctx).prefs().getString("webview_ua", null);
                if (ua != null && !ua.isEmpty()) ws.setUserAgentString(ua);

                CookieManager cm = CookieManager.getInstance();
                cm.setAcceptCookie(true);
                cm.setAcceptThirdPartyCookies(wv, true);

                Runnable pollDom = new Runnable() {
                    int attempts = 0;

                    @Override
                    public void run() {
                        if (done.get()) return;
                        attempts++;
                        wv.evaluateJavascript(
                                "(function(){var b=document.body?document.body.innerText:'';var h=document.documentElement?document.documentElement.outerHTML:'';return JSON.stringify({t:b,h:h});})()",
                                val -> {
                                    if (done.get()) return;
                                    try {
                                        if (val != null && !"null".equals(val)) {
                                            Object parsed = new JSONTokener(val).nextValue();
                                            if (parsed instanceof String) {
                                                org.json.JSONObject obj = new org.json.JSONObject((String) parsed);
                                                String t = obj.optString("t", "");
                                                String h = obj.optString("h", "");
                                                String low = (t + " " + h).toLowerCase(Locale.ROOT);
                                                boolean isCf = low.contains("just a moment") || low.contains("cf-browser-verification") || low.contains("attention required");
                                                if (!isCf && (!t.trim().isEmpty() || h.contains("var eps"))) {
                                                    String outText = (h.contains("var eps") || h.contains("catalogue/")) ? h : t;
                                                    MikuLog.log(ctx, "WV-TXT", "OK len=" + outText.length() + " url=" + url);
                                                    result.set(outText);
                                                    done.set(true);
                                                    latch.countDown();
                                                    return;
                                                }
                                            }
                                        }
                                    } catch (Exception ignored) {
                                    }
                                    if (attempts < timeoutSec) {
                                        MAIN.postDelayed(this, 1000);
                                    } else {
                                        MikuLog.log(ctx, "WV-TXT", "TIMEOUT url=" + url);
                                        done.set(true);
                                        latch.countDown();
                                    }
                                }
                        );
                    }
                };

                wv.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String loadedUrl) {
                        if (!done.get()) {
                            MAIN.postDelayed(pollDom, 350);
                        }
                    }
                });

                Map<String, String> headers = new HashMap<>();
                if (referer != null && !referer.isEmpty()) headers.put("Referer", referer);
                wv.loadUrl(url, headers);
            } catch (Exception e) {
                done.set(true);
                latch.countDown();
            }
        });

        try {
            latch.await(timeoutSec + 2L, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }

        MAIN.post(() -> {
            done.set(true);
            WebView wv = wvRef.get();
            if (wv != null) {
                try {
                    wv.stopLoading();
                    wv.destroy();
                } catch (Exception ignored) {
                }
            }
        });
        return result.get();
    }

    @SuppressLint("SetJavaScriptEnabled")
    public static String sniffVideoStream(Context ctx, String embedUrl, String referer, int timeoutSec) {
        if (ctx == null || embedUrl == null || Looper.myLooper() == Looper.getMainLooper()) return null;

        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<String> streamRef = new AtomicReference<>(null);
        final AtomicReference<WebView> wvRef = new AtomicReference<>(null);
        final AtomicBoolean done = new AtomicBoolean(false);

        MAIN.post(() -> {
            try {
                WebView wv = new WebView(ctx.getApplicationContext());
                wvRef.set(wv);
                WebSettings ws = wv.getSettings();
                ws.setJavaScriptEnabled(true);
                ws.setDomStorageEnabled(true);
                ws.setMediaPlaybackRequiresUserGesture(false);
                String ua = LibraryRepository.get(ctx).prefs().getString("webview_ua", null);
                if (ua != null && !ua.isEmpty()) ws.setUserAgentString(ua);

                CookieManager cm = CookieManager.getInstance();
                cm.setAcceptCookie(true);
                cm.setAcceptThirdPartyCookies(wv, true);

                final AtomicReference<String> discoveredEmbed = new AtomicReference<>(null);
                wv.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String loadedUrl) {
                        MikuLog.log(ctx, "WV-SNIFF", "PAGE " + loadedUrl);
                    }

                    @Override
                    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                        if (!done.get() && request != null && request.getUrl() != null) {
                            String u = request.getUrl().toString();
                            if (isPlayableVideoUrl(u)) {
                                MikuLog.log(ctx, "WV-SNIFF", "HIT " + u);
                                streamRef.set(u);
                                done.set(true);
                                latch.countDown();
                            } else if (isKnownEmbedHost(u)) {
                                MikuLog.log(ctx, "WV-SNIFF", "EMBED " + u);
                                discoveredEmbed.compareAndSet(null, u);
                            }
                        }
                        return super.shouldInterceptRequest(view, request);
                    }
                });

                Runnable pollVideo = new Runnable() {
                    int ticks = 0;

                    @Override
                    public void run() {
                        if (done.get()) return;
                        ticks++;
                        wv.evaluateJavascript(
                                "(function(){try{var t=(document.title||'');var v=document.querySelector('video');if(v&&(v.currentSrc||v.src))return v.currentSrc||v.src;var s=document.querySelector('video source');if(s&&s.src)return s.src;var ifrs=document.querySelectorAll('iframe');for(var i=0;i<ifrs.length;i++){var src=ifrs[i].src||'';if(src.indexOf('http')===0&&src.indexOf('/pub/')===-1&&src.indexOf('doubleclick')===-1&&src.indexOf('google')===-1)return 'EMBED:'+src;}var b=document.querySelector('.vjs-big-play-button,.plyr__control--overlaid,.jw-icon-display,button[aria-label*=Play],video');if(b)b.click();if(t.toLowerCase().indexOf('just a moment')!==-1)return 'CF_WAIT';return 'TITLE:'+t;}catch(e){}return '';})()",
                                val -> {
                                    if (done.get()) return;
                                    if (val != null) {
                                        String clean = val.replace("\"", "").trim();
                                        if ("CF_WAIT".equals(clean)) {
                                            if (ticks == 1 || ticks == 5) {
                                                MikuLog.log(ctx, "WV-SNIFF", "CF_WAIT tick=" + ticks + " url=" + embedUrl);
                                            }
                                        } else if (clean.startsWith("EMBED:") && clean.length() > 10) {
                                            MikuLog.log(ctx, "WV-SNIFF", "DOM-EMBED " + clean.substring(6));
                                            discoveredEmbed.compareAndSet(null, clean.substring(6));
                                        } else if (clean.startsWith("http") && isPlayableVideoUrl(clean)) {
                                            MikuLog.log(ctx, "WV-SNIFF", "DOM-HIT " + clean);
                                            streamRef.set(clean);
                                            done.set(true);
                                            latch.countDown();
                                            return;
                                        } else if (ticks == 2 && clean.startsWith("TITLE:")) {
                                            MikuLog.log(ctx, "WV-SNIFF", clean);
                                        }
                                    }
                                    if (ticks < timeoutSec) {
                                        MAIN.postDelayed(this, 1000);
                                    } else {
                                        if (streamRef.get() == null && discoveredEmbed.get() != null) {
                                            streamRef.set("EMBED:" + discoveredEmbed.get());
                                        }
                                        MikuLog.log(ctx, "WV-SNIFF", "END res=" + streamRef.get() + " url=" + embedUrl);
                                        done.set(true);
                                        latch.countDown();
                                    }
                                }
                        );
                    }
                };

                Map<String, String> headers = new HashMap<>();
                if (referer != null && !referer.isEmpty()) headers.put("Referer", referer);
                wv.loadUrl(embedUrl, headers);
                MAIN.postDelayed(pollVideo, 1500);
            } catch (Exception e) {
                MikuLog.log(ctx, "WV-SNIFF", "ERR " + e.getMessage());
                done.set(true);
                latch.countDown();
            }
        });

        try {
            latch.await(timeoutSec + 4L, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }

        MAIN.post(() -> {
            done.set(true);
            WebView wv = wvRef.get();
            if (wv != null) {
                try {
                    wv.stopLoading();
                    wv.destroy();
                } catch (Exception ignored) {
                }
            }
        });
        return streamRef.get();
    }

    private static boolean isKnownEmbedHost(String u) {
        if (u == null) return false;
        String low = u.toLowerCase(Locale.ROOT);
        return low.contains("sibnet.ru/shell") || low.contains("ansembed")
                || low.contains("sendvid") || low.contains("vidmoly")
                || low.contains("uqload") || low.contains("filemoon")
                || low.contains("streamtape") || low.contains("lulustream");
    }

    private static boolean isPlayableVideoUrl(String u) {
        if (u == null || !u.startsWith("http")) return false;
        String low = u.toLowerCase(Locale.ROOT);
        if (low.contains("trailer") || low.endsWith(".jpg") || low.endsWith(".png") || low.endsWith(".webp") || low.endsWith(".js") || low.endsWith(".css")) {
            return false;
        }
        return low.contains(".m3u8") || (low.contains(".mp4") && !low.contains(".mp4.ts")) || low.contains("mime=video") || low.contains("videoplayback");
    }
}
