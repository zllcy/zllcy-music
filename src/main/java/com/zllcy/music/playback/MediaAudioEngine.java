package com.zllcy.music.playback;

import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;
import javafx.util.Duration;

/**
 * 使用 JavaFX {@link MediaPlayer} 播放 MP3、M4A、AAC、WAV 等格式。
 *
 * <p>JavaFX 会按文件内容而不是后缀识别音频格式，因此扩展名错误的 MP3
 * （例如实际是 MP3 的 .flac 文件）也能通过这里正常播放。</p>
 */
final class MediaAudioEngine implements AudioEngine {

    private final MediaPlayer player;
    private final Listener listener;
    private boolean disposed;
    private boolean errorNotified;

    MediaAudioEngine(String source, double volume, Listener listener) {
        this.listener = listener;
        Media media = new Media(source);
        player = new MediaPlayer(media);
        player.setVolume(clampVolume(volume));

        player.totalDurationProperty().addListener((obs, oldValue, newValue) -> {
            if (!disposed && isKnown(newValue)) {
                listener.onDuration(newValue.toSeconds());
            }
        });
        player.currentTimeProperty().addListener((obs, oldValue, newValue) -> {
            if (!disposed && newValue != null) {
                listener.onPosition(newValue.toSeconds());
            }
        });
        player.setOnPlaying(() -> {
            if (!disposed) {
                listener.onPlaying(true);
            }
        });
        player.setOnPaused(() -> {
            if (!disposed) {
                listener.onPlaying(false);
            }
        });
        player.setOnStopped(() -> {
            if (!disposed) {
                listener.onPlaying(false);
            }
        });
        player.setOnEndOfMedia(() -> {
            if (!disposed) {
                listener.onEnded();
            }
        });
        player.setOnError(this::notifyError);
        player.setOnHalted(this::notifyError);
        player.play();
    }

    @Override
    public void play() {
        if (!disposed) {
            player.play();
        }
    }

    @Override
    public void pause() {
        if (!disposed) {
            player.pause();
        }
    }

    @Override
    public void seek(double seconds) {
        if (!disposed) {
            player.seek(Duration.seconds(Math.max(0, seconds)));
        }
    }

    @Override
    public void setVolume(double volume) {
        if (!disposed) {
            player.setVolume(clampVolume(volume));
        }
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        player.stop();
        player.dispose();
    }

    private void notifyError() {
        if (disposed || errorNotified) {
            return;
        }
        errorNotified = true;
        listener.onPlaying(false);
        MediaException error = player.getError();
        listener.onError(error == null ? "未知播放错误" : friendlyError(error));
    }

    private static boolean isKnown(Duration duration) {
        return duration != null && !duration.isUnknown() && !duration.isIndefinite();
    }

    private static double clampVolume(double volume) {
        return Math.max(0, Math.min(1, volume));
    }

    private static String friendlyError(MediaException error) {
        return switch (error.getType()) {
            case MEDIA_UNSUPPORTED -> "媒体格式不受支持";
            case MEDIA_UNAVAILABLE -> "文件不可访问";
            case MEDIA_CORRUPTED -> "文件已损坏";
            default -> error.getMessage() == null ? "媒体错误" : error.getMessage();
        };
    }
}
