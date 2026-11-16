package site.openlist.player;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackEngineTest {
    @Test public void invalidPreferencesFallBackToAutomatic() {
        assertEquals(PlaybackEngine.AUTO, PlaybackEngine.valid(-1));
        assertEquals(PlaybackEngine.AUTO, PlaybackEngine.valid(4));
        assertEquals(PlaybackEngine.AUTO, PlaybackEngine.valid(3));
        assertEquals(0, PlaybackEngine.valid(0));
        assertEquals(1, PlaybackEngine.valid(1)); assertEquals(2, PlaybackEngine.valid(2));
    }
    @Test public void automaticStartsWithMedia3AndVisitsEachEngineOnlyOnce() {
        int active = PlaybackEngine.initial(PlaybackEngine.AUTO, "test.mkv");
        assertEquals(PlaybackEngine.MEDIA3, active);
        active = PlaybackEngine.next(active, "test.mkv");
        assertEquals(PlaybackEngine.VLC, active);
        active = PlaybackEngine.next(active, "test.mkv");
        assertEquals(PlaybackEngine.VLC_SOFTWARE, active);
        assertEquals(-1, PlaybackEngine.next(active, "test.mkv"));
        assertEquals(-1, PlaybackEngine.next(-1, "test.mkv"));
        assertEquals(-1, PlaybackEngine.next(PlaybackEngine.AUTO, "test.mkv"));
    }
    @Test public void manualSelectionStartsWithRequestedEngine() {
        for (int selected = 0; selected <= 2; selected++)
            assertEquals(selected, PlaybackEngine.initial(selected, "test.mkv"));
        assertEquals(PlaybackEngine.MEDIA3, PlaybackEngine.initial(-100, "test.mkv"));
    }
    @Test public void playlistsNeverFallBackToVlc() {
        for (String title : new String[]{"test.m3u8", "test.mpd", "test.m3u", "test", null}) {
            assertEquals(PlaybackEngine.MEDIA3, PlaybackEngine.initial(PlaybackEngine.AUTO, title));
            assertEquals(-1, PlaybackEngine.next(PlaybackEngine.MEDIA3, title));
            assertEquals(-1, PlaybackEngine.next(PlaybackEngine.VLC, title));
        }
    }
    @Test public void onlyProgressiveFilesEnterVlc() {
        for (String name : new String[]{"test.mkv", "TEST.MP4", "test.webm", "test.ts", "test.avi"})
            assertEquals(PlaybackEngine.VLC, PlaybackEngine.forFile(PlaybackEngine.VLC, name));
        for (String name : new String[]{"test.m3u8", "test.mpd", "test.m3u", "test", null})
            assertEquals(PlaybackEngine.MEDIA3, PlaybackEngine.forFile(PlaybackEngine.VLC, name));
    }
    @Test public void demuxerIsRestrictedToFileContainer() {
        assertEquals("mkv", MediaType.demux("test.MKV")); assertEquals("mp4", MediaType.demux("test.mp4"));
        assertEquals("ts", MediaType.demux("test.m2ts")); assertEquals("avi", MediaType.demux("test.avi"));
    }
    @Test public void automaticUsesRememberedEngineButPreservesFallbackOrder() {
        assertEquals(PlaybackEngine.VLC, PlaybackEngine.initial(PlaybackEngine.AUTO, "Movie.MKV", PlaybackEngine.VLC));
        assertEquals(PlaybackEngine.VLC_SOFTWARE, PlaybackEngine.next(PlaybackEngine.VLC, "Movie.MKV"));
        assertEquals(-1, PlaybackEngine.next(PlaybackEngine.VLC_SOFTWARE, "Movie.MKV"));
        assertEquals(PlaybackEngine.VLC_SOFTWARE, PlaybackEngine.initial(PlaybackEngine.AUTO, "a.mp4", PlaybackEngine.VLC_SOFTWARE));
        assertEquals(PlaybackEngine.MEDIA3, PlaybackEngine.initial(PlaybackEngine.AUTO, "a.m3u8", PlaybackEngine.VLC));
        assertEquals(PlaybackEngine.MEDIA3, PlaybackEngine.initial(PlaybackEngine.AUTO, "a.mkv", -1));
        assertEquals(PlaybackEngine.MEDIA3, PlaybackEngine.initial(PlaybackEngine.AUTO, "a.mkv", PlaybackEngine.AUTO));
        assertEquals(PlaybackEngine.MEDIA3, PlaybackEngine.initial(PlaybackEngine.MEDIA3, "a.mkv", PlaybackEngine.VLC));
    }
}
