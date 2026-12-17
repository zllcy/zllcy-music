package com.zllcy.music.library;

import com.zllcy.music.util.TextUtils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 文件名元数据解析规则，本地扫描与远程扫描共用。 */
final class MetadataFileName {

    private static final Pattern LEADING_TRACK = Pattern.compile("^\\s*(\\d{1,3})\\s*[.\\-_]\\s+(.+)$");
    private static final Pattern TITLE_ARTIST_SEPARATOR = Pattern.compile("\\s+[-–—]\\s+");
    private static final Pattern LEADING_INT = Pattern.compile("(\\d+)");

    private MetadataFileName() {
    }

    static MetadataReader.ParsedName parse(String rawBaseName) {
        String base = rawBaseName == null ? "" : TextUtils.strip(rawBaseName);
        int trackNumber = 0;
        Matcher trackMatcher = LEADING_TRACK.matcher(base);
        if (trackMatcher.matches()) {
            trackNumber = parseLeadingInt(trackMatcher.group(1));
            base = TextUtils.strip(trackMatcher.group(2));
        }

        String artist = "";
        String title = base;
        String[] parts = TITLE_ARTIST_SEPARATOR.split(base, 2);
        if (parts.length == 2 && !TextUtils.isBlank(parts[0]) && !TextUtils.isBlank(parts[1])) {
            artist = TextUtils.strip(parts[0]);
            title = TextUtils.strip(parts[1]);
        }
        return new MetadataReader.ParsedName(artist, title, trackNumber);
    }

    static int parseLeadingInt(String value) {
        if (value == null || TextUtils.isBlank(value)) {
            return 0;
        }
        Matcher matcher = LEADING_INT.matcher(value);
        if (!matcher.find()) {
            return 0;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
