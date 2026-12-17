package com.zllcy.music.ui.components;

import com.zllcy.music.lyrics.LyricsParser;
import com.zllcy.music.model.Lyrics;
import com.zllcy.music.model.Track;
import com.zllcy.music.playback.FxPlaybackService;
import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.UiUtils;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;

public final class NowPlayingPane extends VBox {

    private final FxPlaybackService playback;
    private final ExecutorService ioExecutor;

    private final ArtworkView artwork = new ArtworkView(236, 18);
    private final StackPane coverWrap = new StackPane(artwork);
    private final Label titleLabel = UiUtils.label("未在播放", "np-title");
    private final Label artistLabel = UiUtils.label("从资料库中选择一首歌曲", "np-artist");
    private final Label albumLabel = UiUtils.label("", "np-album");
    private final Label formatBadge = UiUtils.label("", "mini-badge", "format-badge");
    private final Label lyricsBadge = UiUtils.label("LRC", "mini-badge");
    private final Label lyricsStatus = UiUtils.label("等待播放", "lyrics-status");
    private final LyricsView lyricsView;
    private final HBox headerWave;
    private final AtomicLong lyricRequest = new AtomicLong();

    public NowPlayingPane(FxPlaybackService playback, ExecutorService ioExecutor) {
        this.playback = playback;
        this.ioExecutor = ioExecutor;
        getStyleClass().add("now-playing");
        setPrefWidth(360);
        setMinWidth(318);
        setMaxWidth(390);
        setPadding(new Insets(18, 20, 14, 20));

        Label nowPlayingLabel = UiUtils.label("正在播放", "eyebrow");
        headerWave = new HBox(7, Icons.view(Icons.Glyph.WAVE, 14, "np-wave"), nowPlayingLabel);
        headerWave.getStyleClass().add("np-wave-row");
        headerWave.setAlignment(Pos.CENTER_LEFT);
        HBox header = new HBox(headerWave, UiUtils.spacer(), formatBadge);
        header.setAlignment(Pos.CENTER_LEFT);
        formatBadge.setVisible(false);
        formatBadge.setManaged(false);

        coverWrap.getStyleClass().add("cover-wrap");
        coverWrap.setMinHeight(238);
        coverWrap.setPrefHeight(238);
        coverWrap.setMaxHeight(238);

        titleLabel.setWrapText(false);
        titleLabel.setMaxWidth(Double.MAX_VALUE);
        titleLabel.setEllipsisString("…");
        artistLabel.setMaxWidth(Double.MAX_VALUE);
        artistLabel.setEllipsisString("…");
        albumLabel.setMaxWidth(Double.MAX_VALUE);
        albumLabel.setEllipsisString("…");
        albumLabel.setManaged(false);
        albumLabel.setVisible(false);

        VBox meta = new VBox(3, titleLabel, artistLabel, albumLabel);
        meta.getStyleClass().add("np-meta");
        meta.setPadding(new Insets(0, 2, 0, 2));

        Region divider = new Region();
        divider.getStyleClass().add("np-divider");

        Label lyricsHeading = UiUtils.label("歌词", "section-heading");
        lyricsBadge.setVisible(false);
        lyricsBadge.setManaged(false);
        lyricsStatus.setMaxWidth(180);
        lyricsStatus.setAlignment(Pos.CENTER_RIGHT);
        HBox lyricsHeader = new HBox(8, lyricsHeading, lyricsBadge, UiUtils.spacer(), lyricsStatus);
        lyricsHeader.setAlignment(Pos.CENTER_LEFT);
        lyricsHeader.getStyleClass().add("lyrics-header");

        lyricsView = new LyricsView(playback::seek);
        VBox.setVgrow(lyricsView, Priority.ALWAYS);

        getChildren().addAll(
                header,
                gap(15),
                coverWrap,
                gap(15),
                meta,
                gap(15),
                divider,
                gap(13),
                lyricsHeader,
                gap(4),
                lyricsView);

        playback.currentTrackProperty().addListener((obs, oldTrack, newTrack) -> updateTrack(newTrack));
        playback.currentSecondsProperty().addListener(
                (obs, oldValue, newValue) -> lyricsView.setPosition(newValue.doubleValue()));
        playback.playingProperty().addListener((obs, oldValue, newValue) ->
                headerWave.pseudoClassStateChanged(
                        javafx.css.PseudoClass.getPseudoClass("active"), newValue));

        updateTrack(playback.getCurrentTrack());
    }

    private void updateTrack(Track track) {
        lyricRequest.incrementAndGet();
        if (track == null) {
            artwork.setArtwork(null);
            titleLabel.setText("未在播放");
            artistLabel.setText("从资料库中选择一首歌曲");
            albumLabel.setText("");
            albumLabel.setVisible(false);
            albumLabel.setManaged(false);
            formatBadge.setVisible(false);
            formatBadge.setManaged(false);
            lyricsBadge.setVisible(false);
            lyricsBadge.setManaged(false);
            lyricsStatus.setText("等待播放");
            lyricsView.showMessage("还没有播放音乐", "歌词会在这里随音乐同步滚动");
            return;
        }

        artwork.setArtwork(track);
        titleLabel.setText(track.displayTitle());
        UiUtils.installTooltip(titleLabel, track.displayTitle());
        String artist = track.displayArtist();
        artistLabel.setText(artist);
        UiUtils.installTooltip(artistLabel, artist);

        String album = track.displayAlbum();
        albumLabel.setText("专辑 · " + album);
        albumLabel.setVisible(!album.isBlank());
        albumLabel.setManaged(!album.isBlank());

        formatBadge.setText(track.getFormat());
        formatBadge.setVisible(true);
        formatBadge.setManaged(true);
        formatBadge.getStyleClass().remove("warning-badge");
        if (!track.isPlayable()) {
            formatBadge.getStyleClass().add("warning-badge");
            UiUtils.installTooltip(formatBadge, "当前版本暂不支持播放 " + track.getFormat() + " 格式");
        } else {
            UiUtils.installTooltip(formatBadge, track.getFormat() + " 音频");
        }

        loadLyrics(track);
    }

    private void loadLyrics(Track track) {
        long request = lyricRequest.get();
        lyricsBadge.getStyleClass().remove("secondary-badge");
        if (!track.hasLyrics()) {
            lyricsBadge.setVisible(false);
            lyricsBadge.setManaged(false);
            lyricsStatus.setText("暂无歌词");
            lyricsView.showMessage("暂无歌词", "将同名 .lrc 文件放在歌曲旁边即可同步显示");
            return;
        }

        lyricsBadge.setText("LRC");
        lyricsBadge.setVisible(true);
        lyricsBadge.setManaged(true);
        lyricsStatus.setText("正在加载…");
        lyricsView.showMessage("正在加载歌词", "马上就好…");

        final Path lyricsPath;
        try {
            lyricsPath = Path.of(track.getLyricsPath());
        } catch (Exception e) {
            lyricsBadge.setVisible(false);
            lyricsBadge.setManaged(false);
            lyricsStatus.setText("歌词路径无效");
            lyricsView.showMessage("歌词读取失败", e.getMessage());
            return;
        }

        ioExecutor.execute(() -> {
            try {
                Lyrics parsed = LyricsParser.parse(lyricsPath);
                Platform.runLater(() -> {
                    if (lyricRequest.get() != request || !isCurrentTrack(track)) {
                        return;
                    }
                    if (parsed.isEmpty()) {
                        lyricsBadge.setVisible(false);
                        lyricsBadge.setManaged(false);
                        lyricsStatus.setText("歌词为空");
                        lyricsView.showMessage("歌词为空", "这个 LRC 文件里没有可用内容");
                        return;
                    }
                    lyricsView.setLyrics(parsed);
                    lyricsView.setPosition(playback.getCurrentSeconds());
                    if (parsed.synced()) {
                        lyricsBadge.setText("LRC");
                        lyricsStatus.setText(parsed.lines().size() + " 行 · 自动滚动");
                    } else {
                        lyricsBadge.setText("TXT");
                        lyricsBadge.getStyleClass().add("secondary-badge");
                        lyricsStatus.setText("无时间轴");
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    if (lyricRequest.get() != request || !isCurrentTrack(track)) {
                        return;
                    }
                    lyricsBadge.setVisible(false);
                    lyricsBadge.setManaged(false);
                    lyricsStatus.setText("读取失败");
                    lyricsView.showMessage("歌词读取失败", e.getMessage() == null ? "无法读取歌词文件" : e.getMessage());
                });
            }
        });
    }

    private boolean isCurrentTrack(Track track) {
        Track current = playback.getCurrentTrack();
        return current != null && current.equals(track);
    }

    private static Region gap(double height) {
        Region region = new Region();
        region.setMinHeight(height);
        region.setPrefHeight(height);
        region.setMaxHeight(height);
        return region;
    }
}
