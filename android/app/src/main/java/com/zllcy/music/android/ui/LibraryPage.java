package com.zllcy.music.android.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.zllcy.music.android.MusicController;
import com.zllcy.music.android.R;
import com.zllcy.music.android.ThemePalette;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.model.LibraryView;
import com.zllcy.music.model.SourceType;
import com.zllcy.music.model.Track;
import com.zllcy.music.util.TextUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 资料库主页：来源卡片、搜索、分类筛选、扫描进度、歌曲列表与空状态。
 * 当前可见的过滤与排序结果同时作为播放队列。
 */
public final class LibraryPage extends LinearLayout {

    private static final int INDEX_WIDTH_DP = 20;
    private static final int ARTWORK_SIZE_DP = 40;
    private static final int LYRIC_SLOT_DP = 22;
    private static final int DURATION_WIDTH_DP = 46;
    private static final int ALBUM_WIDTH_DP = 130;
    /** 移动端分类菜单只展示常用视图，隐藏“有歌词”和“无歌词”。 */
    private static final List<LibraryView> MENU_VIEWS = List.of(
            LibraryView.ALL, LibraryView.FAVORITES, LibraryView.RECENT);

    public interface Callbacks {
        void onPlayTrack(List<Track> visibleTracks, Track track);

        void onOpenSettings();
    }

    private final Context context;
    private final ThemePalette palette;
    private final MusicController controller;
    private final Callbacks callbacks;

    private final TextView titleView;
    private final TextView subtitleView;
    private final Button scanButton;

    private final ImageView sourceIcon;
    private final TextView sourceTitle;
    private final TextView sourceSubtitle;
    private final View sourceStatusDot;
    private final TextView sourceStatusText;

    private final EditText searchInput;
    private final ImageView searchClear;
    private final Map<LibraryView, Button> chipButtons = new EnumMap<>(LibraryView.class);
    private final Map<LibraryView, Integer> chipIcons = new EnumMap<>(LibraryView.class);

    private final TextView countLabel;
    private final LinearLayout scanBannerWrap;
    private final ProgressBar scanProgressBar;
    private final TextView scanTitleView;
    private final TextView scanDetailView;

    private final ListView listView;
    private final TrackListAdapter adapter;
    private final ScrollView emptyScroll;
    private final ImageView emptyIcon;
    private final TextView emptyTitleView;
    private final TextView emptyDescView;
    private final Button emptyActionButton;

    private final List<Track> allTracks = new ArrayList<>();
    private final List<Track> visibleTracks = new ArrayList<>();

    private LibraryView activeView = LibraryView.ALL;
    private boolean scanning;
    private boolean remoteSource;
    private String libraryDirectory = "";
    private String scanStatusText = "";
    private final boolean showAlbum;

    public LibraryPage(Context context, ThemePalette palette, MusicController controller, Callbacks callbacks) {
        super(context);
        this.context = context;
        this.palette = palette;
        this.controller = controller;
        this.callbacks = callbacks;
        this.showAlbum = context.getResources().getConfiguration().screenWidthDp >= 600;
        setOrientation(VERTICAL);
        setBackgroundColor(palette.contentBg);

        // 标题行与扫描按钮
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(context, 16), Ui.dp(context, 10), Ui.dp(context, 16), Ui.dp(context, 4));

        LinearLayout titles = new LinearLayout(context);
        titles.setOrientation(VERTICAL);
        titleView = Ui.text(context, LibraryView.ALL.title(), 24f, palette.textPrimary, true);
        titleView.setSingleLine(true);
        titles.addView(titleView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        subtitleView = Ui.text(context, LibraryView.ALL.description(), 11.5f, palette.textSecondary);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subtitleParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = Ui.dp(context, 3);
        titles.addView(subtitleView, subtitleParams);

        LinearLayout.LayoutParams titlesParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        titlesParams.rightMargin = Ui.dp(context, 10);
        header.addView(titles, titlesParams);

        scanButton = Ui.primaryButton(context, "扫描", palette);
        scanButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        Ui.setButtonIcon(scanButton, R.drawable.ic_sync, 14, palette.onAccent);
        scanButton.setContentDescription("扫描音乐文件夹，更新歌曲信息、封面和歌词");
        scanButton.setOnClickListener(v -> controller.requestScan());
        header.addView(scanButton, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 音源状态卡片
        LinearLayout sourceCard = new LinearLayout(context);
        sourceCard.setOrientation(HORIZONTAL);
        sourceCard.setGravity(Gravity.CENTER_VERTICAL);
        int cardPadH = Ui.dp(context, 12);
        int cardPadV = Ui.dp(context, 10);
        sourceCard.setPadding(cardPadH, cardPadV, cardPadH, cardPadV);
        sourceCard.setBackground(Ui.rippleRoundStroke(context, palette.elevatedSoft, 14, 1,
                palette.border, palette.ripple));
        sourceCard.setClickable(true);
        sourceCard.setFocusable(true);
        sourceCard.setContentDescription("打开设置并管理音乐源");
        sourceCard.setOnClickListener(v -> callbacks.onOpenSettings());

        FrameLayout badge = new FrameLayout(context);
        badge.setBackground(Ui.rounded(context, palette.accentSoft, 10));
        sourceIcon = Ui.icon(context, R.drawable.ic_folder, 17, palette.accentText);
        badge.addView(sourceIcon, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        LayoutParams badgeParams = new LayoutParams(Ui.dp(context, 34), Ui.dp(context, 34));
        sourceCard.addView(badge, badgeParams);

        LinearLayout sourceTexts = new LinearLayout(context);
        sourceTexts.setOrientation(VERTICAL);
        sourceTitle = Ui.medium(context, "本地音乐", 13f, palette.textPrimary);
        sourceTitle.setSingleLine(true);
        sourceTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sourceTexts.addView(sourceTitle, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        sourceSubtitle = Ui.text(context, "尚未选择文件夹", 11f, palette.textTertiary);
        sourceSubtitle.setSingleLine(true);
        sourceSubtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sourceSubParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        sourceSubParams.topMargin = Ui.dp(context, 2);
        sourceTexts.addView(sourceSubtitle, sourceSubParams);

        LinearLayout statusRow = new LinearLayout(context);
        statusRow.setOrientation(HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams statusRowParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        statusRowParams.topMargin = Ui.dp(context, 5);
        sourceStatusDot = new View(context);
        sourceStatusDot.setBackground(Ui.circle(context, palette.textTertiary));
        statusRow.addView(sourceStatusDot, new LayoutParams(Ui.dp(context, 6), Ui.dp(context, 6)));
        sourceStatusText = Ui.text(context, "点击配置音乐文件夹", 10.5f, palette.textTertiary);
        sourceStatusText.setSingleLine(true);
        sourceStatusText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams statusTextParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        statusTextParams.leftMargin = Ui.dp(context, 6);
        statusRow.addView(sourceStatusText, statusTextParams);
        sourceTexts.addView(statusRow, statusRowParams);

        LinearLayout.LayoutParams sourceTextsParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        sourceTextsParams.leftMargin = Ui.dp(context, 10);
        sourceCard.addView(sourceTexts, sourceTextsParams);

        ImageView chevron = Ui.icon(context, R.drawable.ic_chevron_right, 18, palette.textTertiary);
        LinearLayout.LayoutParams chevronParams = new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        chevronParams.leftMargin = Ui.dp(context, 6);
        sourceCard.addView(chevron, chevronParams);

        LinearLayout.LayoutParams sourceCardParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        sourceCardParams.setMargins(Ui.dp(context, 16), Ui.dp(context, 4), Ui.dp(context, 16), Ui.dp(context, 8));
        addView(sourceCard, sourceCardParams);

        // 搜索框
        LinearLayout searchBox = new LinearLayout(context);
        searchBox.setOrientation(HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setBackground(Ui.rounded(context, palette.fieldBg, 10));
        searchBox.setPadding(Ui.dp(context, 10), 0, Ui.dp(context, 4), 0);
        searchBox.setClickable(false);

        ImageView searchIcon = Ui.icon(context, R.drawable.ic_search, 17, palette.textTertiary);
        searchBox.addView(searchIcon);

        searchInput = new EditText(context);
        searchInput.setHint("搜索歌曲、歌手或专辑");
        searchInput.setHintTextColor(palette.textTertiary);
        searchInput.setTextColor(palette.textPrimary);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        searchInput.setBackground(null);
        searchInput.setSingleLine(true);
        searchInput.setInputType(InputType.TYPE_CLASS_TEXT);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setPadding(0, 0, 0, 0);
        searchInput.setIncludeFontPadding(false);
        searchInput.setMinHeight(0);
        searchInput.setMinimumHeight(0);
        LinearLayout.LayoutParams inputParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        inputParams.leftMargin = Ui.dp(context, 7);
        searchBox.addView(searchInput, inputParams);

        searchClear = Ui.iconButton(context, R.drawable.ic_close, 13, 30,
                palette.textTertiary, palette.ripple);
        searchClear.setContentDescription("清空搜索");
        searchClear.setVisibility(GONE);
        searchClear.setOnClickListener(v -> clearSearch());
        searchBox.addView(searchClear);

        searchInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                searchBox.setBackground(Ui.roundedStroke(context, palette.elevatedSoft, 10, 1, palette.accent));
            } else {
                searchBox.setBackground(Ui.rounded(context, palette.fieldBg, 10));
            }
        });
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String text = s == null ? "" : s.toString();
                searchClear.setVisibility(text.isEmpty() ? GONE : VISIBLE);
                refreshTracks();
                scrollListTop();
            }
        });

        LinearLayout.LayoutParams searchParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.dp(context, 40));
        searchParams.setMargins(Ui.dp(context, 16), 0, Ui.dp(context, 16), 0);
        addView(searchBox, searchParams);
        searchBox.setOnClickListener(v -> searchInput.requestFocus());

        // 分类标签：三个标签等宽并占满整行
        LinearLayout chipsRow = new LinearLayout(context);
        chipsRow.setOrientation(HORIZONTAL);
        chipsRow.setPadding(Ui.dp(context, 12), Ui.dp(context, 8), Ui.dp(context, 12), Ui.dp(context, 4));
        chipIcons.put(LibraryView.ALL, R.drawable.ic_note);
        chipIcons.put(LibraryView.FAVORITES, R.drawable.ic_heart_filled);
        chipIcons.put(LibraryView.RECENT, R.drawable.ic_clock);
        for (LibraryView view : MENU_VIEWS) {
            Button chip = Ui.chip(context, view.title(), palette);
            chip.setOnClickListener(v -> setActiveView(view));
            LinearLayout.LayoutParams chipParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            chipParams.setMargins(Ui.dp(context, 4), 0, Ui.dp(context, 4), 0);
            chipsRow.addView(chip, chipParams);
            chipButtons.put(view, chip);
        }
        addView(chipsRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        countLabel = Ui.text(context, "共 0 首歌曲", 11f, palette.textTertiary);
        LinearLayout.LayoutParams countParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        countParams.setMargins(Ui.dp(context, 18), Ui.dp(context, 2), Ui.dp(context, 18), Ui.dp(context, 4));
        addView(countLabel, countParams);

        // 扫描进度横幅
        scanBannerWrap = new LinearLayout(context);
        scanBannerWrap.setOrientation(VERTICAL);
        scanBannerWrap.setVisibility(GONE);
        LinearLayout banner = new LinearLayout(context);
        banner.setOrientation(VERTICAL);
        banner.setBackground(Ui.roundedStroke(context, palette.accentSoft, 10, 1, palette.border));
        int bannerPad = Ui.dp(context, 10);
        banner.setPadding(bannerPad, bannerPad, bannerPad, bannerPad);

        LinearLayout bannerTop = new LinearLayout(context);
        bannerTop.setOrientation(HORIZONTAL);
        bannerTop.setGravity(Gravity.CENTER_VERTICAL);
        ImageView scanIcon = Ui.icon(context, R.drawable.ic_sync, 15, palette.accent);
        bannerTop.addView(scanIcon);
        LinearLayout bannerTexts = new LinearLayout(context);
        bannerTexts.setOrientation(VERTICAL);
        scanTitleView = Ui.medium(context, "正在刮削资料库…", 12.5f, palette.accentText);
        scanTitleView.setSingleLine(true);
        scanTitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bannerTexts.addView(scanTitleView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        scanDetailView = Ui.text(context, "正在读取文件夹内容", 11f, palette.textTertiary);
        scanDetailView.setSingleLine(true);
        scanDetailView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams scanDetailParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        scanDetailParams.topMargin = Ui.dp(context, 2);
        bannerTexts.addView(scanDetailView, scanDetailParams);
        LinearLayout.LayoutParams bannerTextsParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        bannerTextsParams.leftMargin = Ui.dp(context, 8);
        bannerTop.addView(bannerTexts, bannerTextsParams);

        Button cancelButton = Ui.ghostButton(context, "取消", palette);
        cancelButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        cancelButton.setPadding(Ui.dp(context, 8), Ui.dp(context, 6), Ui.dp(context, 8), Ui.dp(context, 6));
        cancelButton.setOnClickListener(v -> controller.cancelScan());
        bannerTop.addView(cancelButton, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        banner.addView(bannerTop, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        scanProgressBar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        scanProgressBar.setMax(1000);
        scanProgressBar.setProgress(0);
        scanProgressBar.setProgressTintList(ColorStateList.valueOf(palette.accent));
        scanProgressBar.setProgressBackgroundTintList(ColorStateList.valueOf(palette.track));
        scanProgressBar.setIndeterminateTintList(ColorStateList.valueOf(palette.accent));
        scanProgressBar.setMinimumHeight(Ui.dp(context, 3));
        scanProgressBar.setMinimumWidth(0);
        scanProgressBar.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams progressParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.dp(context, 3));
        progressParams.topMargin = Ui.dp(context, 8);
        banner.addView(scanProgressBar, progressParams);

        scanBannerWrap.addView(banner, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams bannerWrapParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        bannerWrapParams.setMargins(Ui.dp(context, 16), 0, Ui.dp(context, 16), Ui.dp(context, 8));
        addView(scanBannerWrap, bannerWrapParams);

        // 列表表头
        LinearLayout columnHeader = new LinearLayout(context);
        columnHeader.setOrientation(HORIZONTAL);
        columnHeader.setGravity(Gravity.CENTER_VERTICAL);
        columnHeader.setPadding(Ui.dp(context, 18), 0, Ui.dp(context, 18), Ui.dp(context, 4));
        columnHeader.addView(fixedSpacer(INDEX_WIDTH_DP));
        columnHeader.addView(fixedSpacer(8));
        columnHeader.addView(fixedSpacer(ARTWORK_SIZE_DP));
        TextView titleColumn = Ui.medium(context, "标题", 11f, palette.textTertiary);
        LinearLayout.LayoutParams titleColumnParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        titleColumnParams.leftMargin = Ui.dp(context, 10);
        columnHeader.addView(titleColumn, titleColumnParams);
        if (showAlbum) {
            TextView albumColumn = Ui.medium(context, "专辑", 11f, palette.textTertiary);
            LinearLayout.LayoutParams albumColumnParams = new LayoutParams(
                    Ui.dp(context, ALBUM_WIDTH_DP), LayoutParams.WRAP_CONTENT);
            albumColumnParams.leftMargin = Ui.dp(context, 8);
            columnHeader.addView(albumColumn, albumColumnParams);
        }
        columnHeader.addView(fixedSpacer(8));
        columnHeader.addView(fixedSpacer(LYRIC_SLOT_DP));
        TextView durationColumn = Ui.medium(context, "时长", 11f, palette.textTertiary);
        durationColumn.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams durationColumnParams = new LayoutParams(
                Ui.dp(context, DURATION_WIDTH_DP), LayoutParams.WRAP_CONTENT);
        durationColumnParams.leftMargin = Ui.dp(context, 6);
        columnHeader.addView(durationColumn, durationColumnParams);
        addView(columnHeader, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 列表与空状态
        FrameLayout contentFrame = new FrameLayout(context);
        LinearLayout.LayoutParams contentParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        addView(contentFrame, contentParams);

        listView = new ListView(context);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setSelector(new ColorDrawable(Color.TRANSPARENT));
        listView.setCacheColorHint(Color.TRANSPARENT);
        listView.setVerticalScrollBarEnabled(false);
        listView.setClipToPadding(false);
        listView.setPadding(0, 0, 0, Ui.dp(context, 8));
        listView.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        adapter = new TrackListAdapter();
        listView.setAdapter(adapter);
        contentFrame.addView(listView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        emptyScroll = new ScrollView(context);
        emptyScroll.setFillViewport(true);
        emptyScroll.setVerticalScrollBarEnabled(false);
        emptyScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        emptyScroll.setVisibility(GONE);
        LinearLayout emptyBox = new LinearLayout(context);
        emptyBox.setOrientation(VERTICAL);
        emptyBox.setGravity(Gravity.CENTER);
        emptyBox.setPadding(Ui.dp(context, 28), Ui.dp(context, 24), Ui.dp(context, 28), Ui.dp(context, 36));

        FrameLayout emptyIconHost = new FrameLayout(context);
        emptyIconHost.setBackground(Ui.rounded(context, palette.accentSoft, 18));
        emptyIcon = Ui.icon(context, R.drawable.ic_note, 22, palette.accent);
        emptyIconHost.addView(emptyIcon, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        LinearLayout.LayoutParams emptyIconParams = new LayoutParams(Ui.dp(context, 56), Ui.dp(context, 56));
        emptyIconParams.gravity = Gravity.CENTER_HORIZONTAL;
        emptyBox.addView(emptyIconHost, emptyIconParams);

        emptyTitleView = Ui.text(context, "", 16f, palette.textPrimary, true);
        emptyTitleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams emptyTitleParams = new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        emptyTitleParams.gravity = Gravity.CENTER_HORIZONTAL;
        emptyTitleParams.topMargin = Ui.dp(context, 14);
        emptyBox.addView(emptyTitleView, emptyTitleParams);

        emptyDescView = Ui.text(context, "", 12.5f, palette.textTertiary);
        emptyDescView.setGravity(Gravity.CENTER);
        emptyDescView.setLineSpacing(Ui.dp(context, 3), 1f);
        emptyDescView.setMaxWidth(Ui.dp(context, 360));
        LinearLayout.LayoutParams emptyDescParams = new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        emptyDescParams.gravity = Gravity.CENTER_HORIZONTAL;
        emptyDescParams.topMargin = Ui.dp(context, 8);
        emptyBox.addView(emptyDescView, emptyDescParams);

        emptyActionButton = Ui.primaryButton(context, "", palette);
        emptyActionButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        LinearLayout.LayoutParams emptyActionParams = new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        emptyActionParams.gravity = Gravity.CENTER_HORIZONTAL;
        emptyActionParams.topMargin = Ui.dp(context, 16);
        emptyBox.addView(emptyActionButton, emptyActionParams);

        emptyScroll.addView(emptyBox, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        contentFrame.addView(emptyScroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        refreshAll();
    }

    private View fixedSpacer(int widthDp) {
        View view = new View(context);
        view.setLayoutParams(new LayoutParams(Ui.dp(context, widthDp), 1));
        return view;
    }

    public void restoreState(LibraryView view, String query) {
        if (view != null) {
            activeView = MENU_VIEWS.contains(view) ? view : LibraryView.ALL;
        }
        updateChips();
        String text = query == null ? "" : query;
        searchClear.setVisibility(text.isEmpty() ? GONE : VISIBLE);
        if (!text.equals(searchInput.getText().toString())) {
            searchInput.setText(text);
        } else {
            refreshTracks();
        }
        scrollListTop();
    }

    public LibraryView activeView() {
        return activeView;
    }

    public String query() {
        return searchInput.getText() == null ? "" : searchInput.getText().toString();
    }

    public void clearSearch() {
        if (searchInput.getText().length() > 0) {
            searchInput.setText("");
        } else {
            refreshTracks();
        }
    }

    public List<Track> visibleTracks() {
        return new ArrayList<>(visibleTracks);
    }

    public void setActiveView(LibraryView view) {
        if (view == null || !MENU_VIEWS.contains(view) || view == activeView) {
            return;
        }
        activeView = view;
        updateChips();
        refreshTracks();
        scrollListTop();
    }

    public void refreshAll() {
        refreshSource();
        refreshScanState();
        refreshTracks();
        refreshPlaybackState();
    }

    private boolean isConfigured() {
        return controller.isActiveSourceConfigured();
    }

    private String currentQuery() {
        String raw = searchInput.getText() == null ? "" : searchInput.getText().toString();
        return TextUtils.strip(raw);
    }

    private void scrollListTop() {
        listView.post(() -> {
            if (adapter.getCount() > 0) {
                listView.setSelectionFromTop(0, 0);
            }
        });
        emptyScroll.post(() -> emptyScroll.scrollTo(0, 0));
    }

    private void updateChips() {
        for (Map.Entry<LibraryView, Button> entry : chipButtons.entrySet()) {
            LibraryView view = entry.getKey();
            Integer icon = chipIcons.get(view);
            Ui.setChip(entry.getValue(), icon == null ? 0 : icon, view.title(),
                    view == activeView, palette);
        }
    }

    public void refreshSource() {
        remoteSource = controller.sourceType() == SourceType.WEBDAV;
        if (remoteSource) {
            WebDavConfig source = controller.webDavConfig();
            libraryDirectory = source == null ? "" : source.displayLocation();
            sourceIcon.setImageResource(R.drawable.ic_cloud);
            sourceTitle.setText("WebDAV 音乐");
            String name = source == null ? "" : source.displayName();
            sourceSubtitle.setText(TextUtils.isBlank(name) ? "尚未配置" : name);
        } else {
            libraryDirectory = controller.localDirectory();
            sourceIcon.setImageResource(R.drawable.ic_folder);
            sourceTitle.setText("本地音乐");
            if (TextUtils.isBlank(libraryDirectory)) {
                sourceSubtitle.setText("尚未选择文件夹");
            } else {
                String name = controller.localDirectoryName();
                sourceSubtitle.setText(TextUtils.isBlank(name) ? "已选择的音乐文件夹" : name);
            }
        }
        updateSourceCardStatus();
        updateEmptyState();
    }

    private void updateSourceCardStatus() {
        String text;
        int dotColor;
        if (scanning) {
            text = TextUtils.isBlank(scanStatusText) ? "正在刮削资料库…" : scanStatusText;
            dotColor = palette.accent;
        } else if (!isConfigured()) {
            text = remoteSource ? "点击配置 WebDAV" : "点击配置音乐文件夹";
            dotColor = palette.textTertiary;
        } else {
            long last = controller.activeLastScanAt();
            text = last > 0 ? "上次刮削 · " + UiUtils.formatScanTime(last) : "等待首次刮削";
            dotColor = palette.success;
        }
        sourceStatusText.setText(text);
        sourceStatusDot.setBackground(Ui.circle(context, dotColor));
    }

    public void refreshScanState() {
        scanning = controller.isScanning();
        scanButton.setText(scanning ? "扫描中" : "扫描");
        Ui.setButtonEnabled(scanButton, !scanning);
        if (scanning) {
            scanBannerWrap.setVisibility(VISIBLE);
            scanProgressBar.setIndeterminate(true);
            scanProgressBar.setProgress(0);
            scanTitleView.setText("正在刮削资料库…");
            scanDetailView.setText("正在读取文件夹内容");
            scanStatusText = "正在刮削资料库…";
            ScanProgress progress = controller.lastScanProgress();
            if (progress != null) {
                applyScanProgress(progress);
            }
        } else {
            scanBannerWrap.setVisibility(GONE);
            scanStatusText = "";
            scanProgressBar.setIndeterminate(false);
        }
        updateSourceCardStatus();
        updateEmptyState();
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
            String label = "正在刮削 · " + progress.scanned() + "/" + progress.total();
            scanTitleView.setText(label);
            scanStatusText = label;
        } else {
            scanProgressBar.setIndeterminate(true);
            scanTitleView.setText("正在读取文件夹…");
            scanStatusText = remoteSource ? "正在读取远程目录…" : "正在读取文件夹…";
        }
        String file = progress.currentFile();
        scanDetailView.setText(TextUtils.isBlank(file) ? "正在整理歌曲信息" : file);
        updateSourceCardStatus();
    }

    public void refreshTracks() {
        allTracks.clear();
        allTracks.addAll(controller.tracks());
        String query = currentQuery();
        String normalized = query.toLowerCase(Locale.ROOT);
        String[] tokens = normalized.isEmpty() ? new String[0] : normalized.split("\\s+");
        List<Track> filtered = new ArrayList<>();
        for (Track track : allTracks) {
            if (activeView == LibraryView.FAVORITES && !controller.favorites().isFavorite(track)) {
                continue;
            }
            if (activeView == LibraryView.WITH_LYRICS && !track.hasLyrics()) {
                continue;
            }
            if (activeView == LibraryView.NO_LYRICS && track.hasLyrics()) {
                continue;
            }
            if (tokens.length > 0) {
                String haystack = (track.displayTitle() + " " + track.displayArtist() + " "
                        + track.displayAlbum() + " " + track.getFileName()).toLowerCase(Locale.ROOT);
                boolean match = true;
                for (String token : tokens) {
                    if (!haystack.contains(token)) {
                        match = false;
                        break;
                    }
                }
                if (!match) {
                    continue;
                }
            }
            filtered.add(track);
        }
        filtered.sort(comparatorFor(activeView));
        visibleTracks.clear();
        visibleTracks.addAll(filtered);
        adapter.setTracks(visibleTracks);
        titleView.setText(activeView.title());
        subtitleView.setText(activeView.description());
        updateChips();
        updateCount();
        updateEmptyState();
    }

    public void refreshPlaybackState() {
        adapter.setCurrentTrack(controller.playback().getCurrentTrack());
    }

    public void refreshDuration() {
        adapter.notifyDataSetChanged();
    }

    private void updateCount() {
        String query = currentQuery();
        if (!query.isEmpty()) {
            countLabel.setText("找到 " + visibleTracks.size() + " 首歌曲");
        } else if (activeView == LibraryView.FAVORITES
                || activeView == LibraryView.WITH_LYRICS
                || activeView == LibraryView.NO_LYRICS) {
            countLabel.setText("共 " + visibleTracks.size() + " 首歌曲");
        } else {
            countLabel.setText("共 " + allTracks.size() + " 首歌曲");
        }
    }

    private void updateEmptyState() {
        if (!visibleTracks.isEmpty()) {
            emptyScroll.setVisibility(GONE);
            listView.setVisibility(VISIBLE);
            return;
        }
        listView.setVisibility(GONE);
        emptyScroll.setVisibility(VISIBLE);

        String query = currentQuery();
        if (scanning && allTracks.isEmpty()) {
            setEmptyState(R.drawable.ic_sync, "正在整理你的音乐",
                    "首次刮削会读取歌曲标签、内嵌封面，并自动配对同名 LRC 歌词。", null, null);
            return;
        }
        if (!query.isEmpty()) {
            setEmptyState(R.drawable.ic_search, "没有找到相关歌曲",
                    "换个关键词试试，或者清空搜索查看完整资料库。", "清空搜索", this::clearSearch);
            return;
        }
        if (!isConfigured()) {
            if (remoteSource) {
                setEmptyState(R.drawable.ic_cloud, "连接你的 WebDAV 音乐库",
                        "在设置中填写 WebDAV 地址、账号和音乐根目录，就能像本地文件夹一样浏览和播放。",
                        "配置 WebDAV", () -> callbacks.onOpenSettings());
            } else {
                setEmptyState(R.drawable.ic_folder, "让音乐住进资料库",
                        "选择一个本地音乐文件夹，剩下的元数据、封面和歌词配对都交给 ZLLCY MUSIC。",
                        "选择音乐文件夹", () -> callbacks.onOpenSettings());
            }
            return;
        }
        if (allTracks.isEmpty()) {
            setEmptyState(R.drawable.ic_note, "这里还没有音乐",
                    remoteSource
                            ? "支持 MP3、M4A、AAC、WAV、AIFF 和 FLAC。确认 WebDAV 路径后可以重新扫描。"
                            : "支持 MP3、M4A、AAC、WAV、AIFF 等常见格式。确认文件夹后可以重新扫描。",
                    "重新扫描", controller::requestScan);
            return;
        }
        if (activeView == LibraryView.FAVORITES) {
            setEmptyState(R.drawable.ic_heart, "还没有喜欢的歌曲",
                    "播放歌曲时点击底部的爱心按钮，就能把它加入这里。", null, null);
            return;
        }
        if (activeView == LibraryView.WITH_LYRICS) {
            setEmptyState(R.drawable.ic_lyrics, "还没有配对歌词",
                    "把与歌曲同名的 .lrc 文件放在歌曲旁边，然后重新扫描资料库。",
                    "重新扫描", controller::requestScan);
            return;
        }
        if (activeView == LibraryView.NO_LYRICS) {
            setEmptyState(R.drawable.ic_check, "所有歌曲都有歌词",
                    "当前资料库里没有缺少歌词的歌曲。", null, null);
            return;
        }
        setEmptyState(R.drawable.ic_note, "没有可显示的歌曲",
                "试试切换资料库分类或清空搜索条件。", "清空搜索", this::clearSearch);
    }

    private void setEmptyState(int iconRes, String title, String description,
                               String actionText, Runnable action) {
        emptyIcon.setImageResource(iconRes);
        emptyIcon.setColorFilter(palette.accent, PorterDuff.Mode.SRC_IN);
        emptyTitleView.setText(title);
        emptyDescView.setText(description);
        if (actionText != null && action != null) {
            emptyActionButton.setVisibility(VISIBLE);
            emptyActionButton.setText(actionText);
            Ui.setButtonIcon(emptyActionButton, 0, 0, 0);
            emptyActionButton.setOnClickListener(v -> action.run());
        } else {
            emptyActionButton.setVisibility(GONE);
            emptyActionButton.setOnClickListener(null);
        }
    }

    private static Comparator<Track> comparatorFor(LibraryView view) {
        Comparator<Track> byTitle = Comparator
                .comparing((Track track) -> track.displayTitle().toLowerCase(Locale.ROOT))
                .thenComparing(track -> track.displayArtist().toLowerCase(Locale.ROOT));
        if (view == LibraryView.RECENT) {
            return Comparator.comparingLong(Track::getAddedAt).reversed().thenComparing(byTitle);
        }
        return byTitle;
    }

    private final class TrackListAdapter extends BaseAdapter {

        private final List<Track> items = new ArrayList<>();
        private Track currentTrack;

        void setTracks(List<Track> tracks) {
            items.clear();
            items.addAll(tracks);
            notifyDataSetChanged();
        }

        void setCurrentTrack(Track track) {
            if (Objects.equals(currentTrack, track)) {
                return;
            }
            currentTrack = track;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Track getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                holder = createHolder();
                convertView = holder.itemView;
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }
            bind(holder, position);
            return convertView;
        }

        private ViewHolder createHolder() {
            ViewHolder holder = new ViewHolder();
            FrameLayout itemView = new FrameLayout(context);
            int padH = Ui.dp(context, 8);
            int padV = Ui.dp(context, 2);
            itemView.setPadding(padH, padV, padH, padV);
            itemView.setLayoutParams(new AbsListView.LayoutParams(
                    AbsListView.LayoutParams.MATCH_PARENT,
                    Ui.dp(context, 56) + padV * 2));

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int rowPadH = Ui.dp(context, 10);
            row.setPadding(rowPadH, 0, rowPadH, 0);
            holder.row = row;
            holder.rowNormalBackground = Ui.rippleRound(context, 0x00000000, 12, palette.ripple);
            holder.rowPlayingBackground = Ui.rippleRound(context, palette.listRowPlaying, 12, palette.ripple);
            itemView.addView(row, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            holder.indexLabel = Ui.text(context, "", 11f, palette.textTertiary);
            holder.indexLabel.setGravity(Gravity.CENTER);
            holder.indexLabel.setFontFeatureSettings("tnum");
            holder.indexLabel.setLayoutParams(new LayoutParams(
                    Ui.dp(context, INDEX_WIDTH_DP), LayoutParams.WRAP_CONTENT));
            row.addView(holder.indexLabel);

            View gap = new View(context);
            row.addView(gap, new LayoutParams(Ui.dp(context, 8), 1));

            FrameLayout artworkHost = new FrameLayout(context);
            holder.artwork = new ArtworkView(context, ARTWORK_SIZE_DP, 8f);
            artworkHost.addView(holder.artwork, new FrameLayout.LayoutParams(
                    Ui.dp(context, ARTWORK_SIZE_DP), Ui.dp(context, ARTWORK_SIZE_DP), Gravity.CENTER));
            FrameLayout playingBadge = new FrameLayout(context);
            playingBadge.setBackground(Ui.circle(context, 0xBD09070C));
            ImageView wave = Ui.icon(context, R.drawable.ic_wave, 10, Color.WHITE);
            playingBadge.addView(wave, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            playingBadge.setVisibility(INVISIBLE);
            artworkHost.addView(playingBadge, new FrameLayout.LayoutParams(
                    Ui.dp(context, 18), Ui.dp(context, 18), Gravity.CENTER));
            holder.playingBadge = playingBadge;
            row.addView(artworkHost, new LayoutParams(
                    Ui.dp(context, ARTWORK_SIZE_DP), Ui.dp(context, ARTWORK_SIZE_DP)));

            LinearLayout textColumn = new LinearLayout(context);
            textColumn.setOrientation(VERTICAL);
            textColumn.setGravity(Gravity.CENTER_VERTICAL);
            holder.titleView = Ui.medium(context, "", 14f, palette.textPrimary);
            holder.titleView.setSingleLine(true);
            holder.titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            textColumn.addView(holder.titleView, new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            holder.artistView = Ui.text(context, "", 12f, palette.textTertiary);
            holder.artistView.setSingleLine(true);
            holder.artistView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams artistParams = new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            artistParams.topMargin = Ui.dp(context, 3);
            textColumn.addView(holder.artistView, artistParams);
            LinearLayout.LayoutParams textParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            textParams.leftMargin = Ui.dp(context, 10);
            textParams.rightMargin = Ui.dp(context, 4);
            row.addView(textColumn, textParams);

            holder.albumView = Ui.text(context, "", 12f, palette.textSecondary);
            holder.albumView.setSingleLine(true);
            holder.albumView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            holder.albumView.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams albumParams = new LayoutParams(
                    Ui.dp(context, ALBUM_WIDTH_DP), LayoutParams.WRAP_CONTENT);
            albumParams.leftMargin = Ui.dp(context, 8);
            if (showAlbum) {
                row.addView(holder.albumView, albumParams);
            }

            View lyricGap = new View(context);
            row.addView(lyricGap, new LayoutParams(Ui.dp(context, 8), 1));

            FrameLayout lyricSlot = new FrameLayout(context);
            holder.lyricIcon = Ui.icon(context, R.drawable.ic_lyrics, 14, palette.textTertiary);
            lyricSlot.addView(holder.lyricIcon, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER));
            holder.lyricSlot = lyricSlot;
            row.addView(lyricSlot, new LayoutParams(Ui.dp(context, LYRIC_SLOT_DP), Ui.dp(context, LYRIC_SLOT_DP)));

            holder.durationLabel = Ui.text(context, "", 11.5f, palette.textTertiary);
            holder.durationLabel.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            holder.durationLabel.setFontFeatureSettings("tnum");
            LinearLayout.LayoutParams durationParams = new LayoutParams(
                    Ui.dp(context, DURATION_WIDTH_DP), LayoutParams.WRAP_CONTENT);
            durationParams.leftMargin = Ui.dp(context, 6);
            row.addView(holder.durationLabel, durationParams);

            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                int pos = holder.position;
                if (pos >= 0 && pos < items.size()) {
                    Track track = items.get(pos);
                    if (callbacks != null) {
                        callbacks.onPlayTrack(visibleTracks(), track);
                    }
                }
            });

            holder.itemView = itemView;
            return holder;
        }

        private void bind(ViewHolder holder, int position) {
            Track track = items.get(position);
            holder.position = position;
            boolean current = currentTrack != null && currentTrack.equals(track);
            boolean unplayable = !track.isPlayable();

            holder.row.setBackground(current ? holder.rowPlayingBackground : holder.rowNormalBackground);
            holder.playingBadge.setVisibility(current ? VISIBLE : INVISIBLE);
            holder.playingBadge.setContentDescription(current ? "正在播放" : null);

            holder.indexLabel.setText(String.valueOf(position + 1));
            holder.indexLabel.setTypeface(current ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            holder.indexLabel.setTextColor(current ? palette.accent : palette.textTertiary);

            holder.titleView.setText(track.displayTitle());
            holder.titleView.setTextColor(current
                    ? palette.accentText
                    : (unplayable ? palette.textTertiary : palette.textPrimary));
            holder.artistView.setText(track.displayArtist());
            holder.artistView.setTextColor(palette.textTertiary);
            holder.artwork.setTrack(track);

            holder.albumView.setText(track.displayAlbum());
            holder.albumView.setAlpha(unplayable ? 0.55f : 1f);
            holder.durationLabel.setText(track.durationLabel());
            holder.durationLabel.setAlpha(unplayable ? 0.55f : 1f);

            if (unplayable) {
                holder.lyricIcon.setImageResource(R.drawable.ic_warning);
                holder.lyricIcon.setColorFilter(palette.warning, PorterDuff.Mode.SRC_IN);
                holder.lyricIcon.setVisibility(VISIBLE);
                holder.lyricSlot.setContentDescription(
                        "当前版本暂不支持播放 " + track.getFormat() + " 格式");
            } else if (track.hasLyrics()) {
                holder.lyricIcon.setImageResource(R.drawable.ic_lyrics);
                holder.lyricIcon.setColorFilter(track.isSyncedLyrics() ? palette.accent : palette.textTertiary,
                        PorterDuff.Mode.SRC_IN);
                holder.lyricIcon.setVisibility(VISIBLE);
                holder.lyricSlot.setContentDescription(track.isSyncedLyrics()
                        ? "同步歌词 · " + track.getLyricLineCount() + " 行"
                        : "纯文本歌词");
            } else {
                holder.lyricIcon.setVisibility(INVISIBLE);
                holder.lyricSlot.setContentDescription(null);
            }
        }
    }

    private static final class ViewHolder {
        View itemView;
        LinearLayout row;
        Drawable rowNormalBackground;
        Drawable rowPlayingBackground;
        TextView indexLabel;
        ArtworkView artwork;
        FrameLayout playingBadge;
        TextView titleView;
        TextView artistView;
        TextView albumView;
        FrameLayout lyricSlot;
        ImageView lyricIcon;
        TextView durationLabel;
        int position = -1;
    }
}
