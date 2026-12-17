package com.zllcy.music.android.playback;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.PowerManager;

import com.zllcy.music.android.AppExecutors;
import com.zllcy.music.playback.AudioEngine;

import java.io.File;
import java.io.IOException;

/**
 * Android 平台音频播放引擎：封装 MediaPlayer，负责音频焦点、进度轮询和中文错误提示。
 * 所有公开方法与 MediaPlayer 回调都在主线程执行。
 */
public final class MediaPlayerEngine implements AudioEngine {

    private final Context context;
    private final AudioEngine.Listener listener;
    private final Handler handler = AppExecutors.mainHandler();
    private final AudioManager audioManager;
    private final AudioFocusRequest focusRequest;
    private final Runnable pollTask = this::pollPosition;

    private MediaPlayer player;
    private double volume;
    private boolean prepared;
    private boolean wantsPlaying = true;
    private boolean playReported;
    private boolean disposed;
    private boolean ended;
    private boolean errorReported;
    private boolean hasPendingSeek;
    private double pendingSeek;
    private boolean focusHeld;
    private boolean transientSuspended;
    private boolean ducked;

    private MediaPlayerEngine(Context context, double volume, AudioEngine.Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.volume = clamp(volume);
        this.audioManager = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        this.focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(this::onFocusChange, handler)
                .build();
    }

    public static MediaPlayerEngine forFile(Context context, File file, double volume, AudioEngine.Listener listener)
            throws IOException {
        MediaPlayerEngine engine = new MediaPlayerEngine(context, volume, listener);
        engine.startPrepare(mp -> mp.setDataSource(file.getAbsolutePath()));
        return engine;
    }

    public static MediaPlayerEngine forContentUri(Context context, Uri uri, double volume, AudioEngine.Listener listener)
            throws IOException {
        MediaPlayerEngine engine = new MediaPlayerEngine(context, volume, listener);
        engine.startPrepare(mp -> mp.setDataSource(context, uri));
        return engine;
    }

    public static MediaPlayerEngine forUrl(Context context, String url, double volume, AudioEngine.Listener listener)
            throws IOException {
        MediaPlayerEngine engine = new MediaPlayerEngine(context, volume, listener);
        engine.startPrepare(mp -> mp.setDataSource(url));
        return engine;
    }

    private interface SourceSetter {
        void apply(MediaPlayer player) throws Exception;
    }

    private void startPrepare(SourceSetter setter) throws IOException {
        try {
            player = new MediaPlayer();
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            player.setAudioAttributes(attributes);
            player.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK);
            player.setVolume((float) volume, (float) volume);
            player.setOnPreparedListener(this::onPrepared);
            player.setOnCompletionListener(this::onCompletion);
            player.setOnErrorListener(this::onPlayerError);
            player.setOnSeekCompleteListener(this::onSeekComplete);
            player.setOnInfoListener(this::onInfo);
            setter.apply(player);
            requestFocus();
            player.prepareAsync();
        } catch (Exception error) {
            releasePlayer();
            throw new IOException(friendlySetupError(error), error);
        }
    }

    private void requestFocus() {
        if (audioManager == null || focusHeld || disposed) {
            return;
        }
        try {
            int result = audioManager.requestAudioFocus(focusRequest);
            if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                focusHeld = true;
            }
        } catch (Throwable ignored) {
        }
    }

    private void abandonFocus() {
        if (audioManager != null && focusHeld) {
            focusHeld = false;
            try {
                audioManager.abandonAudioFocusRequest(focusRequest);
            } catch (Throwable ignored) {
            }
        }
    }

    private void onFocusChange(int change) {
        if (disposed) {
            return;
        }
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            transientSuspended = false;
            focusHeld = false;
            wantsPlaying = false;
            if (prepared) {
                try {
                    if (player != null && player.isPlaying()) {
                        player.pause();
                    }
                } catch (Throwable ignored) {
                }
            }
            reportPlaying(false);
            handler.removeCallbacks(pollTask);
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            transientSuspended = true;
            if (prepared) {
                try {
                    if (player != null && player.isPlaying()) {
                        player.pause();
                    }
                } catch (Throwable ignored) {
                }
            }
            reportPlaying(false);
            handler.removeCallbacks(pollTask);
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            ducked = true;
            applyVolume();
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            ducked = false;
            transientSuspended = false;
            applyVolume();
            if (prepared && wantsPlaying && !ended && !disposed) {
                try {
                    if (player != null && !player.isPlaying()) {
                        startPlayback();
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void onPrepared(MediaPlayer mp) {
        if (disposed || mp != player) {
            return;
        }
        prepared = true;
        try {
            int duration = mp.getDuration();
            if (duration > 0) {
                listener.onDuration(duration / 1000.0);
            }
        } catch (Throwable ignored) {
        }
        if (hasPendingSeek) {
            hasPendingSeek = false;
            try {
                mp.seekTo((int) Math.max(0, Math.min(Integer.MAX_VALUE, Math.round(pendingSeek * 1000.0))));
            } catch (Throwable ignored) {
            }
        }
        applyVolume();
        if (wantsPlaying && !transientSuspended) {
            startPlayback();
        } else {
            reportPlaying(false);
        }
    }

    private void startPlayback() {
        if (disposed || !prepared || player == null) {
            return;
        }
        try {
            if (!player.isPlaying()) {
                player.start();
            }
            applyVolume();
            reportPlaying(true);
            schedulePoll();
        } catch (Throwable error) {
            fail("音频播放失败");
        }
    }

    private void onCompletion(MediaPlayer mp) {
        if (disposed || mp != player) {
            return;
        }
        ended = true;
        handler.removeCallbacks(pollTask);
        reportPlaying(false);
        try {
            listener.onPosition(mp.getDuration() > 0 ? mp.getDuration() / 1000.0 : 0);
        } catch (Throwable ignored) {
        }
        listener.onEnded();
    }

    private void onSeekComplete(MediaPlayer mp) {
        if (disposed || mp != player) {
            return;
        }
        try {
            listener.onPosition(mp.getCurrentPosition() / 1000.0);
        } catch (Throwable ignored) {
        }
    }

    private boolean onInfo(MediaPlayer mp, int what, int extra) {
        return false;
    }

    private boolean onPlayerError(MediaPlayer mp, int what, int extra) {
        if (disposed || mp != player) {
            return true;
        }
        fail(friendlyPlaybackError(what, extra));
        return true;
    }

    private void fail(String message) {
        if (disposed || errorReported) {
            return;
        }
        errorReported = true;
        prepared = false;
        wantsPlaying = false;
        handler.removeCallbacks(pollTask);
        reportPlaying(false);
        listener.onError(message);
    }

    private void reportPlaying(boolean playing) {
        if (disposed) {
            return;
        }
        if (playing == playReported) {
            return;
        }
        playReported = playing;
        listener.onPlaying(playing);
    }

    private void schedulePoll() {
        handler.removeCallbacks(pollTask);
        handler.postDelayed(pollTask, 250);
    }

    private void pollPosition() {
        if (disposed || !prepared || player == null || !playReported) {
            return;
        }
        try {
            if (player.isPlaying()) {
                int position = player.getCurrentPosition();
                listener.onPosition(position / 1000.0);
            }
        } catch (Throwable ignored) {
        }
        handler.postDelayed(pollTask, 250);
    }

    private void applyVolume() {
        if (player == null || disposed) {
            return;
        }
        float gain = (float) (volume * (ducked ? 0.2 : 1.0));
        try {
            player.setVolume(gain, gain);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void play() {
        if (disposed || errorReported) {
            return;
        }
        wantsPlaying = true;
        if (!focusHeld) {
            requestFocus();
        }
        transientSuspended = false;
        if (prepared) {
            if (ended) {
                ended = false;
                try {
                    player.seekTo(0);
                } catch (Throwable ignored) {
                }
            }
            startPlayback();
        }
    }

    @Override
    public void pause() {
        if (disposed) {
            return;
        }
        wantsPlaying = false;
        transientSuspended = false;
        if (prepared && player != null) {
            try {
                if (player.isPlaying()) {
                    player.pause();
                }
                listener.onPosition(player.getCurrentPosition() / 1000.0);
            } catch (Throwable ignored) {
            }
        }
        handler.removeCallbacks(pollTask);
        reportPlaying(false);
    }

    @Override
    public void seek(double seconds) {
        if (disposed) {
            return;
        }
        double target = Math.max(0, seconds);
        if (prepared && player != null) {
            try {
                player.seekTo((int) Math.max(0, Math.min(Integer.MAX_VALUE, Math.round(target * 1000.0))));
                if (!playReported) {
                    listener.onPosition(target);
                }
            } catch (Throwable ignored) {
            }
        } else {
            pendingSeek = target;
            hasPendingSeek = true;
        }
    }

    @Override
    public void setVolume(double value) {
        volume = clamp(value);
        applyVolume();
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        handler.removeCallbacks(pollTask);
        abandonFocus();
        releasePlayer();
    }

    private void releasePlayer() {
        MediaPlayer current = player;
        player = null;
        if (current != null) {
            try {
                current.setOnPreparedListener(null);
                current.setOnCompletionListener(null);
                current.setOnErrorListener(null);
                current.setOnSeekCompleteListener(null);
                current.setOnInfoListener(null);
            } catch (Throwable ignored) {
            }
            try {
                if (prepared || playReported) {
                    current.stop();
                }
            } catch (Throwable ignored) {
            }
            try {
                current.reset();
            } catch (Throwable ignored) {
            }
            try {
                current.release();
            } catch (Throwable ignored) {
            }
        }
        prepared = false;
        playReported = false;
    }

    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }

    private static String friendlySetupError(Exception error) {
        if (error instanceof SecurityException) {
            return "文件无法访问";
        }
        if (error instanceof IOException) {
            return "文件无法访问";
        }
        if (error instanceof IllegalArgumentException) {
            return "音频格式不受支持";
        }
        String message = error.getMessage();
        if (message != null && message.toLowerCase(java.util.Locale.ROOT).contains("permission")) {
            return "文件无法访问";
        }
        return "音频无法播放";
    }

    private static String friendlyPlaybackError(int what, int extra) {
        if (extra == MediaPlayer.MEDIA_ERROR_IO) {
            return "文件无法访问或网络异常";
        }
        if (extra == MediaPlayer.MEDIA_ERROR_MALFORMED) {
            return "音频文件已损坏";
        }
        if (extra == MediaPlayer.MEDIA_ERROR_TIMED_OUT) {
            return "音频加载超时";
        }
        if (what == MediaPlayer.MEDIA_ERROR_UNSUPPORTED) {
            return "音频格式不受支持";
        }
        if (what == MediaPlayer.MEDIA_ERROR_SERVER_DIED) {
            return "音频服务异常，请重试";
        }
        return "音频播放失败";
    }
}
