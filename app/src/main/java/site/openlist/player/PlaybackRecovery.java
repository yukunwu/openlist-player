package site.openlist.player;

final class PlaybackRecovery {
    private PlaybackRecovery() { }

    static boolean engineFallback(int code) {
        // Media3: 3xxx demux/parsing, 4xxx decoder, 5xxx audio renderer.
        // Network (2xxx), DRM (6xxx) and unknown failures must not churn engines.
        return code >= 3000 && code < 6000;
    }
}
