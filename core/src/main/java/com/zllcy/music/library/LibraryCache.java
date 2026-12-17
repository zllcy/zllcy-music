package com.zllcy.music.library;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.zllcy.music.model.Track;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class LibraryCache {

    public static final int CURRENT_VERSION = 1;

    private int version = CURRENT_VERSION;
    private long scannedAt;
    private String directory = "";
    private List<Track> tracks = new ArrayList<>();

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public long getScannedAt() {
        return scannedAt;
    }

    public void setScannedAt(long scannedAt) {
        this.scannedAt = scannedAt;
    }

    public String getDirectory() {
        return directory;
    }

    public void setDirectory(String directory) {
        this.directory = directory == null ? "" : directory;
    }

    public List<Track> getTracks() {
        return tracks;
    }

    public void setTracks(List<Track> tracks) {
        this.tracks = tracks == null ? new ArrayList<>() : tracks;
    }
}
