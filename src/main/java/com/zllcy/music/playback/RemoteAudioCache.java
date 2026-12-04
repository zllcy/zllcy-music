package com.zllcy.music.playback;

import com.zllcy.music.config.AppPaths;
import com.zllcy.music.model.Track;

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
import java.util.HexFormat;
import java.util.List;

/**
 * 远程音频的本地缓存。文件名由远程地址哈希得到，后缀沿用歌曲格式；
 * 缓存上限按最后访问时间淘汰，避免长期播放后无限占用磁盘。
 */
final class RemoteAudioCache {

    private static final long MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;

    private final Path directory = AppPaths.audioCacheDirectory();

    Path fileFor(Track track) {
        String extension = track.formatKey();
        if (extension.isBlank() || !extension.matches("[a-z0-9]{1,8}")) {
            extension = "audio";
        }
        String hash = sha256(track.getLocation()).substring(0, 40);
        return directory.resolve(hash + "." + extension);
    }

    boolean isUsable(Path file, Track track) {
        try {
            if (!Files.isRegularFile(file)) {
                return false;
            }
            return track.getFileSize() <= 0 || Files.size(file) == track.getFileSize();
        } catch (IOException e) {
            return false;
        }
    }

    void touch(Path file) {
        try {
            Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException ignored) {
            // 访问时间只用于淘汰排序，失败不影响播放。
        }
    }

    void trim(Path keep) {
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            return;
        }

        List<Path> files = new ArrayList<>();
        long total = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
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
            return HexFormat.of().formatHex(
                    digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
