package com.zllcy.music.android.ui;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.zllcy.music.AppVersion;
import com.zllcy.music.android.MusicController;
import com.zllcy.music.android.R;
import com.zllcy.music.android.ThemePalette;
import com.zllcy.music.android.ThemePreference;
import com.zllcy.music.config.AppConfig;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.model.SourceType;
import com.zllcy.music.model.Track;
import com.zllcy.music.util.TextUtils;

import java.util.List;

/**
 * 全屏设置页：音乐来源（本地文件夹 / WebDAV）、定时扫描、自动更新、外观、资料库概览与格式说明。
 * 面板不直接读写配置文件，所有状态变更都通过 MusicController 完成。
 */
public final class SettingsPage extends LinearLayout {

    private final Context context;
    private final ThemePalette palette;
    private final MusicController controller;
    private final Runnable onChooseFolder;
    private final Runnable onClose;
    private final Runnable onInstallUpdate;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final ScrollView bodyScroll;
    private final LinearLayout body;

    // 音乐来源
    private final Button localSourceChoice;
    private final Button webDavSourceChoice;
    private final LinearLayout localSourceBox;
    private final LinearLayout webDavSourceBox;
    private final TextView directoryLabel;
    private final Button chooseFolderButton;
    private final Button localRescanButton;
    private final EditText webdavUrlField;
    private final EditText webdavRootField;
    private final EditText webdavUsernameField;
    private final EditText webdavPasswordField;
    private final Button testConnectionButton;
    private final Button webdavRescanButton;
    private final Button saveWebDavButton;
    private final TextView audioCacheLabel;
    private final Button clearCacheButton;
    private final TextView webdavStatusLabel;
    private final LinearLayout scanBox;
    private final TextView scanStatusLabel;
    private final ProgressBar scanProgressBar;

    // 定时扫描
    private final EditText scanIntervalField;
    private final Button unitMinutesButton;
    private final Button unitHoursButton;
    private final Button unitDaysButton;
    private final TextView scanIntervalStatusLabel;
    private final TextView nextScanLabel;

    // 自动更新
    private final Button checkUpdateButton;
    private final Button downloadUpdateButton;
    private final TextView updateStatusLabel;

    // 外观
    private final Button lightChoice;
    private final Button darkChoice;
    private final Button systemChoice;

    // 资料库概览
    private final TextView statTracks;
    private final TextView statLyrics;
    private final TextView statSize;
    private final TextView lastScanLabel;

    private final Runnable nextScanTick = new Runnable() {
        @Override
        public void run() {
            if (!tickerRunning) {
                return;
            }
            refreshNextScan();
            handler.postDelayed(this, 1000L);
        }
    };

    private SourceType selectedSource = SourceType.LOCAL;
    private ScanIntervalUnit selectedUnit = ScanIntervalUnit.MINUTES;
    private boolean directoryBlank = true;
    private boolean scanning;
    private boolean updatingScanInterval;
    private boolean tickerRunning;

    public SettingsPage(Context context, ThemePalette palette, MusicController controller,
                        Runnable onChooseFolder, Runnable onClose, Runnable onInstallUpdate) {
        super(context);
        this.context = context;
        this.palette = palette;
        this.controller = controller;
        this.onChooseFolder = onChooseFolder;
        this.onClose = onClose;
        this.onInstallUpdate = onInstallUpdate;
        setOrientation(VERTICAL);
        setBackgroundColor(palette.contentBg);

        // 顶部标题栏
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(context, 16), Ui.dp(context, 10), Ui.dp(context, 8), Ui.dp(context, 6));

        LinearLayout headerTitles = new LinearLayout(context);
        headerTitles.setOrientation(VERTICAL);
        TextView titleView = Ui.text(context, "设置", 20f, palette.textPrimary, true);
        headerTitles.addView(titleView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView subtitleView = Ui.text(context, "配置音乐来源、刮削、外观与更新",
                11.5f, palette.textSecondary);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = Ui.dp(context, 2);
        headerTitles.addView(subtitleView, subtitleParams);
        LinearLayout.LayoutParams headerTitlesParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        headerTitlesParams.rightMargin = Ui.dp(context, 8);
        header.addView(headerTitles, headerTitlesParams);

        ImageView closeButton = Ui.iconButton(context, R.drawable.ic_close, 16, 40,
                palette.textSecondary, palette.ripple);
        closeButton.setContentDescription("关闭设置");
        closeButton.setOnClickListener(v -> runClose());
        header.addView(closeButton);
        addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 滚动内容区
        bodyScroll = new ScrollView(context);
        bodyScroll.setFillViewport(false);
        bodyScroll.setVerticalScrollBarEnabled(false);
        bodyScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        body = new LinearLayout(context);
        body.setOrientation(VERTICAL);
        int bodyPadH = Ui.dp(context, 16);
        body.setPadding(bodyPadH, Ui.dp(context, 4), bodyPadH, Ui.dp(context, 20));
        bodyScroll.addView(body, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        addView(bodyScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // ============ 音乐来源 ============
        LinearLayout sourceSection = createSection("音乐来源",
                "从本地文件夹或标准 WebDAV 服务器读取音乐，扫描后统一显示在资料库中。");

        LinearLayout sourceChoices = new LinearLayout(context);
        sourceChoices.setOrientation(HORIZONTAL);
        localSourceChoice = createChoiceButton(SourceType.LOCAL.displayName());
        localSourceChoice.setOnClickListener(v -> onSourceChoiceClicked(SourceType.LOCAL));
        webDavSourceChoice = createChoiceButton(SourceType.WEBDAV.displayName());
        webDavSourceChoice.setOnClickListener(v -> onSourceChoiceClicked(SourceType.WEBDAV));
        LinearLayout.LayoutParams localChoiceParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        localChoiceParams.rightMargin = Ui.dp(context, 4);
        sourceChoices.addView(localSourceChoice, localChoiceParams);
        LinearLayout.LayoutParams webdavChoiceParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        webdavChoiceParams.leftMargin = Ui.dp(context, 4);
        sourceChoices.addView(webDavSourceChoice, webdavChoiceParams);
        addToSection(sourceSection, sourceChoices, 10);

        // 本地文件夹
        localSourceBox = new LinearLayout(context);
        localSourceBox.setOrientation(VERTICAL);

        LinearLayout pathBox = new LinearLayout(context);
        pathBox.setOrientation(HORIZONTAL);
        pathBox.setGravity(Gravity.CENTER_VERTICAL);
        pathBox.setBackground(Ui.roundedStroke(context, palette.fieldBg, 10, 1, palette.border));
        int pathPadH = Ui.dp(context, 10);
        int pathPadV = Ui.dp(context, 10);
        pathBox.setPadding(pathPadH, pathPadV, pathPadH, pathPadV);
        ImageView folderIcon = Ui.icon(context, R.drawable.ic_folder, 15, palette.accent);
        pathBox.addView(folderIcon);
        directoryLabel = Ui.text(context, "尚未选择音乐文件夹", 12f, palette.textSecondary);
        directoryLabel.setSingleLine(true);
        directoryLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams directoryParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        directoryParams.leftMargin = Ui.dp(context, 8);
        pathBox.addView(directoryLabel, directoryParams);
        localSourceBox.addView(pathBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout localActions = new LinearLayout(context);
        localActions.setOrientation(HORIZONTAL);
        localActions.setGravity(Gravity.CENTER_VERTICAL);
        chooseFolderButton = compactButton(Ui.secondaryButton(context, "选择文件夹", palette));
        chooseFolderButton.setOnClickListener(v -> {
            if (this.onChooseFolder != null) {
                this.onChooseFolder.run();
            }
        });
        localActions.addView(chooseFolderButton);
        localRescanButton = compactButton(Ui.primaryButton(context, "重新扫描", palette));
        localRescanButton.setOnClickListener(v -> controller.requestScan());
        LinearLayout.LayoutParams localRescanParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        localRescanParams.leftMargin = Ui.dp(context, 8);
        localActions.addView(localRescanButton, localRescanParams);
        LinearLayout.LayoutParams localActionsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        localActionsParams.topMargin = Ui.dp(context, 9);
        localSourceBox.addView(localActions, localActionsParams);
        addToSection(sourceSection, localSourceBox, 10);

        // WebDAV
        webDavSourceBox = new LinearLayout(context);
        webDavSourceBox.setOrientation(VERTICAL);

        webdavUrlField = createField("https://nas.example.com/dav",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        webdavRootField = createField("Music/Song", InputType.TYPE_CLASS_TEXT);
        webdavUsernameField = createField("用户名", InputType.TYPE_CLASS_TEXT);
        webdavPasswordField = createField("密码",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        webdavPasswordField.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        webdavPasswordField.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        webdavUsernameField.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        webdavUrlField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateControlStates();
            }
        });

        webDavSourceBox.addView(labeledField("服务器地址", webdavUrlField),
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addSpaced(webDavSourceBox, labeledField("音乐根目录", webdavRootField), 9);

        LinearLayout accountRow = new LinearLayout(context);
        accountRow.setOrientation(HORIZONTAL);
        LinearLayout usernameBox = labeledField("用户名", webdavUsernameField);
        LinearLayout.LayoutParams usernameParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        usernameParams.rightMargin = Ui.dp(context, 4);
        accountRow.addView(usernameBox, usernameParams);
        LinearLayout passwordBox = labeledField("密码", webdavPasswordField);
        LinearLayout.LayoutParams passwordParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        passwordParams.leftMargin = Ui.dp(context, 4);
        accountRow.addView(passwordBox, passwordParams);
        addSpaced(webDavSourceBox, accountRow, 9);

        LinearLayout webdavActions = new LinearLayout(context);
        webdavActions.setOrientation(HORIZONTAL);
        webdavActions.setGravity(Gravity.CENTER_VERTICAL);
        testConnectionButton = compactButton(Ui.secondaryButton(context, "测试连接", palette));
        testConnectionButton.setOnClickListener(v -> controller.testWebDavConnection(buildWebDavConfig()));
        webdavActions.addView(testConnectionButton);
        webdavRescanButton = compactButton(Ui.secondaryButton(context, "重新扫描", palette));
        webdavRescanButton.setOnClickListener(v -> controller.requestScan());
        LinearLayout.LayoutParams webdavRescanParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        webdavRescanParams.leftMargin = Ui.dp(context, 6);
        webdavActions.addView(webdavRescanButton, webdavRescanParams);
        saveWebDavButton = compactButton(Ui.primaryButton(context, "保存并扫描", palette));
        saveWebDavButton.setOnClickListener(v -> controller.saveWebDavSettings(buildWebDavConfig()));
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        saveParams.leftMargin = Ui.dp(context, 6);
        webdavActions.addView(saveWebDavButton, saveParams);
        addSpaced(webDavSourceBox, webdavActions, 10);

        LinearLayout cacheRow = new LinearLayout(context);
        cacheRow.setOrientation(HORIZONTAL);
        cacheRow.setGravity(Gravity.CENTER_VERTICAL);
        audioCacheLabel = Ui.text(context, "音频缓存 · 0 B", 11.5f, palette.textSecondary);
        cacheRow.addView(audioCacheLabel, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        clearCacheButton = compactButton(Ui.secondaryButton(context, "清理缓存", palette));
        clearCacheButton.setOnClickListener(v -> controller.clearAudioCache());
        cacheRow.addView(clearCacheButton);
        addSpaced(webDavSourceBox, cacheRow, 10);

        webdavStatusLabel = Ui.text(context, "", 11.5f, palette.textSecondary);
        webdavStatusLabel.setLineSpacing(Ui.dp(context, 2), 1f);
        webdavStatusLabel.setVisibility(GONE);
        addSpaced(webDavSourceBox, webdavStatusLabel, 4);

        addSpaced(webDavSourceBox, hintLabel(
                "支持 Basic Auth 的标准 WebDAV。若地址会先跳转到登录页，请改用最终服务器地址。"), 8);
        addToSection(sourceSection, webDavSourceBox, 10);

        // 扫描状态框
        scanBox = new LinearLayout(context);
        scanBox.setOrientation(VERTICAL);
        scanBox.setBackground(Ui.roundedStroke(context, palette.accentSoft, 10, 1, palette.border));
        int scanPad = Ui.dp(context, 10);
        scanBox.setPadding(scanPad, scanPad, scanPad, scanPad);
        scanBox.setVisibility(GONE);

        scanStatusLabel = Ui.text(context, "正在刮削资料库…", 11.5f, palette.accentText);
        scanStatusLabel.setMaxLines(2);
        scanStatusLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        scanBox.addView(scanStatusLabel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout progressRow = new LinearLayout(context);
        progressRow.setOrientation(HORIZONTAL);
        progressRow.setGravity(Gravity.CENTER_VERTICAL);
        scanProgressBar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        scanProgressBar.setMax(1000);
        scanProgressBar.setProgress(0);
        scanProgressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(palette.accent));
        scanProgressBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(palette.track));
        scanProgressBar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(palette.accent));
        scanProgressBar.setMinimumHeight(Ui.dp(context, 3));
        scanProgressBar.setMinimumWidth(0);
        scanProgressBar.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams scanProgressParams = new LinearLayout.LayoutParams(
                0, Ui.dp(context, 3), 1f);
        progressRow.addView(scanProgressBar, scanProgressParams);
        Button cancelScanButton = compactButton(Ui.ghostButton(context, "取消", palette));
        cancelScanButton.setPadding(Ui.dp(context, 8), Ui.dp(context, 5),
                Ui.dp(context, 8), Ui.dp(context, 5));
        cancelScanButton.setOnClickListener(v -> controller.cancelScan());
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cancelParams.leftMargin = Ui.dp(context, 10);
        progressRow.addView(cancelScanButton, cancelParams);
        LinearLayout.LayoutParams progressRowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        progressRowParams.topMargin = Ui.dp(context, 8);
        scanBox.addView(progressRow, progressRowParams);
        addToSection(sourceSection, scanBox, 10);

        // ============ 定时扫描 ============
        LinearLayout scheduleSection = createSection("定时扫描",
                "应用运行期间，按自定义周期自动重新扫描当前音源；正在扫描或设置面板打开时会跳过本次。");
        addToSection(scheduleSection, fieldLabel("扫描周期"), 10);

        LinearLayout intervalRow = new LinearLayout(context);
        intervalRow.setOrientation(HORIZONTAL);
        intervalRow.setGravity(Gravity.CENTER_VERTICAL);
        scanIntervalField = createField("周期", InputType.TYPE_CLASS_NUMBER);
        scanIntervalField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        scanIntervalField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                applyScanIntervalFromInput();
            }
        });
        LinearLayout.LayoutParams intervalFieldParams = new LinearLayout.LayoutParams(
                Ui.dp(context, 88), LinearLayout.LayoutParams.WRAP_CONTENT);
        intervalRow.addView(scanIntervalField, intervalFieldParams);

        LinearLayout unitRow = new LinearLayout(context);
        unitRow.setOrientation(HORIZONTAL);
        unitRow.setGravity(Gravity.CENTER_VERTICAL);
        unitMinutesButton = createUnitButton(ScanIntervalUnit.MINUTES);
        unitHoursButton = createUnitButton(ScanIntervalUnit.HOURS);
        unitDaysButton = createUnitButton(ScanIntervalUnit.DAYS);
        unitRow.addView(unitMinutesButton, weightedWithMargins(1f, 0, 2));
        unitRow.addView(unitHoursButton, weightedWithMargins(1f, 2, 2));
        unitRow.addView(unitDaysButton, weightedWithMargins(1f, 2, 0));
        LinearLayout.LayoutParams unitRowParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        unitRowParams.leftMargin = Ui.dp(context, 8);
        intervalRow.addView(unitRow, unitRowParams);
        addToSection(scheduleSection, intervalRow, 8);

        LinearLayout nextScanRow = new LinearLayout(context);
        nextScanRow.setOrientation(HORIZONTAL);
        nextScanRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView clockIcon = Ui.icon(context, R.drawable.ic_clock, 13, palette.textTertiary);
        nextScanRow.addView(clockIcon);
        nextScanLabel = Ui.text(context, "下次扫描 · 配置音源后开始", 11.5f, palette.textSecondary);
        nextScanLabel.setSingleLine(true);
        nextScanLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nextScanParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        nextScanParams.leftMargin = Ui.dp(context, 6);
        nextScanRow.addView(nextScanLabel, nextScanParams);
        addToSection(scheduleSection, nextScanRow, 9);

        scanIntervalStatusLabel = Ui.text(context, "", 11.5f, palette.danger);
        scanIntervalStatusLabel.setLineSpacing(Ui.dp(context, 2), 1f);
        scanIntervalStatusLabel.setVisibility(GONE);
        addToSection(scheduleSection, scanIntervalStatusLabel, 6);

        addToSection(scheduleSection, hintLabel(
                "填写周期并选择单位后立即生效；0 表示关闭定时扫描，最长 365 天。"), 8);

        // ============ 自动更新 ============
        LinearLayout updateSection = createSection("自动更新",
                "启动后自动检查 GitHub Releases，发现新版本后可直接在应用内下载并安装，用户数据不受影响。");
        TextView currentVersion = Ui.text(context,
                "当前版本 · v" + AppVersion.get(), 12f, palette.textSecondary);
        addToSection(updateSection, currentVersion, 10);

        LinearLayout updateActions = new LinearLayout(context);
        updateActions.setOrientation(HORIZONTAL);
        updateActions.setGravity(Gravity.CENTER_VERTICAL);
        checkUpdateButton = compactButton(Ui.secondaryButton(context, "检查更新", palette));
        checkUpdateButton.setOnClickListener(v -> controller.checkForUpdates(false));
        updateActions.addView(checkUpdateButton);
        downloadUpdateButton = compactButton(Ui.primaryButton(context, "立即更新", palette));
        downloadUpdateButton.setOnClickListener(v -> {
            MusicController.UpdateState state = controller.updateState();
            if (state == MusicController.UpdateState.AVAILABLE) {
                controller.downloadUpdate();
            } else if (state == MusicController.UpdateState.READY && onInstallUpdate != null) {
                onInstallUpdate.run();
            }
        });
        downloadUpdateButton.setVisibility(GONE);
        LinearLayout.LayoutParams downloadParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        downloadParams.leftMargin = Ui.dp(context, 6);
        updateActions.addView(downloadUpdateButton, downloadParams);
        addToSection(updateSection, updateActions, 8);

        updateStatusLabel = Ui.text(context, "尚未检查更新", 11.5f, palette.textSecondary);
        updateStatusLabel.setLineSpacing(Ui.dp(context, 2), 1f);
        addToSection(updateSection, updateStatusLabel, 6);

        // ============ 外观 ============
        LinearLayout appearanceSection = createSection("外观",
                "选择浅色、深色或跟随系统；跟随系统时会随系统深浅色设置自动变化。");
        LinearLayout themeChoices = new LinearLayout(context);
        themeChoices.setOrientation(HORIZONTAL);
        lightChoice = createChoiceButton(ThemePreference.LIGHT.label());
        lightChoice.setOnClickListener(v -> selectTheme(ThemePreference.LIGHT));
        darkChoice = createChoiceButton(ThemePreference.DARK.label());
        darkChoice.setOnClickListener(v -> selectTheme(ThemePreference.DARK));
        systemChoice = createChoiceButton(ThemePreference.SYSTEM.label());
        systemChoice.setOnClickListener(v -> selectTheme(ThemePreference.SYSTEM));
        themeChoices.addView(lightChoice, weightedWithMargins(1f, 0, 3));
        themeChoices.addView(darkChoice, weightedWithMargins(1f, 3, 3));
        themeChoices.addView(systemChoice, weightedWithMargins(1f, 3, 0));
        addToSection(appearanceSection, themeChoices, 10);

        // ============ 资料库概览 ============
        LinearLayout statsSection = createSection("资料库概览", null);
        LinearLayout statRow = new LinearLayout(context);
        statRow.setOrientation(HORIZONTAL);
        statTracks = statValue();
        statLyrics = statValue();
        statSize = statValue();
        statRow.addView(createStatCard(statTracks, "首歌曲"), cardParams(0, 4));
        statRow.addView(createStatCard(statLyrics, "首带歌词"), cardParams(4, 4));
        statRow.addView(createStatCard(statSize, "文件大小"), cardParams(4, 0));
        addToSection(statsSection, statRow, 10);

        LinearLayout lastScanRow = new LinearLayout(context);
        lastScanRow.setOrientation(HORIZONTAL);
        lastScanRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView lastScanIcon = Ui.icon(context, R.drawable.ic_clock, 13, palette.textTertiary);
        lastScanRow.addView(lastScanIcon);
        lastScanLabel = Ui.text(context, "尚未完成首次刮削", 11.5f, palette.textSecondary);
        lastScanLabel.setSingleLine(true);
        lastScanLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lastScanParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lastScanParams.leftMargin = Ui.dp(context, 6);
        lastScanRow.addView(lastScanLabel, lastScanParams);
        addToSection(statsSection, lastScanRow, 10);

        // ============ 关于格式 ============
        LinearLayout formatSection = createSection("关于格式",
                "可直接播放 MP3、M4A、M4B、AAC、WAV、AIFF 和 FLAC；OGG、OPUS、WMA 仍会被刮削和展示，但暂时无法播放。");
        addToSection(formatSection, hintLabel(
                "歌词文件与歌曲同名，放在同一文件夹即可，例如：晴天.mp3 + 晴天.lrc。"), 9);

        addBodySection(sourceSection, true);
        addBodySection(scheduleSection, true);
        addBodySection(updateSection, true);
        addBodySection(appearanceSection, true);
        addBodySection(statsSection, true);
        addBodySection(formatSection, false);

        // 底部固定栏
        View footerDivider = new View(context);
        footerDivider.setBackgroundColor(palette.border);
        addView(footerDivider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(context, 0.5f))));

        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setBackgroundColor(palette.playerBg);
        footer.setPadding(Ui.dp(context, 16), Ui.dp(context, 10), Ui.dp(context, 12), Ui.dp(context, 10));

        String configPath = controller.configFilePath();
        TextView configPathLabel = Ui.text(context,
                "配置保存在 " + UiUtils.ellipsizeMiddle(configPath, 44), 10.5f, palette.textTertiary);
        configPathLabel.setSingleLine(true);
        configPathLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        configPathLabel.setContentDescription("配置文件位置：" + configPath);
        LinearLayout.LayoutParams configPathParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        configPathParams.rightMargin = Ui.dp(context, 10);
        footer.addView(configPathLabel, configPathParams);

        Button doneButton = Ui.primaryButton(context, "完成", palette);
        doneButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        doneButton.setOnClickListener(v -> runClose());
        footer.addView(doneButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addView(footer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 初始化显示
        updateSourceChoices();
        updateSourceVisibility();
        updateUnitChoices();
        updateThemeChoices();
        refreshNextScan();
        refreshAudioCache();
        refreshUpdateState();
        updateControlStates();
    }

    private void runClose() {
        if (onClose != null) {
            onClose.run();
        }
    }

    // ------------------------------------------------------------------
    // 界面构建辅助
    // ------------------------------------------------------------------

    private LinearLayout createSection(String title, String description) {
        LinearLayout section = new LinearLayout(context);
        section.setOrientation(VERTICAL);
        TextView titleView = Ui.text(context, title, 13.5f, palette.textPrimary, true);
        section.addView(titleView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        if (!TextUtils.isBlank(description)) {
            TextView descView = Ui.text(context, description, 11.5f, palette.textSecondary);
            descView.setLineSpacing(Ui.dp(context, 2), 1f);
            LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            descParams.topMargin = Ui.dp(context, 4);
            section.addView(descView, descParams);
        }
        return section;
    }

    private void addToSection(LinearLayout section, View child, int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(context, topDp);
        section.addView(child, params);
    }

    private void addSpaced(LinearLayout parent, View child, int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(context, topDp);
        parent.addView(child, params);
    }

    private void addBodySection(LinearLayout section, boolean divider) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = Ui.dp(context, 14);
        body.addView(section, params);
        if (divider) {
            View line = new View(context);
            line.setBackgroundColor(palette.border);
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(context, 0.5f)));
            lineParams.bottomMargin = Ui.dp(context, 15);
            body.addView(line, lineParams);
        }
    }

    private TextView fieldLabel(String text) {
        return Ui.medium(context, text, 11f, palette.textSecondary);
    }

    private TextView hintLabel(String text) {
        TextView view = Ui.text(context, text, 11f, palette.textTertiary);
        view.setLineSpacing(Ui.dp(context, 2), 1f);
        return view;
    }

    private LinearLayout labeledField(String label, View field) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(VERTICAL);
        TextView labelView = fieldLabel(label);
        box.addView(labelView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams fieldParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fieldParams.topMargin = Ui.dp(context, 4);
        box.addView(field, fieldParams);
        return box;
    }

    private EditText createField(String hint, int inputType) {
        EditText input = new EditText(context);
        input.setHint(hint);
        input.setHintTextColor(palette.textTertiary);
        input.setTextColor(palette.textPrimary);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        // 先设单行再设 inputType：setSingleLine 会覆盖密码变换，顺序反了密码会明文显示。
        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setBackground(Ui.roundedStroke(context, palette.fieldBg, 10, 1, palette.border));
        int padH = Ui.dp(context, 11);
        int padV = Ui.dp(context, 9);
        input.setPadding(padH, padV, padH, padV);
        input.setMinHeight(Ui.dp(context, 40));
        input.setMinimumHeight(Ui.dp(context, 40));
        input.setIncludeFontPadding(false);
        input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        input.setOnFocusChangeListener((v, hasFocus) -> {
            if (!input.isEnabled()) {
                return;
            }
            input.setBackground(Ui.roundedStroke(context, palette.fieldBg, 10, 1,
                    hasFocus ? palette.accent : palette.border));
            if (hasFocus) {
                input.postDelayed(() -> {
                    if (input.isFocused()) {
                        Rect rect = new Rect(0, 0, input.getWidth(),
                                input.getHeight() + Ui.dp(context, 160));
                        input.requestRectangleOnScreen(rect, true);
                    }
                }, 280L);
            }
        });
        return input;
    }

    private Button compactButton(Button button) {
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        button.setPadding(Ui.dp(context, 10), Ui.dp(context, 9),
                Ui.dp(context, 10), Ui.dp(context, 9));
        return button;
    }

    private Button createChoiceButton(String text) {
        Button button = Ui.button(context, text, palette.fieldBg, palette.textSecondary, palette.ripple);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        button.setPadding(Ui.dp(context, 8), Ui.dp(context, 10), Ui.dp(context, 8), Ui.dp(context, 10));
        return button;
    }

    private Button createUnitButton(ScanIntervalUnit unit) {
        Button button = createChoiceButton(unit.label);
        button.setPadding(Ui.dp(context, 4), Ui.dp(context, 9), Ui.dp(context, 4), Ui.dp(context, 9));
        button.setOnClickListener(v -> selectIntervalUnit(unit));
        return button;
    }

    private void applyChoice(Button button, int iconRes, String text, boolean selected) {
        int foreground = selected ? palette.accentText : palette.textSecondary;
        button.setText(text);
        button.setTextColor(foreground);
        button.setTypeface(Typeface.create("sans-serif-medium",
                selected ? Typeface.BOLD : Typeface.NORMAL));
        button.setBackground(Ui.rippleRoundStroke(context,
                selected ? palette.accentSoft : palette.fieldBg,
                999, 1, selected ? palette.accent : palette.border, palette.ripple));
        if (iconRes == 0) {
            button.setCompoundDrawablesRelative(null, null, null, null);
            button.setCompoundDrawablePadding(0);
        } else {
            button.setCompoundDrawablesRelative(
                    Ui.compoundIcon(context, iconRes, 14, foreground), null, null, null);
            button.setCompoundDrawablePadding(Ui.dp(context, 5));
        }
    }

    private LinearLayout.LayoutParams weightedWithMargins(float weight, int leftDp, int rightDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, weight);
        params.setMargins(Ui.dp(context, leftDp), 0, Ui.dp(context, rightDp), 0);
        return params;
    }

    private TextView statValue() {
        TextView view = Ui.text(context, "0", 14f, palette.textPrimary, true);
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return view;
    }

    private LinearLayout createStatCard(TextView value, String caption) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(VERTICAL);
        card.setBackground(Ui.rounded(context, palette.fieldBg, 10));
        int pad = Ui.dp(context, 10);
        card.setPadding(pad, pad, pad, pad);
        card.addView(value, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView captionView = Ui.text(context, caption, 10.5f, palette.textTertiary);
        LinearLayout.LayoutParams captionParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        captionParams.topMargin = Ui.dp(context, 3);
        card.addView(captionView, captionParams);
        return card;
    }

    private LinearLayout.LayoutParams cardParams(int leftDp, int rightDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        params.setMargins(Ui.dp(context, leftDp), 0, Ui.dp(context, rightDp), 0);
        return params;
    }

    // ------------------------------------------------------------------
    // 生命周期与数据刷新
    // ------------------------------------------------------------------

    /** 打开设置页时从控制器加载已保存的配置与状态。 */
    public void prepareForOpen() {
        // 本地文件夹
        refreshDirectoryLabel();
        // WebDAV 字段
        setTextQuietly(webdavUrlField, controller.webDavUrl());
        setTextQuietly(webdavRootField, controller.webDavRoot());
        setTextQuietly(webdavUsernameField, controller.webDavUsername());
        setTextQuietly(webdavPasswordField, controller.webDavPassword());
        // 来源选择
        selectedSource = controller.sourceType();
        updateSourceChoices();
        updateSourceVisibility();
        // 扫描周期
        setScanInterval(controller.scanIntervalMinutes());
        // 外观
        updateThemeChoices();
        // 概览、扫描、WebDAV 状态、缓存与更新
        refreshStats();
        refreshScanState();
        refreshWebDavStatus();
        refreshAudioCache();
        refreshUpdateState();
        updateControlStates();
    }

    /** 页面展示时启动下次扫描时间的倒计时刷新。 */
    public void onPageShown() {
        refreshNextScan();
        controller.refreshAudioCacheSize();
        refreshAudioCache();
        if (!tickerRunning) {
            tickerRunning = true;
            handler.postDelayed(nextScanTick, 1000L);
        }
    }

    /** 页面隐藏或应用退到后台时停止刷新任务。 */
    public void onPageHidden() {
        tickerRunning = false;
        handler.removeCallbacks(nextScanTick);
    }

    public void refreshSourceState() {
        refreshDirectoryLabel();
        selectedSource = controller.sourceType();
        updateSourceChoices();
        updateSourceVisibility();
        updateControlStates();
        refreshNextScan();
    }

    public void refreshThemeChoices() {
        updateThemeChoices();
    }

    public void refreshStats() {
        List<Track> tracks = controller.tracks();
        int withLyrics = 0;
        long totalBytes = 0;
        for (Track track : tracks) {
            if (track.hasLyrics()) {
                withLyrics++;
            }
            totalBytes += Math.max(0L, track.getFileSize());
        }
        statTracks.setText(String.valueOf(tracks.size()));
        statLyrics.setText(String.valueOf(withLyrics));
        statSize.setText(UiUtils.formatBytes(totalBytes));
        long lastScanAt = controller.activeLastScanAt();
        lastScanLabel.setText(lastScanAt > 0
                ? "上次刮削 · " + UiUtils.formatScanTime(lastScanAt)
                : "尚未完成首次刮削");
    }

    public void refreshScanState() {
        scanning = controller.isScanning();
        scanBox.setVisibility(scanning ? VISIBLE : GONE);
        if (scanning) {
            scanStatusLabel.setText("正在刮削资料库…");
            scanProgressBar.setIndeterminate(true);
            scanProgressBar.setProgress(0);
            ScanProgress progress = controller.lastScanProgress();
            if (progress != null) {
                applyScanProgress(progress);
            }
        }
        updateControlStates();
        refreshNextScan();
    }

    public void updateScanProgress(ScanProgress progress) {
        if (!scanning || progress == null) {
            return;
        }
        applyScanProgress(progress);
    }

    private void applyScanProgress(ScanProgress progress) {
        if (progress.total() > 0) {
            scanProgressBar.setIndeterminate(false);
            int value = (int) Math.min(1000L,
                    Math.round((double) progress.scanned() / progress.total() * 1000.0));
            scanProgressBar.setProgress(value);
            String file = progress.currentFile();
            scanStatusLabel.setText("正在刮削 · " + progress.scanned() + "/" + progress.total()
                    + (TextUtils.isBlank(file) ? "" : " · " + file));
        } else {
            scanProgressBar.setIndeterminate(true);
            scanStatusLabel.setText(controller.sourceType() == SourceType.WEBDAV
                    ? "正在读取远程目录…"
                    : "正在读取文件夹…");
        }
    }

    public void refreshWebDavStatus() {
        String message = controller.webDavStatus();
        boolean error = controller.webDavStatusError();
        boolean visible = !TextUtils.isBlank(message);
        webdavStatusLabel.setText(visible ? message : "");
        webdavStatusLabel.setVisibility(visible ? VISIBLE : GONE);
        if (error) {
            webdavStatusLabel.setTextColor(palette.danger);
        } else if (controller.webDavBusy()) {
            webdavStatusLabel.setTextColor(palette.textSecondary);
        } else {
            webdavStatusLabel.setTextColor(palette.success);
        }
        updateControlStates();
    }

    public void refreshAudioCache() {
        long bytes = controller.audioCacheBytes();
        boolean clearing = controller.clearingAudioCache();
        audioCacheLabel.setText("音频缓存 · " + UiUtils.formatBytes(bytes));
        clearCacheButton.setText(clearing ? "正在清理…" : "清理缓存");
        Ui.setButtonEnabled(clearCacheButton, !clearing && bytes > 0);
    }

    public void refreshUpdateState() {
        MusicController.UpdateState state = controller.updateState();
        String message = controller.updateMessage();
        updateStatusLabel.setText(message == null ? "" : message);
        if (state == MusicController.UpdateState.ERROR) {
            updateStatusLabel.setTextColor(palette.danger);
        } else if (state == MusicController.UpdateState.AVAILABLE
                || state == MusicController.UpdateState.DOWNLOADING
                || state == MusicController.UpdateState.READY) {
            updateStatusLabel.setTextColor(palette.accentText);
        } else {
            updateStatusLabel.setTextColor(palette.textSecondary);
        }
        Ui.setButtonEnabled(checkUpdateButton, state != MusicController.UpdateState.CHECKING
                && state != MusicController.UpdateState.DOWNLOADING);
        boolean showAction = state == MusicController.UpdateState.AVAILABLE
                || state == MusicController.UpdateState.DOWNLOADING
                || state == MusicController.UpdateState.READY;
        downloadUpdateButton.setVisibility(showAction ? VISIBLE : GONE);
        if (state == MusicController.UpdateState.AVAILABLE) {
            downloadUpdateButton.setText(controller.updateHasApkAsset() ? "立即更新" : "前往下载");
            Ui.setButtonEnabled(downloadUpdateButton, true);
        } else if (state == MusicController.UpdateState.DOWNLOADING) {
            int progress = controller.updateProgress();
            downloadUpdateButton.setText(progress >= 0 ? "下载中 " + progress + "%" : "下载中…");
            Ui.setButtonEnabled(downloadUpdateButton, false);
        } else if (state == MusicController.UpdateState.READY) {
            downloadUpdateButton.setText("安装更新");
            Ui.setButtonEnabled(downloadUpdateButton, true);
        }
    }

    public void refreshNextScan() {
        if (!controller.isActiveSourceConfigured()) {
            nextScanLabel.setText("下次扫描 · 配置音源后开始");
            return;
        }
        if (controller.scanIntervalMinutes() <= 0) {
            nextScanLabel.setText("下次扫描 · 未开启定时扫描");
            return;
        }
        if (scanning) {
            nextScanLabel.setText("下次扫描 · 扫描完成后重新计算");
            return;
        }
        long nextScanAt = controller.nextAutoScanAt();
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

    // ------------------------------------------------------------------
    // 内部状态更新
    // ------------------------------------------------------------------

    private void refreshDirectoryLabel() {
        String directory = controller.localDirectory();
        directoryBlank = TextUtils.isBlank(directory);
        String shown = controller.localDirectoryDisplay();
        directoryLabel.setText(shown);
        directoryLabel.setContentDescription(directoryBlank ? shown : directory);
    }

    private void updateSourceChoices() {
        applyChoice(localSourceChoice, R.drawable.ic_folder,
                SourceType.LOCAL.displayName(), selectedSource == SourceType.LOCAL);
        applyChoice(webDavSourceChoice, R.drawable.ic_cloud,
                SourceType.WEBDAV.displayName(), selectedSource == SourceType.WEBDAV);
    }

    private void updateSourceVisibility() {
        boolean webdav = selectedSource == SourceType.WEBDAV;
        localSourceBox.setVisibility(webdav ? GONE : VISIBLE);
        webDavSourceBox.setVisibility(webdav ? VISIBLE : GONE);
    }

    private void updateThemeChoices() {
        ThemePreference current = controller.themePreference();
        applyChoice(lightChoice, R.drawable.ic_sun, ThemePreference.LIGHT.label(),
                current == ThemePreference.LIGHT);
        applyChoice(darkChoice, R.drawable.ic_moon, ThemePreference.DARK.label(),
                current == ThemePreference.DARK);
        applyChoice(systemChoice, R.drawable.ic_monitor, ThemePreference.SYSTEM.label(),
                current == ThemePreference.SYSTEM);
    }

    private void updateUnitChoices() {
        applyChoice(unitMinutesButton, 0, ScanIntervalUnit.MINUTES.label,
                selectedUnit == ScanIntervalUnit.MINUTES);
        applyChoice(unitHoursButton, 0, ScanIntervalUnit.HOURS.label,
                selectedUnit == ScanIntervalUnit.HOURS);
        applyChoice(unitDaysButton, 0, ScanIntervalUnit.DAYS.label,
                selectedUnit == ScanIntervalUnit.DAYS);
    }

    private void onSourceChoiceClicked(SourceType type) {
        if (scanning || controller.webDavBusy()) {
            return;
        }
        if (selectedSource != type) {
            controller.setSourceType(type);
        }
        selectedSource = controller.sourceType();
        updateSourceChoices();
        updateSourceVisibility();
        updateControlStates();
        refreshNextScan();
    }

    private void selectTheme(ThemePreference preference) {
        if (controller.themePreference() == preference) {
            return;
        }
        controller.setThemePreference(preference);
        updateThemeChoices();
    }

    private void selectIntervalUnit(ScanIntervalUnit unit) {
        if (selectedUnit == unit) {
            return;
        }
        selectedUnit = unit;
        updateUnitChoices();
        applyScanIntervalFromInput();
    }

    private void setScanInterval(int minutes) {
        int clamped = Math.max(0, Math.min(minutes, AppConfig.MAX_SCAN_INTERVAL_MINUTES));
        ScanIntervalUnit unit = ScanIntervalUnit.displayUnit(clamped);
        selectedUnit = unit;
        updatingScanInterval = true;
        scanIntervalField.setText(String.valueOf(clamped / unit.minutes));
        updatingScanInterval = false;
        updateUnitChoices();
        setScanIntervalStatus("", false);
        refreshNextScan();
    }

    private void applyScanIntervalFromInput() {
        if (updatingScanInterval) {
            return;
        }
        String text = TextUtils.strip(textOf(scanIntervalField));
        if (text.isEmpty()) {
            return;
        }
        int value;
        try {
            value = Integer.parseInt(text);
        } catch (NumberFormatException error) {
            return;
        }
        long minutes = (long) value * selectedUnit.minutes;
        if (minutes > AppConfig.MAX_SCAN_INTERVAL_MINUTES) {
            setScanIntervalStatus("扫描周期不能超过 365 天", true);
            return;
        }
        setScanIntervalStatus("", false);
        if (controller.scanIntervalMinutes() != (int) minutes) {
            controller.setScanInterval((int) minutes);
        }
        refreshNextScan();
    }

    private void setScanIntervalStatus(String message, boolean error) {
        String text = message == null ? "" : message;
        boolean visible = !text.isEmpty();
        scanIntervalStatusLabel.setText(visible ? text : "");
        scanIntervalStatusLabel.setTextColor(error ? palette.danger : palette.textTertiary);
        scanIntervalStatusLabel.setVisibility(visible ? VISIBLE : GONE);
    }

    private void updateControlStates() {
        boolean busy = scanning || controller.webDavBusy();
        boolean hasWebDavUrl = !TextUtils.isBlank(textOf(webdavUrlField));

        // 来源选择
        Ui.setButtonEnabled(localSourceChoice, !busy);
        Ui.setButtonEnabled(webDavSourceChoice, !busy);

        // 本地文件夹
        Ui.setButtonEnabled(chooseFolderButton, !scanning);
        Ui.setButtonEnabled(localRescanButton, !(scanning || directoryBlank));

        // WebDAV 表单
        setInputEnabled(webdavUrlField, !busy);
        setInputEnabled(webdavRootField, !busy);
        setInputEnabled(webdavUsernameField, !busy);
        setInputEnabled(webdavPasswordField, !busy);
        boolean webdavActionsEnabled = !(busy || !hasWebDavUrl);
        Ui.setButtonEnabled(testConnectionButton, webdavActionsEnabled);
        Ui.setButtonEnabled(webdavRescanButton, webdavActionsEnabled);
        Ui.setButtonEnabled(saveWebDavButton, webdavActionsEnabled);
    }

    private void setInputEnabled(EditText input, boolean enabled) {
        input.setEnabled(enabled);
        input.setAlpha(enabled ? 1f : 0.5f);
        if (!enabled) {
            input.clearFocus();
            input.setBackground(Ui.roundedStroke(context, palette.fieldBg, 10, 1, palette.border));
        }
    }

    private WebDavConfig buildWebDavConfig() {
        String url = TextUtils.strip(textOf(webdavUrlField));
        if (url.isEmpty()) {
            return null;
        }
        return new WebDavConfig(url,
                TextUtils.strip(textOf(webdavUsernameField)),
                textOf(webdavPasswordField),
                TextUtils.strip(textOf(webdavRootField)));
    }

    private static void setTextQuietly(EditText input, String value) {
        String text = value == null ? "" : value;
        if (!text.equals(textOf(input))) {
            input.setText(text);
        }
    }

    private static String textOf(EditText input) {
        return input.getText() == null ? "" : input.getText().toString();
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
    }
}
