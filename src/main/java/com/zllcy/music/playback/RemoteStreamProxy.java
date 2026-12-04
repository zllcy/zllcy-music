package com.zllcy.music.playback;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zllcy.music.model.Track;

import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 本地回环 HTTP 代理，把正在下载的缓存文件暴露成 JavaFX Media 可以直接播放的地址。
 *
 * <p>代理只监听 127.0.0.1 的随机端口，并使用随机路径，不需要也不保存任何账号信息。
 * 多个 Media 请求共享同一个后台下载：每个 GET 从增长中的文件读取，尚未下载到的位置
 * 会等待下载线程补齐。因此不会像直接透传那样把同一首歌重复下载多份，播放过的
 * 普通格式也会在下载结束后留下完整缓存。</p>
 */
final class RemoteStreamProxy implements AutoCloseable {

    private static final int COPY_BUFFER_SIZE = 64 * 1024;
    private static final long WAIT_UNIT_BYTES = 64 * 1024;

    private final RemoteAudioDownload download;
    private final Path file;
    private final long expectedSize;
    private final String contentType;
    private final String path;
    private final HttpServer server;
    private final ExecutorService executor;
    private final AtomicBoolean closed = new AtomicBoolean();

    RemoteStreamProxy(RemoteAudioDownload download, Track track) throws IOException {
        this.download = download;
        this.file = download.awaitFile();
        this.expectedSize = Math.max(0, track.getFileSize());
        this.contentType = contentTypeFor(track.formatKey());
        this.path = "/stream/" + UUID.randomUUID().toString().replace("-", "")
                + "." + extensionFor(track);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext(path, this::handle);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    /**
     * 在后台关闭监听和连接。JavaFX Media 可能仍在读取代理响应，同步关闭会卡住
     * 应用线程，因此这里只负责发起清理。
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        Thread thread = new Thread(() -> {
            server.stop(0);
            executor.shutdownNow();
        }, "zllcy-stream-close");
        thread.setDaemon(true);
        thread.start();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (closed.get() || !path.equals(exchange.getRequestURI().getPath())) {
                sendText(exchange, 404, "Not Found");
                return;
            }
            String method = exchange.getRequestMethod();
            if ("HEAD".equalsIgnoreCase(method)) {
                handleHead(exchange);
                return;
            }
            if (!"GET".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            handleGet(exchange);
        } catch (IOException ignored) {
            // 播放器切歌或暂停时会主动断开连接，属于正常情况。
        }
    }

    private void handleHead(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
        setContentType(exchange);
        if (expectedSize > 0) {
            exchange.getResponseHeaders().set("Content-Length", String.valueOf(expectedSize));
        }
        exchange.sendResponseHeaders(200, -1);
    }

    private void handleGet(HttpExchange exchange) throws IOException {
        boolean unknownLength = expectedSize <= 0;
        Range range = parseRange(exchange.getRequestHeaders().getFirst("Range"), expectedSize);
        long start = range == null ? 0 : range.start();
        long length = unknownLength
                ? Long.MAX_VALUE
                : (range == null ? expectedSize : range.end() - range.start() + 1);
        int status = range == null ? 200 : 206;

        exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
        setContentType(exchange);
        if (range != null) {
            exchange.getResponseHeaders().set("Content-Range",
                    "bytes " + range.start() + "-" + range.end() + "/" + expectedSize);
        }
        // 长度未知时使用分块编码，读到下载完成自然结束。
        exchange.sendResponseHeaders(status, unknownLength ? 0 : length);

        long remaining = length;
        try (RandomAccessFile randomFile = new RandomAccessFile(file.toFile(), "r");
             OutputStream output = exchange.getResponseBody()) {
            randomFile.seek(start);
            byte[] buffer = new byte[COPY_BUFFER_SIZE];
            while (remaining > 0) {
                if (closed.get()) {
                    return;
                }
                long readPosition = randomFile.getFilePointer();
                download.awaitAvailable(readPosition + Math.min(remaining, WAIT_UNIT_BYTES));
                int toRead = (int) Math.min(buffer.length, remaining);
                int read = randomFile.read(buffer, 0, toRead);
                if (read < 0) {
                    // 下载提前结束或已经到文件末尾；关闭响应让播放器感知到实际长度。
                    return;
                }
                output.write(buffer, 0, read);
                remaining -= read;
            }
        }
    }

    private void setContentType(HttpExchange exchange) {
        if (contentType != null) {
            exchange.getResponseHeaders().set("Content-Type", contentType);
        }
    }

    private static void sendText(HttpExchange exchange, int status, String message) throws IOException {
        byte[] body = (message == null ? "" : message).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        } catch (IOException ignored) {
            // 客户端已经断开。
        }
    }

    /**
     * 解析单段 Range。返回 null 表示按完整文件处理；无法解析或越界时按完整文件返回，
     * 对播放器来说仍然安全。
     */
    private static Range parseRange(String header, long size) {
        if (header == null || header.isBlank() || size <= 0) {
            return null;
        }
        String value = header.strip();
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
        try {
            String startText = spec.substring(0, dash).strip();
            String endText = spec.substring(dash + 1).strip();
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
                start = Math.max(0, size - suffix);
                end = size - 1;
            } else {
                start = Long.parseLong(startText);
                end = endText.isEmpty() ? size - 1 : Long.parseLong(endText);
            }
            if (start < 0 || start >= size || end < start) {
                return null;
            }
            return new Range(start, Math.min(end, size - 1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String extensionFor(Track track) {
        String format = track.formatKey();
        return format.matches("[a-z0-9]{1,8}") ? format : "audio";
    }

    private static String contentTypeFor(String format) {
        return switch (format == null ? "" : format.toLowerCase(Locale.ROOT)) {
            case "mp3" -> "audio/mpeg";
            case "m4a", "m4b" -> "audio/mp4";
            case "aac" -> "audio/aac";
            case "wav" -> "audio/wav";
            case "aiff", "aif" -> "audio/aiff";
            case "flac" -> "audio/flac";
            case "ogg", "opus" -> "audio/ogg";
            case "wma" -> "audio/x-ms-wma";
            default -> null;
        };
    }

    private record Range(long start, long end) {
    }
}
