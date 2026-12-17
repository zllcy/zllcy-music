package com.zllcy.music.android.playback;

import android.content.Context;
import android.net.Uri;

import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.model.Track;
import com.zllcy.music.net.HttpTransport;
import com.zllcy.music.playback.AudioEngine;
import com.zllcy.music.playback.AudioEngineFactory;
import com.zllcy.music.playback.RemoteAudioCache;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

/** Android 播放后端工厂：本地 SAF / 文件路径与 WebDAV 远程边下边播。 */
public final class AndroidAudioEngineFactory implements AudioEngineFactory {

    private final Context context;
    private final HttpTransport httpTransport;
    private final RemoteAudioCache audioCache;

    public AndroidAudioEngineFactory(Context context, HttpTransport httpTransport, RemoteAudioCache audioCache) {
        this.context = context.getApplicationContext();
        this.httpTransport = httpTransport;
        this.audioCache = audioCache;
    }

    @Override
    public AudioEngine create(Track track, Path localFile, WebDavConfig remoteSource, double volume,
                              AudioEngine.Listener listener) throws Exception {
        String location = track.getLocation();
        if (location != null && location.startsWith("content://")) {
            return MediaPlayerEngine.forContentUri(context, Uri.parse(location), volume, listener);
        }
        if (localFile != null) {
            return MediaPlayerEngine.forFile(context, localFile.toFile(), volume, listener);
        }
        if (location != null) {
            String lower = location.toLowerCase(Locale.ROOT);
            if (lower.startsWith("http://") || lower.startsWith("https://")) {
                if (remoteSource != null) {
                    return new AndroidRemoteAudioEngine(context, remoteSource, track, audioCache,
                            httpTransport, volume, listener);
                }
                return MediaPlayerEngine.forUrl(context, location, volume, listener);
            }
        }
        throw new IOException("音频文件无法访问");
    }
}
