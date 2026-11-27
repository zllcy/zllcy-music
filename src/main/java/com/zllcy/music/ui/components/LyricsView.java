package com.zllcy.music.ui.components;

import com.zllcy.music.model.LyricLine;
import com.zllcy.music.model.Lyrics;
import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.UiUtils;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseButton;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * 随播放进度滚动的歌词列表。当前行始终居中；手动滚轮浏览时会短暂暂停自动跟随，
 * 方便用户查看歌词。
 */
public final class LyricsView extends StackPane {

    private final ScrollPane scrollPane = new ScrollPane();
    private final VBox linesBox = new VBox(2);
    private final VBox emptyState = new VBox(8);
    private final Label emptyTitle = UiUtils.label("", "lyrics-empty-title");
    private final Label emptyDescription = UiUtils.label("", "lyrics-empty-desc");
    private final List<Label> lineLabels = new ArrayList<>();
    private final DoubleConsumer onSeek;

    private final Timeline scrollAnimation = new Timeline();
    private final PauseTransition manualScrollPause = new PauseTransition(Duration.seconds(3.5));

    private Lyrics lyrics = Lyrics.EMPTY;
    private int activeIndex = -1;
    private boolean showingLyrics;
    private boolean autoFollowSuspended;

    public LyricsView(DoubleConsumer onSeek) {
        this.onSeek = onSeek;
        getStyleClass().add("lyrics-view");
        setMinHeight(70);

        linesBox.getStyleClass().add("lyrics-lines");
        linesBox.setFillWidth(true);
        linesBox.setAlignment(Pos.TOP_CENTER);
        linesBox.setPadding(new Insets(24, 4, 24, 4));

        scrollPane.getStyleClass().add("lyrics-scroll");
        scrollPane.setContent(linesBox);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setPannable(false);
        scrollPane.setFocusTraversable(false);
        scrollPane.setVisible(false);

        scrollPane.viewportBoundsProperty().addListener((obs, oldValue, newValue) -> {
            if (newValue == null || newValue.getHeight() <= 0) {
                return;
            }
            double verticalPad = Math.max(10, newValue.getHeight() / 2 - 20);
            linesBox.setPadding(new Insets(verticalPad, 6, verticalPad, 6));
            Platform.runLater(() -> scrollToActive(false));
        });

        scrollPane.addEventFilter(ScrollEvent.SCROLL, event -> {
            if (showingLyrics) {
                autoFollowSuspended = true;
                scrollAnimation.stop();
                manualScrollPause.playFromStart();
            }
        });
        manualScrollPause.setOnFinished(event -> {
            autoFollowSuspended = false;
            if (showingLyrics && activeIndex >= 0) {
                scrollToActive(true);
            }
        });

        StackPane emptyIcon = new StackPane(Icons.view(Icons.Glyph.LYRICS, 21));
        emptyIcon.getStyleClass().add("lyrics-empty-icon");
        emptyIcon.setMinSize(52, 52);
        emptyIcon.setPrefSize(52, 52);
        emptyIcon.setMaxSize(52, 52);
        emptyTitle.setWrapText(true);
        emptyTitle.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        emptyDescription.setWrapText(true);
        emptyDescription.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        emptyDescription.setMaxWidth(250);

        emptyState.getStyleClass().add("lyrics-empty");
        emptyState.setAlignment(Pos.CENTER);
        emptyState.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        emptyState.getChildren().addAll(emptyIcon, emptyTitle, emptyDescription);

        getChildren().addAll(scrollPane, emptyState);
        showMessage("还没有播放音乐", "歌词会在这里随音乐同步滚动");
    }

    public void showMessage(String title, String description) {
        lyrics = Lyrics.EMPTY;
        showingLyrics = false;
        activeIndex = -1;
        autoFollowSuspended = false;
        lineLabels.clear();
        linesBox.getChildren().clear();
        scrollAnimation.stop();
        manualScrollPause.stop();
        emptyTitle.setText(title);
        emptyDescription.setText(description);
        emptyDescription.setVisible(description != null && !description.isBlank());
        emptyState.setVisible(true);
        scrollPane.setVisible(false);
    }

    public void setLyrics(Lyrics parsedLyrics) {
        lyrics = parsedLyrics == null ? Lyrics.EMPTY : parsedLyrics;
        clearLines();
        activeIndex = -1;
        autoFollowSuspended = false;
        scrollAnimation.stop();
        manualScrollPause.stop();

        if (lyrics.isEmpty()) {
            showMessage("暂无歌词", "将同名 .lrc 文件放在歌曲旁边即可显示歌词");
            return;
        }

        showingLyrics = true;
        emptyState.setVisible(false);
        scrollPane.setVisible(true);
        scrollPane.setVvalue(0);

        for (LyricLine line : lyrics.lines()) {
            Label label = new Label(line.text());
            label.getStyleClass().add("lyric-line");
            label.setWrapText(true);
            label.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
            label.setAlignment(Pos.CENTER);
            label.setMaxWidth(Double.MAX_VALUE);
            label.setMinWidth(0);
            if (lyrics.synced()) {
                label.getStyleClass().add("clickable");
                label.setOnMouseClicked(event -> {
                    if (event.getButton() == MouseButton.PRIMARY) {
                        autoFollowSuspended = false;
                        manualScrollPause.stop();
                        onSeek.accept(line.timeMillis() / 1000.0);
                    }
                });
            } else {
                label.getStyleClass().add("unsynced");
            }
            lineLabels.add(label);
            linesBox.getChildren().add(label);
        }

        Platform.runLater(() -> {
            linesBox.applyCss();
            linesBox.layout();
            scrollPane.setVvalue(0);
            if (activeIndex >= 0) {
                scrollToActive(false);
            }
        });
    }

    public void setPosition(double seconds) {
        if (!showingLyrics || !lyrics.synced() || lineLabels.isEmpty()) {
            return;
        }
        int next = lyrics.activeIndex(seconds);
        if (next == activeIndex) {
            return;
        }

        for (int i = 0; i < lineLabels.size(); i++) {
            Label label = lineLabels.get(i);
            label.getStyleClass().removeAll("active", "past");
            if (i == next) {
                label.getStyleClass().add("active");
            } else if (next >= 0 && i < next) {
                label.getStyleClass().add("past");
            }
        }
        activeIndex = next;

        if (next >= 0) {
            scrollToActive(true);
        }
    }

    public int getActiveIndex() {
        return activeIndex;
    }

    private void clearLines() {
        for (Label label : lineLabels) {
            label.setOnMouseClicked(null);
        }
        lineLabels.clear();
        linesBox.getChildren().clear();
    }

    private void scrollToActive(boolean animate) {
        if (!showingLyrics || autoFollowSuspended || activeIndex < 0 || activeIndex >= lineLabels.size()) {
            return;
        }
        if (!scrollPane.isVisible() || scrollPane.getViewportBounds().getHeight() <= 0) {
            return;
        }

        Label active = lineLabels.get(activeIndex);
        double viewportHeight = scrollPane.getViewportBounds().getHeight();
        double contentHeight = linesBox.getHeight();
        if (contentHeight <= viewportHeight + 2) {
            return;
        }

        Bounds bounds = active.getBoundsInParent();
        if (bounds.getHeight() <= 0) {
            Platform.runLater(() -> scrollToActive(animate));
            return;
        }

        double lineCenter = bounds.getMinY() + bounds.getHeight() / 2;
        double targetY = lineCenter - viewportHeight / 2;
        double maxScroll = contentHeight - viewportHeight;
        double target = Math.max(0, Math.min(1, targetY / maxScroll));

        scrollAnimation.stop();
        if (!animate) {
            scrollPane.setVvalue(target);
            return;
        }
        scrollAnimation.getKeyFrames().setAll(new KeyFrame(
                Duration.millis(260),
                new KeyValue(scrollPane.vvalueProperty(), target, Interpolator.EASE_BOTH)));
        scrollAnimation.playFromStart();
    }
}
