package com.zllcy.music.android.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.util.Base64;

import com.zllcy.music.AppVersion;
import com.zllcy.music.net.HttpTransport;
import com.zllcy.music.net.RequestTimeoutException;
import com.zllcy.music.util.TextUtils;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 在应用内下载更新 APK，并在安装前校验包名、版本与签名是否匹配。 */
public final class AndroidUpdateDownloader {

    public interface ProgressListener {
        void onProgress(int percent);
    }

    private final Context context;
    private final HttpTransport transport;

    public AndroidUpdateDownloader(Context context, HttpTransport transport) {
        this.context = context.getApplicationContext();
        this.transport = transport;
    }

    /**
     * 下载并校验更新包，成功后返回已保存的 APK 文件。
     * 进度回调在后台线程执行，百分比范围为 0~100。
     */
    public File download(AndroidUpdateChecker.Release release, ProgressListener listener)
            throws IOException, InterruptedException {
        if (release == null || !release.hasApk()) {
            throw new IOException("当前版本未提供 Android 安装包");
        }
        File directory = UpdateApkStore.directory(context);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("无法创建更新目录");
        }
        File part = UpdateApkStore.partFile(context);
        File target = UpdateApkStore.apkFile(context);
        deleteQuietly(part);

        try {
            downloadTo(part, release, listener);
            verifyApk(part, release);
            if (target.exists() && !target.delete()) {
                throw new IOException("无法替换旧的更新包");
            }
            if (!part.renameTo(target)) {
                throw new IOException("无法保存更新包");
            }
            if (listener != null) {
                listener.onProgress(100);
            }
            return target;
        } catch (IOException | InterruptedException | RuntimeException error) {
            deleteQuietly(part);
            throw error;
        }
    }

    private void downloadTo(File part, AndroidUpdateChecker.Release release,
                            ProgressListener listener)
            throws IOException, InterruptedException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "application/octet-stream");
        headers.put("User-Agent", "ZLLCY-MUSIC/" + AppVersion.get());
        HttpTransport.Request request = new HttpTransport.Request(
                URI.create(release.apkUrl()), "GET", headers, null, Duration.ofSeconds(120));

        HttpTransport.Response response;
        try {
            response = transport.send(request);
        } catch (RequestTimeoutException error) {
            throw new IOException("连接下载服务器超时", error);
        } catch (IOException error) {
            throw new IOException("无法下载更新包，请检查网络", error);
        }

        try (HttpTransport.Response current = response) {
            int status = current.statusCode();
            if (status != 200) {
                throw new IOException("下载更新包失败（HTTP " + status + "）");
            }
            long total = release.apkSize();
            if (total <= 0) {
                total = parseLong(current.header("Content-Length"));
            }
            InputStream input = current.body();
            if (input == null) {
                throw new IOException("更新包响应为空");
            }
            long copied = 0;
            int lastPercent = -1;
            try (InputStream in = input;
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(part))) {
                byte[] buffer = new byte[16 * 1024];
                int read;
                while ((read = in.read(buffer)) >= 0) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedException("下载已取消");
                    }
                    if (read == 0) {
                        continue;
                    }
                    out.write(buffer, 0, read);
                    copied += read;
                    if (total > 0) {
                        int percent = (int) Math.min(99L, copied * 100L / total);
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            if (listener != null) {
                                listener.onProgress(percent);
                            }
                        }
                    }
                }
            } catch (RequestTimeoutException error) {
                throw new IOException("下载更新包超时", error);
            }
            if (copied <= 0) {
                throw new IOException("下载的更新包为空");
            }
            if (release.apkSize() > 0 && copied != release.apkSize()) {
                throw new IOException("更新包下载不完整");
            }
        }
    }

    private void verifyApk(File apk, AndroidUpdateChecker.Release release) throws IOException {
        PackageManager manager = context.getPackageManager();
        // Android 9+ 使用签名信息接口，旧版本回退到 signatures 字段。
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo archive = manager.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (archive == null) {
            throw new IOException("下载的文件不是有效的 Android 安装包");
        }
        if (!context.getPackageName().equals(archive.packageName)) {
            throw new IOException("下载的安装包不属于 ZLLCY MUSIC");
        }
        if (!TextUtils.isBlank(archive.versionName)
                && AndroidUpdateChecker.compareVersions(archive.versionName, release.version()) != 0) {
            throw new IOException("安装包版本与发布信息不一致");
        }
        PackageInfo current;
        try {
            current = manager.getPackageInfo(context.getPackageName(), flags);
        } catch (PackageManager.NameNotFoundException error) {
            throw new IOException("无法读取当前应用签名", error);
        }
        Set<String> expected = signatureSet(current);
        Set<String> actual = signatureSet(archive);
        if (expected.isEmpty() || !expected.equals(actual)) {
            throw new IOException("安装包签名与当前版本不一致");
        }
    }

    private static Set<String> signatureSet(PackageInfo info) {
        Signature[] signatures = signaturesOf(info);
        Set<String> result = new HashSet<>();
        if (signatures != null) {
            for (Signature signature : signatures) {
                if (signature != null) {
                    result.add(Base64.encodeToString(signature.toByteArray(), Base64.NO_WRAP));
                }
            }
        }
        return result;
    }

    @SuppressWarnings("deprecation")
    private static Signature[] signaturesOf(PackageInfo info) {
        if (info == null) {
            return new Signature[0];
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            SigningInfo signingInfo = info.signingInfo;
            if (signingInfo == null) {
                return new Signature[0];
            }
            Signature[] signatures = signingInfo.hasMultipleSigners()
                    ? signingInfo.getApkContentsSigners()
                    : signingInfo.getSigningCertificateHistory();
            return signatures == null ? new Signature[0] : signatures;
        }
        return info.signatures == null ? new Signature[0] : info.signatures;
    }

    private static long parseLong(String value) {
        if (TextUtils.isBlank(value)) {
            return 0L;
        }
        try {
            return Math.max(0L, Long.parseLong(TextUtils.strip(value)));
        } catch (NumberFormatException error) {
            return 0L;
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            // 删除失败不影响后续重新下载或安装。
            file.delete();
        }
    }
}
