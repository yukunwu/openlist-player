package site.openlist.player;

import java.io.ByteArrayOutputStream;
import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** One transient, random-capability media endpoint, never a general-purpose URL proxy. */
final class LoopbackMediaServer implements Closeable {
    interface Source extends Closeable {
        long length();
        int read(byte[] buffer, int length) throws IOException;
    }
    interface Factory { Source open(long position) throws IOException; }
    private final Factory factory;
    private final ServerSocket listener;
    private final String path;
    private final Set<Socket> clients = new HashSet<>();
    private final Set<Source> sources = new HashSet<>();
    private final ExecutorService workers = Executors.newFixedThreadPool(3);
    private final ScheduledExecutorService deadline = Executors.newSingleThreadScheduledExecutor();
    private volatile boolean closed;
    private volatile IOException lastFailure;
    private volatile long totalLength = -1;
    IOException lastFailure() { return lastFailure; }

    LoopbackMediaServer(Factory factory) throws IOException {
        this.factory = position -> {
            try {
                Source source = factory.open(position);
                lastFailure = null;
                return new Source() {
                    public long length() { return source.length(); }
                    public int read(byte[] buffer, int length) throws IOException {
                        try { return source.read(buffer, length); }
                        catch (IOException failure) { lastFailure = failure; throw failure; }
                    }
                    public void close() throws IOException { source.close(); }
                };
            } catch (IOException failure) { lastFailure = failure; throw failure; }
        };
        byte[] token = new byte[24]; new SecureRandom().nextBytes(token);
        StringBuilder key = new StringBuilder();
        for (byte b : token) key.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        path = "/" + key + "/media";
        listener = new ServerSocket(0, 3, InetAddress.getByName("127.0.0.1"));
        Thread accept = new Thread(this::accept, "vlc-loopback"); accept.setDaemon(true); accept.start();
    }

    String url() { return "http://127.0.0.1:" + listener.getLocalPort() + path; }

    private void accept() {
        while (!closed) {
            try {
                Socket client = listener.accept();
                synchronized (clients) {
                    if (closed || clients.size() >= 3) { client.close(); continue; }
                    clients.add(client);
                }
                workers.execute(() -> serve(client));
            } catch (IOException | java.util.concurrent.RejectedExecutionException ignored) {
                if (closed) return;
            }
        }
    }

    private void serve(Socket client) {
        java.util.concurrent.ScheduledFuture<?> headerDeadline = null;
        try (Socket socket = client) {
            socket.setSoTimeout(5000);
            headerDeadline = deadline.schedule(() -> closeQuietly(socket), 5, TimeUnit.SECONDS);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            String request = line(in);
            String[] parts = request.split(" ");
            boolean validRequest = parts.length == 3 && (parts[0].equals("GET") || parts[0].equals("HEAD"))
                    && parts[1].equals(path);
            String host = null, range = null;
            boolean origin = false;
            int size = request.length();
            while (true) {
                String header = line(in); size += header.length();
                if (size > 8192) throw new IOException("Headers too large");
                if (header.isEmpty()) break;
                int colon = header.indexOf(':');
                if (colon <= 0) throw new IOException("Invalid header");
                String name = header.substring(0, colon), value = header.substring(colon + 1).trim();
                if (name.equalsIgnoreCase("Host")) { if (host != null) throw new IOException("Duplicate host"); host = value; }
                if (name.equalsIgnoreCase("Range")) { if (range != null) throw new IOException("Duplicate range"); range = value; }
                if (name.equalsIgnoreCase("Origin")) origin = true;
            }
            if (!validRequest) { reply(socket, "404 Not Found"); return; }
            if (origin) { reply(socket, "403 Forbidden"); return; }
            if (!("127.0.0.1:" + listener.getLocalPort()).equals(host)) { reply(socket, "403 Forbidden"); return; }
            headerDeadline.cancel(false);
            long position = 0, end = Long.MAX_VALUE;
            if (range != null) {
                if (!range.matches("bytes=[0-9]+-[0-9]*")) { reply(socket, "416 Range Not Satisfiable"); return; }
                String[] bounds = range.substring(6).split("-", -1);
                position = Long.parseLong(bounds[0]);
                if (!bounds[1].isEmpty()) end = Long.parseLong(bounds[1]);
                if (end < position) { reply(socket, "416 Range Not Satisfiable"); return; }
            }
            long knownLength = totalLength;
            if (parts[0].equals("HEAD") && knownLength >= 0) {
                writeHeaders(socket, range != null, position, end, Math.max(0, knownLength - position), knownLength);
                return;
            }
            try (Source source = factory.open(position)) {
                synchronized (sources) {
                    if (closed) return;
                    sources.add(source);
                }
                try {
                    long length = source.length();
                    long total = length >= 0 && position <= Long.MAX_VALUE - length ? position + length : -1;
                    if (total >= 0) totalLength = total;
                    long count = writeHeaders(socket, range != null, position, end, length, total);
                    if (count == -2) return;
                    OutputStream out = socket.getOutputStream();
                    if (parts[0].equals("HEAD")) return;
                    byte[] buffer = new byte[64 * 1024];
                    while (!closed && count != 0) {
                        int n = source.read(buffer, count < 0 ? buffer.length : (int) Math.min(count, buffer.length));
                        if (n < 0) break;
                        out.write(buffer, 0, n);
                        if (count > 0) count -= n;
                    }
                } finally { synchronized (sources) { sources.remove(source); } }
            }
        } catch (IOException | RuntimeException ignored) {
            // Never log the upstream URL, token, request headers or native player input.
        } finally {
            if (headerDeadline != null) headerDeadline.cancel(false);
            synchronized (clients) { clients.remove(client); }
        }
    }

    private static long writeHeaders(Socket socket, boolean partial, long position, long end, long length, long total) throws IOException {
        if (partial && (length <= 0 || position > Long.MAX_VALUE - length || position >= total)) {
            reply(socket, "416 Range Not Satisfiable"); return -2;
        }
        long count = end == Long.MAX_VALUE ? length : length < 0 ? end - position + 1 : Math.min(length, end - position + 1);
        String headers = "HTTP/1.1 " + (partial ? "206 Partial Content" : "200 OK")
                + "\r\nConnection: close\r\nContent-Type: application/octet-stream\r\nAccept-Ranges: bytes\r\n";
        if (count >= 0) headers += "Content-Length: " + count + "\r\n";
        if (partial) headers += "Content-Range: bytes " + position + "-" + (position + count - 1) + "/" + total + "\r\n";
        socket.getOutputStream().write((headers + "\r\n").getBytes(StandardCharsets.US_ASCII));
        return count;
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int i = 0; i < 8192; i++) {
            int b = in.read();
            if (b < 0) throw new IOException("Incomplete request");
            if (b == '\n') return bytes.toString("US-ASCII").replace("\r", "");
            bytes.write(b);
        }
        throw new IOException("Line too long");
    }
    private static void reply(Socket socket, String status) throws IOException {
        socket.getOutputStream().write(("HTTP/1.1 " + status + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
    }
    private static void closeQuietly(Closeable value) { try { value.close(); } catch (IOException ignored) { } }
    @Override public void close() {
        closed = true; closeQuietly(listener);
        synchronized (clients) { for (Socket socket : clients) closeQuietly(socket); }
        synchronized (sources) { for (Source source : sources) closeQuietly(source); sources.clear(); }
        deadline.shutdownNow(); workers.shutdownNow();
    }
}
