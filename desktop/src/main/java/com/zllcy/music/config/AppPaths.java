package com.zllcy.music.config;

import java.io.IOException;
import java.nio.file.Path;

/** 桌面端数据目录：默认位于用户目录下，开发或测试时可通过系统属性 {@code zllcy.home} 覆盖。 */
public final class AppPaths {

    private static final String HOME_PROPERTY = "zllcy.home";

    private AppPaths() {
    }

    public static Path home() {
        String override = System.getProperty(HOME_PROPERTY);
        if (override != null && !override.isBlank()) {
            return Path.of(override).toAbsolutePath().normalize();
        }
        return new AppDataPaths(Path.of(System.getProperty("user.home"), ".zllcy-music")).home();
    }

    public static AppDataPaths data() {
        return new AppDataPaths(home());
    }

    public static Path configFile() {
        return data().configFile();
    }

    public static Path libraryCacheFile() {
        return data().libraryCacheFile();
    }

    public static Path coversDirectory() {
        return data().coversDirectory();
    }

    public static Path webdavCacheFile() {
        return data().webdavCacheFile();
    }

    public static Path remoteLyricsDirectory() {
        return data().remoteLyricsDirectory();
    }

    public static Path remoteCoversDirectory() {
        return data().remoteCoversDirectory();
    }

    public static Path audioCacheDirectory() {
        return data().audioCacheDirectory();
    }

    public static Path updatesDirectory() {
        return data().updatesDirectory();
    }

    public static void ensureDirectories() throws IOException {
        data().ensureDirectories();
    }
}
