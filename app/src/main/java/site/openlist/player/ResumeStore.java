package site.openlist.player;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;

/** Only SHA-256 identities and numeric playback history enter this private preference file. */
final class ResumeStore {
    private final SharedPreferences preferences;
    ResumeStore(Context context) { preferences = context.getSharedPreferences("resume", Context.MODE_PRIVATE); }

    static String key(String server, String path) {
        if (server == null || path == null || !path.startsWith("/")) return null;
        try {
            String identity = server.length() + ":" + server + path;
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte b : hash) result.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            return result.toString();
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    static long[] record(String value) {
        try {
            String[] parts = value.split(",");
            if (parts.length == 3) {
                long position = Long.parseLong(parts[0]), duration = Long.parseLong(parts[1]), time = Long.parseLong(parts[2]);
                if (position >= 0 && duration >= 0 && time >= 0) return new long[]{position, duration, time};
            }
        } catch (RuntimeException ignored) { }
        return new long[]{0, 0, 0};
    }

    long position(String server, String path) {
        String key = key(server, path);
        return key == null ? 0 : record(preferences.getString(key, ""))[0];
    }
    void save(String server, String path, long position, long duration, boolean ended) {
        String key = key(server, path);
        if (key == null) return;
        Map<String, String> records = new HashMap<>();
        for (Map.Entry<String, ?> item : preferences.getAll().entrySet())
            if (item.getValue() instanceof String) records.put(item.getKey(), (String) item.getValue());
        update(records, key, position, duration, ended, System.currentTimeMillis());
        SharedPreferences.Editor editor = preferences.edit().clear();
        for (Map.Entry<String, String> item : records.entrySet()) editor.putString(item.getKey(), item.getValue());
        editor.apply();
    }
    static void update(Map<String, String> records, String key, long position, long duration, boolean ended, long now) {
        if (duration <= 0) duration = record(records.get(key))[1];
        if (ended || position <= 0 || duration > 0 && position > duration * .95) { records.remove(key); return; }
        long latest = now;
        for (String value : records.values()) latest = Math.max(latest, record(value)[2] + 1);
        records.put(key, position + "," + Math.max(0, duration) + "," + latest);
        while (records.size() > 200) {
            String oldest = null; long time = Long.MAX_VALUE;
            for (Map.Entry<String, String> item : records.entrySet()) {
                long stamp = record(item.getValue())[2];
                if (oldest == null || stamp < time) { oldest = item.getKey(); time = stamp; }
            }
            records.remove(oldest);
        }
    }
}
