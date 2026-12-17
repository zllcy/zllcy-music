package com.zllcy.music.android.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.zllcy.music.android.ThemePalette;

/** 轻量界面构建工具：圆角背景、图标、按钮与文本样式。 */
public final class Ui {

    private Ui() {
    }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(Context context, int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(context, radiusDp));
        drawable.setColor(color);
        return drawable;
    }

    public static GradientDrawable roundedStroke(Context context, int color, float radiusDp,
                                                 float strokeDp, int strokeColor) {
        GradientDrawable drawable = rounded(context, color, radiusDp);
        drawable.setStroke(Math.max(1, dp(context, strokeDp)), strokeColor);
        return drawable;
    }

    public static GradientDrawable circle(Context context, int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(color);
        return drawable;
    }

    public static Drawable rippleRound(Context context, int color, float radiusDp, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), rounded(context, color, radiusDp), null);
    }

    public static Drawable rippleRoundStroke(Context context, int color, float radiusDp,
                                             float strokeDp, int strokeColor, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                roundedStroke(context, color, radiusDp, strokeDp, strokeColor), null);
    }

    public static Drawable rippleCircle(int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), null,
                new ShapeDrawable(new OvalShape()));
    }

    public static ImageView icon(Context context, int resId, float sizeDp, int tint) {
        ImageView view = new ImageView(context);
        view.setImageResource(resId);
        view.setColorFilter(tint, android.graphics.PorterDuff.Mode.SRC_IN);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int px = dp(context, sizeDp);
        view.setLayoutParams(new ViewGroup.LayoutParams(px, px));
        return view;
    }

    /** 供 Button / TextView 复合图标使用的小尺寸着色图标。 */
    public static Drawable compoundIcon(Context context, int resId, float sizeDp, int tint) {
        Drawable base = context.getDrawable(resId).mutate();
        base.setTint(tint);
        LayerDrawable layer = new LayerDrawable(new Drawable[]{base});
        int px = dp(context, sizeDp);
        layer.setLayerWidth(0, px);
        layer.setLayerHeight(0, px);
        return layer;
    }

    public static ImageView iconButton(Context context, int resId, float iconDp, float boxDp,
                                       int tint, int rippleColor) {
        ImageView view = icon(context, resId, iconDp, tint);
        int box = dp(context, boxDp);
        int pad = Math.max(0, (box - dp(context, iconDp)) / 2);
        view.setPadding(pad, pad, pad, pad);
        view.setLayoutParams(new ViewGroup.LayoutParams(box, box));
        view.setBackground(rippleCircle(rippleColor));
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    public static TextView text(Context context, CharSequence value, float sizeSp, int color) {
        return text(context, value, sizeSp, color, false);
    }

    public static TextView text(Context context, CharSequence value, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        if (bold) {
            view.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        }
        return view;
    }

    public static TextView medium(Context context, CharSequence value, float sizeSp, int color) {
        TextView view = text(context, value, sizeSp, color);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    public static Button button(Context context, String text, int bgColor, int textColor, int rippleColor) {
        Button button = new Button(context);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTextColor(textColor);
        button.setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setBackground(rippleRound(context, bgColor, 10, rippleColor));
        button.setStateListAnimator(null);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setIncludeFontPadding(false);
        return button;
    }

    public static Button primaryButton(Context context, String text, ThemePalette palette) {
        Button button = button(context, text, palette.accent, palette.onAccent, 0x40FFFFFF);
        return button;
    }

    public static Button secondaryButton(Context context, String text, ThemePalette palette) {
        Button button = button(context, text, palette.elevated, palette.textPrimary, palette.ripple);
        button.setBackground(rippleRoundStroke(context, palette.elevated, 10, 1, palette.border, palette.ripple));
        return button;
    }

    public static Button ghostButton(Context context, String text, ThemePalette palette) {
        return button(context, text, 0x00000000, palette.accentText, palette.ripple);
    }

    public static void setButtonIcon(Button button, int iconRes, float iconDp, int iconColor) {
        Context context = button.getContext();
        if (iconRes == 0) {
            button.setCompoundDrawablesRelative(null, null, null, null);
            button.setCompoundDrawablePadding(0);
            return;
        }
        button.setCompoundDrawablesRelative(compoundIcon(context, iconRes, iconDp, iconColor), null, null, null);
        String text = button.getText() == null ? "" : button.getText().toString();
        button.setCompoundDrawablePadding(text.isEmpty() ? 0 : dp(context, 6));
    }

    public static void setButtonEnabled(Button button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.45f);
    }

    public static Button chip(Context context, String text, ThemePalette palette) {
        Button button = button(context, text, palette.fieldBg, palette.textSecondary, palette.ripple);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        button.setPadding(dp(context, 12), dp(context, 7), dp(context, 12), dp(context, 7));
        return button;
    }

    public static void setChip(Button button, int iconRes, String text, boolean selected, ThemePalette palette) {
        Context context = button.getContext();
        button.setText(text);
        button.setBackground(rippleRound(context, selected ? palette.accentSoft : palette.fieldBg, 999, palette.ripple));
        button.setTextColor(selected ? palette.accentText : palette.textSecondary);
        button.setTypeface(Typeface.create("sans-serif-medium", selected ? Typeface.BOLD : Typeface.NORMAL));
        int color = selected ? palette.accentText : palette.textSecondary;
        if (iconRes == 0) {
            button.setCompoundDrawablesRelative(null, null, null, null);
            button.setCompoundDrawablePadding(0);
        } else {
            button.setCompoundDrawablesRelative(compoundIcon(context, iconRes, 14, color), null, null, null);
            button.setCompoundDrawablePadding(text == null || text.isEmpty() ? 0 : dp(context, 5));
        }
    }

    public static View divider(Context context, ThemePalette palette) {
        View view = new View(context);
        view.setBackgroundColor(palette.border);
        view.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(context, 0.5f))));
        return view;
    }

    public static LinearLayout.LayoutParams lp(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    public static LinearLayout.LayoutParams lpWeight(int width, int height, float weight) {
        return new LinearLayout.LayoutParams(width, height, weight);
    }

    public static LinearLayout.LayoutParams lpMargins(int width, int height, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(left, top, right, bottom);
        return params;
    }

    public static View spacer(Context context, float widthDp) {
        View view = new View(context);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(context, widthDp), 1));
        return view;
    }

    public static View flexibleSpace(Context context) {
        View view = new View(context);
        view.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return view;
    }
}
