package com.miku.flix.engine;

import android.content.Context;
import android.util.Log;

import com.miku.flix.data.LibraryRepository;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class MikuLog {
    private static final List<String> RECENT = new ArrayList<>();
    private static final List<String> PENDING = new ArrayList<>();
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build();
    private static final MediaType JSON_TYPE = MediaType.parse("application/json; charset=utf-8");

    public static void log(Context ctx, String tag, String msg) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(new Date());
        String line = "[" + ts + "] [" + tag + "] " + msg;
        Log.i("MikuFlix-" + tag, msg);
        synchronized (RECENT) {
            RECENT.add(line);
            if (RECENT.size() > 2000) RECENT.remove(0);
            PENDING.add(line);
        }
        if (ctx != null) {
            final Context appCtx = ctx.getApplicationContext();
            EXEC.execute(() -> flushInternal(appCtx));
        }
    }

    public static String getRecentLogsText() {
        synchronized (RECENT) {
            if (RECENT.isEmpty()) return "(Aucun log enregistré pour le moment)";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < RECENT.size(); i++) {
                if (i > 0) sb.append('\n');
                sb.append(RECENT.get(i));
            }
            return sb.toString();
        }
    }

    public static void flushNow(Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> flushInternal(appCtx));
    }

    private static void flushInternal(Context ctx) {
        List<String> batch;
        synchronized (RECENT) {
            if (PENDING.isEmpty()) return;
            batch = new ArrayList<>(PENDING);
            PENDING.clear();
        }
        try {
            String base = LibraryRepository.get(ctx).getServerUrl();
            if (base.isEmpty()) return;
            JSONObject payload = new JSONObject();
            JSONArray arr = new JSONArray();
            for (String s : batch) arr.put(s);
            payload.put("lines", arr);
            Request req = new Request.Builder()
                    .url(base + "/api/mikuflix/logs")
                    .post(RequestBody.create(payload.toString(), JSON_TYPE))
                    .build();
            try (Response r = HTTP.newCall(req).execute()) {
                // Best effort
            }
        } catch (Exception ignored) {
        }
    }
}
