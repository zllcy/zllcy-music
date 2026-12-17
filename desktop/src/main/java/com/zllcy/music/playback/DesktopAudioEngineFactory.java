package com.zllcy.music.playback;

import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.model.Track;
import com.zllcy.music.net.HttpTransport;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * 桌面端播放后端工厂：本地 FLAC 走 jFLAC + Java Sound，WebDAV 曲目走边下边播后端，
 * 其余格式交给 JavaFX Media。
 */
public final class DesktopAudioEngineFactory implements AudioEngineFactory {

    private final HttpTransport httpTransport;
    private final RemoteAudioCache audioCache;

    public DesktopAudioEngineFactory(HttpTransport httpTransport, RemoteAudioCache audioCache) {
        this.httpTransport = Objects.requireNonNull(httpTransport, "httpTransport");
        this.audioCache = Objects.requireNonNull(audioCache, "audioCache");
    }

    @Override
    public AudioEngine create(Track track,
                              Path localFile,
                              WebDavConfig remoteSource,
                              double volume,
                              AudioEngine.Listener listener) throws Exception {
        if (localFile != null && FlacContentDetector.isFlac(localFile)) {
            return new FlacAudioEngine(localFile,
                    Math.max(0, track.getDurationSeconds()), volume, listener);
        }
        if (localFile == null && remoteSource != null && isHttp(track.getLocation())) {
            return new RemoteAudioEngine(remoteSource, track, audioCache, httpTransport, volume, listener);
        }
        if (localFile == null && "flac".equals(track.formatKey())) {
            throw new IOException("远程 FLAC 音频需要先配置 WebDAV 音源");
        }
        return new MediaAudioEngine(track.getLocation(), volume, listener);
    }

    private static boolean isHttp(String location) {
        if (location == null || location.isBlank()) {
            return false;
        }
        String value = location.toLowerCase(Locale.ROOT);
        return value.startsWith("http://") || value.startsWith("https://");
    }
}
