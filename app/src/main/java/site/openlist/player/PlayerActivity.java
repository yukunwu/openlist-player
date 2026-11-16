package site.openlist.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.PopupWindow;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.DefaultTimeBar;
import java.util.HashSet;
import java.util.Set;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PlayerActivity extends Activity {
    private Player player;
    private int engine;
    private boolean automatic, switching;
    private VideoPlayerView playerView;
    private TextView info;
    private LevelHud levelHud;
    private TextView feedback;
    private TextView ratioButton, speedButton;
    private ImageButton lockButton;
    private PopupWindow optionsMenu;
    private View top;
    private AudioManager audio;
    private boolean touchDevice, locked, controlsVisible, unlockingTouch;
    private boolean lockHintVisible;
    private static final long LOCK_HINT_TIMEOUT_MS = 2500;
    private final PlaybackInput input = new PlaybackInput();
    private final Set<Integer> consumedKeys = new HashSet<>();
    private OnBackInvokedCallback backCallback;
    private boolean stopping;
    private final BrowserArt lockArt = new BrowserArt(BrowserArt.LOCK, TvStyle.ACCENT);
    private final BrowserArt unlockArt = new BrowserArt(BrowserArt.UNLOCK, TvStyle.TEXT);
    private final Runnable idleSeek = () -> {
        if (input.seekIdle(android.os.SystemClock.uptimeMillis())) commitSeek();
    };
    private float speed = 1;
    private final PlaybackGesture gesture = new PlaybackGesture();
    private float touchBrightness, touchVolume;
    private int volumeMax;
    private int videoMode;
    private float windowBrightness = -1;
    private int dragging;
    private boolean ownsTouch;
    private final Runnable hideLevel = () -> { if (levelHud != null) levelHud.setVisibility(View.GONE); };
    private final Runnable hideFeedback = () -> { if (feedback != null) feedback.setVisibility(View.GONE); };
    private final Runnable hideLockHint = () -> {
        lockHintVisible = false;
        updateLockButton();
    };
    private String url, title;
    private String sourceServer, sourcePath;
    private MediaLink mediaLink;
    private long position;
    private boolean play = true;
    private boolean errorVisible;
    private AlertDialog errorDialog, externalDialog;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::handleBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        url = getIntent().getStringExtra("url"); title = getIntent().getStringExtra("title");
        if (url == null || !Policy.mediaUrl(url)) { finish(); return; }
        sourceServer = getIntent().getStringExtra("source_server");
        sourcePath = getIntent().getStringExtra("source_path");
        SessionStore session = new SessionStore(this);
        MediaLink.Resolver resolver = null;
        if (sourceServer != null && sourceServer.equals(session.server()) && sourcePath != null && sourcePath.startsWith("/")) {
            String server = sourceServer, path = sourcePath;
            resolver = () -> {
                // The saved token goes only to this OpenList origin, never to the media source.
                if (!server.equals(session.server())) throw new java.io.IOException("Session changed");
                String token = session.token(server);
                String fresh = new OpenListApi(server, token).post("/api/fs/get",
                        new org.json.JSONObject().put("path", path).put("password", ""))
                        .getJSONObject("data").optString("raw_url");
                return fresh;
            };
        }
        mediaLink = new MediaLink(url, resolver, android.os.SystemClock::elapsedRealtime);
        int selection = PlaybackEngine.valid(getIntent().getIntExtra("engine", PlaybackEngine.AUTO));
        automatic = selection == PlaybackEngine.AUTO;
        engine = automatic ? PlaybackEngine.initial(this, selection, title) : PlaybackEngine.forFile(selection, title);
        if (automatic) {
            int active = getIntent().getIntExtra("active_engine", engine);
            if (active >= PlaybackEngine.MEDIA3 && active <= PlaybackEngine.VLC_SOFTWARE)
                engine = PlaybackEngine.forFile(active, title);
        }
        videoMode = VideoPresentation.validMode(getPreferences(MODE_PRIVATE).getInt("video_mode", 0));
        touchDevice = getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
                && (getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK) != Configuration.UI_MODE_TYPE_TELEVISION;
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        position = getIntent().getLongExtra("position", 0);
        if (state != null) {
            automatic = state.getBoolean("automatic", automatic);
            engine = PlaybackEngine.initial(state.getInt("active_engine", engine), title);
        }
        // An engine handoff restores controls/time, but must not restore the failed engine.
        Bundle playbackState = state != null ? state : getIntent().getBundleExtra("playback_state");
        if (playbackState != null) {
            position = playbackState.getLong("position", position);
            play = playbackState.getBoolean("play", true);
            windowBrightness = playbackState.getFloat("brightness", -1);
            locked = playbackState.getBoolean("locked", false);
            speed = playbackState.getFloat("speed", 1);
        }
        if (windowBrightness >= 0) applyBrightness(windowBrightness, false);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK); setContentView(root);
        playerView = new VideoPlayerView(this);
        playerView.setVideoMode(videoMode);
        playerView.setShowSubtitleButton(true);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        playerView.setControllerAutoShow(true);
        playerView.setControllerAnimationEnabled(false);
        playerView.setControllerShowTimeoutMs(4500);
        styleController();
        root.addView(playerView, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout header = new LinearLayout(this);
        top = header;
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(20), dp(20));
        top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xb3000000, 0x00000000}));
        LinearLayout metadata = new LinearLayout(this);
        metadata.setOrientation(LinearLayout.VERTICAL);
        TextView name = TvStyle.text(this, title == null ? getString(R.string.video) : title, 16, TvStyle.TEXT);
        name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END); metadata.addView(name);
        info = TvStyle.text(this, getString(R.string.loading_metadata), 11, TvStyle.MUTED);
        info.setSingleLine(true); info.setEllipsize(TextUtils.TruncateAt.END); metadata.addView(info);
        header.addView(metadata, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        LinearLayout basic = playerView.findViewById(androidx.media3.ui.R.id.exo_basic_controls);
        ratioButton = action(VideoPresentation.labels(this)[videoMode], v -> showVideoModes());
        speedButton = action(PlaybackPolicy.SPEED_LABELS[PlaybackPolicy.speedIndex(speed)], v -> showSpeeds());
        // Insert before Media3's overflow sentinel so compact screens retain its overflow handling.
        basic.addView(ratioButton, Math.max(0, basic.getChildCount() - 1));
        basic.addView(speedButton, Math.max(0, basic.getChildCount() - 1));
        if (engine != PlaybackEngine.MEDIA3) {
            basic.addView(action(getString(R.string.audio_track), v -> showVlcTracks(false)), Math.max(0, basic.getChildCount() - 1));
            basic.addView(action(getString(R.string.subtitle_track), v -> showVlcTracks(true)), Math.max(0, basic.getChildCount() - 1));
        }
        basic.addView(action(getString(R.string.playback_engine), v -> showEngines()), Math.max(0, basic.getChildCount() - 1));
        levelHud = new LevelHud(this); levelHud.setVisibility(View.GONE);
        FrameLayout.LayoutParams hud = new FrameLayout.LayoutParams(dp(58), dp(176), Gravity.CENTER_VERTICAL | Gravity.START);
        hud.leftMargin = dp(26); root.addView(levelHud, hud);
        feedback = TvStyle.text(this, "", 16, TvStyle.TEXT);
        feedback.setPadding(dp(18), dp(10), dp(18), dp(10));
        feedback.setBackground(TvStyle.browserBox(0x99000000, 0)); feedback.setVisibility(View.GONE);
        root.addView(feedback, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        lockButton = new ImageButton(this);
        lockButton.setFocusable(true); lockButton.setClickable(true);
        lockButton.setPadding(dp(10), dp(10), dp(10), dp(10));
        lockButton.setBackground(TvStyle.browserFocus(false, false));
        lockButton.setOnClickListener(v -> setLocked(!locked));
        FrameLayout.LayoutParams lockParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM | Gravity.START);
        lockParams.leftMargin = dp(20); lockParams.bottomMargin = dp(96); root.addView(lockButton, lockParams);
        playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility -> {
            controlsVisible = visibility == View.VISIBLE && !locked;
            if (!controlsVisible) {
                input.leaveControls();
                playerView.setControllerShowTimeoutMs(4500);
            }
            top.setVisibility(controlsVisible ? View.VISIBLE : View.GONE);
            updateLockButton();
        });
        setLocked(locked);
        playerView.requestFocus();
        if (getIntent().getBooleanExtra("fallback_notice", false))
            showFeedback(getString(R.string.engine_fallback, PlaybackEngine.labels(this)[engine]));
    }

    private int dp(int n) { return TvStyle.dp(this, n); }

    private void styleController() {
        // Shade the lower controls, not the entire video, while preserving Media3's layout and input handling.
        View backdrop = playerView.findViewById(androidx.media3.ui.R.id.exo_controls_background);
        if (backdrop != null) backdrop.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0x00000000, 0xa6000000}));
        View bottom = playerView.findViewById(androidx.media3.ui.R.id.exo_bottom_bar);
        if (bottom != null) bottom.setBackgroundColor(Color.TRANSPARENT);
        View progress = playerView.findViewById(androidx.media3.ui.R.id.exo_progress);
        if (progress instanceof DefaultTimeBar) {
            DefaultTimeBar bar = (DefaultTimeBar) progress;
            bar.setPlayedColor(TvStyle.ACCENT); bar.setScrubberColor(TvStyle.TEXT);
            bar.setBufferedColor(0x88ffffff); bar.setUnplayedColor(0x33ffffff);
        }
    }

    private TextView action(String label, View.OnClickListener listener) {
        TextView button = TvStyle.text(this, label, 12, TvStyle.TEXT);
        button.setGravity(Gravity.CENTER); button.setPadding(dp(12), 0, dp(12), 0);
        button.setBackground(TvStyle.browserFocus(true, false));
        button.setFocusable(true); button.setClickable(true); button.setOnClickListener(listener);
        button.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(48)));
        button.setOnFocusChangeListener((v, focused) -> {
            if (focused && controlsVisible) input.enterControls();
            playerView.setControllerShowTimeoutMs(focused ? 0 : 4500);
        });
        return button;
    }

    private void showVideoModes() {
        input.enterControls();
        playerView.setControllerShowTimeoutMs(0);
        optionsMenu = AnchoredMenu.show(this, ratioButton, VideoPresentation.labels(this), videoMode, which -> {
                    videoMode = which; playerView.setVideoMode(which);
                    getPreferences(MODE_PRIVATE).edit().putInt("video_mode", which).apply();
                    ratioButton.setText(VideoPresentation.labels(this)[which]);
                }, this::restoreControllerTimeout);
    }

    private void showSpeeds() {
        input.enterControls();
        playerView.setControllerShowTimeoutMs(0);
        optionsMenu = AnchoredMenu.show(this, speedButton, PlaybackPolicy.SPEED_LABELS,
                PlaybackPolicy.speedIndex(speed), which -> {
                    speed = PlaybackPolicy.SPEEDS[which];
                    if (player != null) player.setPlaybackSpeed(speed);
                    speedButton.setText(PlaybackPolicy.SPEED_LABELS[which]);
                }, this::restoreControllerTimeout);
    }

    private void restoreControllerTimeout() {
        optionsMenu = null;
        if (isFinishing() || stopping) return;
        input.enterControls();
        playerView.setControllerShowTimeoutMs(4500);
        // The popup returns focus to its anchor. Do not showController() here: Media3 may focus Play instead.
    }

    private float currentBrightness() {
        if (windowBrightness >= 0) return windowBrightness;
        return VideoPresentation.brightness(Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255f);
    }

    private void applyBrightness(float value, boolean hud) {
        windowBrightness = VideoPresentation.brightness(value);
        WindowManager.LayoutParams p = getWindow().getAttributes(); p.screenBrightness = windowBrightness;
        getWindow().setAttributes(p);
        if (hud) showLevel(getString(R.string.brightness), windowBrightness, false);
    }

    private void showLevel(String label, float value, boolean right) {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) levelHud.getLayoutParams();
        p.gravity = Gravity.CENTER_VERTICAL | (right ? Gravity.END : Gravity.START);
        p.leftMargin = p.rightMargin = dp(26); levelHud.setLayoutParams(p);
        levelHud.setLevel(label, value); levelHud.setVisibility(View.VISIBLE);
        levelHud.removeCallbacks(hideLevel);
        if (dragging == PlaybackGesture.NONE) levelHud.postDelayed(hideLevel, 800);
    }

    private void updateLockButton() {
        lockButton.setImageDrawable(locked ? lockArt : unlockArt);
        lockButton.setBackground(TvStyle.browserBox(0x66000000, locked ? 0x99e50914 : 0));
        lockButton.setContentDescription(locked ? getString(R.string.unlock) : getString(R.string.lock));
        lockButton.setVisibility(touchDevice && (locked ? lockHintVisible : controlsVisible) ? View.VISIBLE : View.GONE);
    }

    private void showLockHint() {
        if (!locked || stopping) return;
        lockHintVisible = true;
        lockButton.removeCallbacks(hideLockHint);
        updateLockButton();
        if (!unlockingTouch) lockButton.postDelayed(hideLockHint, LOCK_HINT_TIMEOUT_MS);
    }

    private void clearLockHint() {
        unlockingTouch = false;
        lockHintVisible = false;
        if (lockButton != null) lockButton.removeCallbacks(hideLockHint);
    }

    private void setLocked(boolean value) {
        resetTouch(); clearLockHint(); locked = value && touchDevice;
        input.leaveControls();
        playerView.setUseController(!locked); playerView.setControllerAutoShow(!locked);
        if (locked) {
            playerView.hideController(); controlsVisible = false; top.setVisibility(View.GONE);
            levelHud.setVisibility(View.GONE); feedback.setVisibility(View.GONE);
            showLockHint();
        } else playerView.showController();
        updateLockButton();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (playerView == null) return super.dispatchTouchEvent(event);
        int action = event.getActionMasked();
        if (locked) {
            if (action == MotionEvent.ACTION_DOWN) {
                int[] point = new int[2]; lockButton.getLocationOnScreen(point);
                // A tap on the hidden icon's old bounds reveals it, never unlocks in the same stream.
                unlockingTouch = lockButton.isShown()
                        && event.getRawX() >= point[0] && event.getRawX() <= point[0] + lockButton.getWidth()
                        && event.getRawY() >= point[1] && event.getRawY() <= point[1] + lockButton.getHeight();
                showLockHint();
            }
            if (unlockingTouch) super.dispatchTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                unlockingTouch = false;
                showLockHint();
            }
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            resetTouch();
            if (controlsVisible) input.enterControls();
            touchBrightness = currentBrightness();
            volumeMax = audio == null ? 0 : audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            touchVolume = audio == null ? 0 : audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            dragging = PlaybackGesture.NONE;
            boolean eligible = touchDevice && !errorVisible && optionsMenu == null
                    && event.getY() > dp(48) && event.getY() < playerView.getHeight() - dp(80)
                    && !hitsControl(getWindow().getDecorView(), event.getRawX(), event.getRawY());
            gesture.begin(event.getX(), event.getY(), playerView.getWidth(), event.getEventTime(), eligible);
            // Keep the entire blank-video stream away from Media3 until it proves to be a tap.
            ownsTouch = eligible;
            if (ownsTouch) return true;
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            gesture.cancel();
            if (ownsTouch) return true;
        } else if (ownsTouch && event.getPointerCount() > 1) {
            return true;
        } else if (ownsTouch && action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
            int mode = gesture.move(event.getX(), event.getY(), event.getEventTime(),
                    ViewConfiguration.get(this).getScaledTouchSlop(), ViewConfiguration.getLongPressTimeout());
            if (dragging == PlaybackGesture.NONE && mode != PlaybackGesture.NONE) {
                playerView.hideController();
            }
            dragging = mode;
            if (mode == PlaybackGesture.BRIGHTNESS) applyBrightness(touchBrightness + gesture.delta(event.getY(), playerView.getHeight()), true);
            if (mode == PlaybackGesture.VOLUME && audio != null && volumeMax > 0) {
                int volume = Math.max(0, Math.min(volumeMax, Math.round(touchVolume + gesture.delta(event.getY(), playerView.getHeight()) * volumeMax)));
                try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0); }
                catch (SecurityException ignored) { }
                showLevel(getString(R.string.volume), audio.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) volumeMax, true);
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            boolean consumed = ownsTouch;
            boolean tap = consumed && action == MotionEvent.ACTION_UP && gesture.isTap();
            resetTouch();
            if (consumed) levelHud.postDelayed(hideLevel, 800);
            if (tap) playerView.performClick();
            if (consumed) return true;
        }
        return super.dispatchTouchEvent(event);
    }

    private boolean hitsControl(View view, float x, float y) {
        if (!view.isShown()) return false;
        int[] point = new int[2]; view.getLocationOnScreen(point);
        if (x < point[0] || y < point[1] || x >= point[0] + view.getWidth() || y >= point[1] + view.getHeight()) return false;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = group.getChildCount() - 1; i >= 0; i--) if (hitsControl(group.getChildAt(i), x, y)) return true;
        }
        return view != playerView && !(view instanceof ViewGroup)
                && (view.isClickable() || view instanceof DefaultTimeBar);
    }

    private void resetTouch() { ownsTouch = false; gesture.cancel(); dragging = PlaybackGesture.NONE; }

    private void initialize() {
        if (player != null) return;
        if (engine != PlaybackEngine.MEDIA3) {
            try { player = new VlcPlayer(this, mediaLink, title, engine == PlaybackEngine.VLC_SOFTWARE); }
            catch (java.io.IOException error) { throw new IllegalStateException("Media bridge unavailable"); }
        } else {
            DefaultRenderersFactory renderers = new DefaultRenderersFactory(this).setEnableDecoderFallback(true);
            DefaultLoadControl load = new DefaultLoadControl.Builder()
                    .setBufferDurationsMs(30000, 120000, 2500, 5000)
                    .setTargetBufferBytes(64 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build();
            ExoPlayer exo = new ExoPlayer.Builder(this, renderers).setLoadControl(load)
                    .setMediaSourceFactory(new DefaultMediaSourceFactory(MediaHttpDataSource.factory(mediaLink))).build();
            player = exo;
            exo.setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
            exo.setHandleAudioBecomingNoisy(true);
        }
        playerView.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (automatic && state == Player.STATE_READY) PlaybackEngine.ready(PlayerActivity.this, title, engine);
                if (state == Player.STATE_ENDED) new ResumeStore(PlayerActivity.this).save(sourceServer, sourcePath,
                        player.getCurrentPosition(), player.getDuration(), true);
                details();
            }
            @Override public void onTracksChanged(Tracks tracks) { details(); }
            @Override public void onVideoSizeChanged(VideoSize size) { details(); }
            @Override public void onPlaybackParametersChanged(PlaybackParameters parameters) {
                speed = parameters.speed;
                speedButton.setText(PlaybackPolicy.SPEED_LABELS[PlaybackPolicy.speedIndex(speed)]);
            }
            @Override public void onPlayerError(PlaybackException error) {
                showPlaybackError(error.getErrorCodeName(), PlaybackRecovery.engineFallback(error.errorCode));
            }
        });
        MediaItem.Builder item = new MediaItem.Builder().setUri(mediaLink.url());
        String mime = MediaType.mime(title);
        if (mime != null) item.setMimeType(mime);
        if (player instanceof VlcPlayer) ((VlcPlayer) player).setItem(item.build(), position, speed);
        else player.setMediaItem(item.build());
        player.setPlaybackSpeed(speed);
        player.seekTo(position); player.setPlayWhenReady(play); player.prepare();
    }

    private void details() {
        if (player == null) return;
        androidx.media3.common.Format video = player instanceof ExoPlayer ? ((ExoPlayer) player).getVideoFormat() : ((VlcPlayer) player).videoFormat();
        androidx.media3.common.Format audio = player instanceof ExoPlayer ? ((ExoPlayer) player).getAudioFormat() : ((VlcPlayer) player).audioFormat();
        info.setText((automatic ? getString(R.string.automatic_active, PlaybackEngine.labels(this)[engine]) : PlaybackEngine.labels(this)[engine]) + "  |  " + VideoPresentation.details(video, audio,
                getString(R.string.loading_metadata), getString(R.string.channels)));
    }

    private void startPlayback() {
        long requestedPosition = position;
        boolean requestedPlay = play;
        try { initialize(); }
        catch (RuntimeException | LinkageError error) {
            // OEM initialization failures may be synchronous, outside Player.Listener.
            // Exception messages can contain signed media URLs; show only a fixed code.
            releasePlayer();
            position = requestedPosition; play = requestedPlay;
            showPlaybackError("PLAYER_INITIALIZATION_FAILED");
        }
    }

    private void showPlaybackError(String code) {
        showPlaybackError(code, true);
    }

    private void showPlaybackError(String code, boolean decoderFailure) {
        if (errorVisible || switching || stopping || isFinishing() || isDestroyed()) return;
        int next = automatic && decoderFailure ? PlaybackEngine.next(engine, title) : -1;
        if (next >= 0) {
            switching = true;
            // Leave native/Media3 callbacks before releasing the failed renderer.
            playerView.post(() -> {
                if (stopping || isFinishing() || isDestroyed()) { switching = false; return; }
                restartEngine(PlaybackEngine.AUTO, next, true);
            });
            return;
        }
        errorVisible = true;
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(R.string.playback_error)
                .setMessage(getString(decoderFailure ? R.string.playback_error_detail : R.string.playback_network_detail, code))
                .setPositiveButton(R.string.return_library, (a, b) -> finish())
                .setNegativeButton(R.string.playback_options, null);
        builder.setNeutralButton(R.string.external_player, null);
        AlertDialog dialog = builder.create();
        errorDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (errorDialog == dialog) { errorVisible = false; errorDialog = null; }
        });
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
                dialog.dismiss();
                errorVisible = false;
                showRecovery();
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                externalDialog = ExternalPlayer.show(this, mediaLink.url(), title, this::finish);
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).requestFocus();
        });
        dialog.show();
    }

    private void releasePlayer() {
        if (player == null) return;
        commitSeek();
        position = player.getCurrentPosition(); play = player.getPlayWhenReady();
        new ResumeStore(this).save(sourceServer, sourcePath, position, player.getDuration(), player.getPlaybackState() == Player.STATE_ENDED);
        playerView.setPlayer(null); player.release(); player = null;
    }

    private void showVlcTracks(boolean subtitles) {
        if (!(player instanceof VlcPlayer)) return;
        VlcPlayer vlc = (VlcPlayer) player;
        org.videolan.libvlc.MediaPlayer.TrackDescription[] tracks = subtitles ? vlc.subtitles() : vlc.audioTracks();
        if (tracks == null || tracks.length == 0) { showFeedback(getString(R.string.no_tracks)); return; }
        String[] labels = new String[tracks.length];
        for (int i = 0; i < tracks.length; i++) labels[i] = tracks[i].id == -1 ? getString(R.string.disabled) : tracks[i].name;
        externalDialog = TvChoiceDialog.show(this, getString(subtitles ? R.string.subtitle_track : R.string.audio_track), labels,
                index -> { if (player == vlc) { if (subtitles) vlc.selectSubtitle(tracks[index].id); else vlc.selectAudio(tracks[index].id); } });
    }

    private void showEngines() {
        String[] labels = PlaybackEngine.labels(this);
        labels[engine] = getString(R.string.engine_current, labels[engine]);
        if (automatic) labels[PlaybackEngine.AUTO] = getString(R.string.engine_auto_enabled);
        externalDialog = TvChoiceDialog.show(this, getString(R.string.playback_engine), labels,
                engine, this::switchEngine);
    }

    private void switchEngine(int selected) {
        int next = PlaybackEngine.initial(this, selected, title);
        if (selected != PlaybackEngine.AUTO && next != selected) { showFeedback(getString(R.string.vlc_progressive_only)); return; }
        PlaybackEngine.save(this, selected);
        if ((selected == PlaybackEngine.AUTO) == automatic && (automatic || next == engine)
                && player != null && player.getPlayerError() == null) return;
        restartEngine(selected, next, false);
    }

    private void restartEngine(int selection, int active, boolean fallback) {
        switching = true;
        Bundle state = new Bundle();
        savePlaybackState(state);
        releasePlayer();
        android.content.Intent intent = new android.content.Intent(this, PlayerActivity.class)
                .putExtra("url", mediaLink.url()).putExtra("title", title).putExtra("engine", selection)
                .putExtra("source_server", sourceServer).putExtra("source_path", sourcePath)
                .putExtra("active_engine", active).putExtra("fallback_notice", fallback)
                .putExtra("position", position)
                .putExtra("playback_state", state);
        startActivity(intent); finish();
    }

    private void showRecovery() {
        externalDialog = TvChoiceDialog.show(this, getString(R.string.playback_options),
                new String[]{getString(R.string.retry), getString(R.string.engine_media3), getString(R.string.engine_vlc),
                        getString(R.string.engine_vlc_software)}, index -> {
                    if (index == 0) { restartEngine(automatic ? PlaybackEngine.AUTO : engine,
                            automatic ? PlaybackEngine.MEDIA3 : engine, false); }
                    else switchEngine(index - 1);
                });
    }

    @Override protected void onStart() { super.onStart(); stopping = false; startPlayback(); }
    @Override protected void onStop() {
        stopping = true; consumedKeys.clear(); resetTouch(); clearLockHint();
        if (lockButton != null) updateLockButton();
        if (optionsMenu != null) optionsMenu.dismiss();
        if (externalDialog != null) externalDialog.dismiss();
        if (errorDialog != null) errorDialog.dismiss();
        releasePlayer(); cancelSeek();
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        savePlaybackState(out);
        super.onSaveInstanceState(out);
    }

    private void savePlaybackState(Bundle out) {
        commitSeek();
        out.putBoolean("automatic", automatic); out.putInt("active_engine", engine);
        out.putFloat("brightness", windowBrightness);
        out.putBoolean("locked", locked); out.putFloat("speed", speed);
        out.putLong("position", player == null ? position : player.getCurrentPosition());
        out.putBoolean("play", player == null ? play : player.getPlayWhenReady());
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_UP && consumedKeys.remove(key)) {
            if (key == KeyEvent.KEYCODE_BACK && !event.isCanceled()) handleBack();
            int direction = key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
            if (direction != 0 && input.seekKey(direction)) {
                if (event.isCanceled()) cancelSeek(); else commitSeek();
            }
            return true;
        }
        if (playerView == null || event.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event);
        if (key == KeyEvent.KEYCODE_BACK) { consumedKeys.add(key); return true; }
        boolean confirm = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER;
        boolean horizontal = key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        if (locked && (confirm || horizontal || vertical
                || key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || key == KeyEvent.KEYCODE_SPACE)) {
            showLockHint();
            consumedKeys.add(key); return true;
        }
        if (optionsMenu != null && optionsMenu.isShowing()) return super.dispatchKeyEvent(event);
        if (vertical && !input.navigate(controlsVisible)) {
            input.enterControls(); playerView.showController(); ratioButton.requestFocus();
            consumedKeys.add(key); return true;
        }
        if (!input.navigate(controlsVisible) && (confirm || horizontal) && player != null) {
            consumedKeys.add(key);
            if (confirm) {
                if (event.getRepeatCount() == 0) {
                    if (player.getPlayWhenReady()) player.pause();
                    else { if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0); player.play(); }
                    showFeedback(player.getPlayWhenReady() ? getString(R.string.play) : getString(R.string.pause));
                }
            } else if (player.isCurrentMediaItemSeekable()) {
                int direction = key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
                if (input.seek(player.getCurrentPosition(), player.getDuration(), direction,
                        event.getEventTime() - event.getDownTime(), event.getEventTime(), event.getRepeatCount() == 0)) {
                    showFeedback((direction < 0 ? getString(R.string.seek_back) : getString(R.string.seek_forward))
                            + "  ·  " + PlaybackPolicy.time(input.pendingSeek()));
                }
                playerView.removeCallbacks(idleSeek);
                playerView.postDelayed(idleSeek, PlaybackInput.SEEK_IDLE_MS);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void commitSeek() {
        if (playerView != null) playerView.removeCallbacks(idleSeek);
        long target = input.finishSeek();
        if (target >= 0 && player != null) player.seekTo(target);
    }

    private void cancelSeek() {
        if (playerView != null) playerView.removeCallbacks(idleSeek);
        input.cancelSeek();
    }

    @Override public void onBackPressed() { handleBack(); }

    private void handleBack() {
        if (playerView == null) { finish(); return; }
        switch (PlaybackInput.back(optionsMenu != null && optionsMenu.isShowing(), locked, controlsVisible)) {
            case CLOSE_MENU: optionsMenu.dismiss(); break;
            case LOCKED:
                showLockHint();
                break;
            case HIDE_CONTROLS:
                input.leaveControls(); playerView.hideController(); break;
            case EXIT: finish(); break;
        }
    }

    private void showFeedback(String label) {
        feedback.setText(label); feedback.setVisibility(View.VISIBLE);
        feedback.removeCallbacks(hideFeedback); feedback.postDelayed(hideFeedback, 800);
    }

    @Override protected void onDestroy() {
        resetTouch(); clearLockHint(); cancelSeek();
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        }
        if (levelHud != null) levelHud.removeCallbacks(hideLevel);
        if (feedback != null) feedback.removeCallbacks(hideFeedback);
        super.onDestroy();
    }
}
