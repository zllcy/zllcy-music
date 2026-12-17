package com.zllcy.music.android;

/** 外观偏好：与桌面端 config.json 中的 theme 字段保持一致。 */
public enum ThemePreference {
    LIGHT("light", "浅色"),
    DARK("dark", "深色"),
    SYSTEM("system", "跟随系统");

    private final String key;
    private final String label;

    ThemePreference(String key, String label) {
        this.key = key;
        this.label = label;
    }

    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    public static ThemePreference fromConfig(String value) {
        if (value != null) {
            String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
            for (ThemePreference preference : values()) {
                if (preference.key.equals(normalized)) {
                    return preference;
                }
            }
        }
        return DARK;
    }
}
