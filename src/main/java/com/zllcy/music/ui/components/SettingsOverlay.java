package com.zllcy.music.ui.components;

import com.zllcy.music.config.AppPaths;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.model.AppTheme;
import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.UiUtils;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.ScaleTransition;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.Locale;

/**
 * 用于设置音乐文件夹、扫描状态、外观和资料库统计的模态设置面板。
 * 此面板不直接处理持久化，配置由应用外壳负责。
 */
public final class SettingsOverlay extends StackPane {

    private final ObjectProperty<AppTheme> theme;
    private final VBox card = new VBox();
    private final ScrollPane bodyScroll = new ScrollPane();
    private final Label directoryLabel = UiUtils.label("尚未选择音乐文件夹", "path-value");
    private final Label lastScanLabel = UiUtils.label("尚未刮削", "settings-meta");
    private final Label statTracks = UiUtils.label("0", "stat-value");
    private final Label statLyrics = UiUtils.label("0", "stat-value");
    private final Label statSize = UiUtils.label("0 B", "stat-value");
    private final Button chooseFolderButton = new Button("选择文件夹");
    private final Button rescanButton = new Button("重新扫描");
    private final Button cancelScanButton = new Button("取消");
    private final ProgressBar scanProgress = new ProgressBar(0);
    private final VBox scanBox = new VBox(6);
    private final Label scanStatus = UiUtils.label("正在刮削资料库…", "settings-meta");
    private final ToggleGroup themeGroup = new ToggleGroup();
    private final ToggleButton lightChoice;
    private final ToggleButton darkChoice;

    private Runnable onChooseFolder = () -> { };
    private Runnable onRescan = () -> { };
    private Runnable onCancelScan = () -> { };
    private boolean scanning;
    private boolean directoryBlank = true;
    private boolean updatingThemeChoices;
    private Animation activeAnimation;

    public SettingsOverlay(ObjectProperty<AppTheme> theme) {
        this.theme = theme;
        getStyleClass().add("settings-overlay");
        setAlignment(Pos.CENTER);
        setPadding(new Insets(22));
        setVisible(false);
        setManaged(false);
        setFocusTraversable(true);
        setPickOnBounds(true);
        setOnMouseClicked(event -> {
            if (event.getTarget() == this) {
                close();
            }
        });
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                close();
                event.consume();
            }
        });

        lightChoice = createThemeChoice(AppTheme.LIGHT, Icons.Glyph.SUN);
        darkChoice = createThemeChoice(AppTheme.DARK, Icons.Glyph.MOON);
        themeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (updatingThemeChoices) {
                return;
            }
            if (newToggle == null) {
                updateThemeChoices();
                return;
            }
            AppTheme selected = (AppTheme) newToggle.getUserData();
            theme.set(selected);
        });
        theme.addListener((obs, oldTheme, newTheme) -> updateThemeChoices());
        updateThemeChoices();

        chooseFolderButton.getStyleClass().add("secondary-button");
        chooseFolderButton.setOnAction(event -> onChooseFolder.run());
        rescanButton.getStyleClass().add("primary-button");
        rescanButton.setOnAction(event -> onRescan.run());
        rescanButton.setDisable(true);
        cancelScanButton.getStyleClass().add("link-button");
        cancelScanButton.setOnAction(event -> onCancelScan.run());

        scanProgress.getStyleClass().add("settings-progress");
        HBox.setHgrow(scanProgress, Priority.ALWAYS);
        HBox progressRow = new HBox(12, scanProgress, cancelScanButton);
        progressRow.setAlignment(Pos.CENTER_LEFT);
        scanBox.getChildren().addAll(scanStatus, progressRow);
        scanBox.getStyleClass().add("settings-scan-box");
        scanBox.setVisible(false);
        scanBox.setManaged(false);

        card.getStyleClass().add("settings-card");
        card.setPrefWidth(560);
        card.setMinWidth(420);
        card.setMaxWidth(560);
        card.setPrefHeight(580);
        card.setMaxHeight(620);
        card.setOnMouseClicked(javafx.event.Event::consume);

        VBox header = buildHeader();
        VBox body = buildBody();
        bodyScroll.setContent(body);
        bodyScroll.getStyleClass().add("settings-scroll");
        bodyScroll.setFitToWidth(true);
        bodyScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        bodyScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        VBox.setVgrow(bodyScroll, Priority.ALWAYS);

        HBox footer = buildFooter();
        card.getChildren().addAll(header, bodyScroll, footer);
        getChildren().add(card);
    }

    public void setOnChooseFolder(Runnable handler) {
        onChooseFolder = handler == null ? () -> { } : handler;
    }

    public void setOnRescan(Runnable handler) {
        onRescan = handler == null ? () -> { } : handler;
    }

    public void setOnCancelScan(Runnable handler) {
        onCancelScan = handler == null ? () -> { } : handler;
    }

    public void setDirectory(String directory) {
        directoryBlank = directory == null || directory.isBlank();
        String shown = directoryBlank ? "尚未选择音乐文件夹" : directory;
        directoryLabel.setText(shown);
        UiUtils.installTooltip(directoryLabel, shown);
        rescanButton.setDisable(directoryBlank || scanning);
    }

    public void setStats(int tracks, int lyrics, long totalBytes, long lastScanAt) {
        statTracks.setText(String.valueOf(tracks));
        statLyrics.setText(String.valueOf(lyrics));
        statSize.setText(formatBytes(totalBytes));
        lastScanLabel.setText(lastScanAt > 0
                ? "上次刮削 · " + UiUtils.formatScanTime(lastScanAt)
                : "尚未完成首次刮削");
    }

    public void setScanning(boolean scanning) {
        this.scanning = scanning;
        scanBox.setVisible(scanning);
        scanBox.setManaged(scanning);
        chooseFolderButton.setDisable(scanning);
        rescanButton.setDisable(scanning || directoryBlank);
        if (scanning) {
            scanStatus.setText("正在刮削资料库…");
            scanProgress.setProgress(0);
        }
    }

    public void updateScanProgress(ScanProgress progress) {
        if (!scanning || progress == null) {
            return;
        }
        if (progress.total() > 0) {
            scanProgress.setProgress(Math.min(1, (double) progress.scanned() / progress.total()));
            scanStatus.setText("正在刮削 · " + progress.scanned() + "/" + progress.total()
                    + (progress.currentFile() == null ? "" : " · " + progress.currentFile()));
        } else {
            scanProgress.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
            scanStatus.setText("正在读取文件夹…");
        }
    }

    public void open() {
        if (isVisible() && getOpacity() >= 1) {
            requestFocus();
            return;
        }
        if (activeAnimation != null) {
            activeAnimation.stop();
        }
        setVisible(true);
        setManaged(true);
        setOpacity(0);
        card.setScaleX(0.97);
        card.setScaleY(0.97);
        card.setOpacity(0);

        FadeTransition overlayFade = new FadeTransition(Duration.millis(160), this);
        overlayFade.setFromValue(0);
        overlayFade.setToValue(1);
        FadeTransition cardFade = new FadeTransition(Duration.millis(180), card);
        cardFade.setFromValue(0);
        cardFade.setToValue(1);
        ScaleTransition cardScale = new ScaleTransition(Duration.millis(190), card);
        cardScale.setFromX(0.97);
        cardScale.setFromY(0.97);
        cardScale.setToX(1);
        cardScale.setToY(1);
        ParallelTransition show = new ParallelTransition(overlayFade, cardFade, cardScale);
        activeAnimation = show;
        show.play();
        Platform.runLater(this::requestFocus);
    }

    public void close() {
        if (!isVisible()) {
            return;
        }
        if (activeAnimation != null) {
            activeAnimation.stop();
        }
        FadeTransition fadeOut = new FadeTransition(Duration.millis(130), this);
        fadeOut.setFromValue(getOpacity());
        fadeOut.setToValue(0);
        fadeOut.setOnFinished(event -> {
            setVisible(false);
            setManaged(false);
            activeAnimation = null;
        });
        activeAnimation = fadeOut;
        fadeOut.playFromStart();
    }

    public boolean isOpen() {
        return isVisible();
    }

    public String getDirectoryText() {
        return directoryLabel.getText();
    }

    private VBox buildHeader() {
        Label title = UiUtils.label("设置", "settings-title");
        Label subtitle = UiUtils.label("配置本地资料库、刮削和外观", "settings-subtitle");
        VBox titles = new VBox(2, title, subtitle);
        HBox.setHgrow(titles, Priority.ALWAYS);
        Button close = UiUtils.iconButton(Icons.Glyph.CLOSE, 14, 28, "关闭设置");
        close.getStyleClass().add("settings-close");
        close.setOnAction(event -> close());
        HBox header = new HBox(12, titles, close);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("settings-header");
        header.setPadding(new Insets(20, 22, 15, 22));
        return new VBox(header);
    }

    private VBox buildBody() {
        VBox body = new VBox(19);
        body.setPadding(new Insets(19, 22, 22, 22));

        // 音乐文件夹
        VBox folderSection = section("音乐文件夹",
                "扫描此文件夹中的音频文件，读取标签、内嵌封面，并自动配对同名 LRC 歌词。");
        StackPane folderIcon = new StackPane(Icons.view(Icons.Glyph.FOLDER, 15));
        folderIcon.getStyleClass().add("path-icon");
        folderIcon.setMinSize(30, 30);
        folderIcon.setPrefSize(30, 30);
        folderIcon.setMaxSize(30, 30);
        directoryLabel.setMaxWidth(Double.MAX_VALUE);
        directoryLabel.setEllipsisString("…");
        HBox.setHgrow(directoryLabel, Priority.ALWAYS);
        HBox pathBox = new HBox(10, folderIcon, directoryLabel);
        pathBox.setAlignment(Pos.CENTER_LEFT);
        pathBox.getStyleClass().add("path-box");

        HBox folderActions = new HBox(9, chooseFolderButton, rescanButton);
        folderActions.setAlignment(Pos.CENTER_LEFT);
        folderSection.getChildren().addAll(pathBox, folderActions, scanBox);

        // 外观
        VBox appearanceSection = section("外观",
                "选择浅色或深色主题，界面会立即切换并记住你的选择。");
        HBox themeChoices = new HBox(10, lightChoice, darkChoice);
        themeChoices.setAlignment(Pos.CENTER_LEFT);
        appearanceSection.getChildren().add(themeChoices);

        // 资料库概览
        VBox statsSection = section("资料库概览", null);
        HBox statRow = new HBox(10,
                statCard(statTracks, "首歌曲"),
                statCard(statLyrics, "首带歌词"),
                statCard(statSize, "文件大小"));
        for (javafx.scene.Node node : statRow.getChildren()) {
            HBox.setHgrow(node, Priority.ALWAYS);
        }
        HBox lastScanRow = new HBox(7, Icons.view(Icons.Glyph.CLOCK, 13, "settings-meta-icon"), lastScanLabel);
        lastScanRow.setAlignment(Pos.CENTER_LEFT);
        lastScanRow.setPadding(new Insets(2, 0, 0, 2));
        statsSection.getChildren().addAll(statRow, lastScanRow);

        // 格式说明
        VBox formatSection = section("关于格式",
                "可直接播放 MP3、M4A、M4B、AAC、WAV、AIFF 和 FLAC；FLAC 会在后台解码为 WAV 后播放，首次播放可能需要稍等。OGG、OPUS、WMA 仍会被刮削和展示，但暂时无法播放。");
        Label hint = UiUtils.label("歌词文件与歌曲同名，放在同一文件夹即可，例如：晴天.mp3 + 晴天.lrc。", "settings-hint");
        hint.setWrapText(true);
        formatSection.getChildren().add(hint);

        body.getChildren().addAll(
                folderSection, divider(),
                appearanceSection, divider(),
                statsSection, divider(),
                formatSection);
        return body;
    }

    private HBox buildFooter() {
        String configPath = AppPaths.configFile().toString();
        Label configLabel = UiUtils.label("配置保存在 " + UiUtils.ellipsizeMiddle(configPath, 54), "settings-config-path");
        configLabel.setMaxWidth(Double.MAX_VALUE);
        configLabel.setEllipsisString("…");
        UiUtils.installTooltip(configLabel, configPath);
        HBox.setHgrow(configLabel, Priority.ALWAYS);
        Button done = new Button("完成");
        done.getStyleClass().add("primary-button");
        done.setOnAction(event -> close());
        HBox footer = new HBox(12, configLabel, done);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("settings-footer");
        footer.setPadding(new Insets(13, 22, 17, 22));
        return footer;
    }

    private VBox section(String title, String description) {
        VBox box = new VBox(9);
        Label titleLabel = UiUtils.label(title, "settings-section-title");
        box.getChildren().add(titleLabel);
        if (description != null && !description.isBlank()) {
            Label descriptionLabel = UiUtils.label(description, "settings-description");
            descriptionLabel.setWrapText(true);
            box.getChildren().add(descriptionLabel);
        }
        return box;
    }

    private VBox statCard(Label value, String caption) {
        value.getStyleClass().add("stat-value");
        Label captionLabel = UiUtils.label(caption, "stat-caption");
        VBox card = new VBox(2, value, captionLabel);
        card.getStyleClass().add("stat-card");
        card.setMaxWidth(Double.MAX_VALUE);
        card.setMinWidth(0);
        return card;
    }

    private Region divider() {
        Region region = new Region();
        region.getStyleClass().add("settings-divider");
        region.setMinHeight(1);
        region.setPrefHeight(1);
        region.setMaxHeight(1);
        return region;
    }

    private ToggleButton createThemeChoice(AppTheme value, Icons.Glyph glyph) {
        ToggleButton button = new ToggleButton(value.displayName());
        button.setGraphic(Icons.view(glyph, 15));
        button.setUserData(value);
        button.setToggleGroup(themeGroup);
        button.getStyleClass().add("theme-choice");
        button.setMaxWidth(Double.MAX_VALUE);
        button.setPrefWidth(140);
        button.setContentDisplay(javafx.scene.control.ContentDisplay.LEFT);
        button.setGraphicTextGap(8);
        return button;
    }

    private void updateThemeChoices() {
        updatingThemeChoices = true;
        AppTheme current = theme.get() == null ? AppTheme.DARK : theme.get();
        Toggle target = current == AppTheme.LIGHT ? lightChoice : darkChoice;
        if (themeGroup.getSelectedToggle() != target) {
            target.setSelected(true);
        }
        lightChoice.getStyleClass().remove("selected");
        darkChoice.getStyleClass().remove("selected");
        (current == AppTheme.LIGHT ? lightChoice : darkChoice).getStyleClass().add("selected");
        updatingThemeChoices = false;
    }

    private static String formatBytes(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        double value = bytes;
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int unit = 0;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        if (unit == 0) {
            return bytes + " B";
        }
        return String.format(Locale.ROOT, value >= 100 ? "%.0f %s" : "%.1f %s", value, units[unit]);
    }
}
