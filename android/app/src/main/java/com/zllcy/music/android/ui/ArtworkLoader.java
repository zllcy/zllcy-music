package com.zllcy.music.android.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import com.zllcy.music.android.AppExecutors;

import java.io.File;

/** 专辑封面异步加载与内存缓存，按显示尺寸分档解码。 */
public final class ArtworkLoader {

    public interface Callback {
        void onLoaded(Bitmap bitmap);
    }

    private static final int MAX_CACHE_BYTES = 24 * 1024 * 1024;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getAllocationByteCount());
        }
    };

    private ArtworkLoader() {
    }

    public static int bucketFor(float sizeDp) {
        return sizeDp <= 80 ? 128 : sizeDp <= 180 ? 256 : 512;
    }

    /** 返回缓存键；封面路径不存在或无法读取时返回 null。 */
    public static String keyFor(String coverPath, int bucket) {
        if (coverPath == null || coverPath.isEmpty()) {
            return null;
        }
        File file = new File(coverPath);
        if (!file.isFile() || file.length() <= 0) {
            return null;
        }
        return coverPath + "|" + file.lastModified() + "|" + bucket;
    }

    public static Bitmap peek(String key) {
        if (key == null) {
            return null;
        }
        Bitmap bitmap = CACHE.get(key);
        return bitmap != null && !bitmap.isRecycled() ? bitmap : null;
    }

    public static void loadAsync(String key, String coverPath, int bucket, Callback callback) {
        if (key == null || coverPath == null) {
            callback.onLoaded(null);
            return;
        }
        Bitmap cached = peek(key);
        if (cached != null) {
            callback.onLoaded(cached);
            return;
        }
        AppExecutors.decode().execute(() -> {
            Bitmap existing = peek(key);
            if (existing != null) {
                AppExecutors.postMain(() -> callback.onLoaded(existing));
                return;
            }
            Bitmap decoded = decode(coverPath, bucket);
            if (decoded != null) {
                CACHE.put(key, decoded);
            }
            Bitmap result = decoded;
            AppExecutors.postMain(() -> callback.onLoaded(result));
        });
    }

    private static Bitmap decode(String path, int targetPx) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxSide / (sample * 2) >= targetPx) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(path, options);
        } catch (Throwable error) {
            return null;
        }
    }
}
