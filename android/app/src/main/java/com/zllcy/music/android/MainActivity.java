package com.zllcy.music.android;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Outline;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.zllcy.music.android.ui.LibraryPage;
import com.zllcy.music.android.ui.MiniPlayer;
import com.zllcy.music.android.ui.NowPlayingPage;
import com.zllcy.music.android.ui.SettingsPage;
import com.zllcy.music.android.ui.ToastHost;
import com.zllcy.music.android.ui.Ui;
import com.zllcy.music.android.update.UpdateApkStore;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.model.LibraryView;
import com.zllcy.music.model.Track;

import java.io.File;
import java.util.List;

/**
 * 应用唯一入口 Activity：负责顶层导航（资料库 / 正在播放 / 设置）、系统栏边距、
 * 文件夹选择器、通知权限请求以及控制器事件的界面分发。
 */
public final class MainActivity extends Activity {

    private static final int REQUEST_PICK_FOLDER = 1001;
    private static final int REQUEST_NOTIFICATIONS = 1002;

    private static final long PAGE_ENTER_DURATION_MS = 280L;
    private static final long PAGE_EXIT_DURATION_MS = 220L;
    private static final PathInterpolator PAGE_ENTER_INTERPOLATOR =
            new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final PathInterpolator PAGE_EXIT_INTERPOLATOR =
            new PathInterpolator(0.3f, 0f, 1f, 1f);

    private static final String STATE_PAGE = "page";
    private static final String STATE_LIBRARY_VIEW = "library_view";
    private static final String STATE_LIBRARY_QUERY = "library_query";
    private static final String STATE_NOTIFICATION_ASKED = "notification_asked";
    private static final String STATE_SETTINGS_SCROLL = "settings_scroll";

    private enum Page {
        LIBRARY,
        NOW_PLAYING,
        SETTINGS
    }

    private MusicController controller;
    private ThemePalette palette;
    private ToastHost toastHost;
    private FrameLayout root;
    private LinearLayout mainColumn;
    private LibraryPage libraryPage;
    private MiniPlayer miniPlayer;
    private NowPlayingPage nowPlayingPage;
    private SettingsPage settingsPage;

    private Page page = Page.LIBRARY;
    private Page pageBeforeSettings = Page.LIBRARY;
    private boolean notificationPermissionAsked;
    private boolean pendingInstallPermission;
    private long pageTransitionGeneration;

    private final MusicController.Listener controllerListener = new MusicController.Listener() {
        @Override
        public void onLibraryChanged() {
            libraryPage.refreshTracks();
            settingsPage.refreshStats();
        }

        @Override
        public void onScanStateChanged() {
            libraryPage.refreshScanState();
            settingsPage.refreshScanState();
            settingsPage.refreshStats();
        }

        @Override
        public void onScanProgress(ScanProgress progress) {
            libraryPage.updateScanProgress(progress);
            settingsPage.updateScanProgress(progress);
        }

        @Override
        public void onPlaybackStateChanged() {
            miniPlayer.refresh();
            libraryPage.refreshPlaybackState();
            nowPlayingPage.refreshState();
        }

        @Override
        public void onPositionChanged(double seconds) {
            miniPlayer.updateProgress();
            nowPlayingPage.updatePosition(seconds);
        }

        @Override
        public void onDurationChanged(double seconds) {
            libraryPage.refreshDuration();
            miniPlayer.updateProgress();
            nowPlayingPage.updateDuration(seconds);
        }

        @Override
        public void onThemeChanged() {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            settingsPage.refreshThemeChoices();
            recreate();
        }

        @Override
        public void onSourceChanged() {
            libraryPage.refreshSource();
            settingsPage.refreshSourceState();
            settingsPage.refreshStats();
        }

        @Override
        public void onWebDavStatusChanged() {
            settingsPage.refreshWebDavStatus();
        }

        @Override
        public void onScanIntervalChanged() {
            settingsPage.refreshNextScan();
        }

        @Override
        public void onAudioCacheChanged() {
            settingsPage.refreshAudioCache();
        }

        @Override
        public void onUpdateStateChanged() {
            settingsPage.refreshUpdateState();
        }

        @Override
        public void onOpenSettingsRequested() {
            openSettings();
        }

        @Override
        public void onToast(String message, ToastHost.Type type) {
            toastHost.show(message, type);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        controller = ((MusicApplication) getApplication()).controller();
        controller.initialize();
        palette = resolvePalette();
        configureWindow();

        Page initialPage = Page.LIBRARY;
        LibraryView initialView = LibraryView.ALL;
        String initialQuery = "";
        int savedSettingsScroll = 0;
        if (savedInstanceState != null) {
            initialPage = parsePage(savedInstanceState.getString(STATE_PAGE), Page.LIBRARY);
            initialView = parseLibraryView(savedInstanceState.getString(STATE_LIBRARY_VIEW));
            String savedQuery = savedInstanceState.getString(STATE_LIBRARY_QUERY);
            initialQuery = savedQuery == null ? "" : savedQuery;
            notificationPermissionAsked = savedInstanceState.getBoolean(STATE_NOTIFICATION_ASKED, false);
            savedSettingsScroll = savedInstanceState.getInt(STATE_SETTINGS_SCROLL, 0);
        }

        buildUi();

        if (initialPage == Page.NOW_PLAYING && controller.playback().getCurrentTrack() == null) {
            initialPage = Page.LIBRARY;
        }
        libraryPage.restoreState(initialView, initialQuery);
        if (initialPage == Page.SETTINGS) {
            controller.setSettingsOpen(true);
            settingsPage.prepareForOpen();
        }
        page = Page.LIBRARY;
        showPage(initialPage, false);
        if (initialPage == Page.SETTINGS && savedSettingsScroll > 0) {
            settingsPage.restoreScrollPosition(savedSettingsScroll);
        }

        registerPredictiveBack();
    }

    private ThemePalette resolvePalette() {
        return ThemePalette.resolve(controller.themePreference(),
                ThemePalette.isSystemNight(getResources().getConfiguration()));
    }

    @SuppressWarnings("deprecation")
    private void configureWindow() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            window.setNavigationBarContrastEnforced(false);
        } else {
            window.setStatusBarColor(palette.contentBg);
            window.setNavigationBarColor(palette.contentBg);
            int flags = palette.dark ? 0
                    : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            window.getDecorView().setSystemUiVisibility(flags);
        }
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(palette.contentBg);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
                return WindowInsets.CONSUMED;
            });
        }

        FrameLayout container = new FrameLayout(this);
        root.addView(container, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 主界面：顶栏 + 资料库 + 底部迷你播放器
        mainColumn = new LinearLayout(this);
        mainColumn.setOrientation(LinearLayout.VERTICAL);
        mainColumn.setBackgroundColor(palette.contentBg);
        container.addView(mainColumn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        mainColumn.addView(buildTopBar(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));

        libraryPage = new LibraryPage(this, palette, controller, new LibraryPage.Callbacks() {
            @Override
            public void onPlayTrack(List<Track> visibleTracks, Track track) {
                ensureNotificationPermission();
                controller.playFrom(visibleTracks, track);
            }

            @Override
            public void onOpenSettings() {
                openSettings();
            }
        });
        mainColumn.addView(libraryPage, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        miniPlayer = new MiniPlayer(this, palette, controller, () -> {
            ensureNotificationPermission();
            controller.playOrResume(libraryPage.visibleTracks());
        }, this::openNowPlaying);
        mainColumn.addView(miniPlayer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 正在播放页
        nowPlayingPage = new NowPlayingPage(this, palette, controller, this::closeNowPlaying, () -> {
            ensureNotificationPermission();
            controller.playOrResume(libraryPage.visibleTracks());
        });
        nowPlayingPage.setVisibility(View.GONE);
        container.addView(nowPlayingPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 设置页
        settingsPage = new SettingsPage(this, palette, controller,
                this::chooseLocalFolder, this::closeSettings, this::installDownloadedUpdate);
        settingsPage.setVisibility(View.GONE);
        container.addView(settingsPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 紧凑提示条位于最上层
        toastHost = new ToastHost(root, palette);
        toastHost.setBottomMargin(Ui.dp(this, 88));

        setContentView(root);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // setContentView 之后 DecorView 才创建，此时才能获取系统栏外观控制器。
            WindowInsetsController insetsController = getWindow().getInsetsController();
            if (insetsController != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                insetsController.setSystemBarsAppearance(palette.dark ? 0 : mask, mask);
            }
            root.requestApplyInsets();
        }
    }

    private View buildTopBar() {
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 8), 0);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.app_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setContentDescription("ZLLCY MUSIC");
        // 顶部品牌图标裁成圆润的圆角方形，避免直角显得生硬
        final int logoRadius = Ui.dp(this, 8);
        logo.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), logoRadius);
            }
        });
        logo.setClipToOutline(true);
        int logoSize = Ui.dp(this, 26);
        topBar.addView(logo, new LinearLayout.LayoutParams(logoSize, logoSize));

        TextView brand = Ui.text(this, "ZLLCY MUSIC", 13.5f, palette.textPrimary, true);
        brand.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams brandParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        brandParams.leftMargin = Ui.dp(this, 9);
        topBar.addView(brand, brandParams);

        topBar.addView(Ui.flexibleSpace(this));

        ImageView themeButton = Ui.iconButton(this,
                palette.dark ? R.drawable.ic_moon : R.drawable.ic_sun, 19, 40,
                palette.textSecondary, palette.ripple);
        themeButton.setContentDescription(palette.dark ? "切换到浅色主题" : "切换到深色主题");
        themeButton.setOnClickListener(v -> {
            ThemePreference next = palette.dark ? ThemePreference.LIGHT : ThemePreference.DARK;
            controller.setThemePreference(next);
        });
        topBar.addView(themeButton);

        ImageView settingsButton = Ui.iconButton(this, R.drawable.ic_settings, 19, 40,
                palette.textSecondary, palette.ripple);
        settingsButton.setContentDescription("打开设置");
        settingsButton.setOnClickListener(v -> openSettings());
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        settingsParams.leftMargin = Ui.dp(this, 2);
        topBar.addView(settingsButton, settingsParams);
        return topBar;
    }

    // ------------------------------------------------------------------
    // 页面导航
    // ------------------------------------------------------------------

    private void showPage(Page next) {
        showPage(next, true);
    }

    private void showPage(Page next, boolean animate) {
        if (next == null) {
            next = Page.LIBRARY;
        }
        Page previous = page;
        if (!animate || next == previous) {
            pageTransitionGeneration++;
            resetPageAnimations();
            if (previous == Page.SETTINGS && next != Page.SETTINGS) {
                settingsPage.onPageHidden();
            }
            page = next;
            applyPageVisibility(next);
            root.setBackgroundColor(pageBackground(next));
            onPageShown(next);
            return;
        }

        if (previous == Page.SETTINGS) {
            settingsPage.onPageHidden();
        }
        long generation = ++pageTransitionGeneration;
        resetPageAnimations();
        page = next;
        View previousView = pageView(previous);
        View nextView = pageView(next);
        View hiddenView = pageView(thirdPage(previous, next));
        if (hiddenView != null) {
            hiddenView.setVisibility(View.GONE);
        }
        previousView.setVisibility(View.VISIBLE);
        nextView.setVisibility(View.VISIBLE);
        root.setBackgroundColor(pageBackground(next));
        onPageShown(next);

        int width = pageWidth(nextView);
        int height = pageHeight(nextView);
        if (next == Page.SETTINGS) {
            // 设置页从右侧滑入。
            nextView.setTranslationX(width);
            nextView.animate()
                    .translationX(0f)
                    .setDuration(PAGE_ENTER_DURATION_MS)
                    .setInterpolator(PAGE_ENTER_INTERPOLATOR)
                    .withLayer()
                    .withEndAction(() -> finishPageTransition(generation, previousView, nextView))
                    .start();
        } else if (previous == Page.SETTINGS) {
            // 关闭设置页时向右滑出，露出之前的页面。
            previousView.animate()
                    .translationX(width)
                    .setDuration(PAGE_EXIT_DURATION_MS)
                    .setInterpolator(PAGE_EXIT_INTERPOLATOR)
                    .withLayer()
                    .withEndAction(() -> finishPageTransition(generation, previousView, nextView))
                    .start();
        } else if (next == Page.NOW_PLAYING) {
            // 正在播放页从底部滑入。
            nextView.setTranslationY(height);
            nextView.animate()
                    .translationY(0f)
                    .setDuration(PAGE_ENTER_DURATION_MS)
                    .setInterpolator(PAGE_ENTER_INTERPOLATOR)
                    .withLayer()
                    .withEndAction(() -> finishPageTransition(generation, previousView, nextView))
                    .start();
        } else if (previous == Page.NOW_PLAYING) {
            // 返回资料库时向下滑出正在播放页。
            previousView.animate()
                    .translationY(height)
                    .setDuration(PAGE_EXIT_DURATION_MS)
                    .setInterpolator(PAGE_EXIT_INTERPOLATOR)
                    .withLayer()
                    .withEndAction(() -> finishPageTransition(generation, previousView, nextView))
                    .start();
        } else {
            finishPageTransition(generation, previousView, nextView);
        }
    }

    private void resetPageAnimations() {
        resetPageAnimation(mainColumn);
        resetPageAnimation(nowPlayingPage);
        resetPageAnimation(settingsPage);
    }

    private void resetPageAnimation(View view) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        view.setTranslationX(0f);
        view.setTranslationY(0f);
        view.setAlpha(1f);
    }

    private void finishPageTransition(long generation, View previousView, View nextView) {
        if (generation != pageTransitionGeneration) {
            return;
        }
        if (nextView != null) {
            nextView.setTranslationX(0f);
            nextView.setTranslationY(0f);
        }
        if (previousView != null && previousView != nextView) {
            previousView.setVisibility(View.GONE);
            previousView.setTranslationX(0f);
            previousView.setTranslationY(0f);
        }
    }

    private void applyPageVisibility(Page target) {
        mainColumn.setVisibility(target == Page.LIBRARY ? View.VISIBLE : View.GONE);
        nowPlayingPage.setVisibility(target == Page.NOW_PLAYING ? View.VISIBLE : View.GONE);
        settingsPage.setVisibility(target == Page.SETTINGS ? View.VISIBLE : View.GONE);
    }

    private void onPageShown(Page target) {
        if (target == Page.SETTINGS) {
            settingsPage.onPageShown();
        } else if (target == Page.NOW_PLAYING) {
            nowPlayingPage.refreshState();
            nowPlayingPage.updatePosition(controller.playback().getCurrentSeconds());
        } else if (target == Page.LIBRARY) {
            libraryPage.refreshPlaybackState();
        }
    }

    private View pageView(Page target) {
        if (target == Page.LIBRARY) {
            return mainColumn;
        }
        if (target == Page.NOW_PLAYING) {
            return nowPlayingPage;
        }
        return settingsPage;
    }

    private static Page thirdPage(Page first, Page second) {
        for (Page candidate : Page.values()) {
            if (candidate != first && candidate != second) {
                return candidate;
            }
        }
        return null;
    }

    private int pageBackground(Page target) {
        return target == Page.NOW_PLAYING ? palette.nowPlayingBg : palette.contentBg;
    }

    private int pageWidth(View view) {
        int width = view == null ? 0 : view.getWidth();
        if (width <= 0) {
            width = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight();
        }
        if (width <= 0) {
            width = getResources().getDisplayMetrics().widthPixels;
        }
        return Math.max(0, width);
    }

    private int pageHeight(View view) {
        int height = view == null ? 0 : view.getHeight();
        if (height <= 0) {
            height = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
        }
        if (height <= 0) {
            height = getResources().getDisplayMetrics().heightPixels;
        }
        return Math.max(0, height);
    }

    private void openNowPlaying() {
        if (controller.playback().getCurrentTrack() == null) {
            return;
        }
        if (page != Page.NOW_PLAYING) {
            showPage(Page.NOW_PLAYING);
        }
    }

    private void closeNowPlaying() {
        if (page == Page.NOW_PLAYING) {
            showPage(Page.LIBRARY);
        }
    }

    private void openSettings() {
        if (page == Page.SETTINGS) {
            return;
        }
        pageBeforeSettings = page == Page.NOW_PLAYING ? Page.NOW_PLAYING : Page.LIBRARY;
        controller.setSettingsOpen(true);
        settingsPage.prepareForOpen();
        showPage(Page.SETTINGS);
    }

    private void closeSettings() {
        if (page != Page.SETTINGS) {
            return;
        }
        controller.setSettingsOpen(false);
        Page target = pageBeforeSettings == null ? Page.LIBRARY : pageBeforeSettings;
        if (target == Page.NOW_PLAYING && controller.playback().getCurrentTrack() == null) {
            target = Page.LIBRARY;
        }
        showPage(target);
    }

    // ------------------------------------------------------------------
    // 返回键（兼容旧版 onBackPressed 与 Android 13+ 预测返回）
    // ------------------------------------------------------------------

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (!handleBack()) {
            super.onBackPressed();
        }
    }

    private boolean handleBack() {
        if (page == Page.SETTINGS) {
            closeSettings();
            return true;
        }
        if (page == Page.NOW_PLAYING) {
            closeNowPlaying();
            return true;
        }
        return false;
    }

    private void registerPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> {
                        if (!handleBack()) {
                            finish();
                        }
                    });
        }
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    @Override
    protected void onStart() {
        super.onStart();
        controller.addListener(controllerListener);
        controller.setSettingsOpen(page == Page.SETTINGS);
        libraryPage.refreshAll();
        miniPlayer.refresh();
        if (page == Page.NOW_PLAYING) {
            nowPlayingPage.refreshState();
            nowPlayingPage.updatePosition(controller.playback().getCurrentSeconds());
        } else if (page == Page.SETTINGS) {
            settingsPage.onPageShown();
            settingsPage.refreshStats();
            settingsPage.refreshScanState();
            settingsPage.refreshWebDavStatus();
            settingsPage.refreshAudioCache();
            settingsPage.refreshUpdateState();
        }
        if (controller.consumeOpenSettingsRequest()) {
            openSettings();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingInstallPermission) {
            pendingInstallPermission = false;
            if (getPackageManager().canRequestPackageInstalls()) {
                File apk = controller.downloadedUpdateFile();
                if (apk != null) {
                    launchApkInstaller(apk);
                }
            } else {
                toastHost.show("未允许安装未知应用，无法完成更新", ToastHost.Type.INFO);
            }
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        controller.removeListener(controllerListener);
        settingsPage.onPageHidden();
        controller.flush();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        settingsPage.onPageHidden();
        nowPlayingPage.dispose();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_PAGE, page.name());
        outState.putString(STATE_LIBRARY_VIEW, libraryPage.activeView().name());
        outState.putString(STATE_LIBRARY_QUERY, libraryPage.query());
        outState.putBoolean(STATE_NOTIFICATION_ASKED, notificationPermissionAsked);
        outState.putInt(STATE_SETTINGS_SCROLL, settingsPage.scrollY());
    }

    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK_FOLDER || resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException error) {
            toastHost.show("无法获得文件夹读取权限", ToastHost.Type.ERROR);
            return;
        }
        controller.setLocalFolder(uri.toString());
    }

    // ------------------------------------------------------------------
    // 应用内更新安装
    // ------------------------------------------------------------------

    private void installDownloadedUpdate() {
        File apk = controller.downloadedUpdateFile();
        if (apk == null) {
            toastHost.show("未找到更新包，请重新检查更新", ToastHost.Type.ERROR);
            return;
        }
        if (!getPackageManager().canRequestPackageInstalls()) {
            pendingInstallPermission = true;
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                toastHost.show("请允许安装未知应用，返回后将继续更新", ToastHost.Type.INFO);
            } catch (ActivityNotFoundException error) {
                pendingInstallPermission = false;
                toastHost.show("无法打开安装权限设置", ToastHost.Type.ERROR);
            }
            return;
        }
        launchApkInstaller(apk);
    }

    private void launchApkInstaller(File apk) {
        if (apk == null || !apk.isFile()) {
            toastHost.show("未找到更新包，请重新检查更新", ToastHost.Type.ERROR);
            return;
        }
        Uri apkUri = UpdateApkStore.contentUri(this);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(apkUri, UpdateApkStore.APK_MIME_TYPE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("apk", apkUri));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException error) {
            toastHost.show("无法启动系统安装程序", ToastHost.Type.ERROR);
        }
    }

    // ------------------------------------------------------------------
    // 本地文件夹选择与通知权限
    // ------------------------------------------------------------------

    private void chooseLocalFolder() {
        if (controller.isScanning()) {
            toastHost.show("请等待扫描结束或先取消扫描", ToastHost.Type.INFO);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_PICK_FOLDER);
        } catch (ActivityNotFoundException error) {
            toastHost.show("当前设备没有可用的文件选择器", ToastHost.Type.ERROR);
        }
    }

    private void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        if (notificationPermissionAsked) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            notificationPermissionAsked = true;
            return;
        }
        notificationPermissionAsked = true;
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
    }

    // ------------------------------------------------------------------
    // 保存状态解析
    // ------------------------------------------------------------------

    private static Page parsePage(String value, Page fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Page.valueOf(value);
        } catch (IllegalArgumentException error) {
            return fallback;
        }
    }

    private static LibraryView parseLibraryView(String value) {
        if (value == null) {
            return LibraryView.ALL;
        }
        try {
            return LibraryView.valueOf(value);
        } catch (IllegalArgumentException error) {
            return LibraryView.ALL;
        }
    }
}
