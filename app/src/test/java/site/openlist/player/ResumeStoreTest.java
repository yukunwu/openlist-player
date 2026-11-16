package site.openlist.player;

import org.junit.Test;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class ResumeStoreTest {
    @Test public void identityIsOnlyAStableHashOfServerAndSourcePath() {
        String key = ResumeStore.key("https://library.example", "/movies/a.mkv");
        assertTrue(key.matches("[0-9a-f]{64}"));
        assertEquals(key, ResumeStore.key("https://library.example", "/movies/a.mkv"));
        assertNotEquals(key, ResumeStore.key("https://other.example", "/movies/a.mkv"));
        assertNotEquals(key, ResumeStore.key("https://library.example", "/movies/b.mkv"));
        assertNull(ResumeStore.key(null, "/a")); assertNull(ResumeStore.key("https://library.example", null));
        assertNull(ResumeStore.key("https://library.example", "https://media.example/synthetic"));
    }
    @Test public void completionClearsOnlyAboveNinetyFivePercentOrEnded() {
        Map<String, String> records = new HashMap<>();
        ResumeStore.update(records, "a", 95000, 100000, false, 1);
        assertEquals(95000, ResumeStore.record(records.get("a"))[0]);
        ResumeStore.update(records, "a", 95001, 100000, false, 2); assertFalse(records.containsKey("a"));
        ResumeStore.update(records, "b", 20000, -1, false, 3);
        assertEquals(0, ResumeStore.record(records.get("b"))[1]);
        ResumeStore.update(records, "b", 20000, -1, true, 4); assertTrue(records.isEmpty());
        ResumeStore.update(records, "c", 20000, 100000, false, 5);
        ResumeStore.update(records, "c", 96000, -1, false, 6); assertTrue(records.isEmpty());
        ResumeStore.update(records, "d", 20000, 100000, false, 7);
        ResumeStore.update(records, "d", 0, 100000, false, 8); assertTrue(records.isEmpty());
    }
    @Test public void latestTwoHundredSurviveWithNumericValuesOnly() {
        Map<String, String> records = new HashMap<>();
        for (int i = 0; i < 200; i++) ResumeStore.update(records, "file" + i, 20000, 60000, false, i);
        ResumeStore.update(records, "file0", 25000, -1, false, 0);
        ResumeStore.update(records, "file200", 20000, 60000, false, 0);
        assertEquals(200, records.size()); assertTrue(records.containsKey("file0")); assertFalse(records.containsKey("file1"));
        assertEquals(60000, ResumeStore.record(records.get("file0"))[1]);
        for (String value : records.values()) assertTrue(value.matches("[0-9]+,[0-9]+,[0-9]+"));
        assertArrayEquals(new long[]{0, 0, 0}, ResumeStore.record("broken"));
    }
}
