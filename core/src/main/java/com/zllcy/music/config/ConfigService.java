package com.zllcy.music.config;

import com.zllcy.music.util.TextUtils;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class ConfigService {

    private final AppDataPaths paths;
    private final ObjectMapper mapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private final Object writeLock = new Object();

    public ConfigService(AppDataPaths paths) {
        this.paths = paths;
    }

    public AppConfig load() {
        try {
            paths.ensureDirectories();
        } catch (IOException e) {
            System.err.println("Cannot create application data directory: " + e.getMessage());
        }

        Path configFile = paths.configFile();
        if (!Files.isRegularFile(configFile)) {
            return new AppConfig();
        }
        try {
            AppConfig config = mapper.readValue(configFile.toFile(), AppConfig.class);
            if (config == null) {
                return new AppConfig();
            }
            if (config.getTheme() == null || TextUtils.isBlank(config.getTheme())) {
                config.setTheme("dark");
            }
            if (config.getPlaybackMode() == null || TextUtils.isBlank(config.getPlaybackMode())) {
                config.setPlaybackMode("SHUFFLE");
            }
            return config;
        } catch (IOException e) {
            System.err.println("Cannot read config, using defaults: " + e.getMessage());
            return new AppConfig();
        }
    }

    public void save(AppConfig config) {
        synchronized (writeLock) {
            try {
                paths.ensureDirectories();
                Path target = paths.configFile();
                Path temp = target.resolveSibling(target.getFileName() + ".tmp");
                String json = mapper.writeValueAsString(config);
                Files.write(temp, json.getBytes(StandardCharsets.UTF_8));
                moveAtomically(temp, target);
            } catch (IOException e) {
                System.err.println("Cannot save config: " + e.getMessage());
            }
        }
    }

    public ObjectMapper mapper() {
        return mapper;
    }

    static void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
