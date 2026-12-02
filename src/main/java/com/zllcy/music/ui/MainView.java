package com.zllcy.music.ui;

import com.zllcy.music.config.AppConfig;
import com.zllcy.music.config.ConfigService;
import com.zllcy.music.library.FavoritesService;
import com.zllcy.music.library.LibraryService;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.library.ScanResult;
import com.zllcy.music.model.AppTheme;
import com.zllcy.music.model.LibraryView;
import com.zllcy.music.model.PlaybackMode;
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
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 应用外壳：Apple Music 风格的三栏布局、窗口装饰、播放编排、扫描与配置持久化。
 */
public final class MainView extends StackPane implements PlayerUiHost {

    private static final String THEME_DARK_CLASS = "theme-dark";
    private static final String THEME_LIGHT_CLASS = "theme-light";

    private final Stage stage;
    private final ConfigService configService;
    private final AppConfig config;
    private final LibraryService libraryService = new LibraryService();
    private final FavoritesService favorites = new FavoritesService();
    private final PlaybackService playback = new PlaybackService();
    private final ExecutorService ioExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final ObservableList<Track> tracks = FXCollections.observableArrayList();
    private final ObjectProperty<LibraryView> activeView = new SimpleObjectProperty<>(LibraryView.ALL);
    private final ObjectProperty<AppTheme> theme;
    private final PauseTransition saveDebounce = new PauseTransition(Duration.millis(420));
    private final Rectangle surfaceClip = new Rectangle();
    private final StackPane surface = new StackPane();
    private final ToastHost toastHost = new ToastHost();

    private final Sidebar sidebar;
    private final LibraryPane libraryPane;
    private final NowPlayingPane nowPlayingPane;
    private final PlayerBar playerBar;
    private final SettingsOverlay settingsOverlay;
    private final WindowChrome windowChrome;
    private final HBox titleBar;

    private long latestScanAt;
    private long dataGeneration;
    private long scanGeneration;
    private boolean scanning;
    private AtomicBoolean scanCancelFlag;
    private String loadedDirectory = "";
    private boolean initialized;
    private boolean disposed;
    private boolean keyboardInstalled;

    public MainView(Stage stage) {
        this.stage = stage;
        this.configService = new ConfigService();
        this.config = configService.load();
        this.latestScanAt = config.getLastScanAt();
        this.theme = new SimpleObjectProperty<>(AppTheme.fromConfig(config.getTheme()));
        favorites.setAll(config.getFavoriteLocations());
        playback.setInitialState(config.getVolume(), parsePlaybackMode(config.getPlaybackMode()));

        getStyleClass().addAll("window-root", themeClass(theme.get()));

        Region backdrop = new Region();
        backdrop.getStyleClass().add("window-backdrop");
        surface.getStyleClass().add("window-surface");
        surfaceClip.widthProperty().bind(surface.widthProperty());
        surfaceClip.heightProperty().bind(surface.heightProperty());
        surface.setClip(surfaceClip);
        getChildren().addAll(backdrop, surface);
        getStyleClass().addListener((ListChangeListener<String>) change -> updateSurfaceClip());
        updateSurfaceClip();

        titleBar = new HBox(13);
        titleBar.getStyleClass().add("title-bar");
        titleBar.setAlignment(Pos.CENTER_LEFT);
        titleBar.setPadding(new Insets(0, 0, 0, 16));
        titleBar.setMinHeight(52);
        titleBar.setPrefHeight(52);
        titleBar.setMaxHeight(52);
        windowChrome = new WindowChrome(stage, this, titleBar);

        HBox windowControls = windowChrome.createWindowControls();
        Label appTitle = UiUtils.label("ZLLCY MUSIC", "app-title");
        Label appSubtitle = UiUtils.label("音乐资料库", "app-subtitle");
        VBox brandText = new VBox(0, appTitle, appSubtitle);
        brandText.setAlignment(Pos.CENTER_LEFT);
        HBox brand = new HBox(9, AppBrand.logoView(26), brandText);
        brand.setAlignment(Pos.CENTER_LEFT);

        ThemeToggle themeToggle = new ThemeToggle(theme, this::toggleTheme);
        Button settingsButton = UiUtils.iconButton(Icons.Glyph.SETTINGS, 16, 30, "设置");
        settingsButton.getStyleClass().add("title-action");
        settingsButton.setOnAction(event -> openSettings());

        titleBar.getChildren().addAll(
                brand,
                UiUtils.spacer(),
                themeToggle,
                settingsButton,
                windowControls);

        sidebar = new Sidebar(activeView);
        sidebar.setOnOpenSettings(this::openSettings);
        libraryPane = new LibraryPane(tracks, activeView, playback, this, favorites);
        libraryPane.setMinWidth(300);
        libraryPane.setOnCancelScan(this::cancelScan);
        nowPlayingPane = new NowPlayingPane(playback, ioExecutor);
        playerBar = new PlayerBar(playback, favorites);
        playerBar.setOnPlayRequest(this::playOrResume);
        settingsOverlay = new SettingsOverlay(theme);
        settingsOverlay.setOnChooseFolder(this::chooseLibraryFolder);
        settingsOverlay.setOnRescan(this::requestScan);
        settingsOverlay.setOnCancelScan(this::cancelScan);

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
        appLayout.setTop(titleBar);
        appLayout.setCenter(content);
        appLayout.setBottom(playerDock);
        surface.getChildren().addAll(appLayout, settingsOverlay, toastHost);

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
        sidebar.setDirectory(config.getLibraryDirectory());
        libraryPane.setLibraryDirectory(config.getLibraryDirectory());
        settingsOverlay.setDirectory(config.getLibraryDirectory());
        sidebar.setLastScanAt(latestScanAt);
        updateSummary();

        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                installKeyboardShortcuts(newScene);
            }
        });
    }

    public void initialize() {
        if (initialized || disposed) {
            return;
        }
        initialized = true;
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
                if (disposed || requestGeneration != dataGeneration) {
                    return;
                }
                if (cached.isPresent()) {
                    tracks.setAll(cached.get());
                    loadedDirectory = root.toString();
                    sidebar.setLastScanAt(latestScanAt);
                    updateSummary();
                } else {
                    beginScan(root);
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
            if (config.getLibraryDirectory().isBlank()) {
                openSettings();
                toastHost.showInfo("先选择音乐文件夹，再开始播放");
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
        if (scanning) {
            toastHost.showInfo("扫描正在进行中");
            return;
        }
        String directory = config.getLibraryDirectory();
        if (directory.isBlank()) {
            openSettings();
            toastHost.showInfo("请先选择音乐文件夹");
            return;
        }
        Path root;
        try {
            root = Path.of(directory).toAbsolutePath().normalize();
        } catch (Exception e) {
            toastHost.showError("音乐文件夹路径无效，请重新选择");
            openSettings();
            return;
        }
        if (!Files.isDirectory(root)) {
            toastHost.showError("音乐文件夹不存在，请重新选择");
            openSettings();
            return;
        }
        beginScan(root);
    }

    @Override
    public void openSettings() {
        settingsOverlay.setDirectory(config.getLibraryDirectory());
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

        dataGeneration++;
        loadedDirectory = "";
        latestScanAt = 0;
        config.setLibraryDirectory(root.toString());
        config.setLastScanAt(0);
        sidebar.setDirectory(root.toString());
        sidebar.setLastScanAt(0);
        libraryPane.setLibraryDirectory(root.toString());
        settingsOverlay.setDirectory(root.toString());
        tracks.clear();
        updateSummary();
        scheduleConfigSave();
        beginScan(root);
    }

    private void beginScan(Path root) {
        if (scanning || disposed) {
            return;
        }
        scanning = true;
        dataGeneration++;
        scanCancelFlag = new AtomicBoolean(false);
        long generation = ++scanGeneration;
        String normalized = root.toAbsolutePath().normalize().toString();
        List<Track> previous = normalized.equalsIgnoreCase(loadedDirectory)
                ? List.copyOf(tracks)
                : List.of();

        sidebar.setDirectory(config.getLibraryDirectory());
        sidebar.setScanning(true);
        libraryPane.setLibraryDirectory(normalized);
        libraryPane.setScanning(true);
        settingsOverlay.setScanning(true);

        AtomicLong lastUiUpdate = new AtomicLong(System.nanoTime());
        Consumer<ScanProgress> progress = scanProgress -> {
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

        Thread.ofVirtual().name("zllcy-library-scan").start(() -> {
            try {
                ScanResult result = libraryService.scan(
                        root, previous, progress, () -> scanCancelFlag.get());
                Platform.runLater(() -> onScanSucceeded(generation, root, result));
            } catch (CancellationException e) {
                Platform.runLater(() -> onScanCancelled(generation));
            } catch (Throwable e) {
                Platform.runLater(() -> onScanFailed(generation, e));
            }
        });
    }

    private void onScanSucceeded(long generation, Path root, ScanResult result) {
        if (disposed || generation != scanGeneration) {
            return;
        }
        scanning = false;
        scanCancelFlag = null;
        loadedDirectory = result.directory();
        latestScanAt = result.scannedAt();
        config.setLibraryDirectory(root.toString());
        config.setLastScanAt(latestScanAt);
        tracks.setAll(result.tracks());

        sidebar.setScanning(false);
        sidebar.setDirectory(root.toString());
        sidebar.setLastScanAt(latestScanAt);
        libraryPane.setScanning(false);
        libraryPane.setLibraryDirectory(root.toString());
        settingsOverlay.setScanning(false);
        settingsOverlay.setDirectory(root.toString());
        updateSummary();
        saveConfigNow();

        for (String warning : result.warnings()) {
            System.err.println("[library] " + warning);
        }
        if (result.tracks().isEmpty()) {
            toastHost.showInfo("扫描完成，没有找到音乐文件");
            return;
        }
        int lyricCount = result.lyricCount();
        String suffix = result.failed() > 0 ? "，另有 " + result.failed() + " 个文件未能读取" : "";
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

    private void onScanFailed(long generation, Throwable error) {
        if (disposed || generation != scanGeneration) {
            return;
        }
        scanning = false;
        scanCancelFlag = null;
        resetScanUi();
        String message = error.getMessage() == null || error.getMessage().isBlank()
                ? "无法读取音乐文件夹"
                : error.getMessage();
        toastHost.showError("刮削失败：" + message);
    }

    private void resetScanUi() {
        sidebar.setScanning(false);
        sidebar.setDirectory(config.getLibraryDirectory());
        sidebar.setLastScanAt(latestScanAt);
        libraryPane.setScanning(false);
        libraryPane.setLibraryDirectory(config.getLibraryDirectory());
        settingsOverlay.setScanning(false);
        settingsOverlay.setDirectory(config.getLibraryDirectory());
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

    private void updateSummary() {
        int lyricCount = (int) tracks.stream().filter(Track::hasLyrics).count();
        int favoriteCount = (int) tracks.stream().filter(favorites::isFavorite).count();
        sidebar.setCounts(tracks.size(), favoriteCount, lyricCount);
        updateSettingsStats();
    }

    private void updateSettingsStats() {
        long bytes = tracks.stream().mapToLong(Track::getFileSize).sum();
        int lyricCount = (int) tracks.stream().filter(Track::hasLyrics).count();
        settingsOverlay.setStats(tracks.size(), lyricCount, bytes, latestScanAt);
    }

    private void scheduleConfigSave() {
        if (disposed) {
            return;
        }
        saveDebounce.playFromStart();
    }

    private void saveConfigNow() {
        config.setTheme(theme.get().cssClass());
        config.setVolume(playback.volumeProperty().get());
        PlaybackMode mode = playback.getPlaybackMode();
        config.setPlaybackMode((mode == null ? PlaybackMode.SHUFFLE : mode).name());
        config.setLastScanAt(latestScanAt);
        config.setFavoriteLocations(favorites.snapshot());
        configService.save(config);
    }

    private void updateSurfaceClip() {
        boolean maximized = getStyleClass().contains("maximized");
        double arc = maximized ? 0 : 36;
        surfaceClip.setArcWidth(arc);
        surfaceClip.setArcHeight(arc);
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
