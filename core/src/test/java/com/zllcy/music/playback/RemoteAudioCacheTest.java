package com.zllcy.music.playback;

import com.zllcy.music.model.Track;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteAudioCacheTest {

    private static Track track(String location, String format) {
        Track track = new Track();
        track.setLocation(location);
        track.setFormat(format);
        return track;
    }

    @Test
    void fileForIsStableAndUsesSafeExtension(@TempDir Path tempDir) {
        RemoteAudioCache cache = new RemoteAudioCache(tempDir);
        Track first = track("https://nas.example.com/music/a.FLAC", "FLAC");

        Path expected = cache.fileFor(first);
        assertEquals(cache.directory(), expected.getParent());
        assertTrue(expected.getFileName().toString().matches("[0-9a-f]{40}\\.flac"));
        assertEquals(expected, cache.fileFor(track("https://nas.example.com/music/a.FLAC", "FLAC")));
        assertNotEquals(expected, cache.fileFor(track("https://nas.example.com/music/b.FLAC", "FLAC")));

        // 无格式或格式包含非法字符时后缀回退为 audio。
        assertTrue(cache.fileFor(track("https://nas.example.com/a", "")).getFileName().toString().endsWith(".audio"));
        assertTrue(cache.fileFor(track("https://nas.example.com/a", "../mp3")).getFileName().toString().endsWith(".audio"));
    }

    @Test
    void sizeAndClearKeepCurrentTrackFile(@TempDir Path tempDir) throws Exception {
        RemoteAudioCache cache = new RemoteAudioCache(tempDir);
        assertEquals(0, cache.sizeBytes());

        Path current = tempDir.resolve("current.mp3");
        Path stale = tempDir.resolve("stale.flac");
        Path part = tempDir.resolve("in-progress.part");
        Files.writeString(current, "12345");
        Files.writeString(stale, "abcdefghij");
        Files.writeString(part, "xyz");
        assertEquals(18, cache.sizeBytes());

        RemoteAudioCache.ClearResult result = cache.clear(current);

        assertEquals(13, result.freedBytes());
        assertEquals(5, result.remainingBytes());
        assertEquals(2, result.removedFiles());
        assertTrue(result.keptCurrent());
        assertTrue(Files.isRegularFile(current));
        assertFalse(Files.exists(stale));
        assertFalse(Files.exists(part));
        assertEquals(5, cache.sizeBytes());

        RemoteAudioCache.ClearResult second = cache.clear(null);
        assertEquals(5, second.freedBytes());
        assertEquals(0, second.remainingBytes());
        assertEquals(1, second.removedFiles());
        assertFalse(second.keptCurrent());
        assertEquals(0, cache.sizeBytes());
    }

    @Test
    void clearOnMissingDirectoryReturnsEmptyResult(@TempDir Path tempDir) {
        RemoteAudioCache cache = new RemoteAudioCache(tempDir.resolve("missing"));
        RemoteAudioCache.ClearResult result = cache.clear(null);
        assertEquals(0, result.freedBytes());
        assertEquals(0, result.remainingBytes());
        assertEquals(0, result.removedFiles());
        assertFalse(result.keptCurrent());
    }

    @Test
    void isUsableChecksExistenceAndDeclaredSize(@TempDir Path tempDir) throws Exception {
        RemoteAudioCache cache = new RemoteAudioCache(tempDir);
        Path file = tempDir.resolve("song.mp3");
        Files.writeString(file, "123456");

        Track unknownSize = track("https://nas.example.com/song.mp3", "mp3");
        Track matching = track("https://nas.example.com/song.mp3", "mp3");
        matching.setFileSize(6);
        Track mismatched = track("https://nas.example.com/song.mp3", "mp3");
        mismatched.setFileSize(99);

        assertTrue(cache.isUsable(file, unknownSize));
        assertTrue(cache.isUsable(file, matching));
        assertFalse(cache.isUsable(file, mismatched));
        assertFalse(cache.isUsable(tempDir.resolve("missing.mp3"), unknownSize));
        assertFalse(cache.isUsable(tempDir, unknownSize));
    }

    @Test
    void touchUpdatesLastModifiedTime(@TempDir Path tempDir) throws Exception {
        RemoteAudioCache cache = new RemoteAudioCache(tempDir);
        Path file = tempDir.resolve("song.mp3");
        Files.writeString(file, "data");
        long old = System.currentTimeMillis() - 60_000;
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(old));

        cache.touch(file);

        assertTrue(Files.getLastModifiedTime(file).toMillis() > old);
        // 不存在的文件只忽略失败，不抛出异常。
        cache.touch(tempDir.resolve("missing.mp3"));
    }
}
