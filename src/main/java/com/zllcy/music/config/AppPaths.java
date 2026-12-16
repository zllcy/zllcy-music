package com.zllcy.music.config;

import java.io.IOException;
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

    /** WebDAV 资料库缓存，与本地缓存分开保存，避免切换来源时互相覆盖。 */
    public static Path webdavCacheFile() {
        return home().resolve("webdav-cache.json");
    }

    /** 从 WebDAV 下载的 LRC 歌词，供歌词解析和占位列表复用。 */
    public static Path remoteLyricsDirectory() {
        return home().resolve("remote-lyrics");
    }

    /** 从 WebDAV 下载的文件夹封面。 */
    public static Path remoteCoversDirectory() {
        return home().resolve("remote-covers");
    }

    /** 远程音频的按需缓存；首次播放后再次播放同一首歌无需重新下载。 */
    public static Path audioCacheDirectory() {
        return home().resolve("audio-cache");
    }

    /** 自动更新的下载包与解压暂存目录，安装成功后会被清理。 */
    public static Path updatesDirectory() {
        return home().resolve("updates");
    }

    public static void ensureDirectories() throws IOException {
        Files.createDirectories(home());
        Files.createDirectories(coversDirectory());
        Files.createDirectories(remoteLyricsDirectory());
        Files.createDirectories(remoteCoversDirectory());
        Files.createDirectories(audioCacheDirectory());
    }
}
