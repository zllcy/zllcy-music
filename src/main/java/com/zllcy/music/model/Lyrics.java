package com.zllcy.music.model;

import java.util.List;

/**
 * 解析后的歌词。没有可用时间戳的歌词属于不同步歌词，只展示内容、不进行高亮。
 */
public record Lyrics(List<LyricLine> lines, boolean synced) {

    public static final Lyrics EMPTY = new Lyrics(List.of(), false);

    public Lyrics {
        lines = List.copyOf(lines);
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    /**
     * 返回时间戳不晚于 {@code positionSeconds} 的最后一行索引。
     * 若位于第一行之前，或歌词没有时间戳，则返回 -1。
     */
    public int activeIndex(double positionSeconds) {
        if (!synced || lines.isEmpty()) {
            return -1;
        }
        long millis = Math.max(0, Math.round(positionSeconds * 1000));
        int low = 0;
        int high = lines.size() - 1;
        int result = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (lines.get(mid).timeMillis() <= millis) {
                result = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return result;
    }
}
