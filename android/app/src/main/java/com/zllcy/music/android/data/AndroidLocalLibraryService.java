package com.zllcy.music.android.data;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zllcy.music.config.AppDataPaths;
import com.zllcy.music.config.ConfigService;
import com.zllcy.music.library.CoverStore;
import com.zllcy.music.library.ExtractedMetadata;
import com.zllcy.music.library.LibraryCache;
import com.zllcy.music.library.LibraryService;
import com.zllcy.music.library.MetadataReader;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.library.ScanResult;
import com.zllcy.music.lyrics.LyricsParser;
import com.zllcy.music.model.Lyrics;
import com.zllcy.music.model.Track;
import com.zllcy.music.util.HexUtils;
import com.zllcy.music.util.TextUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Android 本地曲库扫描：通过 SAF（Storage Access Framework）读取用户授权的文件夹，
 * 同时兼容可直接访问的真实路径（交由核心 {@link LibraryService} 处理）。
 * 元数据、同名 LRC 与封面会缓存到应用私有目录，缓存结构与桌面端一致。
 */
public final class AndroidLocalLibraryService {

    private static final Set<String> AUDIO_EXTENSIONS = Set.of(
            "mp3", "m4a", "m4b", "aac", "wav", "aiff", "aif", "flac", "ogg", "opus", "wma");
    private static final Set<String> IMAGE_EXTENSIONS = Set.of(
            "jpg", "jpeg", "png", "bmp", "gif", "webp");
    private static final List<String> FOLDER_COVER_NAMES = List.of(
            "cover", "folder", "front", "album", "albumart", "artwork", "封面", "专辑封面");

    private final Context context;
    private final AppDataPaths paths;
    private final AndroidMetadataReader metadataReader;
    private final ObjectMapper mapper;
    private final Path localLyricsDirectory;

    public AndroidLocalLibraryService(Context context, AppDataPaths paths, AndroidMetadataReader metadataReader) {
        this.context = context.getApplicationContext();
        this.paths = paths;
        this.metadataReader = metadataReader;
        this.mapper = new ObjectMapper();
        this.localLyricsDirectory = paths.home().resolve("local-lyrics");
    }

    public static boolean isTreeUri(String location) {
        return location != null && location.startsWith("content://");
    }

    public boolean isAccessible(String directory) {
        if (TextUtils.isBlank(directory)) {
            return false;
        }
        if (isTreeUri(directory)) {
            try {
                Uri treeUri = Uri.parse(directory);
                String rootId = DocumentsContract.getTreeDocumentId(treeUri);
                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId);
                ContentResolver resolver = context.getContentResolver();
                try (Cursor cursor = resolver.query(docUri, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                        null, null, null)) {
                    return cursor != null;
                }
            } catch (Exception error) {
                return false;
            }
        }
        try {
            return Files.isDirectory(Paths.get(directory));
        } catch (Exception error) {
            return false;
        }
    }

    public String displayName(String directory) {
        if (TextUtils.isBlank(directory)) {
            return "尚未选择文件夹";
        }
        if (isTreeUri(directory)) {
            try {
                Uri treeUri = Uri.parse(directory);
                String rootId = DocumentsContract.getTreeDocumentId(treeUri);
                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId);
                ContentResolver resolver = context.getContentResolver();
                try (Cursor cursor = resolver.query(docUri, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                        null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        String name = cursor.getString(0);
                        if (!TextUtils.isBlank(name)) {
                            return name;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            return "已选择的音乐文件夹";
        }
        try {
            Path dir = Paths.get(directory);
            Path name = dir.getFileName();
            return name == null ? directory : name.toString();
        } catch (Exception error) {
            return directory;
        }
    }

    public Optional<List<Track>> loadCacheFor(String directory) {
        if (TextUtils.isBlank(directory)) {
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
            String cachedDirectory = cache.getDirectory();
            if (cachedDirectory == null || !normalizeDirectory(directory).equalsIgnoreCase(normalizeDirectory(cachedDirectory))) {
                return Optional.empty();
            }
            return Optional.of(List.copyOf(cache.getTracks()));
        } catch (Exception error) {
            System.err.println("Cannot read library cache: " + error.getMessage());
            return Optional.empty();
        }
    }

    private static String normalizeDirectory(String directory) {
        if (isTreeUri(directory)) {
            return directory;
        }
        try {
            return Paths.get(directory).toAbsolutePath().normalize().toString();
        } catch (Exception error) {
            return directory;
        }
    }

    public ScanResult scan(String directory,
                           List<Track> previousTracks,
                           Consumer<ScanProgress> progress,
                           BooleanSupplier cancelled) throws IOException {
        if (TextUtils.isBlank(directory)) {
            throw new IOException("音乐文件夹尚未设置");
        }
        Consumer<ScanProgress> reporter = progress == null ? ignored -> { } : progress;
        BooleanSupplier cancelCheck = cancelled == null ? () -> false : cancelled;
        if (isTreeUri(directory)) {
            return scanTree(directory, previousTracks, reporter, cancelCheck);
        }
        Path root = Paths.get(directory).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IOException("音乐文件夹不存在或不可访问");
        }
        LibraryService service = new LibraryService(paths, metadataReader);
        return service.scan(root, previousTracks, reporter, cancelCheck);
    }

    private ScanResult scanTree(String directory,
                                List<Track> previousTracks,
                                Consumer<ScanProgress> reporter,
                                BooleanSupplier cancelCheck) throws IOException {
        Uri treeUri;
        try {
            treeUri = Uri.parse(directory);
        } catch (Exception error) {
            throw new IOException("音乐文件夹授权无效", error);
        }
        String rootDocId;
        try {
            rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
        } catch (Exception error) {
            throw new IOException("音乐文件夹授权无效", error);
        }
        String rootName = queryDisplayName(treeUri, rootDocId);
        if (TextUtils.isBlank(rootName)) {
            rootName = "音乐";
        }

        List<String> warnings = new ArrayList<>();
        int[] folderFailures = {0};
        TreeEntries entries = new TreeEntries();
        collectFolder(treeUri, rootDocId, rootName, entries, warnings, folderFailures, cancelCheck, reporter);
        if (cancelCheck.getAsBoolean()) {
            throw new CancellationException("扫描已取消");
        }

        List<AudioEntry> audioFiles = entries.audioFiles;
        int total = audioFiles.size();
        Map<String, Track> previousByLocation = new HashMap<>();
        if (previousTracks != null) {
            for (Track track : previousTracks) {
                if (track != null && track.getLocation() != null) {
                    previousByLocation.put(track.getLocation(), track);
                }
            }
        }

        try {
            Files.createDirectories(localLyricsDirectory);
            Files.createDirectories(paths.coversDirectory());
        } catch (IOException error) {
            warnings.add("无法创建缓存目录：" + error.getMessage());
        }

        CoverStore coverStore = new CoverStore(paths.coversDirectory());
        coverStore.beginScan();
        Map<String, String> cachedImagePaths = new HashMap<>();
        List<Track> tracks = new ArrayList<>();
        int added = 0;
        int updated = 0;
        int failed = 0;
        long now = System.currentTimeMillis();

        for (int i = 0; i < total; i++) {
            if (cancelCheck.getAsBoolean()) {
                throw new CancellationException("扫描已取消");
            }
            AudioEntry audio = audioFiles.get(i);
            try {
                Track old = previousByLocation.get(audio.location);
                long size = Math.max(0, audio.size);
                long modified = Math.max(0, audio.modified);

                boolean canReuse = old != null
                        && old.getFileSize() == size
                        && old.getLastModified() == modified
                        && (old.getCoverPath() == null || Files.isRegularFile(Paths.get(old.getCoverPath())));

                Track track = new Track();
                track.setLocation(audio.location);
                track.setFileName(audio.name);
                track.setFileSize(size);
                track.setLastModified(modified);
                track.setFormat(audio.extension.toUpperCase(Locale.ROOT));
                track.setAddedAt(old == null ? now : old.getAddedAt());

                if (canReuse) {
                    copyMetadata(old, track);
                    if (track.getCoverPath() == null) {
                        track.setCoverPath(resolveFolderCover(audio, entries, coverStore,
                                treeUri, cachedImagePaths, warnings));
                    }
                } else {
                    ExtractedMetadata raw = metadataReader.readUriRaw(Uri.parse(audio.location));
                    String stem = stemOf(audio.name);
                    MetadataReader.ParsedName parsed = MetadataReader.parseFileName(stem);
                    ExtractedMetadata metadata = AndroidMetadataReader.applyFallback(raw, parsed, stem, audio.folderName);
                    track.setTitle(metadata.title());
                    track.setArtist(metadata.artist());
                    track.setAlbum(metadata.album());
                    track.setAlbumArtist(metadata.albumArtist());
                    track.setGenre(metadata.genre());
                    track.setYear(metadata.year());
                    track.setTrackNumber(metadata.trackNumber());
                    track.setDiscNumber(metadata.discNumber());
                    track.setDurationSeconds(metadata.durationSeconds());

                    String coverPath = null;
                    if (metadata.artwork() != null && metadata.artwork().length > 0) {
                        Path synthetic = Paths.get("/android-local", sha256(audio.location).substring(0, 32) + "." + audio.extension);
                        coverPath = coverStore.cacheEmbedded(synthetic, modified, metadata.artwork());
                    }
                    if (coverPath == null) {
                        coverPath = resolveFolderCover(audio, entries, coverStore, treeUri, cachedImagePaths, warnings);
                    }
                    track.setCoverPath(coverPath);
                }

                String lyricKey = audio.parentDocId + "|" + stemOf(audio.name).toLowerCase(Locale.ROOT);
                ImageEntry lyricEntry = entries.lyricFiles.get(lyricKey);
                if (lyricEntry != null) {
                    Path lyricTarget = localLyricsDirectory.resolve(sha256(audio.location).substring(0, 32) + ".lrc");
                    try {
                        byte[] lyricBytes = readUriBytes(treeUri, lyricEntry.uri);
                        Files.write(lyricTarget, lyricBytes);
                        track.setLyricsPath(lyricTarget.toAbsolutePath().toString());
                        try {
                            Lyrics lyrics = LyricsParser.parse(lyricTarget);
                            track.setLyricLineCount(lyrics.lines().size());
                            track.setSyncedLyrics(lyrics.synced());
                        } catch (Exception error) {
                            track.setLyricLineCount(0);
                            track.setSyncedLyrics(false);
                            addWarning(warnings, "歌词读取失败 " + lyricEntry.name + ": " + error.getMessage());
                        }
                    } catch (Exception error) {
                        track.setLyricsPath(null);
                        track.setLyricLineCount(0);
                        track.setSyncedLyrics(false);
                        addWarning(warnings, "歌词读取失败 " + lyricEntry.name + ": " + error.getMessage());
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
            } catch (Exception error) {
                failed++;
                addWarning(warnings, audio.name + ": " + error.getMessage());
            }
            reporter.accept(new ScanProgress(i + 1, total, audio.name));
        }

        if (cancelCheck.getAsBoolean()) {
            throw new CancellationException("扫描已取消");
        }
        long scannedAt = System.currentTimeMillis();
        try {
            saveCache(directory, scannedAt, tracks);
        } catch (IOException error) {
            addWarning(warnings, "资料库缓存写入失败：" + error.getMessage());
        }
        return new ScanResult(tracks, directory, scannedAt, added, updated, failed + folderFailures[0], warnings);
    }

    private String resolveFolderCover(AudioEntry audio, TreeEntries entries, CoverStore coverStore,
                                      Uri treeUri, Map<String, String> cache, List<String> warnings) {
        String stemKey = audio.parentDocId + "|" + stemOf(audio.name).toLowerCase(Locale.ROOT);
        ImageEntry sameName = entries.trackCovers.get(stemKey);
        if (sameName != null) {
            String cached = cacheAndReadCover(treeUri, sameName, cache, warnings);
            if (cached != null) {
                return cached;
            }
        }
        ImageEntry folderCover = entries.folderCovers.get(audio.parentDocId);
        if (folderCover != null) {
            return cacheAndReadCover(treeUri, folderCover, cache, warnings);
        }
        return null;
    }

    private String cacheAndReadCover(Uri treeUri, ImageEntry image, Map<String, String> cache, List<String> warnings) {
        String key = image.uri.toString();
        if (cache.containsKey(key)) {
            return cache.get(key);
        }
        String result = null;
        try {
            byte[] data = readUriBytes(treeUri, image.uri);
            if (data.length > 0) {
                Files.createDirectories(paths.coversDirectory());
                String extension = image.extension.isEmpty() ? "jpg" : image.extension;
                String hash = sha256(key + "|" + data.length).substring(0, 32);
                Path target = paths.coversDirectory().resolve(hash + "." + extension);
                if (!Files.isRegularFile(target) || Files.size(target) != data.length) {
                    Path temp = target.resolveSibling(target.getFileName() + ".tmp");
                    try {
                        Files.write(temp, data);
                        moveReplace(temp, target);
                    } finally {
                        try {
                            Files.deleteIfExists(temp);
                        } catch (IOException ignored) {
                        }
                    }
                }
                result = target.toAbsolutePath().toString();
            }
        } catch (Exception error) {
            addWarning(warnings, "封面读取失败 " + image.name + ": " + error.getMessage());
        }
        cache.put(key, result);
        return result;
    }

    public void saveCache(String directory, long scannedAt, List<Track> tracks) throws IOException {
        LibraryCache cache = new LibraryCache();
        cache.setVersion(LibraryCache.CURRENT_VERSION);
        cache.setDirectory(directory);
        cache.setScannedAt(scannedAt);
        cache.setTracks(new ArrayList<>(tracks));
        Path target = paths.libraryCacheFile();
        Files.createDirectories(paths.home());
        String json = mapper.writeValueAsString(cache);
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            Files.write(temp, json.getBytes(StandardCharsets.UTF_8));
            moveReplace(temp, target);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void moveReplace(Path temp, Path target) throws IOException {
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException error) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void collectFolder(Uri treeUri, String docId, String folderName, TreeEntries entries,
                               List<String> warnings, int[] folderFailures,
                               BooleanSupplier cancelCheck, Consumer<ScanProgress> reporter) {
        if (cancelCheck.getAsBoolean()) {
            throw new CancellationException("扫描已取消");
        }
        reporter.accept(new ScanProgress(0, 0, folderName));
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId);
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
        };
        List<String[]> childFolders = new ArrayList<>();
        try (Cursor cursor = context.getContentResolver().query(childrenUri, projection, null, null, null)) {
            if (cursor == null) {
                throw new IOException("无法读取文件夹");
            }
            int idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
            int nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            int mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
            int sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
            int modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);
            while (cursor.moveToNext()) {
                if (cancelCheck.getAsBoolean()) {
                    throw new CancellationException("扫描已取消");
                }
                String childId = idIndex >= 0 ? cursor.getString(idIndex) : null;
                if (TextUtils.isBlank(childId)) {
                    continue;
                }
                String name = nameIndex >= 0 ? cursor.getString(nameIndex) : null;
                if (TextUtils.isBlank(name)) {
                    name = childId;
                }
                String mime = mimeIndex >= 0 ? cursor.getString(mimeIndex) : null;
                long size = sizeIndex >= 0 && !cursor.isNull(sizeIndex) ? cursor.getLong(sizeIndex) : -1;
                long modified = modifiedIndex >= 0 && !cursor.isNull(modifiedIndex) ? cursor.getLong(modifiedIndex) : 0;
                boolean isDirectory = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                if (isDirectory) {
                    if (!shouldSkipDirectory(name)) {
                        childFolders.add(new String[]{childId, name});
                    }
                    continue;
                }
                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId);
                String docUriText = docUri.toString();
                String extension = extensionOf(name);
                if (AUDIO_EXTENSIONS.contains(extension)) {
                    entries.audioFiles.add(new AudioEntry(docUriText, childId, name, size, modified,
                            extension, docId, folderName));
                } else if ("lrc".equals(extension)) {
                    String key = docId + "|" + stemOf(name).toLowerCase(Locale.ROOT);
                    entries.lyricFiles.putIfAbsent(key, new ImageEntry(docUriText, name, extension, size, modified));
                } else if (IMAGE_EXTENSIONS.contains(extension)) {
                    ImageEntry image = new ImageEntry(docUriText, name, extension, size, modified);
                    String stemLower = stemOf(name).toLowerCase(Locale.ROOT);
                    String trackKey = docId + "|" + stemLower;
                    ImageEntry existingTrack = entries.trackCovers.get(trackKey);
                    if (existingTrack == null) {
                        entries.trackCovers.put(trackKey, image);
                    }
                    int priority = folderCoverPriority(stemLower, extension);
                    ImageEntry existingCover = entries.folderCovers.get(docId);
                    if (existingCover == null || priority < existingCover.priority) {
                        image.priority = priority;
                        entries.folderCovers.put(docId, image);
                    }
                }
            }
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Exception error) {
            folderFailures[0]++;
            addWarning(warnings, "无法读取文件夹 " + folderName + ": " + error.getMessage());
            return;
        }
        for (String[] folder : childFolders) {
            collectFolder(treeUri, folder[0], folder[1], entries, warnings, folderFailures, cancelCheck, reporter);
        }
    }

    private static int folderCoverPriority(String stemLower, String extension) {
        int namePriority = FOLDER_COVER_NAMES.indexOf(stemLower);
        if (namePriority < 0) {
            return Integer.MAX_VALUE;
        }
        int extensionPriority = 0;
        if ("jpg".equals(extension)) {
            extensionPriority = 0;
        } else if ("jpeg".equals(extension)) {
            extensionPriority = 1;
        } else if ("png".equals(extension)) {
            extensionPriority = 2;
        } else if ("bmp".equals(extension)) {
            extensionPriority = 3;
        } else if ("gif".equals(extension)) {
            extensionPriority = 4;
        } else if ("webp".equals(extension)) {
            extensionPriority = 5;
        }
        return namePriority * 10 + extensionPriority;
    }

    private String queryDisplayName(Uri treeUri, String docId) {
        try {
            Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
            try (Cursor cursor = context.getContentResolver().query(docUri,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    return cursor.getString(0);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static boolean shouldSkipDirectory(String name) {
        if (name == null) {
            return true;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.startsWith(".") || lower.startsWith("#") || lower.startsWith("@ea")
                || lower.equals("$recycle.bin") || lower.equals("system volume information")
                || lower.equals("__macosx");
    }

    private byte[] readUriBytes(Uri treeUri, String documentUri) throws IOException {
        Uri uri = Uri.parse(documentUri);
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) {
                throw new IOException("无法打开文件");
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private static void copyMetadata(Track old, Track track) {
        track.setTitle(old.getTitle());
        track.setArtist(old.getArtist());
        track.setAlbum(old.getAlbum());
        track.setAlbumArtist(old.getAlbumArtist());
        track.setGenre(old.getGenre());
        track.setYear(old.getYear());
        track.setTrackNumber(old.getTrackNumber());
        track.setDiscNumber(old.getDiscNumber());
        track.setDurationSeconds(old.getDurationSeconds());
        track.setCoverPath(old.getCoverPath());
        track.setMetadataScanned(old.isMetadataScanned());
    }

    private static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String stemOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private static void addWarning(List<String> warnings, String message) {
        if (warnings.size() < 20) {
            warnings.add(message);
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexUtils.formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private static final class TreeEntries {
        private final List<AudioEntry> audioFiles = new ArrayList<>();
        private final Map<String, ImageEntry> lyricFiles = new HashMap<>();
        private final Map<String, ImageEntry> trackCovers = new HashMap<>();
        private final Map<String, ImageEntry> folderCovers = new HashMap<>();
    }

    private static final class AudioEntry {
        private final String location;
        private final String docId;
        private final String name;
        private final long size;
        private final long modified;
        private final String extension;
        private final String parentDocId;
        private final String folderName;

        private AudioEntry(String location, String docId, String name, long size, long modified,
                           String extension, String parentDocId, String folderName) {
            this.location = location;
            this.docId = docId;
            this.name = name;
            this.size = size;
            this.modified = modified;
            this.extension = extension;
            this.parentDocId = parentDocId;
            this.folderName = folderName;
        }
    }

    private static final class ImageEntry {
        private final String uri;
        private final String name;
        private final String extension;
        private final long size;
        private final long modified;
        private int priority = Integer.MAX_VALUE;

        private ImageEntry(String uri, String name, String extension, long size, long modified) {
            this.uri = uri;
            this.name = name;
            this.extension = extension;
            this.size = size;
            this.modified = modified;
        }
    }
}
