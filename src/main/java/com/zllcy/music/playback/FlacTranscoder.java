package com.zllcy.music.playback;

import com.zllcy.music.config.AppPaths;
import com.zllcy.music.model.Track;
import org.kc7bfi.jflac.ChannelData;
import org.kc7bfi.jflac.FLACDecoder;
import org.kc7bfi.jflac.frame.Frame;
import org.kc7bfi.jflac.metadata.Metadata;
import org.kc7bfi.jflac.metadata.StreamInfo;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

/**
 * 将 FLAC 转换为 JavaFX Media 可播放的普通 PCM WAV 文件。
 *
 * <p>JavaFX 没有 FLAC 解码器，因此 FLAC 曲目使用内置的纯 Java jFLAC 代码解码，
 * 并以 WAV 形式缓存到应用数据目录。转换过程刻意自行写入 WAV 头，而没有使用
 * {@code AudioSystem.write}：Java Sound SPI 会把压缩文件的字节长度当作 PCM 帧数，
 * 导致生成的 WAV 时长错误并带有大段静音尾巴。文件头会在解码完成后按实际解码的帧数回填。</p>
 *
 * <p>此类不在 JavaFX 线程上执行任何工作。请从工作线程调用 {@link #prepare(Track)}。</p>
 */
final class FlacTranscoder {

    private static final int CACHE_VERSION = 1;
    private static final int WAV_HEADER_BYTES = 44;
    private static final long MAX_CACHE_BYTES = 2L * 1024 * 1024 * 1024;
    private static final long MAX_CACHE_AGE_MILLIS = TimeUnit.DAYS.toMillis(45);
    private static final long STALE_PART_MILLIS = TimeUnit.HOURS.toMillis(2);
    private static final int COPY_BUFFER_BYTES = 64 * 1024;

    /** 当曲目需要走 FLAC 解码路径时返回 true。 */
    boolean supports(Track track) {
        return track != null && "flac".equals(track.formatKey());
    }

    /**
     * 返回 {@code track} 对应的可播放 WAV，必要时先转换并缓存。
     * 命中缓存时也会更新访问时间，使最近使用过的曲目不会被清理。
     *
     * @throws IOException 源文件不存在、格式损坏或无法写入时抛出
     * @throws CancellationException 工作线程被中断时抛出
     */
    Path prepare(Track track) throws IOException {
        Path source = localSource(track);
        long lastModified;
        long fileSize;
        try {
            BasicFileAttributes attributes = Files.readAttributes(source, BasicFileAttributes.class);
            if (!attributes.isRegularFile()) {
                throw new IOException("找不到 FLAC 文件");
            }
            lastModified = attributes.lastModifiedTime().toMillis();
            fileSize = attributes.size();
        } catch (IOException e) {
            throw new IOException("无法读取 FLAC 文件：" + friendlyPath(source), e);
        }

        Path cacheDirectory = AppPaths.flacCacheDirectory();
        try {
            Files.createDirectories(cacheDirectory);
        } catch (IOException e) {
            throw new IOException("无法创建 FLAC 缓存目录", e);
        }

        String key = cacheKey(track.getLocation(), lastModified, fileSize);
        Path target = cacheDirectory.resolve(key + ".wav");
        if (Files.isRegularFile(target) && fileSizeOf(target) > WAV_HEADER_BYTES) {
            touch(target);
            return target;
        }

        Path temporary = Files.createTempFile(cacheDirectory, key + "-", ".part");
        boolean moved = false;
        try {
            checkCanceled();
            transcode(source, temporary);
            checkCanceled();
            moveIntoPlace(temporary, target);
            moved = true;
            touch(target);
            pruneCache(cacheDirectory, target);
            return target;
        } finally {
            if (!moved) {
                deleteQuietly(temporary);
            }
        }
    }

    /** 将曲目 URI 解析为本地文件；目前会拒绝远程音源。 */
    private static Path localSource(Track track) throws IOException {
        String location = track.getLocation();
        if (location == null || location.isBlank()) {
            throw new IOException("FLAC 文件路径为空");
        }
        final URI uri;
        try {
            uri = URI.create(location);
        } catch (IllegalArgumentException e) {
            throw new IOException("FLAC 文件路径无效", e);
        }
        if (uri.getScheme() != null && !"file".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("远程 FLAC 音频暂不支持播放");
        }
        try {
            return uri.getScheme() == null ? Path.of(location).toAbsolutePath() : Path.of(uri);
        } catch (Exception e) {
            throw new IOException("FLAC 文件路径无效", e);
        }
    }

    /** 解码 FLAC 流，并写入 PCM WAV 及修正后的文件头。 */
    private static void transcode(Path source, Path target) throws IOException {
        WavInfo info = decode(source, target);
        patchWavHeader(target, info.channels(), info.sampleRate(), info.bitsPerSample(), info.frames());
    }

    /** 写入 PCM 数据并返回实际格式和帧数；方法返回时输出流已关闭。 */
    private static WavInfo decode(Path source, Path target) throws IOException {
        try (InputStream input = new BufferedInputStream(Files.newInputStream(source), COPY_BUFFER_BYTES);
             OutputStream output = new BufferedOutputStream(
                     Files.newOutputStream(target,
                             StandardOpenOption.WRITE,
                             StandardOpenOption.TRUNCATE_EXISTING),
                     COPY_BUFFER_BYTES)) {
            FLACDecoder decoder = new FLACDecoder(input);
            StreamInfo streamInfo = readStreamInfo(decoder);
            int sampleRate = streamInfo.getSampleRate();
            int sourceChannels = streamInfo.getChannels();
            int sourceBits = streamInfo.getBitsPerSample();
            long declaredFrames = streamInfo.getTotalSamples();

            validateStream(sampleRate, sourceChannels, sourceBits);
            int outputChannels = sourceChannels > 2 ? 2 : sourceChannels;
            int outputBits = sourceBits > 16 ? 24 : 16;
            int bytesPerSample = outputBits / 8;

            writeWavHeader(output, outputChannels, sampleRate, outputBits, Math.max(0, declaredFrames));

            byte[] samples = new byte[0];
            long framesWritten = 0;
            while (declaredFrames <= 0 || framesWritten < declaredFrames) {
                checkCanceled();
                Frame frame = decoder.readNextFrame();
                if (frame == null) {
                    break;
                }
                if (frame.header == null || frame.header.blockSize <= 0) {
                    continue;
                }
                if (frame.header.channels != sourceChannels) {
                    throw new IOException("FLAC 声道数在音轨中发生变化");
                }
                if (frame.header.bitsPerSample != sourceBits) {
                    throw new IOException("FLAC 位深在音轨中发生变化");
                }

                int frameSamples = frame.header.blockSize;
                if (declaredFrames > 0) {
                    long remaining = declaredFrames - framesWritten;
                    if (remaining <= 0) {
                        break;
                    }
                    if (frameSamples > remaining) {
                        frameSamples = (int) remaining;
                    }
                }
                int required = frameSamples * outputChannels * bytesPerSample;
                if (samples.length < required) {
                    samples = new byte[required];
                }
                ChannelData[] channelData = decoder.getChannelData();
                convertFrame(channelData, frameSamples, sourceChannels, sourceBits,
                        outputChannels, outputBits, samples, bytesPerSample);
                output.write(samples, 0, required);
                framesWritten += frameSamples;
            }

            if (framesWritten <= 0) {
                throw new IOException("FLAC 文件中没有可解码的音频");
            }
            output.flush();
            return new WavInfo(outputChannels, sampleRate, outputBits, framesWritten);
        }
    }

    private static StreamInfo readStreamInfo(FLACDecoder decoder) throws IOException {
        Metadata[] metadata = decoder.readMetadata();
        for (Metadata item : metadata) {
            if (item instanceof StreamInfo info) {
                return info;
            }
        }
        throw new IOException("FLAC 文件缺少音轨信息");
    }

    private static void validateStream(int sampleRate, int channels, int bits) throws IOException {
        if (sampleRate <= 0) {
            throw new IOException("FLAC 采样率无效");
        }
        if (channels <= 0 || channels > 8) {
            throw new IOException("FLAC 声道数暂不支持：" + channels);
        }
        if (bits <= 0 || bits > 24) {
            throw new IOException("FLAC 位深暂不支持：" + bits + " 位");
        }
    }

    /**
     * 将一个已解码帧转换为 16 位 PCM（源位深不超过 16 位）或 24 位 PCM。
     * 多声道流会下混为立体声，因为 JavaFX 媒体引擎只能可靠播放单声道/立体声输出。
     * 声道顺序遵循 FLAC 约定（FL、FR、FC、LFE、BL、BR、SL、SR）。
     */
    private static void convertFrame(ChannelData[] channelData, int frameSamples,
                                     int sourceChannels, int sourceBits,
                                     int outputChannels, int outputBits,
                                     byte[] output, int bytesPerSample) {
        int writeOffset = 0;
        int max = (1 << (sourceBits - 1)) - 1;
        int min = -(1 << (sourceBits - 1));
        if (sourceChannels == outputChannels) {
            for (int index = 0; index < frameSamples; index++) {
                for (int channel = 0; channel < sourceChannels; channel++) {
                    int value = channelData[channel].getOutput()[index];
                    writeSample(output, writeOffset, scale(value, sourceBits, outputBits), outputBits);
                    writeOffset += bytesPerSample;
                }
            }
            return;
        }

        // 3 到 8 声道的 FLAC 声道布局。后置、侧置和中央声道会混入左右两个
        // 立体声声道；LFE 会衰减以避免削波。
        for (int index = 0; index < frameSamples; index++) {
            double left = channelData[0].getOutput()[index];
            double right = channelData[1].getOutput()[index];
            switch (sourceChannels) {
                case 3 -> {
                    double centre = channelData[2].getOutput()[index] * 0.70710678;
                    left += centre;
                    right += centre;
                }
                case 4 -> {
                    left += channelData[2].getOutput()[index] * 0.70710678;
                    right += channelData[3].getOutput()[index] * 0.70710678;
                }
                case 5 -> {
                    double centre = channelData[2].getOutput()[index] * 0.70710678;
                    left += centre + channelData[3].getOutput()[index] * 0.70710678;
                    right += centre + channelData[4].getOutput()[index] * 0.70710678;
                }
                case 6 -> {
                    double centre = channelData[2].getOutput()[index] * 0.70710678;
                    double lfe = channelData[3].getOutput()[index] * 0.5;
                    left += centre + lfe + channelData[4].getOutput()[index] * 0.70710678;
                    right += centre + lfe + channelData[5].getOutput()[index] * 0.70710678;
                }
                case 7 -> {
                    double centre = channelData[2].getOutput()[index] * 0.70710678;
                    double lfe = channelData[3].getOutput()[index] * 0.5;
                    double back = channelData[4].getOutput()[index] * 0.5;
                    left += centre + lfe + back + channelData[5].getOutput()[index] * 0.70710678;
                    right += centre + lfe + back + channelData[6].getOutput()[index] * 0.70710678;
                }
                case 8 -> {
                    double centre = channelData[2].getOutput()[index] * 0.70710678;
                    double lfe = channelData[3].getOutput()[index] * 0.5;
                    left += centre + lfe
                            + channelData[4].getOutput()[index] * 0.70710678
                            + channelData[6].getOutput()[index] * 0.70710678;
                    right += centre + lfe
                            + channelData[5].getOutput()[index] * 0.70710678
                            + channelData[7].getOutput()[index] * 0.70710678;
                }
                default -> throw new IllegalStateException("Unexpected channel count: " + sourceChannels);
            }
            int leftSample = (int) Math.max(min, Math.min(max, Math.round(left)));
            int rightSample = (int) Math.max(min, Math.min(max, Math.round(right)));
            writeSample(output, writeOffset, scale(leftSample, sourceBits, outputBits), outputBits);
            writeOffset += bytesPerSample;
            writeSample(output, writeOffset, scale(rightSample, sourceBits, outputBits), outputBits);
            writeOffset += bytesPerSample;
        }
    }

    private static int scale(int sample, int sourceBits, int outputBits) {
        if (sourceBits == outputBits) {
            return sample;
        }
        return sample << (outputBits - sourceBits);
    }

    private static void writeSample(byte[] output, int offset, int sample, int outputBits) {
        output[offset] = (byte) sample;
        output[offset + 1] = (byte) (sample >> 8);
        if (outputBits > 16) {
            output[offset + 2] = (byte) (sample >> 16);
        }
    }

    private static void writeWavHeader(OutputStream output, int channels, int sampleRate,
                                       int bitsPerSample, long frames) throws IOException {
        int blockAlign = channels * (bitsPerSample / 8);
        long dataSize = frames * blockAlign;
        if (dataSize > 0xffff_ffffL - 36) {
            throw new IOException("音频过长，无法生成 WAV 缓存");
        }
        writeLe32(output, 0x46464952L); // RIFF 标识
        writeLe32(output, 36 + dataSize);
        writeLe32(output, 0x45564157L); // WAVE 标识
        writeLe32(output, 0x20746d66L); // fmt 块
        writeLe32(output, 16);
        writeLe16(output, 1); // PCM 格式
        writeLe16(output, channels);
        writeLe32(output, sampleRate);
        writeLe32(output, (long) sampleRate * blockAlign);
        writeLe16(output, blockAlign);
        writeLe16(output, bitsPerSample);
        writeLe32(output, 0x61746164L); // data 块
        writeLe32(output, dataSize);
    }

    private static void patchWavHeader(Path target, int channels, int sampleRate,
                                       int bitsPerSample, long frames) throws IOException {
        int blockAlign = channels * (bitsPerSample / 8);
        long dataSize = frames * blockAlign;
        if (dataSize > 0xffff_ffffL - 36) {
            throw new IOException("音频过长，无法生成 WAV 缓存");
        }
        try (RandomAccessFile file = new RandomAccessFile(target.toFile(), "rw")) {
            file.seek(4);
            writeLe32(file, 36 + dataSize);
            file.seek(40);
            writeLe32(file, dataSize);
        }
    }

    private static void writeLe32(OutputStream output, long value) throws IOException {
        output.write((int) (value & 0xff));
        output.write((int) ((value >> 8) & 0xff));
        output.write((int) ((value >> 16) & 0xff));
        output.write((int) ((value >> 24) & 0xff));
    }

    private static void writeLe16(OutputStream output, int value) throws IOException {
        output.write(value & 0xff);
        output.write((value >> 8) & 0xff);
    }

    private static void writeLe32(RandomAccessFile file, long value) throws IOException {
        file.write((int) (value & 0xff));
        file.write((int) ((value >> 8) & 0xff));
        file.write((int) ((value >> 16) & 0xff));
        file.write((int) ((value >> 24) & 0xff));
    }

    private static String cacheKey(String location, long lastModified, long fileSize) {
        String material = CACHE_VERSION + "\n" + location + "\n" + lastModified + "\n" + fileSize;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(material.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static void moveIntoPlace(Path temporary, Path target) throws IOException {
        try {
            Files.move(temporary, target,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void touch(Path target) {
        try {
            Files.setLastModifiedTime(target, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException ignored) {
            // 缓存维护允许失败，不影响播放。
        }
    }

    private static long fileSizeOf(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            return -1;
        }
    }

    /**
     * 将缓存控制在限额内。当前刚生成的文件永远不会被删除；
     * 在 Windows 上被 JavaFX 占用的文件也无法删除，会留到下一轮清理。
     */
    private static void pruneCache(Path directory, Path keep) {
        long now = System.currentTimeMillis();
        List<CacheEntry> entries = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path path : stream) {
                String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                if (!name.endsWith(".wav") && !name.endsWith(".part")) {
                    continue;
                }
                try {
                    BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
                    if (!attributes.isRegularFile()) {
                        continue;
                    }
                    long modified = attributes.lastModifiedTime().toMillis();
                    if (name.endsWith(".part")) {
                        if (now - modified > STALE_PART_MILLIS) {
                            deleteQuietly(path);
                        }
                        continue;
                    }
                    entries.add(new CacheEntry(path, attributes.size(), modified));
                } catch (IOException ignored) {
                    // 清理过程中消失的条目直接跳过。
                }
            }
        } catch (IOException ignored) {
            return;
        }

        entries.sort(Comparator.comparingLong(CacheEntry::lastModified).reversed());
        long total = 0;
        for (CacheEntry entry : entries) {
            total += entry.size();
        }
        for (CacheEntry entry : entries) {
            if (entry.path().equals(keep)) {
                continue;
            }
            boolean expired = now - entry.lastModified() > MAX_CACHE_AGE_MILLIS;
            if (total > MAX_CACHE_BYTES || expired) {
                try {
                    Files.deleteIfExists(entry.path());
                    total -= entry.size();
                } catch (IOException ignored) {
                    // 文件可能仍被媒体引擎占用。
                }
            }
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // 尽力清理即可。
        }
    }

    private static void checkCanceled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("FLAC 解码已取消");
        }
    }

    private static String friendlyPath(Path path) {
        Path name = path.getFileName();
        return name == null ? path.toString() : name.toString();
    }

    private record CacheEntry(Path path, long size, long lastModified) {
    }

    private record WavInfo(int channels, int sampleRate, int bitsPerSample, long frames) {
    }
}
