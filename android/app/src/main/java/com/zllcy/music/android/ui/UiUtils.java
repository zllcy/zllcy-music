package com.zllcy.music.android.ui;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 与桌面端一致的文本与时间格式化。 */
public final class UiUtils {

    private static final DateTimeFormatter TIME_TODAY = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA);
    private static final DateTimeFormatter DATE_FULL = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA);

    private UiUtils() {
    }

    public static String formatTime(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) {
            seconds = 0;
        }
        long total = (long) Math.floor(seconds);
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        long secs = total % 60;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, secs);
        }
        return String.format(Locale.ROOT, "%d:%02d", minutes, secs);
    }

    public static String formatTrackDuration(double seconds) {
        return seconds <= 0 ? "--:--" : formatTime(seconds);
    }

    public static String formatScanTime(long epochMillis) {
        if (epochMillis <= 0) {
            return "尚未刮削";
        }
        LocalDateTime time = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault());
        LocalDate date = time.toLocalDate();
        LocalDate today = LocalDate.now();
        if (date.equals(today)) {
            return "今天 " + TIME_TODAY.format(time);
        }
        if (date.equals(today.minusDays(1))) {
            return "昨天 " + TIME_TODAY.format(time);
        }
        if (date.getYear() == today.getYear()) {
            return DATE_TIME.format(time);
        }
        return DATE_FULL.format(time);
    }

    public static String ellipsizeMiddle(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        if (value.length() <= maxLength) {
            return value;
        }
        int side = Math.max(3, (maxLength - 3) / 2);
        return value.substring(0, side) + "…" + value.substring(value.length() - side);
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        double value = bytes;
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int unit = 0;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        if (unit == 0) {
            return bytes + " B";
        }
        return String.format(Locale.ROOT, value >= 100 ? "%.0f %s" : "%.1f %s", value, units[unit]);
    }
}
