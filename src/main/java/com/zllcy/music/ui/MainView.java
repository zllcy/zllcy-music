package com.zllcy.music.ui;

import com.zllcy.music.config.AppConfig;
import com.zllcy.music.config.ConfigService;
import com.zllcy.music.library.FavoritesService;
import com.zllcy.music.library.LibraryService;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.library.ScanResult;
import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.library.WebDavLibraryService;
import com.zllcy.music.model.AppTheme;
import com.zllcy.music.model.LibraryView;
import com.zllcy.music.model.PlaybackMode;
import com.zllcy.music.model.SourceType;
import com.zllcy.music.model.Track;
import com.zllcy.music.playback.PlaybackService;
import com.zllcy.music.ui.components.LibraryPane;
import com.zllcy.music.ui.components.NowPlayingPane;
import com.zllcy.music.ui.components.PlayerBar;
import com.zllcy.music.ui.components.SettingsOverlay;
import com.zllcy.music.ui.components.Sidebar;
import com.zllcy.music.ui.components.ThemeToggle;
import com.zllcy.music.ui.components.ToastHost;
import com.zllcy.music.ui.controls.SeekBar;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.SetChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Slider;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 应用外壳：Apple Music 风格的三栏布局、播放编排、扫描与配置持久化。
 */
public final class MainView extends StackPane implements PlayerUiHost {

    private static final String THEME_DARK_CLASS = "theme-dark";
    private static final String THEME_LIGHT_CLASS = "theme-light";
    private static final long AUTO_SCAN_CHECK_SECONDS = 60;

    private final Stage stage;
    private final ConfigService configService;
    private final AppConfig config;
    private final LibraryService libraryService = new LibraryService();
    private final WebDavLibraryService webDavLibraryService = new WebDavLibraryService();
    private final FavoritesService favorites = new FavoritesService();
    private final PlaybackService playback = new PlaybackService();
    private final ExecutorService ioExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService autoScanScheduler =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "zllcy-auto-scan");
                thread.setDaemon(true);
                return thread;
            });
    private final ObservableList<Track> tracks = FXCollections.observableArrayList();
    private final ObjectProperty<LibraryView> activeView = new SimpleObjectProperty<>(LibraryView.ALL);
    private final ObjectProperty<AppTheme> theme;
    private final PauseTransition saveDebounce = new PauseTransition(Duration.millis(420));
    private final ToastHost toastHost = new ToastHost();

    private final Sidebar sidebar;
    private final LibraryPane libraryPane;
    private final NowPlayingPane nowPlayingPane;
    private final PlayerBar playerBar;
    private final SettingsOverlay settingsOverlay;

    private long localLastScanAt;
    private long webdavLastScanAt;
    private long dataGeneration;
    private long scanGeneration;
    private boolean scanning;
    private AtomicBoolean scanCancelFlag;
    private String loadedDirectory = "";
    private String loadedSourceKey = "";
    private SourceType sourceType;
    private ScheduledFuture<?> autoScanTask;
    private long lastAutoScanAttemptAt;
    private boolean initialized;
    private boolean disposed;
    private boolean keyboardInstalled;

    public MainView(Stage stage) {
        this.stage = stage;
        this.configService = new ConfigService();
        this.config = configService.load();
        this.localLastScanAt = config.getLastScanAt();
        this.webdavLastScanAt = config.getWebdavLastScanAt();
        this.sourceType = SourceType.fromConfig(config.getSourceType());
        this.theme = new SimpleObjectProperty<>(AppTheme.fromConfig(config.getTheme()));
        favorites.setAll(config.getFavoriteLocations());
        playback.setInitialState(config.getVolume(), parsePlaybackMode(config.getPlaybackMode()));

        getStyleClass().addAll("app-root", themeClass(theme.get()));

        ThemeToggle themeToggle = new ThemeToggle(theme, this::toggleTheme);
        Button settingsButton = UiUtils.iconButton(Icons.Glyph.SETTINGS, 16, 30, "设置");
        settingsButton.setOnAction(event -> openSettings());

        sidebar = new Sidebar(activeView);
        sidebar.setOnOpenSettings(this::openSettings);
        libraryPane = new LibraryPane(tracks, activeView, playback, this, favorites);
        libraryPane.setMinWidth(300);
        libraryPane.setHeaderActions(themeToggle, settingsButton);
        libraryPane.setOnCancelScan(this::cancelScan);
        nowPlayingPane = new NowPlayingPane(playback, ioExecutor);
        playerBar = new PlayerBar(playback, favorites);
        playerBar.setOnPlayRequest(this::playOrResume);
        settingsOverlay = new SettingsOverlay(theme);
        settingsOverlay.setOnChooseFolder(this::chooseLibraryFolder);
        settingsOverlay.setOnRescan(this::requestScan);
        settingsOverlay.setOnCancelScan(this::cancelScan);
        settingsOverlay.setOnSourceTypeChanged(this::changeSourceType);
        settingsOverlay.setOnTestWebDav(this::testWebDavConnection);
        settingsOverlay.setOnSaveWebDav(this::saveWebDavSettings);
        settingsOverlay.setOnScanIntervalChanged(this::setScanInterval);

        HBox content = new HBox(sidebar, libraryPane, nowPlayingPane);
        content.getStyleClass().add("content-area");
        content.setFillHeight(true);
        HBox.setHgrow(libraryPane, Priority.ALWAYS);

        HBox playerDock = new HBox(playerBar);
        playerDock.getStyleClass().add("player-dock");
        playerDock.setAlignment(Pos.CENTER);
        HBox.setHgrow(playerBar, Priority.ALWAYS);

        BorderPane appLayout = new BorderPane();
        appLayout.getStyleClass().add("app-layout");
        appLayout.setCenter(content);
        appLayout.setBottom(playerDock);
        getChildren().addAll(appLayout, settingsOverlay, toastHost);

        playback.setErrorHandler((track, message) -> toastHost.showError(message));
        theme.addListener((obs, oldTheme, newTheme) -> {
            if (newTheme == null) {
                return;
            }
            applyTheme(newTheme);
            config.setTheme(newTheme.cssClass());
            scheduleConfigSave();
        });
        playback.volumeProperty().addListener((obs, oldValue, newValue) -> {
            config.setVolume(newValue.doubleValue());
            scheduleConfigSave();
        });
        playback.playbackModeProperty().addListener((obs, oldValue, newValue) -> {
            PlaybackMode mode = newValue == null ? PlaybackMode.SHUFFLE : newValue;
            config.setPlaybackMode(mode.name());
            scheduleConfigSave();
        });
        tracks.addListener((ListChangeListener<Track>) change -> updateSummary());
        favorites.locations().addListener((SetChangeListener<String>) change -> {
            config.setFavoriteLocations(favorites.snapshot());
            updateSummary();
            scheduleConfigSave();
        });
        saveDebounce.setOnFinished(event -> saveConfigNow());

        applyTheme(theme.get());
        refreshSourceDisplay();
        updateRemotePlaybackSource();
        updateSummary();

        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                installKeyboardShortcuts(newScene);
            }
        });
    }

    /** 供应用入口同步系统标题栏的配色。 */
    public ObjectProperty<AppTheme> themeProperty() {
        return theme;
    }

    public void initialize() {
        if (initialized || disposed) {
            return;
        }
        initialized = true;
        restartAutoScanTask();
        if (sourceType == SourceType.WEBDAV) {
            loadWebDavLibrary();
        } else {
            loadLocalLibrary();
        }
    }

    private void loadLocalLibrary() {
        String directory = config.getLibraryDirectory();
        if (directory.isBlank()) {
            return;
        }

        Path root;
        try {
            root = Path.of(directory).toAbsolutePath().normalize();
        } catch (Exception e) {
            toastHost.showError("音乐文件夹路径无效，请重新选择");
            Platform.runLater(this::openSettings);
            return;
        }
        if (!Files.isDirectory(root)) {
            toastHost.showError("音乐文件夹不存在，请重新选择");
            Platform.runLater(this::openSettings);
            return;
        }

        long requestGeneration = dataGeneration;
        ioExecutor.execute(() -> {
            Optional<List<Track>> cached = libraryService.loadCacheFor(directory);
            Platform.runLater(() -> {
                if (disposed || requestGeneration != dataGeneration || sourceType != SourceType.LOCAL) {
                    return;
                }
                if (cached.isPresent()) {
                    tracks.setAll(cached.get());
                    loadedDirectory = root.toString();
                    sidebar.setLastScanAt(localLastScanAt);
                    updateSummary();
                    maybeAutoScan();
                } else {
                    beginScan(root);
                }
            });
        });
    }

    private void loadWebDavLibrary() {
        WebDavConfig source = currentWebDavConfig();
        if (source == null) {
            return;
        }
        long requestGeneration = dataGeneration;
        ioExecutor.execute(() -> {
            Optional<List<Track>> cached = webDavLibraryService.loadCache(source);
            Platform.runLater(() -> {
                if (disposed || requestGeneration != dataGeneration || sourceType != SourceType.WEBDAV) {
                    return;
                }
                if (cached.isPresent()) {
                    tracks.setAll(cached.get());
                    loadedSourceKey = source.sourceKey();
                    sidebar.setLastScanAt(webdavLastScanAt);
                    updateSummary();
                    maybeAutoScan();
                } else {
                    beginWebDavScan();
                }
            });
        });
    }

    public void shutdown() {
        if (disposed) {
            return;
        }
        disposed = true;
        if (scanCancelFlag != null) {
            scanCancelFlag.set(true);
        }
        saveDebounce.stop();
        saveConfigNow();
        persistWebDavDurations();
        if (autoScanTask != null) {
            autoScanTask.cancel(false);
            autoScanTask = null;
        }
        autoScanScheduler.shutdownNow();
        playback.dispose();
        ioExecutor.shutdownNow();
    }

    @Override
    public void playTrack(List<Track> visibleTracks, Track selected) {
        if (selected == null || visibleTracks == null || visibleTracks.isEmpty()) {
            return;
        }
        playback.playFrom(visibleTracks, selected);
    }

    @Override
    public void playOrResume() {
        if (playback.getCurrentTrack() != null) {
            playback.togglePlayPause();
            return;
        }
        List<Track> visible = libraryPane.visibleTracks();
        if (visible.isEmpty()) {
            if (!isActiveSourceConfigured()) {
                openSettings();
                toastHost.showInfo(sourceType == SourceType.WEBDAV
                        ? "先配置 WebDAV 音乐源，再开始播放"
                        : "先选择音乐文件夹，再开始播放");
            } else {
                toastHost.showInfo("资料库里还没有可播放的歌曲");
            }
            return;
        }
        Track firstPlayable = visible.stream()
                .filter(Track::isPlayable)
                .findFirst()
                .orElse(null);
        if (firstPlayable == null) {
            toastHost.showError("当前资料库中没有可播放的音频格式");
            return;
        }
        playback.playFrom(visible, firstPlayable);
    }

    @Override
    public void requestScan() {
        requestScan(true);
    }

    private void requestScan(boolean interactive) {
        if (scanning) {
            if (interactive) {
                toastHost.showInfo("扫描正在进行中");
            }
            return;
        }
        if (sourceType == SourceType.WEBDAV) {
            if (currentWebDavConfig() == null) {
                if (interactive) {
                    openSettings();
                    toastHost.showInfo("请先填写 WebDAV 服务器地址");
                }
                return;
            }
            beginWebDavScan(!interactive);
            return;
        }
        String directory = config.getLibraryDirectory();
        if (directory.isBlank()) {
            if (interactive) {
                openSettings();
                toastHost.showInfo("请先选择音乐文件夹");
            }
            return;
        }
        Path root;
        try {
            root = Path.of(directory).toAbsolutePath().normalize();
        } catch (Exception e) {
            if (interactive) {
                toastHost.showError("音乐文件夹路径无效，请重新选择");
                openSettings();
            }
            return;
        }
        if (!Files.isDirectory(root)) {
            if (interactive) {
                toastHost.showError("音乐文件夹不存在，请重新选择");
                openSettings();
            }
            return;
        }
        beginScan(root, !interactive);
    }

    private void setScanInterval(int minutes) {
        int value = Math.max(0, Math.min(minutes, AppConfig.MAX_SCAN_INTERVAL_MINUTES));
        if (config.getScanIntervalMinutes() == value) {
            return;
        }
        config.setScanIntervalMinutes(value);
        scheduleConfigSave();
        restartAutoScanTask();
        updateNextScanDisplay();
    }

    private void restartAutoScanTask() {
        if (autoScanTask != null) {
            autoScanTask.cancel(false);
            autoScanTask = null;
        }
        if (disposed || config.getScanIntervalMinutes() <= 0) {
            return;
        }
        autoScanTask = autoScanScheduler.scheduleWithFixedDelay(() -> {
            if (!disposed) {
                Platform.runLater(this::maybeAutoScan);
            }
        }, AUTO_SCAN_CHECK_SECONDS, AUTO_SCAN_CHECK_SECONDS, TimeUnit.SECONDS);
    }

    private void maybeAutoScan() {
        updateNextScanDisplay();
        int minutes = config.getScanIntervalMinutes();
        if (disposed || !initialized || minutes <= 0 || scanning
                || settingsOverlay.isOpen() || !isActiveSourceConfigured()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (nextAutoScanAt() > now) {
            return;
        }
        lastAutoScanAttemptAt = now;
        requestScan(false);
    }

    private long nextAutoScanAt() {
        int minutes = config.getScanIntervalMinutes();
        if (minutes <= 0) {
            return 0;
        }
        long lastActivity = Math.max(activeLastScanAt(), lastAutoScanAttemptAt);
        if (lastActivity <= 0) {
            return 0;
        }
        return lastActivity + minutes * 60_000L;
    }

    private void updateNextScanDisplay() {
        settingsOverlay.setNextScan(nextAutoScanAt(),
                config.getScanIntervalMinutes() > 0,
                isActiveSourceConfigured());
    }

    @Override
    public void openSettings() {
        settingsOverlay.setSourceType(sourceType);
        settingsOverlay.setDirectory(config.getLibraryDirectory());
        settingsOverlay.setWebDavValues(config.getWebdavUrl(), config.getWebdavUsername(),
                config.getWebdavPassword(), config.getWebdavRoot());
        settingsOverlay.setWebDavStatus("", false);
        settingsOverlay.setScanInterval(config.getScanIntervalMinutes());
        updateSettingsStats();
        settingsOverlay.open();
    }

    @Override
    public void notifyInfo(String message) {
        toastHost.showInfo(message);
    }

    @Override
    public void notifyError(String message) {
        toastHost.showError(message);
    }

    private void toggleTheme() {
        theme.set(theme.get() == AppTheme.DARK ? AppTheme.LIGHT : AppTheme.DARK);
    }

    private void applyTheme(AppTheme value) {
        getStyleClass().removeAll(THEME_DARK_CLASS, THEME_LIGHT_CLASS);
        getStyleClass().add(themeClass(value));
    }

    private static String themeClass(AppTheme value) {
        return value == AppTheme.LIGHT ? THEME_LIGHT_CLASS : THEME_DARK_CLASS;
    }

    private void installKeyboardShortcuts(Scene scene) {
        if (keyboardInstalled) {
            return;
        }
        keyboardInstalled = true;
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (settingsOverlay.isOpen()) {
                if (event.getCode() == KeyCode.ESCAPE) {
                    settingsOverlay.close();
                    event.consume();
                }
                return;
            }
            boolean shortcut = event.isControlDown() || event.isMetaDown();
            if (shortcut && event.getCode() == KeyCode.F) {
                libraryPane.focusSearch();
                event.consume();
                return;
            }
            if (shortcut && event.getCode() == KeyCode.COMMA) {
                openSettings();
                event.consume();
                return;
            }
            if (shortcut && event.getCode() == KeyCode.R) {
                requestScan();
                event.consume();
                return;
            }
            if (event.getCode() == KeyCode.SPACE) {
                Node focus = scene.getFocusOwner();
                if (!(focus instanceof TextInputControl)
                        && !(focus instanceof ButtonBase)
                        && !(focus instanceof Slider)
                        && !(focus instanceof SeekBar)
                        && !hasInteractiveAncestor(focus)) {
                    playOrResume();
                    event.consume();
                }
            }
        });
    }

    private static boolean hasInteractiveAncestor(Node focus) {
        Node current = focus;
        while (current != null) {
            if (current.getStyleClass().contains("interactive")) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    private void chooseLibraryFolder() {
        if (scanning) {
            toastHost.showInfo("请等待扫描结束或先取消扫描");
            return;
        }
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("选择音乐文件夹");
        String current = config.getLibraryDirectory();
        if (!current.isBlank()) {
            try {
                Path currentPath = Path.of(current);
                if (Files.isDirectory(currentPath)) {
                    chooser.setInitialDirectory(currentPath.toFile());
                }
            } catch (Exception ignored) {
                // 上一次的文件夹不可用也没有关系，文件选择器会使用默认位置。
            }
        }
        File selected = chooser.showDialog(stage);
        if (selected == null) {
            return;
        }

        Path root;
        try {
            root = selected.toPath().toAbsolutePath().normalize();
        } catch (Exception e) {
            toastHost.showError("无法读取所选文件夹");
            return;
        }
        if (!Files.isDirectory(root)) {
            toastHost.showError("所选文件夹不可访问");
            return;
        }

        if (sourceType != SourceType.LOCAL) {
            sourceType = SourceType.LOCAL;
            config.setSourceType(SourceType.LOCAL.name());
            loadedSourceKey = "";
            updateRemotePlaybackSource();
        }
        dataGeneration++;
        lastAutoScanAttemptAt = 0;
        loadedDirectory = "";
        localLastScanAt = 0;
        config.setLibraryDirectory(root.toString());
        config.setLastScanAt(0);
        sidebar.setDirectory(root.toString());
        sidebar.setLastScanAt(0);
        libraryPane.setRemoteSource(false);
        libraryPane.setLibraryDirectory(root.toString());
        settingsOverlay.setSourceType(SourceType.LOCAL);
        settingsOverlay.setDirectory(root.toString());
        tracks.clear();
        updateSummary();
        scheduleConfigSave();
        beginScan(root);
    }

    private void beginScan(Path root) {
        beginScan(root, false);
    }

    private void beginScan(Path root, boolean automatic) {
        if (scanning || disposed) {
            return;
        }
        scanning = true;
        lastAutoScanAttemptAt = System.currentTimeMillis();
        dataGeneration++;
        scanCancelFlag = new AtomicBoolean(false);
        long generation = ++scanGeneration;
        String normalized = root.toAbsolutePath().normalize().toString();
        List<Track> previous = normalized.equalsIgnoreCase(loadedDirectory)
                ? List.copyOf(tracks)
                : List.of();

        sidebar.setDirectory(config.getLibraryDirectory());
        sidebar.setScanning(true);
        libraryPane.setRemoteSource(false);
        libraryPane.setLibraryDirectory(normalized);
        libraryPane.setScanning(true);
        settingsOverlay.setSourceType(SourceType.LOCAL);
        settingsOverlay.setScanning(true);

        Consumer<ScanProgress> progress = createScanProgressConsumer(generation);

        Thread.ofVirtual().name("zllcy-library-scan").start(() -> {
            try {
                ScanResult result = libraryService.scan(
                        root, previous, progress, () -> scanCancelFlag.get());
                Platform.runLater(() -> onScanSucceeded(generation, root, result, automatic));
            } catch (CancellationException e) {
                Platform.runLater(() -> onScanCancelled(generation));
            } catch (Throwable e) {
                Platform.runLater(() -> onScanFailed(generation, e, automatic));
            }
        });
    }

    private void onScanSucceeded(long generation, Path root, ScanResult result, boolean automatic) {
        if (disposed || generation != scanGeneration) {
            return;
        }
        scanning = false;
        scanCancelFlag = null;
        loadedDirectory = result.directory();
        localLastScanAt = result.scannedAt();
        config.setLibraryDirectory(root.toString());
        config.setLastScanAt(localLastScanAt);
        tracks.setAll(result.tracks());

        sidebar.setScanning(false);
        sidebar.setDirectory(root.toString());
        sidebar.setLastScanAt(localLastScanAt);
        libraryPane.setScanning(false);
        libraryPane.setRemoteSource(false);
        libraryPane.setLibraryDirectory(root.toString());
        settingsOverlay.setScanning(false);
        settingsOverlay.setSourceType(SourceType.LOCAL);
        settingsOverlay.setDirectory(root.toString());
        updateSummary();
        saveConfigNow();
        showScanSummary(result, false, !automatic);
    }

    private Consumer<ScanProgress> createScanProgressConsumer(long generation) {
        AtomicLong lastUiUpdate = new AtomicLong(System.nanoTime());
        return scanProgress -> {
            long now = System.nanoTime();
            boolean finalUpdate = scanProgress.total() > 0
                    && scanProgress.scanned() >= scanProgress.total();
            if (!finalUpdate && now - lastUiUpdate.get() < 70_000_000L) {
                return;
            }
            lastUiUpdate.set(now);
            Platform.runLater(() -> {
                if (disposed || generation != scanGeneration) {
                    return;
                }
                sidebar.updateScanProgress(scanProgress);
                libraryPane.updateScanProgress(scanProgress);
                settingsOverlay.updateScanProgress(scanProgress);
            });
        };
    }

    private void beginWebDavScan() {
        beginWebDavScan(false);
    }

    private void beginWebDavScan(boolean automatic) {
        if (scanning || disposed) {
            return;
        }
        WebDavConfig source = currentWebDavConfig();
        if (source == null) {
            if (!automatic) {
                openSettings();
                toastHost.showInfo("请先填写 WebDAV 服务器地址");
            }
            return;
        }

        scanning = true;
        lastAutoScanAttemptAt = System.currentTimeMillis();
        dataGeneration++;
        scanCancelFlag = new AtomicBoolean(false);
        long generation = ++scanGeneration;
        List<Track> previous = source.sourceKey().equals(loadedSourceKey)
                ? List.copyOf(tracks)
                : List.of();

        sidebar.setWebDav(source.displayName(), source.displayLocation());
        sidebar.setScanning(true);
        libraryPane.setRemoteSource(true);
        libraryPane.setLibraryDirectory(source.displayLocation());
        libraryPane.setScanning(true);
        settingsOverlay.setSourceType(SourceType.WEBDAV);
        settingsOverlay.setWebDavValues(source.url(), source.username(), source.password(), source.root());
        settingsOverlay.setScanning(true);
        settingsOverlay.setWebDavStatus("正在连接并读取 WebDAV 目录…", false);

        Consumer<ScanProgress> progress = createScanProgressConsumer(generation);
        Thread.ofVirtual().name("zllcy-webdav-scan").start(() -> {
            try {
                ScanResult result = webDavLibraryService.scan(
                        source, previous, progress, () -> scanCancelFlag.get());
                Platform.runLater(() -> onWebDavScanSucceeded(generation, source, result, automatic));
            } catch (CancellationException e) {
                Platform.runLater(() -> onScanCancelled(generation));
            } catch (Throwable e) {
                Platform.runLater(() -> onScanFailed(generation, e, automatic));
            }
        });
    }

    private void onWebDavScanSucceeded(long generation, WebDavConfig source, ScanResult result,
                                       boolean automatic) {
        if (disposed || generation != scanGeneration) {
            return;
        }
        scanning = false;
        scanCancelFlag = null;
        loadedSourceKey = source.sourceKey();
        webdavLastScanAt = result.scannedAt();
        config.setWebdavLastScanAt(webdavLastScanAt);
        tracks.setAll(result.tracks());

        sidebar.setScanning(false);
        sidebar.setWebDav(source.displayName(), source.displayLocation());
        sidebar.setLastScanAt(webdavLastScanAt);
        libraryPane.setScanning(false);
        libraryPane.setRemoteSource(true);
        libraryPane.setLibraryDirectory(source.displayLocation());
        settingsOverlay.setScanning(false);
        settingsOverlay.setSourceType(SourceType.WEBDAV);
        settingsOverlay.setWebDavStatus(result.tracks().isEmpty()
                ? "连接成功，但目录中没有找到音频文件"
                : "扫描完成 · " + result.tracks().size() + " 首歌曲", false);
        updateSummary();
        saveConfigNow();
        showScanSummary(result, true, !automatic);
    }

    private void showScanSummary(ScanResult result, boolean remote, boolean notify) {
        for (String warning : result.warnings()) {
            System.err.println(remote ? "[webdav] " + warning : "[library] " + warning);
        }
        if (!notify) {
            return;
        }
        if (result.tracks().isEmpty()) {
            toastHost.showInfo("扫描完成，没有找到音乐文件");
            return;
        }
        int lyricCount = result.lyricCount();
        String suffix = result.failed() > 0 ? "，另有 " + result.failed() + " 项未能读取" : "";
        toastHost.showSuccess("刮削完成 · " + result.tracks().size() + " 首歌曲，"
                + lyricCount + " 首带歌词" + suffix);
    }

    private void onScanCancelled(long generation) {
        if (disposed || generation != scanGeneration) {
            return;
        }
        scanning = false;
        scanCancelFlag = null;
        resetScanUi();
        toastHost.showInfo("已取消刮削");
    }

    private void onScanFailed(long generation, Throwable error, boolean automatic) {
        if (disposed || generation != scanGeneration) {
            return;
        }
        scanning = false;
        scanCancelFlag = null;
        resetScanUi();
        String message = error.getMessage() == null || error.getMessage().isBlank()
                ? "无法读取音乐文件夹"
                : error.getMessage();
        toastHost.showError((automatic ? "定时扫描失败：" : "刮削失败：") + message);
    }

    private void resetScanUi() {
        sidebar.setScanning(false);
        libraryPane.setScanning(false);
        settingsOverlay.setScanning(false);
        settingsOverlay.setWebDavStatus("", false);
        refreshSourceDisplay();
        updateSummary();
    }

    private void cancelScan() {
        if (!scanning) {
            return;
        }
        AtomicBoolean flag = scanCancelFlag;
        if (flag != null && flag.compareAndSet(false, true)) {
            toastHost.showInfo("正在取消扫描…");
        }
    }

    private void changeSourceType(SourceType type) {
        if (type == null || type == sourceType) {
            return;
        }
        if (scanning) {
            settingsOverlay.setSourceType(sourceType);
            toastHost.showInfo("请等待扫描结束或先取消扫描");
            return;
        }

        sourceType = type;
        config.setSourceType(type.name());
        dataGeneration++;
        lastAutoScanAttemptAt = 0;
        loadedDirectory = "";
        loadedSourceKey = "";
        tracks.clear();
        updateSummary();
        updateRemotePlaybackSource();
        refreshSourceDisplay();
        scheduleConfigSave();

        if (type == SourceType.WEBDAV) {
            if (currentWebDavConfig() == null) {
                settingsOverlay.setWebDavStatus("填写服务器地址后点击“保存并扫描”", false);
                return;
            }
            loadWebDavLibrary();
        } else {
            loadLocalLibrary();
        }
    }

    private void testWebDavConnection() {
        WebDavConfig source = webDavConfigFromFields();
        if (source == null) {
            settingsOverlay.setWebDavStatus("请先填写服务器地址", true);
            return;
        }
        settingsOverlay.setWebDavBusy(true);
        settingsOverlay.setWebDavStatus("正在连接 WebDAV…", false);
        Thread.ofVirtual().name("zllcy-webdav-test").start(() -> {
            try {
                int count = webDavLibraryService.testConnection(source);
                Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    settingsOverlay.setWebDavBusy(false);
                    settingsOverlay.setWebDavStatus("连接成功 · 根目录下有 " + count + " 个条目", false);
                    toastHost.showSuccess("WebDAV 连接成功");
                });
            } catch (Throwable e) {
                Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    String message = friendlyMessage(e);
                    settingsOverlay.setWebDavBusy(false);
                    settingsOverlay.setWebDavStatus("连接失败：" + message, true);
                    toastHost.showError("WebDAV 连接失败：" + message);
                });
            }
        });
    }

    private void saveWebDavSettings() {
        if (scanning) {
            toastHost.showInfo("扫描正在进行中");
            return;
        }
        WebDavConfig source = webDavConfigFromFields();
        if (source == null) {
            settingsOverlay.setWebDavStatus("请先填写服务器地址", true);
            return;
        }
        settingsOverlay.setWebDavBusy(true);
        settingsOverlay.setWebDavStatus("正在验证连接…", false);
        Thread.ofVirtual().name("zllcy-webdav-save").start(() -> {
            try {
                int count = webDavLibraryService.testConnection(source);
                Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    settingsOverlay.setWebDavBusy(false);
                    config.setWebdavUrl(source.url());
                    config.setWebdavUsername(source.username());
                    config.setWebdavPassword(source.password());
                    config.setWebdavRoot(source.root());
                    config.setSourceType(SourceType.WEBDAV.name());
                    sourceType = SourceType.WEBDAV;
                    loadedSourceKey = "";
                    dataGeneration++;
                    lastAutoScanAttemptAt = 0;
                    tracks.clear();
                    updateRemotePlaybackSource();
                    refreshSourceDisplay();
                    settingsOverlay.setWebDavValues(source.url(), source.username(),
                            source.password(), source.root());
                    settingsOverlay.setSourceType(SourceType.WEBDAV);
                    settingsOverlay.setWebDavStatus("连接成功 · 根目录下有 " + count + " 个条目", false);
                    updateSummary();
                    saveConfigNow();
                    beginWebDavScan();
                });
            } catch (Throwable e) {
                Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    String message = friendlyMessage(e);
                    settingsOverlay.setWebDavBusy(false);
                    settingsOverlay.setWebDavStatus("连接失败：" + message, true);
                    toastHost.showError("WebDAV 连接失败：" + message);
                });
            }
        });
    }

    private WebDavConfig webDavConfigFromFields() {
        String url = settingsOverlay.getWebDavUrl();
        if (url.isBlank()) {
            return null;
        }
        return new WebDavConfig(url, settingsOverlay.getWebDavUsername(),
                settingsOverlay.getWebDavPassword(), settingsOverlay.getWebDavRoot());
    }

    private WebDavConfig currentWebDavConfig() {
        String url = config.getWebdavUrl();
        if (url == null || url.isBlank()) {
            return null;
        }
        return new WebDavConfig(url, config.getWebdavUsername(),
                config.getWebdavPassword(), config.getWebdavRoot());
    }

    private void updateRemotePlaybackSource() {
        playback.setRemoteSource(sourceType == SourceType.WEBDAV ? currentWebDavConfig() : null);
    }

    private boolean isActiveSourceConfigured() {
        return sourceType == SourceType.WEBDAV
                ? currentWebDavConfig() != null
                : !config.getLibraryDirectory().isBlank();
    }

    private long activeLastScanAt() {
        return sourceType == SourceType.WEBDAV ? webdavLastScanAt : localLastScanAt;
    }

    private void refreshSourceDisplay() {
        if (sourceType == SourceType.WEBDAV) {
            WebDavConfig source = currentWebDavConfig();
            String name = source == null ? "" : source.displayName();
            String location = source == null ? "" : source.displayLocation();
            sidebar.setWebDav(name, location);
            libraryPane.setRemoteSource(true);
            libraryPane.setLibraryDirectory(location);
            settingsOverlay.setSourceType(SourceType.WEBDAV);
            settingsOverlay.setDirectory(config.getLibraryDirectory());
        } else {
            sidebar.setDirectory(config.getLibraryDirectory());
            libraryPane.setRemoteSource(false);
            libraryPane.setLibraryDirectory(config.getLibraryDirectory());
            settingsOverlay.setSourceType(SourceType.LOCAL);
            settingsOverlay.setDirectory(config.getLibraryDirectory());
        }
        sidebar.setLastScanAt(activeLastScanAt());
    }

    private static String friendlyMessage(Throwable error) {
        String message = error == null ? null : error.getMessage();
        return message == null || message.isBlank()
                ? (error == null ? "未知错误" : error.getClass().getSimpleName())
                : message;
    }

    private void updateSummary() {
        int lyricCount = (int) tracks.stream().filter(Track::hasLyrics).count();
        int favoriteCount = (int) tracks.stream().filter(favorites::isFavorite).count();
        sidebar.setCounts(tracks.size(), favoriteCount, lyricCount);
        updateSettingsStats();
    }

    private void updateSettingsStats() {
        long bytes = tracks.stream().mapToLong(Track::getFileSize).sum();
        int lyricCount = (int) tracks.stream().filter(Track::hasLyrics).count();
        settingsOverlay.setStats(tracks.size(), lyricCount, bytes, activeLastScanAt());
        updateNextScanDisplay();
    }

    private void scheduleConfigSave() {
        if (disposed) {
            return;
        }
        saveDebounce.playFromStart();
    }

    /** 退出时把播放过程中学到的远程歌曲时长写回缓存，下次打开列表即可显示。 */
    private void persistWebDavDurations() {
        if (scanning || sourceType != SourceType.WEBDAV || loadedSourceKey.isBlank() || tracks.isEmpty()) {
            return;
        }
        WebDavConfig source = currentWebDavConfig();
        if (source == null || !source.sourceKey().equals(loadedSourceKey)) {
            return;
        }
        try {
            webDavLibraryService.saveCache(source, webdavLastScanAt, List.copyOf(tracks));
        } catch (Exception e) {
            System.err.println("Cannot persist WebDAV library cache: " + e.getMessage());
        }
    }

    private void saveConfigNow() {
        config.setTheme(theme.get().cssClass());
        config.setVolume(playback.volumeProperty().get());
        PlaybackMode mode = playback.getPlaybackMode();
        config.setPlaybackMode((mode == null ? PlaybackMode.SHUFFLE : mode).name());
        config.setSourceType(sourceType.name());
        config.setLastScanAt(localLastScanAt);
        config.setWebdavLastScanAt(webdavLastScanAt);
        config.setFavoriteLocations(favorites.snapshot());
        configService.save(config);
    }

    private static PlaybackMode parsePlaybackMode(String value) {
        if (value == null || value.isBlank()) {
            return PlaybackMode.SHUFFLE;
        }
        try {
            return PlaybackMode.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return PlaybackMode.SHUFFLE;
        }
    }
}
