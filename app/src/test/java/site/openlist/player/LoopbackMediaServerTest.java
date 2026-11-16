package site.openlist.player;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class LoopbackMediaServerTest {
    @Test public void bridgeExposesOnlyUpstreamFailureAndClearsItOnRecovery() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (LoopbackMediaServer server = new LoopbackMediaServer(position -> {
            if (calls.incrementAndGet() == 1) throw new IOException("Synthetic upstream failure");
            return new LoopbackMediaServer.Source() {
                public long length() { return 1; }
                public int read(byte[] buffer, int length) { buffer[0] = 65; return 1; }
                public void close() { }
            };
        })) {
            request(server.url(), "GET", null, null, "");
            assertNotNull(server.lastFailure());
            assertTrue(request(server.url(), "GET", null, null, "").endsWith("A"));
            assertNull(server.lastFailure());
            request(server.url(), "POST", null, null, "");
            assertNull(server.lastFailure());
        }
    }
    private final byte[] media = "synthetic-media-bytes".getBytes(StandardCharsets.US_ASCII);

    private LoopbackMediaServer server(AtomicInteger opened) throws IOException {
        return new LoopbackMediaServer(position -> {
            opened.incrementAndGet();
            if (position > media.length) throw new IOException("Past end");
            ByteArrayInputStream input = new ByteArrayInputStream(media, (int) position, media.length - (int) position);
            return new LoopbackMediaServer.Source() {
                public long length() { return media.length - position; }
                public int read(byte[] out, int length) { return input.read(out, 0, length); }
                public void close() { }
            };
        });
    }

    private String request(String url, String method, String path, String host, String extra) throws IOException {
        URI uri = URI.create(url);
        try (Socket client = new Socket("127.0.0.1", uri.getPort())) {
            client.setSoTimeout(3000);
            String query = method + " " + (path == null ? uri.getPath() : path) + " HTTP/1.1\r\nHost: "
                    + (host == null ? uri.getAuthority() : host) + "\r\n" + extra + "\r\n";
            client.getOutputStream().write(query.getBytes(StandardCharsets.US_ASCII));
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024]; int n;
            while ((n = client.getInputStream().read(buffer)) >= 0) response.write(buffer, 0, n);
            return response.toString("US-ASCII");
        }
    }

    @Test public void fullAndPartialReadsPreserveBytesAndTotal() throws Exception {
        try (LoopbackMediaServer server = server(new AtomicInteger())) {
            String full = request(server.url(), "GET", null, null, "");
            assertTrue(full.startsWith("HTTP/1.1 200")); assertTrue(full.endsWith("synthetic-media-bytes"));
            String partial = request(server.url(), "GET", null, null, "Range: bytes=10-14\r\n");
            assertTrue(partial.startsWith("HTTP/1.1 206"));
            assertTrue(partial.contains("Content-Range: bytes 10-14/21\r\n"));
            assertTrue(partial.endsWith("media"));
            String open = request(server.url(), "GET", null, null, "Range: bytes=16-\r\n");
            assertTrue(open.endsWith("bytes"));
        }
    }

    @Test public void rejectsUntrustedRequestsBeforeOpeningUpstream() throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (LoopbackMediaServer server = server(opened)) {
            assertTrue(request(server.url(), "GET", "/unknown", null, "").contains("404 Not Found"));
            assertTrue(request(server.url(), "GET", null, "evil.example", "").contains("403 Forbidden"));
            assertTrue(request(server.url(), "POST", null, null, "").contains("404 Not Found"));
            assertTrue(request(server.url(), "GET", null, null, "Origin: https://evil.example\r\n").contains("403 Forbidden"));
            for (String range : new String[]{"bytes=-10", "bytes=5-2", "bytes=0-1,3-4"})
                assertTrue(request(server.url(), "GET", null, null, "Range: " + range + "\r\n").contains("416"));
            assertEquals(0, opened.get());
        }
    }

    @Test public void headHasNoBodyAndCloseStopsListening() throws Exception {
        AtomicInteger opened = new AtomicInteger();
        LoopbackMediaServer server = server(opened);
        String url = server.url();
        String head = request(url, "HEAD", null, null, "");
        assertTrue(head.contains("Content-Length: 21\r\n")); assertTrue(head.endsWith("\r\n\r\n"));
        String partial = request(url, "HEAD", null, null, "Range: bytes=10-14\r\n");
        assertTrue(partial.contains("Content-Length: 5\r\n"));
        assertTrue(partial.contains("Content-Range: bytes 10-14/21\r\n"));
        assertTrue(partial.endsWith("\r\n\r\n"));
        assertTrue(request(url, "HEAD", null, null, "Range: bytes=21-\r\n").contains("416"));
        assertTrue(request(url, "HEAD", null, null, "Range: bytes=99-\r\n").contains("416"));
        assertTrue(request(url, "HEAD", null, "evil.example", "").contains("403"));
        assertTrue(request(url, "HEAD", null, null, "Origin: https://evil.example\r\n").contains("403"));
        assertEquals(1, opened.get());
        server.close();
        try { request(url, "GET", null, null, ""); fail("Closed endpoint still accepted a client"); }
        catch (IOException expected) { }
    }

    @Test public void partialGetPrimesTotalLengthForSubsequentHead() throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (LoopbackMediaServer server = server(opened)) {
            assertTrue(request(server.url(), "GET", null, null, "Range: bytes=10-14\r\n").endsWith("media"));
            String head = request(server.url(), "HEAD", null, null, "");
            assertTrue(head.contains("Content-Length: 21\r\n"));
            assertEquals(1, opened.get());
        }
    }

    @Test public void unknownLengthAndFailedOpensDoNotPrimeHeadCache() throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (LoopbackMediaServer server = new LoopbackMediaServer(position -> {
            if (opened.incrementAndGet() == 1) throw new IOException("Synthetic failure");
            return new LoopbackMediaServer.Source() {
                public long length() { return -1; }
                public int read(byte[] buffer, int length) { return -1; }
                public void close() { }
            };
        })) {
            request(server.url(), "HEAD", null, null, "");
            assertTrue(request(server.url(), "HEAD", null, null, "").startsWith("HTTP/1.1 200"));
            assertTrue(request(server.url(), "HEAD", null, null, "").startsWith("HTTP/1.1 200"));
            assertEquals(3, opened.get());
        }
    }

    @Test public void duplicateAndOversizedHeadersCannotOpenUpstream() throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (LoopbackMediaServer server = server(opened)) {
            for (String headers : new String[]{"Host: evil.example\r\n", "Range: bytes=0-1\r\nRange: bytes=2-3\r\n",
                    "X-Large: " + new String(new char[8192]).replace('\0', 'a') + "\r\n"}) {
                try { request(server.url(), "GET", null, null, headers); } catch (IOException ignored) { }
            }
            assertEquals(0, opened.get());
        }
    }

    @Test public void capabilityChangesForEachPlayback() throws Exception {
        try (LoopbackMediaServer one = server(new AtomicInteger()); LoopbackMediaServer two = server(new AtomicInteger())) {
            assertNotEquals(URI.create(one.url()).getPath(), URI.create(two.url()).getPath());
            assertEquals("127.0.0.1", URI.create(one.url()).getHost());
        }
    }

    @Test public void closeInterruptsActiveSource() throws Exception {
        java.util.concurrent.CountDownLatch reading = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch stopped = new java.util.concurrent.CountDownLatch(1);
        LoopbackMediaServer server = new LoopbackMediaServer(position -> new LoopbackMediaServer.Source() {
            public long length() { return 10; }
            public int read(byte[] out, int size) throws IOException {
                reading.countDown();
                try { if (!stopped.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("Not closed"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                return -1;
            }
            public void close() { stopped.countDown(); }
        });
        Thread request = new Thread(() -> {
            try { request(server.url(), "GET", null, null, ""); } catch (IOException ignored) { }
        });
        request.start();
        try {
            assertTrue(reading.await(2, java.util.concurrent.TimeUnit.SECONDS));
            server.close();
            assertTrue(stopped.await(1, java.util.concurrent.TimeUnit.SECONDS));
            request.join(2000); assertFalse(request.isAlive());
        } finally { server.close(); }
    }
}
