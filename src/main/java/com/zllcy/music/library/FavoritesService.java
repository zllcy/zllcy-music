package com.zllcy.music.library;

import com.zllcy.music.model.Track;
import javafx.collections.FXCollections;
import javafx.collections.ObservableSet;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 管理「我喜欢的」歌曲。
 *
 * <p>收藏以曲目的 {@code location} 为键，而不是歌曲对象本身：
 * 重新刮削后 Track 实例会被替换，但只要文件位置不变，收藏状态仍然保留。</p>
 */
public final class FavoritesService {

    private final ObservableSet<String> locations = FXCollections.observableSet(new LinkedHashSet<>());

    /** 可供界面监听收藏变化的集合。只能在 JavaFX 应用线程上修改。 */
    public ObservableSet<String> locations() {
        return locations;
    }

    public boolean isFavorite(Track track) {
        return track != null
                && track.getLocation() != null
                && locations.contains(track.getLocation());
    }

    /** 切换收藏状态，返回切换后是否为喜欢。 */
    public boolean toggle(Track track) {
        if (track == null || track.getLocation() == null || track.getLocation().isBlank()) {
            return false;
        }
        String location = track.getLocation();
        if (locations.remove(location)) {
            return false;
        }
        locations.add(location);
        return true;
    }

    /** 从配置恢复收藏，重复项会自动忽略并保留原有顺序。 */
    public void setAll(Collection<String> savedLocations) {
        locations.clear();
        if (savedLocations == null) {
            return;
        }
        for (String location : savedLocations) {
            if (location != null && !location.isBlank()) {
                locations.add(location);
            }
        }
    }

    /** 写出到配置时使用的稳定快照。 */
    public List<String> snapshot() {
        return List.copyOf(locations);
    }
}
