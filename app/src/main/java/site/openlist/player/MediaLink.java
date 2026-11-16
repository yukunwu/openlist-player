package site.openlist.player;

import java.io.IOException;

/** Shares a resolved URL and a bounded refresh budget across all requests for one file. */
final class MediaLink {
    interface Resolver { String resolve() throws Exception; }
    interface Clock { long now(); }
    private final Resolver resolver;
    private final Clock clock;
    private volatile String url;
    private long windowStart;
    private int attempts;

    MediaLink(String url, Resolver resolver, Clock clock) {
        this.url = url; this.resolver = resolver; this.clock = clock;
    }

    String url() { return url; }

    synchronized String refresh(String failedUrl, int status) throws IOException {
        if (!refreshable(status) || resolver == null) throw new HttpFailure(status);
        if (!url.equals(failedUrl)) return url;
        long now = clock.now();
        if (attempts == 0 || now - windowStart >= 60_000) { windowStart = now; attempts = 0; }
        if (attempts >= 2) throw new HttpFailure(status);
        attempts++;
        try {
            String replacement = resolver.resolve();
            if (!Policy.mediaUrl(replacement)) throw new IOException("Invalid refreshed media URL");
            if ("https".equalsIgnoreCase(java.net.URI.create(url).getScheme())
                    && !"https".equalsIgnoreCase(java.net.URI.create(replacement).getScheme()))
                throw new IOException("Unsafe refreshed media URL");
            url = replacement;
            return url;
        } catch (Exception error) {
            // API exception messages/causes may contain credentials or signed URLs.
            throw new IOException("Media link refresh failed");
        }
    }

    static boolean refreshable(int status) { return status == 401 || status == 403 || status == 410; }

    static final class HttpFailure extends IOException {
        final int status;
        HttpFailure(int status) { super("Media HTTP " + status); this.status = status; }
    }
}
