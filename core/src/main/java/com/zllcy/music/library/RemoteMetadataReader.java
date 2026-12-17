package com.zllcy.music.library;

import com.zllcy.music.util.TextUtils;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * 通过 Range 只下载远程音频开头的一小段，再交给注入的 {@link MetadataReader} 读取专辑、时长和内嵌封面。
 *
 * <p>FLAC 和 MP3 的标签都在文件开头，读取元数据不需要整首下载；FLAC 的时长来自
 * STREAMINFO，MP3 的时长通常来自 Xing/Info 帧。MP4 系列的 moov 可能位于文件尾部，
 * 前缀读不到有效标签时会退回下载完整文件（仅限较小的文件）。</p>
 */
final class RemoteMetadataReader {

    private static final long INITIAL_BYTES = 128 * 1024;
    private static final long MAX_BYTES = 8L * 1024 * 1024;
    private static final long MP3_AUDIO_BYTES = 256 * 1024;
    private static final long FLAC_AUDIO_BYTES = 64 * 1024;
    private static final long MP4_FULL_FALLBACK_BYTES = 16L * 1024 * 1024;
    private static final int MAX_PASSES = 6;

    private final WebDavClient client;
    private final MetadataReader reader;
    private final BooleanSupplier cancelled;

    RemoteMetadataReader(WebDavClient client, MetadataReader reader, BooleanSupplier cancelled) {
        this.client = client;
        this.reader = reader;
        this.cancelled = cancelled;
    }

    ExtractedMetadata read(WebDavClient.Entry entry) throws IOException, InterruptedException {
        // 标签解析器通常依赖文件后缀，临时文件先沿用远程音频的格式。
        String hint = extensionOf(entry.name());
        Path temp = Files.createTempFile("zllcy-remote-meta-",
                TextUtils.isBlank(hint) ? ".audio" : "." + hint);
        Path renamed = null;
        try {
            long fileSize = Math.max(0, entry.size());
            long limit = fileSize > 0 ? Math.min(fileSize, MAX_BYTES) : MAX_BYTES;
            long downloaded = client.downloadPrefix(entry.uri(), temp,
                    Math.min(limit, INITIAL_BYTES), cancelled);

            for (int pass = 0; pass < MAX_PASSES; pass++) {
                if (downloaded <= 0 || downloaded >= limit) {
                    break;
                }
                long needed = neededBytes(temp, downloaded);
                if (needed <= downloaded) {
                    break;
                }
                long wanted = Math.min(limit, Math.max(needed, downloaded + 1));
                downloaded = client.downloadPrefix(entry.uri(), temp, wanted, cancelled);
            }

            // 部分文件的扩展名与实际内容不符，按文件头选择真正的解析器。
            String actual = detectExtension(temp, downloaded, hint);
            Path current = temp;
            if (!TextUtils.isBlank(actual) && !actual.equals(hint)) {
                renamed = temp.resolveSibling(temp.getFileName() + "." + actual);
                Files.move(temp, renamed, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                current = renamed;
            }

            ExtractedMetadata metadata = reader.readTags(current);
            if (!hasMetadata(metadata) && isMp4(actual)
                    && fileSize > 0 && fileSize <= MP4_FULL_FALLBACK_BYTES) {
                client.downloadPrefix(entry.uri(), current, fileSize, cancelled);
                metadata = reader.readTags(current);
            }
            return metadata;
        } finally {
            deleteQuietly(temp);
            if (renamed != null) {
                deleteQuietly(renamed);
            }
        }
    }

    /** 根据文件开头推算还需要下载多少字节才能覆盖完整标签。 */
    private static long neededBytes(Path file, long downloaded) {
        try (RandomAccessFile audio = new RandomAccessFile(file.toFile(), "r")) {
            long id3End = id3v2End(audio, downloaded);
            if (id3End >= 0) {
                if (id3End + 4 > downloaded) {
                    return id3End + 4;
                }
                if (startsWith(audio, id3End, downloaded, "fLaC")) {
                    return flacMetadataEnd(audio, id3End + 4, downloaded);
                }
                // ID3v2 标签之后还需要第一段音频帧来推算 MP3 时长。
                return id3End + MP3_AUDIO_BYTES;
            }
            if (startsWith(audio, 0, downloaded, "fLaC")) {
                return flacMetadataEnd(audio, 4, downloaded);
            }
            return downloaded;
        } catch (IOException e) {
            return downloaded;
        }
    }

    private static long id3v2End(RandomAccessFile audio, long downloaded) throws IOException {
        if (downloaded < 10 || !startsWith(audio, 0, downloaded, "ID3")) {
            return -1;
        }
        byte[] header = new byte[10];
        audio.seek(0);
        audio.readFully(header);
        long size = ((header[6] & 0x7fL) << 21)
                | ((header[7] & 0x7fL) << 14)
                | ((header[8] & 0x7fL) << 7)
                | (header[9] & 0x7fL);
        long footer = (header[5] & 0x10) != 0 ? 10 : 0;
        return 10 + size + footer;
    }

    private static long flacMetadataEnd(RandomAccessFile audio, long offset, long downloaded)
            throws IOException {
        long cursor = offset;
        for (int blocks = 0; blocks < 1024; blocks++) {
            if (cursor + 4 > downloaded) {
                return cursor + 4;
            }
            audio.seek(cursor);
            int type = audio.read();
            if (type < 0) {
                return downloaded;
            }
            int length = ((audio.read() & 0xff) << 16)
                    | ((audio.read() & 0xff) << 8)
                    | (audio.read() & 0xff);
            boolean last = (type & 0x80) != 0;
            cursor += 4 + length;
            if (last) {
                // 多读一点音频帧，避免部分解析器把恰好截在元数据末尾的文件判为损坏。
                return cursor + FLAC_AUDIO_BYTES;
            }
        }
        return cursor;
    }

    private static boolean startsWith(RandomAccessFile audio, long offset,
                                      long downloaded, String signature) throws IOException {
        if (offset < 0 || offset + signature.length() > downloaded) {
            return false;
        }
        audio.seek(offset);
        for (int i = 0; i < signature.length(); i++) {
            if (audio.read() != (signature.charAt(i) & 0xff)) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasMetadata(ExtractedMetadata metadata) {
        return metadata != null
                && (metadata.durationSeconds() > 0
                || !TextUtils.isBlank(metadata.album())
                || metadata.artwork() != null);
    }

    /** 根据文件头识别真实格式，避免把扩展名错误的 MP3 当成 FLAC 解析。 */
    private static String detectExtension(Path file, long downloaded, String fallback) {
        try (RandomAccessFile audio = new RandomAccessFile(file.toFile(), "r")) {
            if (startsWith(audio, 0, downloaded, "fLaC")) {
                return "flac";
            }
            if (startsWith(audio, 0, downloaded, "ID3")) {
                long id3End = id3v2End(audio, downloaded);
                if (id3End >= 0 && id3End + 4 <= downloaded
                        && startsWith(audio, id3End, downloaded, "fLaC")) {
                    return "flac";
                }
                return "mp3";
            }
            if (startsWith(audio, 0, downloaded, "RIFF")) {
                return "wav";
            }
            if (startsWith(audio, 0, downloaded, "FORM")) {
                return "aiff";
            }
            if (startsWith(audio, 4, downloaded, "ftyp")) {
                return "m4a";
            }
            if (startsWith(audio, 0, downloaded, "OggS")) {
                return "ogg";
            }
        } catch (IOException ignored) {
            // 无法识别时继续使用原扩展名。
        }
        return fallback;
    }

    private static boolean isMp4(String extension) {
        return "m4a".equals(extension) || "m4b".equals(extension) || "mp4".equals(extension);
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // 临时文件删除失败不影响扫描结果。
        }
    }

    private static String extensionOf(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        String extension = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        return extension.matches("[a-z0-9]{1,8}") ? extension : "";
    }
}
