package com.zllcy.music.config;

import com.zllcy.music.util.TextUtils;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 简洁、可读的配置对象，持久化到 {@code ~/.zllcy-music/config.json}。
 * 后续增加远程音源时，可在这里追加独立配置块，无需改动播放器。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AppConfig {

    /** 定时扫描周期的上限，避免误输入过大的值。 */
    public static final int MAX_SCAN_INTERVAL_MINUTES = 365 * 24 * 60;

    private String sourceType = "LOCAL";
    private String libraryDirectory = "";
    private String webdavUrl = "";
    private String webdavUsername = "";
    private String webdavPassword = "";
    private String webdavRoot = "";
    private String theme = "dark";
    private double volume = 0.75;
    private String playbackMode = "SHUFFLE";
    private long lastScanAt;
    private long webdavLastScanAt;
    /** 自动扫描周期，单位分钟；0 表示关闭定时扫描。 */
    private int scanIntervalMinutes;
    private List<String> favoriteLocations = new ArrayList<>();

    public String getSourceType() {
        return sourceType;
    }

    public void setSourceType(String sourceType) {
        this.sourceType = sourceType == null || TextUtils.isBlank(sourceType) ? "LOCAL" : sourceType;
    }

    public String getLibraryDirectory() {
        return libraryDirectory;
    }

    public void setLibraryDirectory(String libraryDirectory) {
        this.libraryDirectory = libraryDirectory == null ? "" : libraryDirectory;
    }

    public String getWebdavUrl() {
        return webdavUrl;
    }

    public void setWebdavUrl(String webdavUrl) {
        this.webdavUrl = webdavUrl == null ? "" : webdavUrl;
    }

    public String getWebdavUsername() {
        return webdavUsername;
    }

    public void setWebdavUsername(String webdavUsername) {
        this.webdavUsername = webdavUsername == null ? "" : webdavUsername;
    }

    public String getWebdavPassword() {
        return webdavPassword;
    }

    public void setWebdavPassword(String webdavPassword) {
        this.webdavPassword = webdavPassword == null ? "" : webdavPassword;
    }

    public String getWebdavRoot() {
        return webdavRoot;
    }

    public void setWebdavRoot(String webdavRoot) {
        this.webdavRoot = webdavRoot == null ? "" : webdavRoot;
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

    public String getPlaybackMode() {
        return playbackMode;
    }

    public void setPlaybackMode(String playbackMode) {
        this.playbackMode = playbackMode == null || TextUtils.isBlank(playbackMode)
                ? "SHUFFLE"
                : playbackMode;
    }

    public long getLastScanAt() {
        return lastScanAt;
    }

    public void setLastScanAt(long lastScanAt) {
        this.lastScanAt = lastScanAt;
    }

    public long getWebdavLastScanAt() {
        return webdavLastScanAt;
    }

    public void setWebdavLastScanAt(long webdavLastScanAt) {
        this.webdavLastScanAt = webdavLastScanAt;
    }

    public int getScanIntervalMinutes() {
        return scanIntervalMinutes;
    }

    public void setScanIntervalMinutes(int scanIntervalMinutes) {
        this.scanIntervalMinutes = Math.max(0, Math.min(MAX_SCAN_INTERVAL_MINUTES, scanIntervalMinutes));
    }

    public List<String> getFavoriteLocations() {
        return favoriteLocations == null ? List.of() : favoriteLocations;
    }

    public void setFavoriteLocations(List<String> favoriteLocations) {
        this.favoriteLocations = favoriteLocations == null
                ? new ArrayList<>()
                : new ArrayList<>(favoriteLocations);
    }
}
