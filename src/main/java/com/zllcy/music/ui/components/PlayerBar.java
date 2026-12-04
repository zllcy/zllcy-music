package com.zllcy.music.ui.components;

import com.zllcy.music.library.FavoritesService;
import com.zllcy.music.model.PlaybackMode;
import com.zllcy.music.model.Track;
import com.zllcy.music.playback.PlaybackService;
import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.UiUtils;
import com.zllcy.music.ui.controls.SeekBar;
import javafx.collections.SetChangeListener;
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
    private final FavoritesService favorites;

    private final ArtworkView artwork = new ArtworkView(46, 9);
    private final Label titleLabel = UiUtils.label("未在播放", "mini-title");
    private final Label artistLabel = UiUtils.label("选择一首歌曲开始", "mini-artist");

    private final Button modeButton = transportButton(Icons.Glyph.SHUFFLE, 15, "播放模式");
    private final Button previousButton = transportButton(Icons.Glyph.PREVIOUS, 16, "上一首");
    private final Button playButton = UiUtils.iconButton(Icons.Glyph.PLAY, 18, 38, "播放");
    private final Button nextButton = transportButton(Icons.Glyph.NEXT, 16, "下一首");
    private final Button favoriteButton = transportButton(Icons.Glyph.HEART, 16, "喜欢");
    private final Button muteButton = UiUtils.iconButton(Icons.Glyph.VOLUME, 16, 28, "静音");

    private final SeekBar seekBar = new SeekBar();
    private final Label elapsedLabel = UiUtils.label("0:00", "time-label");
    private final Label totalLabel = UiUtils.label("--:--", "time-label", "total");
    private final Slider volumeSlider = new Slider(0, 1, 0.75);

    private Runnable onPlayRequest = () -> { };

    public PlayerBar(PlaybackService playback, FavoritesService favorites) {
        this.playback = playback;
        this.favorites = favorites;
        getStyleClass().add("player-bar");
        setPadding(new Insets(8, 16, 8, 16));
        setMinHeight(64);

        playButton.getStyleClass().add("play-button");
        // 播放模式始终是三种模式之一，用高亮颜色表示该按钮当前生效。
        modeButton.getStyleClass().addAll("transport-button", "active");
        previousButton.getStyleClass().add("transport-button");
        nextButton.getStyleClass().add("transport-button");
        favoriteButton.getStyleClass().add("transport-button");

        VBox center = buildTransport();
        setLeft(buildInfoBox());
        setCenter(center);
        setRight(buildVolumeBox());
        BorderPane.setMargin(center, new Insets(0, 18, 0, 18));

        modeButton.setOnAction(event -> {
            PlaybackMode mode = playback.getPlaybackMode();
            playback.playbackModeProperty().set(
                    mode == null ? PlaybackMode.SHUFFLE : mode.next());
        });
        previousButton.setOnAction(event -> playback.previous());
        playButton.setOnAction(event -> onPlayRequest.run());
        nextButton.setOnAction(event -> playback.next());
        favoriteButton.setOnAction(event -> favorites.toggle(playback.getCurrentTrack()));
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
            updateFavoriteState();
            updateProgress();
        });
        favorites.locations().addListener((SetChangeListener<String>) change -> updateFavoriteState());
        playback.playingProperty().addListener((obs, oldValue, newValue) -> updatePlayState());
        playback.loadingProperty().addListener((obs, oldValue, newValue) -> {
            updatePlayState();
            updateArtistLabel();
        });
        playback.currentSecondsProperty().addListener((obs, oldValue, newValue) -> updateProgress());
        playback.durationSecondsProperty().addListener((obs, oldValue, newValue) -> updateProgress());
        playback.playbackModeProperty().addListener((obs, oldValue, newValue) -> updatePlaybackModeState());
        playback.mutedProperty().addListener((obs, oldValue, newValue) -> updateMuteState());
        seekBar.scrubbingProperty().addListener((obs, oldValue, newValue) -> {
            if (!newValue) {
                updateProgress();
            }
        });

        updateTrack(playback.getCurrentTrack());
        updateFavoriteState();
        updatePlayState();
        updatePlaybackModeState();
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
        HBox controls = new HBox(8, modeButton, previousButton, playButton, nextButton, favoriteButton);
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
        UiUtils.installTooltip(titleLabel, track.displayTitle());
        updateArtistLabel();
    }

    private void updateArtistLabel() {
        Track track = playback.getCurrentTrack();
        if (track == null) {
            return;
        }
        if (playback.isLoading()) {
            artistLabel.setText("正在缓冲远程音频…");
            UiUtils.installTooltip(artistLabel, "正在缓冲开头部分，下载会在后台继续");
            return;
        }
        artistLabel.setText(track.displayArtist());
        UiUtils.installTooltip(artistLabel, track.displayArtist());
    }

    private void updatePlayState() {
        if (playback.isLoading()) {
            playButton.setGraphic(Icons.view(Icons.Glyph.CLOSE, 15));
            UiUtils.installTooltip(playButton, "取消缓冲");
            playButton.setAccessibleText("取消缓冲");
            return;
        }
        boolean playing = playback.isPlaying();
        playButton.setGraphic(Icons.view(playing ? Icons.Glyph.PAUSE : Icons.Glyph.PLAY, 18));
        UiUtils.installTooltip(playButton, playing ? "暂停" : "播放");
        playButton.setAccessibleText(playing ? "暂停" : "播放");
    }

    private void updateFavoriteState() {
        Track track = playback.getCurrentTrack();
        boolean liked = favorites.isFavorite(track);
        String action = liked ? "取消喜欢" : "添加到我喜欢的";
        favoriteButton.setDisable(track == null);
        favoriteButton.setGraphic(Icons.view(
                liked ? Icons.Glyph.HEART_FILLED : Icons.Glyph.HEART, 16));
        toggleStyle(favoriteButton, "active", liked);
        UiUtils.installTooltip(favoriteButton, action);
        favoriteButton.setAccessibleText(action);
    }

    private void updatePlaybackModeState() {
        PlaybackMode mode = playback.getPlaybackMode();
        if (mode == null) {
            mode = PlaybackMode.SHUFFLE;
        }
        Icons.Glyph glyph = switch (mode) {
            case SHUFFLE -> Icons.Glyph.SHUFFLE;
            case LOOP -> Icons.Glyph.REPEAT;
            case SINGLE -> Icons.Glyph.REPEAT_ONE;
        };
        modeButton.setGraphic(Icons.view(glyph, 15));
        modeButton.setAccessibleText("播放模式：" + mode.displayName());
        UiUtils.installTooltip(modeButton, "播放模式：" + mode.displayName() + "（点击切换）");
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
        seekBar.setDisable(playback.getCurrentTrack() == null);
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
