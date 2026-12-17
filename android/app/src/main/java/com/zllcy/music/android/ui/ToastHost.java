package com.zllcy.music.android.ui;

import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.zllcy.music.android.R;
import com.zllcy.music.android.ThemePalette;
import com.zllcy.music.android.AppExecutors;

/** 紧凑的单行提示条，带类型图标并在 3.2 秒后自动淡出。 */
public final class ToastHost {

    public enum Type { INFO, SUCCESS, ERROR }

    private final FrameLayout root;
    private final ThemePalette palette;
    private final LinearLayout toast;
    private final ImageView icon;
    private final TextView text;
    private final Handler handler = AppExecutors.mainHandler();
    private final Runnable hideTask = this::hide;
    private final float maxWidth;

    public ToastHost(FrameLayout root, ThemePalette palette) {
        this.root = root;
        this.palette = palette;
        maxWidth = root.getResources().getDisplayMetrics().widthPixels - Ui.dp(root.getContext(), 32);

        toast = new LinearLayout(root.getContext());
        toast.setOrientation(LinearLayout.HORIZONTAL);
        toast.setGravity(Gravity.CENTER_VERTICAL);
        int padH = Ui.dp(root.getContext(), 14);
        int padV = Ui.dp(root.getContext(), 10);
        toast.setPadding(padH, padV, padH, padV);
        toast.setBackground(Ui.roundedStroke(root.getContext(), palette.elevated, 14, 1, palette.borderStrong));
        toast.setElevation(Ui.dp(root.getContext(), 10));
        toast.setClickable(true);
        toast.setOnClickListener(v -> hide());
        toast.setVisibility(View.INVISIBLE);
        toast.setAlpha(0f);

        icon = Ui.icon(root.getContext(), R.drawable.ic_check, 16, palette.accentText);
        toast.addView(icon);
        text = Ui.text(root.getContext(), "", 12.5f, palette.textPrimary);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setMaxWidth((int) maxWidth - padH * 2 - Ui.dp(root.getContext(), 16) - Ui.dp(root.getContext(), 8));
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        textParams.setMargins(Ui.dp(root.getContext(), 8), 0, 0, 0);
        toast.addView(text, textParams);

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        params.bottomMargin = Ui.dp(root.getContext(), 104);
        root.addView(toast, params);
    }

    public void show(String message, Type type) {
        if (message == null || message.isEmpty()) {
            return;
        }
        handler.removeCallbacks(hideTask);
        int iconRes;
        int tint;
        if (type == Type.SUCCESS) {
            iconRes = R.drawable.ic_check;
            tint = palette.success;
        } else if (type == Type.ERROR) {
            iconRes = R.drawable.ic_warning;
            tint = palette.danger;
        } else {
            iconRes = R.drawable.ic_clock;
            tint = palette.accentText;
        }
        icon.setImageResource(iconRes);
        icon.setColorFilter(tint, android.graphics.PorterDuff.Mode.SRC_IN);
        text.setText(message);
        toast.setVisibility(View.VISIBLE);
        toast.animate().cancel();
        toast.setTranslationY(Ui.dp(root.getContext(), 10));
        toast.setAlpha(0f);
        toast.animate().alpha(1f).translationY(0f).setDuration(180).start();
        handler.postDelayed(hideTask, 3200);
    }

    private void hide() {
        handler.removeCallbacks(hideTask);
        if (toast.getVisibility() != View.VISIBLE) {
            return;
        }
        toast.animate().cancel();
        toast.animate().alpha(0f).translationY(Ui.dp(root.getContext(), 8)).
                setDuration(180).withEndAction(() -> toast.setVisibility(View.INVISIBLE)).start();
    }

    public void setBottomMargin(int marginPx) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) toast.getLayoutParams();
        if (params.bottomMargin != marginPx) {
            params.bottomMargin = marginPx;
            toast.setLayoutParams(params);
        }
    }
}
