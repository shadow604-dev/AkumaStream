package com.miku.flix.ui;

import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.ui.PlayerView;

import com.miku.flix.R;
import com.miku.flix.data.LibraryRepository;
import com.miku.flix.data.Models;
import com.miku.flix.engine.AniSkipHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class PlayerActivity extends AppCompatActivity {

    private ExoPlayer player;
    private PlayerView playerView;
    private FrameLayout controlsOverlay;
    private LinearLayout topBar;
    private TextView tvTitle;
    private TextView btnSwitchLang;
    private TextView btnNextEp;
    private ImageView btnPlayPause;
    private TextView tvPos;
    private TextView tvDur;
    private SeekBar seekBar;
    private TextView tvSeekLeft;
    private TextView tvSeekRight;
    private TextView btnSkip;
    private TextView btnNextFloating;
    private TextView tvGestureFeedback;
    private AudioManager audioManager;
    private float swipeBrightness = -1f;
    private float swipeVolumeRatio = -1f;
    private Models.EpisodeItem nextReadyEpisode;
    private boolean isDraggingSeek = false;
    private boolean controlsVisible = true;
    private List<AniSkipHelper.SkipInterval> skipIntervals = new ArrayList<>();
    private final Set<String> autoSkippedTypes = new HashSet<>();
    private boolean fallbackSkipped = false;

    private Models.EpisodeItem currentEpisode;
    private String streamUrl;
    private String streamReferer;
    private boolean streamIsHls;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable hideControlsTask = () -> setControlsVisible(false);

    private final Runnable uiProgressTask = new Runnable() {
        @Override
        public void run() {
            updateSeekBarUi();
            handler.postDelayed(this, 500L);
        }
    };

    private final Runnable periodicSaveTask = new Runnable() {
        @Override
        public void run() {
            if (player != null && player.isPlaying()) {
                persistCurrentProgress(false);
            }
            handler.postDelayed(this, 5000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);
        hideSystemBars();

        playerView = findViewById(R.id.exo_player_view);
        controlsOverlay = findViewById(R.id.player_controls_overlay);
        topBar = findViewById(R.id.player_top_bar);
        tvTitle = findViewById(R.id.tv_player_title);
        btnSwitchLang = findViewById(R.id.btn_player_lang);
        btnNextEp = findViewById(R.id.btn_player_next);
        btnPlayPause = findViewById(R.id.btn_player_play_pause);
        TextView btnRew10 = findViewById(R.id.btn_player_rew10);
        TextView btnFwd10 = findViewById(R.id.btn_player_fwd10);
        tvPos = findViewById(R.id.tv_player_pos);
        tvDur = findViewById(R.id.tv_player_dur);
        seekBar = findViewById(R.id.seek_player_progress);
        tvSeekLeft = findViewById(R.id.tv_seek_left);
        tvSeekRight = findViewById(R.id.tv_seek_right);
        btnSkip = findViewById(R.id.btn_player_skip);
        btnNextFloating = findViewById(R.id.btn_player_next_floating);
        tvGestureFeedback = findViewById(R.id.tv_gesture_feedback);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (btnSkip != null) {
            btnSkip.setBackground(UiStyles.roundedBg(this, android.graphics.Color.parseColor("#DD1D4ED8"), android.graphics.Color.parseColor("#60A5FA"), 14));
        }
        if (btnNextFloating != null) {
            btnNextFloating.setBackground(UiStyles.roundedBg(this, android.graphics.Color.parseColor("#E62563EB"), android.graphics.Color.parseColor("#93C5FD"), 14));
        }
        if (tvGestureFeedback != null) {
            tvGestureFeedback.setBackground(UiStyles.roundedBg(this, android.graphics.Color.parseColor("#CC05070B"), android.graphics.Color.parseColor("#1E293B"), 14));
        }
        TextView btnBack = findViewById(R.id.btn_player_back);

        btnBack.setOnClickListener(v -> {
            persistCurrentProgress(true);
            finish();
        });

        TextView btnPip = findViewById(R.id.btn_player_pip);
        if (btnPip != null) {
            if (isPipSupported()) {
                btnPip.setVisibility(View.VISIBLE);
                btnPip.setOnClickListener(v -> enterPipMode());
            } else {
                btnPip.setVisibility(View.GONE);
            }
        }

        TextView btnResize = findViewById(R.id.btn_player_resize);
        final boolean[] isZoomMode = new boolean[]{LibraryRepository.get(this).isDefaultZoomFullscreen()};
        playerView.setResizeMode(isZoomMode[0]
                ? androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                : androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT);
        btnResize.setText(isZoomMode[0] ? "⛶ Plein écran" : "⛶ Original");
        btnResize.setOnClickListener(v -> {
            isZoomMode[0] = !isZoomMode[0];
            playerView.setResizeMode(isZoomMode[0]
                    ? androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    : androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT);
            btnResize.setText(isZoomMode[0] ? "⛶ Plein écran" : "⛶ Original");
            scheduleAutoHide();
        });

        btnPlayPause.setOnClickListener(v -> {
            if (player == null) return;
            if (player.isPlaying()) player.pause();
            else player.play();
            updatePlayPauseIcon();
            scheduleAutoHide();
        });

        btnRew10.setOnClickListener(v -> {
            if (player == null) return;
            player.seekTo(Math.max(0L, player.getCurrentPosition() - 10_000L));
            updateSeekBarUi();
            scheduleAutoHide();
        });

        btnFwd10.setOnClickListener(v -> {
            if (player == null) return;
            long dur = player.getDuration();
            long target = dur > 0 ? Math.min(dur, player.getCurrentPosition() + 10_000L) : (player.getCurrentPosition() + 10_000L);
            player.seekTo(target);
            updateSeekBarUi();
            scheduleAutoHide();
        });

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && player != null && player.getDuration() > 0) {
                    long target = (player.getDuration() * progress) / 1000L;
                    tvPos.setText(UiStyles.formatTimeMs(target));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                isDraggingSeek = true;
                handler.removeCallbacks(hideControlsTask);
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                isDraggingSeek = false;
                if (player != null && player.getDuration() > 0) {
                    long target = (player.getDuration() * sb.getProgress()) / 1000L;
                    player.seekTo(target);
                }
                scheduleAutoHide();
            }
        });

        GestureDetector gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                swipeBrightness = lp.screenBrightness >= 0f ? lp.screenBrightness : 0.5f;
                if (audioManager != null) {
                    int maxV = Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                    swipeVolumeRatio = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) maxV;
                }
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (e1 == null || e2 == null || playerView.getHeight() <= 0 || playerView.getWidth() <= 0) return false;
                if (Math.abs(distanceY) < Math.abs(distanceX)) return false;
                float delta = distanceY / (playerView.getHeight() * 0.65f);
                boolean isLeft = e1.getX() < (playerView.getWidth() / 2f);
                if (isLeft) {
                    swipeBrightness = Math.max(0.05f, Math.min(1.0f, swipeBrightness + delta));
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    lp.screenBrightness = swipeBrightness;
                    getWindow().setAttributes(lp);
                    showGestureLabel("☀️ Luminosité : " + Math.round(swipeBrightness * 100f) + "%");
                } else if (audioManager != null) {
                    int maxV = Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                    swipeVolumeRatio = Math.max(0f, Math.min(1.0f, swipeVolumeRatio + delta));
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(swipeVolumeRatio * maxV), 0);
                    showGestureLabel("🔊 Volume : " + Math.round(swipeVolumeRatio * 100f) + "%");
                }
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                setControlsVisible(!controlsVisible);
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (player == null) return false;
                boolean isLeft = e.getX() < (playerView.getWidth() / 2f);
                long cur = Math.max(0L, player.getCurrentPosition());
                if (isLeft) {
                    player.seekTo(Math.max(0L, cur - 10_000L));
                    showSeekFeedback(tvSeekLeft);
                } else {
                    long dur = player.getDuration();
                    long target = dur > 0 ? Math.min(dur, cur + 10_000L) : (cur + 10_000L);
                    player.seekTo(target);
                    showSeekFeedback(tvSeekRight);
                }
                updateSeekBarUi();
                return true;
            }
        });

        playerView.setOnTouchListener((v, event) -> {
            boolean handled = gestureDetector.onTouchEvent(event);
            if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                hideGestureLabelDelayed();
            }
            return handled;
        });
        setControlsVisible(true);

        String epId = getIntent().getStringExtra("episode_id");
        streamUrl = getIntent().getStringExtra("stream_url");
        streamReferer = getIntent().getStringExtra("stream_referer");
        streamIsHls = getIntent().getBooleanExtra("stream_is_hls", streamUrl != null && streamUrl.contains(".m3u8"));

        if (streamUrl != null && !streamUrl.isEmpty()) {
            currentEpisode = epId != null ? LibraryRepository.get(this).getEpisodeById(epId) : null;
            if (currentEpisode == null) {
                currentEpisode = new Models.EpisodeItem();
                currentEpisode.id = epId != null ? epId : ("stream_" + System.currentTimeMillis());
                currentEpisode.animeSlug = getIntent().getStringExtra("anime_slug");
                currentEpisode.animeTitle = getIntent().getStringExtra("anime_title");
                currentEpisode.coverUrl = getIntent().getStringExtra("cover_url");
                currentEpisode.seasonNum = getIntent().getIntExtra("season_num", 1);
                currentEpisode.episodeNum = getIntent().getIntExtra("episode_num", 1);
                currentEpisode.language = getIntent().getStringExtra("language");
                if (currentEpisode.language == null) currentEpisode.language = "vostfr";
            }
        } else {
            currentEpisode = epId != null ? LibraryRepository.get(this).getEpisodeById(epId) : null;
            if (currentEpisode == null || currentEpisode.localPath == null || !new File(currentEpisode.localPath).exists()) {
                Toast.makeText(this, "Fichier vidéo introuvable sur le téléphone.", Toast.LENGTH_LONG).show();
                finish();
                return;
            }
        }

        initPlayerAndLoad(currentEpisode, -1L);
    }

    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        if (controlsOverlay == null) return;
        controlsOverlay.animate().cancel();
        if (visible) {
            controlsOverlay.setVisibility(View.VISIBLE);
            controlsOverlay.animate().alpha(1f).setDuration(180L).start();
            updatePlayPauseIcon();
            scheduleAutoHide();
        } else {
            controlsOverlay.animate().alpha(0f).setDuration(180L)
                    .withEndAction(() -> controlsOverlay.setVisibility(View.GONE))
                    .start();
        }
    }

    private void scheduleAutoHide() {
        handler.removeCallbacks(hideControlsTask);
        if (player != null && player.isPlaying()) {
            handler.postDelayed(hideControlsTask, 3500L);
        }
    }

    private void updatePlayPauseIcon() {
        if (btnPlayPause != null && player != null) {
            btnPlayPause.setImageResource(player.isPlaying() ? R.drawable.ic_pause_white : R.drawable.ic_play_white);
        }
    }

    private void updateSeekBarUi() {
        if (player == null || isDraggingSeek) return;
        long pos = Math.max(0L, player.getCurrentPosition());
        long dur = Math.max(0L, player.getDuration());
        if (tvPos != null) tvPos.setText(UiStyles.formatTimeMs(pos));
        if (tvDur != null) tvDur.setText(dur > 0 ? UiStyles.formatTimeMs(dur) : "00:00");
        if (seekBar != null && dur > 0) {
            seekBar.setProgress((int) Math.min(1000L, (pos * 1000L) / dur));
        }
        updatePlayPauseIcon();
        updateSkipButtonUi(pos, dur);
        updateNextFloatingButtonUi(pos, dur);
    }

    private void updateSkipButtonUi(long pos, long dur) {
        if (btnSkip == null || player == null) return;
        AniSkipHelper.SkipInterval active = null;
        for (AniSkipHelper.SkipInterval si : skipIntervals) {
            if (pos >= si.startMs && pos < si.endMs - 1500L) {
                active = si;
                break;
            }
        }
        if (active != null) {
            final AniSkipHelper.SkipInterval targetSi = active;
            boolean isAutoType = "op".equalsIgnoreCase(targetSi.skipType)
                    || "mixed-op".equalsIgnoreCase(targetSi.skipType)
                    || "recap".equalsIgnoreCase(targetSi.skipType);
            if (isAutoType && LibraryRepository.get(this).isAutoSkipIntro() && !autoSkippedTypes.contains(targetSi.skipType)) {
                autoSkippedTypes.add(targetSi.skipType);
                player.seekTo(targetSi.endMs);
                btnSkip.setVisibility(View.GONE);
                Toast.makeText(this, targetSi.getButtonLabel() + " (Auto)", Toast.LENGTH_SHORT).show();
                return;
            }
            btnSkip.setText(targetSi.getButtonLabel());
            btnSkip.setVisibility(View.VISIBLE);
            btnSkip.setOnClickListener(v -> {
                autoSkippedTypes.add(targetSi.skipType);
                player.seekTo(targetSi.endMs);
                btnSkip.setVisibility(View.GONE);
            });
            return;
        }
        if (skipIntervals.isEmpty() && !fallbackSkipped && controlsVisible && pos >= 5000L && pos <= 150_000L && (dur == 0 || dur > 180_000L)) {
            btnSkip.setText("⏩ +85s (Intro)");
            btnSkip.setVisibility(View.VISIBLE);
            btnSkip.setOnClickListener(v -> {
                fallbackSkipped = true;
                player.seekTo(pos + 85_000L);
                btnSkip.setVisibility(View.GONE);
            });
            return;
        }
        btnSkip.setVisibility(View.GONE);
    }

    private void updateNextFloatingButtonUi(long pos, long dur) {
        if (btnNextFloating == null || player == null) return;
        if (nextReadyEpisode != null && dur > 60_000L && (dur - pos) <= 30_000L) {
            btnNextFloating.setText("⏭️ Épisode " + nextReadyEpisode.episodeNum + " ➡️");
            btnNextFloating.setVisibility(View.VISIBLE);
            btnNextFloating.setOnClickListener(v -> {
                persistCurrentProgress(true);
                initPlayerAndLoad(nextReadyEpisode, 0L);
            });
        } else {
            btnNextFloating.setVisibility(View.GONE);
        }
    }

    private void showGestureLabel(String text) {
        if (tvGestureFeedback == null) return;
        tvGestureFeedback.animate().cancel();
        tvGestureFeedback.setAlpha(1f);
        tvGestureFeedback.setText(text);
        tvGestureFeedback.setVisibility(View.VISIBLE);
    }

    private void hideGestureLabelDelayed() {
        if (tvGestureFeedback == null || tvGestureFeedback.getVisibility() != View.VISIBLE) return;
        tvGestureFeedback.animate()
                .alpha(0f)
                .setStartDelay(550L)
                .setDuration(250L)
                .withEndAction(() -> tvGestureFeedback.setVisibility(View.GONE))
                .start();
    }

    private void showSeekFeedback(TextView view) {
        if (view == null) return;
        view.animate().cancel();
        view.setAlpha(1f);
        view.setVisibility(View.VISIBLE);
        view.animate()
                .alpha(0f)
                .setStartDelay(450L)
                .setDuration(250L)
                .withEndAction(() -> view.setVisibility(View.GONE))
                .start();
    }

    private void hideSystemBars() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.hide(WindowInsetsCompat.Type.systemBars());
            controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    private void initPlayerAndLoad(Models.EpisodeItem ep, long explicitSeekMs) {
        this.currentEpisode = ep;
        this.autoSkippedTypes.clear();
        this.fallbackSkipped = false;
        this.skipIntervals = AniSkipHelper.getCachedSkips(this, ep.animeSlug, ep.seasonNum, ep.episodeNum);
        if (this.skipIntervals.isEmpty()) {
            new Thread(() -> {
                List<AniSkipHelper.SkipInterval> fetched = AniSkipHelper.fetchAndCacheSkips(
                        getApplicationContext(), ep.animeTitle, ep.animeSlug, ep.seasonNum, ep.episodeNum);
                if (!fetched.isEmpty()) {
                    handler.post(() -> {
                        if (currentEpisode != null && currentEpisode.id.equals(ep.id)) {
                            this.skipIntervals = fetched;
                        }
                    });
                }
            }, "AniSkipFetch").start();
        }
        LibraryRepository repo = LibraryRepository.get(this);
        this.nextReadyEpisode = repo.findNextReadyEpisode(ep.animeSlug, ep.seasonNum, ep.episodeNum, ep.language);

        if (player == null) {
            DefaultExtractorsFactory extractorsFactory = new DefaultExtractorsFactory()
                    .setConstantBitrateSeekingEnabled(true)
                    .setConstantBitrateSeekingAlwaysEnabled(true);
            androidx.media3.datasource.DefaultHttpDataSource.Factory httpFactory =
                    new androidx.media3.datasource.DefaultHttpDataSource.Factory()
                            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
                            .setAllowCrossProtocolRedirects(true);
            if (streamReferer != null && !streamReferer.isEmpty()) {
                java.util.Map<String, String> hdrs = new java.util.HashMap<>();
                hdrs.put("Referer", streamReferer);
                httpFactory.setDefaultRequestProperties(hdrs);
            }
            androidx.media3.datasource.DefaultDataSource.Factory dsFactory =
                    new androidx.media3.datasource.DefaultDataSource.Factory(this, httpFactory);
            player = new ExoPlayer.Builder(this)
                    .setMediaSourceFactory(new DefaultMediaSourceFactory(dsFactory, extractorsFactory))
                    .build();
            playerView.setPlayer(player);
            player.addListener(new Player.Listener() {
                @Override
                public void onIsPlayingChanged(boolean isPlaying) {
                    if (!isPlaying) {
                        persistCurrentProgress(true);
                    }
                }

                @Override
                public void onPlaybackStateChanged(int playbackState) {
                    if (playbackState == Player.STATE_READY) {
                        updateSeekBarUi();
                    } else if (playbackState == Player.STATE_ENDED) {
                        persistCurrentProgress(true);
                        if (repo.isAutoPlayNext()) {
                            Models.EpisodeItem next = repo.findNextReadyEpisode(
                                    currentEpisode.animeSlug, currentEpisode.seasonNum, currentEpisode.episodeNum, currentEpisode.language);
                            if (next != null) {
                                Toast.makeText(PlayerActivity.this, "⏭ Passage à l'Épisode " + next.episodeNum, Toast.LENGTH_SHORT).show();
                                initPlayerAndLoad(next, 0L);
                            }
                        }
                    }
                }
            });
        }

        tvTitle.setText(ep.animeTitle + " • S" + ep.seasonNum + " Ép. " + String.format(Locale.US, "%02d", ep.episodeNum)
                + " [" + ep.language.toUpperCase(Locale.ROOT) + "]");

        // Bouton Switch Langue (VOSTFR <-> VF) si l'épisode existe dans une autre langue sur le téléphone
        List<Models.EpisodeItem> variants = repo.getReadyVariants(ep.animeSlug, ep.seasonNum, ep.episodeNum);
        Models.EpisodeItem altLangEp = null;
        for (Models.EpisodeItem v : variants) {
            if (!v.id.equals(ep.id)) {
                altLangEp = v;
                break;
            }
        }
        if (altLangEp != null) {
            final Models.EpisodeItem targetAlt = altLangEp;
            btnSwitchLang.setVisibility(View.VISIBLE);
            btnSwitchLang.setText("🗣️ Passer en " + targetAlt.language.toUpperCase(Locale.ROOT));
            btnSwitchLang.setOnClickListener(v -> {
                long pos = player != null ? Math.max(0L, player.getCurrentPosition()) : 0L;
                streamUrl = null;
                Toast.makeText(this, "🗣️ Bascule audio vers " + targetAlt.language.toUpperCase(Locale.ROOT), Toast.LENGTH_SHORT).show();
                initPlayerAndLoad(targetAlt, pos);
            });
        } else {
            btnSwitchLang.setVisibility(View.GONE);
        }

        // Bouton Épisode suivant
        Models.EpisodeItem nextEp = repo.findNextReadyEpisode(ep.animeSlug, ep.seasonNum, ep.episodeNum, ep.language);
        if (nextEp != null) {
            btnNextEp.setVisibility(View.VISIBLE);
            btnNextEp.setText("⏭ Ép. " + String.format(Locale.US, "%02d", nextEp.episodeNum));
            btnNextEp.setOnClickListener(v -> {
                persistCurrentProgress(true);
                streamUrl = null;
                initPlayerAndLoad(nextEp, 0L);
            });
        } else {
            btnNextEp.setVisibility(View.GONE);
        }

        // Calcul de la position de reprise
        long startPosMs = 0L;
        if (explicitSeekMs >= 0L) {
            startPosMs = explicitSeekMs;
        } else {
            String pKey = LibraryRepository.buildProgressKey(ep.animeSlug, ep.seasonNum, ep.episodeNum);
            Models.WatchProgress saved = repo.getWatchProgress(pKey);
            if (saved != null && saved.positionMs > 3000L) {
                if (saved.durationMs <= 0L || saved.positionMs < saved.durationMs * 0.95) {
                    startPosMs = saved.positionMs;
                    Toast.makeText(this, "▶ Reprise à " + UiStyles.formatTimeMs(startPosMs), Toast.LENGTH_SHORT).show();
                }
            }
        }

        MediaItem.Builder mib;
        if (streamUrl != null && !streamUrl.isEmpty()) {
            mib = new MediaItem.Builder().setUri(Uri.parse(streamUrl));
            if (streamIsHls || streamUrl.contains(".m3u8")) {
                mib.setMimeType(MimeTypes.APPLICATION_M3U8);
            }
        } else {
            File file = new File(ep.localPath);
            mib = new MediaItem.Builder().setUri(Uri.fromFile(file));
            if (ep.localPath.endsWith(".m3u8")) {
                mib.setMimeType(MimeTypes.APPLICATION_M3U8);
            }
        }
        player.setMediaItem(mib.build(), startPosMs);
        player.prepare();
        player.setPlayWhenReady(true);
    }

    private void persistCurrentProgress(boolean syncToServerNow) {
        if (player == null || currentEpisode == null) return;
        long pos = Math.max(0L, player.getCurrentPosition());
        long dur = Math.max(0L, player.getDuration());
        if (pos < 1000L && dur <= 0L) return;

        Models.WatchProgress wp = new Models.WatchProgress();
        wp.progressKey = LibraryRepository.buildProgressKey(currentEpisode.animeSlug, currentEpisode.seasonNum, currentEpisode.episodeNum);
        wp.animeSlug = currentEpisode.animeSlug;
        wp.animeTitle = currentEpisode.animeTitle;
        wp.thumbnail = currentEpisode.coverUrl;
        wp.seasonNum = currentEpisode.seasonNum;
        wp.episodeNum = currentEpisode.episodeNum;
        wp.language = currentEpisode.language;
        wp.positionMs = pos;
        wp.durationMs = dur;
        wp.updatedAtSec = System.currentTimeMillis() / 1000.0;

        LibraryRepository.get(this).saveWatchProgress(wp, false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        handler.removeCallbacks(periodicSaveTask);
        handler.postDelayed(periodicSaveTask, 5000L);
        handler.removeCallbacks(uiProgressTask);
        handler.post(uiProgressTask);
    }

    private boolean isPipSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    private void enterPipMode() {
        if (!isPipSupported() || isFinishing() || isDestroyed()) return;
        try {
            Rational aspectRatio = new Rational(16, 9);
            if (player != null && player.getVideoSize().width > 0 && player.getVideoSize().height > 0) {
                int w = player.getVideoSize().width;
                int h = player.getVideoSize().height;
                float ratio = (float) w / (float) h;
                if (ratio >= 0.42f && ratio <= 2.39f) {
                    aspectRatio = new Rational(w, h);
                }
            }
            PictureInPictureParams params = new PictureInPictureParams.Builder()
                    .setAspectRatio(aspectRatio)
                    .build();
            setControlsVisible(false);
            if (btnSkip != null) btnSkip.setVisibility(View.GONE);
            if (btnNextFloating != null) btnNextFloating.setVisibility(View.GONE);
            if (tvGestureFeedback != null) tvGestureFeedback.setVisibility(View.GONE);
            enterPictureInPictureMode(params);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (player != null && player.isPlaying() && isPipSupported()) {
            enterPipMode();
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (isInPictureInPictureMode) {
            setControlsVisible(false);
            if (btnSkip != null) btnSkip.setVisibility(View.GONE);
            if (btnNextFloating != null) btnNextFloating.setVisibility(View.GONE);
            if (tvGestureFeedback != null) tvGestureFeedback.setVisibility(View.GONE);
        } else {
            hideSystemBars();
            setControlsVisible(true);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        persistCurrentProgress(true);
        boolean inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
        if (!inPip) {
            handler.removeCallbacks(periodicSaveTask);
            handler.removeCallbacks(uiProgressTask);
            handler.removeCallbacks(hideControlsTask);
            if (player != null) {
                player.pause();
            }
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        handler.removeCallbacks(periodicSaveTask);
        handler.removeCallbacks(uiProgressTask);
        handler.removeCallbacks(hideControlsTask);
        persistCurrentProgress(true);
        if (player != null && player.isPlaying()) {
            player.pause();
        }
        if (currentEpisode != null) {
            LibraryRepository repo = LibraryRepository.get(this);
            if (repo.isAutoDeleteWatched() && repo.isEpisodeWatched(currentEpisode.animeSlug, currentEpisode.seasonNum, currentEpisode.episodeNum)) {
                repo.deleteEpisodeFileAndRecord(currentEpisode.id);
            }
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(periodicSaveTask);
        handler.removeCallbacks(uiProgressTask);
        handler.removeCallbacks(hideControlsTask);
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
