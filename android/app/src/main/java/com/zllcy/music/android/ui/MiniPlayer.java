package com.zllcy.music.android.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.zllcy.music.android.MusicController;
import com.zllcy.music.android.R;
import com.zllcy.music.android.ThemePalette;
import com.zllcy.music.model.Track;
import com.zllcy.music.playback.PlaybackService;

/** 主界面底部迷你播放器：进度条、封面、歌曲信息、喜欢、播放/暂停与下一首。 */
public final class MiniPlayer extends LinearLayout {

    private final MusicController controller;
    private final ThemePalette palette;
    private final Runnable onPlayClicked;
    private final Runnable onOpenNowPlaying;

    private final ProgressBar progressBar;
    private final ArtworkView artwork;
    private final TextView titleView;
    private final TextView artistView;
    private final ImageView favoriteButton;
    private final FrameLayout playButton;
    private final ImageView playIcon;
    private final ImageView nextButton;

    public MiniPlayer(Context context, ThemePalette palette, MusicController controller,
                      Runnable onPlayClicked, Runnable onOpenNowPlaying) {
        super(context);
        this.controller = controller;
        this.palette = palette;
        this.onPlayClicked = onPlayClicked;
        this.onOpenNowPlaying = onOpenNowPlaying;

        setOrientation(VERTICAL);
        setBackgroundColor(palette.playerBg);

        View topBorder = new View(context);
        topBorder.setBackgroundColor(palette.border);
        addView(topBorder, new LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(context, 0.5f))));

        progressBar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgress(0);
        progressBar.setProgressTintList(ColorStateList.valueOf(palette.accent));
        progressBar.setProgressBackgroundTintList(ColorStateList.valueOf(palette.track));
        progressBar.setPadding(0, 0, 0, 0);
        progressBar.setMinimumHeight(Ui.dp(context, 2));
        progressBar.setMinimumWidth(0);
        addView(progressBar, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, 2)));

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int padH = Ui.dp(context, 12);
        row.setPadding(padH, Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8));

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(HORIZONTAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setPadding(Ui.dp(context, 4), Ui.dp(context, 2), Ui.dp(context, 4), Ui.dp(context, 2));
        info.setBackground(Ui.rippleRound(context, 0x00000000, 14, palette.ripple));
        info.setClickable(true);
        info.setFocusable(true);
        info.setContentDescription("打开正在播放");
        info.setOnClickListener(v -> {
            if (controller.playback().getCurrentTrack() != null && onOpenNowPlaying != null) {
                onOpenNowPlaying.run();
            }
        });

        artwork = new ArtworkView(context, 44f, 10f);
        info.addView(artwork);

        LinearLayout meta = new LinearLayout(context);
        meta.setOrientation(VERTICAL);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams metaParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        metaParams.setMargins(Ui.dp(context, 10), 0, Ui.dp(context, 6), 0);
        info.addView(meta, metaParams);

        titleView = Ui.medium(context, "未在播放", 13.5f, palette.textPrimary);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(titleView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        artistView = Ui.text(context, "选择一首歌曲开始", 11.5f, palette.textSecondary);
        artistView.setSingleLine(true);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams artistParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        artistParams.topMargin = Ui.dp(context, 3);
        meta.addView(artistView, artistParams);

        row.addView(info, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        favoriteButton = Ui.iconButton(context, R.drawable.ic_heart, 21, 40,
                palette.textSecondary, palette.ripple);
        favoriteButton.setContentDescription("添加到我喜欢的");
        favoriteButton.setOnClickListener(v -> {
            Track track = controller.playback().getCurrentTrack();
            if (track != null) {
                controller.toggleFavorite(track);
            }
        });
        row.addView(favoriteButton);

        playButton = new FrameLayout(context);
        GradientDrawable circle = Ui.circle(context, palette.accent);
        playButton.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), circle, null));
        playButton.setClickable(true);
        playButton.setFocusable(true);
        playButton.setContentDescription("播放");
        playButton.setOnClickListener(v -> {
            if (onPlayClicked != null) {
                onPlayClicked.run();
            }
        });
        playIcon = Ui.icon(context, R.drawable.ic_play, 19, palette.onAccent);
        playButton.addView(playIcon, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        LayoutParams playParams = new LayoutParams(Ui.dp(context, 42), Ui.dp(context, 42));
        playParams.setMargins(Ui.dp(context, 2), 0, Ui.dp(context, 2), 0);
        row.addView(playButton, playParams);

        nextButton = Ui.iconButton(context, R.drawable.ic_next, 22, 40,
                palette.textSecondary, palette.ripple);
        nextButton.setContentDescription("下一首");
        nextButton.setOnClickListener(v -> controller.next());
        row.addView(nextButton);

        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, 62)));

        refresh();
    }

    public void refresh() {
        PlaybackService playback = controller.playback();
        Track track = playback.getCurrentTrack();
        boolean playing = playback.isPlaying();
        boolean loading = playback.isLoading();

        artwork.setTrack(track);
        if (track == null) {
            titleView.setText("未在播放");
            artistView.setText("选择一首歌曲开始");
        } else {
            titleView.setText(track.displayTitle());
            artistView.setText(loading ? "正在缓冲远程音频…" : track.displayArtist());
        }

        if (loading) {
            playIcon.setImageResource(R.drawable.ic_close);
            playIcon.setColorFilter(palette.onAccent, PorterDuff.Mode.SRC_IN);
            playButton.setContentDescription("取消缓冲");
        } else if (playing) {
            playIcon.setImageResource(R.drawable.ic_pause);
            playIcon.setColorFilter(palette.onAccent, PorterDuff.Mode.SRC_IN);
            playButton.setContentDescription("暂停");
        } else {
            playIcon.setImageResource(R.drawable.ic_play);
            playIcon.setColorFilter(palette.onAccent, PorterDuff.Mode.SRC_IN);
            playButton.setContentDescription("播放");
        }

        boolean hasTrack = track != null;
        boolean favorite = hasTrack && controller.favorites().isFavorite(track);
        favoriteButton.setImageResource(favorite ? R.drawable.ic_heart_filled : R.drawable.ic_heart);
        favoriteButton.setColorFilter(favorite ? palette.accent : palette.textSecondary, PorterDuff.Mode.SRC_IN);
        favoriteButton.setContentDescription(favorite ? "取消喜欢" : "添加到我喜欢的");
        favoriteButton.setEnabled(hasTrack);
        favoriteButton.setAlpha(hasTrack ? 1f : 0.4f);
        nextButton.setEnabled(hasTrack);
        nextButton.setAlpha(hasTrack ? 1f : 0.4f);
        updateProgress();
    }

    public void updateProgress() {
        PlaybackService playback = controller.playback();
        Track track = playback.getCurrentTrack();
        if (track == null) {
            progressBar.setProgress(0);
            return;
        }
        double duration = playback.getDurationSeconds() > 0
                ? playback.getDurationSeconds() : track.getDurationSeconds();
        if (duration <= 0) {
            progressBar.setProgress(0);
            return;
        }
        double fraction = Math.max(0, Math.min(1, playback.getCurrentSeconds() / duration));
        progressBar.setProgress((int) Math.round(fraction * 1000));
    }
}
