package com.zllcy.music.android.playback;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 本地回环 HTTP 流服务：把正在下载、不断增长的缓存文件以标准 HTTP Range 方式
 * 暴露给 MediaPlayer，实现“边下边播”。仅监听 127.0.0.1 随机端口与随机路径。
 */
final class LocalStreamServer implements Closeable {

    interface StreamState {
        boolean isComplete();

        boolean isFailed();

        String failureMessage();
    }

    private final ServerSocket serverSocket;
    private final String tokenPath = "/" + UUID.randomUUID();
    private final File file;
    private final long expectedSize;
    private final String contentType;
    private final StreamState state;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Set<Socket> sockets = Collections.synchronizedSet(new HashSet<>());
    private final ExecutorService clients;
    private final Thread acceptThread;

    LocalStreamServer(File file, long expectedSize, String contentType, StreamState state) throws IOException {
        this.file = file;
        this.expectedSize = expectedSize;
        this.contentType = contentType == null || contentType.isEmpty() ? "application/octet-stream" : contentType;
        this.state = state;
        this.serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        this.clients = Executors.newCachedThreadPool(daemonFactory());
        this.acceptThread = new Thread(this::acceptLoop, "zllcy-stream-accept");
        this.acceptThread.setDaemon(true);
        this.acceptThread.start();
    }

    String url() {
        return "http://127.0.0.1:" + serverSocket.getLocalPort() + tokenPath;
    }

    private void acceptLoop() {
        while (!closed.get()) {
            try {
                Socket socket = serverSocket.accept();
                if (closed.get()) {
                    closeQuietly(socket);
                    break;
                }
                sockets.add(socket);
                clients.execute(() -> handle(socket));
            } catch (IOException error) {
                if (!closed.get()) {
                    // accept 偶发失败时稍作停顿再继续。
                    try {
                        Thread.sleep(30);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                } else {
                    return;
                }
            }
        }
    }

    private void handle(Socket socket) {
        try (Socket current = socket) {
            current.setSoTimeout(15_000);
            InputStream input = new BufferedInputStream(current.getInputStream());
            String requestLine = readLine(input);
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }
            Map<String, String> headers = new HashMap<>();
            String line;
            while ((line = readLine(input)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                            line.substring(colon + 1).trim());
                }
            }
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                return;
            }
            String method = parts[0].toUpperCase(Locale.ROOT);
            String target = parts[1];
            int query = target.indexOf('?');
            if (query >= 0) {
                target = target.substring(0, query);
            }
            OutputStream output = current.getOutputStream();
            if (!tokenPath.equals(target)) {
                writeSimple(output, "404 Not Found");
                return;
            }
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                writeSimple(output, "405 Method Not Allowed");
                return;
            }
            serve(method, headers.get("range"), output);
        } catch (IOException ignored) {
        } finally {
            sockets.remove(socket);
            closeQuietly(socket);
        }
    }

    private void serve(String method, String rangeHeader, OutputStream output) throws IOException {
        long currentLength = file.isFile() ? file.length() : 0;
        long total;
        if (expectedSize > 0) {
            total = expectedSize;
        } else if (state.isComplete()) {
            total = currentLength;
        } else {
            total = -1;
        }

        long start = 0;
        long end = total > 0 ? total - 1 : -1;
        boolean partial = false;
        boolean satisfiable = true;

        if (rangeHeader != null && total > 0) {
            Range parsed = parseRange(rangeHeader, total);
            if (parsed == null) {
                satisfiable = false;
            } else {
                start = parsed.start;
                end = parsed.end;
                partial = true;
            }
        }
        if (!satisfiable) {
            String response = "HTTP/1.1 416 Range Not Satisfiable\r\n"
                    + "Content-Range: bytes */" + total + "\r\n"
                    + "Content-Length: 0\r\n"
                    + "Connection: close\r\n\r\n";
            output.write(response.getBytes(StandardCharsets.US_ASCII));
            output.flush();
            return;
        }

        boolean knownLength = total > 0;
        long contentLength = knownLength ? (end - start + 1) : -1;
        StringBuilder header = new StringBuilder();
        header.append("HTTP/1.1 ").append(partial ? "206 Partial Content" : "200 OK").append("\r\n");
        header.append("Content-Type: ").append(contentType).append("\r\n");
        header.append("Accept-Ranges: bytes\r\n");
        if (partial) {
            header.append("Content-Range: bytes ").append(start).append('-').append(end)
                    .append('/').append(total).append("\r\n");
        }
        if (knownLength) {
            header.append("Content-Length: ").append(contentLength).append("\r\n");
        }
        header.append("Connection: close\r\n\r\n");
        output.write(header.toString().getBytes(StandardCharsets.US_ASCII));
        output.flush();

        if ("HEAD".equals(method)) {
            return;
        }

        long remaining = knownLength ? contentLength : Long.MAX_VALUE;
        long position = start;
        byte[] buffer = new byte[64 * 1024];
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(start);
            while (remaining > 0 && !closed.get()) {
                if (state.isFailed()) {
                    return;
                }
                long available = file.length();
                if (position >= available) {
                    if (state.isComplete()) {
                        return;
                    }
                    try {
                        Thread.sleep(25);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    continue;
                }
                int want = (int) Math.min(buffer.length, Math.min(remaining, available - position));
                int read = raf.read(buffer, 0, want);
                if (read < 0) {
                    if (state.isComplete()) {
                        return;
                    }
                    try {
                        Thread.sleep(25);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    continue;
                }
                output.write(buffer, 0, read);
                output.flush();
                position += read;
                if (remaining != Long.MAX_VALUE) {
                    remaining -= read;
                }
            }
        }
    }

    private static Range parseRange(String header, long total) {
        if (header == null) {
            return null;
        }
        String value = header.trim().toLowerCase(Locale.ROOT);
        if (!value.startsWith("bytes=")) {
            return null;
        }
        String spec = value.substring("bytes=".length());
        int comma = spec.indexOf(',');
        if (comma >= 0) {
            spec = spec.substring(0, comma);
        }
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return null;
        }
        String startText = spec.substring(0, dash).trim();
        String endText = spec.substring(dash + 1).trim();
        try {
            long start;
            long end;
            if (startText.isEmpty()) {
                if (endText.isEmpty()) {
                    return null;
                }
                long suffix = Long.parseLong(endText);
                if (suffix <= 0) {
                    return null;
                }
                start = Math.max(0, total - suffix);
                end = total - 1;
            } else {
                start = Long.parseLong(startText);
                if (start < 0 || start >= total) {
                    return null;
                }
                if (endText.isEmpty()) {
                    end = total - 1;
                } else {
                    end = Long.parseLong(endText);
                    if (end < start) {
                        return null;
                    }
                    end = Math.min(end, total - 1);
                }
            }
            return new Range(start, end);
        } catch (NumberFormatException error) {
            return null;
        }
    }

    private static void writeSimple(OutputStream output, String status) throws IOException {
        String response = "HTTP/1.1 " + status + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
        output.write(response.getBytes(StandardCharsets.US_ASCII));
        output.flush();
    }

    private static String readLine(InputStream input) throws IOException {
        StringBuilder line = new StringBuilder();
        int read = -1;
        int count = 0;
        while ((read = input.read()) >= 0) {
            if (++count > 16 * 1024) {
                throw new IOException("请求头过长");
            }
            if (read == '\n') {
                break;
            }
            if (read != '\r') {
                line.append((char) read);
            }
        }
        if (read < 0 && line.length() == 0) {
            return null;
        }
        return line.toString();
    }

    static String contentTypeFor(String formatKey) {
        if (formatKey == null) {
            return "application/octet-stream";
        }
        switch (formatKey.toLowerCase(Locale.ROOT)) {
            case "mp3":
                return "audio/mpeg";
            case "m4a":
            case "m4b":
                return "audio/mp4";
            case "aac":
                return "audio/aac";
            case "wav":
                return "audio/wav";
            case "aiff":
            case "aif":
                return "audio/aiff";
            case "flac":
                return "audio/flac";
            case "ogg":
            case "opus":
                return "audio/ogg";
            case "wma":
                return "audio/x-ms-wma";
            default:
                return "application/octet-stream";
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        closeQuietly(serverSocket);
        synchronized (sockets) {
            for (Socket socket : sockets) {
                closeQuietly(socket);
            }
            sockets.clear();
        }
        clients.shutdownNow();
        acceptThread.interrupt();
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static void closeQuietly(Socket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static ThreadFactory daemonFactory() {
        return runnable -> {
            Thread thread = new Thread(runnable, "zllcy-stream-client");
            thread.setDaemon(true);
            return thread;
        };
    }

    private static final class Range {
        private final long start;
        private final long end;

        private Range(long start, long end) {
            this.start = start;
            this.end = end;
        }
    }
}
