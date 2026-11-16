package site.openlist.player;

import org.junit.Test;
import static org.junit.Assert.*;

public class DirectoryCacheTest {
    @Test public void pathAndPageAreIsolatedAndEntriesExpireAfterOneMinute() {
        DirectoryCache<String> cache = new DirectoryCache<>();
        cache.put("/a", 1, "first", 1000); cache.put("/a", 2, "second", 2000);
        assertEquals("first", cache.get("/a", 1, 60999));
        assertNull(cache.get("/a", 1, 61000));
        assertEquals("second", cache.get("/a", 2, 61000));
        assertNull(cache.get("/b", 2, 61000));
    }
    @Test public void leastRecentlyUsedPageIsEvictedAndRefreshInvalidatesAllPathPages() {
        DirectoryCache<String> cache = new DirectoryCache<>();
        for (int i = 0; i < 16; i++) cache.put("/a", i, "page" + i, 0);
        cache.get("/a", 0, 0); cache.put("/b", 1, "new", 0);
        assertNull(cache.get("/a", 1, 0)); assertEquals("page0", cache.get("/a", 0, 0));
        cache.invalidate("/a");
        for (int i = 0; i < 16; i++) assertNull(cache.get("/a", i, 0));
        assertEquals("new", cache.get("/b", 1, 0));
        cache.clear(); assertNull(cache.get("/b", 1, 0));
    }
}
