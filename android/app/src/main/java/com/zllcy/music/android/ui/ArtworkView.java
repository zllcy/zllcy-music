package com.zllcy.music.android.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.zllcy.music.android.R;
import com.zllcy.music.model.Track;

import java.util.Objects;

/** 圆角专辑封面，与桌面端一致：无封面时使用基于歌曲信息的确定性渐变与音符占位。 */
public final class ArtworkView extends FrameLayout {

    private final ImageView imageView;
    private final ImageView noteView;
    private final int radiusPx;
    private final float sizeDp;
    private final int bucket;
    private String displayedKey = "";

    public ArtworkView(Context context, float sizeDp, float radiusDp) {
        super(context);
        this.sizeDp = sizeDp;
        this.bucket = ArtworkLoader.bucketFor(sizeDp);
        this.radiusPx = Ui.dp(context, radiusDp);
        int sizePx = Ui.dp(context, sizeDp);
        setLayoutParams(new android.widget.LinearLayout.LayoutParams(sizePx, sizePx));
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });

        imageView = new ImageView(context);
        imageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imageView.setVisibility(INVISIBLE);
        addView(imageView, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        noteView = new ImageView(context);
        noteView.setImageResource(R.drawable.ic_note);
        noteView.setColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN);
        int notePx = Math.max(Ui.dp(context, 12), Math.round(sizePx * 0.29f));
        FrameLayout.LayoutParams noteParams = new FrameLayout.LayoutParams(notePx, notePx, Gravity.CENTER);
        addView(noteView, noteParams);
        applyPlaceholder(null);
    }

    public void setTrack(Track track) {
        String key = (track == null ? "idle" : track.getLocation())
                + "|" + (track == null ? "" : Objects.toString(track.getCoverPath(), ""))
                + "|" + (int) sizeDp;
        if (key.equals(displayedKey)) {
            return;
        }
        displayedKey = key;
        applyPlaceholder(track);
        if (track == null || track.getCoverPath() == null || track.getCoverPath().isEmpty()) {
            return;
        }
        String cacheKey = ArtworkLoader.keyFor(track.getCoverPath(), bucket);
        if (cacheKey == null) {
            return;
        }
        Bitmap cached = ArtworkLoader.peek(cacheKey);
        if (cached != null) {
            showBitmap(cached, false);
            return;
        }
        final String expectedKey = displayedKey;
        ArtworkLoader.loadAsync(cacheKey, track.getCoverPath(), bucket, bitmap -> {
            if (!expectedKey.equals(displayedKey)) {
                return;
            }
            if (bitmap == null) {
                showPlaceholderOnly();
            } else {
                showBitmap(bitmap, true);
            }
        });
    }

    private void applyPlaceholder(Track track) {
        showPlaceholderOnly();
        String title = track == null ? "ZLLCY MUSIC" : track.displayTitle();
        String artist = track == null ? "idle" : track.displayArtist();
        int hash = Objects.hash(title, artist);
        float hue = ((hash % 360) + 360) % 360;
        if (track == null) {
            hue = 272;
        }
        int first = Color.HSVToColor(new float[]{hue, 0.42f, track == null ? 0.30f : 0.56f});
        int second = Color.HSVToColor(new float[]{(hue + 38) % 360, 0.54f, track == null ? 0.20f : 0.31f});
        int third = Color.HSVToColor(new float[]{(hue + 72) % 360, 0.36f, track == null ? 0.24f : 0.39f});
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{first, second, third});
        gradient.setCornerRadius(radiusPx);
        setBackground(gradient);
        noteView.setAlpha(track == null ? 0.42f : 0.72f);
    }

    private void showPlaceholderOnly() {
        imageView.animate().cancel();
        imageView.setVisibility(INVISIBLE);
        imageView.setImageDrawable(null);
        noteView.setVisibility(VISIBLE);
    }

    private void showBitmap(Bitmap bitmap, boolean fade) {
        imageView.animate().cancel();
        imageView.setImageBitmap(bitmap);
        imageView.setVisibility(VISIBLE);
        noteView.setVisibility(INVISIBLE);
        if (fade) {
            imageView.setAlpha(0f);
            imageView.animate().alpha(1f).setDuration(190).start();
        } else {
            imageView.setAlpha(1f);
        }
    }
}
