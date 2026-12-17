package com.zllcy.music.android.playback;

import android.content.Context;

import com.zllcy.music.android.AppExecutors;
import com.zllcy.music.library.WebDavClient;
import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.model.Track;
import com.zllcy.music.net.HttpTransport;
import com.zllcy.music.playback.AudioEngine;
import com.zllcy.music.playback.RemoteAudioCache;
import com.zllcy.music.util.TextUtils;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Android 远程音频播放后端：WebDAV 后台边下边写入本地缓存，普通格式通过
 * 127.0.0.1 本地回环代理交给 MediaPlayer 流式播放；MediaPlayer 原生支持 FLAC。
 * 缓存命中时直接播放本地文件；听完的歌曲完整保留在缓存中。
 */
final class AndroidRemoteAudioEngine implements AudioEngine {

    private static final long INITIAL_BUFFER_BYTES = 64 * 1024;

    private final Context context;
    private final WebDavConfig config;
    private final Track track;
    private final RemoteAudioCache cache;
    private final HttpTransport httpTransport;
    private final AudioEngine.Listener listener;
    private final Path cachePath;
    private final File cacheFile;
    private final RemoteDownloadState download = new RemoteDownloadState();
    private final boolean cacheHit;
    private final AtomicBoolean disposed = new AtomicBoolean();
    private final AtomicBoolean failureNotified = new AtomicBoolean();

    private volatile AudioEngine delegate;
    private volatile LocalStreamServer streamServer;
    private volatile double volume;
    private volatile boolean desiredPlaying = true;
    private volatile double pendingSeek = -1;
    private volatile Thread downloadThread;
    private volatile Thread monitorThread;
    private Thread prepareThread;

    AndroidRemoteAudioEngine(Context context, WebDavConfig config, Track track, RemoteAudioCache cache,
                             HttpTransport httpTransport, double volume, AudioEngine.Listener listener)
            throws IOException {
        this.context = context.getApplicationContext();
        this.config = config;
        this.track = track;
        this.cache = cache;
        this.httpTransport = httpTransport;
        this.listener = listener;
        this.volume = clamp(volume);
        this.cachePath = cache.fileFor(track);
        this.cacheFile = cachePath.toFile();
        this.cacheHit = cache.isUsable(cachePath, track);

        if (cacheHit) {
            cache.touch(cachePath);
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
    public void setVolume(double value) {
        volume = clamp(value);
        AudioEngine current = delegate;
        if (current != null) {
            current.setVolume(volume);
        }
    }

    @Override
    public void dispose() {
        if (!disposed.compareAndSet(false, true)) {
            return;
        }
        Thread prepare = prepareThread;
        if (prepare != null) {
            prepare.interrupt();
        }
        Thread downloader = downloadThread;
        if (downloader != null) {
            downloader.interrupt();
        }
        Thread monitor = monitorThread;
        if (monitor != null) {
            monitor.interrupt();
        }
        closeServer();
        AudioEngine current = delegate;
        delegate = null;
        if (current != null) {
            current.dispose();
        }
        // 已完整下载的歌曲保留缓存；中断的半成品由下载线程在关闭文件后删除。
        boolean keepCache = cacheHit || (download.isComplete() && cache.isUsable(cachePath, track));
        if (!keepCache && (downloader == null || !downloader.isAlive())) {
            try {
                Files.deleteIfExists(cachePath);
            } catch (Exception ignored) {
                // 下次播放会截断重写。
            }
        }
    }

    private void prepare() {
        try {
            Files.createDirectories(cachePath.getParent());
            Files.deleteIfExists(cachePath);
            if (disposed.get()) {
                return;
            }
            startDownloadThread();
            long expected = track.getFileSize();
            long threshold = expected > 0 ? Math.min(expected, INITIAL_BUFFER_BYTES) : 1;
            while (!disposed.get()) {
                if (download.isFailed()) {
                    fail(download.failureMessage());
                    return;
                }
                if (download.isComplete()) {
                    break;
                }
                long available = cacheFile.isFile() ? cacheFile.length() : 0;
                if (available >= threshold) {
                    break;
                }
                Thread.sleep(25);
            }
            if (disposed.get()) {
                return;
            }
            if (download.isFailed()) {
                fail(download.failureMessage());
                return;
            }
            if (download.isComplete() && cache.isUsable(cachePath, track)) {
                AppExecutors.postMain(() -> {
                    if (disposed.get()) {
                        return;
                    }
                    try {
                        cache.touch(cachePath);
                        startLocalDelegate();
                    } catch (Exception error) {
                        failOnMain(friendlyMessage(error));
                    }
                });
                return;
            }
            LocalStreamServer created = new LocalStreamServer(cacheFile, track.getFileSize(),
                    LocalStreamServer.contentTypeFor(track.formatKey()), download);
            if (disposed.get()) {
                created.close();
                return;
            }
            streamServer = created;
            AppExecutors.postMain(this::installProxyDelegate);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (Throwable error) {
            fail(friendlyMessage(error));
        }
    }

    private void startDownloadThread() {
        Thread thread = new Thread(() -> {
            try {
                Files.createDirectories(cachePath.getParent());
                WebDavClient client = new WebDavClient(config, httpTransport);
                client.download(URI.create(track.getLocation()), cachePath, disposed::get);
                if (disposed.get()) {
                    return;
                }
                if (track.getFileSize() > 0 && Files.size(cachePath) != track.getFileSize()) {
                    throw new IOException("远程音频下载不完整");
                }
                download.markComplete();
                try {
                    cache.touch(cachePath);
                    cache.trim(cachePath);
                } catch (Exception ignored) {
                }
            } catch (CancellationException ignored) {
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } catch (Throwable error) {
                if (!disposed.get()) {
                    download.markFailed(friendlyMessage(error));
                }
            } finally {
                if (!download.isComplete()) {
                    try {
                        Files.deleteIfExists(cachePath);
                    } catch (Exception ignored) {
                        // 文件句柄可能尚未完全释放，下次播放会截断重写。
                    }
                }
            }
        }, "zllcy-remote-download");
        thread.setDaemon(true);
        downloadThread = thread;
        thread.start();
    }

    /** 必须在主线程调用。 */
    private void installProxyDelegate() {
        if (disposed.get() || failureNotified.get()) {
            return;
        }
        LocalStreamServer currentServer = streamServer;
        if (currentServer == null) {
            failOnMain("无法建立远程音频代理");
            return;
        }
        try {
            MediaPlayerEngine engine = MediaPlayerEngine.forUrl(context, currentServer.url(), volume,
                    new DelegateListener());
            if (disposed.get() || failureNotified.get()) {
                engine.dispose();
                return;
            }
            installDelegate(engine);
            startFailureMonitor();
        } catch (Exception error) {
            failOnMain(friendlyMessage(error));
        }
    }

    /** 必须在主线程调用。 */
    private void startLocalDelegate() throws IOException {
        MediaPlayerEngine engine = MediaPlayerEngine.forFile(context, cacheFile, volume, new DelegateListener());
        if (disposed.get()) {
            engine.dispose();
            return;
        }
        installDelegate(engine);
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

    private void startFailureMonitor() {
        Thread thread = new Thread(() -> {
            while (!disposed.get() && !failureNotified.get()) {
                if (download.isFailed()) {
                    fail(download.failureMessage());
                    return;
                }
                if (download.isComplete()) {
                    return;
                }
                try {
                    Thread.sleep(200);
                } catch (InterruptedException error) {
                    return;
                }
            }
        }, "zllcy-remote-monitor");
        thread.setDaemon(true);
        monitorThread = thread;
        thread.start();
    }

    private void closeServer() {
        LocalStreamServer current = streamServer;
        streamServer = null;
        if (current != null) {
            current.close();
        }
    }

    private void fail(String message) {
        if (disposed.get()) {
            return;
        }
        AppExecutors.postMain(() -> failOnMain(message));
    }

    private void failOnMain(String message) {
        if (disposed.get() || !failureNotified.compareAndSet(false, true)) {
            return;
        }
        Thread downloader = downloadThread;
        if (downloader != null) {
            downloader.interrupt();
        }
        Thread monitor = monitorThread;
        if (monitor != null) {
            monitor.interrupt();
        }
        closeServer();
        AudioEngine current = delegate;
        delegate = null;
        if (current != null) {
            current.dispose();
        }
        listener.onLoading(false);
        listener.onPlaying(false);
        String text = message == null ? "远程音频播放失败" : message;
        listener.onError(text.startsWith("远程音频") ? text : "远程音频播放失败：" + text);
    }

    private static String friendlyMessage(Throwable error) {
        String message = error.getMessage();
        if (message == null || TextUtils.isBlank(message)) {
            return error.getClass().getSimpleName();
        }
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.equals("closed")
                || lower.contains("connection reset")
                || lower.contains("connection aborted")
                || lower.contains("unexpected end of stream")) {
            return "连接被远程服务器中断";
        }
        return message;
    }

    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }

    private final class DelegateListener implements AudioEngine.Listener {
        @Override
        public void onDuration(double seconds) {
            if (disposed.get() || failureNotified.get()) {
                return;
            }
            listener.onDuration(seconds);
        }

        @Override
        public void onPlaying(boolean playing) {
            if (disposed.get() || failureNotified.get()) {
                return;
            }
            listener.onPlaying(playing);
        }

        @Override
        public void onPosition(double seconds) {
            if (disposed.get() || failureNotified.get()) {
                return;
            }
            listener.onPosition(seconds);
        }

        @Override
        public void onEnded() {
            if (disposed.get() || failureNotified.get()) {
                return;
            }
            listener.onEnded();
        }

        @Override
        public void onError(String message) {
            fail(message);
        }
    }
}
