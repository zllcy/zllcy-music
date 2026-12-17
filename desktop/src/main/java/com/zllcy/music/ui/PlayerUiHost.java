package com.zllcy.music.ui;

import com.zllcy.music.model.Track;

import java.util.List;

/**
 * 资料库界面可请求应用外壳执行的操作。通过这层轻量接口，歌曲列表面板可以复用，
 * 同时让播放与配置的归属保持集中。
 */
public interface PlayerUiHost {

    void playTrack(List<Track> visibleTracks, Track selected);

    void playOrResume();

    void requestScan();

    void openSettings();

    void notifyInfo(String message);

    void notifyError(String message);
}
