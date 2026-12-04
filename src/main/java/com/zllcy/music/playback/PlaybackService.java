package com.zllcy.music.playback;

import com.zllcy.music.library.WebDavConfig;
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

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * 播放队列与播放顺序控制器。
 *
 * <p>普通格式交给 JavaFX Media 播放；FLAC（或实际内容为 FLAC 但后缀错误的文件）
 * 交给 {@link FlacAudioEngine} 直接用 Java Sound 输出，不再生成 WAV 缓存。
 * 所有公开方法都必须在 JavaFX 应用线程上调用。</p>
 */
public final class PlaybackService {

    private final ObjectProperty<Track> currentTrack = new SimpleObjectProperty<>();
    private final ReadOnlyBooleanWrapper playing = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyBooleanWrapper loading = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyDoubleWrapper currentSeconds = new ReadOnlyDoubleWrapper(0);
    private final ReadOnlyDoubleWrapper durationSeconds = new ReadOnlyDoubleWrapper(0);
    private final ObjectProperty<PlaybackMode> playbackMode = new SimpleObjectProperty<>(PlaybackMode.SHUFFLE);
    private final DoubleProperty volume = new SimpleDoubleProperty(0.75);
    private final BooleanProperty muted = new SimpleBooleanProperty(false);

    private final List<Track> queue = new ArrayList<>();
    private final List<Integer> playOrder = new ArrayList<>();
    private int orderPosition = -1;
    private long playbackGeneration;
    private boolean ended;
    private boolean disposed;
    private AudioEngine engine;
    private WebDavConfig remoteSource;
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

    /** 远程歌曲正在缓冲开头部分，缓冲完成后开始出声。 */
    public ReadOnlyBooleanProperty loadingProperty() {
        return loading.getReadOnlyProperty();
    }

    public boolean isLoading() {
        return loading.get();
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

    /** 设置当前 WebDAV 音源；为 null 时远程地址仍交给 JavaFX Media 尝试播放。 */
    public void setRemoteSource(WebDavConfig remoteSource) {
        this.remoteSource = remoteSource;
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
        Track track = currentTrack.get();
        if (track == null) {
            return;
        }
        if (loading.get()) {
            // 远程歌曲仍在下载时再次点击视为取消，之后可重新点击开始播放。
            disposeCurrentEngine();
            loading.set(false);
            ended = false;
            return;
        }
        if (ended || engine == null) {
            startTrack(track);
            return;
        }
        if (playing.get()) {
            engine.pause();
        } else {
            engine.play();
        }
    }

    public void pause() {
        if (engine != null) {
            engine.pause();
        }
    }

    public void resume() {
        if (engine != null && !ended) {
            engine.play();
        }
    }

    public void seek(double seconds) {
        if (engine == null || ended) {
            return;
        }
        double max = durationSeconds.get();
        double target = Math.max(0, max > 0 ? Math.min(seconds, max) : seconds);
        engine.seek(target);
        currentSeconds.set(target);
    }

    public void next() {
        advance(false);
    }

    public void previous() {
        if (engine == null && currentTrack.get() == null) {
            return;
        }
        if (engine != null && !ended && currentSeconds.get() > 3.0) {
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
        playing.set(false);
        loading.set(false);
        AudioEngine current = engine;
        engine = null;
        if (current != null) {
            current.dispose();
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

        disposeCurrentEngine();
        long generation = ++playbackGeneration;

        Track previous = currentTrack.get();
        if (!track.equals(previous)) {
            currentTrack.set(track);
        }
        currentSeconds.set(0);
        durationSeconds.set(Math.max(0, track.getDurationSeconds()));
        playing.set(false);
        loading.set(false);
        ended = false;

        EngineCallbacks callbacks = new EngineCallbacks(track, generation);
        try {
            Path local = localPath(track);
            if (local != null && FlacContentDetector.isFlac(local)) {
                engine = new FlacAudioEngine(local,
                        Math.max(0, track.getDurationSeconds()), effectiveVolume(), callbacks);
            } else if (local == null && remoteSource != null && isHttp(track.getLocation())) {
                engine = new RemoteAudioEngine(remoteSource, track, effectiveVolume(), callbacks);
            } else {
                if (local == null && "flac".equals(track.formatKey())) {
                    throw new IOException("远程 FLAC 音频需要先配置 WebDAV 音源");
                }
                engine = new MediaAudioEngine(track.getLocation(), effectiveVolume(), callbacks);
            }
        } catch (Exception e) {
            playing.set(false);
            loading.set(false);
            errorHandler.accept(track, "无法播放 " + track.displayTitle() + "：" + friendlyError(e));
        }
    }

    private void advance(boolean automatic) {
        if (playOrder.isEmpty()) {
            if (automatic) {
                playing.set(false);
                ended = true;
            }
            return;
        }
        for (int step = 1; step <= playOrder.size(); step++) {
            int candidate = orderPosition + step;
            if (candidate >= playOrder.size()) {
                // 随机播放按打乱后的顺序循环，循环播放按原顺序循环；
                // 单曲循环的自动重播在自然结束后处理，手动下一首不越过队列末尾。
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
            ended = true;
            currentSeconds.set(durationSeconds.get());
        }
    }

    private void handleEngineEnded(Track track) {
        if (playbackMode.get() == PlaybackMode.SINGLE) {
            startTrack(track);
            return;
        }
        advance(true);
    }

    private void disposeCurrentEngine() {
        AudioEngine current = engine;
        engine = null;
        if (current != null) {
            current.dispose();
        }
    }

    private void applyVolume() {
        if (engine != null) {
            engine.setVolume(effectiveVolume());
        }
    }

    private double effectiveVolume() {
        return muted.get() ? 0 : Math.max(0, Math.min(1, volume.get()));
    }

    private boolean isCurrentRequest(Track track, long generation) {
        return !disposed
                && generation == playbackGeneration
                && track.equals(currentTrack.get());
    }

    private static boolean isHttp(String location) {
        if (location == null || location.isBlank()) {
            return false;
        }
        String value = location.toLowerCase(java.util.Locale.ROOT);
        return value.startsWith("http://") || value.startsWith("https://");
    }

    /** 把本地 file URI 解析为路径；远程地址返回 null。 */
    private static Path localPath(Track track) {
        String location = track.getLocation();
        if (location == null || location.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(location);
            if (uri.getScheme() == null) {
                return Path.of(location).toAbsolutePath();
            }
            if ("file".equalsIgnoreCase(uri.getScheme())) {
                return Path.of(uri);
            }
            return null;
        } catch (Exception e) {
            // 少数扫描结果可能直接保存了 Windows 路径而不是 URI。
            try {
                return Path.of(location).toAbsolutePath();
            } catch (Exception ignored) {
                return null;
            }
        }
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

    private static String friendlyError(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            return error.getClass().getSimpleName();
        }
        return message;
    }

    private final class EngineCallbacks implements AudioEngine.Listener {

        private final Track track;
        private final long generation;

        private EngineCallbacks(Track track, long generation) {
            this.track = track;
            this.generation = generation;
        }

        @Override
        public void onDuration(double seconds) {
            runOnFxThread(() -> {
                if (isCurrentRequest(track, generation) && seconds > 0) {
                    durationSeconds.set(seconds);
                    // 远程歌曲没有预先读取标签，播放时补全时长，退出或下次扫描时写入缓存。
                    if (track.getDurationSeconds() <= 0) {
                        track.setDurationSeconds(seconds);
                    }
                }
            });
        }

        @Override
        public void onPlaying(boolean value) {
            runOnFxThread(() -> {
                if (isCurrentRequest(track, generation)) {
                    playing.set(value);
                }
            });
        }

        @Override
        public void onLoading(boolean value) {
            runOnFxThread(() -> {
                if (isCurrentRequest(track, generation)) {
                    loading.set(value);
                }
            });
        }

        @Override
        public void onPosition(double seconds) {
            runOnFxThread(() -> {
                if (isCurrentRequest(track, generation)) {
                    currentSeconds.set(Math.max(0, seconds));
                }
            });
        }

        @Override
        public void onEnded() {
            runOnFxThread(() -> {
                if (isCurrentRequest(track, generation)) {
                    handleEngineEnded(track);
                }
            });
        }

        @Override
        public void onError(String message) {
            runOnFxThread(() -> {
                if (isCurrentRequest(track, generation)) {
                    playing.set(false);
                    // 释放失败的后端，用户再次点击播放时可以重新建立下载或代理。
                    disposeCurrentEngine();
                    ended = true;
                    errorHandler.accept(track, "无法播放 " + track.displayTitle() + "：" + message);
                }
            });
        }
    }
}
