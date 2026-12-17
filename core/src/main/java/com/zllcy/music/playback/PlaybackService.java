package com.zllcy.music.playback;

import com.zllcy.music.util.TextUtils;

import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.model.PlaybackMode;
import com.zllcy.music.model.Track;

import java.net.URI;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;

/**
 * 播放队列与播放状态机，不依赖任何界面框架或具体音频后端。
 *
 * <p>具体播放由注入的 {@link AudioEngineFactory} 创建；播放后端回调通过
 * {@code callbackExecutor} 串行投递到调用线程（桌面端为 JavaFX 应用线程）。
 * 所有公开方法都必须在与执行器对应的线程上调用。</p>
 */
public final class PlaybackService {

    /** 播放状态变化监听。核心层只维护普通状态字段，界面自行同步到属性或状态容器。 */
    public interface Listener {
        default void onCurrentTrackChanged(Track track) {
        }

        default void onPlayingChanged(boolean playing) {
        }

        default void onLoadingChanged(boolean loading) {
        }

        default void onPositionChanged(double seconds) {
        }

        default void onDurationChanged(double seconds) {
        }

        default void onPlaybackModeChanged(PlaybackMode mode) {
        }

        default void onVolumeChanged(double volume) {
        }

        default void onMutedChanged(boolean muted) {
        }
    }

    private final AudioEngineFactory engineFactory;
    private final Executor callbackExecutor;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private Track currentTrack;
    private boolean playing;
    private boolean loading;
    private double currentSeconds;
    private double durationSeconds;
    private PlaybackMode playbackMode = PlaybackMode.SHUFFLE;
    private double volume = 0.75;
    private boolean muted;

    private final List<Track> queue = new ArrayList<>();
    private final List<Integer> playOrder = new ArrayList<>();
    private int orderPosition = -1;
    private long playbackGeneration;
    private boolean ended;
    private boolean disposed;
    private AudioEngine engine;
    private WebDavConfig remoteSource;
    private BiConsumer<Track, String> errorHandler = (track, message) -> System.err.println(message);

    public PlaybackService(AudioEngineFactory engineFactory, Executor callbackExecutor) {
        this.engineFactory = Objects.requireNonNull(engineFactory, "engineFactory");
        this.callbackExecutor = Objects.requireNonNull(callbackExecutor, "callbackExecutor");
    }

    public void addListener(Listener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public Track getCurrentTrack() {
        return currentTrack;
    }

    public boolean isPlaying() {
        return playing;
    }

    /** 远程歌曲正在缓冲开头部分，缓冲完成后开始出声。 */
    public boolean isLoading() {
        return loading;
    }

    public double getCurrentSeconds() {
        return currentSeconds;
    }

    public double getDurationSeconds() {
        return durationSeconds;
    }

    public PlaybackMode getPlaybackMode() {
        return playbackMode;
    }

    public double getVolume() {
        return volume;
    }

    public boolean isMuted() {
        return muted;
    }

    public void setErrorHandler(BiConsumer<Track, String> errorHandler) {
        this.errorHandler = errorHandler == null
                ? (track, message) -> System.err.println(message)
                : errorHandler;
    }

    /** 设置当前 WebDAV 音源；为 null 时远程地址仍交给平台播放后端尝试播放。 */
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
        Track track = currentTrack;
        if (track == null) {
            return;
        }
        if (loading) {
            // 远程歌曲仍在下载时再次点击视为取消，之后可重新点击开始播放。
            disposeCurrentEngine();
            setLoading(false);
            ended = false;
            return;
        }
        if (ended || engine == null) {
            startTrack(track);
            return;
        }
        if (playing) {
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
        double max = durationSeconds;
        double target = Math.max(0, max > 0 ? Math.min(seconds, max) : seconds);
        engine.seek(target);
        setCurrentSeconds(target);
    }

    public void next() {
        advance(false);
    }

    public void previous() {
        if (engine == null && currentTrack == null) {
            return;
        }
        if (engine != null && !ended && currentSeconds > 3.0) {
            seek(0);
            return;
        }
        if (playOrder.isEmpty()) {
            return;
        }

        for (int step = 1; step <= playOrder.size(); step++) {
            int candidate = orderPosition - step;
            if (candidate < 0) {
                if (playbackMode == PlaybackMode.SINGLE) {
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
        setMuted(!muted);
    }

    public void setPlaybackMode(PlaybackMode mode) {
        PlaybackMode next = mode == null ? PlaybackMode.SHUFFLE : mode;
        if (playbackMode == next) {
            return;
        }
        playbackMode = next;
        rebuildOrderPreservingCurrent();
        notifyListeners(listener -> listener.onPlaybackModeChanged(next));
    }

    public void setVolume(double value) {
        double next = Math.max(0, Math.min(1, value));
        if (Double.compare(volume, next) == 0) {
            return;
        }
        volume = next;
        applyVolume();
        notifyListeners(listener -> listener.onVolumeChanged(next));
    }

    public void setMuted(boolean value) {
        if (muted == value) {
            return;
        }
        muted = value;
        applyVolume();
        notifyListeners(listener -> listener.onMutedChanged(value));
    }

    public void setInitialState(double volume, PlaybackMode mode) {
        setMuted(false);
        setVolume(Math.max(0, Math.min(1, volume)));
        setPlaybackMode(mode == null ? PlaybackMode.SHUFFLE : mode);
    }

    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        playbackGeneration++;
        setPlaying(false);
        setLoading(false);
        AudioEngine current = engine;
        engine = null;
        if (current != null) {
            current.dispose();
        }
        queue.clear();
        playOrder.clear();
        orderPosition = -1;
        setCurrentTrack(null);
    }

    private void setCurrentTrack(Track track) {
        if (Objects.equals(currentTrack, track)) {
            return;
        }
        currentTrack = track;
        notifyListeners(listener -> listener.onCurrentTrackChanged(track));
    }

    private void setPlaying(boolean value) {
        if (playing == value) {
            return;
        }
        playing = value;
        notifyListeners(listener -> listener.onPlayingChanged(value));
    }

    private void setLoading(boolean value) {
        if (loading == value) {
            return;
        }
        loading = value;
        notifyListeners(listener -> listener.onLoadingChanged(value));
    }

    private void setCurrentSeconds(double value) {
        if (Double.compare(currentSeconds, value) == 0) {
            return;
        }
        currentSeconds = value;
        notifyListeners(listener -> listener.onPositionChanged(value));
    }

    private void setDurationSeconds(double value) {
        if (Double.compare(durationSeconds, value) == 0) {
            return;
        }
        durationSeconds = value;
        notifyListeners(listener -> listener.onDurationChanged(value));
    }

    private void notifyListeners(java.util.function.Consumer<Listener> notification) {
        for (Listener listener : listeners) {
            notification.accept(listener);
        }
    }

    private void buildOrderForStart(int selectedIndex) {
        playOrder.clear();
        for (int i = 0; i < queue.size(); i++) {
            playOrder.add(i);
        }
        if (playbackMode == PlaybackMode.SHUFFLE && queue.size() > 1) {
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
        Track current = currentTrack;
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
        if (playbackMode == PlaybackMode.SHUFFLE && queue.size() > 1) {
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
        if (disposed) {
            return;
        }

        disposeCurrentEngine();
        long generation = ++playbackGeneration;

        Track previous = currentTrack;
        if (!track.equals(previous)) {
            setCurrentTrack(track);
        }
        setCurrentSeconds(0);
        setDurationSeconds(Math.max(0, track.getDurationSeconds()));
        setPlaying(false);
        setLoading(false);
        ended = false;

        EngineCallbacks callbacks = new EngineCallbacks(track, generation);
        try {
            Path local = localPath(track);
            AudioEngine created = engineFactory.create(track, local, remoteSource,
                    effectiveVolume(), callbacks);
            if (created == null) {
                throw new IllegalStateException("播放后端创建失败");
            }
            engine = created;
        } catch (Exception e) {
            setPlaying(false);
            setLoading(false);
            errorHandler.accept(track, "无法播放 " + track.displayTitle() + "：" + friendlyError(e));
        }
    }

    private void advance(boolean automatic) {
        if (playOrder.isEmpty()) {
            if (automatic) {
                setPlaying(false);
                ended = true;
            }
            return;
        }
        for (int step = 1; step <= playOrder.size(); step++) {
            int candidate = orderPosition + step;
            if (candidate >= playOrder.size()) {
                // 随机播放按打乱后的顺序循环，循环播放按原顺序循环；
                // 单曲循环的自动重播在自然结束后处理，手动下一首不越过队列末尾。
                if (playbackMode == PlaybackMode.SINGLE) {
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
            setPlaying(false);
            ended = true;
            setCurrentSeconds(durationSeconds);
        }
    }

    private void handleEngineEnded(Track track) {
        if (playbackMode == PlaybackMode.SINGLE) {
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
        return muted ? 0 : Math.max(0, Math.min(1, volume));
    }

    private boolean isCurrentRequest(Track track, long generation) {
        return !disposed
                && generation == playbackGeneration
                && track.equals(currentTrack);
    }

    /** 把本地 file URI 解析为路径；远程地址返回 null。 */
    private static Path localPath(Track track) {
        String location = track.getLocation();
        if (location == null || TextUtils.isBlank(location)) {
            return null;
        }
        try {
            URI uri = URI.create(location);
            if (uri.getScheme() == null) {
                return Paths.get(location).toAbsolutePath();
            }
            if ("file".equalsIgnoreCase(uri.getScheme())) {
                return Paths.get(uri);
            }
            return null;
        } catch (Exception e) {
            // 少数扫描结果可能直接保存了 Windows 路径而不是 URI。
            try {
                return Paths.get(location).toAbsolutePath();
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    private void dispatch(Runnable action) {
        callbackExecutor.execute(action);
    }

    private static String friendlyError(Throwable error) {
        String message = error.getMessage();
        if (message == null || TextUtils.isBlank(message)) {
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
            dispatch(() -> {
                if (isCurrentRequest(track, generation) && seconds > 0) {
                    setDurationSeconds(seconds);
                    // 远程歌曲没有预先读取标签，播放时补全时长，退出或下次扫描时写入缓存。
                    if (track.getDurationSeconds() <= 0) {
                        track.setDurationSeconds(seconds);
                    }
                }
            });
        }

        @Override
        public void onPlaying(boolean value) {
            dispatch(() -> {
                if (isCurrentRequest(track, generation)) {
                    setPlaying(value);
                }
            });
        }

        @Override
        public void onLoading(boolean value) {
            dispatch(() -> {
                if (isCurrentRequest(track, generation)) {
                    setLoading(value);
                }
            });
        }

        @Override
        public void onPosition(double seconds) {
            dispatch(() -> {
                if (isCurrentRequest(track, generation)) {
                    setCurrentSeconds(Math.max(0, seconds));
                }
            });
        }

        @Override
        public void onEnded() {
            dispatch(() -> {
                if (isCurrentRequest(track, generation)) {
                    handleEngineEnded(track);
                }
            });
        }

        @Override
        public void onError(String message) {
            dispatch(() -> {
                if (isCurrentRequest(track, generation)) {
                    setPlaying(false);
                    // 释放失败的后端，用户再次点击播放时可以重新建立下载或代理。
                    disposeCurrentEngine();
                    ended = true;
                    errorHandler.accept(track, "无法播放 " + track.displayTitle() + "：" + message);
                }
            });
        }
    }
}
