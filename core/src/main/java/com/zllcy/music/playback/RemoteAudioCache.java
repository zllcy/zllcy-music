package com.zllcy.music.playback;

import com.zllcy.music.util.TextUtils;

import com.zllcy.music.model.Track;
import com.zllcy.music.util.HexUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 远程音频的本地缓存。文件名由远程地址哈希得到，后缀沿用歌曲格式；
 * 缓存上限按最后访问时间淘汰，避免长期播放后无限占用磁盘。
 *
 * <p>缓存目录由构造方注入，桌面端使用 {@code ~/.zllcy-music/audio-cache}，
 * Android 端使用应用私有缓存目录；同一实例会被扫描界面与远程播放后端共享。</p>
 */
public final class RemoteAudioCache {

    private static final long MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;

    private final Path cacheDirectory;

    public RemoteAudioCache(Path cacheDirectory) {
        this.cacheDirectory = Objects.requireNonNull(cacheDirectory, "cacheDirectory")
                .toAbsolutePath().normalize();
    }

    public record ClearResult(long freedBytes, long remainingBytes, int removedFiles, boolean keptCurrent) {
    }

    public Path directory() {
        return cacheDirectory;
    }

    public Path fileFor(Track track) {
        String extension = track.formatKey();
        if (TextUtils.isBlank(extension) || !extension.matches("[a-z0-9]{1,8}")) {
            extension = "audio";
        }
        String hash = sha256(track.getLocation()).substring(0, 40);
        return cacheDirectory.resolve(hash + "." + extension);
    }

    public long sizeBytes() {
        if (!Files.isDirectory(cacheDirectory)) {
            return 0;
        }
        long total = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(cacheDirectory)) {
            for (Path file : stream) {
                try {
                    if (Files.isRegularFile(file)) {
                        total += Files.size(file);
                    }
                } catch (IOException ignored) {
                    // 文件可能刚被播放线程删除，忽略即可。
                }
            }
        } catch (IOException ignored) {
            // 缓存目录不可读时按 0 显示。
        }
        return total;
    }

    /** 清理缓存目录中的音频文件；当前播放歌曲的缓存通过 keep 保留。 */
    public ClearResult clear(Path keep) {
        if (!Files.isDirectory(cacheDirectory)) {
            return new ClearResult(0, 0, 0, false);
        }
        Path keepPath = keep == null ? null : keep.toAbsolutePath().normalize();
        long freed = 0;
        long remaining = 0;
        int removed = 0;
        boolean kept = false;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(cacheDirectory)) {
            for (Path file : stream) {
                try {
                    if (!Files.isRegularFile(file)) {
                        continue;
                    }
                    long size = Files.size(file);
                    if (keepPath != null && file.toAbsolutePath().normalize().equals(keepPath)) {
                        remaining += size;
                        kept = true;
                        continue;
                    }
                    try {
                        if (Files.deleteIfExists(file)) {
                            freed += size;
                            removed++;
                        } else {
                            remaining += size;
                        }
                    } catch (IOException e) {
                        remaining += size;
                    }
                } catch (IOException ignored) {
                    // 忽略扫描期间消失的文件。
                }
            }
        } catch (IOException ignored) {
            // 目录不可读时返回已清理结果。
        }
        return new ClearResult(freed, remaining, removed, kept);
    }

    public boolean isUsable(Path file, Track track) {
        try {
            if (!Files.isRegularFile(file)) {
                return false;
            }
            return track.getFileSize() <= 0 || Files.size(file) == track.getFileSize();
        } catch (IOException e) {
            return false;
        }
    }

    public void touch(Path file) {
        try {
            Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException ignored) {
            // 访问时间只用于淘汰排序，失败不影响播放。
        }
    }

    public void trim(Path keep) {
        try {
            Files.createDirectories(cacheDirectory);
        } catch (IOException e) {
            return;
        }

        List<Path> files = new ArrayList<>();
        long total = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(cacheDirectory)) {
            for (Path file : stream) {
                if (!Files.isRegularFile(file) || file.getFileName().toString().endsWith(".part")) {
                    continue;
                }
                files.add(file);
                total += Files.size(file);
            }
        } catch (IOException e) {
            return;
        }
        if (total <= MAX_TOTAL_BYTES) {
            return;
        }

        files.sort(Comparator.comparingLong(RemoteAudioCache::lastModified));
        for (Path file : files) {
            if (total <= MAX_TOTAL_BYTES) {
                break;
            }
            if (file.equals(keep)) {
                continue;
            }
            try {
                long size = Files.size(file);
                if (Files.deleteIfExists(file)) {
                    total -= size;
                }
            } catch (IOException ignored) {
                // 正在播放的文件可能无法删除，留到下一次清理。
            }
        }
    }

    private static long lastModified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return Long.MAX_VALUE;
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexUtils.formatHex(
                    digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
