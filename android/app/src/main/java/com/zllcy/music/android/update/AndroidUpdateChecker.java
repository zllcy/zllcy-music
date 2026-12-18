package com.zllcy.music.android.update;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zllcy.music.AppVersion;
import com.zllcy.music.net.HttpTransport;
import com.zllcy.music.net.RequestTimeoutException;
import com.zllcy.music.util.TextUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Android 端更新检查：读取 GitHub 最新正式 Release，与当前版本比较，
 * 并从中挑选适用于 Android 的 APK 下载地址。
 */
public final class AndroidUpdateChecker {

    public static final String LATEST_RELEASE_API =
            "https://api.github.com/repos/zllcy/zllcy-music/releases/latest";
    public static final String RELEASES_PAGE_URL =
            "https://github.com/zllcy/zllcy-music/releases";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpTransport transport;

    public AndroidUpdateChecker(HttpTransport transport) {
        this.transport = transport;
    }

    public record Release(String version, String tagName, String releaseUrl, String notes,
                          String apkUrl, String apkName, long apkSize) {
        /** 发布页是否附带可直接下载的 Android APK。 */
        public boolean hasApk() {
            return !TextUtils.isBlank(apkUrl);
        }
    }

    /** 检查是否有比当前版本更新的正式版。 */
    public Optional<Release> checkForUpdate() throws IOException, InterruptedException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "application/vnd.github+json");
        headers.put("User-Agent", "ZLLCY-MUSIC/" + AppVersion.get());
        HttpTransport.Request request = new HttpTransport.Request(
                URI.create(LATEST_RELEASE_API), "GET", headers, null, Duration.ofSeconds(20));
        HttpTransport.Response response;
        try {
            response = transport.send(request);
        } catch (RequestTimeoutException e) {
            throw new IOException("连接 GitHub 超时", e);
        } catch (IOException e) {
            throw new IOException("无法连接 GitHub，请检查网络", e);
        }
        try (HttpTransport.Response current = response) {
            int status = current.statusCode();
            if (status == 404) {
                throw new IOException("没有找到已发布的版本");
            }
            if (status == 403 || status == 429) {
                throw new IOException("GitHub 请求过于频繁，请稍后重试");
            }
            if (status != 200) {
                throw new IOException("检查更新失败（HTTP " + status + "）");
            }
            String body;
            try {
                body = new String(readBody(current.body()), StandardCharsets.UTF_8);
            } catch (RequestTimeoutException e) {
                throw new IOException("连接 GitHub 超时", e);
            }
            JsonNode root;
            try {
                root = JSON.readTree(body);
            } catch (IOException e) {
                throw new IOException("无法解析更新信息", e);
            }
            if (root == null || root.isMissingNode()) {
                throw new IOException("更新信息为空");
            }
            if (root.path("draft").asBoolean(false) || root.path("prerelease").asBoolean(false)) {
                throw new IOException("当前没有可用的正式版本");
            }
            String tagName = TextUtils.strip(root.path("tag_name").asText(""));
            String version = normalizeVersion(tagName);
            if (TextUtils.isBlank(version)) {
                throw new IOException("更新信息缺少版本号");
            }
            String releaseUrl = TextUtils.strip(root.path("html_url").asText(""));
            if (TextUtils.isBlank(releaseUrl)) {
                releaseUrl = RELEASES_PAGE_URL;
            }
            String notes = root.path("body").asText("");
            ApkAsset apk = selectApkAsset(root.path("assets"));
            Release latest = new Release(version, tagName, releaseUrl, notes,
                    apk.url(), apk.name(), apk.size());
            return compareVersions(version, AppVersion.get()) > 0
                    ? Optional.of(latest)
                    : Optional.empty();
        }
    }

    private record ApkAsset(String url, String name, long size) {
        static final ApkAsset NONE = new ApkAsset("", "", 0L);
    }

    /** 从 Release 附件中选择 Android APK，优先 universal 构建。 */
    private static ApkAsset selectApkAsset(JsonNode assets) {
        if (assets == null || !assets.isArray()) {
            return ApkAsset.NONE;
        }
        ApkAsset best = ApkAsset.NONE;
        int bestScore = -1;
        for (JsonNode asset : assets) {
            String name = TextUtils.strip(asset.path("name").asText(""));
            String url = TextUtils.strip(asset.path("browser_download_url").asText(""));
            if (name.isEmpty() || url.isEmpty()) {
                continue;
            }
            String lower = name.toLowerCase(Locale.ROOT);
            if (!lower.endsWith(".apk")) {
                continue;
            }
            int score = 0;
            if (lower.contains("android")) {
                score += 2;
            }
            if (lower.contains("universal")) {
                score += 1;
            }
            if (score <= bestScore) {
                continue;
            }
            long size = Math.max(0L, asset.path("size").asLong(0L));
            best = new ApkAsset(url, name, size);
            bestScore = score;
        }
        return best;
    }

    private static byte[] readBody(InputStream input) throws IOException {
        if (input == null) {
            return new byte[0];
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) >= 0) {
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    static String normalizeVersion(String value) {
        if (value == null) {
            return "";
        }
        String version = TextUtils.strip(value);
        if (version.startsWith("v") || version.startsWith("V")) {
            version = version.substring(1);
        }
        return TextUtils.strip(version);
    }

    /** 按数字段比较版本号，足以处理 v1.2.0 与 v1.10.0 等正式版本。 */
    static int compareVersions(String first, String second) {
        String[] left = normalizeVersion(first).split("[.\\-+]", -1);
        String[] right = normalizeVersion(second).split("[.\\-+]", -1);
        int length = Math.max(left.length, right.length);
        for (int i = 0; i < length; i++) {
            int a = i < left.length ? leadingNumber(left[i]) : 0;
            int b = i < right.length ? leadingNumber(right[i]) : 0;
            if (a != b) {
                return Integer.compare(a, b);
            }
        }
        return 0;
    }

    private static int leadingNumber(String part) {
        int end = 0;
        while (end < part.length() && Character.isDigit(part.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(part.substring(0, end));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
