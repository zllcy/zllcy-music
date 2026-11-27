package com.zllcy.music.config;

import java.nio.file.Files;
import java.nio.file.Path;

/** 应用的所有本地数据都集中在一个目录下，开发或测试时可通过系统属性覆盖。 */
public final class AppPaths {

    private static final String HOME_PROPERTY = "zllcy.home";

    private AppPaths() {
    }

    public static Path home() {
        String override = System.getProperty(HOME_PROPERTY);
        if (override != null && !override.isBlank()) {
            return Path.of(override).toAbsolutePath().normalize();
        }
        return Path.of(System.getProperty("user.home"), ".zllcy-music");
    }

    public static Path configFile() {
        return home().resolve("config.json");
    }

    public static Path libraryCacheFile() {
        return home().resolve("library-cache.json");
    }

    public static Path coversDirectory() {
        return home().resolve("covers");
    }

    /** FLAC 曲目解码后的 WAV 缓存；应用关闭后可安全删除。 */
    public static Path flacCacheDirectory() {
        return home().resolve("flac-cache");
    }

    public static void ensureDirectories() throws java.io.IOException {
        Files.createDirectories(home());
        Files.createDirectories(coversDirectory());
        Files.createDirectories(flacCacheDirectory());
    }
}
