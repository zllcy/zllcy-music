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

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;

/**
 * 桌面端 JavaFX 适配层：把核心 {@link PlaybackService} 的普通状态与监听回调
 * 同步为 UI 现有的 JavaFX 属性，同时把 UI 对属性的写入转发回核心状态机。
 */
public final class FxPlaybackService {

    /** 把核心回调投递到 JavaFX 应用线程。 */
    private static final Executor FX_EXECUTOR = command -> {
        if (Platform.isFxApplicationThread()) {
            command.run();
            return;
        }
        try {
            Platform.runLater(command);
        } catch (IllegalStateException ignored) {
            // JavaFX 工具包已经关闭。
        }
    };

    private final PlaybackService core;

    private final ObjectProperty<Track> currentTrack = new SimpleObjectProperty<>();
    private final ReadOnlyBooleanWrapper playing = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyBooleanWrapper loading = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyDoubleWrapper currentSeconds = new ReadOnlyDoubleWrapper(0);
    private final ReadOnlyDoubleWrapper durationSeconds = new ReadOnlyDoubleWrapper(0);
    private final ObjectProperty<PlaybackMode> playbackMode =
            new SimpleObjectProperty<>(PlaybackMode.SHUFFLE);
    private final DoubleProperty volume = new SimpleDoubleProperty(0.75);
    private final BooleanProperty muted = new SimpleBooleanProperty(false);

    public FxPlaybackService(PlaybackService core) {
        this.core = Objects.requireNonNull(core, "core");
        syncProperties();

        playbackMode.addListener((obs, oldValue, newValue) -> {
            if (newValue == null) {
                playbackMode.set(core.getPlaybackMode());
                return;
            }
            if (newValue != core.getPlaybackMode()) {
                core.setPlaybackMode(newValue);
            }
        });
        volume.addListener((obs, oldValue, newValue) -> {
            if (Double.compare(newValue.doubleValue(), core.getVolume()) != 0) {
                core.setVolume(newValue.doubleValue());
            }
        });
        muted.addListener((obs, oldValue, newValue) -> {
            if (newValue.booleanValue() != core.isMuted()) {
                core.setMuted(newValue.booleanValue());
            }
        });

        core.addListener(new PlaybackService.Listener() {
            @Override
            public void onCurrentTrackChanged(Track track) {
                currentTrack.set(track);
            }

            @Override
            public void onPlayingChanged(boolean value) {
                playing.set(value);
            }

            @Override
            public void onLoadingChanged(boolean value) {
                loading.set(value);
            }

            @Override
            public void onPositionChanged(double seconds) {
                currentSeconds.set(seconds);
            }

            @Override
            public void onDurationChanged(double seconds) {
                durationSeconds.set(seconds);
            }

            @Override
            public void onPlaybackModeChanged(PlaybackMode mode) {
                if (playbackMode.get() != mode) {
                    playbackMode.set(mode);
                }
            }

            @Override
            public void onVolumeChanged(double value) {
                if (Double.compare(volume.get(), value) != 0) {
                    volume.set(value);
                }
            }

            @Override
            public void onMutedChanged(boolean value) {
                if (muted.get() != value) {
                    muted.set(value);
                }
            }
        });
    }

    public static Executor fxExecutor() {
        return FX_EXECUTOR;
    }

    private void syncProperties() {
        currentTrack.set(core.getCurrentTrack());
        playing.set(core.isPlaying());
        loading.set(core.isLoading());
        currentSeconds.set(core.getCurrentSeconds());
        durationSeconds.set(core.getDurationSeconds());
        playbackMode.set(core.getPlaybackMode());
        volume.set(core.getVolume());
        muted.set(core.isMuted());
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

    public double getVolume() {
        return volume.get();
    }

    public BooleanProperty mutedProperty() {
        return muted;
    }

    public boolean isMuted() {
        return muted.get();
    }

    public void setErrorHandler(BiConsumer<Track, String> errorHandler) {
        core.setErrorHandler(errorHandler);
    }

    public void setRemoteSource(WebDavConfig remoteSource) {
        core.setRemoteSource(remoteSource);
    }

    public void playFrom(List<Track> tracks, Track selected) {
        core.playFrom(tracks, selected);
    }

    public void togglePlayPause() {
        core.togglePlayPause();
    }

    public void pause() {
        core.pause();
    }

    public void resume() {
        core.resume();
    }

    public void seek(double seconds) {
        core.seek(seconds);
    }

    public void next() {
        core.next();
    }

    public void previous() {
        core.previous();
    }

    public void toggleMute() {
        core.toggleMute();
    }

    public void setInitialState(double volume, PlaybackMode mode) {
        core.setInitialState(volume, mode);
        syncProperties();
    }

    public void dispose() {
        core.dispose();
    }
}
