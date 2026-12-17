package com.zllcy.music.android.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.zllcy.music.android.R;
import com.zllcy.music.android.ThemePalette;
import com.zllcy.music.model.LyricLine;
import com.zllcy.music.model.Lyrics;
import com.zllcy.music.util.TextUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * 随播放进度滚动的歌词列表。当前行始终居中；手动滑动浏览时会短暂暂停自动跟随，
 * 约 3.5 秒后恢复。同步歌词支持点击跳转到对应时间。
 */
public final class LyricsView extends FrameLayout {

    private static final long RESUME_FOLLOW_DELAY_MS = 3500L;
    private static final long SCROLL_ANIMATION_MS = 260L;

    private final ThemePalette palette;
    private final ScrollView scrollView;
    private final LinearLayout linesBox;
    private final LinearLayout emptyBox;
    private final TextView emptyTitle;
    private final TextView emptyDesc;
    private final List<TextView> lineViews = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DoubleConsumer onSeek;
    private final Typeface boldTypeface = Typeface.create("sans-serif", Typeface.BOLD);
    private final Typeface normalTypeface = Typeface.create("sans-serif", Typeface.NORMAL);

    private Lyrics lyrics = Lyrics.EMPTY;
    private int activeIndex = -1;
    private boolean showingLyrics;
    private boolean autoFollowSuspended;
    private boolean programmaticScroll;
    private boolean disposed;
    private int lastVerticalPadding = -1;
    private ValueAnimator scrollAnimator;

    private final Runnable resumeFollowTask = () -> {
        autoFollowSuspended = false;
        if (showingLyrics && activeIndex >= 0) {
            scrollToActive(true);
        }
    };

    public LyricsView(Context context, ThemePalette palette, DoubleConsumer onSeek) {
        super(context);
        this.palette = palette;
        this.onSeek = onSeek;

        scrollView = new ScrollView(context);
        scrollView.setFillViewport(false);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setOverScrollMode(ScrollView.OVER_SCROLL_NEVER);
        scrollView.setVisibility(INVISIBLE);
        addView(scrollView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        linesBox = new LinearLayout(context);
        linesBox.setOrientation(LinearLayout.VERTICAL);
        linesBox.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        int padH = Ui.dp(context, 8);
        linesBox.setPadding(padH, Ui.dp(context, 12), padH, Ui.dp(context, 12));
        ScrollView.LayoutParams linesParams = new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT);
        scrollView.addView(linesBox, linesParams);

        scrollView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            if (showingLyrics && !programmaticScroll && scrollY != oldScrollY) {
                suspendAutoFollow();
            }
        });
        emptyBox = new LinearLayout(context);
        emptyBox.setOrientation(LinearLayout.VERTICAL);
        emptyBox.setGravity(Gravity.CENTER);
        emptyBox.setClickable(false);
        emptyBox.setFocusable(false);

        FrameLayout iconCircle = new FrameLayout(context);
        iconCircle.setBackground(Ui.circle(context, palette.accentSoft));
        int circlePx = Ui.dp(context, 52);
        ImageView icon = Ui.icon(context, R.drawable.ic_lyrics, 24, palette.accentText);
        iconCircle.addView(icon, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        LinearLayout.LayoutParams circleParams = new LinearLayout.LayoutParams(circlePx, circlePx);
        circleParams.gravity = Gravity.CENTER_HORIZONTAL;
        emptyBox.addView(iconCircle, circleParams);

        emptyTitle = Ui.text(context, "", 15f, palette.textPrimary, true);
        emptyTitle.setGravity(Gravity.CENTER);
        emptyTitle.setMaxWidth(Ui.dp(context, 260));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleParams.gravity = Gravity.CENTER_HORIZONTAL;
        titleParams.topMargin = Ui.dp(context, 14);
        emptyBox.addView(emptyTitle, titleParams);

        emptyDesc = Ui.text(context, "", 12.5f, palette.textTertiary);
        emptyDesc.setGravity(Gravity.CENTER);
        emptyDesc.setMaxWidth(Ui.dp(context, 250));
        LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        descParams.gravity = Gravity.CENTER_HORIZONTAL;
        descParams.topMargin = Ui.dp(context, 6);
        emptyBox.addView(emptyDesc, descParams);

        FrameLayout.LayoutParams emptyParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        emptyParams.gravity = Gravity.CENTER;
        addView(emptyBox, emptyParams);

        addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int height = bottom - top;
            if (height > 0 && height != oldBottom - oldTop) {
                updateVerticalPadding(height);
                handler.post(() -> {
                    if (!disposed) {
                        scrollToActive(false);
                    }
                });
            }
        });

        showMessage("还没有播放音乐", "歌词会在这里随音乐同步滚动");
    }

    private void updateVerticalPadding(int viewportHeight) {
        int verticalPad = Math.max(Ui.dp(getContext(), 10), viewportHeight / 2 - Ui.dp(getContext(), 20));
        if (verticalPad == lastVerticalPadding) {
            return;
        }
        lastVerticalPadding = verticalPad;
        int padH = Ui.dp(getContext(), 8);
        linesBox.setPadding(padH, verticalPad, padH, verticalPad);
    }

    private void suspendAutoFollow() {
        if (!showingLyrics || autoFollowSuspended) {
            return;
        }
        autoFollowSuspended = true;
        cancelScrollAnimation();
        handler.removeCallbacks(resumeFollowTask);
        handler.postDelayed(resumeFollowTask, RESUME_FOLLOW_DELAY_MS);
    }

    public void showMessage(String title, String description) {
        lyrics = Lyrics.EMPTY;
        showingLyrics = false;
        activeIndex = -1;
        autoFollowSuspended = false;
        cancelScrollAnimation();
        handler.removeCallbacks(resumeFollowTask);
        clearLines();
        emptyTitle.setText(title == null ? "" : title);
        boolean hasDesc = !TextUtils.isBlank(description);
        emptyDesc.setText(hasDesc ? description : "");
        emptyDesc.setVisibility(hasDesc ? VISIBLE : GONE);
        emptyBox.setVisibility(VISIBLE);
        scrollView.setVisibility(INVISIBLE);
        scrollView.scrollTo(0, 0);
    }

    public void setLyrics(Lyrics parsedLyrics) {
        lyrics = parsedLyrics == null ? Lyrics.EMPTY : parsedLyrics;
        activeIndex = -1;
        autoFollowSuspended = false;
        cancelScrollAnimation();
        handler.removeCallbacks(resumeFollowTask);
        clearLines();
        if (lyrics.isEmpty()) {
            showMessage("暂无歌词", "将同名 .lrc 文件放在歌曲旁边即可显示歌词");
            return;
        }
        showingLyrics = true;
        emptyBox.setVisibility(GONE);
        scrollView.setVisibility(VISIBLE);
        programmaticScroll = true;
        scrollView.scrollTo(0, 0);
        programmaticScroll = false;

        Context context = getContext();
        int horizontalPad = Ui.dp(context, 6);
        for (LyricLine line : lyrics.lines()) {
            TextView view = new TextView(context);
            view.setText(line.text());
            view.setGravity(Gravity.CENTER);
            view.setIncludeFontPadding(false);
            view.setLineSpacing(Ui.dp(context, 2), 1f);
            view.setPadding(horizontalPad, Ui.dp(context, 8), horizontalPad, Ui.dp(context, 8));
            view.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            if (lyrics.synced()) {
                view.setClickable(true);
                view.setFocusable(true);
                view.setBackground(Ui.rippleRound(context, 0x00000000, 10, palette.ripple));
                view.setOnClickListener(v -> {
                    autoFollowSuspended = false;
                    handler.removeCallbacks(resumeFollowTask);
                    if (onSeek != null) {
                        onSeek.accept(line.timeMillis() / 1000.0);
                    }
                });
                applySyncedLineStyle(view, 1, -1);
            } else {
                view.setTypeface(normalTypeface);
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                view.setTextColor(palette.textSecondary);
            }
            lineViews.add(view);
            linesBox.addView(view);
        }
        handler.post(() -> {
            if (!disposed) {
                scrollToActive(false);
            }
        });
    }

    private void applySyncedLineStyle(TextView view, int index, int active) {
        if (index == active) {
            view.setTypeface(boldTypeface);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            view.setTextColor(palette.textPrimary);
        } else if (active >= 0 && index < active) {
            view.setTypeface(normalTypeface);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
            view.setTextColor(palette.textTertiary);
        } else {
            view.setTypeface(normalTypeface);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
            view.setTextColor(palette.textSecondary);
        }
    }

    public void setPosition(double seconds) {
        if (!showingLyrics || !lyrics.synced() || lineViews.isEmpty()) {
            return;
        }
        int next = lyrics.activeIndex(seconds);
        if (next == activeIndex) {
            return;
        }
        activeIndex = next;
        for (int i = 0; i < lineViews.size(); i++) {
            applySyncedLineStyle(lineViews.get(i), i, next);
        }
        if (next >= 0) {
            scrollToActive(true);
        }
    }

    public int getActiveIndex() {
        return activeIndex;
    }

    private void clearLines() {
        for (TextView view : lineViews) {
            view.setOnClickListener(null);
        }
        lineViews.clear();
        linesBox.removeAllViews();
    }

    private void cancelScrollAnimation() {
        if (scrollAnimator != null) {
            ValueAnimator animator = scrollAnimator;
            scrollAnimator = null;
            animator.cancel();
        }
        programmaticScroll = false;
    }

    private void scrollToActive(boolean animate) {
        if (disposed || !showingLyrics || autoFollowSuspended
                || activeIndex < 0 || activeIndex >= lineViews.size()) {
            return;
        }
        if (scrollView.getVisibility() != VISIBLE) {
            return;
        }
        int viewportHeight = scrollView.getHeight();
        if (viewportHeight <= 0) {
            return;
        }
        int contentHeight = linesBox.getHeight();
        if (contentHeight <= viewportHeight + 2) {
            return;
        }
        TextView active = lineViews.get(activeIndex);
        if (active.getHeight() <= 0) {
            handler.post(() -> {
                if (!disposed) {
                    scrollToActive(animate);
                }
            });
            return;
        }
        double lineCenter = active.getTop() + active.getHeight() / 2.0;
        double targetY = lineCenter - viewportHeight / 2.0;
        int maxScroll = Math.max(0, contentHeight - viewportHeight);
        int target = (int) Math.max(0, Math.min(maxScroll, Math.round(targetY)));

        cancelScrollAnimation();
        if (!animate) {
            programmaticScroll = true;
            scrollView.scrollTo(0, target);
            programmaticScroll = false;
            return;
        }
        final int startY = scrollView.getScrollY();
        if (startY == target) {
            return;
        }
        ValueAnimator animator = ValueAnimator.ofInt(startY, target);
        animator.setDuration(SCROLL_ANIMATION_MS);
        animator.setInterpolator(new DecelerateInterpolator());
        programmaticScroll = true;
        animator.addUpdateListener(animation -> {
            programmaticScroll = true;
            scrollView.scrollTo(0, (Integer) animation.getAnimatedValue());
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                programmaticScroll = false;
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                programmaticScroll = false;
            }
        });
        scrollAnimator = animator;
        animator.start();
    }

    public void dispose() {
        disposed = true;
        cancelScrollAnimation();
        handler.removeCallbacksAndMessages(null);
        clearLines();
    }
}
