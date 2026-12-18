package com.zllcy.music.android;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.util.Log;
import android.widget.Toast;

import com.zllcy.music.AppVersion;
import com.zllcy.music.android.data.AndroidHttpTransport;
import com.zllcy.music.android.data.AndroidLocalLibraryService;
import com.zllcy.music.android.data.AndroidMetadataReader;
import com.zllcy.music.android.playback.AndroidAudioEngineFactory;
import com.zllcy.music.android.playback.MusicPlaybackService;
import com.zllcy.music.android.ui.ToastHost;
import com.zllcy.music.android.ui.UiUtils;
import com.zllcy.music.android.update.AndroidUpdateChecker;
import com.zllcy.music.android.update.AndroidUpdateDownloader;
import com.zllcy.music.config.AppConfig;
import com.zllcy.music.config.AppDataPaths;
import com.zllcy.music.config.ConfigService;
import com.zllcy.music.library.FavoritesService;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.library.ScanResult;
import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.library.WebDavLibraryService;
import com.zllcy.music.model.PlaybackMode;
import com.zllcy.music.model.SourceType;
import com.zllcy.music.model.Track;
import com.zllcy.music.net.HttpTransport;
import com.zllcy.music.playback.PlaybackService;
import com.zllcy.music.playback.RemoteAudioCache;
import com.zllcy.music.util.TextUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Android 端应用状态与业务编排中心：持有核心服务、调度扫描、持久化配置，
 * 并把状态变化回调给当前 Activity / Service。所有公开方法都在主线程调用。
 */
public final class MusicController implements PlaybackService.Listener {

    private static final String TAG = "ZllcyMusic";
    private static final long CONFIG_SAVE_DELAY_MS = 420L;
    private static final long AUTO_SCAN_CHECK_MS = 60_000L;
    private static final long AUTO_UPDATE_CHECK_DELAY_MS = 2_500L;
    private static final long WEBDAV_DURATION_PERSIST_DELAY_MS = 600L;
    private static final long PROGRESS_THROTTLE_NANOS = 70_000_000L;
    public static final String UPDATE_RELEASES_URL = AndroidUpdateChecker.RELEASES_PAGE_URL;

    public enum UpdateState {
        IDLE,
        CHECKING,
        UP_TO_DATE,
        AVAILABLE,
        DOWNLOADING,
        READY,
        ERROR
    }

    /** 界面与前台播放服务监听控制器状态；所有回调都在主线程发生。 */
    public interface Listener {
        default void onLibraryChanged() {
        }

        default void onScanStateChanged() {
        }

        default void onScanProgress(ScanProgress progress) {
        }

        default void onPlaybackStateChanged() {
        }

        default void onPositionChanged(double seconds) {
        }

        default void onDurationChanged(double seconds) {
        }

        default void onThemeChanged() {
        }

        default void onSourceChanged() {
        }

        default void onWebDavStatusChanged() {
        }

        default void onScanIntervalChanged() {
        }

        default void onAudioCacheChanged() {
        }

        default void onUpdateStateChanged() {
        }

        default void onOpenSettingsRequested() {
        }

        default void onToast(String message, ToastHost.Type type) {
        }
    }

    private final Context context;
    private final Handler handler = AppExecutors.mainHandler();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private final AppDataPaths paths;
    private final ConfigService configService;
    private final AppConfig config;
    private final AndroidMetadataReader metadataReader;
    private final AndroidLocalLibraryService localLibrary;
    private final HttpTransport httpTransport;
    private final WebDavLibraryService webDavLibrary;
    private final RemoteAudioCache audioCache;
    private final FavoritesService favorites = new FavoritesService();
    private final PlaybackService playback;
    private final AndroidUpdateChecker updateChecker;
    private final AndroidUpdateDownloader updateDownloader;

    private SourceType sourceType;
    private ThemePreference themePreference;

    private final List<Track> tracks = new ArrayList<>();
    private boolean initialized;
    private boolean settingsOpen;
    private boolean pendingOpenSettings;

    private boolean scanning;
    private AtomicBoolean scanCancelFlag;
    private long scanGeneration;
    private long dataGeneration;
    private long lastAutoScanAttemptAt;
    private long localLastScanAt;
    private long webdavLastScanAt;
    private String loadedDirectory = "";
    private String loadedSourceKey = "";
    private ScanProgress lastScanProgress;

    private boolean webDavBusy;
    private String webDavStatus = "";
    private boolean webDavStatusError;

    private long audioCacheBytes;
    private boolean clearingAudioCache;
    private long audioCacheGeneration;

    private UpdateState updateState = UpdateState.IDLE;
    private String updateMessage = "尚未检查更新";
    private String updateReleaseUrl = UPDATE_RELEASES_URL;
    private AndroidUpdateChecker.Release availableRelease;
    private int updateProgress = -1;
    private File downloadedUpdateApk;
    private long updateGeneration;

    private final Runnable saveConfigTask = this::saveConfigNow;
    private final Runnable persistDurationsTask = this::persistWebDavDurations;
    private final Runnable autoScanTicker = new Runnable() {
        @Override
        public void run() {
            if (config.getScanIntervalMinutes() <= 0) {
                return;
            }
            maybeAutoScan();
            handler.postDelayed(this, AUTO_SCAN_CHECK_MS);
        }
    };
    private final Runnable autoUpdateCheckTask = () -> {
        if (initialized) {
            checkForUpdates(true);
        }
    };
    private final Runnable favoritesListener = this::onFavoritesChanged;

    public MusicController(Context context) {
        this.context = context.getApplicationContext();
        Path home = new File(this.context.getFilesDir(), "zllcy-music").toPath();
        this.paths = new AppDataPaths(home);
        try {
            paths.ensureDirectories();
        } catch (IOException error) {
            Log.w(TAG, "无法创建应用数据目录：" + error.getMessage());
        }
        this.configService = new ConfigService(paths);
        this.config = configService.load();
        this.sourceType = SourceType.fromConfig(config.getSourceType());
        this.themePreference = ThemePreference.fromConfig(config.getTheme());
        this.localLastScanAt = config.getLastScanAt();
        this.webdavLastScanAt = config.getWebdavLastScanAt();

        this.metadataReader = new AndroidMetadataReader(this.context);
        this.localLibrary = new AndroidLocalLibraryService(this.context, paths, metadataReader);
        this.httpTransport = new AndroidHttpTransport();
        this.webDavLibrary = new WebDavLibraryService(paths, httpTransport, metadataReader);
        this.audioCache = new RemoteAudioCache(paths.audioCacheDirectory());
        this.updateChecker = new AndroidUpdateChecker(httpTransport);
        this.updateDownloader = new AndroidUpdateDownloader(this.context, httpTransport);

        this.favorites.setAll(config.getFavoriteLocations());
        this.playback = new PlaybackService(
                new AndroidAudioEngineFactory(this.context, httpTransport, audioCache),
                AppExecutors.mainExecutor());
        this.playback.setErrorHandler((track, message) -> showToast(message, ToastHost.Type.ERROR));
        this.playback.setInitialState(config.getVolume(), parsePlaybackMode(config.getPlaybackMode()));
        this.playback.addListener(this);
        this.favorites.addListener(favoritesListener);
        updateRemotePlaybackSource();
    }

    public void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;
        restartAutoScanTicker();
        handler.postDelayed(autoUpdateCheckTask, AUTO_UPDATE_CHECK_DELAY_MS);
        if (sourceType == SourceType.WEBDAV) {
            loadWebDavLibrary();
        } else {
            loadLocalLibrary();
        }
    }

    public void addListener(Listener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    // ------------------------------------------------------------------
    // 状态读取
    // ------------------------------------------------------------------

    public List<Track> tracks() {
        return new ArrayList<>(tracks);
    }

    public Path paths() {
        return paths.home();
    }

    public String configFilePath() {
        return paths.configFile().toString();
    }

    public SourceType sourceType() {
        return sourceType;
    }

    public ThemePreference themePreference() {
        return themePreference;
    }

    public FavoritesService favorites() {
        return favorites;
    }

    public PlaybackService playback() {
        return playback;
    }

    public boolean isScanning() {
        return scanning;
    }

    public ScanProgress lastScanProgress() {
        return lastScanProgress;
    }

    public String localDirectory() {
        return config.getLibraryDirectory();
    }

    /** 设置页路径框显示文本：本地路径或文件夹显示名，未选择时为提示文案。 */
    public String localDirectoryDisplay() {
        String directory = config.getLibraryDirectory();
        if (TextUtils.isBlank(directory)) {
            return "尚未选择音乐文件夹";
        }
        if (AndroidLocalLibraryService.isTreeUri(directory)) {
            return localLibrary.displayName(directory);
        }
        return directory;
    }

    /** 来源卡片显示的短名称，未配置时为空字符串。 */
    public String localDirectoryName() {
        String directory = config.getLibraryDirectory();
        if (TextUtils.isBlank(directory)) {
            return "";
        }
        return localLibrary.displayName(directory);
    }

    public String webDavUrl() {
        return config.getWebdavUrl();
    }

    public String webDavUsername() {
        return config.getWebdavUsername();
    }

    public String webDavPassword() {
        return config.getWebdavPassword();
    }

    public String webDavRoot() {
        return config.getWebdavRoot();
    }

    public boolean isActiveSourceConfigured() {
        return sourceType == SourceType.WEBDAV
                ? currentWebDavConfig() != null
                : !TextUtils.isBlank(config.getLibraryDirectory());
    }

    public long localLastScanAt() {
        return localLastScanAt;
    }

    public long webdavLastScanAt() {
        return webdavLastScanAt;
    }

    public long activeLastScanAt() {
        return sourceType == SourceType.WEBDAV ? webdavLastScanAt : localLastScanAt;
    }

    public int scanIntervalMinutes() {
        return config.getScanIntervalMinutes();
    }

    public long nextAutoScanAt() {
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

    public boolean webDavBusy() {
        return webDavBusy;
    }

    public String webDavStatus() {
        return webDavStatus;
    }

    public boolean webDavStatusError() {
        return webDavStatusError;
    }

    public long audioCacheBytes() {
        return audioCacheBytes;
    }

    public boolean clearingAudioCache() {
        return clearingAudioCache;
    }

    public UpdateState updateState() {
        return updateState;
    }

    public String updateMessage() {
        return updateMessage;
    }

    public String releaseUrl() {
        return updateReleaseUrl;
    }

    public boolean consumeOpenSettingsRequest() {
        boolean value = pendingOpenSettings;
        pendingOpenSettings = false;
        return value;
    }

    public void setSettingsOpen(boolean open) {
        settingsOpen = open;
        if (open) {
            if (!webDavBusy) {
                updateWebDavState(false, "", false);
            }
            refreshAudioCacheSize();
        }
    }

    // ------------------------------------------------------------------
    // 主题与偏好
    // ------------------------------------------------------------------

    public void setThemePreference(ThemePreference preference) {
        ThemePreference next = preference == null ? ThemePreference.DARK : preference;
        if (themePreference == next) {
            return;
        }
        themePreference = next;
        config.setTheme(next.key());
        scheduleConfigSave();
        notifyThemeChanged();
    }

    public void setScanInterval(int minutes) {
        int value = Math.max(0, Math.min(minutes, AppConfig.MAX_SCAN_INTERVAL_MINUTES));
        if (config.getScanIntervalMinutes() == value) {
            return;
        }
        config.setScanIntervalMinutes(value);
        scheduleConfigSave();
        restartAutoScanTicker();
        notifyScanIntervalChanged();
    }

    // ------------------------------------------------------------------
    // 资料库加载与扫描
    // ------------------------------------------------------------------

    private void loadLocalLibrary() {
        String directory = config.getLibraryDirectory();
        if (TextUtils.isBlank(directory)) {
            return;
        }
        if (!localLibrary.isAccessible(directory)) {
            showToast("音乐文件夹不存在或未授权，请重新选择", ToastHost.Type.ERROR);
            requestOpenSettings();
            return;
        }
        long requestGeneration = dataGeneration;
        AppExecutors.io().execute(() -> {
            Optional<List<Track>> cached = localLibrary.loadCacheFor(directory);
            AppExecutors.postMain(() -> {
                if (requestGeneration != dataGeneration || sourceType != SourceType.LOCAL) {
                    return;
                }
                if (cached.isPresent()) {
                    tracks.clear();
                    tracks.addAll(cached.get());
                    loadedDirectory = directory;
                    notifyLibraryChanged();
                    maybeAutoScan();
                } else {
                    beginScan(directory, false);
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
        AppExecutors.io().execute(() -> {
            Optional<List<Track>> cached = webDavLibrary.loadCache(source);
            AppExecutors.postMain(() -> {
                if (requestGeneration != dataGeneration || sourceType != SourceType.WEBDAV) {
                    return;
                }
                if (cached.isPresent()) {
                    tracks.clear();
                    tracks.addAll(cached.get());
                    loadedSourceKey = source.sourceKey();
                    notifyLibraryChanged();
                    maybeAutoScan();
                } else {
                    beginWebDavScan(false);
                }
            });
        });
    }

    public void requestScan() {
        requestScan(true);
    }

    private void requestScan(boolean interactive) {
        if (scanning) {
            if (interactive) {
                showToast("扫描正在进行中", ToastHost.Type.INFO);
            }
            return;
        }
        if (sourceType == SourceType.WEBDAV) {
            if (currentWebDavConfig() == null) {
                if (interactive) {
                    requestOpenSettings();
                    showToast("请先填写 WebDAV 服务器地址", ToastHost.Type.INFO);
                }
                return;
            }
            beginWebDavScan(!interactive);
            return;
        }
        String directory = config.getLibraryDirectory();
        if (TextUtils.isBlank(directory)) {
            if (interactive) {
                requestOpenSettings();
                showToast("请先选择音乐文件夹", ToastHost.Type.INFO);
            }
            return;
        }
        if (!localLibrary.isAccessible(directory)) {
            if (interactive) {
                showToast("音乐文件夹不存在或未授权，请重新选择", ToastHost.Type.ERROR);
                requestOpenSettings();
            }
            return;
        }
        beginScan(directory, !interactive);
    }

    private void beginScan(String directory, boolean automatic) {
        if (scanning) {
            return;
        }
        scanning = true;
        lastAutoScanAttemptAt = System.currentTimeMillis();
        dataGeneration++;
        scanCancelFlag = new AtomicBoolean(false);
        long generation = ++scanGeneration;
        List<Track> previous = sameDirectory(directory, loadedDirectory)
                ? new ArrayList<>(tracks)
                : new ArrayList<>();
        lastScanProgress = new ScanProgress(0, 0, null);
        notifyScanStateChanged();

        Consumer<ScanProgress> progress = createScanProgressConsumer(generation);
        AppExecutors.io().execute(() -> {
            try {
                ScanResult result = localLibrary.scan(
                        directory, previous, progress, () -> scanCancelFlag.get());
                AppExecutors.postMain(() -> onScanSucceeded(generation, directory, result, automatic));
            } catch (CancellationException error) {
                AppExecutors.postMain(() -> onScanCancelled(generation));
            } catch (Throwable error) {
                AppExecutors.postMain(() -> onScanFailed(generation, error, automatic));
            }
        });
    }

    private void beginWebDavScan(boolean automatic) {
        if (scanning) {
            return;
        }
        WebDavConfig source = currentWebDavConfig();
        if (source == null) {
            if (!automatic) {
                requestOpenSettings();
                showToast("请先填写 WebDAV 服务器地址", ToastHost.Type.INFO);
            }
            return;
        }
        scanning = true;
        lastAutoScanAttemptAt = System.currentTimeMillis();
        dataGeneration++;
        scanCancelFlag = new AtomicBoolean(false);
        long generation = ++scanGeneration;
        List<Track> previous = source.sourceKey().equals(loadedSourceKey)
                ? new ArrayList<>(tracks)
                : new ArrayList<>();
        lastScanProgress = new ScanProgress(0, 0, null);
        notifyScanStateChanged();
        updateWebDavState(false, "正在连接并读取 WebDAV 目录…", false);

        Consumer<ScanProgress> progress = createScanProgressConsumer(generation);
        AppExecutors.io().execute(() -> {
            try {
                ScanResult result = webDavLibrary.scan(
                        source, previous, progress, () -> scanCancelFlag.get());
                AppExecutors.postMain(() -> onWebDavScanSucceeded(generation, source, result, automatic));
            } catch (CancellationException error) {
                AppExecutors.postMain(() -> onScanCancelled(generation));
            } catch (Throwable error) {
                AppExecutors.postMain(() -> onScanFailed(generation, error, automatic));
            }
        });
    }

    private Consumer<ScanProgress> createScanProgressConsumer(long generation) {
        AtomicLong lastUiUpdate = new AtomicLong(System.nanoTime());
        return progress -> {
            if (progress == null) {
                return;
            }
            long now = System.nanoTime();
            boolean finalUpdate = progress.total() > 0 && progress.scanned() >= progress.total();
            if (!finalUpdate && now - lastUiUpdate.get() < PROGRESS_THROTTLE_NANOS) {
                return;
            }
            lastUiUpdate.set(now);
            AppExecutors.postMain(() -> {
                if (generation != scanGeneration || !scanning) {
                    return;
                }
                lastScanProgress = progress;
                notifyScanProgress(progress);
            });
        };
    }

    private void onScanSucceeded(long generation, String directory, ScanResult result, boolean automatic) {
        if (generation != scanGeneration) {
            return;
        }
        scanning = false;
        scanCancelFlag = null;
        loadedDirectory = TextUtils.isBlank(result.directory()) ? directory : result.directory();
        localLastScanAt = result.scannedAt();
        config.setLibraryDirectory(directory);
        config.setLastScanAt(localLastScanAt);
        tracks.clear();
        tracks.addAll(result.tracks());
        notifyScanStateChanged();
        notifyLibraryChanged();
        saveConfigNow();
        showScanSummary(result, false, !automatic);
    }

    private void onWebDavScanSucceeded(long generation, WebDavConfig source, ScanResult result, boolean automatic) {
        if (generation != scanGeneration) {
            return;
        }
        scanning = false;
        scanCancelFlag = null;
        loadedSourceKey = source.sourceKey();
        webdavLastScanAt = result.scannedAt();
        config.setWebdavLastScanAt(webdavLastScanAt);
        tracks.clear();
        tracks.addAll(result.tracks());
        notifyScanStateChanged();
        notifyLibraryChanged();
        updateWebDavState(false, result.tracks().isEmpty()
                ? "连接成功，但目录中没有找到音频文件"
                : "扫描完成 · " + result.tracks().size() + " 首歌曲", false);
        saveConfigNow();
        showScanSummary(result, true, !automatic);
    }

    private void onScanCancelled(long generation) {
        if (generation != scanGeneration) {
            return;
        }
        scanning = false;
        scanCancelFlag = null;
        resetScanState();
        showToast("已取消刮削", ToastHost.Type.INFO);
    }

    private void onScanFailed(long generation, Throwable error, boolean automatic) {
        if (generation != scanGeneration) {
            return;
        }
        scanning = false;
        scanCancelFlag = null;
        resetScanState();
        String message = error == null ? null : error.getMessage();
        if (TextUtils.isBlank(message)) {
            message = "无法读取音乐文件夹";
        }
        showToast((automatic ? "定时扫描失败：" : "刮削失败：") + message, ToastHost.Type.ERROR);
    }

    private void resetScanState() {
        updateWebDavState(false, "", false);
        notifyScanStateChanged();
        notifySourceChanged();
    }

    private void showScanSummary(ScanResult result, boolean remote, boolean notify) {
        for (String warning : result.warnings()) {
            Log.w(TAG, (remote ? "[webdav] " : "[library] ") + warning);
        }
        if (!notify) {
            return;
        }
        if (result.tracks().isEmpty()) {
            showToast("扫描完成，没有找到音乐文件", ToastHost.Type.INFO);
            return;
        }
        int lyricCount = result.lyricCount();
        String suffix = result.failed() > 0 ? "，另有 " + result.failed() + " 项未能读取" : "";
        showToast("刮削完成 · " + result.tracks().size() + " 首歌曲，"
                + lyricCount + " 首带歌词" + suffix, ToastHost.Type.SUCCESS);
    }

    public void cancelScan() {
        if (!scanning) {
            return;
        }
        AtomicBoolean flag = scanCancelFlag;
        if (flag != null && flag.compareAndSet(false, true)) {
            showToast("正在取消扫描…", ToastHost.Type.INFO);
        }
    }

    private static boolean sameDirectory(String first, String second) {
        if (TextUtils.isBlank(first) || TextUtils.isBlank(second)) {
            return false;
        }
        if (AndroidLocalLibraryService.isTreeUri(first) || AndroidLocalLibraryService.isTreeUri(second)) {
            return first.equalsIgnoreCase(second);
        }
        try {
            String left = Paths.get(first).toAbsolutePath().normalize().toString();
            String right = Paths.get(second).toAbsolutePath().normalize().toString();
            return left.equalsIgnoreCase(right);
        } catch (Exception error) {
            return first.equalsIgnoreCase(second);
        }
    }

    private void restartAutoScanTicker() {
        handler.removeCallbacks(autoScanTicker);
        if (config.getScanIntervalMinutes() > 0) {
            handler.postDelayed(autoScanTicker, AUTO_SCAN_CHECK_MS);
        }
    }

    private void maybeAutoScan() {
        int minutes = config.getScanIntervalMinutes();
        if (!initialized || minutes <= 0 || scanning || settingsOpen || !isActiveSourceConfigured()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (nextAutoScanAt() > now) {
            return;
        }
        lastAutoScanAttemptAt = now;
        requestScan(false);
    }

    // ------------------------------------------------------------------
    // 音源配置
    // ------------------------------------------------------------------

    /** 选择本地音乐文件夹（SAF 树 URI 或真实路径）。调用方需先取得持久读取权限。 */
    public void setLocalFolder(String directory) {
        if (scanning) {
            showToast("请等待扫描结束或先取消扫描", ToastHost.Type.INFO);
            return;
        }
        if (TextUtils.isBlank(directory)) {
            return;
        }
        if (!localLibrary.isAccessible(directory)) {
            showToast("所选文件夹不可访问", ToastHost.Type.ERROR);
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
        config.setLibraryDirectory(directory);
        config.setLastScanAt(0);
        tracks.clear();
        notifySourceChanged();
        notifyLibraryChanged();
        scheduleConfigSave();
        beginScan(directory, false);
    }

    public void setSourceType(SourceType type) {
        if (type == null || type == sourceType) {
            return;
        }
        if (scanning) {
            showToast("请等待扫描结束或先取消扫描", ToastHost.Type.INFO);
            notifySourceChanged();
            return;
        }
        sourceType = type;
        config.setSourceType(type.name());
        dataGeneration++;
        lastAutoScanAttemptAt = 0;
        loadedDirectory = "";
        loadedSourceKey = "";
        tracks.clear();
        notifyLibraryChanged();
        updateRemotePlaybackSource();
        notifySourceChanged();
        scheduleConfigSave();
        if (type == SourceType.WEBDAV) {
            if (currentWebDavConfig() == null) {
                updateWebDavState(false, "填写服务器地址后点击“保存并扫描”", false);
                return;
            }
            loadWebDavLibrary();
        } else {
            loadLocalLibrary();
        }
    }

    public void testWebDavConnection(WebDavConfig source) {
        if (source == null || !source.isComplete()) {
            updateWebDavState(false, "请先填写服务器地址", true);
            return;
        }
        if (webDavBusy) {
            return;
        }
        updateWebDavState(true, "正在连接 WebDAV…", false);
        AppExecutors.io().execute(() -> {
            try {
                int count = webDavLibrary.testConnection(source);
                AppExecutors.postMain(() -> {
                    updateWebDavState(false, "连接成功 · 根目录下有 " + count + " 个条目", false);
                    showToast("WebDAV 连接成功", ToastHost.Type.SUCCESS);
                });
            } catch (Throwable error) {
                AppExecutors.postMain(() -> {
                    String message = friendlyMessage(error);
                    updateWebDavState(false, "连接失败：" + message, true);
                    showToast("WebDAV 连接失败：" + message, ToastHost.Type.ERROR);
                });
            }
        });
    }

    public void saveWebDavSettings(WebDavConfig source) {
        if (scanning) {
            showToast("扫描正在进行中", ToastHost.Type.INFO);
            return;
        }
        if (webDavBusy) {
            return;
        }
        if (source == null || !source.isComplete()) {
            updateWebDavState(false, "请先填写服务器地址", true);
            return;
        }
        updateWebDavState(true, "正在验证连接…", false);
        AppExecutors.io().execute(() -> {
            try {
                int count = webDavLibrary.testConnection(source);
                AppExecutors.postMain(() -> {
                    if (scanning) {
                        updateWebDavState(false, "", false);
                        return;
                    }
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
                    notifySourceChanged();
                    notifyLibraryChanged();
                    updateWebDavState(false, "连接成功 · 根目录下有 " + count + " 个条目", false);
                    saveConfigNow();
                    beginWebDavScan(false);
                });
            } catch (Throwable error) {
                AppExecutors.postMain(() -> {
                    String message = friendlyMessage(error);
                    updateWebDavState(false, "连接失败：" + message, true);
                    showToast("WebDAV 连接失败：" + message, ToastHost.Type.ERROR);
                });
            }
        });
    }

    private void updateWebDavState(boolean busy, String message, boolean error) {
        webDavBusy = busy;
        webDavStatus = message == null ? "" : message;
        webDavStatusError = error;
        notifyWebDavStatusChanged();
    }

    private WebDavConfig currentWebDavConfig() {
        String url = config.getWebdavUrl();
        if (TextUtils.isBlank(url)) {
            return null;
        }
        return new WebDavConfig(url, config.getWebdavUsername(),
                config.getWebdavPassword(), config.getWebdavRoot());
    }

    /** 当前已保存的 WebDAV 配置；未填写服务器地址时返回 null。 */
    public WebDavConfig webDavConfig() {
        return currentWebDavConfig();
    }

    private void updateRemotePlaybackSource() {
        playback.setRemoteSource(sourceType == SourceType.WEBDAV ? currentWebDavConfig() : null);
    }

    // ------------------------------------------------------------------
    // 音频缓存
    // ------------------------------------------------------------------

    public void refreshAudioCacheSize() {
        if (clearingAudioCache) {
            return;
        }
        long generation = ++audioCacheGeneration;
        AppExecutors.io().execute(() -> {
            long bytes = audioCache.sizeBytes();
            AppExecutors.postMain(() -> {
                if (generation != audioCacheGeneration || clearingAudioCache) {
                    return;
                }
                if (audioCacheBytes != bytes) {
                    audioCacheBytes = bytes;
                    notifyAudioCacheChanged();
                }
            });
        });
    }

    public void clearAudioCache() {
        if (clearingAudioCache) {
            return;
        }
        clearingAudioCache = true;
        ++audioCacheGeneration;
        notifyAudioCacheChanged();
        Track current = playback.getCurrentTrack();
        Path keep = isRemoteTrack(current) ? audioCache.fileFor(current) : null;
        AppExecutors.io().execute(() -> {
            RemoteAudioCache.ClearResult result;
            try {
                result = audioCache.clear(keep);
            } catch (Throwable error) {
                result = null;
            }
            RemoteAudioCache.ClearResult finalResult = result;
            AppExecutors.postMain(() -> {
                clearingAudioCache = false;
                if (finalResult == null) {
                    notifyAudioCacheChanged();
                    showToast("清理音频缓存失败", ToastHost.Type.ERROR);
                    refreshAudioCacheSize();
                    return;
                }
                audioCacheBytes = finalResult.remainingBytes();
                notifyAudioCacheChanged();
                if (finalResult.freedBytes() > 0) {
                    String message = "已清理音频缓存 " + UiUtils.formatBytes(finalResult.freedBytes());
                    if (finalResult.keptCurrent()) {
                        message += "，当前歌曲缓存已保留";
                    }
                    showToast(message, ToastHost.Type.SUCCESS);
                } else if (finalResult.keptCurrent()) {
                    showToast("当前歌曲缓存已保留，没有其他缓存可清理", ToastHost.Type.INFO);
                } else {
                    showToast("没有可清理的音频缓存", ToastHost.Type.INFO);
                }
            });
        });
    }

    private static boolean isRemoteTrack(Track track) {
        if (track == null || track.getLocation() == null) {
            return false;
        }
        String location = track.getLocation().toLowerCase(Locale.ROOT);
        return location.startsWith("http://") || location.startsWith("https://");
    }

    // ------------------------------------------------------------------
    // 播放控制
    // ------------------------------------------------------------------

    public void playFrom(List<Track> visibleTracks, Track selected) {
        if (selected == null || visibleTracks == null || visibleTracks.isEmpty()) {
            return;
        }
        playback.playFrom(visibleTracks, selected);
    }

    public void playOrResume(List<Track> visibleTracks) {
        if (playback.getCurrentTrack() != null) {
            playback.togglePlayPause();
            return;
        }
        if (visibleTracks == null || visibleTracks.isEmpty()) {
            if (!isActiveSourceConfigured()) {
                requestOpenSettings();
                showToast(sourceType == SourceType.WEBDAV
                        ? "先配置 WebDAV 音乐源，再开始播放"
                        : "先选择音乐文件夹，再开始播放", ToastHost.Type.INFO);
            } else {
                showToast("资料库里还没有可播放的歌曲", ToastHost.Type.INFO);
            }
            return;
        }
        Track firstPlayable = null;
        for (Track track : visibleTracks) {
            if (track != null && track.isPlayable()) {
                firstPlayable = track;
                break;
            }
        }
        if (firstPlayable == null) {
            showToast("当前资料库中没有可播放的音频格式", ToastHost.Type.ERROR);
            return;
        }
        playback.playFrom(visibleTracks, firstPlayable);
    }

    public void togglePlayPause() {
        if (playback.getCurrentTrack() != null) {
            playback.togglePlayPause();
        }
    }

    public void pausePlayback() {
        playback.pause();
    }

    public void previous() {
        playback.previous();
    }

    public void next() {
        playback.next();
    }

    public void seek(double seconds) {
        playback.seek(seconds);
    }

    public void cyclePlaybackMode() {
        PlaybackMode mode = playback.getPlaybackMode();
        playback.setPlaybackMode(mode == null ? PlaybackMode.SHUFFLE : mode.next());
    }

    public void toggleMute() {
        playback.toggleMute();
    }

    public void toggleFavorite(Track track) {
        if (track == null) {
            return;
        }
        favorites.toggle(track);
    }

    /** 通知栏“停止”按钮：缓冲中取消缓冲，否则暂停播放。 */
    public void stopFromNotification() {
        if (playback.isLoading()) {
            playback.togglePlayPause();
        } else {
            playback.pause();
        }
    }

    /** 系统媒体会话发起的播放（例如蓝牙耳机）。 */
    public void resumeFromMediaSession() {
        if (playback.getCurrentTrack() != null && !playback.isPlaying() && !playback.isLoading()) {
            playback.togglePlayPause();
        }
    }

    private void ensurePlaybackService() {
        try {
            Intent intent = new Intent(context, MusicPlaybackService.class);
            context.startForegroundService(intent);
        } catch (Throwable error) {
            Log.w(TAG, "无法启动播放服务：" + error.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // PlaybackService.Listener
    // ------------------------------------------------------------------

    @Override
    public void onCurrentTrackChanged(Track track) {
        if (track != null) {
            ensurePlaybackService();
        }
        notifyPlaybackStateChanged();
    }

    @Override
    public void onPlayingChanged(boolean playing) {
        if (playing) {
            ensurePlaybackService();
        }
        notifyPlaybackStateChanged();
    }

    @Override
    public void onLoadingChanged(boolean loading) {
        if (loading) {
            ensurePlaybackService();
        }
        notifyPlaybackStateChanged();
    }

    @Override
    public void onPositionChanged(double seconds) {
        notifyPositionChanged(seconds);
    }

    @Override
    public void onDurationChanged(double seconds) {
        notifyDurationChanged(seconds);
        if (sourceType == SourceType.WEBDAV) {
            handler.removeCallbacks(persistDurationsTask);
            handler.postDelayed(persistDurationsTask, WEBDAV_DURATION_PERSIST_DELAY_MS);
        }
    }

    @Override
    public void onPlaybackModeChanged(PlaybackMode mode) {
        config.setPlaybackMode((mode == null ? PlaybackMode.SHUFFLE : mode).name());
        scheduleConfigSave();
        notifyPlaybackStateChanged();
    }

    @Override
    public void onVolumeChanged(double volume) {
        config.setVolume(volume);
        scheduleConfigSave();
    }

    @Override
    public void onMutedChanged(boolean muted) {
        notifyPlaybackStateChanged();
    }

    private void onFavoritesChanged() {
        config.setFavoriteLocations(favorites.snapshot());
        scheduleConfigSave();
        notifyLibraryChanged();
        notifyPlaybackStateChanged();
    }

    // ------------------------------------------------------------------
    // 更新检查
    // ------------------------------------------------------------------

    public void checkForUpdates(boolean automatic) {
        if (automatic && updateState != UpdateState.IDLE) {
            return;
        }
        if (updateState == UpdateState.DOWNLOADING) {
            if (!automatic) {
                showToast("正在下载更新，请稍候", ToastHost.Type.INFO);
            }
            return;
        }
        if (updateState == UpdateState.CHECKING) {
            if (!automatic) {
                showToast("正在检查更新，请稍候", ToastHost.Type.INFO);
            }
            return;
        }
        updateState = UpdateState.CHECKING;
        updateMessage = "正在检查更新…";
        updateProgress = -1;
        downloadedUpdateApk = null;
        notifyUpdateStateChanged();
        long generation = ++updateGeneration;
        AppExecutors.io().execute(() -> {
            try {
                Optional<AndroidUpdateChecker.Release> result = updateChecker.checkForUpdate();
                AppExecutors.postMain(() -> {
                    if (generation != updateGeneration) {
                        return;
                    }
                    if (result.isPresent()) {
                        AndroidUpdateChecker.Release latest = result.get();
                        availableRelease = latest;
                        updateReleaseUrl = latest.releaseUrl();
                        updateState = UpdateState.AVAILABLE;
                        updateProgress = -1;
                        downloadedUpdateApk = null;
                        if (latest.hasApk()) {
                            updateMessage = "发现新版本 v" + latest.version()
                                    + "，可直接下载并安装";
                        } else {
                            updateMessage = "发现新版本 v" + latest.version()
                                    + "，前往 GitHub Releases 下载最新 APK";
                        }
                        showToast("发现新版本 v" + latest.version() + "，可在设置中更新",
                                ToastHost.Type.INFO);
                    } else {
                        availableRelease = null;
                        updateReleaseUrl = UPDATE_RELEASES_URL;
                        updateState = UpdateState.UP_TO_DATE;
                        updateProgress = -1;
                        downloadedUpdateApk = null;
                        String current = AppVersion.get();
                        updateMessage = "当前已是最新版本"
                                + ("dev".equalsIgnoreCase(current) ? "" : " v" + current);
                        if (!automatic) {
                            showToast("当前已是最新版本", ToastHost.Type.INFO);
                        }
                    }
                    notifyUpdateStateChanged();
                });
            } catch (Throwable error) {
                AppExecutors.postMain(() -> {
                    if (generation != updateGeneration) {
                        return;
                    }
                    if (automatic) {
                        updateState = UpdateState.IDLE;
                        updateMessage = "尚未检查更新";
                    } else {
                        updateState = UpdateState.ERROR;
                        updateMessage = "检查更新失败：" + friendlyMessage(error);
                        showToast("检查更新失败：" + friendlyMessage(error), ToastHost.Type.ERROR);
                    }
                    updateProgress = -1;
                    downloadedUpdateApk = null;
                    notifyUpdateStateChanged();
                });
            }
        });
    }

    /** 在应用内下载最新 APK；下载完成后进入 READY 状态，由界面引导系统安装器。 */
    public void downloadUpdate() {
        if (updateState == UpdateState.CHECKING || updateState == UpdateState.DOWNLOADING) {
            showToast("正在处理更新，请稍候", ToastHost.Type.INFO);
            return;
        }
        if (updateState == UpdateState.READY) {
            return;
        }
        AndroidUpdateChecker.Release release = availableRelease;
        if (release == null) {
            checkForUpdates(false);
            return;
        }
        if (!release.hasApk()) {
            // 发布页没有附带 APK 时回退到浏览器下载。
            openReleasePage();
            return;
        }
        long generation = ++updateGeneration;
        updateState = UpdateState.DOWNLOADING;
        updateProgress = 0;
        downloadedUpdateApk = null;
        updateMessage = "正在下载 v" + release.version() + "…";
        notifyUpdateStateChanged();
        AppExecutors.io().execute(() -> {
            try {
                File apk = updateDownloader.download(release, percent ->
                        AppExecutors.postMain(() -> {
                            if (generation != updateGeneration
                                    || updateState != UpdateState.DOWNLOADING) {
                                return;
                            }
                            if (percent == updateProgress) {
                                return;
                            }
                            updateProgress = percent;
                            updateMessage = "正在下载 v" + release.version() + "… " + percent + "%";
                            notifyUpdateStateChanged();
                        }));
                AppExecutors.postMain(() -> {
                    if (generation != updateGeneration) {
                        apk.delete();
                        return;
                    }
                    downloadedUpdateApk = apk;
                    updateProgress = 100;
                    updateState = UpdateState.READY;
                    updateMessage = "已下载 v" + release.version() + "，点击“安装更新”完成安装";
                    notifyUpdateStateChanged();
                    showToast("更新包下载完成", ToastHost.Type.INFO);
                });
            } catch (Throwable error) {
                Log.w(TAG, "更新包下载失败", error);
                AppExecutors.postMain(() -> {
                    if (generation != updateGeneration) {
                        return;
                    }
                    updateState = UpdateState.AVAILABLE;
                    updateProgress = -1;
                    updateMessage = "下载更新失败：" + friendlyMessage(error);
                    notifyUpdateStateChanged();
                    showToast("下载更新失败：" + friendlyMessage(error), ToastHost.Type.ERROR);
                });
            }
        });
    }

    public boolean updateHasApkAsset() {
        return availableRelease != null && availableRelease.hasApk();
    }

    public int updateProgress() {
        return updateProgress;
    }

    /** 返回已下载并校验完成的更新 APK；尚未就绪时返回 null。 */
    public File downloadedUpdateFile() {
        if (downloadedUpdateApk != null && downloadedUpdateApk.isFile()) {
            return downloadedUpdateApk;
        }
        return null;
    }

    public void openReleasePage() {
        String url = TextUtils.isBlank(updateReleaseUrl) ? UPDATE_RELEASES_URL : updateReleaseUrl;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception error) {
            showToast("无法打开浏览器，请访问 " + url, ToastHost.Type.ERROR);
        }
    }

    // ------------------------------------------------------------------
    // 配置持久化
    // ------------------------------------------------------------------

    private void scheduleConfigSave() {
        handler.removeCallbacks(saveConfigTask);
        handler.postDelayed(saveConfigTask, CONFIG_SAVE_DELAY_MS);
    }

    private void saveConfigNow() {
        handler.removeCallbacks(saveConfigTask);
        config.setTheme(themePreference.key());
        config.setVolume(playback.getVolume());
        PlaybackMode mode = playback.getPlaybackMode();
        config.setPlaybackMode((mode == null ? PlaybackMode.SHUFFLE : mode).name());
        config.setSourceType(sourceType.name());
        config.setLastScanAt(localLastScanAt);
        config.setWebdavLastScanAt(webdavLastScanAt);
        config.setFavoriteLocations(favorites.snapshot());
        configService.save(config);
    }

    /** Activity 进入后台时调用：立即写入配置，并把远程歌曲时长写回缓存。 */
    public void flush() {
        saveConfigNow();
        handler.removeCallbacks(persistDurationsTask);
        persistWebDavDurations();
    }

    private void persistWebDavDurations() {
        if (scanning || sourceType != SourceType.WEBDAV
                || TextUtils.isBlank(loadedSourceKey) || tracks.isEmpty()) {
            return;
        }
        WebDavConfig source = currentWebDavConfig();
        if (source == null || !source.sourceKey().equals(loadedSourceKey)) {
            return;
        }
        List<Track> snapshot = new ArrayList<>(tracks);
        long scanAt = webdavLastScanAt;
        AppExecutors.io().execute(() -> {
            try {
                webDavLibrary.saveCache(source, scanAt, snapshot);
            } catch (Exception error) {
                Log.w(TAG, "无法写回 WebDAV 缓存：" + error.getMessage());
            }
        });
    }

    // ------------------------------------------------------------------
    // 通知分发
    // ------------------------------------------------------------------

    private void notifyLibraryChanged() {
        for (Listener listener : listeners) {
            listener.onLibraryChanged();
        }
    }

    private void notifyScanStateChanged() {
        for (Listener listener : listeners) {
            listener.onScanStateChanged();
        }
    }

    private void notifyScanProgress(ScanProgress progress) {
        for (Listener listener : listeners) {
            listener.onScanProgress(progress);
        }
    }

    private void notifyPlaybackStateChanged() {
        for (Listener listener : listeners) {
            listener.onPlaybackStateChanged();
        }
    }

    private void notifyPositionChanged(double seconds) {
        for (Listener listener : listeners) {
            listener.onPositionChanged(seconds);
        }
    }

    private void notifyDurationChanged(double seconds) {
        for (Listener listener : listeners) {
            listener.onDurationChanged(seconds);
        }
    }

    private void notifyThemeChanged() {
        for (Listener listener : listeners) {
            listener.onThemeChanged();
        }
    }

    private void notifySourceChanged() {
        for (Listener listener : listeners) {
            listener.onSourceChanged();
        }
    }

    private void notifyWebDavStatusChanged() {
        for (Listener listener : listeners) {
            listener.onWebDavStatusChanged();
        }
    }

    private void notifyScanIntervalChanged() {
        for (Listener listener : listeners) {
            listener.onScanIntervalChanged();
        }
    }

    private void notifyAudioCacheChanged() {
        for (Listener listener : listeners) {
            listener.onAudioCacheChanged();
        }
    }

    private void notifyUpdateStateChanged() {
        for (Listener listener : listeners) {
            listener.onUpdateStateChanged();
        }
    }

    private void requestOpenSettings() {
        if (listeners.isEmpty()) {
            pendingOpenSettings = true;
            return;
        }
        for (Listener listener : listeners) {
            listener.onOpenSettingsRequested();
        }
    }

    private void showToast(String message, ToastHost.Type type) {
        if (TextUtils.isBlank(message)) {
            return;
        }
        if (listeners.isEmpty()) {
            try {
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
                // 后台线程或系统限制时忽略提示。
            }
            return;
        }
        for (Listener listener : listeners) {
            listener.onToast(message, type);
        }
    }

    private static String friendlyMessage(Throwable error) {
        String message = error == null ? null : error.getMessage();
        if (error == null) {
            return "未知错误";
        }
        return TextUtils.isBlank(message) ? error.getClass().getSimpleName() : message;
    }

    private static PlaybackMode parsePlaybackMode(String value) {
        if (TextUtils.isBlank(value)) {
            return PlaybackMode.SHUFFLE;
        }
        try {
            return PlaybackMode.valueOf(TextUtils.strip(value).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            return PlaybackMode.SHUFFLE;
        }
    }
}
