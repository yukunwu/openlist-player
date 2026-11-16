package site.openlist.player;

final class PlaybackPolicy {
    static final float[] SPEEDS = {.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
    static final String[] SPEED_LABELS = {"0.5×", "0.75×", "1×", "1.25×", "1.5×", "1.75×", "2×"};

    static long seekTarget(long position, long duration, long delta) {
        long target = Math.max(0, position + delta);
        return duration > 0 ? Math.min(duration, target) : target;
    }

    static long seekStep(long heldMs) { return heldMs >= 5000 ? 60000 : heldMs >= 2000 ? 30000 : 10000; }

    static String time(long position) {
        return time(position, false);
    }

    static String time(long position, boolean hours) {
        long seconds = Math.max(0, position) / 1000;
        return hours || seconds >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    static long bufferedPosition(long position, long duration, boolean full, long window) {
        return seekTarget(position, duration, full ? window : 0);
    }

    static int speedIndex(float speed) {
        for (int i = 0; i < SPEEDS.length; i++) if (Math.abs(speed - SPEEDS[i]) < .01f) return i;
        return 2;
    }
}
