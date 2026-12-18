package com.zllcy.music.update;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateServiceTest {

    @Test
    void windowsPortableAssetMatchesCommonNameSeparators() {
        assertTrue(UpdateService.isWindowsPortableAsset(
                "ZLLCY MUSIC-2.0.1-windows-x64.zip", "2.0.1"));
        assertTrue(UpdateService.isWindowsPortableAsset(
                "ZLLCY.MUSIC-2.0.1-windows-x64.zip", "2.0.1"));
        assertTrue(UpdateService.isWindowsPortableAsset(
                "ZLLCY-MUSIC-2.0.1-windows-x64.zip", "2.0.1"));
        assertTrue(UpdateService.isWindowsPortableAsset(
                "zllcy.music-2.0.1-windows-x64.zip", "2.0.1"));
    }

    @Test
    void windowsPortableAssetRejectsOtherFilesAndVersions() {
        assertFalse(UpdateService.isWindowsPortableAsset(
                "ZLLCY.MUSIC-2.0.1-android-universal.apk", "2.0.1"));
        assertFalse(UpdateService.isWindowsPortableAsset(
                "ZLLCY.MUSIC-2.0.0-windows-x64.zip", "2.0.1"));
        assertFalse(UpdateService.isWindowsPortableAsset(
                "other-2.0.1-windows-x64.zip", "2.0.1"));
        assertFalse(UpdateService.isWindowsPortableAsset(null, "2.0.1"));
    }

    @Test
    void fetchLatestReleaseAcceptsGitHubDotAssetName() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String sha256 = "0".repeat(64);
        String json = """
                {
                  "tag_name": "v2.0.1",
                  "draft": false,
                  "prerelease": false,
                  "html_url": "https://github.com/zllcy/zllcy-music/releases/tag/v2.0.1",
                  "body": "release notes",
                  "assets": [
                    {
                      "name": "ZLLCY.MUSIC-2.0.1-android-universal.apk",
                      "browser_download_url": "https://github.com/zllcy/zllcy-music/releases/download/v2.0.1/ZLLCY.MUSIC-2.0.1-android-universal.apk",
                      "digest": "sha256:%s",
                      "size": 100
                    },
                    {
                      "name": "ZLLCY-MUSIC-2.0.1-windows-x64.zip",
                      "browser_download_url": "https://github.com/zllcy/zllcy-music/releases/download/v2.0.1/ZLLCY-MUSIC-2.0.1-windows-x64.zip",
                      "digest": "sha256:%s",
                      "size": 200
                    }
                  ]
                }
                """.formatted(sha256, sha256);
        server.createContext("/latest", exchange -> {
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        try {
            String apiUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/latest";
            UpdateInfo info = new UpdateService(apiUrl).fetchLatestRelease();

            assertEquals("2.0.1", info.version());
            assertEquals("ZLLCY-MUSIC-2.0.1-windows-x64.zip", info.assetName());
            assertEquals(sha256, info.sha256());
            assertEquals(200, info.size());
        } finally {
            server.stop(0);
        }
    }
}
