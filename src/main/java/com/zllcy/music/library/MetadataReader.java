package com.zllcy.music.library;

import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.audio.AudioHeader;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;
import org.jaudiotagger.tag.images.Artwork;

import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 使用 jaudiotagger 读取本地音频标签。任一字段或标签读取失败时都回退到由文件名推导的元数据，
 * 确保单个异常文件不会中断整个资料库扫描。
 */
public final class MetadataReader {

    private static final Pattern LEADING_TRACK = Pattern.compile("^\\s*(\\d{1,3})\\s*[.\\-_]\\s+(.+)$");
    private static final Pattern TITLE_ARTIST_SEPARATOR = Pattern.compile("\\s+[-–—]\\s+");

    static {
        Logger.getLogger("org.jaudiotagger").setLevel(Level.SEVERE);
    }

    public ExtractedMetadata read(Path file) {
        AudioFile audioFile = null;
        try {
            audioFile = AudioFileIO.read(file.toFile());
        } catch (Exception e) {
            // 标签容器不受支持或已损坏：仍然构建基于文件名的可播放条目。
        }

        Tag tag = audioFile == null ? null : audioFile.getTag();
        String baseName = baseName(file);
        ParsedName parsedName = parseFileName(baseName);

        String title = first(tag, FieldKey.TITLE);
        String artist = first(tag, FieldKey.ARTIST);
        String album = first(tag, FieldKey.ALBUM);
        String albumArtist = first(tag, FieldKey.ALBUM_ARTIST);
        String genre = first(tag, FieldKey.GENRE);
        int year = parseLeadingInt(first(tag, FieldKey.YEAR));
        int trackNumber = parseLeadingInt(first(tag, FieldKey.TRACK));
        int discNumber = parseLeadingInt(first(tag, FieldKey.DISC_NO));

        if (title.isBlank()) {
            title = parsedName.title().isBlank() ? baseName : parsedName.title();
        }
        if (artist.isBlank()) {
            artist = parsedName.artist();
        }
        if (album.isBlank()) {
            Path parent = file.getParent();
            if (parent != null && parent.getFileName() != null) {
                album = parent.getFileName().toString();
            }
        }
        if (albumArtist.isBlank()) {
            albumArtist = artist;
        }
        if (trackNumber <= 0 && parsedName.trackNumber() > 0) {
            trackNumber = parsedName.trackNumber();
        }

        double duration = 0;
        if (audioFile != null) {
            AudioHeader header = audioFile.getAudioHeader();
            if (header != null) {
                try {
                    duration = header.getPreciseTrackLength();
                } catch (Exception ignored) {
                    duration = 0;
                }
                if (!Double.isFinite(duration) || duration <= 0) {
                    try {
                        duration = header.getTrackLength();
                    } catch (Exception ignored) {
                        duration = 0;
                    }
                }
            }
        }

        byte[] artwork = null;
        String artworkMime = null;
        if (tag != null) {
            try {
                Artwork firstArtwork = tag.getFirstArtwork();
                if (firstArtwork != null) {
                    artwork = firstArtwork.getBinaryData();
                    artworkMime = firstArtwork.getMimeType();
                    if (artwork != null && artwork.length == 0) {
                        artwork = null;
                    }
                }
            } catch (Exception ignored) {
                artwork = null;
            }
        }

        return new ExtractedMetadata(
                clean(title), clean(artist), clean(album), clean(albumArtist), clean(genre),
                year, Math.max(0, trackNumber), Math.max(0, discNumber), duration,
                artwork, artworkMime);
    }

    private static String first(Tag tag, FieldKey key) {
        if (tag == null) {
            return "";
        }
        try {
            String value = tag.getFirst(key);
            return value == null ? "" : value.strip();
        } catch (Exception e) {
            return "";
        }
    }

    static ParsedName parseFileName(String rawBaseName) {
        String base = rawBaseName == null ? "" : rawBaseName.strip();
        int trackNumber = 0;
        Matcher trackMatcher = LEADING_TRACK.matcher(base);
        if (trackMatcher.matches()) {
            trackNumber = parseLeadingInt(trackMatcher.group(1));
            base = trackMatcher.group(2).strip();
        }

        String artist = "";
        String title = base;
        String[] parts = TITLE_ARTIST_SEPARATOR.split(base, 2);
        if (parts.length == 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
            artist = parts[0].strip();
            title = parts[1].strip();
        }
        return new ParsedName(artist, title, trackNumber);
    }

    private static String baseName(Path file) {
        String name = file.getFileName() == null ? "" : file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static int parseLeadingInt(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        Matcher matcher = Pattern.compile("(\\d+)").matcher(value);
        if (!matcher.find()) {
            return 0;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    public record ParsedName(String artist, String title, int trackNumber) {
    }
}
