package com.zllcy.music.android.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.zllcy.music.android.AppExecutors;
import com.zllcy.music.android.MusicController;
import com.zllcy.music.android.R;
import com.zllcy.music.android.ThemePalette;
import com.zllcy.music.lyrics.LyricsParser;
import com.zllcy.music.model.Lyrics;
import com.zllcy.music.model.PlaybackMode;
import com.zllcy.music.model.Track;
import com.zllcy.music.playback.PlaybackService;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/** 全屏正在播放页：封面、歌曲信息、进度、播放控制与滚动歌词。 */
public final class NowPlayingPage extends LinearLayout {

    private final MusicController controller;
    private final ThemePalette palette;
    private final Context context;

    private final ImageView backButton;
    private final TextView formatBadge;
    private final ImageView muteButton;
    private final ArtworkView artwork;
    private final TextView titleView;
    private final TextView artistView;
    private final TextView albumView;
    private final SeekBar seekBar;
    private final TextView elapsedLabel;
    private final TextView totalLabel;
    private final ImageView modeButton;
    private final ImageView previousButton;
    private final FrameLayout playButton;
    private final ImageView playIcon;
    private final ImageView nextButton;
    private final ImageView favoriteButton;
    private final TextView lyricsBadge;
    private final TextView lyricsStatus;
    private final LyricsView lyricsView;

    private final AtomicLong lyricRequest = new AtomicLong();
    private Track displayedTrack;
    private boolean scrubbing;

    public NowPlayingPage(Context context, ThemePalette palette, MusicController controller,
                          Runnable onBack, Runnable onPlayClicked) {
        super(context);
        this.context = context;
        this.palette = palette;
        this.controller = controller;
        setOrientation(VERTICAL);
        setBackgroundColor(palette.nowPlayingBg);
        int padH = Ui.dp(context, 20);
        setPadding(padH, Ui.dp(context, 6), padH, Ui.dp(context, 10));

        // 顶部栏：返回、标题、格式徽标、静音
        LinearLayout topBar = new LinearLayout(context);
        topBar.setOrientation(HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        backButton = Ui.iconButton(context, R.drawable.ic_back, 20, 40,
                palette.textPrimary, palette.ripple);
        backButton.setContentDescription("返回");
        backButton.setOnClickListener(v -> {
            if (onBack != null) {
                onBack.run();
            }
        });
        topBar.addView(backButton);

        TextView headerTitle = Ui.medium(context, "正在播放", 15.5f, palette.textPrimary);
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        headerParams.leftMargin = Ui.dp(context, 4);
        topBar.addView(headerTitle, headerParams);

        topBar.addView(Ui.flexibleSpace(context));

        formatBadge = Ui.medium(context, "", 10.5f, palette.textSecondary);
        formatBadge.setPadding(Ui.dp(context, 8), Ui.dp(context, 3), Ui.dp(context, 8), Ui.dp(context, 3));
        formatBadge.setSingleLine(true);
        formatBadge.setVisibility(INVISIBLE);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        badgeParams.rightMargin = Ui.dp(context, 4);
        topBar.addView(formatBadge, badgeParams);

        muteButton = Ui.iconButton(context, R.drawable.ic_volume, 21, 40,
                palette.textSecondary, palette.ripple);
        muteButton.setContentDescription("静音");
        muteButton.setOnClickListener(v -> controller.toggleMute());
        topBar.addView(muteButton);

        addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(context, 52)));

        // 封面
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        float widthDp = metrics.widthPixels / metrics.density;
        float heightDp = metrics.heightPixels / metrics.density;
        float artworkSizeDp = Math.max(96f, Math.min(232f,
                Math.min(widthDp - 64f, heightDp * 0.26f)));
        LinearLayout coverRow = new LinearLayout(context);
        coverRow.setOrientation(HORIZONTAL);
        coverRow.setGravity(Gravity.CENTER);
        artwork = new ArtworkView(context, artworkSizeDp, 18f);
        coverRow.addView(artwork);
        addView(coverRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 歌曲信息
        titleView = Ui.text(context, "未在播放", 20f, palette.textPrimary, true);
        titleView.setGravity(Gravity.CENTER);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = Ui.dp(context, 14);
        addView(titleView, titleParams);

        artistView = Ui.text(context, "从资料库中选择一首歌曲", 13f, palette.textSecondary);
        artistView.setGravity(Gravity.CENTER);
        artistView.setSingleLine(true);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams artistParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        artistParams.topMargin = Ui.dp(context, 4);
        addView(artistView, artistParams);

        albumView = Ui.text(context, "", 12f, palette.textTertiary);
        albumView.setGravity(Gravity.CENTER);
        albumView.setSingleLine(true);
        albumView.setEllipsize(TextUtils.TruncateAt.END);
        albumView.setVisibility(GONE);
        LinearLayout.LayoutParams albumParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        albumParams.topMargin = Ui.dp(context, 2);
        addView(albumView, albumParams);

        // 进度条与时间
        seekBar = new SeekBar(context);
        seekBar.setMax(1000);
        seekBar.setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 14), 0);
        seekBar.setProgressTintList(ColorStateList.valueOf(palette.accent));
        seekBar.setThumbTintList(ColorStateList.valueOf(palette.accent));
        seekBar.setProgressBackgroundTintList(ColorStateList.valueOf(palette.track));
        seekBar.setSplitTrack(false);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    double duration = currentDuration();
                    elapsedLabel.setText(UiUtils.formatTime(duration * progress / 1000.0));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                scrubbing = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                scrubbing = false;
                double duration = currentDuration();
                if (duration > 0) {
                    controller.seek(duration * bar.getProgress() / 1000.0);
                }
            }
        });
        LinearLayout.LayoutParams seekParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        seekParams.topMargin = Ui.dp(context, 6);

        LinearLayout timeRow = new LinearLayout(context);
        timeRow.setOrientation(HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        int timePad = Ui.dp(context, 4);
        timeRow.setPadding(timePad, 0, timePad, 0);
        elapsedLabel = Ui.text(context, "0:00", 11.5f, palette.textTertiary);
        elapsedLabel.setFontFeatureSettings("tnum");
        totalLabel = Ui.text(context, "--:--", 11.5f, palette.textTertiary);
        totalLabel.setFontFeatureSettings("tnum");
        timeRow.addView(elapsedLabel);
        timeRow.addView(Ui.flexibleSpace(context));
        timeRow.addView(totalLabel);
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

        // 播放控制
        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams controlsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        controlsParams.topMargin = Ui.dp(context, 2);
        controlsParams.bottomMargin = Ui.dp(context, 2);

        modeButton = Ui.iconButton(context, R.drawable.ic_shuffle, 21, 44,
                palette.accentText, palette.ripple);
        modeButton.setContentDescription("播放模式");
        modeButton.setOnClickListener(v -> controller.cyclePlaybackMode());
        controls.addView(modeButton);

        previousButton = Ui.iconButton(context, R.drawable.ic_previous, 24, 46,
                palette.textPrimary, palette.ripple);
        previousButton.setContentDescription("上一首");
        previousButton.setOnClickListener(v -> controller.previous());
        controls.addView(previousButton);

        playButton = new FrameLayout(context);
        playButton.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF),
                Ui.circle(context, palette.accent), null));
        playButton.setClickable(true);
        playButton.setFocusable(true);
        playButton.setContentDescription("播放");
        playButton.setOnClickListener(v -> {
            if (onPlayClicked != null) {
                onPlayClicked.run();
            }
        });
        playIcon = Ui.icon(context, R.drawable.ic_play, 25, palette.onAccent);
        playButton.addView(playIcon, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        LinearLayout.LayoutParams playParams = new LinearLayout.LayoutParams(
                Ui.dp(context, 56), Ui.dp(context, 56));
        playParams.setMargins(Ui.dp(context, 6), 0, Ui.dp(context, 6), 0);
        controls.addView(playButton, playParams);

        nextButton = Ui.iconButton(context, R.drawable.ic_next, 24, 46,
                palette.textPrimary, palette.ripple);
        nextButton.setContentDescription("下一首");
        nextButton.setOnClickListener(v -> controller.next());
        controls.addView(nextButton);

        favoriteButton = Ui.iconButton(context, R.drawable.ic_heart, 22, 44,
                palette.textSecondary, palette.ripple);
        favoriteButton.setContentDescription("添加到我喜欢的");
        favoriteButton.setOnClickListener(v -> {
            Track track = controller.playback().getCurrentTrack();
            if (track != null) {
                controller.toggleFavorite(track);
            }
        });
        controls.addView(favoriteButton);

        // 歌词标题行
        LinearLayout lyricsHeader = new LinearLayout(context);
        lyricsHeader.setOrientation(HORIZONTAL);
        lyricsHeader.setGravity(Gravity.CENTER_VERTICAL);
        lyricsHeader.setPadding(Ui.dp(context, 2), Ui.dp(context, 10), Ui.dp(context, 2), Ui.dp(context, 4));

        TextView lyricsHeading = Ui.text(context, "歌词", 13.5f, palette.textPrimary, true);
        lyricsHeader.addView(lyricsHeading);

        lyricsBadge = Ui.medium(context, "LRC", 10f, palette.accentText);
        lyricsBadge.setPadding(Ui.dp(context, 7), Ui.dp(context, 2), Ui.dp(context, 7), Ui.dp(context, 2));
        lyricsBadge.setSingleLine(true);
        lyricsBadge.setVisibility(GONE);
        LinearLayout.LayoutParams lyricsBadgeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lyricsBadgeParams.leftMargin = Ui.dp(context, 8);
        lyricsHeader.addView(lyricsBadge, lyricsBadgeParams);

        lyricsHeader.addView(Ui.flexibleSpace(context));

        lyricsStatus = Ui.text(context, "等待播放", 11.5f, palette.textTertiary);
        lyricsStatus.setGravity(Gravity.END);
        lyricsStatus.setSingleLine(true);
        lyricsStatus.setEllipsize(TextUtils.TruncateAt.END);
        lyricsStatus.setMaxWidth(Ui.dp(context, 180));
        lyricsHeader.addView(lyricsStatus);

        addView(lyricsHeader, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 歌词占据中间区域
        lyricsView = new LyricsView(context, palette, seconds -> controller.seek(seconds));
        LinearLayout.LayoutParams lyricsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        lyricsParams.bottomMargin = Ui.dp(context, 6);
        addView(lyricsView, lyricsParams);

        // 底部：进度条、时间与播放控制
        View divider = Ui.divider(context, palette);
        addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(context, 0.5f))));
        addView(seekBar, seekParams);
        addView(timeRow, timeParams);
        addView(controls, controlsParams);

        refreshState();
    }

    public void refreshState() {
        PlaybackService playback = controller.playback();
        Track track = playback.getCurrentTrack();
        if (!Objects.equals(displayedTrack, track)) {
            displayedTrack = track;
            updateTrack(track);
        }
        boolean playing = playback.isPlaying();
        boolean loading = playback.isLoading();
        boolean hasTrack = track != null;

        if (loading) {
            playIcon.setImageResource(R.drawable.ic_close);
            playButton.setContentDescription("取消缓冲");
        } else if (playing) {
            playIcon.setImageResource(R.drawable.ic_pause);
            playButton.setContentDescription("暂停");
        } else {
            playIcon.setImageResource(R.drawable.ic_play);
            playButton.setContentDescription("播放");
        }
        playIcon.setColorFilter(palette.onAccent, PorterDuff.Mode.SRC_IN);

        PlaybackMode mode = playback.getPlaybackMode() == null
                ? PlaybackMode.SHUFFLE : playback.getPlaybackMode();
        int modeIcon;
        if (mode == PlaybackMode.SINGLE) {
            modeIcon = R.drawable.ic_repeat_one;
        } else if (mode == PlaybackMode.LOOP) {
            modeIcon = R.drawable.ic_repeat;
        } else {
            modeIcon = R.drawable.ic_shuffle;
        }
        modeButton.setImageResource(modeIcon);
        modeButton.setColorFilter(palette.accentText, PorterDuff.Mode.SRC_IN);
        modeButton.setContentDescription("播放模式：" + mode.displayName() + "（点击切换）");

        boolean muted = playback.isMuted();
        muteButton.setImageResource(muted ? R.drawable.ic_mute : R.drawable.ic_volume);
        muteButton.setColorFilter(muted ? palette.accentText : palette.textSecondary, PorterDuff.Mode.SRC_IN);
        muteButton.setContentDescription(muted ? "取消静音" : "静音");

        boolean favorite = hasTrack && controller.favorites().isFavorite(track);
        favoriteButton.setImageResource(favorite ? R.drawable.ic_heart_filled : R.drawable.ic_heart);
        favoriteButton.setColorFilter(favorite ? palette.accent : palette.textSecondary, PorterDuff.Mode.SRC_IN);
        favoriteButton.setContentDescription(favorite ? "取消喜欢" : "添加到我喜欢的");
        favoriteButton.setEnabled(hasTrack);
        favoriteButton.setAlpha(hasTrack ? 1f : 0.4f);

        seekBar.setEnabled(hasTrack);
        seekBar.setAlpha(hasTrack ? 1f : 0.45f);
        previousButton.setEnabled(hasTrack);
        previousButton.setAlpha(hasTrack ? 1f : 0.45f);
        nextButton.setEnabled(hasTrack);
        nextButton.setAlpha(hasTrack ? 1f : 0.45f);

        updateDuration(playback.getDurationSeconds());
    }

    private void updateTrack(Track track) {
        lyricRequest.incrementAndGet();
        scrubbing = false;
        if (track == null) {
            artwork.setTrack(null);
            titleView.setText("未在播放");
            artistView.setText("从资料库中选择一首歌曲");
            albumView.setText("");
            albumView.setVisibility(GONE);
            formatBadge.setVisibility(INVISIBLE);
            formatBadge.setText("");
            lyricsBadge.setVisibility(GONE);
            lyricsStatus.setText("等待播放");
            lyricsView.showMessage("还没有播放音乐", "歌词会在这里随音乐同步滚动");
            seekBar.setProgress(0);
            elapsedLabel.setText("0:00");
            totalLabel.setText("--:--");
            return;
        }
        artwork.setTrack(track);
        titleView.setText(track.displayTitle());
        artistView.setText(track.displayArtist());
        String album = track.displayAlbum();
        albumView.setText("专辑 · " + album);
        albumView.setVisibility(TextUtils.isEmpty(album) ? GONE : VISIBLE);

        String format = track.getFormat() == null ? "" : track.getFormat();
        formatBadge.setText(format);
        formatBadge.setVisibility(VISIBLE);
        if (!track.isPlayable()) {
            formatBadge.setBackground(Ui.rounded(context, palette.warningSoft, 999));
            formatBadge.setTextColor(palette.warning);
            formatBadge.setContentDescription("当前版本暂不支持播放 " + format + " 格式");
        } else {
            formatBadge.setBackground(Ui.rounded(context, palette.fieldBg, 999));
            formatBadge.setTextColor(palette.textSecondary);
            formatBadge.setContentDescription(format + " 音频");
        }

        seekBar.setProgress(0);
        elapsedLabel.setText("0:00");
        totalLabel.setText(currentDuration() > 0 ? UiUtils.formatTime(currentDuration()) : "--:--");
        loadLyrics(track);
    }

    private void setLyricsBadgeStyle(boolean primary) {
        if (primary) {
            lyricsBadge.setBackground(Ui.rounded(context, palette.accentSoft, 999));
            lyricsBadge.setTextColor(palette.accentText);
        } else {
            lyricsBadge.setBackground(Ui.rounded(context, palette.fieldBg, 999));
            lyricsBadge.setTextColor(palette.textTertiary);
        }
    }

    private void loadLyrics(Track track) {
        long request = lyricRequest.get();
        if (!track.hasLyrics()) {
            lyricsBadge.setVisibility(GONE);
            lyricsStatus.setText("暂无歌词");
            lyricsView.showMessage("暂无歌词", "将同名 .lrc 文件放在歌曲旁边即可同步显示");
            return;
        }
        lyricsBadge.setText("LRC");
        setLyricsBadgeStyle(true);
        lyricsBadge.setVisibility(VISIBLE);
        lyricsStatus.setText("正在加载…");
        lyricsView.showMessage("正在加载歌词", "马上就好…");

        final Path lyricsPath;
        try {
            lyricsPath = Paths.get(track.getLyricsPath());
        } catch (Exception error) {
            lyricsBadge.setVisibility(GONE);
            lyricsStatus.setText("歌词路径无效");
            lyricsView.showMessage("歌词读取失败", error.getMessage());
            return;
        }

        AppExecutors.io().execute(() -> {
            try {
                Lyrics parsed = LyricsParser.parse(lyricsPath);
                AppExecutors.postMain(() -> {
                    if (lyricRequest.get() != request || !isCurrentTrack(track)) {
                        return;
                    }
                    if (parsed.isEmpty()) {
                        lyricsBadge.setVisibility(GONE);
                        lyricsStatus.setText("歌词为空");
                        lyricsView.showMessage("歌词为空", "这个 LRC 文件里没有可用内容");
                        return;
                    }
                    lyricsView.setLyrics(parsed);
                    lyricsView.setPosition(controller.playback().getCurrentSeconds());
                    if (parsed.synced()) {
                        lyricsBadge.setText("LRC");
                        setLyricsBadgeStyle(true);
                        lyricsStatus.setText(parsed.lines().size() + " 行 · 自动滚动");
                    } else {
                        lyricsBadge.setText("TXT");
                        setLyricsBadgeStyle(false);
                        lyricsStatus.setText("无时间轴");
                    }
                });
            } catch (Exception error) {
                AppExecutors.postMain(() -> {
                    if (lyricRequest.get() != request || !isCurrentTrack(track)) {
                        return;
                    }
                    lyricsBadge.setVisibility(GONE);
                    lyricsStatus.setText("读取失败");
                    lyricsView.showMessage("歌词读取失败",
                            error.getMessage() == null ? "无法读取歌词文件" : error.getMessage());
                });
            }
        });
    }

    private boolean isCurrentTrack(Track track) {
        Track current = controller.playback().getCurrentTrack();
        return current != null && current.equals(track);
    }

    private double currentDuration() {
        PlaybackService playback = controller.playback();
        double duration = playback.getDurationSeconds();
        if (duration <= 0) {
            Track track = playback.getCurrentTrack();
            if (track != null) {
                duration = track.getDurationSeconds();
            }
        }
        return duration > 0 ? duration : 0;
    }

    public void updateDuration(double seconds) {
        double duration = currentDuration();
        totalLabel.setText(duration > 0 ? UiUtils.formatTime(duration) : "--:--");
        if (!scrubbing) {
            updatePosition(controller.playback().getCurrentSeconds());
        }
    }

    public void updatePosition(double seconds) {
        if (scrubbing) {
            return;
        }
        double duration = currentDuration();
        double current = Math.max(0, seconds);
        if (duration > 0) {
            current = Math.min(current, duration);
            seekBar.setProgress((int) Math.round(current / duration * 1000));
        } else {
            seekBar.setProgress(0);
        }
        elapsedLabel.setText(UiUtils.formatTime(current));
        lyricsView.setPosition(current);
    }

    public void dispose() {
        lyricRequest.incrementAndGet();
        lyricsView.dispose();
    }
}
