package com.zllcy.music.library;

import com.zllcy.music.util.TextUtils;

import com.zllcy.music.model.Track;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 管理「我喜欢的」歌曲。
 *
 * <p>收藏以曲目的 {@code location} 为键，而不是歌曲对象本身：
 * 重新刮削后 Track 实例会被替换，但只要文件位置不变，收藏状态仍然保留。</p>
 */
public final class FavoritesService {

    private final Set<String> locations = new LinkedHashSet<>();
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** 可供读取的只读视图；需要响应变化时请通过 {@link #addListener(Runnable)} 监听。 */
    public Set<String> locations() {
        return Collections.unmodifiableSet(locations);
    }

    /** 注册收藏变化回调；桌面端在 JavaFX 线程回调，Android 端在主线程回调。 */
    public void addListener(Runnable listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    public boolean isFavorite(Track track) {
        return track != null
                && track.getLocation() != null
                && locations.contains(track.getLocation());
    }

    /** 切换收藏状态，返回切换后是否为喜欢。 */
    public boolean toggle(Track track) {
        if (track == null || track.getLocation() == null || TextUtils.isBlank(track.getLocation())) {
            return false;
        }
        String location = track.getLocation();
        boolean favorite;
        if (locations.remove(location)) {
            favorite = false;
        } else {
            locations.add(location);
            favorite = true;
        }
        notifyListeners();
        return favorite;
    }

    /** 从配置恢复收藏，重复项会自动忽略并保留原有顺序。 */
    public void setAll(Collection<String> savedLocations) {
        Set<String> next = new LinkedHashSet<>();
        if (savedLocations != null) {
            for (String location : savedLocations) {
                if (location != null && !TextUtils.isBlank(location)) {
                    next.add(location);
                }
            }
        }
        if (locations.equals(next)) {
            return;
        }
        locations.clear();
        locations.addAll(next);
        notifyListeners();
    }

    /** 写出到配置时使用的稳定快照。 */
    public List<String> snapshot() {
        return List.copyOf(locations);
    }

    private void notifyListeners() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }
}
