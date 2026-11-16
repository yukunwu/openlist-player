package site.openlist.player;

/** Pure navigation policy shared by legacy Back and Android's gesture-back callback. */
final class PlaybackInput {
    enum Back { CLOSE_MENU, LOCKED, HIDE_CONTROLS, EXIT }
    private boolean navigating;
    static final long SEEK_IDLE_MS = 300;
    private long pendingSeek = -1, lastSeek = -1, lastEvent;
    private int seekDirection;

    boolean seek(long position, long duration, int direction, long heldMs, long now, boolean first) {
        boolean throttled = !first && direction == seekDirection && lastSeek >= 0 && now - lastSeek < 180;
        lastEvent = now;
        if (throttled) return false;
        pendingSeek = PlaybackPolicy.seekTarget(pendingSeek >= 0 ? pendingSeek : position, duration,
                direction * PlaybackPolicy.seekStep(heldMs));
        lastSeek = now; seekDirection = direction;
        return true;
    }
    long pendingSeek() { return pendingSeek; }
    long finishSeek() { long target = pendingSeek; pendingSeek = -1; return target; }
    boolean seekKey(int direction) { return pendingSeek >= 0 && seekDirection == direction; }
    boolean seekIdle(long now) { return pendingSeek >= 0 && now - lastEvent >= SEEK_IDLE_MS; }
    void cancelSeek() { pendingSeek = -1; lastSeek = -1; lastEvent = 0; seekDirection = 0; }

    void enterControls() { navigating = true; }
    void leaveControls() { navigating = false; }
    boolean navigate(boolean controlsVisible) { return navigating && controlsVisible; }

    static Back back(boolean menu, boolean locked, boolean controlsVisible) {
        if (menu) return Back.CLOSE_MENU;
        if (locked) return Back.LOCKED;
        return controlsVisible ? Back.HIDE_CONTROLS : Back.EXIT;
    }
}
