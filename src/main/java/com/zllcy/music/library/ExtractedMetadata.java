package com.zllcy.music.library;

public record ExtractedMetadata(
        String title,
        String artist,
        String album,
        String albumArtist,
        String genre,
        int year,
        int trackNumber,
        int discNumber,
        double durationSeconds,
        byte[] artwork,
        String artworkMime
) {
}
