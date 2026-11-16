package site.openlist.player;

import org.junit.Test;
import static org.junit.Assert.*;

public class MediaTypeTest {
    @Test public void supportedTypesShareBrowsingEngineDemuxAndMimeRules() {
        String[][] types = {{"mp4", "mp4"}, {"mkv", "mkv"}, {"m4v", "mp4"}, {"webm", "mkv"},
                {"mov", "mp4"}, {"avi", "avi"}, {"ts", "ts"}, {"m2ts", "ts"}, {"flv", "avformat"},
                {"wmv", "asf"}, {"m3u8", "avformat", "application/x-mpegURL"}, {"mpd", "avformat", "application/dash+xml"}};
        for (String[] type : types) for (String ext : new String[]{type[0], type[0].toUpperCase(java.util.Locale.ROOT)}) {
            String title = "电影.file." + ext;
            assertEquals(type[0], MediaType.extension(title));
            assertTrue(title, Policy.video(title));
            assertEquals(title, type.length == 2, PlaybackEngine.progressive(title));
            assertEquals(title, type[1], MediaType.demux(title));
            assertEquals(title, type.length == 3 ? type[2] : null, MediaType.mime(title));
        }
        for (String title : new String[]{null, "", "file", "file.m3u", "file.mp4.bak", "file.mp4?token=synthetic", "file.txt"}) {
            assertFalse(MediaType.video(title)); assertFalse(MediaType.progressive(title));
            assertNull(MediaType.mime(title)); assertEquals("avformat", MediaType.demux(title));
        }
    }
}
