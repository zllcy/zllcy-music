package com.zllcy.music.library;

import com.zllcy.music.model.Track;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FavoritesServiceTest {

    private static Track track(String location) {
        Track track = new Track();
        track.setLocation(location);
        return track;
    }

    @Test
    void toggleAddsAndRemovesWithNotifications() {
        FavoritesService favorites = new FavoritesService();
        AtomicInteger notifications = new AtomicInteger();
        favorites.addListener(notifications::incrementAndGet);

        Track first = track("file:///music/a.mp3");
        assertTrue(favorites.toggle(first));
        assertTrue(favorites.isFavorite(first));
        assertEquals(List.of("file:///music/a.mp3"), favorites.snapshot());
        assertEquals(1, notifications.get());

        // 用新的 Track 实例按 location 判断收藏状态，模拟重新刮削后的对象替换。
        assertFalse(favorites.toggle(track("file:///music/a.mp3")));
        assertFalse(favorites.isFavorite(first));
        assertTrue(favorites.snapshot().isEmpty());
        assertEquals(2, notifications.get());
    }

    @Test
    void invalidTracksAreIgnoredWithoutNotifying() {
        FavoritesService favorites = new FavoritesService();
        AtomicInteger notifications = new AtomicInteger();
        favorites.addListener(notifications::incrementAndGet);

        assertFalse(favorites.toggle(null));
        assertFalse(favorites.toggle(track(null)));
        assertFalse(favorites.toggle(track("  ")));
        assertFalse(favorites.isFavorite(null));
        assertFalse(favorites.isFavorite(track(null)));
        assertEquals(0, notifications.get());
        assertTrue(favorites.snapshot().isEmpty());
    }

    @Test
    void setAllDeduplicatesIgnoresBlankAndOnlyNotifiesOnRealChanges() {
        FavoritesService favorites = new FavoritesService();
        AtomicInteger notifications = new AtomicInteger();
        favorites.addListener(notifications::incrementAndGet);

        favorites.setAll(List.of("b", "a", "b", " ", "c"));
        assertEquals(List.of("b", "a", "c"), favorites.snapshot());
        assertEquals(1, notifications.get());

        // 相同集合只是顺序不同，按集合语义视为没有变化。
        favorites.setAll(List.of("c", "b", "a"));
        assertEquals(1, notifications.get());

        favorites.setAll(List.of("a"));
        assertEquals(List.of("a"), favorites.snapshot());
        assertEquals(2, notifications.get());

        favorites.setAll(null);
        assertTrue(favorites.snapshot().isEmpty());
        assertEquals(3, notifications.get());
    }

    @Test
    void viewsAndSnapshotsAreReadOnly() {
        FavoritesService favorites = new FavoritesService();
        favorites.toggle(track("file:///music/a.mp3"));

        Set<String> view = favorites.locations();
        List<String> snapshot = favorites.snapshot();
        assertThrows(UnsupportedOperationException.class, () -> view.add("x"));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.add("x"));
    }

    @Test
    void listenersCanBeRemovedAndNullListenersAreIgnored() {
        FavoritesService favorites = new FavoritesService();
        AtomicInteger notifications = new AtomicInteger();
        Runnable listener = notifications::incrementAndGet;

        favorites.addListener(null);
        favorites.addListener(listener);
        favorites.toggle(track("file:///music/a.mp3"));
        assertEquals(1, notifications.get());

        favorites.removeListener(listener);
        favorites.toggle(track("file:///music/a.mp3"));
        assertEquals(1, notifications.get());
    }
}
