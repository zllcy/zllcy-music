package com.zllcy.music.library;

import com.zllcy.music.model.Track;

import java.util.List;

public record ScanResult(
        List<Track> tracks,
        String directory,
        long scannedAt,
        int added,
        int updated,
        int failed,
        List<String> warnings
) {
    public ScanResult {
        tracks = List.copyOf(tracks);
        warnings = List.copyOf(warnings);
    }

    public int lyricCount() {
        return (int) tracks.stream().filter(Track::hasLyrics).count();
    }
}
