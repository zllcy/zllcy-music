package com.zllcy.music.playback;

import org.kc7bfi.jflac.ChannelData;
import org.kc7bfi.jflac.FLACDecoder;
import org.kc7bfi.jflac.frame.Frame;
import org.kc7bfi.jflac.io.RandomFileInputStream;
import org.kc7bfi.jflac.metadata.Metadata;
import org.kc7bfi.jflac.metadata.StreamInfo;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 直接解码 FLAC 并通过 Java Sound 输出 PCM，不会生成任何 WAV 或转码缓存。
 *
 * <p>解码工作线程先读取 FLAC 元数据，再打开 {@link SourceDataLine}，随后按帧解码、
 * 转换为 16 位 PCM 并写入声卡。跳转时重新打开解码器，并利用 jFLAC 的随机访问
 * 跳到目标前约两秒，再逐帧丢弃到目标位置，既能保持音频连续，也不需要整首解码。</p>
 *
 * <p>此类不依赖 JavaFX 线程；构造后会立即在后台打开并播放音频。</p>
 */
final class FlacAudioEngine implements AudioEngine {

    /** 写入声卡的缓冲长度，较短的缓冲能让暂停和拖动进度条更快生效。 */
    private static final int OUTPUT_BUFFER_MILLIS = 200;
    private static final int POSITION_INTERVAL_MILLIS = 150;
    /** 跳转时额外向前解码的秒数，用于吸收 jFLAC 随机访问的帧对齐误差。 */
    private static final int SEEK_MARGIN_SECONDS = 2;
    private static final long NO_SEEK = -1;

    private final FlacSource inputSource;
    private final double fallbackDurationSeconds;
    private final Listener listener;
    private final Object stateLock = new Object();
    private final Object positionLock = new Object();
    private final AtomicBoolean disposed = new AtomicBoolean();

    private volatile double volume;
    private volatile boolean paused;
    private volatile boolean seeking;
    private volatile double pendingSeekSeconds = NO_SEEK;
    private volatile SourceDataLine line;
    private volatile long sampleRate;
    private volatile long totalSamples;
    private volatile double durationSeconds;
    private volatile boolean finished;

    /** 已播放到的采样位置，由声卡帧计数维护；声卡在缓冲耗尽时可能瞬时返回 0，需要忽略。 */
    private long lastRawFramePosition;
    private long trackedPlayedSamples;

    private Thread worker;
    private Thread reporter;

    FlacAudioEngine(Path source, double fallbackDurationSeconds, double volume, Listener listener) {
        this(() -> new RandomFileInputStream(source.toFile()),
                fallbackDurationSeconds, volume, listener);
    }

    /**
     * 使用自定义输入源，远程 FLAC 可借此读取仍在增长的文件。
     * {@link FlacSource#open()} 会在每次跳转时重新调用，必须返回新的流。
     */
    FlacAudioEngine(FlacSource inputSource,
                    double fallbackDurationSeconds,
                    double volume,
                    Listener listener) {
        this.inputSource = inputSource;
        this.fallbackDurationSeconds = Math.max(0, fallbackDurationSeconds);
        this.volume = clampVolume(volume);
        this.listener = listener;
        worker = new Thread(this::decodeAndPlay, "zllcy-flac-direct");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void play() {
        if (disposed.get() || finished) {
            return;
        }
        boolean wasPaused;
        synchronized (stateLock) {
            wasPaused = paused;
            paused = false;
            stateLock.notifyAll();
        }
        // 声卡的 start/stop 统一交给解码线程，避免与阻塞中的 write() 并发操作同一条输出线。
        if (wasPaused) {
            listener.onPlaying(true);
        }
    }

    @Override
    public void pause() {
        if (disposed.get() || finished) {
            return;
        }
        boolean wasPlaying;
        synchronized (stateLock) {
            wasPlaying = !paused;
            paused = true;
            stateLock.notifyAll();
        }
        if (wasPlaying) {
            listener.onPlaying(false);
        }
    }

    @Override
    public void seek(double seconds) {
        if (disposed.get() || finished) {
            return;
        }
        double maximum = durationSeconds > 0 ? durationSeconds : fallbackDurationSeconds;
        double target = Math.max(0, maximum > 0 ? Math.min(seconds, maximum) : seconds);
        seeking = true;
        pendingSeekSeconds = target;
        // 先清空已经排队的旧声音，让拖动进度条立即生效；真正的解码器跳转在工作线程中完成。
        SourceDataLine output = line;
        if (output != null) {
            try {
                output.stop();
                output.flush();
            } catch (IllegalStateException ignored) {
                // 播放器正在关闭。
            }
        }
        listener.onPosition(target);
    }

    @Override
    public void setVolume(double volume) {
        this.volume = clampVolume(volume);
    }

    @Override
    public void dispose() {
        if (!disposed.compareAndSet(false, true)) {
            return;
        }
        SourceDataLine output;
        synchronized (stateLock) {
            paused = true;
            output = line;
            line = null;
        }
        closeLine(output);
        if (worker != null) {
            worker.interrupt();
        }
        if (reporter != null) {
            reporter.interrupt();
        }
    }

    private void decodeAndPlay() {
        DecoderState state = null;
        SourceDataLine output = null;
        try {
            state = open();
            int sourceChannels = state.info.getChannels();
            int sourceBits = state.info.getBitsPerSample();
            int outputChannels = Math.min(2, sourceChannels);
            validateStream(state.info);

            AudioFormat format = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED,
                    sampleRate, 16, outputChannels, outputChannels * 2, sampleRate, false);
            DataLine.Info lineInfo = new DataLine.Info(SourceDataLine.class, format);
            if (!AudioSystem.isLineSupported(lineInfo)) {
                throw new IOException("系统音频输出不支持 "
                        + describeFormat(sampleRate, outputChannels) + " 的 FLAC");
            }
            output = (SourceDataLine) AudioSystem.getLine(lineInfo);
            int frameBytes = outputChannels * 2;
            int bufferFrames = (int) Math.max(2048,
                    Math.round(sampleRate * (OUTPUT_BUFFER_MILLIS / 1000.0)));
            output.open(format, bufferFrames * frameBytes);

            resetPosition(output, 0);
            synchronized (stateLock) {
                line = output;
                if (!paused) {
                    output.start();
                    listener.onPlaying(true);
                }
            }
            if (disposed.get()) {
                return;
            }
            notifyDuration();
            startPositionReporter();

            byte[] pcm = new byte[0];
            long nextSample = 0;
            long alignTo = NO_SEEK;
            boolean endOfStream = false;

            while (!disposed.get()) {
                if (paused) {
                    waitIfPaused(output);
                    if (disposed.get()) {
                        break;
                    }
                    continue;
                }

                double requestedSeek = pendingSeekSeconds;
                if (requestedSeek != NO_SEEK) {
                    pendingSeekSeconds = NO_SEEK;
                    SeekResult result = performSeek(state, output, requestedSeek);
                    state = result.state;
                    nextSample = result.targetSample;
                    alignTo = result.targetSample;
                    endOfStream = false;
                    continue;
                }

                if (endOfStream || (totalSamples > 0 && nextSample >= totalSamples)) {
                    waitForPlaybackEnd(output, nextSample);
                    if (disposed.get()) {
                        break;
                    }
                    if (pendingSeekSeconds != NO_SEEK) {
                        endOfStream = false;
                        continue;
                    }
                    finished = true;
                    double endSeconds = sampleRate > 0
                            ? nextSample / (double) sampleRate
                            : durationSeconds;
                    if (durationSeconds > 0) {
                        endSeconds = Math.min(endSeconds, durationSeconds);
                    }
                    listener.onPosition(Math.max(0, endSeconds));
                    listener.onPlaying(false);
                    listener.onEnded();
                    return;
                }

                Frame frame = state.decoder.readNextFrame();
                if (frame == null) {
                    endOfStream = true;
                    continue;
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
                int skip = 0;
                if (alignTo != NO_SEEK) {
                    long frameStart = frame.header.sampleNumber;
                    long frameEnd = frameStart + frameSamples;
                    if (frameEnd <= alignTo) {
                        // 随机访问通常会落在目标之前，丢弃目标前的整帧。
                        continue;
                    }
                    if (frameStart <= alignTo) {
                        skip = (int) (alignTo - frameStart);
                        nextSample = alignTo;
                    } else {
                        // 极端情况下随机访问落到了目标之后，从当前帧开始播放。
                        nextSample = frameStart;
                    }
                    alignTo = NO_SEEK;
                }

                int count = frameSamples - skip;
                if (count <= 0) {
                    continue;
                }
                if (totalSamples > 0) {
                    long remaining = totalSamples - nextSample;
                    if (remaining <= 0) {
                        endOfStream = true;
                        continue;
                    }
                    if (count > remaining) {
                        count = (int) remaining;
                    }
                }

                int required = count * outputChannels * 2;
                if (pcm.length < required) {
                    pcm = new byte[required];
                }
                int bytes = convertFrame(state.decoder.getChannelData(), skip, count,
                        sourceChannels, sourceBits, outputChannels, volume, pcm);
                if (pendingSeekSeconds != NO_SEEK) {
                    // 转换期间用户又拖动了进度条，丢弃这一帧旧声音。
                    continue;
                }
                writeFully(output, pcm, bytes);
                nextSample += count;
            }
        } catch (Exception e) {
            if (!disposed.get()) {
                listener.onPlaying(false);
                listener.onError(friendlyError(e));
            }
        } finally {
            finished = true;
            synchronized (stateLock) {
                if (line == output) {
                    line = null;
                }
            }
            closeLine(output);
            if (state != null) {
                state.close();
            }
            if (reporter != null) {
                reporter.interrupt();
            }
        }
    }

    private SeekResult performSeek(DecoderState current, SourceDataLine output, double seconds)
            throws IOException {
        current.close();
        DecoderState state = open();
        long targetSample = totalSamples > 0
                ? Math.min(totalSamples, Math.round(seconds * sampleRate))
                : Math.max(0, Math.round(seconds * sampleRate));
        long seekFrom = Math.max(0, targetSample - (long) SEEK_MARGIN_SECONDS * sampleRate);
        if (seekFrom > 0) {
            boolean seeked;
            try {
                seeked = state.decoder.seek(seekFrom) != null;
            } catch (IOException | RuntimeException e) {
                seeked = false;
            }
            if (!seeked) {
                // 没有可用的定位信息时退回从头解码，保证跳转结果正确。
                state.close();
                state = open();
            }
        }

        try {
            output.stop();
            output.flush();
        } catch (IllegalStateException ignored) {
            // 播放器正在关闭。
        }
        resetPosition(output, targetSample);
        seeking = pendingSeekSeconds != NO_SEEK;
        synchronized (stateLock) {
            if (!paused) {
                output.start();
            }
        }
        listener.onPosition(targetSample / (double) sampleRate);
        return new SeekResult(state, targetSample);
    }

    /**
     * 由解码线程停住/恢复声卡，避免跨线程操作阻塞中的 write()。
     */
    private void waitIfPaused(SourceDataLine output) {
        synchronized (stateLock) {
            if (!paused) {
                return;
            }
            try {
                output.stop();
            } catch (IllegalStateException ignored) {
                // 播放器正在关闭。
            }
            while (paused && !disposed.get()) {
                try {
                    stateLock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            if (!disposed.get()) {
                try {
                    output.start();
                } catch (IllegalStateException ignored) {
                    // 播放器正在关闭。
                }
            }
        }
    }

    private void waitForPlaybackEnd(SourceDataLine output, long endSample) {
        while (!disposed.get() && pendingSeekSeconds == NO_SEEK) {
            if (paused) {
                waitIfPaused(output);
                if (disposed.get()) {
                    return;
                }
                continue;
            }
            if (playedSamples(output) >= endSample) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void startPositionReporter() {
        Thread thread = new Thread(() -> {
            double last = -1;
            while (!disposed.get() && !finished) {
                try {
                    Thread.sleep(POSITION_INTERVAL_MILLIS);
                } catch (InterruptedException e) {
                    return;
                }
                SourceDataLine output = line;
                if (output == null || seeking || pendingSeekSeconds != NO_SEEK) {
                    continue;
                }
                double seconds = playedSamples(output) / (double) sampleRate;
                if (durationSeconds > 0) {
                    seconds = Math.min(seconds, durationSeconds);
                }
                seconds = Math.max(0, seconds);
                if (Math.abs(seconds - last) >= 0.05) {
                    last = seconds;
                    listener.onPosition(seconds);
                }
            }
        }, "zllcy-flac-position");
        thread.setDaemon(true);
        reporter = thread;
        thread.start();
    }

    /** 重置“声卡帧位置 → 音频采样位置”的映射，跳转后从目标位置重新计数。 */
    private void resetPosition(SourceDataLine output, long sampleNumber) {
        synchronized (positionLock) {
            lastRawFramePosition = output.getLongFramePosition();
            trackedPlayedSamples = Math.max(0, sampleNumber);
        }
    }

    /**
     * 返回已经真正播放到的采样位置。
     *
     * <p>Java Sound 的帧计数在缓冲耗尽等情况下可能瞬时回退到 0；这里只接受递增的读数，
     * 避免进度条瞬间跳回开头。</p>
     */
    private long playedSamples(SourceDataLine output) {
        synchronized (positionLock) {
            long raw = output.getLongFramePosition();
            if (raw > lastRawFramePosition) {
                trackedPlayedSamples += raw - lastRawFramePosition;
                lastRawFramePosition = raw;
            }
            return trackedPlayedSamples;
        }
    }

    private void notifyDuration() {
        if (!disposed.get() && durationSeconds > 0) {
            listener.onDuration(durationSeconds);
        }
    }

    private DecoderState open() throws IOException {
        RandomFileInputStream input = inputSource.open();
        try {
            FLACDecoder decoder = new FLACDecoder(input);
            StreamInfo info = null;
            for (Metadata metadata : decoder.readMetadata()) {
                if (metadata instanceof StreamInfo streamInfo) {
                    info = streamInfo;
                    break;
                }
            }
            if (info == null) {
                throw new IOException("FLAC 文件缺少音轨信息");
            }
            return new DecoderState(input, decoder, info);
        } catch (IOException | RuntimeException e) {
            try {
                input.close();
            } catch (IOException ignored) {
                // 忽略关闭失败，保留原始异常。
            }
            throw e;
        }
    }

    private void validateStream(StreamInfo info) throws IOException {
        int rate = info.getSampleRate();
        int channels = info.getChannels();
        int bits = info.getBitsPerSample();
        if (rate <= 0) {
            throw new IOException("FLAC 采样率无效");
        }
        if (channels <= 0 || channels > 8) {
            throw new IOException("FLAC 声道数暂不支持：" + channels);
        }
        if (bits <= 0 || bits > 24) {
            throw new IOException("FLAC 位深暂不支持：" + bits + " 位");
        }
        sampleRate = rate;
        totalSamples = info.getTotalSamples();
        durationSeconds = totalSamples > 0
                ? totalSamples / (double) rate
                : fallbackDurationSeconds;
    }

    /**
     * 把一帧转换为 16 位小端 PCM。多声道流会下混为立体声；
     * 声道顺序遵循 FLAC 约定（FL、FR、FC、LFE、BL、BR、SL、SR）。
     */
    private static int convertFrame(ChannelData[] channelData, int skip, int count,
                                    int sourceChannels, int sourceBits, int outputChannels,
                                    double volume, byte[] output) {
        int max = (1 << (sourceBits - 1)) - 1;
        int min = -(1 << (sourceBits - 1));
        int gain = (int) Math.round(clampVolume(volume) * 32768);
        int offset = 0;

        if (sourceChannels == outputChannels) {
            for (int index = skip; index < skip + count; index++) {
                for (int channel = 0; channel < sourceChannels; channel++) {
                    offset = writeSample(output, offset,
                            scaleTo16(channelData[channel].getOutput()[index], sourceBits), gain);
                }
            }
            return offset;
        }

        for (int index = skip; index < skip + count; index++) {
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
            offset = writeSample(output, offset, scaleTo16(leftSample, sourceBits), gain);
            offset = writeSample(output, offset, scaleTo16(rightSample, sourceBits), gain);
        }
        return offset;
    }

    private static int scaleTo16(int sample, int sourceBits) {
        int scaled;
        if (sourceBits == 16) {
            scaled = sample;
        } else if (sourceBits < 16) {
            scaled = sample << (16 - sourceBits);
        } else {
            int shift = sourceBits - 16;
            scaled = (sample + (1 << (shift - 1))) >> shift;
        }
        return Math.max(-32768, Math.min(32767, scaled));
    }

    private static int writeSample(byte[] output, int offset, int sample, int gain) {
        int value = (sample * gain) >> 15;
        if (value > 32767) {
            value = 32767;
        } else if (value < -32768) {
            value = -32768;
        }
        output[offset] = (byte) value;
        output[offset + 1] = (byte) (value >> 8);
        return offset + 2;
    }

    private static void writeFully(SourceDataLine output, byte[] data, int length) {
        int offset = 0;
        while (offset < length) {
            int written = output.write(data, offset, length - offset);
            if (written <= 0) {
                return;
            }
            offset += written;
        }
    }

    private static void closeLine(SourceDataLine output) {
        if (output == null) {
            return;
        }
        try {
            output.stop();
        } catch (IllegalStateException ignored) {
            // 已经关闭。
        }
        try {
            output.flush();
        } catch (IllegalStateException ignored) {
            // 已经关闭。
        }
        try {
            output.close();
        } catch (IllegalStateException ignored) {
            // 已经关闭。
        }
    }

    private static double clampVolume(double volume) {
        return Math.max(0, Math.min(1, volume));
    }

    private static String describeFormat(long sampleRate, int channels) {
        return (sampleRate / 1000.0) + " kHz / " + (channels == 1 ? "单声道" : "立体声");
    }

    private static String friendlyError(Exception error) {
        if (error instanceof LineUnavailableException) {
            return "音频输出设备不可用";
        }
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            return "FLAC 解码失败";
        }
        if (message.contains("Could not find Stream Sync")) {
            return "文件内容不是有效的 FLAC 音频";
        }
        return message;
    }

    /** 为每次打开/跳转创建独立的 FLAC 输入流。 */
    @FunctionalInterface
    interface FlacSource {
        RandomFileInputStream open() throws IOException;
    }

    private record DecoderState(RandomFileInputStream input, FLACDecoder decoder, StreamInfo info) {

        void close() {
            try {
                input.close();
            } catch (IOException ignored) {
                // 关闭失败不影响播放。
            }
        }
    }

    private record SeekResult(DecoderState state, long targetSample) {
    }
}
