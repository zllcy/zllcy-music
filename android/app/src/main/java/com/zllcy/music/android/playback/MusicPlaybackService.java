package com.zllcy.music.android.playback;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.zllcy.music.android.AppExecutors;
import com.zllcy.music.android.MainActivity;
import com.zllcy.music.android.MusicApplication;
import com.zllcy.music.android.MusicController;
import com.zllcy.music.android.R;
import com.zllcy.music.android.ThemePalette;
import com.zllcy.music.android.ui.ArtworkLoader;
import com.zllcy.music.model.Track;
import com.zllcy.music.playback.PlaybackService;

/**
 * 前台播放服务：保持后台播放存活，展示媒体通知并同步系统媒体会话。
 * 不持有播放引擎，只负责通知栏控制、媒体按钮与音频输出设备变化处理。
 */
public final class MusicPlaybackService extends Service {

    private static final String TAG = "ZllcyPlayback";
    private static final String CHANNEL_ID = "zllcy_playback";
    private static final int NOTIFICATION_ID = 1001;
    private static final String ACTION_TOGGLE = "com.zllcy.music.android.action.TOGGLE";
    private static final String ACTION_PREVIOUS = "com.zllcy.music.android.action.PREVIOUS";
    private static final String ACTION_NEXT = "com.zllcy.music.android.action.NEXT";
    private static final String ACTION_STOP = "com.zllcy.music.android.action.STOP";
    private static final String SESSION_TAG = "ZllcyMusicSession";
    private static final long PROGRESS_UPDATE_INTERVAL_MS = 900L;

    private MusicController controller;
    private Handler handler;
    private MediaSession session;
    private boolean foregroundStarted;
    private boolean destroyed;

    private String requestedArtworkKey = "";
    private Bitmap artworkBitmap;
    private long lastSessionProgressUpdate;

    private final MusicController.Listener controllerListener = new MusicController.Listener() {
        @Override
        public void onPlaybackStateChanged() {
            if (!destroyed) {
                updateUi(true);
            }
        }

        @Override
        public void onDurationChanged(double seconds) {
            if (!destroyed) {
                updateUi(true);
            }
        }

        @Override
        public void onPositionChanged(double seconds) {
            if (destroyed) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (now - lastSessionProgressUpdate < PROGRESS_UPDATE_INTERVAL_MS) {
                return;
            }
            updateSessionPlaybackState();
        }
    };

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                return;
            }
            if (controller != null && controller.playback().isPlaying()) {
                controller.pausePlayback();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        controller = ((MusicApplication) getApplication()).controller();
        handler = new Handler(Looper.getMainLooper());
        createNotificationChannel();
        session = new MediaSession(this, SESSION_TAG);
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                controller.resumeFromMediaSession();
            }

            @Override
            public void onPause() {
                controller.pausePlayback();
            }

            @Override
            public void onStop() {
                controller.stopFromNotification();
            }

            @Override
            public void onSkipToNext() {
                controller.next();
            }

            @Override
            public void onSkipToPrevious() {
                controller.previous();
            }

            @Override
            public void onSeekTo(long pos) {
                controller.seek(pos / 1000.0);
            }
        }, handler);
        session.setActive(true);
        controller.addListener(controllerListener);
        registerNoisyReceiver();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (destroyed) {
            return START_NOT_STICKY;
        }
        ensureForeground();
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            controller.stopFromNotification();
            shutdownService();
            return START_NOT_STICKY;
        }
        if (ACTION_TOGGLE.equals(action)) {
            controller.togglePlayPause();
        } else if (ACTION_PREVIOUS.equals(action)) {
            controller.previous();
        } else if (ACTION_NEXT.equals(action)) {
            controller.next();
        }
        updateUi(true);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (controller != null) {
            controller.removeListener(controllerListener);
        }
        try {
            unregisterReceiver(noisyReceiver);
        } catch (Exception ignored) {
            // 未成功注册时忽略。
        }
        if (session != null) {
            session.setActive(false);
            session.release();
            session = null;
        }
        foregroundStarted = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void registerNoisyReceiver() {
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(noisyReceiver, filter);
        }
    }

    private void createNotificationChannel() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "播放控制", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("显示当前播放歌曲并提供播放控制");
        channel.setShowBadge(false);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        manager.createNotificationChannel(channel);
    }

    private void ensureForeground() {
        if (destroyed || foregroundStarted) {
            return;
        }
        Notification notification = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            foregroundStarted = true;
        } catch (Throwable error) {
            Log.w(TAG, "无法进入前台播放：" + error.getMessage());
        }
    }

    private void shutdownService() {
        foregroundStarted = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void updateUi(boolean notifyNotification) {
        if (destroyed) {
            return;
        }
        Track track = controller.playback().getCurrentTrack();
        updateArtwork(track);
        updateSessionMetadata(track);
        updateSessionPlaybackState();
        if (notifyNotification && foregroundStarted) {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) {
                manager.notify(NOTIFICATION_ID, buildNotification());
            }
        }
    }

    private void updateArtwork(Track track) {
        String key = track == null ? null : ArtworkLoader.keyFor(track.getCoverPath(), 256);
        String effective = key == null ? "#none" : key;
        if (effective.equals(requestedArtworkKey)) {
            return;
        }
        requestedArtworkKey = effective;
        artworkBitmap = null;
        if (key == null) {
            return;
        }
        Bitmap cached = ArtworkLoader.peek(key);
        if (cached != null) {
            artworkBitmap = cached;
            return;
        }
        String coverPath = track.getCoverPath();
        ArtworkLoader.loadAsync(key, coverPath, 256, bitmap -> {
            if (destroyed || !requestedArtworkKey.equals(effective)) {
                return;
            }
            artworkBitmap = bitmap;
            updateSessionMetadata(controller.playback().getCurrentTrack());
            if (foregroundStarted) {
                NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (manager != null) {
                    manager.notify(NOTIFICATION_ID, buildNotification());
                }
            }
        });
    }

    private void updateSessionMetadata(Track track) {
        if (session == null) {
            return;
        }
        MediaMetadata.Builder builder = new MediaMetadata.Builder();
        if (track == null) {
            builder.putString(MediaMetadata.METADATA_KEY_TITLE, "ZLLCY MUSIC");
            builder.putString(MediaMetadata.METADATA_KEY_ARTIST, "未在播放");
        } else {
            builder.putString(MediaMetadata.METADATA_KEY_TITLE, track.displayTitle());
            builder.putString(MediaMetadata.METADATA_KEY_ARTIST, track.displayArtist());
            builder.putString(MediaMetadata.METADATA_KEY_ALBUM, track.displayAlbum());
            double duration = controller.playback().getDurationSeconds();
            if (duration <= 0) {
                duration = track.getDurationSeconds();
            }
            if (duration > 0) {
                builder.putLong(MediaMetadata.METADATA_KEY_DURATION, Math.round(duration * 1000));
            }
            if (artworkBitmap != null) {
                builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artworkBitmap);
            }
        }
        session.setMetadata(builder.build());
    }

    private void updateSessionPlaybackState() {
        if (session == null) {
            return;
        }
        PlaybackService playback = controller.playback();
        Track track = playback.getCurrentTrack();
        int state;
        float speed;
        if (track == null) {
            state = PlaybackState.STATE_NONE;
            speed = 0f;
        } else if (playback.isLoading()) {
            state = PlaybackState.STATE_BUFFERING;
            speed = 0f;
        } else if (playback.isPlaying()) {
            state = PlaybackState.STATE_PLAYING;
            speed = 1f;
        } else {
            state = PlaybackState.STATE_PAUSED;
            speed = 0f;
        }
        long positionMs = Math.max(0L, Math.round(playback.getCurrentSeconds() * 1000));
        PlaybackState.Builder builder = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY
                        | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackState.ACTION_STOP
                        | PlaybackState.ACTION_SEEK_TO)
                .setState(state, positionMs, speed);
        session.setPlaybackState(builder.build());
        lastSessionProgressUpdate = SystemClock.elapsedRealtime();
    }

    private Notification buildNotification() {
        PlaybackService playback = controller.playback();
        Track track = playback.getCurrentTrack();
        boolean playing = playback.isPlaying();
        boolean loading = playback.isLoading();

        String title = track == null ? "ZLLCY MUSIC" : track.displayTitle();
        String text;
        if (track == null) {
            text = "未在播放";
        } else if (loading) {
            text = "正在缓冲远程音频…";
        } else {
            text = track.displayArtist();
        }

        boolean systemNight = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        ThemePalette palette = ThemePalette.resolve(controller.themePreference(), systemNight);

        int toggleIcon;
        String toggleLabel;
        if (loading) {
            toggleIcon = R.drawable.ic_close;
            toggleLabel = "取消缓冲";
        } else if (playing) {
            toggleIcon = R.drawable.ic_pause;
            toggleLabel = "暂停";
        } else {
            toggleIcon = R.drawable.ic_play;
            toggleLabel = "播放";
        }

        PendingIntent contentIntent = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class)
                        .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Action previousAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_previous),
                "上一首", servicePendingIntent(ACTION_PREVIOUS)).build();
        Notification.Action toggleAction = new Notification.Action.Builder(
                Icon.createWithResource(this, toggleIcon),
                toggleLabel, servicePendingIntent(ACTION_TOGGLE)).build();
        Notification.Action nextAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_next),
                "下一首", servicePendingIntent(ACTION_NEXT)).build();
        Notification.Action stopAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_stop),
                "停止", servicePendingIntent(ACTION_STOP)).build();

        Notification.MediaStyle style = new Notification.MediaStyle()
                .setMediaSession(session == null ? null : session.getSessionToken())
                .setShowActionsInCompactView(0, 1, 2);

        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_note)
                .setColor(palette.accent)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(contentIntent)
                .setDeleteIntent(servicePendingIntent(ACTION_STOP))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setShowWhen(false)
                .setOngoing(true)
                .setStyle(style)
                .addAction(previousAction)
                .addAction(toggleAction)
                .addAction(nextAction)
                .addAction(stopAction);
        if (track != null && !loading) {
            builder.setSubText(track.displayAlbum());
        }
        if (artworkBitmap != null) {
            builder.setLargeIcon(artworkBitmap);
        }
        return builder.build();
    }

    private PendingIntent servicePendingIntent(String action) {
        Intent intent = new Intent(this, MusicPlaybackService.class).setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getForegroundService(this, action.hashCode(), intent, flags);
    }
}
