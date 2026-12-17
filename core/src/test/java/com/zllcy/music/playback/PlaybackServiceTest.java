package com.zllcy.music.playback;

import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.model.PlaybackMode;
import com.zllcy.music.model.Track;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaybackServiceTest {

    private static Track track(String location, String format, double duration) {
        Track track = new Track();
        track.setLocation(location);
        track.setFileName(location.substring(location.lastIndexOf('/') + 1));
        track.setTitle(track.getFileName());
        track.setFormat(format);
        track.setDurationSeconds(duration);
        return track;
    }

    private static final class FakeEngine implements AudioEngine {
        final Track track;
        final AudioEngine.Listener listener;
        double volume;
        int playCalls;
        int pauseCalls;
        int disposeCalls;
        Double lastSeek;

        FakeEngine(Track track, AudioEngine.Listener listener, double volume) {
            this.track = track;
            this.listener = listener;
            this.volume = volume;
        }

        @Override
        public void play() {
            playCalls++;
        }

        @Override
        public void pause() {
            pauseCalls++;
        }

        @Override
        public void seek(double seconds) {
            lastSeek = seconds;
        }

        @Override
        public void setVolume(double volume) {
            this.volume = volume;
        }

        @Override
        public void dispose() {
            disposeCalls++;
        }

        void emitPlaying(boolean playing) {
            listener.onPlaying(playing);
        }

        void emitLoading(boolean loading) {
            listener.onLoading(loading);
        }

        void emitDuration(double seconds) {
            listener.onDuration(seconds);
        }

        void emitPosition(double seconds) {
            listener.onPosition(seconds);
        }

        void emitEnded() {
            listener.onEnded();
        }

        void emitError(String message) {
            listener.onError(message);
        }
    }

    private static final class FakeFactory implements AudioEngineFactory {
        final List<FakeEngine> engines = new ArrayList<>();
        final List<Path> localFiles = new ArrayList<>();
        WebDavConfig lastRemoteSource;
        Exception failure;

        @Override
        public AudioEngine create(Track track, Path localFile, WebDavConfig remoteSource,
                                  double volume, AudioEngine.Listener listener) throws Exception {
            if (failure != null) {
                throw failure;
            }
            localFiles.add(localFile);
            lastRemoteSource = remoteSource;
            FakeEngine engine = new FakeEngine(track, listener, volume);
            engines.add(engine);
            return engine;
        }
    }

    private static PlaybackService service(FakeFactory factory) {
        return new PlaybackService(factory, Runnable::run);
    }

    @Test
    void playFromStartsSelectedTrackAndToggleControlsEngine() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        service.setInitialState(0.5, PlaybackMode.LOOP);
        Track first = track("https://nas.example.com/a.mp3", "mp3", 100);
        Track second = track("https://nas.example.com/b.mp3", "mp3", 120);

        service.playFrom(List.of(first, second), second);

        assertSame(second, service.getCurrentTrack());
        assertFalse(service.isPlaying());
        assertEquals(120, service.getDurationSeconds());
        assertEquals(1, factory.engines.size());
        assertEquals(0.5, factory.engines.get(0).volume);
        assertNull(factory.localFiles.get(0));

        FakeEngine engine = factory.engines.get(0);
        engine.emitPlaying(true);
        assertTrue(service.isPlaying());
        service.togglePlayPause();
        assertEquals(1, engine.pauseCalls);
        engine.emitPlaying(false);
        assertFalse(service.isPlaying());
        service.togglePlayPause();
        assertEquals(1, engine.playCalls);
    }

    @Test
    void remoteSourceAndLocalPathArePassedToFactory(@TempDir Path tempDir) throws Exception {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        WebDavConfig remote = new WebDavConfig("https://nas.example.com/dav", "u", "p", "Music");
        service.setRemoteSource(remote);

        Track remoteTrack = track("https://nas.example.com/dav/a.mp3", "mp3", 10);
        service.playFrom(List.of(remoteTrack), remoteTrack);
        assertSame(remote, factory.lastRemoteSource);
        assertNull(factory.localFiles.get(0));

        Path localFile = Files.writeString(tempDir.resolve("local.mp3"), "x");
        Track localTrack = track(localFile.toUri().toString(), "mp3", 10);
        service.playFrom(List.of(localTrack), localTrack);
        assertEquals(localFile.toAbsolutePath().normalize(), factory.localFiles.get(1).toAbsolutePath().normalize());
    }

    @Test
    void seekClampsToDurationAndIgnoresEndedEngine() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        Track track = track("file:///music/a.mp3", "mp3", 0);
        service.playFrom(List.of(track), track);
        FakeEngine engine = factory.engines.get(0);

        engine.emitDuration(200);
        service.seek(250);
        assertEquals(200.0, engine.lastSeek);
        assertEquals(200.0, service.getCurrentSeconds());
        service.seek(-10);
        assertEquals(0.0, engine.lastSeek);
        assertEquals(0.0, service.getCurrentSeconds());

        // 第二次上报时长只更新播放状态，曲目已有时长不会被覆盖。
        engine.emitDuration(123.4);
        assertEquals(200.0, track.getDurationSeconds());
        assertEquals(123.4, service.getDurationSeconds());
    }

    @Test
    void durationCallbackBackfillsMissingTrackDuration() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        Track track = track("https://nas.example.com/a.mp3", "mp3", 0);
        service.playFrom(List.of(track), track);

        factory.engines.get(0).emitDuration(123.4);

        assertEquals(123.4, service.getDurationSeconds());
        assertEquals(123.4, track.getDurationSeconds());
    }

    @Test
    void normalModeWrapsNextAndPreviousRestartsAfterThreeSeconds() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        service.setInitialState(0.75, PlaybackMode.LOOP);
        Track first = track("file:///music/a.mp3", "mp3", 100);
        Track second = track("file:///music/b.mp3", "mp3", 100);
        Track third = track("file:///music/c.mp3", "mp3", 100);

        service.playFrom(List.of(first, second, third), first);
        service.next();
        assertSame(second, service.getCurrentTrack());
        service.next();
        assertSame(third, service.getCurrentTrack());
        service.next();
        assertSame(first, service.getCurrentTrack());
        assertEquals(4, factory.engines.size());
        assertEquals(1, factory.engines.get(0).disposeCalls);

        FakeEngine engine = factory.engines.get(3);
        engine.emitPosition(4.5);
        service.previous();
        assertSame(first, service.getCurrentTrack());
        assertEquals(0.0, engine.lastSeek);
        assertEquals(4, factory.engines.size());

        engine.emitPosition(1.5);
        service.previous();
        assertSame(third, service.getCurrentTrack());
        assertEquals(5, factory.engines.size());
    }

    @Test
    void nextSkipsUnplayableTracks() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        service.setInitialState(0.75, PlaybackMode.LOOP);
        Track first = track("file:///music/a.mp3", "mp3", 100);
        Track unsupported = track("file:///music/b.ogg", "ogg", 100);
        Track third = track("file:///music/c.mp3", "mp3", 100);

        service.playFrom(List.of(first, unsupported, third), first);
        service.next();

        assertSame(third, service.getCurrentTrack());
        assertEquals(2, factory.engines.size());
    }

    @Test
    void singleModeRepeatsOnEndedAndStopsManuallyAtQueueEnd() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        Track first = track("file:///music/a.mp3", "mp3", 100);
        Track second = track("file:///music/b.mp3", "mp3", 100);
        service.setInitialState(0.75, PlaybackMode.SINGLE);

        service.playFrom(List.of(first, second), first);
        factory.engines.get(0).emitEnded();
        assertSame(first, service.getCurrentTrack());
        assertEquals(2, factory.engines.size());
        assertEquals(1, factory.engines.get(0).disposeCalls);

        service.playFrom(List.of(first, second), second);
        int countBeforeNext = factory.engines.size();
        service.next();
        assertSame(second, service.getCurrentTrack());
        assertEquals(countBeforeNext, factory.engines.size());
    }

    @Test
    void unplayableSelectionReportsErrorWithoutCreatingEngine() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        AtomicReference<String> error = new AtomicReference<>();
        service.setErrorHandler((track, message) -> error.set(message));
        Track unsupported = track("file:///music/a.ogg", "ogg", 100);

        service.playFrom(List.of(unsupported), unsupported);

        assertNull(service.getCurrentTrack());
        assertTrue(factory.engines.isEmpty());
        assertTrue(error.get().contains("不支持播放"));
    }

    @Test
    void engineCreationFailureReportsErrorAndToggleRetries() {
        FakeFactory factory = new FakeFactory();
        factory.failure = new IllegalStateException("backend unavailable");
        PlaybackService service = service(factory);
        AtomicReference<String> error = new AtomicReference<>();
        service.setErrorHandler((track, message) -> error.set(message));
        Track track = track("file:///music/a.mp3", "mp3", 100);

        service.playFrom(List.of(track), track);

        assertSame(track, service.getCurrentTrack());
        assertFalse(service.isPlaying());
        assertTrue(error.get().contains("backend unavailable"));

        factory.failure = null;
        service.togglePlayPause();
        assertEquals(1, factory.engines.size());
        assertSame(track, service.getCurrentTrack());
    }

    @Test
    void staleCallbacksAreIgnoredAndCurrentEngineErrorDisposesEngine() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        AtomicReference<String> error = new AtomicReference<>();
        service.setErrorHandler((track, message) -> error.set(message));
        Track first = track("file:///music/a.mp3", "mp3", 100);
        Track second = track("file:///music/b.mp3", "mp3", 100);

        service.playFrom(List.of(first, second), first);
        FakeEngine oldEngine = factory.engines.get(0);
        service.next();
        FakeEngine currentEngine = factory.engines.get(1);

        oldEngine.emitPlaying(true);
        oldEngine.emitError("old failure");
        assertFalse(service.isPlaying());
        assertNull(error.get());
        assertSame(second, service.getCurrentTrack());

        currentEngine.emitError("cannot decode");
        assertFalse(service.isPlaying());
        assertEquals("无法播放 b.mp3：cannot decode", error.get());
        assertEquals(1, currentEngine.disposeCalls);

        service.togglePlayPause();
        assertEquals(3, factory.engines.size());
    }

    @Test
    void loadingCancelDisposesEngineAndAllowsRestart() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        Track track = track("https://nas.example.com/a.mp3", "mp3", 100);

        service.playFrom(List.of(track), track);
        FakeEngine first = factory.engines.get(0);
        first.emitLoading(true);
        assertTrue(service.isLoading());

        service.togglePlayPause();
        assertFalse(service.isLoading());
        assertEquals(1, first.disposeCalls);
        assertSame(track, service.getCurrentTrack());
        assertEquals(1, factory.engines.size());

        service.togglePlayPause();
        assertEquals(2, factory.engines.size());
        assertSame(track, service.getCurrentTrack());
    }

    @Test
    void volumeMuteAndModeChangesNotifyListenersAndApplyToEngine() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        List<String> events = new ArrayList<>();
        service.addListener(new PlaybackService.Listener() {
            @Override
            public void onVolumeChanged(double volume) {
                events.add("volume:" + volume);
            }

            @Override
            public void onMutedChanged(boolean muted) {
                events.add("muted:" + muted);
            }

            @Override
            public void onPlaybackModeChanged(PlaybackMode mode) {
                events.add("mode:" + mode);
            }
        });

        service.setInitialState(0.5, PlaybackMode.LOOP);
        assertEquals(List.of("volume:0.5", "mode:LOOP"), events);

        Track track = track("file:///music/a.mp3", "mp3", 100);
        service.playFrom(List.of(track), track);
        FakeEngine engine = factory.engines.get(0);

        service.setVolume(2);
        assertEquals(1.0, service.getVolume());
        assertEquals(1.0, engine.volume);
        service.setVolume(1.0);
        assertEquals(2, events.stream().filter(e -> e.startsWith("volume:")).count());

        service.setMuted(true);
        assertEquals(0.0, engine.volume);
        assertTrue(service.isMuted());
        service.setMuted(false);
        assertEquals(1.0, engine.volume);
        service.toggleMute();
        assertTrue(service.isMuted());
        assertEquals(0.0, engine.volume);

        service.setPlaybackMode(null);
        assertEquals(PlaybackMode.SHUFFLE, service.getPlaybackMode());
        service.setPlaybackMode(PlaybackMode.SHUFFLE);
        assertEquals(1, events.stream().filter(e -> e.equals("mode:SHUFFLE")).count());
        assertTrue(events.contains("muted:true"));
        assertTrue(events.contains("muted:false"));
    }

    @Test
    void disposeClearsStateAndIgnoresFurtherOperations() {
        FakeFactory factory = new FakeFactory();
        PlaybackService service = service(factory);
        Track track = track("file:///music/a.mp3", "mp3", 100);
        service.playFrom(List.of(track), track);
        FakeEngine engine = factory.engines.get(0);
        engine.emitPlaying(true);

        service.dispose();
        service.dispose();

        assertEquals(1, engine.disposeCalls);
        assertNull(service.getCurrentTrack());
        assertFalse(service.isPlaying());
        assertFalse(service.isLoading());

        engine.emitPlaying(false);
        engine.emitEnded();
        assertFalse(service.isPlaying());
        assertNull(service.getCurrentTrack());

        service.playFrom(List.of(track), track);
        assertNull(service.getCurrentTrack());
        assertEquals(1, factory.engines.size());
    }
}
