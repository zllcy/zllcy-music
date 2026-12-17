package com.zllcy.music.library;

import com.zllcy.music.util.TextUtils;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.zllcy.music.config.AppDataPaths;
import com.zllcy.music.lyrics.LyricsParser;
import com.zllcy.music.model.Lyrics;
import com.zllcy.music.model.Track;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 本地资料库刮削器。将音频文件与同名 LRC 文件配对，提取标签和封面，
 * 并维护 JSON 缓存以加快启动。后续接入远程音源时，可通过各自的实现提供等价的 Track 列表。
 */
public final class LibraryService {

    private static final Set<String> AUDIO_EXTENSIONS = Set.of(
            "mp3", "m4a", "m4b", "aac", "wav", "aiff", "aif",
            "flac", "ogg", "opus", "wma");
    private static final int MAX_WARNINGS = 20;

    private final AppDataPaths paths;
    private final MetadataReader metadataReader;
    private final CoverStore coverStore;
    private final ObjectMapper mapper;

    public LibraryService(AppDataPaths paths, MetadataReader metadataReader) {
        this.paths = paths;
        this.metadataReader = metadataReader;
        this.coverStore = new CoverStore(paths.coversDirectory());
        this.mapper = new ObjectMapper()
                .enable(SerializationFeature.INDENT_OUTPUT)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    public Optional<List<Track>> loadCacheFor(String directory) {
        if (directory == null || TextUtils.isBlank(directory)) {
            return Optional.empty();
        }
        Path cacheFile = paths.libraryCacheFile();
        if (!Files.isRegularFile(cacheFile)) {
            return Optional.empty();
        }
        try {
            LibraryCache cache = mapper.readValue(cacheFile.toFile(), LibraryCache.class);
            if (cache.getVersion() != LibraryCache.CURRENT_VERSION) {
                return Optional.empty();
            }
            if (!normalized(directory).equalsIgnoreCase(normalized(cache.getDirectory()))) {
                return Optional.empty();
            }
            return Optional.of(List.copyOf(cache.getTracks()));
        } catch (Exception e) {
            System.err.println("Cannot read library cache: " + e.getMessage());
            return Optional.empty();
        }
    }

    public ScanResult scan(Path root,
                           List<Track> previousTracks,
                           Consumer<ScanProgress> progress,
                           BooleanSupplier cancelled) throws IOException {
        if (root == null || !Files.isDirectory(root)) {
            throw new IOException("音乐文件夹不存在或不可访问");
        }
        Path normalizedRoot = root.toAbsolutePath().normalize();
        coverStore.beginScan();

        List<Path> audioFiles = new ArrayList<>();
        Map<String, Path> lyricFiles = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        int[] walkFailures = {0};

        Files.walkFileTree(normalizedRoot, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (cancelled.getAsBoolean()) {
                    throw new CancellationException("扫描已取消");
                }
                if (!dir.equals(normalizedRoot) && shouldSkipDirectory(dir)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (cancelled.getAsBoolean()) {
                    throw new CancellationException("扫描已取消");
                }
                if (!attrs.isRegularFile()) {
                    return FileVisitResult.CONTINUE;
                }
                String extension = extension(file);
                if ("lrc".equals(extension)) {
                    lyricFiles.putIfAbsent(stemKey(file), file);
                } else if (AUDIO_EXTENSIONS.contains(extension)) {
                    audioFiles.add(file);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                walkFailures[0]++;
                addWarning(warnings, "无法访问 " + file.getFileName() + ": " + exc.getMessage());
                return FileVisitResult.CONTINUE;
            }
        });

        if (cancelled.getAsBoolean()) {
            throw new CancellationException("扫描已取消");
        }

        audioFiles.sort(Comparator.comparing(path -> path.toString().toLowerCase(Locale.ROOT)));
        int total = audioFiles.size();
        progress.accept(new ScanProgress(0, total, null));

        Map<String, Track> previousByLocation = new HashMap<>();
        for (Track track : previousTracks) {
            previousByLocation.put(track.getLocation(), track);
        }

        List<Track> tracks = new ArrayList<>(total);
        int added = 0;
        int updated = 0;
        int failed = walkFailures[0];
        long now = System.currentTimeMillis();

        for (int i = 0; i < audioFiles.size(); i++) {
            if (cancelled.getAsBoolean()) {
                throw new CancellationException("扫描已取消");
            }
            Path audioFile = audioFiles.get(i);
            String displayName = audioFile.getFileName().toString();

            try {
                long size = Files.size(audioFile);
                long modified = Files.getLastModifiedTime(audioFile).toMillis();
                String location = audioFile.toAbsolutePath().normalize().toUri().toString();
                Track old = previousByLocation.get(location);

                boolean canReuse = old != null
                        && old.getFileSize() == size
                        && old.getLastModified() == modified
                        && (old.getCoverPath() == null || Files.isRegularFile(Paths.get(old.getCoverPath())));

                Track track = new Track();
                track.setLocation(location);
                track.setFileName(displayName);
                track.setFileSize(size);
                track.setLastModified(modified);
                track.setFormat(extension(audioFile).toUpperCase(Locale.ROOT));
                track.setAddedAt(old == null ? now : old.getAddedAt());

                if (canReuse) {
                    copyMetadata(old, track);
                    if (track.getCoverPath() == null) {
                        track.setCoverPath(coverStore.folderCover(audioFile));
                    }
                } else {
                    ExtractedMetadata metadata = metadataReader.read(audioFile);
                    track.setTitle(metadata.title());
                    track.setArtist(metadata.artist());
                    track.setAlbum(metadata.album());
                    track.setAlbumArtist(metadata.albumArtist());
                    track.setGenre(metadata.genre());
                    track.setYear(metadata.year());
                    track.setTrackNumber(metadata.trackNumber());
                    track.setDiscNumber(metadata.discNumber());
                    track.setDurationSeconds(metadata.durationSeconds());
                    String coverPath = coverStore.cacheEmbedded(audioFile, modified, metadata.artwork());
                    if (coverPath == null) {
                        coverPath = coverStore.folderCover(audioFile);
                    }
                    track.setCoverPath(coverPath);
                }

                Path lyricFile = lyricFiles.get(stemKey(audioFile));
                if (lyricFile != null) {
                    track.setLyricsPath(lyricFile.toAbsolutePath().normalize().toString());
                    try {
                        Lyrics lyrics = LyricsParser.parse(lyricFile);
                        track.setLyricLineCount(lyrics.lines().size());
                        track.setSyncedLyrics(lyrics.synced());
                    } catch (Exception e) {
                        track.setLyricLineCount(0);
                        track.setSyncedLyrics(false);
                        addWarning(warnings, "歌词读取失败 " + lyricFile.getFileName() + ": " + e.getMessage());
                    }
                } else {
                    track.setLyricsPath(null);
                    track.setLyricLineCount(0);
                    track.setSyncedLyrics(false);
                }

                tracks.add(track);
                if (old == null) {
                    added++;
                } else if (!canReuse) {
                    updated++;
                }
            } catch (Exception e) {
                failed++;
                addWarning(warnings, displayName + ": " + e.getMessage());
            }

            progress.accept(new ScanProgress(i + 1, total, displayName));
        }

        if (cancelled.getAsBoolean()) {
            throw new CancellationException("扫描已取消");
        }

        long scannedAt = System.currentTimeMillis();
        try {
            saveCache(normalizedRoot, scannedAt, tracks);
        } catch (IOException e) {
            addWarning(warnings, "资料库缓存写入失败: " + e.getMessage());
        }

        return new ScanResult(tracks, normalizedRoot.toString(), scannedAt, added, updated, failed, warnings);
    }

    private void saveCache(Path root, long scannedAt, List<Track> tracks) throws IOException {
        paths.ensureDirectories();
        LibraryCache cache = new LibraryCache();
        cache.setVersion(LibraryCache.CURRENT_VERSION);
        cache.setDirectory(root.toString());
        cache.setScannedAt(scannedAt);
        cache.setTracks(tracks);

        Path target = paths.libraryCacheFile();
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        String json = mapper.writeValueAsString(cache);
        Files.write(temp, json.getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void copyMetadata(Track source, Track target) {
        target.setTitle(source.getTitle());
        target.setArtist(source.getArtist());
        target.setAlbum(source.getAlbum());
        target.setAlbumArtist(source.getAlbumArtist());
        target.setGenre(source.getGenre());
        target.setYear(source.getYear());
        target.setTrackNumber(source.getTrackNumber());
        target.setDiscNumber(source.getDiscNumber());
        target.setDurationSeconds(source.getDurationSeconds());
        target.setCoverPath(source.getCoverPath());
    }

    private static void addWarning(List<String> warnings, String warning) {
        if (warnings.size() < MAX_WARNINGS) {
            warnings.add(warning);
        }
    }

    private static boolean shouldSkipDirectory(Path dir) {
        if (dir.getFileName() == null) {
            return false;
        }
        String name = dir.getFileName().toString();
        return name.startsWith(".")
                || name.equalsIgnoreCase("$RECYCLE.BIN")
                || name.equalsIgnoreCase("System Volume Information");
    }

    private static String extension(Path path) {
        String name = path.getFileName() == null ? "" : path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 && dot < name.length() - 1
                ? name.substring(dot + 1).toLowerCase(Locale.ROOT)
                : "";
    }

    private static String stemKey(Path file) {
        Path parent = file.getParent();
        String name = file.getFileName() == null ? "" : file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String parentText = parent == null ? "" : parent.toAbsolutePath().normalize().toString();
        return (parentText + "\\" + stem).toLowerCase(Locale.ROOT);
    }

    private static String normalized(String path) {
        try {
            return Paths.get(path).toAbsolutePath().normalize().toString();
        } catch (Exception e) {
            return path == null ? "" : path;
        }
    }
}
