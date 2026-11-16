package site.openlist.player;

import java.util.LinkedHashMap;
import java.util.Map;

/** Main-thread-only, bounded directory snapshots; never persisted. */
final class DirectoryCache<T> {
    private static final long TTL_MS = 60000;
    private final Map<String, Snapshot<T>> pages = new LinkedHashMap<>(16, .75f, true);
    private static final class Snapshot<T> {
        final T value;
        final long time;
        Snapshot(T value, long time) { this.value = value; this.time = time; }
    }
    T get(String path, int page, long now) {
        String key = page + ":" + path;
        Snapshot<T> item = pages.get(key);
        if (item == null) return null;
        if (now - item.time >= TTL_MS) { pages.remove(key); return null; }
        return item.value;
    }
    void put(String path, int page, T value, long now) {
        pages.put(page + ":" + path, new Snapshot<>(value, now));
        while (pages.size() > 16) pages.remove(pages.keySet().iterator().next());
    }
    void invalidate(String path) {
        java.util.Iterator<String> keys = pages.keySet().iterator();
        while (keys.hasNext()) {
            String key = keys.next();
            if (key.substring(key.indexOf(':') + 1).equals(path)) keys.remove();
        }
    }
    void clear() { pages.clear(); }
}
