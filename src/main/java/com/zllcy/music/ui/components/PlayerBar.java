package com.zllcy.music.ui.components;

import com.zllcy.music.model.RepeatMode;
import com.zllcy.music.model.Track;
import com.zllcy.music.playback.PlaybackService;
import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.UiUtils;
import com.zllcy.music.ui.controls.SeekBar;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * 浮动的底部播放控制栏：迷你曲目信息、播放控制、进度条和音量。
 * 它只转发用户意图，队列管理仍由 {@link PlaybackService} 负责。
 */
public final class PlayerBar extends BorderPane {

    private final PlaybackService playback;

    private final ArtworkView artwork = new ArtworkView(46, 9);
    private final Label titleLabel = UiUtils.label("未在播放", "mini-title");
    private final Label artistLabel = UiUtils.label("选择一首歌曲开始", "mini-artist");

    private final Button shuffleButton = transportButton(Icons.Glyph.SHUFFLE, 15, "随机播放");
    private final Button previousButton = transportButton(Icons.Glyph.PREVIOUS, 16, "上一首");
    private final Button playButton = UiUtils.iconButton(Icons.Glyph.PLAY, 18, 38, "播放");
    private final Button nextButton = transportButton(Icons.Glyph.NEXT, 16, "下一首");
    private final Button repeatButton = transportButton(Icons.Glyph.REPEAT, 15, "循环模式");
    private final Button muteButton = UiUtils.iconButton(Icons.Glyph.VOLUME, 16, 28, "静音");

    private final SeekBar seekBar = new SeekBar();
    private final Label elapsedLabel = UiUtils.label("0:00", "time-label");
    private final Label totalLabel = UiUtils.label("--:--", "time-label", "total");
    private final Slider volumeSlider = new Slider(0, 1, 0.75);

    private Runnable onPlayRequest = () -> { };

    public PlayerBar(PlaybackService playback) {
        this.playback = playback;
        getStyleClass().add("player-bar");
        setPadding(new Insets(8, 16, 8, 16));
        setMinHeight(64);

        playButton.getStyleClass().add("play-button");
        shuffleButton.getStyleClass().add("transport-button");
        previousButton.getStyleClass().add("transport-button");
        nextButton.getStyleClass().add("transport-button");
        repeatButton.getStyleClass().add("transport-button");

        VBox center = buildTransport();
        setLeft(buildInfoBox());
        setCenter(center);
        setRight(buildVolumeBox());
        BorderPane.setMargin(center, new Insets(0, 18, 0, 18));

        shuffleButton.setOnAction(event -> {
            playback.shuffleProperty().set(!playback.shuffleProperty().get());
            updateShuffleState();
        });
        previousButton.setOnAction(event -> playback.previous());
        playButton.setOnAction(event -> onPlayRequest.run());
        nextButton.setOnAction(event -> playback.next());
        repeatButton.setOnAction(event -> {
            RepeatMode next = playback.repeatModeProperty().get().next();
            playback.repeatModeProperty().set(next);
            updateRepeatState();
        });
        muteButton.setOnAction(event -> playback.toggleMute());

        volumeSlider.getStyleClass().add("volume-slider");
        volumeSlider.setFocusTraversable(false);
        volumeSlider.setPrefWidth(96);
        volumeSlider.setMinWidth(60);
        volumeSlider.setMaxWidth(112);
        volumeSlider.valueProperty().bindBidirectional(playback.volumeProperty());
        UiUtils.installTooltip(volumeSlider, "音量");

        seekBar.setOnPreview(fraction -> {
            double duration = currentDuration();
            elapsedLabel.setText(UiUtils.formatTime(fraction * duration));
        });
        seekBar.setOnSeek(fraction -> {
            double duration = currentDuration();
            if (duration > 0) {
                playback.seek(fraction * duration);
            }
        });
        seekBar.setDisable(true);

        playback.currentTrackProperty().addListener((obs, oldTrack, newTrack) -> {
            updateTrack(newTrack);
            updateProgress();
        });
        playback.playingProperty().addListener((obs, oldValue, newValue) -> updatePlayState());
        playback.preparingProperty().addListener((obs, oldValue, newValue) -> {
            updateTrack(playback.getCurrentTrack());
            updatePlayState();
            updateProgress();
        });
        playback.currentSecondsProperty().addListener((obs, oldValue, newValue) -> updateProgress());
        playback.durationSecondsProperty().addListener((obs, oldValue, newValue) -> updateProgress());
        playback.shuffleProperty().addListener((obs, oldValue, newValue) -> updateShuffleState());
        playback.repeatModeProperty().addListener((obs, oldValue, newValue) -> updateRepeatState());
        playback.mutedProperty().addListener((obs, oldValue, newValue) -> updateMuteState());
        seekBar.scrubbingProperty().addListener((obs, oldValue, newValue) -> {
            if (!newValue) {
                updateProgress();
            }
        });

        updateTrack(playback.getCurrentTrack());
        updatePlayState();
        updateShuffleState();
        updateRepeatState();
        updateMuteState();
        updateProgress();
    }

    public void setOnPlayRequest(Runnable handler) {
        onPlayRequest = handler == null ? () -> { } : handler;
    }

    private HBox buildInfoBox() {
        titleLabel.setMaxWidth(220);
        titleLabel.setEllipsisString("…");
        artistLabel.setMaxWidth(220);
        artistLabel.setEllipsisString("…");
        VBox text = new VBox(2, titleLabel, artistLabel);
        text.setAlignment(Pos.CENTER_LEFT);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);

        HBox box = new HBox(11, artwork, text);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("mini-track");
        box.setMinWidth(190);
        box.setPrefWidth(252);
        box.setMaxWidth(272);
        return box;
    }

    private VBox buildTransport() {
        HBox controls = new HBox(8, shuffleButton, previousButton, playButton, nextButton, repeatButton);
        controls.setAlignment(Pos.CENTER);
        HBox.setMargin(playButton, new Insets(0, 3, 0, 3));

        elapsedLabel.setMinWidth(42);
        elapsedLabel.setAlignment(Pos.CENTER_RIGHT);
        totalLabel.setMinWidth(42);
        totalLabel.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(seekBar, Priority.ALWAYS);
        HBox seekRow = new HBox(9, elapsedLabel, seekBar, totalLabel);
        seekRow.setAlignment(Pos.CENTER);
        seekRow.getStyleClass().add("seek-row");

        VBox box = new VBox(1, controls, seekRow);
        box.setAlignment(Pos.CENTER);
        box.setMinWidth(260);
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private HBox buildVolumeBox() {
        HBox box = new HBox(5, muteButton, volumeSlider);
        box.setAlignment(Pos.CENTER_RIGHT);
        box.setMinWidth(136);
        box.setMaxWidth(168);
        return box;
    }

    private void updateTrack(Track track) {
        if (track == null) {
            artwork.setArtwork(null);
            titleLabel.setText("未在播放");
            artistLabel.setText("选择一首歌曲开始");
            UiUtils.installTooltip(titleLabel, "未在播放");
            UiUtils.installTooltip(artistLabel, "从资料库中选择一首歌曲");
            return;
        }
        artwork.setArtwork(track);
        titleLabel.setText(track.displayTitle());
        boolean preparing = playback.isPreparing();
        String artist = preparing ? "正在准备 FLAC 音频…" : track.displayArtist();
        artistLabel.setText(artist);
        UiUtils.installTooltip(titleLabel, track.displayTitle());
        UiUtils.installTooltip(artistLabel,
                preparing ? "正在后台解码 FLAC，请稍候…" : track.displayArtist());
    }

    private void updatePlayState() {
        boolean preparing = playback.isPreparing();
        boolean playing = playback.isPlaying();
        playButton.setDisable(preparing);
        playButton.setGraphic(Icons.view(playing ? Icons.Glyph.PAUSE : Icons.Glyph.PLAY, 18));
        UiUtils.installTooltip(playButton, preparing ? "正在准备 FLAC 音频…" : playing ? "暂停" : "播放");
        playButton.setAccessibleText(preparing ? "正在准备 FLAC 音频" : playing ? "暂停" : "播放");
    }

    private void updateShuffleState() {
        boolean active = playback.shuffleProperty().get();
        toggleStyle(shuffleButton, "active", active);
        UiUtils.installTooltip(shuffleButton, active ? "随机播放：已开启" : "随机播放：已关闭");
    }

    private void updateRepeatState() {
        RepeatMode mode = playback.repeatModeProperty().get();
        if (mode == null) {
            mode = RepeatMode.OFF;
        }
        repeatButton.setGraphic(Icons.view(
                mode == RepeatMode.ONE ? Icons.Glyph.REPEAT_ONE : Icons.Glyph.REPEAT, 15));
        toggleStyle(repeatButton, "active", mode != RepeatMode.OFF);
        UiUtils.installTooltip(repeatButton, "循环模式：" + mode.displayName());
    }

    private void updateMuteState() {
        boolean muted = playback.isMuted();
        muteButton.setGraphic(Icons.view(muted ? Icons.Glyph.MUTE : Icons.Glyph.VOLUME, 16));
        toggleStyle(muteButton, "active", muted);
        UiUtils.installTooltip(muteButton, muted ? "取消静音" : "静音");
    }

    private void updateProgress() {
        if (seekBar.isScrubbing()) {
            return;
        }
        double duration = currentDuration();
        double current = playback.getCurrentSeconds();
        totalLabel.setText(duration > 0 ? UiUtils.formatTime(duration) : "--:--");
        elapsedLabel.setText(UiUtils.formatTime(current));
        seekBar.setFraction(duration > 0 ? Math.max(0, Math.min(1, current / duration)) : 0);
        seekBar.setDisable(playback.getCurrentTrack() == null || playback.isPreparing());
    }

    private double currentDuration() {
        double duration = playback.getDurationSeconds();
        if (duration <= 0 && playback.getCurrentTrack() != null) {
            duration = playback.getCurrentTrack().getDurationSeconds();
        }
        return Math.max(0, duration);
    }

    private static void toggleStyle(Button button, String styleClass, boolean active) {
        if (active) {
            if (!button.getStyleClass().contains(styleClass)) {
                button.getStyleClass().add(styleClass);
            }
        } else {
            button.getStyleClass().remove(styleClass);
        }
    }

    private static Button transportButton(Icons.Glyph glyph, double iconSize, String tooltip) {
        Button button = UiUtils.iconButton(glyph, iconSize, 30, tooltip);
        button.setFocusTraversable(false);
        return button;
    }
}
