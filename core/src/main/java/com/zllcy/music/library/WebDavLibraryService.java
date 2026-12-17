package com.zllcy.music.library;

import com.zllcy.music.util.TextUtils;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.zllcy.music.config.AppDataPaths;
import com.zllcy.music.net.HttpTransport;
import com.zllcy.music.lyrics.LyricsParser;
import com.zllcy.music.model.Lyrics;
import com.zllcy.music.model.Track;
import com.zllcy.music.util.HexUtils;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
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
 * WebDAV 资料库刮削器。
 *
 * <p>递归列出远程目录，通过 Range 只读取每首歌开头的一小段音频标签，补齐专辑、
 * 时长和内嵌封面；同时配对同目录的 LRC、同名图片和文件夹封面，并把它们缓存到
 * 本地。未变化的歌曲在重新扫描时直接复用已有标签结果，不会重复下载。</p>
 */
public final class WebDavLibraryService {

    private static final Set<String> AUDIO_EXTENSIONS = Set.of(
            "mp3", "m4a", "m4b", "aac", "wav", "aiff", "aif",
            "flac", "ogg", "opus", "wma");
    private static final List<String> FOLDER_COVER_NAMES = List.of(
            "cover", "folder", "front", "album", "albumart", "artwork", "封面", "专辑封面");
    private static final List<String> COVER_EXTENSIONS = List.of("jpg", "jpeg", "png", "bmp", "gif");
    private static final int MAX_WARNINGS = 20;

    private final AppDataPaths paths;
    private final HttpTransport httpTransport;
    private final MetadataReader metadataReader;
    private final ObjectMapper mapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    public WebDavLibraryService(AppDataPaths paths,
                                HttpTransport httpTransport,
                                MetadataReader metadataReader) {
        this.paths = paths;
        this.httpTransport = httpTransport;
        this.metadataReader = metadataReader;
    }

    /** 在保存设置前验证连接和权限。返回根目录下的条目数量。 */
    public int testConnection(WebDavConfig config) throws IOException, InterruptedException {
        return new WebDavClient(config, httpTransport).testConnection();
    }

    public Optional<List<Track>> loadCache(WebDavConfig config) {
        if (config == null || !config.isComplete()) {
            return Optional.empty();
        }
        Path cacheFile = paths.webdavCacheFile();
        if (!Files.isRegularFile(cacheFile)) {
            return Optional.empty();
        }
        try {
            LibraryCache cache = mapper.readValue(cacheFile.toFile(), LibraryCache.class);
            if (cache.getVersion() != LibraryCache.CURRENT_VERSION
                    || !config.sourceKey().equals(cache.getDirectory())) {
                return Optional.empty();
            }
            return Optional.of(List.copyOf(cache.getTracks()));
        } catch (Exception e) {
            System.err.println("Cannot read WebDAV library cache: " + e.getMessage());
            return Optional.empty();
        }
    }

    public ScanResult scan(WebDavConfig config,
                           List<Track> previousTracks,
                           Consumer<ScanProgress> progress,
                           BooleanSupplier cancelled) throws IOException, InterruptedException {
        if (config == null || !config.isComplete()) {
            throw new IOException("WebDAV 服务器地址不能为空");
        }
        Consumer<ScanProgress> reporter = progress == null ? ignored -> { } : progress;
        BooleanSupplier cancelCheck = cancelled == null ? () -> false : cancelled;
        List<String> warnings = new ArrayList<>();
        int[] folderFailures = {0};

        WebDavClient client = new WebDavClient(config, httpTransport);
        List<WebDavClient.Entry> audioFiles = new ArrayList<>();
        Map<String, WebDavClient.Entry> lyricFiles = new HashMap<>();
        Map<String, WebDavClient.Entry> folderCovers = new HashMap<>();
        Map<String, WebDavClient.Entry> trackCovers = new HashMap<>();

        collect(client, client.rootUri(), audioFiles, lyricFiles, folderCovers, trackCovers,
                warnings, folderFailures, cancelCheck, reporter);
        if (cancelCheck.getAsBoolean()) {
            throw new CancellationException("扫描已取消");
        }

        audioFiles.sort(Comparator
                .comparing(WebDavClient.Entry::name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(entry -> entry.uri().toString().toLowerCase(Locale.ROOT)));
        int total = audioFiles.size();
        reporter.accept(new ScanProgress(0, total, null));

        Map<String, Track> previousByLocation = new HashMap<>();
        if (previousTracks != null) {
            for (Track track : previousTracks) {
                previousByLocation.put(track.getLocation(), track);
            }
        }

        Map<String, Path> coverCache = new HashMap<>();
        List<Track> tracks = new ArrayList<>(total);
        int added = 0;
        int updated = 0;
        int failed = folderFailures[0];
        long now = System.currentTimeMillis();

        for (int i = 0; i < audioFiles.size(); i++) {
            if (cancelCheck.getAsBoolean()) {
                throw new CancellationException("扫描已取消");
            }
            WebDavClient.Entry audio = audioFiles.get(i);
            try {
                Track track = buildTrack(client, audio, folderCovers, trackCovers, lyricFiles,
                        coverCache, previousByLocation, warnings, cancelCheck, now);
                tracks.add(track);

                Track old = previousByLocation.get(track.getLocation());
                if (old == null) {
                    added++;
                } else if (old.getFileSize() != track.getFileSize()
                        || old.getLastModified() != track.getLastModified()) {
                    updated++;
                }
            } catch (CancellationException e) {
                throw e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CancellationException("扫描已取消");
            } catch (Exception e) {
                failed++;
                addWarning(warnings, audio.name() + ": " + friendlyMessage(e));
            }
            reporter.accept(new ScanProgress(i + 1, total, audio.name()));
        }

        if (cancelCheck.getAsBoolean()) {
            throw new CancellationException("扫描已取消");
        }

        long scannedAt = System.currentTimeMillis();
        try {
            saveCache(config, scannedAt, tracks);
        } catch (IOException e) {
            addWarning(warnings, "WebDAV 资料库缓存写入失败: " + e.getMessage());
        }
        return new ScanResult(tracks, config.sourceKey(), scannedAt, added, updated, failed, warnings);
    }

    private void collect(WebDavClient client,
                         URI directory,
                         List<WebDavClient.Entry> audioFiles,
                         Map<String, WebDavClient.Entry> lyricFiles,
                         Map<String, WebDavClient.Entry> folderCovers,
                         Map<String, WebDavClient.Entry> trackCovers,
                         List<String> warnings,
                         int[] folderFailures,
                         BooleanSupplier cancelled,
                         Consumer<ScanProgress> progress) throws IOException, InterruptedException {
        if (cancelled.getAsBoolean()) {
            throw new CancellationException("扫描已取消");
        }
        List<WebDavClient.Entry> entries;
        try {
            entries = client.list(directory);
        } catch (IOException e) {
            if (directory.equals(client.rootUri())) {
                throw e;
            }
            folderFailures[0]++;
            addWarning(warnings, "无法读取远程目录 " + lastSegment(directory.getPath()) + ": " + e.getMessage());
            return;
        }

        String directoryKey = directoryKey(directory);
        List<URI> subdirectories = new ArrayList<>();
        for (WebDavClient.Entry entry : entries) {
            if (cancelled.getAsBoolean()) {
                throw new CancellationException("扫描已取消");
            }
            if (entry.directory()) {
                if (!shouldSkipDirectory(entry.name())) {
                    subdirectories.add(entry.uri());
                }
                continue;
            }
            String extension = extension(entry.name());
            if ("lrc".equals(extension)) {
                lyricFiles.putIfAbsent(stemKey(parentPath(entry.uri()), entry.name()), entry);
            } else if (AUDIO_EXTENSIONS.contains(extension)) {
                audioFiles.add(entry);
            } else if (COVER_EXTENSIONS.contains(extension)) {
                String parent = parentPath(entry.uri());
                trackCovers.putIfAbsent(stemKey(parent, entry.name()), entry);
                if (FOLDER_COVER_NAMES.contains(baseName(entry.name()).toLowerCase(Locale.ROOT))) {
                    folderCovers.merge(parent, entry, WebDavLibraryService::preferredCover);
                }
            }
        }
        progress.accept(new ScanProgress(audioFiles.size(), 0, shortDirectoryName(directoryKey)));
        for (URI subdirectory : subdirectories) {
            collect(client, subdirectory, audioFiles, lyricFiles, folderCovers, trackCovers,
                    warnings, folderFailures, cancelled, progress);
        }
    }

    private Track buildTrack(WebDavClient client,
                             WebDavClient.Entry audio,
                             Map<String, WebDavClient.Entry> folderCovers,
                             Map<String, WebDavClient.Entry> trackCovers,
                             Map<String, WebDavClient.Entry> lyricFiles,
                             Map<String, Path> coverCache,
                             Map<String, Track> previousByLocation,
                             List<String> warnings,
                             BooleanSupplier cancelled,
                             long now) throws IOException, InterruptedException {
        String location = audio.uri().toString();
        Track old = previousByLocation.get(location);
        String fileName = audio.name();
        String extension = extension(fileName);
        String stem = baseName(fileName);
        MetadataReader.ParsedName parsed = MetadataReader.parseFileName(stem);

        Track track = new Track();
        track.setLocation(location);
        track.setFileName(fileName);
        track.setFileSize(audio.size());
        track.setLastModified(audio.modified());
        track.setFormat(extension.toUpperCase(Locale.ROOT));
        track.setAddedAt(old == null ? now : old.getAddedAt());
        track.setTitle(TextUtils.isBlank(parsed.title()) ? stem : parsed.title());
        track.setArtist(parsed.artist());
        track.setAlbumArtist(parsed.artist());
        track.setAlbum(parentName(audio.uri()));
        track.setTrackNumber(parsed.trackNumber());
        track.setDurationSeconds(old == null ? 0 : old.getDurationSeconds());

        boolean reusable = canReuseMetadata(old, audio);
        ExtractedMetadata metadata = null;
        if (reusable) {
            copyMetadata(old, track);
        } else {
            try {
                metadata = new RemoteMetadataReader(client, metadataReader, cancelled).read(audio);
                applyMetadata(track, metadata, parsed, stem, audio);
                track.setMetadataScanned(true);
            } catch (CancellationException e) {
                throw e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CancellationException("扫描已取消");
            } catch (Exception e) {
                addWarning(warnings, fileName + " 标签读取失败: " + friendlyMessage(e));
            }
        }

        Path coverPath = reusable ? existingFile(old.getCoverPath()) : null;
        if (coverPath == null) {
            coverPath = resolveCover(client, audio, metadata, trackCovers, folderCovers,
                    coverCache, warnings, cancelled);
        }
        track.setCoverPath(coverPath == null ? null : coverPath.toAbsolutePath().toString());

        WebDavClient.Entry lyric = lyricFiles.get(stemKey(parentPath(audio.uri()), fileName));
        if (lyric != null) {
            Path lyricPath = cacheSmallFile(client, lyric, paths.remoteLyricsDirectory(),
                    "lrc", cancelled, warnings, "歌词");
            if (lyricPath != null) {
                track.setLyricsPath(lyricPath.toAbsolutePath().toString());
                try {
                    Lyrics lyrics = LyricsParser.parse(lyricPath);
                    track.setLyricLineCount(lyrics.lines().size());
                    track.setSyncedLyrics(lyrics.synced());
                } catch (Exception e) {
                    track.setLyricLineCount(0);
                    track.setSyncedLyrics(false);
                    addWarning(warnings, "歌词读取失败 " + lyric.name() + ": " + e.getMessage());
                }
            }
        }
        return track;
    }

    /** 文件未变化且已经读取过标签时，直接复用缓存里的专辑、时长和封面信息。 */
    private static boolean canReuseMetadata(Track old, WebDavClient.Entry audio) {
        if (old == null || !old.isMetadataScanned()) {
            return false;
        }
        if (old.getFileSize() != audio.size() || old.getLastModified() != audio.modified()) {
            return false;
        }
        String coverPath = old.getCoverPath();
        return coverPath == null || TextUtils.isBlank(coverPath) || existingFile(coverPath) != null;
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
        target.setMetadataScanned(true);
    }

    private static void applyMetadata(Track track,
                                      ExtractedMetadata metadata,
                                      MetadataReader.ParsedName parsed,
                                      String stem,
                                      WebDavClient.Entry audio) {
        String title = metadata.title();
        if (TextUtils.isBlank(title)) {
            title = TextUtils.isBlank(parsed.title()) ? stem : parsed.title();
        }
        String artist = metadata.artist();
        if (TextUtils.isBlank(artist)) {
            artist = parsed.artist();
        }
        String album = metadata.album();
        if (TextUtils.isBlank(album)) {
            album = parentName(audio.uri());
        }
        String albumArtist = metadata.albumArtist();
        if (TextUtils.isBlank(albumArtist)) {
            albumArtist = artist;
        }
        int trackNumber = metadata.trackNumber() > 0
                ? metadata.trackNumber() : parsed.trackNumber();

        track.setTitle(title);
        track.setArtist(artist);
        track.setAlbum(album);
        track.setAlbumArtist(albumArtist);
        track.setGenre(metadata.genre());
        track.setYear(metadata.year());
        track.setTrackNumber(trackNumber);
        track.setDiscNumber(metadata.discNumber());
        // 标签里没有时长时，保留上一次播放学到的时长。
        double duration = metadata.durationSeconds() > 0
                ? metadata.durationSeconds() : track.getDurationSeconds();
        track.setDurationSeconds(Math.max(0, duration));
    }

    /** 封面优先使用音频内嵌图片，其次同名图片，最后是文件夹封面。 */
    private Path resolveCover(WebDavClient client,
                              WebDavClient.Entry audio,
                              ExtractedMetadata metadata,
                              Map<String, WebDavClient.Entry> trackCovers,
                              Map<String, WebDavClient.Entry> folderCovers,
                              Map<String, Path> coverCache,
                              List<String> warnings,
                              BooleanSupplier cancelled) {
        if (metadata != null) {
            Path embedded = cacheArtwork(audio, metadata, warnings);
            if (embedded != null) {
                return embedded;
            }
        }
        WebDavClient.Entry sameName = trackCovers.get(
                stemKey(parentPath(audio.uri()), audio.name()));
        Path cover = cacheCoverEntry(client, sameName, coverCache, warnings, cancelled);
        if (cover != null) {
            return cover;
        }
        WebDavClient.Entry folder = folderCovers.get(parentPath(audio.uri()));
        return cacheCoverEntry(client, folder, coverCache, warnings, cancelled);
    }

    private Path cacheCoverEntry(WebDavClient client,
                                 WebDavClient.Entry entry,
                                 Map<String, Path> coverCache,
                                 List<String> warnings,
                                 BooleanSupplier cancelled) {
        if (entry == null) {
            return null;
        }
        String key = entry.uri().toString();
        Path cached = coverCache.get(key);
        if (cached != null) {
            return cached;
        }
        Path cover = cacheSmallFile(client, entry, paths.remoteCoversDirectory(),
                "img", cancelled, warnings, "封面");
        if (cover != null) {
            coverCache.put(key, cover);
        }
        return cover;
    }

    /** 把标签里的内嵌封面写入远程封面缓存，文件名由远程路径和文件信息决定。 */
    private Path cacheArtwork(WebDavClient.Entry audio,
                              ExtractedMetadata metadata,
                              List<String> warnings) {
        byte[] artwork = metadata.artwork();
        if (artwork == null || artwork.length == 0) {
            return null;
        }
        try {
            Path directory = paths.remoteCoversDirectory();
            Files.createDirectories(directory);
            String extension = artworkExtension(metadata.artworkMime());
            String hash = sha256(audio.uri() + "|" + audio.size() + "|"
                    + audio.modified() + "|" + artwork.length).substring(0, 32);
            Path target = directory.resolve(hash + "." + extension);
            boolean valid = Files.isRegularFile(target) && Files.size(target) == artwork.length;
            if (!valid) {
                Path temp = target.resolveSibling(target.getFileName() + ".part");
                try {
                    Files.write(temp, artwork);
                    moveAtomically(temp, target);
                } finally {
                    Files.deleteIfExists(temp);
                }
            }
            return target;
        } catch (Exception e) {
            addWarning(warnings, audio.name() + " 内嵌封面写入失败: " + friendlyMessage(e));
            return null;
        }
    }

    private static String artworkExtension(String mimeType) {
        if (mimeType == null) {
            return "art";
        }
        String value = mimeType.toLowerCase(Locale.ROOT);
        if (value.contains("jpeg") || value.contains("jpg")) {
            return "jpg";
        }
        if (value.contains("png")) {
            return "png";
        }
        if (value.contains("gif")) {
            return "gif";
        }
        if (value.contains("bmp")) {
            return "bmp";
        }
        if (value.contains("webp")) {
            return "webp";
        }
        return "art";
    }

    private static Path existingFile(String path) {
        if (path == null || TextUtils.isBlank(path)) {
            return null;
        }
        try {
            Path file = Paths.get(path);
            return Files.isRegularFile(file) ? file : null;
        } catch (Exception e) {
            return null;
        }
    }

    private Path cacheSmallFile(WebDavClient client,
                                WebDavClient.Entry entry,
                                Path cacheDirectory,
                                String fallbackExtension,
                                BooleanSupplier cancelled,
                                List<String> warnings,
                                String kind) {
        try {
            Files.createDirectories(cacheDirectory);
            String extension = extension(entry.name());
            if (TextUtils.isBlank(extension)) {
                extension = fallbackExtension;
            }
            String hash = sha256(entry.uri() + "|" + entry.size() + "|" + entry.modified())
                    .substring(0, 32);
            Path target = cacheDirectory.resolve(hash + "." + extension);
            boolean valid = Files.isRegularFile(target)
                    && (entry.size() <= 0 || Files.size(target) == entry.size());
            if (!valid) {
                Path temp = target.resolveSibling(target.getFileName() + ".part");
                try {
                    client.download(entry.uri(), temp, cancelled);
                    moveAtomically(temp, target);
                } finally {
                    Files.deleteIfExists(temp);
                }
            }
            return target;
        } catch (CancellationException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("扫描已取消");
        } catch (Exception e) {
            addWarning(warnings, kind + "下载失败 " + entry.name() + ": " + friendlyMessage(e));
            return null;
        }
    }

    /** 写回 WebDAV 资料库缓存，用于保存播放时补全的歌曲时长。 */
    public void saveCache(WebDavConfig config, long scannedAt, List<Track> tracks) throws IOException {
        paths.ensureDirectories();
        LibraryCache cache = new LibraryCache();
        cache.setVersion(LibraryCache.CURRENT_VERSION);
        cache.setDirectory(config.sourceKey());
        cache.setScannedAt(scannedAt);
        cache.setTracks(tracks);

        Path target = paths.webdavCacheFile();
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(temp, mapper.writeValueAsString(cache).getBytes(StandardCharsets.UTF_8));
        moveAtomically(temp, target);
    }

    private static WebDavClient.Entry preferredCover(WebDavClient.Entry first, WebDavClient.Entry second) {
        return coverPriority(first.name()) <= coverPriority(second.name()) ? first : second;
    }

    private static int coverPriority(String fileName) {
        int priority = FOLDER_COVER_NAMES.indexOf(baseName(fileName).toLowerCase(Locale.ROOT));
        return priority < 0 ? Integer.MAX_VALUE : priority;
    }

    private static boolean shouldSkipDirectory(String name) {
        String value = name == null ? "" : name;
        return value.startsWith(".")
                || value.equalsIgnoreCase("$RECYCLE.BIN")
                || value.equalsIgnoreCase("#recycle")
                || value.equalsIgnoreCase("@eaDir")
                || value.equalsIgnoreCase("System Volume Information");
    }

    private static String directoryKey(URI directory) {
        return normalizePath(directory.getPath());
    }

    private static String parentPath(URI file) {
        String path = normalizePath(file.getPath());
        int slash = path.lastIndexOf('/');
        return slash > 0 ? path.substring(0, slash) : "/";
    }

    private static String normalizePath(String path) {
        if (path == null || TextUtils.isBlank(path)) {
            return "/";
        }
        String value = path;
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static String parentName(URI file) {
        String path = parentPath(file);
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private static String shortDirectoryName(String directoryKey) {
        int slash = directoryKey.lastIndexOf('/');
        String name = slash >= 0 ? directoryKey.substring(slash + 1) : directoryKey;
        return TextUtils.isBlank(name) ? "根目录" : name;
    }

    private static String lastSegment(String path) {
        if (path == null || TextUtils.isBlank(path)) {
            return "";
        }
        String value = path;
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        int slash = value.lastIndexOf('/');
        return slash >= 0 ? value.substring(slash + 1) : value;
    }

    private static String stemKey(String parentPath, String fileName) {
        return (parentPath + "\n" + baseName(fileName)).toLowerCase(Locale.ROOT);
    }

    private static String extension(String fileName) {
        String name = fileName == null ? "" : fileName;
        int dot = name.lastIndexOf('.');
        return dot >= 0 && dot < name.length() - 1
                ? name.substring(dot + 1).toLowerCase(Locale.ROOT)
                : "";
    }

    private static String baseName(String fileName) {
        String name = fileName == null ? "" : fileName;
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static void addWarning(List<String> warnings, String warning) {
        if (warnings.size() < MAX_WARNINGS) {
            warnings.add(warning);
        }
    }

    private static String friendlyMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || TextUtils.isBlank(message)
                ? error.getClass().getSimpleName()
                : message;
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexUtils.formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
