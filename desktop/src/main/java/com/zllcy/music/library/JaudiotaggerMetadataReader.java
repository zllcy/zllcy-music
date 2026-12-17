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

/**
 * 桌面端元数据读取实现：使用 jaudiotagger 读取本地音频标签。
 * 任一字段或标签读取失败时都回退到由文件名推导的元数据，确保单个异常文件不会中断整个资料库扫描。
 */
public final class JaudiotaggerMetadataReader implements MetadataReader {

    static {
        Logger.getLogger("org.jaudiotagger").setLevel(Level.SEVERE);
    }

    @Override
    public ExtractedMetadata read(Path file) {
        return read(file, true);
    }

    @Override
    public ExtractedMetadata readTags(Path file) {
        return read(file, false);
    }

    private ExtractedMetadata read(Path file, boolean fileNameFallback) {
        AudioFile audioFile = null;
        try {
            audioFile = AudioFileIO.read(file.toFile());
        } catch (Exception e) {
            // 少数文件的内容与扩展名不符（例如 MP3 被命名为 .flac），按文件头再试一次。
            try {
                audioFile = AudioFileIO.readMagic(file.toFile());
            } catch (Exception ignored) {
                // 标签容器不受支持或已损坏：仍然构建基于文件名的可播放条目。
            }
        }

        Tag tag = audioFile == null ? null : audioFile.getTag();
        String baseName = baseName(file);
        ParsedName parsedName = fileNameFallback
                ? MetadataReader.parseFileName(baseName)
                : new ParsedName("", "", 0);

        String title = first(tag, FieldKey.TITLE);
        String artist = first(tag, FieldKey.ARTIST);
        String album = first(tag, FieldKey.ALBUM);
        String albumArtist = first(tag, FieldKey.ALBUM_ARTIST);
        String genre = first(tag, FieldKey.GENRE);
        int year = MetadataFileName.parseLeadingInt(first(tag, FieldKey.YEAR));
        int trackNumber = MetadataFileName.parseLeadingInt(first(tag, FieldKey.TRACK));
        int discNumber = MetadataFileName.parseLeadingInt(first(tag, FieldKey.DISC_NO));

        if (fileNameFallback) {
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
            if (trackNumber <= 0 && parsedName.trackNumber() > 0) {
                trackNumber = parsedName.trackNumber();
            }
        }
        if (albumArtist.isBlank()) {
            albumArtist = artist;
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

    private static String baseName(Path file) {
        String name = file.getFileName() == null ? "" : file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }
}
