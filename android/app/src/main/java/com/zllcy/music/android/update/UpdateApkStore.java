package com.zllcy.music.android.update;

import android.content.Context;
import android.net.Uri;

import java.io.File;

/** 管理应用内更新 APK 的存放位置，以及提供给系统安装器的 content URI。 */
public final class UpdateApkStore {

    public static final String APK_MIME_TYPE = "application/vnd.android.package-archive";
    static final String APK_NAME = "zllcy-music-update.apk";
    private static final String AUTHORITY_SUFFIX = ".update";

    private UpdateApkStore() {
    }

    static File directory(Context context) {
        return new File(context.getFilesDir(), "updates");
    }

    static File apkFile(Context context) {
        return new File(directory(context), APK_NAME);
    }

    static File partFile(Context context) {
        return new File(directory(context), APK_NAME + ".part");
    }

    public static Uri contentUri(Context context) {
        return new Uri.Builder()
                .scheme("content")
                .authority(context.getPackageName() + AUTHORITY_SUFFIX)
                .appendPath(APK_NAME)
                .build();
    }

    static boolean isApkUri(Context context, Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())) {
            return false;
        }
        if (!(context.getPackageName() + AUTHORITY_SUFFIX).equals(uri.getAuthority())) {
            return false;
        }
        return ("/" + APK_NAME).equals(uri.getPath());
    }
}
