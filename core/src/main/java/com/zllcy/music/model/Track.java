package com.zllcy.music.model;

import com.zllcy.music.util.TextUtils;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * 资料库中的一个音频文件。模型刻意不绑定具体存储：{@code location} 是 URI，
 * 因此后续的 SMB / WebDAV 音源也能生成相同的模型。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Track {

    private static final Set<String> PLAYABLE_FORMATS =
            Set.of("mp3", "m4a", "m4b", "aac", "wav", "aiff", "aif", "flac");
    private static final Set<String> KNOWN_FORMATS =
            Set.of("mp3", "m4a", "m4b", "aac", "wav", "aiff", "aif", "flac", "ogg", "opus", "wma");

    private String location = "";
    private String fileName = "";
    private String title = "";
    private String artist = "";
    private String album = "";
    private String albumArtist = "";
    private String genre = "";
    private int year;
    private int trackNumber;
    private int discNumber;
    private double durationSeconds;
    private String coverPath;
    private boolean metadataScanned;
    private String lyricsPath;
    private int lyricLineCount;
    private boolean syncedLyrics;
    private long fileSize;
    private long lastModified;
    private long addedAt;
    private String format = "";

    public Track() {
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getArtist() {
        return artist;
    }

    public void setArtist(String artist) {
        this.artist = artist;
    }

    public String getAlbum() {
        return album;
    }

    public void setAlbum(String album) {
        this.album = album;
    }

    public String getAlbumArtist() {
        return albumArtist;
    }

    public void setAlbumArtist(String albumArtist) {
        this.albumArtist = albumArtist;
    }

    public String getGenre() {
        return genre;
    }

    public void setGenre(String genre) {
        this.genre = genre;
    }

    public int getYear() {
        return year;
    }

    public void setYear(int year) {
        this.year = year;
    }

    public int getTrackNumber() {
        return trackNumber;
    }

    public void setTrackNumber(int trackNumber) {
        this.trackNumber = trackNumber;
    }

    public int getDiscNumber() {
        return discNumber;
    }

    public void setDiscNumber(int discNumber) {
        this.discNumber = discNumber;
    }

    public double getDurationSeconds() {
        return durationSeconds;
    }

    public void setDurationSeconds(double durationSeconds) {
        this.durationSeconds = durationSeconds;
    }

    public String getCoverPath() {
        return coverPath;
    }

    public void setCoverPath(String coverPath) {
        this.coverPath = coverPath;
    }

    /** 是否已经从远程音频标签读取过专辑、时长和内嵌封面；旧缓存没有该标记时视为未读取。 */
    public boolean isMetadataScanned() {
        return metadataScanned;
    }

    public void setMetadataScanned(boolean metadataScanned) {
        this.metadataScanned = metadataScanned;
    }

    public String getLyricsPath() {
        return lyricsPath;
    }

    public void setLyricsPath(String lyricsPath) {
        this.lyricsPath = lyricsPath;
    }

    public int getLyricLineCount() {
        return lyricLineCount;
    }

    public void setLyricLineCount(int lyricLineCount) {
        this.lyricLineCount = lyricLineCount;
    }

    public boolean isSyncedLyrics() {
        return syncedLyrics;
    }

    public void setSyncedLyrics(boolean syncedLyrics) {
        this.syncedLyrics = syncedLyrics;
    }

    public long getFileSize() {
        return fileSize;
    }

    public void setFileSize(long fileSize) {
        this.fileSize = fileSize;
    }

    public long getLastModified() {
        return lastModified;
    }

    public void setLastModified(long lastModified) {
        this.lastModified = lastModified;
    }

    public long getAddedAt() {
        return addedAt;
    }

    public void setAddedAt(long addedAt) {
        this.addedAt = addedAt;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String displayTitle() {
        return isBlank(title) ? fileNameWithoutExtension() : title;
    }

    public String displayArtist() {
        return isBlank(artist) ? "未知艺术家" : artist;
    }

    public String displayAlbum() {
        return isBlank(album) ? "未知专辑" : album;
    }

    public boolean hasLyrics() {
        return lyricsPath != null && !TextUtils.isBlank(lyricsPath);
    }

    public boolean isPlayable() {
        return PLAYABLE_FORMATS.contains(formatKey());
    }

    public static boolean isKnownFormat(String extension) {
        return KNOWN_FORMATS.contains(extension.toLowerCase(Locale.ROOT));
    }

    public String formatKey() {
        if (!isBlank(format)) {
            return format.toLowerCase(Locale.ROOT);
        }
        int dot = fileName.lastIndexOf('.');
        return dot >= 0 ? fileName.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    public String fileNameWithoutExtension() {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    public String durationLabel() {
        if (durationSeconds <= 0) {
            return "--:--";
        }
        long total = Math.round(durationSeconds);
        long minutes = total / 60;
        long seconds = total % 60;
        if (minutes >= 60) {
            long hours = minutes / 60;
            minutes %= 60;
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
    }

    private static boolean isBlank(String value) {
        return value == null || TextUtils.isBlank(value);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Track track)) {
            return false;
        }
        return Objects.equals(location, track.location);
    }

    @Override
    public int hashCode() {
        return Objects.hash(location);
    }

    @Override
    public String toString() {
        return displayTitle() + " - " + displayArtist();
    }
}
