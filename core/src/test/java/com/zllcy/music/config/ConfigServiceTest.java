package com.zllcy.music.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigServiceTest {

    @Test
    void appDataPathsExposeExpectedLayoutAndCreateDirectories(@TempDir Path tempDir) throws Exception {
        Path home = tempDir.resolve("nested").resolve("zllcy-home");
        AppDataPaths paths = new AppDataPaths(home);

        assertEquals(home.toAbsolutePath().normalize(), paths.home());
        assertEquals(paths.home().resolve("config.json"), paths.configFile());
        assertEquals(paths.home().resolve("library-cache.json"), paths.libraryCacheFile());
        assertEquals(paths.home().resolve("webdav-cache.json"), paths.webdavCacheFile());
        assertEquals(paths.home().resolve("covers"), paths.coversDirectory());
        assertEquals(paths.home().resolve("remote-lyrics"), paths.remoteLyricsDirectory());
        assertEquals(paths.home().resolve("remote-covers"), paths.remoteCoversDirectory());
        assertEquals(paths.home().resolve("audio-cache"), paths.audioCacheDirectory());
        assertEquals(paths.home().resolve("updates"), paths.updatesDirectory());

        paths.ensureDirectories();
        assertTrue(Files.isDirectory(paths.home()));
        assertTrue(Files.isDirectory(paths.coversDirectory()));
        assertTrue(Files.isDirectory(paths.remoteLyricsDirectory()));
        assertTrue(Files.isDirectory(paths.remoteCoversDirectory()));
        assertTrue(Files.isDirectory(paths.audioCacheDirectory()));
    }

    @Test
    void missingConfigReturnsDefaultsAndCreatesDirectories(@TempDir Path tempDir) throws Exception {
        Path home = tempDir.resolve("home");
        AppDataPaths paths = new AppDataPaths(home);
        ConfigService service = new ConfigService(paths);

        AppConfig config = service.load();

        assertEquals("LOCAL", config.getSourceType());
        assertEquals("dark", config.getTheme());
        assertEquals("SHUFFLE", config.getPlaybackMode());
        assertTrue(config.getFavoriteLocations().isEmpty());
        assertTrue(Files.isDirectory(paths.coversDirectory()));
        assertTrue(Files.isDirectory(paths.audioCacheDirectory()));
    }

    @Test
    void saveAndLoadRoundTrip(@TempDir Path tempDir) throws Exception {
        AppDataPaths paths = new AppDataPaths(tempDir.resolve("home"));
        ConfigService service = new ConfigService(paths);

        AppConfig original = new AppConfig();
        original.setSourceType("WEBDAV");
        original.setLibraryDirectory("D:\\Music");
        original.setWebdavUrl("https://nas.example.com/dav");
        original.setWebdavUsername("demo-user");
        original.setWebdavPassword("demo-password");
        original.setWebdavRoot("Music/Library");
        original.setTheme("light");
        original.setVolume(0.42);
        original.setPlaybackMode("LOOP");
        original.setLastScanAt(1000L);
        original.setWebdavLastScanAt(2000L);
        original.setScanIntervalMinutes(60);
        original.setFavoriteLocations(List.of("file:///music/a.mp3", "https://nas.example.com/dav/b.flac"));

        service.save(original);

        assertTrue(Files.isRegularFile(paths.configFile()));
        assertFalse(Files.exists(paths.configFile().resolveSibling("config.json.tmp")));

        AppConfig loaded = new ConfigService(paths).load();
        assertEquals("WEBDAV", loaded.getSourceType());
        assertEquals("D:\\Music", loaded.getLibraryDirectory());
        assertEquals("https://nas.example.com/dav", loaded.getWebdavUrl());
        assertEquals("demo-user", loaded.getWebdavUsername());
        assertEquals("demo-password", loaded.getWebdavPassword());
        assertEquals("Music/Library", loaded.getWebdavRoot());
        assertEquals("light", loaded.getTheme());
        assertEquals(0.42, loaded.getVolume());
        assertEquals("LOOP", loaded.getPlaybackMode());
        assertEquals(1000L, loaded.getLastScanAt());
        assertEquals(2000L, loaded.getWebdavLastScanAt());
        assertEquals(60, loaded.getScanIntervalMinutes());
        assertEquals(List.of("file:///music/a.mp3", "https://nas.example.com/dav/b.flac"),
                loaded.getFavoriteLocations());
    }

    @Test
    void malformedConfigFallsBackToDefaults(@TempDir Path tempDir) throws Exception {
        AppDataPaths paths = new AppDataPaths(tempDir.resolve("home"));
        paths.ensureDirectories();
        Files.writeString(paths.configFile(), "{ not valid json");

        AppConfig config = new ConfigService(paths).load();

        assertEquals("LOCAL", config.getSourceType());
        assertEquals("dark", config.getTheme());
        assertEquals("SHUFFLE", config.getPlaybackMode());
        assertTrue(config.getFavoriteLocations().isEmpty());
    }
}
