package com.zllcy.music.library;

import com.zllcy.music.util.HexUtils;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 将音频内嵌封面缓存到应用数据目录的 covers 子目录；当音频本身没有封面时，
 * 还会查找歌曲所在文件夹中的封面图片。
 */
public final class CoverStore {

    private static final List<String> FOLDER_COVER_NAMES = List.of(
            "cover", "folder", "front", "album", "albumart", "artwork");
    private static final List<String> COVER_EXTENSIONS = List.of("jpg", "jpeg", "png", "bmp", "gif");

    private final Path coversDirectory;
    private final Map<Path, Optional<Path>> folderCoverCache = new HashMap<>();

    public CoverStore(Path coversDirectory) {
        this.coversDirectory = coversDirectory;
    }

    public void beginScan() {
        folderCoverCache.clear();
    }

    public String cacheEmbedded(Path audioFile, long modified, byte[] data) {
        if (data == null || data.length == 0) {
            return null;
        }
        try {
            Files.createDirectories(coversDirectory);
            String key = audioFile.toAbsolutePath().normalize() + "|" + modified + "|" + data.length;
            String hash = sha256(key).substring(0, 32);
            Path target = coversDirectory.resolve(hash + ".art");
            if (!Files.isRegularFile(target) || Files.size(target) != data.length) {
                Path temp = target.resolveSibling(target.getFileName() + ".tmp");
                Files.write(temp, data);
                Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return target.toAbsolutePath().toString();
        } catch (IOException e) {
            System.err.println("Cannot cache cover for " + audioFile + ": " + e.getMessage());
            return null;
        }
    }

    public String folderCover(Path audioFile) {
        Path folder = audioFile.getParent();
        if (folder == null) {
            return null;
        }
        Path normalized = folder.toAbsolutePath().normalize();
        Optional<Path> cached = folderCoverCache.get(normalized);
        if (cached != null) {
            return cached.map(Path::toString).orElse(null);
        }

        Path found = null;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            Map<String, Path> candidates = new HashMap<>();
            for (Path entry : entries) {
                if (!Files.isRegularFile(entry)) {
                    continue;
                }
                String fileName = entry.getFileName().toString().toLowerCase(Locale.ROOT);
                int dot = fileName.lastIndexOf('.');
                if (dot <= 0) {
                    continue;
                }
                String stem = fileName.substring(0, dot);
                String extension = fileName.substring(dot + 1);
                if (FOLDER_COVER_NAMES.contains(stem) && COVER_EXTENSIONS.contains(extension)) {
                    candidates.putIfAbsent(stem + "." + extension, entry);
                }
            }
            found = FOLDER_COVER_NAMES.stream()
                    .flatMap(name -> COVER_EXTENSIONS.stream().map(ext -> name + "." + ext))
                    .map(candidates::get)
                    .filter(java.util.Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        } catch (IOException ignored) {
            // 该曲目将直接使用自动生成的占位封面。
        }

        folderCoverCache.put(normalized, Optional.ofNullable(found));
        return found == null ? null : found.toAbsolutePath().toString();
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexUtils.formatHex(digest.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
