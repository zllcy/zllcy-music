package com.zllcy.music.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 简洁、可读的配置对象，持久化到 {@code ~/.zllcy-music/config.json}。
 * 后续增加远程音源时，可在这里追加独立配置块，无需改动播放器。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AppConfig {

    private String libraryDirectory = "";
    private String theme = "dark";
    private double volume = 0.75;
    private boolean shuffle;
    private String repeatMode = "OFF";
    private long lastScanAt;

    public String getLibraryDirectory() {
        return libraryDirectory;
    }

    public void setLibraryDirectory(String libraryDirectory) {
        this.libraryDirectory = libraryDirectory == null ? "" : libraryDirectory;
    }

    public String getTheme() {
        return theme;
    }

    public void setTheme(String theme) {
        this.theme = theme;
    }

    public double getVolume() {
        return volume;
    }

    public void setVolume(double volume) {
        this.volume = Math.max(0, Math.min(1, volume));
    }

    public boolean isShuffle() {
        return shuffle;
    }

    public void setShuffle(boolean shuffle) {
        this.shuffle = shuffle;
    }

    public String getRepeatMode() {
        return repeatMode;
    }

    public void setRepeatMode(String repeatMode) {
        this.repeatMode = repeatMode;
    }

    public long getLastScanAt() {
        return lastScanAt;
    }

    public void setLastScanAt(long lastScanAt) {
        this.lastScanAt = lastScanAt;
    }
}
