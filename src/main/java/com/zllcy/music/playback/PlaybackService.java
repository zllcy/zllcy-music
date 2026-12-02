package com.zllcy.music.playback;

import com.zllcy.music.model.PlaybackMode;
import com.zllcy.music.model.Track;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiConsumer;

/**
 * JavaFX MediaPlayer 封装，提供简单的播放顺序模型（随机、列表循环、单曲循环、上一首）。
 * 所有方法都必须在 JavaFX 应用线程上调用。
 */
public final class PlaybackService {

    private final ObjectProperty<Track> currentTrack = new SimpleObjectProperty<>();
    private final ReadOnlyBooleanWrapper playing = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyBooleanWrapper preparing = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyDoubleWrapper currentSeconds = new ReadOnlyDoubleWrapper(0);
    private final ReadOnlyDoubleWrapper durationSeconds = new ReadOnlyDoubleWrapper(0);
    private final ObjectProperty<PlaybackMode> playbackMode = new SimpleObjectProperty<>(PlaybackMode.SHUFFLE);
    private final DoubleProperty volume = new SimpleDoubleProperty(0.75);
    private final BooleanProperty muted = new SimpleBooleanProperty(false);

    private final List<Track> queue = new ArrayList<>();
    private final List<Integer> playOrder = new ArrayList<>();
    private final FlacTranscoder flacTranscoder = new FlacTranscoder();
    private final ExecutorService flacExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "zllcy-flac-transcoder");
        thread.setDaemon(true);
        return thread;
    });
    private int orderPosition = -1;
    private long playbackGeneration;
    private Future<?> flacFuture;
    private boolean disposed;
    private MediaPlayer mediaPlayer;
    private BiConsumer<Track, String> errorHandler = (track, message) -> System.err.println(message);

    public PlaybackService() {
        volume.addListener((obs, oldValue, newValue) -> applyVolume());
        muted.addListener((obs, oldValue, newValue) -> applyVolume());
        playbackMode.addListener((obs, oldValue, newValue) -> rebuildOrderPreservingCurrent());
    }

    public ReadOnlyObjectProperty<Track> currentTrackProperty() {
        return currentTrack;
    }

    public Track getCurrentTrack() {
        return currentTrack.get();
    }

    public ReadOnlyBooleanProperty playingProperty() {
        return playing.getReadOnlyProperty();
    }

    public boolean isPlaying() {
        return playing.get();
    }

    /** 当 FLAC 曲目正在解码为可播放的 WAV 缓存时为 true。 */
    public ReadOnlyBooleanProperty preparingProperty() {
        return preparing.getReadOnlyProperty();
    }

    public boolean isPreparing() {
        return preparing.get();
    }

    public ReadOnlyDoubleProperty currentSecondsProperty() {
        return currentSeconds.getReadOnlyProperty();
    }

    public double getCurrentSeconds() {
        return currentSeconds.get();
    }

    public ReadOnlyDoubleProperty durationSecondsProperty() {
        return durationSeconds.getReadOnlyProperty();
    }

    public double getDurationSeconds() {
        return durationSeconds.get();
    }

    public ObjectProperty<PlaybackMode> playbackModeProperty() {
        return playbackMode;
    }

    public PlaybackMode getPlaybackMode() {
        return playbackMode.get();
    }

    public DoubleProperty volumeProperty() {
        return volume;
    }

    public BooleanProperty mutedProperty() {
        return muted;
    }

    public boolean isMuted() {
        return muted.get();
    }

    public void setErrorHandler(BiConsumer<Track, String> errorHandler) {
        this.errorHandler = errorHandler == null
                ? (track, message) -> System.err.println(message)
                : errorHandler;
    }

    /**
     * 替换播放队列并从 {@code selected} 开始播放。队列通常与当前可见列表一致，
     * 使上一首/下一首符合用户看到的顺序。
     */
    public void playFrom(List<Track> tracks, Track selected) {
        if (selected == null || tracks == null) {
            return;
        }
        queue.clear();
        queue.addAll(tracks);
        int selectedIndex = queue.indexOf(selected);
        if (selectedIndex < 0) {
            queue.add(selected);
            selectedIndex = queue.size() - 1;
        }
        buildOrderForStart(selectedIndex);
        playCurrentOrderEntry();
    }

    public void togglePlayPause() {
        if (preparing.get() || mediaPlayer == null || currentTrack.get() == null) {
            return;
        }
        MediaPlayer.Status status = mediaPlayer.getStatus();
        if (status == MediaPlayer.Status.PLAYING) {
            mediaPlayer.pause();
            return;
        }
        if ((status == MediaPlayer.Status.STOPPED || status == MediaPlayer.Status.HALTED)
                && durationSeconds.get() > 0
                && currentSeconds.get() >= durationSeconds.get() - 0.4) {
            mediaPlayer.seek(Duration.ZERO);
        }
        mediaPlayer.play();
    }

    public void pause() {
        if (preparing.get()) {
            return;
        }
        if (mediaPlayer != null && mediaPlayer.getStatus() == MediaPlayer.Status.PLAYING) {
            mediaPlayer.pause();
        }
    }

    public void resume() {
        if (preparing.get()) {
            return;
        }
        if (mediaPlayer != null && mediaPlayer.getStatus() != MediaPlayer.Status.PLAYING) {
            mediaPlayer.play();
        }
    }

    public void seek(double seconds) {
        if (preparing.get() || mediaPlayer == null) {
            return;
        }
        double max = durationSeconds.get();
        double target = Math.max(0, max > 0 ? Math.min(seconds, max) : seconds);
        mediaPlayer.seek(Duration.seconds(target));
        currentSeconds.set(target);
    }

    public void next() {
        advance(false);
    }

    public void previous() {
        if (mediaPlayer == null && currentTrack.get() == null) {
            return;
        }
        if (mediaPlayer != null && !preparing.get() && currentSeconds.get() > 3.0) {
            seek(0);
            return;
        }
        if (playOrder.isEmpty()) {
            return;
        }

        for (int step = 1; step <= playOrder.size(); step++) {
            int candidate = orderPosition - step;
            if (candidate < 0) {
                if (playbackMode.get() == PlaybackMode.SINGLE) {
                    break;
                }
                candidate += playOrder.size();
            }
            Track track = queue.get(playOrder.get(candidate));
            if (track.isPlayable()) {
                orderPosition = candidate;
                startTrack(track);
                return;
            }
        }
        seek(0);
    }

    public void toggleMute() {
        muted.set(!muted.get());
    }

    public void setInitialState(double volume, PlaybackMode mode) {
        muted.set(false);
        volumeProperty().set(Math.max(0, Math.min(1, volume)));
        playbackMode.set(mode == null ? PlaybackMode.SHUFFLE : mode);
    }

    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        playbackGeneration++;
        cancelFlacConversion();
        flacExecutor.shutdownNow();
        preparing.set(false);
        playing.set(false);
        if (mediaPlayer != null) {
            mediaPlayer.stop();
            mediaPlayer.dispose();
            mediaPlayer = null;
        }
        queue.clear();
        playOrder.clear();
        orderPosition = -1;
        currentTrack.set(null);
    }

    private void buildOrderForStart(int selectedIndex) {
        playOrder.clear();
        for (int i = 0; i < queue.size(); i++) {
            playOrder.add(i);
        }
        if (playbackMode.get() == PlaybackMode.SHUFFLE && queue.size() > 1) {
            playOrder.remove(Integer.valueOf(selectedIndex));
            Collections.shuffle(playOrder);
            playOrder.add(0, selectedIndex);
            orderPosition = 0;
        } else {
            orderPosition = selectedIndex;
        }
    }

    private void rebuildOrderPreservingCurrent() {
        if (queue.isEmpty()) {
            playOrder.clear();
            orderPosition = -1;
            return;
        }
        Track current = currentTrack.get();
        int currentIndex = current == null ? 0 : queue.indexOf(current);
        if (currentIndex < 0) {
            currentIndex = 0;
        }
        List<Integer> remaining = new ArrayList<>();
        for (int i = 0; i < queue.size(); i++) {
            if (i != currentIndex) {
                remaining.add(i);
            }
        }
        playOrder.clear();
        if (playbackMode.get() == PlaybackMode.SHUFFLE && queue.size() > 1) {
            Collections.shuffle(remaining);
            playOrder.add(currentIndex);
            playOrder.addAll(remaining);
            orderPosition = 0;
        } else {
            for (int i = 0; i < queue.size(); i++) {
                playOrder.add(i);
            }
            orderPosition = playOrder.indexOf(currentIndex);
            if (orderPosition < 0) {
                orderPosition = 0;
            }
        }
    }

    private void playCurrentOrderEntry() {
        if (orderPosition < 0 || orderPosition >= playOrder.size()) {
            return;
        }
        int queueIndex = playOrder.get(orderPosition);
        if (queueIndex < 0 || queueIndex >= queue.size()) {
            return;
        }
        Track track = queue.get(queueIndex);
        if (!track.isPlayable()) {
            errorHandler.accept(track, "当前版本暂不支持播放 " + track.getFormat() + " 格式");
            return;
        }
        startTrack(track);
    }

    private void startTrack(Track track) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("PlaybackService must be used on the FX thread");
        }
        if (disposed) {
            return;
        }

        disposeCurrentPlayer();
        long generation = ++playbackGeneration;
        cancelFlacConversion();

        Track previous = currentTrack.get();
        if (!track.equals(previous)) {
            currentTrack.set(track);
        }
        currentSeconds.set(0);
        durationSeconds.set(Math.max(0, track.getDurationSeconds()));
        playing.set(false);
        preparing.set(false);

        if (flacTranscoder.supports(track)) {
            preparing.set(true);
            try {
                flacFuture = flacExecutor.submit(() -> prepareFlac(track, generation));
            } catch (RuntimeException e) {
                preparing.set(false);
                errorHandler.accept(track, "无法播放 " + track.displayTitle() + "：" + friendlyError(e));
            }
            return;
        }

        startMediaPlayer(track, track.getLocation(), generation);
    }

    /** FLAC 路径中运行在工作线程上的部分；结果会切回 FX 线程应用。 */
    private void prepareFlac(Track track, long generation) {
        try {
            Path wav = flacTranscoder.prepare(track);
            runOnFxThread(() -> {
                if (!isCurrentRequest(track, generation)) {
                    return;
                }
                preparing.set(false);
                startMediaPlayer(track, wav.toUri().toString(), generation);
            });
        } catch (CancellationException ignored) {
            // 新曲目切换或应用关闭打断了转换。
        } catch (Exception e) {
            runOnFxThread(() -> {
                if (!isCurrentRequest(track, generation)) {
                    return;
                }
                preparing.set(false);
                playing.set(false);
                errorHandler.accept(track, "无法播放 " + track.displayTitle() + "：" + friendlyError(e));
            });
        }
    }

    private void startMediaPlayer(Track track, String source, long generation) {
        if (!isCurrentRequest(track, generation)) {
            return;
        }
        preparing.set(false);
        try {
            Media media = new Media(source);
            MediaPlayer player = new MediaPlayer(media);
            mediaPlayer = player;
            player.setVolume(effectiveVolume());

            player.totalDurationProperty().addListener((obs, oldValue, newValue) -> {
                if (player == mediaPlayer && newValue != null && !newValue.isUnknown() && !newValue.isIndefinite()) {
                    durationSeconds.set(newValue.toSeconds());
                }
            });
            player.currentTimeProperty().addListener((obs, oldValue, newValue) -> {
                if (player == mediaPlayer && newValue != null) {
                    currentSeconds.set(newValue.toSeconds());
                }
            });
            player.setOnPlaying(() -> {
                if (player == mediaPlayer) {
                    playing.set(true);
                }
            });
            player.setOnPaused(() -> {
                if (player == mediaPlayer) {
                    playing.set(false);
                }
            });
            player.setOnStopped(() -> {
                if (player == mediaPlayer) {
                    playing.set(false);
                }
            });
            player.setOnEndOfMedia(() -> onMediaEnded(player));
            player.setOnError(() -> handleMediaError(track, player));
            player.setOnHalted(() -> handleMediaError(track, player));
            player.play();
        } catch (Exception e) {
            playing.set(false);
            errorHandler.accept(track, "无法播放 " + track.displayTitle() + "：" + friendlyError(e));
        }
    }

    private boolean isCurrentRequest(Track track, long generation) {
        return !disposed
                && generation == playbackGeneration
                && track.equals(currentTrack.get());
    }

    private static void runOnFxThread(Runnable action) {
        try {
            Platform.runLater(action);
        } catch (IllegalStateException ignored) {
            // JavaFX 工具包已经关闭。
        }
    }

    private void cancelFlacConversion() {
        Future<?> future = flacFuture;
        flacFuture = null;
        if (future != null) {
            future.cancel(true);
        }
    }

    private void onMediaEnded(MediaPlayer player) {
        if (player != mediaPlayer) {
            return;
        }
        if (playbackMode.get() == PlaybackMode.SINGLE) {
            player.seek(Duration.ZERO);
            player.play();
            return;
        }
        advance(true);
    }

    private void advance(boolean automatic) {
        if (playOrder.isEmpty()) {
            if (automatic) {
                playing.set(false);
            }
            return;
        }
        for (int step = 1; step <= playOrder.size(); step++) {
            int candidate = orderPosition + step;
            if (candidate >= playOrder.size()) {
                // 随机播放按打乱后的顺序循环，循环播放按原顺序循环；
                // 单曲循环的自动重播在 onMediaEnded 中处理，手动下一首不越过队列末尾。
                if (playbackMode.get() == PlaybackMode.SINGLE) {
                    break;
                }
                candidate %= playOrder.size();
            }
            Track track = queue.get(playOrder.get(candidate));
            if (!track.isPlayable()) {
                continue;
            }
            orderPosition = candidate;
            startTrack(track);
            return;
        }
        if (automatic) {
            playing.set(false);
            currentSeconds.set(durationSeconds.get());
        }
    }

    private void handleMediaError(Track track, MediaPlayer player) {
        if (player != mediaPlayer) {
            return;
        }
        playing.set(false);
        MediaException error = player.getError();
        String detail = error == null ? "未知播放错误" : friendlyError(error);
        errorHandler.accept(track, "播放失败：" + detail);
    }

    private String friendlyError(Throwable error) {
        if (error instanceof MediaException mediaException) {
            return switch (mediaException.getType()) {
                case MEDIA_UNSUPPORTED -> "媒体格式不受支持";
                case MEDIA_UNAVAILABLE -> "文件不可访问";
                case MEDIA_CORRUPTED -> "文件已损坏";
                default -> mediaException.getMessage() == null ? "媒体错误" : mediaException.getMessage();
            };
        }
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    private void disposeCurrentPlayer() {
        if (mediaPlayer == null) {
            return;
        }
        MediaPlayer old = mediaPlayer;
        mediaPlayer = null;
        old.stop();
        old.dispose();
    }

    private void applyVolume() {
        if (mediaPlayer != null) {
            mediaPlayer.setVolume(effectiveVolume());
        }
    }

    private double effectiveVolume() {
        return muted.get() ? 0 : Math.max(0, Math.min(1, volume.get()));
    }
}
