package com.zllcy.music.lyrics;

import com.zllcy.music.util.TextUtils;

import com.zllcy.music.model.LyricLine;
import com.zllcy.music.model.Lyrics;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 容错性较强的 LRC 解析器。支持一行多个时间戳、[offset:] 偏移标签、
 * 逐字时间标签，以及本地常见的 UTF-8 / GB18030 编码歌词。
 */
public final class LyricsParser {

    private static final Pattern TIMESTAMP = Pattern.compile(
            "\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern OFFSET = Pattern.compile(
            "\\[offset\\s*:\\s*([+-]?\\d+)\\]", Pattern.CASE_INSENSITIVE);
    private static final Pattern WORD_TIME = Pattern.compile(
            "<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>");
    private static final Pattern META_TAG = Pattern.compile(
            "^\\[[a-zA-Z#]+\\s*:.*]$");

    private LyricsParser() {
    }

    public static Lyrics parse(Path path) throws IOException {
        if (path == null || !Files.isRegularFile(path)) {
            return Lyrics.EMPTY;
        }
        return parseText(decode(Files.readAllBytes(path)));
    }

    public static Lyrics parseText(String text) {
        if (text == null || TextUtils.isBlank(text)) {
            return Lyrics.EMPTY;
        }

        String[] rawLines = text.replace("\u0000", "")
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .split("\n", -1);

        long offsetMillis = 0;
        for (String raw : rawLines) {
            Matcher offsetMatcher = OFFSET.matcher(raw);
            if (offsetMatcher.find()) {
                try {
                    offsetMillis = Long.parseLong(offsetMatcher.group(1));
                } catch (NumberFormatException ignored) {
                    offsetMillis = 0;
                }
                break;
            }
        }

        List<LyricLine> timedLines = new ArrayList<>();
        List<String> plainLines = new ArrayList<>();

        for (String raw : rawLines) {
            String line = TextUtils.strip(raw);
            if (line.isEmpty()) {
                continue;
            }

            Matcher stampMatcher = TIMESTAMP.matcher(line);
            List<Long> stamps = new ArrayList<>();
            StringBuilder withoutStamps = new StringBuilder();
            int lastEnd = 0;
            while (stampMatcher.find()) {
                stamps.add(toMillis(stampMatcher));
                withoutStamps.append(line, lastEnd, stampMatcher.start());
                lastEnd = stampMatcher.end();
            }
            withoutStamps.append(line.substring(lastEnd));

            String content = TextUtils.strip(WORD_TIME.matcher(withoutStamps).replaceAll(""));
            if (stamps.isEmpty()) {
                if (!META_TAG.matcher(line).matches() && !content.isEmpty()) {
                    plainLines.add(content);
                }
                continue;
            }
            if (content.isEmpty()) {
                // 只有时间戳、没有文字的行通常表示间奏。
                continue;
            }
            for (long stamp : stamps) {
                long adjusted = Math.max(0, stamp + offsetMillis);
                timedLines.add(new LyricLine(adjusted, content));
            }
        }

        if (!timedLines.isEmpty()) {
            timedLines.sort(Comparator.comparingLong(LyricLine::timeMillis));
            return new Lyrics(timedLines, true);
        }
        if (!plainLines.isEmpty()) {
            List<LyricLine> unsynced = plainLines.stream()
                    .map(line -> new LyricLine(0, line))
                    .collect(java.util.stream.Collectors.toList());
            return new Lyrics(unsynced, false);
        }
        return Lyrics.EMPTY;
    }

    private static long toMillis(Matcher matcher) {
        int minutes = Integer.parseInt(matcher.group(1));
        int seconds = Integer.parseInt(matcher.group(2));
        long millis = (minutes * 60L + seconds) * 1000L;
        String fraction = matcher.group(3);
        if (fraction != null) {
            millis += switch (fraction.length()) {
                case 1 -> Long.parseLong(fraction) * 100L;
                case 2 -> Long.parseLong(fraction) * 10L;
                default -> Long.parseLong(fraction);
            };
        }
        return millis;
    }

    private static String decode(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF
                && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }

        String utf8 = tryDecode(bytes, StandardCharsets.UTF_8);
        if (utf8 != null) {
            return utf8;
        }
        String gb = tryDecode(bytes, Charset.forName("GB18030"));
        if (gb != null) {
            return gb;
        }
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    private static String tryDecode(byte[] bytes, Charset charset) {
        try {
            return charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }
}
