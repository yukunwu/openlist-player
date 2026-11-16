package site.openlist.player;

import android.content.Context;
import android.media.AudioManager;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceView;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.SimpleBasePlayer;
import androidx.media3.common.VideoSize;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

/** LibVLC transport exposed as a Media3 Player so existing TV controls remain shared. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class VlcPlayer extends SimpleBasePlayer {
    private final Context context;
    private final LibVLC library;
    private final MediaPlayer nativePlayer;
    private final LoopbackMediaServer server;
    private final boolean software;
    private final String title;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AudioManager audio;
    private boolean ready, ended, released, wanted, prepared, ducked, resumeOnFocus;
    private boolean seekable, bufferFull;
    private static final long NETWORK_CACHE_MS = 1000;
    private int state = Player.STATE_IDLE;
    private long pendingPosition;
    private PlaybackParameters parameters = PlaybackParameters.DEFAULT;
    private PlaybackException error;
    private VideoSize videoSize = VideoSize.UNKNOWN;
    private boolean renderedFrame;
    private MediaItem item = MediaItem.EMPTY;
    private Format videoFormat, audioFormat;
    private SurfaceView videoSurface;
    private int videoMode;
    private final android.view.View.OnLayoutChangeListener surfaceLayout = (view, left, top, right, bottom, ol, ot, or, ob) -> {
        resizeSurface(right - left, bottom - top);
    };
    private void resizeSurface(int width, int height) {
        if (!released && width > 0 && height > 0) {
            nativePlayer.getVLCVout().setWindowSize(width, height);
            applyVideoMode();
        }
    }

    void setVideoMode(int mode) {
        videoMode = VideoPresentation.validMode(mode);
        applyVideoMode();
    }

    private void applyVideoMode() {
        if (released) return;
        int width = videoSurface == null ? 0 : videoSurface.getWidth();
        int height = videoSurface == null ? 0 : videoSurface.getHeight();
        String aspect = VideoPresentation.vlcAspect(videoMode, width, height);
        // Resizing the Android surface alone leaves VLC's own aspect-fit letterboxing active.
        if (!android.text.TextUtils.equals(nativePlayer.getAspectRatio(), aspect)) nativePlayer.setAspectRatio(aspect);
        nativePlayer.setScale(0);
    }

    String videoAspect() { return nativePlayer.getAspectRatio(); }
    private final AudioManager.OnAudioFocusChangeListener focus = this::onFocus;
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                resumeOnFocus = false; setPlayWhenReady(false);
            }
        }
    };

    VlcPlayer(Context context, MediaLink link, String title, boolean software) throws IOException {
        super(Looper.getMainLooper());
        this.context = context.getApplicationContext(); this.title = title; this.software = software;
        audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        server = new LoopbackMediaServer(MediaHttpDataSource.loopbackFactory(link));
        LibVLC created = null;
        MediaPlayer player = null;
        try {
            created = new LibVLC(context, new ArrayList<>(Arrays.asList("--quiet", "--no-video-title-show",
                    "--no-sub-autodetect-file", "--no-auto-preparse", "--no-osd")));
            player = new MediaPlayer(created);
            library = created; nativePlayer = player;
            nativePlayer.setEventListener(this::event);
            androidx.core.content.ContextCompat.registerReceiver(this.context, noisy,
                    new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        } catch (RuntimeException | LinkageError failure) {
            if (player != null) player.release();
            if (created != null) created.release();
            server.close(); throw failure;
        }
    }

    private void event(MediaPlayer.Event event) {
        if (released) return;
        switch (event.type) {
            case MediaPlayer.Event.Playing:
                ready = true; state = Player.STATE_READY;
                applyVideoMode();
                if (pendingPosition > 0 && nativePlayer.isSeekable()) {
                    nativePlayer.setTime(pendingPosition); pendingPosition = 0;
                }
                nativePlayer.setRate(parameters.speed);
                if (!wanted) nativePlayer.pause();
                updateFormats(); break;
            case MediaPlayer.Event.Buffering:
                bufferFull = event.getBuffering() >= 100;
                state = event.getBuffering() < 100 ? Player.STATE_BUFFERING : (ready ? Player.STATE_READY : Player.STATE_BUFFERING);
                break;
            case MediaPlayer.Event.EndReached: ended = true; state = Player.STATE_ENDED; break;
            case MediaPlayer.Event.EncounteredError:
                state = Player.STATE_IDLE;
                IOException transport = server.lastFailure();
                error = new PlaybackException("LibVLC playback failed", null, transport == null
                        ? PlaybackException.ERROR_CODE_DECODING_FAILED : PlaybackException.ERROR_CODE_IO_UNSPECIFIED);
                break;
            case MediaPlayer.Event.SeekableChanged:
                seekable = event.getSeekable();
                if (seekable && pendingPosition > 0) { nativePlayer.setTime(pendingPosition); pendingPosition = 0; }
                break;
            case MediaPlayer.Event.ESAdded:
            case MediaPlayer.Event.ESSelected: updateFormats(); break;
            case MediaPlayer.Event.Vout: if (event.getVoutCount() > 0) renderedFrame = true; break;
            default: break;
        }
        invalidateState();
    }

    private void updateFormats() {
        IMedia media = nativePlayer.getMedia();
        if (media == null) return;
        try {
            videoFormat = null; audioFormat = null;
            int selectedVideo = nativePlayer.getVideoTrack();
            for (int i = 0; i < media.getTrackCount(); i++) {
                IMedia.Track track = media.getTrack(i);
                if (track instanceof IMedia.VideoTrack && track.id == selectedVideo) {
                    IMedia.VideoTrack video = (IMedia.VideoTrack) track;
                    float fps = video.frameRateDen == 0 ? -1 : (float) video.frameRateNum / video.frameRateDen;
                    videoFormat = new Format.Builder().setWidth(video.width).setHeight(video.height)
                            .setFrameRate(fps).setSampleMimeType("video/" + video.codec).build();
                } else if (track instanceof IMedia.AudioTrack && track.id == nativePlayer.getAudioTrack()) {
                    IMedia.AudioTrack sound = (IMedia.AudioTrack) track;
                    audioFormat = new Format.Builder().setChannelCount(sound.channels).setSampleMimeType("audio/" + sound.codec).build();
                }
            }
        } finally { media.release(); }
    }

    Format videoFormat() { return videoFormat; }
    Format audioFormat() { return audioFormat; }

    @Override protected State getState() {
        long duration = released ? 0 : Math.max(0, nativePlayer.getLength());
        long position = released ? 0 : contentPosition();
        MediaItemData data = new MediaItemData.Builder("vlc").setMediaItem(item).setIsSeekable(seekable)
                .setDurationUs(duration > 0 ? duration * 1000 : C.TIME_UNSET).build();
        State result = new State.Builder().setAvailableCommands(new Player.Commands.Builder().addAll(
                        COMMAND_PLAY_PAUSE, COMMAND_PREPARE, COMMAND_STOP, COMMAND_RELEASE,
                        COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD,
                        COMMAND_SET_SPEED_AND_PITCH, COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE,
                        COMMAND_GET_METADATA, COMMAND_SET_VIDEO_SURFACE, COMMAND_GET_VOLUME,
                        COMMAND_GET_AUDIO_ATTRIBUTES).build())
                .setPlaylist(Collections.singletonList(data)).setCurrentMediaItemIndex(0)
                .setContentPositionMs(() -> released ? position : contentPosition())
                .setContentBufferedPositionMs(() -> released ? position : PlaybackPolicy.bufferedPosition(
                        contentPosition(), Math.max(0, nativePlayer.getLength()), bufferFull, NETWORK_CACHE_MS))
                .setPlayWhenReady(wanted, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(state).setPlayerError(error).setVideoSize(videoSize).setNewlyRenderedFirstFrame(renderedFrame)
                .setPlaybackParameters(parameters).build();
        renderedFrame = false;
        return result;
    }

    private long contentPosition() {
        return pendingPosition > 0 ? pendingPosition : Math.max(0, nativePlayer.getTime());
    }

    void setItem(MediaItem item, long position, float speed) {
        this.item = item; pendingPosition = position; parameters = new PlaybackParameters(speed); invalidateState();
    }

    @Override protected ListenableFuture<?> handlePrepare() {
        if (!prepared) {
            Media media = new Media(library, android.net.Uri.parse(server.url()));
            try {
                media.setHWDecoderEnabled(!software, false);
                media.addOption(":demux=" + MediaType.demux(title));
                if (MediaType.extension(title).equals("flv")) media.addOption(":avformat-format=flv");
                media.addOption(":network-caching=" + NETWORK_CACHE_MS);
                media.addOption(":no-video-title-show");
                media.addOption(":no-mkv-preload-local-dir");
                media.addOption(":no-mkv-use-ordered-chapters");
                nativePlayer.setMedia(media);
            } finally { media.release(); }
            prepared = true;
        }
        state = Player.STATE_BUFFERING; bufferFull = false; error = null; ended = false; renderedFrame = false;
        if (wanted) nativePlayer.play();
        return Futures.immediateVoidFuture();
    }

    @Override protected ListenableFuture<?> handleSetPlayWhenReady(boolean play) {
        resumeOnFocus = false;
        wanted = play && requestFocus();
        if (prepared) {
            if (wanted) { if (ended) { nativePlayer.stop(); ended = false; } nativePlayer.play(); }
            else nativePlayer.pause();
        }
        if (!wanted && audio != null) audio.abandonAudioFocus(focus);
        return Futures.immediateVoidFuture();
    }

    private boolean requestFocus() {
        return audio == null || audio.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }
    private void onFocus(int change) {
        handler.post(() -> {
            if (released) return;
            if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                ducked = true; nativePlayer.setVolume(20);
            } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                if (ducked) { ducked = false; nativePlayer.setVolume(100); }
                if (resumeOnFocus) { resumeOnFocus = false; wanted = true; if (prepared) nativePlayer.play(); }
            } else {
                resumeOnFocus = wanted && change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
                wanted = false; if (prepared) nativePlayer.pause();
                if (change == AudioManager.AUDIOFOCUS_LOSS && audio != null) audio.abandonAudioFocus(focus);
            }
            invalidateState();
        });
    }

    @Override protected ListenableFuture<?> handleSeek(int index, long position, int command) {
        bufferFull = false;
        pendingPosition = Math.max(0, position == C.TIME_UNSET ? 0 : position);
        if (prepared && seekable) { nativePlayer.setTime(pendingPosition); pendingPosition = 0; }
        return Futures.immediateVoidFuture();
    }
    @Override protected ListenableFuture<?> handleSetPlaybackParameters(PlaybackParameters value) {
        parameters = value; if (prepared) nativePlayer.setRate(value.speed); return Futures.immediateVoidFuture();
    }
    @Override protected ListenableFuture<?> handleStop() {
        wanted = false; bufferFull = false; nativePlayer.stop(); state = Player.STATE_IDLE;
        if (audio != null) audio.abandonAudioFocus(focus);
        return Futures.immediateVoidFuture();
    }
    @Override protected ListenableFuture<?> handleSetVideoOutput(Object output) {
        if (videoSurface != null) videoSurface.removeOnLayoutChangeListener(surfaceLayout);
        nativePlayer.getVLCVout().detachViews();
        if (output instanceof SurfaceView) {
            SurfaceView surface = (SurfaceView) output;
            videoSurface = surface;
            surface.addOnLayoutChangeListener(surfaceLayout);
            nativePlayer.getVLCVout().setVideoView(surface);
            nativePlayer.getVLCVout().setWindowSize(Math.max(1, surface.getWidth()), Math.max(1, surface.getHeight()));
            applyVideoMode();
            nativePlayer.getVLCVout().attachViews((vout, width, height, visibleWidth, visibleHeight, sarNum, sarDen) -> {
                if (released) return;
                if (width > 0 && height > 0) surface.getHolder().setFixedSize(width, height);
                videoSize = new VideoSize(visibleWidth, visibleHeight, 0, sarDen == 0 ? 1 : (float) sarNum / sarDen);
                renderedFrame = true;
                invalidateState();
            });
        }
        return Futures.immediateVoidFuture();
    }
    @Override protected ListenableFuture<?> handleClearVideoOutput(Object output) {
        if (videoSurface != null) videoSurface.removeOnLayoutChangeListener(surfaceLayout);
        videoSurface = null;
        nativePlayer.getVLCVout().detachViews(); return Futures.immediateVoidFuture();
    }
    @Override protected ListenableFuture<?> handleRelease() {
        released = true; wanted = false; state = Player.STATE_IDLE;
        handler.removeCallbacksAndMessages(null);
        context.unregisterReceiver(noisy);
        if (audio != null) audio.abandonAudioFocus(focus);
        nativePlayer.setEventListener(null);
        if (videoSurface != null) videoSurface.removeOnLayoutChangeListener(surfaceLayout);
        nativePlayer.getVLCVout().detachViews();
        server.close(); nativePlayer.stop(); nativePlayer.release(); library.release();
        return Futures.immediateVoidFuture();
    }

    MediaPlayer.TrackDescription[] audioTracks() { return nativePlayer.getAudioTracks(); }
    MediaPlayer.TrackDescription[] subtitles() { return nativePlayer.getSpuTracks(); }
    void selectAudio(int id) { nativePlayer.setAudioTrack(id); }
    void selectSubtitle(int id) { nativePlayer.setSpuTrack(id); }
}
