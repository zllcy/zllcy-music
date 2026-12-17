package com.zllcy.music.playback;

import com.zllcy.music.library.WebDavClient;
import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.model.Track;
import com.zllcy.music.net.HttpTransport;
import javafx.application.Platform;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 远程音频播放后端，边下边播而不是等整首缓存完成。
 *
 * <p>后台先把 WebDAV 文件顺序写入本地缓存；普通格式由本地回环代理把增长中的
 * 缓存文件暴露给 JavaFX Media，FLAC 则由 jFLAC 直接从同一个文件解码。两种方式
 * 都只需缓冲开头很小的一段就能开始出声，下载在后台继续，听完的歌会自然留下
 * 完整缓存供下次直接播放。</p>
 */
final class RemoteAudioEngine implements AudioEngine {

    private final WebDavConfig config;
    private final Track track;
    private final Listener listener;
    private final RemoteAudioCache cache;
    private final HttpTransport httpTransport;
    private final Path cacheFile;
    private final RemoteAudioDownload download;
    private final boolean cacheHit;
    private final AtomicBoolean disposed = new AtomicBoolean();
    private final AtomicBoolean failureNotified = new AtomicBoolean();

    private volatile AudioEngine delegate;
    private volatile RemoteStreamProxy streamProxy;
    private volatile boolean desiredPlaying = true;
    private volatile double volume;
    private volatile double pendingSeek = -1;
    private Thread prepareThread;
    private volatile Thread downloadThread;
    private volatile Thread monitorThread;

    RemoteAudioEngine(WebDavConfig config, Track track, RemoteAudioCache cache,
                      HttpTransport httpTransport, double volume, Listener listener)
            throws IOException {
        this.config = config;
        this.track = track;
        this.cache = cache;
        this.httpTransport = httpTransport;
        this.listener = listener;
        this.volume = clampVolume(volume);
        this.cacheFile = cache.fileFor(track);
        this.download = new RemoteAudioDownload(cacheFile, track.getFileSize());
        this.cacheHit = cache.isUsable(cacheFile, track);

        if (cacheHit) {
            cache.touch(cacheFile);
            startLocalDelegate();
        } else {
            listener.onLoading(true);
            prepareThread = new Thread(this::prepare, "zllcy-remote-prepare");
            prepareThread.setDaemon(true);
            prepareThread.start();
        }
    }

    @Override
    public void play() {
        desiredPlaying = true;
        AudioEngine current = delegate;
        if (current != null) {
            current.play();
        }
    }

    @Override
    public void pause() {
        desiredPlaying = false;
        AudioEngine current = delegate;
        if (current != null) {
            current.pause();
        }
    }

    @Override
    public void seek(double seconds) {
        pendingSeek = Math.max(0, seconds);
        AudioEngine current = delegate;
        if (current != null) {
            current.seek(pendingSeek);
        }
    }

    @Override
    public void setVolume(double volume) {
        this.volume = clampVolume(volume);
        AudioEngine current = delegate;
        if (current != null) {
            current.setVolume(this.volume);
        }
    }

    @Override
    public void dispose() {
        if (!disposed.compareAndSet(false, true)) {
            return;
        }
        if (prepareThread != null) {
            prepareThread.interrupt();
        }
        if (downloadThread != null) {
            downloadThread.interrupt();
        }
        if (monitorThread != null) {
            monitorThread.interrupt();
        }

        RemoteStreamProxy proxy = streamProxy;
        streamProxy = null;
        if (proxy != null) {
            proxy.close();
        }
        AudioEngine current = delegate;
        delegate = null;
        if (current != null) {
            current.dispose();
        }

        // 已完整下载的歌曲保留缓存；中断的半成品由下载线程在关闭文件后删除。
        boolean keepCache = cacheHit
                || (download.isComplete() && cache.isUsable(cacheFile, track));
        Thread downloader = downloadThread;
        if (!keepCache && (downloader == null || !downloader.isAlive())) {
            try {
                Files.deleteIfExists(cacheFile);
            } catch (Exception ignored) {
                // 下次播放会截断重写。
            }
        }
    }

    /**
     * 等待文件头足够判断内容类型：FLAC 走增长文件解码，其他格式立即切换到流式代理。
     * 下载仍在同一时间进行，判断通常只需要几个字节。
     */
    private void prepare() {
        try {
            Files.createDirectories(cacheFile.getParent());
            Files.deleteIfExists(cacheFile);
            download.markDownloading();

            downloadThread = new Thread(this::downloadToCache, "zllcy-remote-audio");
            downloadThread.setDaemon(true);
            downloadThread.start();

            while (!disposed.get()) {
                RemoteAudioDownload.Status status = download.status();
                if (status == RemoteAudioDownload.Status.FAILED) {
                    fail(download.failureMessage());
                    return;
                }
                if (status == RemoteAudioDownload.Status.CANCELLED) {
                    fail("远程音频下载已取消");
                    return;
                }
                FlacContentDetector.Probe probe = FlacContentDetector.probe(
                        cacheFile, status == RemoteAudioDownload.Status.COMPLETE);
                if (probe == FlacContentDetector.Probe.FLAC) {
                    installFlac();
                    return;
                }
                if (probe == FlacContentDetector.Probe.NOT_FLAC) {
                    installNonFlac();
                    return;
                }
                Thread.sleep(30);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            fail(friendlyMessage(e));
        }
    }

    private void downloadToCache() {
        try {
            WebDavClient client = new WebDavClient(config, httpTransport);
            client.download(URI.create(track.getLocation()), cacheFile, disposed::get);
            if (disposed.get()) {
                download.markCancelled();
                return;
            }
            if (track.getFileSize() > 0 && Files.size(cacheFile) != track.getFileSize()) {
                throw new IOException("远程音频下载不完整");
            }
            download.markComplete();
            cache.touch(cacheFile);
            cache.trim(cacheFile);
        } catch (CancellationException e) {
            download.markCancelled();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            download.markCancelled();
        } catch (Exception e) {
            download.markFailed(friendlyMessage(e));
        } finally {
            if (disposed.get() && !download.isComplete()) {
                try {
                    Files.deleteIfExists(cacheFile);
                } catch (Exception ignored) {
                    // 文件句柄可能尚未完全释放，下次播放会截断重写。
                }
            }
        }
    }

    /** FLAC 不支持 Media，但可以边下边解码；jFLAC 会等待文件增长到所需位置。 */
    private void installFlac() {
        runOnFxThread(() -> {
            if (disposed.get()) {
                return;
            }
            try {
                FlacAudioEngine engine = new FlacAudioEngine(download::openGrowing,
                        Math.max(0, track.getDurationSeconds()), volume, listener);
                installDelegate(engine);
            } catch (Exception e) {
                failOnFx(friendlyMessage(e));
            }
        });
    }

    /** MP3 等格式交给本地代理直接流式播放；若下载恰好已完成则直接复用缓存。 */
    private void installNonFlac() {
        if (download.isComplete() && cache.isUsable(cacheFile, track)) {
            runOnFxThread(() -> {
                if (disposed.get()) {
                    return;
                }
                try {
                    startLocalDelegate();
                } catch (Exception e) {
                    failOnFx(friendlyMessage(e));
                }
            });
            return;
        }

        RemoteStreamProxy proxy;
        try {
            proxy = new RemoteStreamProxy(download, track);
        } catch (Exception e) {
            fail("无法建立远程音频代理：" + friendlyMessage(e));
            return;
        }
        if (disposed.get()) {
            proxy.close();
            return;
        }
        runOnFxThread(() -> {
            if (disposed.get()) {
                proxy.close();
                return;
            }
            try {
                MediaAudioEngine engine = new MediaAudioEngine(proxy.url(), volume, listener);
                streamProxy = proxy;
                installDelegate(engine);
                startFailureMonitor();
            } catch (Exception e) {
                proxy.close();
                failOnFx(friendlyMessage(e));
            }
        });
    }

    /** 必须由 JavaFX 应用线程调用。 */
    private void startLocalDelegate() throws IOException {
        AudioEngine created;
        if (FlacContentDetector.isFlac(cacheFile)) {
            created = new FlacAudioEngine(cacheFile,
                    Math.max(0, track.getDurationSeconds()), volume, listener);
        } else {
            created = new MediaAudioEngine(cacheFile.toUri().toString(), volume, listener);
        }
        installDelegate(created);
    }

    private void installDelegate(AudioEngine created) {
        delegate = created;
        listener.onLoading(false);
        if (pendingSeek >= 0) {
            created.seek(pendingSeek);
        }
        if (!desiredPlaying) {
            created.pause();
        }
    }

    /**
     * 代理模式下 JavaFX Media 可能迟迟不报告不完整的响应，这里主动监视下载错误，
     * 让界面能及时结束播放并显示原因。
     */
    private void startFailureMonitor() {
        Thread thread = new Thread(() -> {
            while (!disposed.get()) {
                RemoteAudioDownload.Status status = download.status();
                if (status == RemoteAudioDownload.Status.FAILED) {
                    runOnFxThread(() -> failOnFx(download.failureMessage()));
                    return;
                }
                if (status == RemoteAudioDownload.Status.COMPLETE
                        || status == RemoteAudioDownload.Status.CANCELLED) {
                    return;
                }
                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "zllcy-remote-monitor");
        thread.setDaemon(true);
        monitorThread = thread;
        thread.start();
    }

    private void fail(String message) {
        if (disposed.get()) {
            return;
        }
        if (downloadThread != null) {
            downloadThread.interrupt();
        }
        runOnFxThread(() -> failOnFx(message));
    }

    private void failOnFx(String message) {
        if (disposed.get() || !failureNotified.compareAndSet(false, true)) {
            return;
        }
        listener.onLoading(false);
        listener.onPlaying(false);
        listener.onError(message.startsWith("远程音频")
                ? message
                : "远程音频播放失败：" + message);
    }

    private static void runOnFxThread(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
            return;
        }
        try {
            Platform.runLater(action);
        } catch (IllegalStateException ignored) {
            // JavaFX 工具包已经关闭。
        }
    }

    private static String friendlyMessage(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            return error.getClass().getSimpleName();
        }
        String lower = message.toLowerCase(java.util.Locale.ROOT);
        if (lower.equals("closed")
                || lower.contains("connection reset")
                || lower.contains("connection aborted")
                || lower.contains("unexpected end of stream")) {
            return "连接被远程服务器中断";
        }
        return message;
    }

    private static double clampVolume(double volume) {
        return Math.max(0, Math.min(1, volume));
    }
}
