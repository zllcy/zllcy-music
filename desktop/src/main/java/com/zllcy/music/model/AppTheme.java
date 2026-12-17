package com.zllcy.music.model;

import java.util.Locale;

public enum AppTheme {
    DARK("深色", "dark"),
    LIGHT("浅色", "light"),
    SYSTEM("跟随系统", "system");

    private final String displayName;
    private final String cssClass;

    AppTheme(String displayName, String cssClass) {
        this.displayName = displayName;
        this.cssClass = cssClass;
    }

    public String displayName() {
        return displayName;
    }

    public String cssClass() {
        return cssClass;
    }

    public static AppTheme fromConfig(String value) {
        if (value == null || value.isBlank()) {
            return DARK;
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "light" -> LIGHT;
            case "system" -> SYSTEM;
            default -> DARK;
        };
    }
}
