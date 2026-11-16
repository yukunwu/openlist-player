package site.openlist.player;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaLinkTest {
    @Test public void expiredUrlIsReplacedAndConcurrentFailuresReuseReplacement() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        MediaLink link = new MediaLink("https://old.test/file", () -> {
            calls.incrementAndGet(); return "https://new.test/file";
        }, () -> 0);
        assertEquals("https://new.test/file", link.refresh("https://old.test/file", 403));
        assertEquals("https://new.test/file", link.refresh("https://old.test/file", 403));
        assertEquals(1, calls.get());
    }

    @Test public void refreshBudgetResetsAfterOneMinuteNotAfterEverySuccessfulRequest() throws Exception {
        long[] time = {0}; AtomicInteger calls = new AtomicInteger();
        MediaLink link = new MediaLink("https://media.test/file", () -> {
            calls.incrementAndGet(); return "https://media.test/file";
        }, () -> time[0]);
        link.refresh(link.url(), 401); link.refresh(link.url(), 410);
        try { link.refresh(link.url(), 403); fail(); } catch (MediaLink.HttpFailure expected) { }
        assertEquals(2, calls.get());
        time[0] = 60_000;
        link.refresh(link.url(), 403); assertEquals(3, calls.get());
    }

    @Test public void failedResolverConsumesBudgetAndDoesNotLeakSecrets() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        MediaLink link = new MediaLink("https://media.test/file", () -> {
            if (calls.incrementAndGet() == 1) throw new IllegalArgumentException("secret-token");
            throw new IOException("secret-token");
        }, () -> 0);
        for (int i = 0; i < 3; i++) {
            try { link.refresh(link.url(), 403); fail(); }
            catch (IOException expected) {
                assertFalse(expected.toString().contains("secret-token")); assertNull(expected.getCause());
            }
        }
        assertEquals(2, calls.get());
    }

    @Test public void invalidOrDowngradedReplacementIsRejected() throws Exception {
        for (String replacement : new String[]{"file:///private", "http://media.test/file", "https://u:p@media.test/"}) {
            MediaLink link = new MediaLink("https://media.test/file", () -> replacement, () -> 0);
            try { link.refresh(link.url(), 403); fail(); } catch (IOException expected) { }
            assertEquals("https://media.test/file", link.url());
        }
    }

    @Test public void otherHttpFailuresAndUnrefreshableSourcesNeverCallResolver() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        MediaLink link = new MediaLink("https://media.test/file", () -> { calls.incrementAndGet(); return ""; }, () -> 0);
        for (int status : new int[]{404, 416, 429, 500, 503}) {
            try { link.refresh(link.url(), status); fail(); } catch (MediaLink.HttpFailure expected) { assertEquals(status, expected.status); }
        }
        assertEquals(0, calls.get());
        try { new MediaLink(link.url(), null, () -> 0).refresh(link.url(), 403); fail(); }
        catch (MediaLink.HttpFailure expected) { }
    }

    @Test public void onlyMediaFailuresSwitchEngines() {
        for (int code : new int[]{1000, 2000, 2001, 2004, 2005, 6000, 6006})
            assertFalse(PlaybackRecovery.engineFallback(code));
        for (int code : new int[]{3001, 3002, 4001, 4003, 4005, 5001})
            assertTrue(PlaybackRecovery.engineFallback(code));
    }

    @Test public void concurrentFailuresResolveOnceAndKeepUrlReadableDuringRefresh() throws Exception {
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch resume = new java.util.concurrent.CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        MediaLink link = new MediaLink("https://old.test/file", () -> {
            calls.incrementAndGet(); entered.countDown();
            if (!resume.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("Test timeout");
            return "https://new.test/file";
        }, () -> 0);
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<String> a = workers.submit(() -> link.refresh("https://old.test/file", 403));
            assertTrue(entered.await(3, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("https://old.test/file", link.url());
            java.util.concurrent.Future<String> b = workers.submit(() -> link.refresh("https://old.test/file", 403));
            resume.countDown();
            assertEquals("https://new.test/file", a.get(3, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("https://new.test/file", b.get(3, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, calls.get());
        } finally { resume.countDown(); workers.shutdownNow(); }
    }
}
