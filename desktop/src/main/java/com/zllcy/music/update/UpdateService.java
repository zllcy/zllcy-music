package com.zllcy.music.update;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zllcy.music.AppVersion;
import com.zllcy.music.config.AppPaths;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 基于 GitHub Releases 的自动更新服务。
 *
 * <p>只负责版本检查、更新包下载校验、解压暂存和启动替换脚本；界面状态由应用外壳管理。
 * 替换流程：应用退出后由 PowerShell 脚本备份并替换程序目录，失败时自动回滚并重启旧版本。
 * 用户数据保存在 {@code ~/.zllcy-music}，不随程序目录替换。</p>
 */
public final class UpdateService {

    private static final String REPOSITORY = "zllcy/zllcy-music";
    private static final String LATEST_RELEASE_API =
            "https://api.github.com/repos/" + REPOSITORY + "/releases/latest";
    private static final String APP_NAME = "ZLLCY MUSIC";
    private static final String EXE_NAME = APP_NAME + ".exe";
    private static final String RESULT_FILE = "update-result.txt";
    private static final String HELPER_FILE = "apply-update.ps1";
    private static final String HELPER_LOG = "update-helper.log";
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final int DOWNLOAD_ATTEMPTS = 8;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String apiUrl;
    private final HttpClient http;

    public UpdateService() {
        this(LATEST_RELEASE_API);
    }

    UpdateService(String apiUrl) {
        this.apiUrl = apiUrl;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /** 检查是否有比当前版本更新的正式版。 */
    public Optional<UpdateInfo> checkForUpdate() throws IOException, InterruptedException {
        UpdateInfo latest = fetchLatestRelease();
        return compareVersions(latest.version(), AppVersion.get()) > 0
                ? Optional.of(latest)
                : Optional.empty();
    }

    /** 读取 GitHub 最新正式版本；没有可用的 Windows 便携包时抛出异常。 */
    public UpdateInfo fetchLatestRelease() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(apiUrl))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ZLLCY-MUSIC/" + AppVersion.get())
                .GET()
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new IOException("连接 GitHub 超时", e);
        } catch (IOException e) {
            throw new IOException("无法连接 GitHub，请检查网络", e);
        }
        int status = response.statusCode();
        if (status == 404) {
            throw new IOException("没有找到已发布的版本");
        }
        if (status == 403 || status == 429) {
            throw new IOException("GitHub 请求过于频繁，请稍后重试");
        }
        if (status != 200) {
            throw new IOException("检查更新失败（HTTP " + status + "）");
        }

        JsonNode root;
        try {
            root = JSON.readTree(response.body());
        } catch (IOException e) {
            throw new IOException("无法解析更新信息", e);
        }
        if (root == null || root.isMissingNode()) {
            throw new IOException("更新信息为空");
        }
        if (root.path("draft").asBoolean(false) || root.path("prerelease").asBoolean(false)) {
            throw new IOException("当前没有可用的正式版本");
        }

        String tagName = root.path("tag_name").asText("").strip();
        String version = normalizeVersion(tagName);
        if (version.isBlank()) {
            throw new IOException("更新信息缺少版本号");
        }
        JsonNode asset = null;
        for (JsonNode candidate : root.path("assets")) {
            String name = candidate.path("name").asText("").strip();
            if (isWindowsPortableAsset(name, version)) {
                asset = candidate;
                break;
            }
        }
        if (asset == null) {
            throw new IOException("最新版本没有找到 Windows 便携包");
        }

        String downloadUrl = asset.path("browser_download_url").asText("").strip();
        URI downloadUri;
        try {
            downloadUri = URI.create(downloadUrl);
        } catch (IllegalArgumentException e) {
            throw new IOException("更新包下载地址无效", e);
        }
        if (!"https".equalsIgnoreCase(downloadUri.getScheme())) {
            throw new IOException("更新包下载地址必须使用 HTTPS");
        }
        String assetName = asset.path("name").asText("").strip();
        String digest = normalizeSha256(asset.path("digest").asText("").strip());
        long size = asset.path("size").asLong(0);
        String releaseUrl = root.path("html_url").asText("").strip();
        String notes = root.path("body").asText("");
        return new UpdateInfo(version, tagName, releaseUrl, assetName, downloadUrl,
                digest, size, notes);
    }

    /**
     * 下载更新包并校验 SHA-256，成功返回本地 zip 路径；失败会清理未完成的临时文件。
     */
    public Path download(UpdateInfo info, ProgressListener listener)
            throws IOException, InterruptedException {
        if (info.sha256() == null || info.sha256().isBlank()) {
            throw new IOException("更新包缺少 SHA-256 校验信息，无法自动更新");
        }
        URI uri;
        try {
            uri = URI.create(info.downloadUrl());
        } catch (IllegalArgumentException e) {
            throw new IOException("更新包下载地址无效", e);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("更新包下载地址必须使用 HTTPS");
        }

        Path updatesDir = AppPaths.updatesDirectory();
        Files.createDirectories(updatesDir);
        String fileName = "ZLLCY-MUSIC-" + safeVersion(info.version()) + "-windows-x64.zip";
        Path target = updatesDir.resolve(fileName);
        Path part = updatesDir.resolve(fileName + ".part");
        Files.deleteIfExists(part);
        long expectedSize = info.size();
        long downloaded = 0;
        IOException lastError = null;
        boolean completed = false;
        for (int attempt = 1; attempt <= DOWNLOAD_ATTEMPTS; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                deleteQuietly(part);
                throw new InterruptedException("更新下载已中断");
            }
            if (attempt > 1) {
                try {
                    Thread.sleep(Math.min(1000L * attempt, 5000L));
                } catch (InterruptedException e) {
                    deleteQuietly(part);
                    throw e;
                }
            }
            HttpURLConnection connection = null;
            try {
                long offset = Files.exists(part) ? Files.size(part) : 0;
                if (expectedSize > 0 && offset >= expectedSize) {
                    deleteQuietly(part);
                    offset = 0;
                }
                connection = openDownloadConnection(uri, offset);
                int status = connection.getResponseCode();
                long total;
                boolean append;
                if (status == 206) {
                    long[] range = parseContentRange(connection.getHeaderField("Content-Range"));
                    if (range == null || range[0] != offset) {
                        throw new IOException("服务器返回的分段数据无效");
                    }
                    if (range[1] > 0) {
                        total = range[1];
                        expectedSize = range[1];
                    } else {
                        total = expectedSize;
                    }
                    append = offset > 0;
                } else {
                    if (offset > 0) {
                        // 服务器不支持断点续传时从头下载。
                        deleteQuietly(part);
                        offset = 0;
                    }
                    total = connection.getContentLengthLong();
                    if (total <= 0) {
                        total = expectedSize;
                    }
                    append = false;
                }
                downloaded = offset;
                long step = total > 0 ? Math.max(1, total / 100) : 512 * 1024;
                long lastNotified = offset - step;
                try (InputStream input = connection.getInputStream();
                     OutputStream output = Files.newOutputStream(part,
                             StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                             append ? StandardOpenOption.APPEND
                                     : StandardOpenOption.TRUNCATE_EXISTING)) {
                    byte[] buffer = new byte[BUFFER_SIZE];
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        output.write(buffer, 0, read);
                        downloaded += read;
                        if (listener != null
                                && (downloaded - lastNotified >= step
                                || (total > 0 && downloaded >= total))) {
                            lastNotified = downloaded;
                            listener.onProgress(downloaded, total);
                        }
                    }
                }
                if (total > 0 && downloaded < total) {
                    lastError = new IOException("更新下载不完整，请重试");
                    continue;
                }
                completed = true;
                break;
            } catch (SocketTimeoutException e) {
                lastError = new IOException("下载更新超时，请检查网络后重试", e);
            } catch (IOException e) {
                lastError = e;
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
        if (!completed) {
            deleteQuietly(part);
            throw lastError != null ? lastError : new IOException("下载更新失败，请重试");
        }
        if (expectedSize > 0 && Files.size(part) != expectedSize) {
            deleteQuietly(part);
            throw new IOException("更新下载不完整，请重试");
        }
        String actual = sha256(part);
        if (!actual.equalsIgnoreCase(info.sha256())) {
            deleteQuietly(part);
            throw new IOException("更新包 SHA-256 校验失败");
        }
        if (listener != null) {
            long total = expectedSize > 0 ? expectedSize : Files.size(part);
            listener.onProgress(total, total);
        }
        moveReplacing(part, target);
        return target;
    }

    /** 手动跟随 HTTPS 重定向；offset 大于 0 时尝试断点续传。 */
    private static HttpURLConnection openDownloadConnection(URI uri, long offset)
            throws IOException {
        URI current = uri;
        for (int redirects = 0; redirects <= 5; redirects++) {
            HttpURLConnection connection = (HttpURLConnection) current.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(60_000);
            connection.setRequestProperty("User-Agent", "ZLLCY-MUSIC/" + AppVersion.get());
            connection.setRequestProperty("Accept", "application/octet-stream");
            if (offset > 0) {
                connection.setRequestProperty("Range", "bytes=" + offset + "-");
            }
            int status;
            try {
                status = connection.getResponseCode();
            } catch (SocketTimeoutException e) {
                connection.disconnect();
                throw new IOException("连接下载服务器超时", e);
            } catch (IOException e) {
                connection.disconnect();
                throw new IOException("无法连接下载服务器，请检查网络", e);
            }
            if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null || location.isBlank()) {
                    throw new IOException("更新包下载地址重定向无效");
                }
                try {
                    current = current.resolve(location.strip());
                } catch (IllegalArgumentException e) {
                    throw new IOException("更新包下载地址重定向无效", e);
                }
                if (!"https".equalsIgnoreCase(current.getScheme())) {
                    throw new IOException("更新包下载地址必须使用 HTTPS");
                }
                continue;
            }
            if (status != 200 && status != 206) {
                try {
                    InputStream error = connection.getErrorStream();
                    if (error != null) {
                        error.close();
                    }
                } catch (IOException ignored) {
                    // 释放错误响应体。
                }
                connection.disconnect();
                throw new IOException("下载更新失败（HTTP " + status + "）");
            }
            return connection;
        }
        throw new IOException("更新包下载重定向次数过多");
    }

    /** 解析 Content-Range: bytes start-end/total，total 未知时返回 -1。 */
    private static long[] parseContentRange(String value) {
        if (value == null) {
            return null;
        }
        String text = value.strip();
        if (!text.regionMatches(true, 0, "bytes ", 0, 6)) {
            return null;
        }
        String spec = text.substring(6);
        int dash = spec.indexOf('-');
        int slash = spec.indexOf('/');
        if (dash <= 0 || slash <= dash) {
            return null;
        }
        try {
            long start = Long.parseLong(spec.substring(0, dash).trim());
            String totalText = spec.substring(slash + 1).trim();
            long total = "*".equals(totalText) ? -1 : Long.parseLong(totalText);
            return new long[]{start, total};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String sha256(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("当前运行环境不支持 SHA-256 校验", e);
        }
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = input.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * 把更新包解压到用户数据目录下的暂存目录，并确认其中包含可替换的便携版内容。
     */
    public PreparedUpdate prepare(UpdateInfo info, Path zipFile) throws IOException {
        Optional<Path> appDirectory = packagedAppDirectory();
        if (appDirectory.isEmpty()) {
            throw new IOException("当前不是打包版本，无法自动安装更新");
        }
        if (!Files.isRegularFile(zipFile)) {
            throw new IOException("更新包不存在，请重新下载");
        }
        Path updatesDir = AppPaths.updatesDirectory();
        Files.createDirectories(updatesDir);
        Path stagingRoot = updatesDir.resolve("staging-" + safeVersion(info.version()));
        deleteRecursively(stagingRoot);
        Files.createDirectories(stagingRoot);
        try {
            extractZip(zipFile, stagingRoot);
            Path stagedApp = findStagedApp(stagingRoot);
            if (stagedApp == null) {
                throw new IOException("更新包内容不完整");
            }
            return new PreparedUpdate(info, stagingRoot, stagedApp, appDirectory.get(), zipFile);
        } catch (IOException e) {
            try {
                deleteRecursively(stagingRoot);
            } catch (IOException ignored) {
                // 保留原始错误。
            }
            throw e;
        }
    }

    /**
     * 启动隐藏的 PowerShell 脚本，等待当前进程退出后替换程序文件并重新启动应用。
     * 调用方需要在方法返回成功后尽快退出应用。
     */
    public void launchInstaller(PreparedUpdate prepared) throws IOException {
        Optional<Path> currentApp = packagedAppDirectory();
        if (currentApp.isEmpty()) {
            throw new IOException("当前不是打包版本，无法自动更新");
        }
        Path appDir = prepared.appDirectory();
        if (!appDir.equals(currentApp.get()) || !Files.isDirectory(appDir)) {
            throw new IOException("应用目录已变化，请重新下载更新");
        }
        Path updatesDir = AppPaths.updatesDirectory();
        Files.createDirectories(updatesDir);
        Path script = updatesDir.resolve(HELPER_FILE);
        Files.writeString(script, HELPER_SCRIPT, StandardCharsets.UTF_8);
        Path resultFile = updateResultFile();
        Files.deleteIfExists(resultFile);

        List<String> command = new ArrayList<>();
        command.add(resolvePowerShell());
        command.addAll(List.of(
                "-NoProfile",
                "-WindowStyle", "Hidden",
                "-Command", buildHelperCommand(script,
                        appDir,
                        prepared.stagedAppDirectory(),
                        prepared.stagingRoot(),
                        prepared.zipFile(),
                        prepared.info().version(),
                        resultFile)));
        ProcessBuilder builder = new ProcessBuilder(command);
        // 工作目录不能位于即将被替换的程序目录内，否则旧目录可能无法改名或删除。
        builder.directory(updatesDir.toFile());
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.redirectError(ProcessBuilder.Redirect.appendTo(
                updatesDir.resolve(HELPER_LOG).toFile()));
        Process process = builder.start();
        try {
            if (process.waitFor(800, TimeUnit.MILLISECONDS)) {
                throw new IOException("无法启动更新程序，请稍后重试");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("更新被中断", e);
        }
    }

    /**
     * 通过 -Command 在内存中执行脚本内容，不依赖系统 PowerShell 脚本执行策略。
     */
    private static String buildHelperCommand(Path script, Path appDir, Path stagedDir,
            Path stagingRoot, Path zipPath, String version, Path resultFile) {
        return "& ([ScriptBlock]::Create([System.IO.File]::ReadAllText(" + psQuote(script.toString())
                + "))) -AppPid " + ProcessHandle.current().pid()
                + " -AppDir " + psQuote(appDir.toString())
                + " -StagedDir " + psQuote(stagedDir.toString())
                + " -StagingRoot " + psQuote(stagingRoot.toString())
                + " -ZipPath " + psQuote(zipPath.toString())
                + " -ExeName " + psQuote(EXE_NAME)
                + " -Version " + psQuote(version)
                + " -ResultFile " + psQuote(resultFile.toString());
    }

    private static String psQuote(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    /** 保存替换脚本执行结果的文件；下次启动时由应用读取并提示。 */
    public static Path updateResultFile() {
        return AppPaths.updatesDirectory().resolve(RESULT_FILE);
    }

    /** 当前是否为 jpackage 生成的便携版或安装版；开发环境返回空。 */
    public static Optional<Path> packagedAppDirectory() {
        Optional<String> command = ProcessHandle.current().info().command();
        if (command.isPresent()) {
            try {
                String raw = command.get().strip();
                if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length() > 1) {
                    raw = raw.substring(1, raw.length() - 1);
                }
                Path executable = Path.of(raw).toAbsolutePath().normalize();
                if (executable.getFileName() != null
                        && executable.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe")) {
                    Path dir = executable.getParent();
                    if (isApplicationDirectory(dir)) {
                        return Optional.of(dir);
                    }
                }
            } catch (InvalidPathException ignored) {
                // 继续尝试根据类路径推断。
            }
        }
        try {
            Path location = Path.of(UpdateService.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
            if (Files.isRegularFile(location) && location.getParent() != null
                    && location.getParent().getParent() != null) {
                Path appDir = location.getParent().getParent();
                if (isApplicationDirectory(appDir)) {
                    return Optional.of(appDir);
                }
            }
        } catch (Exception ignored) {
            // 无法定位程序目录时按开发环境处理。
        }
        return Optional.empty();
    }

    public boolean canInstall() {
        return packagedAppDirectory().isPresent();
    }

    public interface ProgressListener {
        void onProgress(long downloaded, long total);
    }

    /** 已完成下载并解压的更新，可由替换脚本直接使用。 */
    public record PreparedUpdate(
            UpdateInfo info,
            Path stagingRoot,
            Path stagedAppDirectory,
            Path appDirectory,
            Path zipFile
    ) {
    }

    /**
     * 判断附件是否为当前版本的 Windows 便携包。
     * 兼容当前的 ZLLCY-MUSIC-... 命名，以及旧版的 ZLLCY MUSIC-...（GitHub 上传后可能变为 ZLLCY.MUSIC-...）。
     */
    static boolean isWindowsPortableAsset(String assetName, String version) {
        if (assetName == null || version == null) {
            return false;
        }
        String lowerName = assetName.strip().toLowerCase(Locale.ROOT);
        String suffix = ("-" + version.strip() + "-windows-x64.zip").toLowerCase(Locale.ROOT);
        if (!lowerName.endsWith(suffix)) {
            return false;
        }
        String prefix = lowerName.substring(0, lowerName.length() - suffix.length());
        String compact = prefix.replaceAll("[\\s._-]+", "");
        return "zllcymusic".equals(compact);
    }

    static String normalizeVersion(String value) {
        if (value == null) {
            return "";
        }
        String version = value.strip();
        if (version.startsWith("v") || version.startsWith("V")) {
            version = version.substring(1);
        }
        return version.strip();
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

    private static String normalizeSha256(String digest) {
        String value = digest == null ? "" : digest.strip();
        if (value.toLowerCase(Locale.ROOT).startsWith("sha256:")) {
            value = value.substring("sha256:".length()).strip();
        }
        return value.matches("[0-9a-fA-F]{64}") ? value : "";
    }

    private static String safeVersion(String version) {
        return normalizeVersion(version).replaceAll("[^0-9A-Za-z._-]", "_");
    }

    private static boolean isApplicationDirectory(Path dir) {
        if (dir == null || !Files.isDirectory(dir)
                || !Files.isDirectory(dir.resolve("app"))
                || !Files.isDirectory(dir.resolve("runtime"))) {
            return false;
        }
        if (Files.isRegularFile(dir.resolve(EXE_NAME))) {
            return true;
        }
        try (Stream<Path> children = Files.list(dir)) {
            return children.anyMatch(path -> Files.isRegularFile(path)
                    && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe"));
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean isDistribution(Path dir) {
        return Files.isRegularFile(dir.resolve(EXE_NAME))
                && Files.isDirectory(dir.resolve("app"))
                && Files.isDirectory(dir.resolve("runtime"));
    }

    private static Path findStagedApp(Path stagingRoot) throws IOException {
        if (isDistribution(stagingRoot)) {
            return stagingRoot;
        }
        try (Stream<Path> children = Files.list(stagingRoot)) {
            for (Path child : (Iterable<Path>) children::iterator) {
                if (Files.isDirectory(child) && isDistribution(child)) {
                    return child;
                }
            }
        }
        return null;
    }

    private static void extractZip(Path zipFile, Path targetDirectory) throws IOException {
        Path normalizedTarget = targetDirectory.toAbsolutePath().normalize();
        try (ZipInputStream zip = new ZipInputStream(
                new BufferedInputStream(Files.newInputStream(zipFile), BUFFER_SIZE))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName() == null ? "" : entry.getName().replace('\\', '/');
                if (name.isBlank()) {
                    zip.closeEntry();
                    continue;
                }
                if (name.startsWith("/") || name.matches("^[A-Za-z]:.*")) {
                    throw new IOException("更新包包含非法路径");
                }
                Path target = normalizedTarget.resolve(name).normalize();
                if (!target.startsWith(normalizedTarget)) {
                    throw new IOException("更新包包含非法路径");
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Path parent = target.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    try (OutputStream output = Files.newOutputStream(target,
                            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.WRITE)) {
                        byte[] buffer = new byte[BUFFER_SIZE];
                        int read;
                        while ((read = zip.read(buffer)) != -1) {
                            output.write(buffer, 0, read);
                        }
                    }
                }
                zip.closeEntry();
            }
        }
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            List<Path> paths = stream.sorted(Comparator.reverseOrder()).toList();
            for (Path path : paths) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // 清理临时文件失败不影响主流程。
        }
    }

    private static String resolvePowerShell() {
        String systemRoot = System.getenv("SystemRoot");
        if (systemRoot != null && !systemRoot.isBlank()) {
            Path path = Path.of(systemRoot, "System32", "WindowsPowerShell", "v1.0",
                    "powershell.exe");
            if (Files.isRegularFile(path)) {
                return path.toString();
            }
        }
        return "powershell.exe";
    }

    /** 替换脚本保持纯 ASCII，避免 Windows PowerShell 5.1 的编码兼容问题。 */
    private static final String HELPER_SCRIPT = """
            param(
                [Parameter(Mandatory=$true)][int]$AppPid,
                [Parameter(Mandatory=$true)][string]$AppDir,
                [Parameter(Mandatory=$true)][string]$StagedDir,
                [Parameter(Mandatory=$true)][string]$StagingRoot,
                [Parameter(Mandatory=$true)][string]$ZipPath,
                [Parameter(Mandatory=$true)][string]$ExeName,
                [Parameter(Mandatory=$true)][string]$Version,
                [Parameter(Mandatory=$true)][string]$ResultFile
            )
            $ErrorActionPreference = 'Stop'

            function Write-Result([string]$Text) {
                try {
                    $encoding = New-Object System.Text.UTF8Encoding($false)
                    [System.IO.File]::WriteAllText($ResultFile, $Text, $encoding)
                } catch { }
            }

            try {
                $deadline = (Get-Date).AddSeconds(60)
                while ((Get-Date) -lt $deadline) {
                    if (-not (Get-Process -Id $AppPid -ErrorAction SilentlyContinue)) { break }
                    Start-Sleep -Milliseconds 200
                }
                if (Get-Process -Id $AppPid -ErrorAction SilentlyContinue) {
                    throw 'The application did not exit in time.'
                }
                if (-not (Test-Path -LiteralPath $AppDir -PathType Container)) {
                    throw 'The application directory is missing.'
                }
                if (-not (Test-Path -LiteralPath $StagedDir -PathType Container)) {
                    throw 'The staged update directory is missing.'
                }
                if (-not (Test-Path -LiteralPath (Join-Path $StagedDir $ExeName) -PathType Leaf)) {
                    throw 'The staged update is incomplete.'
                }

                $backupDir = Join-Path $env:TEMP ('zllcy-music-backup-' + [Guid]::NewGuid().ToString('N'))
                New-Item -ItemType Directory -Force -Path $backupDir | Out-Null
                $backedUp = New-Object System.Collections.Generic.List[object]
                $installed = New-Object System.Collections.Generic.List[string]
                try {
                    foreach ($item in @(Get-ChildItem -LiteralPath $StagedDir -Force)) {
                        $target = Join-Path $AppDir $item.Name
                        if (Test-Path -LiteralPath $target) {
                            $backup = Join-Path $backupDir $item.Name
                            Move-Item -LiteralPath $target -Destination $backup -Force
                            $backedUp.Add([pscustomobject]@{ Target = $target; Backup = $backup })
                        }
                        $installed.Add($target)
                        Move-Item -LiteralPath $item.FullName -Destination $target -Force
                    }
                } catch {
                    foreach ($target in $installed) {
                        try {
                            if (Test-Path -LiteralPath $target) {
                                Remove-Item -LiteralPath $target -Recurse -Force -ErrorAction SilentlyContinue
                            }
                        } catch { }
                    }
                    for ($i = $backedUp.Count - 1; $i -ge 0; $i--) {
                        $entry = $backedUp[$i]
                        try {
                            if (Test-Path -LiteralPath $entry.Backup) {
                                Move-Item -LiteralPath $entry.Backup -Destination $entry.Target -Force
                            }
                        } catch { }
                    }
                    try { Remove-Item -LiteralPath $backupDir -Recurse -Force -ErrorAction SilentlyContinue } catch { }
                    throw
                }

                Remove-Item -LiteralPath $backupDir -Recurse -Force -ErrorAction SilentlyContinue
                try { Remove-Item -LiteralPath $StagingRoot -Recurse -Force -ErrorAction SilentlyContinue } catch { }
                try { Remove-Item -LiteralPath $ZipPath -Force -ErrorAction SilentlyContinue } catch { }
                Write-Result ('OK ' + $Version)
                Start-Process -FilePath (Join-Path $AppDir $ExeName) -WorkingDirectory $AppDir
            } catch {
                $message = $_.Exception.Message.Replace("`r", " ").Replace("`n", " ")
                Write-Result ('FAILED ' + $Version + ' ' + $message)
                try {
                    $exe = Join-Path $AppDir $ExeName
                    if (Test-Path -LiteralPath $exe) {
                        Start-Process -FilePath $exe -WorkingDirectory $AppDir
                    }
                } catch { }
                exit 1
            }
            """;
}
