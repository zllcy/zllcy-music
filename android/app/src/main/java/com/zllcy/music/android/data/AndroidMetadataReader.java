package com.zllcy.music.android.data;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import com.zllcy.music.library.ExtractedMetadata;
import com.zllcy.music.library.MetadataReader;
import com.zllcy.music.util.TextUtils;

import java.nio.file.Path;
import java.util.Locale;

/** 使用 Android MediaMetadataRetriever 读取音频标签、时长与内嵌封面。 */
public final class AndroidMetadataReader implements MetadataReader {

    private final Context context;

    public AndroidMetadataReader(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public ExtractedMetadata read(Path file) {
        ExtractedMetadata raw = readTags(file);
        String fileName = file.getFileName() == null ? "" : file.getFileName().toString();
        String stem = fileName;
        int dot = stem.lastIndexOf('.');
        if (dot > 0) {
            stem = stem.substring(0, dot);
        }
        ParsedName parsed = MetadataReader.parseFileName(stem);
        String parentName = "";
        Path parent = file.getParent();
        if (parent != null && parent.getFileName() != null) {
            parentName = parent.getFileName().toString();
        }
        return applyFallback(raw, parsed, stem, parentName);
    }

    @Override
    public ExtractedMetadata readTags(Path file) {
        if (file == null) {
            return empty();
        }
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.toString());
            return extract(retriever);
        } catch (Throwable error) {
            return empty();
        } finally {
            safeRelease(retriever);
        }
    }

    /** 从 SAF Uri 读取原始标签，不做文件名补全。 */
    public ExtractedMetadata readUriRaw(Uri uri) {
        if (uri == null) {
            return empty();
        }
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, uri);
            return extract(retriever);
        } catch (Throwable error) {
            return empty();
        } finally {
            safeRelease(retriever);
        }
    }

    public static ExtractedMetadata applyFallback(ExtractedMetadata raw, ParsedName parsed,
                                                  String stemFallback, String albumFallback) {
        String rawTitle = raw == null ? null : raw.title();
        String rawArtist = raw == null ? null : raw.artist();
        String rawAlbum = raw == null ? null : raw.album();
        String rawAlbumArtist = raw == null ? null : raw.albumArtist();
        String parsedTitle = parsed == null || TextUtils.isBlank(parsed.title()) ? stemFallback : parsed.title();
        String parsedArtist = parsed == null ? null : parsed.artist();
        String title = TextUtils.isBlank(rawTitle) ? parsedTitle : rawTitle;
        String artist = TextUtils.isBlank(rawArtist) ? parsedArtist : rawArtist;
        String album = TextUtils.isBlank(rawAlbum) ? albumFallback : rawAlbum;
        String albumArtist = TextUtils.isBlank(rawAlbumArtist) ? artist : rawAlbumArtist;
        int trackNumber = raw != null && raw.trackNumber() > 0
                ? raw.trackNumber()
                : (parsed == null ? 0 : parsed.trackNumber());
        return new ExtractedMetadata(
                emptyToNull(title),
                emptyToNull(artist),
                emptyToNull(album),
                emptyToNull(albumArtist),
                raw == null ? null : raw.genre(),
                raw == null ? 0 : raw.year(),
                trackNumber,
                raw == null ? 0 : raw.discNumber(),
                raw == null ? 0 : raw.durationSeconds(),
                raw == null ? null : raw.artwork(),
                raw == null ? null : raw.artworkMime());
    }

    private ExtractedMetadata extract(MediaMetadataRetriever retriever) {
        String title = clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE));
        String artist = clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
        String album = clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM));
        // 不读取 AUTHOR(TEXT) 与 DATE：原生解析器不会把这两个帧从 GBK 转成 UTF-8，
        // 旧 MP3 的 TEXT 帧常存有 GBK 编码的整段歌词，会触发 NewStringUTF 的 JNI 崩溃（SIGABRT）。
        // 专辑艺术家缺失时由 applyFallback 回退到歌手，年份只取已经过转码的 YEAR。
        String albumArtist = clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST));
        String genre = clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE));
        String yearText = clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR));
        int year = parseYear(yearText);
        int trackNumber = parseLeadingInt(clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)));
        int discNumber = parseLeadingInt(clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)));
        double duration = 0;
        String durationText = clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        if (durationText != null) {
            try {
                long millis = Long.parseLong(durationText);
                if (millis > 0) {
                    duration = millis / 1000.0;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        byte[] artwork = null;
        String artworkMime = null;
        try {
            byte[] picture = retriever.getEmbeddedPicture();
            if (picture != null && picture.length > 0) {
                artwork = picture;
                artworkMime = detectMime(picture);
            }
        } catch (Throwable ignored) {
        }
        return new ExtractedMetadata(title, artist, album, albumArtist, genre, year,
                trackNumber, discNumber, duration, artwork, artworkMime);
    }

    public static ExtractedMetadata empty() {
        return new ExtractedMetadata(null, null, null, null, null, 0, 0, 0, 0, null, null);
    }

    private static void safeRelease(MediaMetadataRetriever retriever) {
        try {
            retriever.release();
        } catch (Throwable ignored) {
        }
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String stripped = TextUtils.strip(value);
        return stripped.isEmpty() || "null".equalsIgnoreCase(stripped) ? null : stripped;
    }

    private static String emptyToNull(String value) {
        return TextUtils.isBlank(value) ? null : TextUtils.strip(value);
    }

    private static int parseYear(String value) {
        if (value == null) {
            return 0;
        }
        try {
            String digits = value.trim();
            int end = 0;
            while (end < digits.length() && Character.isDigit(digits.charAt(end))) {
                end++;
            }
            if (end == 0) {
                return 0;
            }
            if (end >= 4) {
                return Integer.parseInt(digits.substring(0, 4));
            }
            return Integer.parseInt(digits.substring(0, end));
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static int parseLeadingInt(String value) {
        if (value == null) {
            return 0;
        }
        try {
            String text = value.trim();
            int end = 0;
            while (end < text.length() && Character.isDigit(text.charAt(end))) {
                end++;
            }
            if (end == 0) {
                return 0;
            }
            return Integer.parseInt(text.substring(0, end));
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static String detectMime(byte[] data) {
        if (data == null || data.length < 4) {
            return null;
        }
        int b0 = data[0] & 0xFF;
        int b1 = data[1] & 0xFF;
        int b2 = data[2] & 0xFF;
        int b3 = data[3] & 0xFF;
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) {
            return "image/jpeg";
        }
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) {
            return "image/png";
        }
        if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46) {
            return "image/gif";
        }
        if (b0 == 0x42 && b1 == 0x4D) {
            return "image/bmp";
        }
        if (data.length >= 12 && b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    static String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
