package com.zllcy.music.ui.components;

import com.zllcy.music.AppVersion;
import com.zllcy.music.config.AppConfig;
import com.zllcy.music.config.AppPaths;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.model.AppTheme;
import com.zllcy.music.model.SourceType;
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
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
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

import java.util.function.Consumer;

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
    private final ToggleButton systemChoice;

    private final ToggleGroup sourceGroup = new ToggleGroup();
    private final ToggleButton localSourceChoice;
    private final ToggleButton webDavSourceChoice;
    private final TextField scanIntervalField = new TextField();
    private final ComboBox<ScanIntervalUnit> scanIntervalUnit = new ComboBox<>();
    private final Label scanIntervalSummary = UiUtils.label("", "settings-meta");
    private final Label nextScanLabel = UiUtils.label("", "settings-meta");
    private final TextField webdavUrlField = new TextField();
    private final TextField webdavUsernameField = new TextField();
    private final PasswordField webdavPasswordField = new PasswordField();
    private final TextField webdavRootField = new TextField();
    private final Button testConnectionButton = new Button("测试连接");
    private final Button webDavRescanButton = new Button("重新扫描");
    private final Button saveWebDavButton = new Button("保存并扫描");
    private final Label webdavStatus = UiUtils.label("", "settings-meta");
    private final Label audioCacheLabel = UiUtils.label("音频缓存 · 0 B", "settings-meta");
    private final Button clearCacheButton = new Button("清理缓存");
    private final Label updateStatus = UiUtils.label("尚未检查更新", "settings-meta");
    private final ProgressBar updateProgress = new ProgressBar(0);
    private final Button checkUpdateButton = new Button("检查更新");
    private final Button installUpdateButton = new Button("下载更新");
    private VBox localSourceBox;
    private VBox webDavSourceBox;

    private Runnable onChooseFolder = () -> { };
    private Runnable onRescan = () -> { };
    private Runnable onCancelScan = () -> { };
    private Runnable onTestWebDav = () -> { };
    private Runnable onSaveWebDav = () -> { };
    private Runnable onClearCache = () -> { };
    private Runnable onCheckUpdate = () -> { };
    private Runnable onInstallUpdate = () -> { };
    private Consumer<SourceType> onSourceTypeChanged = value -> { };
    private Consumer<Integer> onScanIntervalChanged = value -> { };
    private SourceType sourceType = SourceType.LOCAL;
    private int scanInterval;
    private long nextScanAt;
    private boolean nextScanEnabled;
    private boolean nextScanConfigured;
    private boolean scanning;
    private boolean directoryBlank = true;
    private boolean updatingThemeChoices;
    private boolean updatingSourceChoice;
    private boolean updatingScanInterval;
    private boolean webDavBusy;
    private boolean clearingAudioCache;
    private long audioCacheBytes;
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
        systemChoice = createThemeChoice(AppTheme.SYSTEM, Icons.Glyph.MONITOR);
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

        localSourceChoice = createSourceChoice(SourceType.LOCAL, Icons.Glyph.FOLDER);
        webDavSourceChoice = createSourceChoice(SourceType.WEBDAV, Icons.Glyph.CLOUD);
        sourceGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (updatingSourceChoice) {
                return;
            }
            if (newToggle == null) {
                setSourceType(sourceType);
                return;
            }
            SourceType selected = (SourceType) newToggle.getUserData();
            sourceType = selected;
            updateSourceVisibility();
            onSourceTypeChanged.accept(selected);
        });

        scanIntervalField.getStyleClass().add("settings-input");
        scanIntervalField.setPromptText("周期");
        scanIntervalField.setPrefWidth(110);
        scanIntervalField.setMaxWidth(110);
        scanIntervalField.setTextFormatter(new TextFormatter<String>(change ->
                change.getControlNewText().matches("\\d{0,6}") ? change : null));
        scanIntervalUnit.getStyleClass().add("settings-combo");
        scanIntervalUnit.getItems().setAll(ScanIntervalUnit.values());
        scanIntervalUnit.setValue(ScanIntervalUnit.MINUTES);
        scanIntervalUnit.setPrefWidth(88);
        scanIntervalUnit.setMaxWidth(88);
        scanIntervalField.textProperty().addListener(
                (obs, oldValue, newValue) -> applyScanIntervalFromInput());
        scanIntervalUnit.valueProperty().addListener(
                (obs, oldValue, newValue) -> applyScanIntervalFromInput());

        for (TextField field : new TextField[]{
                webdavUrlField, webdavUsernameField, webdavPasswordField, webdavRootField}) {
            field.getStyleClass().add("settings-input");
            field.setMaxWidth(Double.MAX_VALUE);
        }
        webdavUrlField.setPromptText("https://nas.example.com/dav");
        webdavRootField.setPromptText("Music/Song");
        webdavUsernameField.setPromptText("用户名");
        webdavPasswordField.setPromptText("密码");
        webdavUrlField.textProperty().addListener((obs, oldValue, newValue) -> updateConfiguredState());
        webdavStatus.setWrapText(true);
        webdavStatus.setVisible(false);
        webdavStatus.setManaged(false);

        testConnectionButton.getStyleClass().add("secondary-button");
        testConnectionButton.setOnAction(event -> onTestWebDav.run());
        webDavRescanButton.getStyleClass().add("secondary-button");
        webDavRescanButton.setOnAction(event -> onRescan.run());
        saveWebDavButton.getStyleClass().add("primary-button");
        saveWebDavButton.setOnAction(event -> onSaveWebDav.run());
        clearCacheButton.getStyleClass().add("secondary-button");
        clearCacheButton.setOnAction(event -> onClearCache.run());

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

        checkUpdateButton.getStyleClass().add("secondary-button");
        checkUpdateButton.setOnAction(event -> onCheckUpdate.run());
        installUpdateButton.getStyleClass().add("primary-button");
        installUpdateButton.setOnAction(event -> onInstallUpdate.run());
        updateStatus.setWrapText(true);
        updateProgress.getStyleClass().add("settings-progress");
        updateProgress.setMaxWidth(Double.MAX_VALUE);
        updateProgress.setVisible(false);
        updateProgress.setManaged(false);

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
        setSourceType(SourceType.LOCAL);
        setScanInterval(0);
        setNextScan(0, false, false);
        setUpdateState(UpdateState.IDLE, "尚未检查更新", -1);
        updateAudioCacheDisplay();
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

    public void setOnTestWebDav(Runnable handler) {
        onTestWebDav = handler == null ? () -> { } : handler;
    }

    public void setOnSaveWebDav(Runnable handler) {
        onSaveWebDav = handler == null ? () -> { } : handler;
    }

    public void setOnClearCache(Runnable handler) {
        onClearCache = handler == null ? () -> { } : handler;
    }

    public void setOnSourceTypeChanged(Consumer<SourceType> handler) {
        onSourceTypeChanged = handler == null ? value -> { } : handler;
    }

    public void setOnScanIntervalChanged(Consumer<Integer> handler) {
        onScanIntervalChanged = handler == null ? value -> { } : handler;
    }

    public void setOnCheckUpdate(Runnable handler) {
        onCheckUpdate = handler == null ? () -> { } : handler;
    }

    public void setOnInstallUpdate(Runnable handler) {
        onInstallUpdate = handler == null ? () -> { } : handler;
    }

    /** 更新界面状态；progress 小于 0 时隐藏进度条，不确定进度可传入 ProgressBar.INDETERMINATE_PROGRESS。 */
    public void setUpdateState(UpdateState state, String message, double progress) {
        UpdateState value = state == null ? UpdateState.IDLE : state;
        updateStatus.setText(message == null ? "" : message);
        updateStatus.getStyleClass().remove("settings-error");
        if (value == UpdateState.ERROR) {
            updateStatus.getStyleClass().add("settings-error");
        }
        boolean showProgress = value == UpdateState.DOWNLOADING
                || value == UpdateState.PREPARING;
        updateProgress.setVisible(showProgress);
        updateProgress.setManaged(showProgress);
        if (showProgress) {
            updateProgress.setProgress(progress < 0
                    ? ProgressBar.INDETERMINATE_PROGRESS
                    : Math.min(1, progress));
        }
        checkUpdateButton.setDisable(value == UpdateState.CHECKING
                || value == UpdateState.DOWNLOADING
                || value == UpdateState.PREPARING
                || value == UpdateState.INSTALLING
                || value == UpdateState.READY);
        String actionText;
        boolean actionVisible;
        boolean actionDisabled = true;
        switch (value) {
            case AVAILABLE -> {
                actionText = "下载更新";
                actionVisible = true;
                actionDisabled = false;
            }
            case DOWNLOADING -> {
                actionText = "正在下载…";
                actionVisible = true;
            }
            case PREPARING -> {
                actionText = "正在准备…";
                actionVisible = true;
            }
            case READY -> {
                actionText = "重启并更新";
                actionVisible = true;
                actionDisabled = false;
            }
            case INSTALLING -> {
                actionText = "正在更新…";
                actionVisible = true;
            }
            default -> {
                actionText = "";
                actionVisible = false;
            }
        }
        installUpdateButton.setText(actionText);
        installUpdateButton.setVisible(actionVisible);
        installUpdateButton.setManaged(actionVisible);
        installUpdateButton.setDisable(actionDisabled);
    }

    public void setScanInterval(int minutes) {
        scanInterval = Math.max(0, Math.min(minutes, AppConfig.MAX_SCAN_INTERVAL_MINUTES));
        ScanIntervalUnit unit = ScanIntervalUnit.displayUnit(scanInterval);
        updatingScanInterval = true;
        scanIntervalField.setText(String.valueOf(scanInterval / unit.minutes));
        scanIntervalUnit.setValue(unit);
        updatingScanInterval = false;
        setScanIntervalStatus(scanIntervalSummaryText(scanInterval), false);
    }

    public void setNextScan(long nextScanAt, boolean enabled, boolean configured) {
        this.nextScanAt = nextScanAt;
        this.nextScanEnabled = enabled;
        this.nextScanConfigured = configured;
        updateNextScanLabel();
    }

    public void setSourceType(SourceType type) {
        SourceType value = type == null ? SourceType.LOCAL : type;
        sourceType = value;
        updatingSourceChoice = true;
        if (value == SourceType.WEBDAV) {
            webDavSourceChoice.setSelected(true);
        } else {
            localSourceChoice.setSelected(true);
        }
        updatingSourceChoice = false;
        updateSourceVisibility();
    }

    public void setWebDavValues(String url, String username, String password, String root) {
        webdavUrlField.setText(safe(url));
        webdavUsernameField.setText(safe(username));
        webdavPasswordField.setText(password == null ? "" : password);
        webdavRootField.setText(safe(root));
        updateConfiguredState();
    }

    public String getWebDavUrl() {
        return webdavUrlField.getText() == null ? "" : webdavUrlField.getText().strip();
    }

    public String getWebDavUsername() {
        return webdavUsernameField.getText() == null ? "" : webdavUsernameField.getText().strip();
    }

    public String getWebDavPassword() {
        return webdavPasswordField.getText() == null ? "" : webdavPasswordField.getText();
    }

    public String getWebDavRoot() {
        return webdavRootField.getText() == null ? "" : webdavRootField.getText().strip();
    }

    public void setWebDavBusy(boolean busy) {
        webDavBusy = busy;
        setWebDavFieldsDisabled(busy || scanning);
        updateSourceControlsDisabled();
        updateConfiguredState();
    }

    public void setWebDavStatus(String message, boolean error) {
        String text = message == null ? "" : message;
        webdavStatus.setText(text);
        webdavStatus.getStyleClass().remove("settings-error");
        if (error) {
            webdavStatus.getStyleClass().add("settings-error");
        }
        webdavStatus.setVisible(!text.isBlank());
        webdavStatus.setManaged(!text.isBlank());
    }

    public void setAudioCacheSize(long bytes) {
        audioCacheBytes = Math.max(0, bytes);
        updateAudioCacheDisplay();
    }

    public void setClearingCache(boolean clearing) {
        clearingAudioCache = clearing;
        updateAudioCacheDisplay();
    }

    private void updateAudioCacheDisplay() {
        audioCacheLabel.setText("音频缓存 · " + UiUtils.formatBytes(audioCacheBytes));
        clearCacheButton.setText(clearingAudioCache ? "正在清理…" : "清理缓存");
        clearCacheButton.setDisable(clearingAudioCache || audioCacheBytes <= 0);
    }

    public void setDirectory(String directory) {
        directoryBlank = directory == null || directory.isBlank();
        String shown = directoryBlank ? "尚未选择音乐文件夹" : directory;
        directoryLabel.setText(shown);
        UiUtils.installTooltip(directoryLabel, shown);
        updateConfiguredState();
    }

    public void setStats(int tracks, int lyrics, long totalBytes, long lastScanAt) {
        statTracks.setText(String.valueOf(tracks));
        statLyrics.setText(String.valueOf(lyrics));
        statSize.setText(UiUtils.formatBytes(totalBytes));
        lastScanLabel.setText(lastScanAt > 0
                ? "上次刮削 · " + UiUtils.formatScanTime(lastScanAt)
                : "尚未完成首次刮削");
    }

    public void setScanning(boolean scanning) {
        this.scanning = scanning;
        scanBox.setVisible(scanning);
        scanBox.setManaged(scanning);
        chooseFolderButton.setDisable(scanning);
        setWebDavFieldsDisabled(scanning || webDavBusy);
        updateSourceControlsDisabled();
        if (scanning) {
            scanStatus.setText("正在刮削资料库…");
            scanProgress.setProgress(0);
        }
        updateNextScanLabel();
        updateConfiguredState();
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
            scanStatus.setText(sourceType == SourceType.WEBDAV
                    ? "正在读取远程目录…"
                    : "正在读取文件夹…");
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

    private void applyScanIntervalFromInput() {
        if (updatingScanInterval) {
            return;
        }
        String text = scanIntervalField.getText() == null ? "" : scanIntervalField.getText().strip();
        if (text.isEmpty()) {
            return;
        }
        int value;
        try {
            value = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return;
        }
        ScanIntervalUnit unit = scanIntervalUnit.getValue();
        if (unit == null) {
            return;
        }
        long minutes = (long) value * unit.minutes;
        if (minutes > AppConfig.MAX_SCAN_INTERVAL_MINUTES) {
            setScanIntervalStatus("扫描周期不能超过 365 天", true);
            return;
        }
        scanInterval = (int) minutes;
        setScanIntervalStatus(scanIntervalSummaryText(scanInterval), false);
        onScanIntervalChanged.accept(scanInterval);
    }

    private void setScanIntervalStatus(String message, boolean error) {
        scanIntervalSummary.setText(message);
        scanIntervalSummary.getStyleClass().remove("settings-error");
        if (error) {
            scanIntervalSummary.getStyleClass().add("settings-error");
        }
    }

    private void updateNextScanLabel() {
        if (!nextScanConfigured) {
            nextScanLabel.setText("下次扫描 · 配置音源后开始");
            return;
        }
        if (!nextScanEnabled) {
            nextScanLabel.setText("下次扫描 · 未开启定时扫描");
            return;
        }
        if (scanning) {
            nextScanLabel.setText("下次扫描 · 扫描完成后重新计算");
            return;
        }
        if (nextScanAt <= 0) {
            nextScanLabel.setText("下次扫描 · 等待首次扫描");
            return;
        }
        if (nextScanAt <= System.currentTimeMillis()) {
            nextScanLabel.setText("下次扫描 · 即将开始");
            return;
        }
        nextScanLabel.setText("下次扫描 · " + UiUtils.formatScanTime(nextScanAt));
    }

    private static String scanIntervalSummaryText(int minutes) {
        if (minutes <= 0) {
            return "当前：已关闭定时扫描";
        }
        if (minutes == 60) {
            return "当前：每小时";
        }
        if (minutes % 60 == 0 && minutes < 1440) {
            return "当前：每 " + (minutes / 60) + " 小时";
        }
        if (minutes == 1440) {
            return "当前：每天";
        }
        if (minutes % 1440 == 0) {
            return "当前：每 " + (minutes / 1440) + " 天";
        }
        return "当前：每 " + minutes + " 分钟";
    }

    private void updateSourceVisibility() {
        boolean webDav = sourceType == SourceType.WEBDAV;
        if (localSourceBox != null) {
            localSourceBox.setVisible(!webDav);
            localSourceBox.setManaged(!webDav);
        }
        if (webDavSourceBox != null) {
            webDavSourceBox.setVisible(webDav);
            webDavSourceBox.setManaged(webDav);
        }
        updateConfiguredState();
    }

    private void updateConfiguredState() {
        boolean hasWebDavUrl = webdavUrlField.getText() != null
                && !webdavUrlField.getText().isBlank();
        boolean configured = sourceType == SourceType.WEBDAV ? hasWebDavUrl : !directoryBlank;
        boolean busy = scanning || webDavBusy;
        rescanButton.setDisable(scanning || !configured);
        testConnectionButton.setDisable(busy || !hasWebDavUrl);
        webDavRescanButton.setDisable(busy || !hasWebDavUrl);
        saveWebDavButton.setDisable(busy || !hasWebDavUrl);
    }

    private void updateSourceControlsDisabled() {
        boolean disabled = scanning || webDavBusy;
        localSourceChoice.setDisable(disabled);
        webDavSourceChoice.setDisable(disabled);
    }

    private void setWebDavFieldsDisabled(boolean disabled) {
        webdavUrlField.setDisable(disabled);
        webdavUsernameField.setDisable(disabled);
        webdavPasswordField.setDisable(disabled);
        webdavRootField.setDisable(disabled);
    }

    private ToggleButton createSourceChoice(SourceType type, Icons.Glyph glyph) {
        ToggleButton button = new ToggleButton(type.displayName());
        button.setGraphic(Icons.view(glyph, 15));
        button.setUserData(type);
        button.setToggleGroup(sourceGroup);
        button.getStyleClass().add("theme-choice");
        button.setMaxWidth(Double.MAX_VALUE);
        button.setPrefWidth(150);
        button.setContentDisplay(ContentDisplay.LEFT);
        button.setGraphicTextGap(8);
        return button;
    }

    private VBox labeledField(String label, Control field) {
        Label fieldLabel = UiUtils.label(label, "settings-field-label");
        field.setMaxWidth(Double.MAX_VALUE);
        VBox box = new VBox(4, fieldLabel, field);
        box.setMinWidth(0);
        return box;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private VBox buildHeader() {
        Label title = UiUtils.label("设置", "settings-title");
        Label subtitle = UiUtils.label("配置音乐来源、刮削、外观与更新", "settings-subtitle");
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

        // 音乐来源
        VBox sourceSection = section("音乐来源",
                "从本地文件夹或标准 WebDAV 服务器读取音乐，扫描后统一显示在资料库中。");
        HBox sourceChoices = new HBox(10, localSourceChoice, webDavSourceChoice);
        sourceChoices.setAlignment(Pos.CENTER_LEFT);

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
        localSourceBox = new VBox(9, pathBox, folderActions);
        localSourceBox.setAlignment(Pos.CENTER_LEFT);

        VBox urlField = labeledField("服务器地址", webdavUrlField);
        VBox rootField = labeledField("音乐根目录", webdavRootField);
        VBox usernameField = labeledField("用户名", webdavUsernameField);
        VBox passwordField = labeledField("密码", webdavPasswordField);
        HBox accountRow = new HBox(10, usernameField, passwordField);
        HBox.setHgrow(usernameField, Priority.ALWAYS);
        HBox.setHgrow(passwordField, Priority.ALWAYS);
        HBox webdavActions = new HBox(9, testConnectionButton, webDavRescanButton, saveWebDavButton);
        webdavActions.setAlignment(Pos.CENTER_LEFT);
        HBox cacheRow = new HBox(10, audioCacheLabel, UiUtils.spacer(), clearCacheButton);
        cacheRow.setAlignment(Pos.CENTER_LEFT);
        Label webdavHint = UiUtils.label(
                "支持 Basic Auth 的标准 WebDAV。若地址会先跳转到登录页，请改用最终服务器地址。",
                "settings-hint");
        webdavHint.setWrapText(true);
        webDavSourceBox = new VBox(9, urlField, rootField, accountRow,
                webdavActions, cacheRow, webdavStatus, webdavHint);

        sourceSection.getChildren().addAll(sourceChoices, localSourceBox, webDavSourceBox, scanBox);

        // 定时扫描
        VBox scheduleSection = section("定时扫描",
                "应用运行期间，按自定义周期自动重新扫描当前音源；正在扫描或设置面板打开时会跳过本次。");
        Label intervalLabel = UiUtils.label("扫描周期", "settings-field-label");
        HBox intervalRow = new HBox(8, scanIntervalField, scanIntervalUnit);
        intervalRow.setAlignment(Pos.CENTER_LEFT);
        Label intervalHint = UiUtils.label(
                "填写周期并选择单位后立即生效；0 表示关闭定时扫描，最长 365 天。",
                "settings-hint");
        intervalHint.setWrapText(true);
        HBox nextScanRow = new HBox(7,
                Icons.view(Icons.Glyph.CLOCK, 13, "settings-meta-icon"), nextScanLabel);
        nextScanRow.setAlignment(Pos.CENTER_LEFT);
        nextScanRow.setPadding(new Insets(2, 0, 0, 2));
        scheduleSection.getChildren().addAll(
                intervalLabel, intervalRow, scanIntervalSummary, nextScanRow, intervalHint);

        // 自动更新
        VBox updateSection = section("自动更新",
                "启动后自动检查 GitHub Releases，可在此下载并重启完成更新，用户数据不受影响。");
        Label currentVersion = UiUtils.label("当前版本 · v" + AppVersion.get(), "settings-meta");
        HBox updateActions = new HBox(9, checkUpdateButton, installUpdateButton);
        updateActions.setAlignment(Pos.CENTER_LEFT);
        VBox updateBox = new VBox(8, currentVersion, updateActions, updateStatus, updateProgress);
        updateBox.setAlignment(Pos.CENTER_LEFT);
        updateSection.getChildren().add(updateBox);

        // 外观
        VBox appearanceSection = section("外观",
                "选择浅色、深色或跟随系统；跟随系统时会随 Windows 深浅色设置自动变化。");
        HBox themeChoices = new HBox(10, lightChoice, darkChoice, systemChoice);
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
                "可直接播放 MP3、M4A、M4B、AAC、WAV、AIFF 和 FLAC；FLAC 直接解码播放，不会生成转码缓存。OGG、OPUS、WMA 仍会被刮削和展示，但暂时无法播放。");
        Label hint = UiUtils.label("歌词文件与歌曲同名，放在同一文件夹即可，例如：晴天.mp3 + 晴天.lrc。", "settings-hint");
        hint.setWrapText(true);
        formatSection.getChildren().add(hint);

        body.getChildren().addAll(
                sourceSection, divider(),
                scheduleSection, divider(),
                updateSection, divider(),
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
        ToggleButton target = switch (current) {
            case LIGHT -> lightChoice;
            case SYSTEM -> systemChoice;
            default -> darkChoice;
        };
        if (themeGroup.getSelectedToggle() != target) {
            target.setSelected(true);
        }
        lightChoice.getStyleClass().remove("selected");
        darkChoice.getStyleClass().remove("selected");
        systemChoice.getStyleClass().remove("selected");
        target.getStyleClass().add("selected");
        updatingThemeChoices = false;
    }

    public enum UpdateState {
        IDLE,
        CHECKING,
        UP_TO_DATE,
        AVAILABLE,
        DOWNLOADING,
        PREPARING,
        READY,
        INSTALLING,
        ERROR,
        UNSUPPORTED
    }

    private enum ScanIntervalUnit {
        MINUTES("分钟", 1),
        HOURS("小时", 60),
        DAYS("天", 1440);

        private final String label;
        private final int minutes;

        ScanIntervalUnit(String label, int minutes) {
            this.label = label;
            this.minutes = minutes;
        }

        private static ScanIntervalUnit displayUnit(int totalMinutes) {
            if (totalMinutes > 0 && totalMinutes % DAYS.minutes == 0) {
                return DAYS;
            }
            if (totalMinutes > 0 && totalMinutes % HOURS.minutes == 0) {
                return HOURS;
            }
            return MINUTES;
        }

        @Override
        public String toString() {
            return label;
        }
    }

}
