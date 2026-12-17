package com.zllcy.music.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * 应用数据目录布局。核心层不关心数据目录位于哪里：
 * 桌面端注入 {@code ~/.zllcy-music}，Android 端注入应用私有文件目录。
 */
public final class AppDataPaths {

    private final Path home;

    public AppDataPaths(Path home) {
        this.home = Objects.requireNonNull(home, "home").toAbsolutePath().normalize();
    }

    public Path home() {
        return home;
    }

    public Path configFile() {
        return home.resolve("config.json");
    }

    public Path libraryCacheFile() {
        return home.resolve("library-cache.json");
    }

    public Path coversDirectory() {
        return home.resolve("covers");
    }

    /** WebDAV 资料库缓存，与本地缓存分开保存，避免切换来源时互相覆盖。 */
    public Path webdavCacheFile() {
        return home.resolve("webdav-cache.json");
    }

    /** 从 WebDAV 下载的 LRC 歌词，供歌词解析和占位列表复用。 */
    public Path remoteLyricsDirectory() {
        return home.resolve("remote-lyrics");
    }

    /** 从 WebDAV 下载的文件夹封面。 */
    public Path remoteCoversDirectory() {
        return home.resolve("remote-covers");
    }

    /** 远程音频的按需缓存；首次播放后再次播放同一首歌无需重新下载。 */
    public Path audioCacheDirectory() {
        return home.resolve("audio-cache");
    }

    /** 自动更新的下载包与解压暂存目录，安装成功后会被清理。 */
    public Path updatesDirectory() {
        return home.resolve("updates");
    }

    public void ensureDirectories() throws IOException {
        Files.createDirectories(home);
        Files.createDirectories(coversDirectory());
        Files.createDirectories(remoteLyricsDirectory());
        Files.createDirectories(remoteCoversDirectory());
        Files.createDirectories(audioCacheDirectory());
    }
}
