package com.zllcy.music.android;

import android.content.res.Configuration;
import android.graphics.Color;

/** 与桌面端 app.css 对齐的浅色 / 深色配色。 */
public final class ThemePalette {

    public final boolean dark;
    public final int windowBg;
    public final int sidebarBg;
    public final int contentBg;
    public final int nowPlayingBg;
    public final int playerBg;
    public final int elevated;
    public final int elevatedSoft;
    public final int fieldBg;
    public final int border;
    public final int borderStrong;
    public final int textPrimary;
    public final int textSecondary;
    public final int textTertiary;
    public final int accent;
    public final int accentHover;
    public final int accentSoft;
    public final int accentText;
    public final int onAccent;
    public final int success;
    public final int successSoft;
    public final int warning;
    public final int warningSoft;
    public final int danger;
    public final int dangerSoft;
    public final int scrim;
    public final int track;
    public final int ripple;
    public final int listRowPlaying;

    private ThemePalette(boolean dark,
                         int windowBg, int sidebarBg, int contentBg, int nowPlayingBg, int playerBg,
                         int elevated, int elevatedSoft, int fieldBg,
                         int border, int borderStrong,
                         int textPrimary, int textSecondary, int textTertiary,
                         int accent, int accentHover, int accentSoft, int accentText, int onAccent,
                         int success, int successSoft, int warning, int warningSoft,
                         int danger, int dangerSoft, int scrim, int track, int ripple, int listRowPlaying) {
        this.dark = dark;
        this.windowBg = windowBg;
        this.sidebarBg = sidebarBg;
        this.contentBg = contentBg;
        this.nowPlayingBg = nowPlayingBg;
        this.playerBg = playerBg;
        this.elevated = elevated;
        this.elevatedSoft = elevatedSoft;
        this.fieldBg = fieldBg;
        this.border = border;
        this.borderStrong = borderStrong;
        this.textPrimary = textPrimary;
        this.textSecondary = textSecondary;
        this.textTertiary = textTertiary;
        this.accent = accent;
        this.accentHover = accentHover;
        this.accentSoft = accentSoft;
        this.accentText = accentText;
        this.onAccent = onAccent;
        this.success = success;
        this.successSoft = successSoft;
        this.warning = warning;
        this.warningSoft = warningSoft;
        this.danger = danger;
        this.dangerSoft = dangerSoft;
        this.scrim = scrim;
        this.track = track;
        this.ripple = ripple;
        this.listRowPlaying = listRowPlaying;
    }

    private static final ThemePalette DARK = new ThemePalette(
            true,
            0xFF161319, 0xFF131117, 0xFF1B181F, 0xFF18151C, 0xFF211D27,
            0xFF24202B, 0xFF201C25, 0xFF2A2531,
            0x14FFFFFF, 0x1FFFFFFF,
            0xFFF7F3F9, 0xFFB9B0C3, 0xFF857C90,
            0xFFF45B87, 0xFFFF7098, 0x29F45B87, 0xFFFF8CAC, 0xFFFFFFFF,
            0xFF5BD6A2, 0x245BD6A2, 0xFFF1B45A, 0x24F1B45A,
            0xFFFF6B7C, 0x24FF6B7C, 0x8F070509, 0x24FFFFFF, 0x33FFFFFF, 0x14F45B87
    );

    private static final ThemePalette LIGHT = new ThemePalette(
            false,
            0xFFF7F5F8, 0xFFF0EDF3, 0xFFFCFBFD, 0xFFF7F4F8, 0xFFFFFFFF,
            0xFFFFFFFF, 0xFFF4F1F6, 0xFFECE8EF,
            0x14231A2C, 0x26231A2C,
            0xFF211A28, 0xFF6E6479, 0xFF9A90A4,
            0xFFE23A6B, 0xFFF04A7B, 0x1AE23A6B, 0xFFC92A59, 0xFFFFFFFF,
            0xFF1E9E68, 0x1F1E9E68, 0xFFB77916, 0x1FB77916,
            0xFFD93B4F, 0x1FD93B4F, 0x471E1624, 0x1F453A50, 0x1F211A28, 0x14E23A6B
    );

    public static ThemePalette resolve(ThemePreference preference, boolean systemNight) {
        if (preference == ThemePreference.SYSTEM) {
            return systemNight ? DARK : LIGHT;
        }
        return preference == ThemePreference.LIGHT ? LIGHT : DARK;
    }

    public static boolean isSystemNight(Configuration configuration) {
        return configuration != null
                && (configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    public static ThemePalette dark() {
        return DARK;
    }

    public static ThemePalette light() {
        return LIGHT;
    }

    public static int alpha(int color, float factor) {
        int a = Math.round(Color.alpha(color) * Math.max(0, Math.min(1, factor)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((Math.max(0, Math.min(255, alpha))) << 24);
    }
}
