package com.zllcy.music.ui.components;

import com.zllcy.music.library.FavoritesService;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.model.LibraryView;
import com.zllcy.music.model.Track;
import com.zllcy.music.playback.PlaybackService;
import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.PlayerUiHost;
import com.zllcy.music.ui.UiUtils;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.SetChangeListener;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 可搜索的歌曲列表，包含刮削元数据、内联扫描进度和空状态。
 * 当前可见的排序、过滤结果同时也会作为播放队列。
 */
public final class LibraryPane extends VBox {

    private static final double ALBUM_WIDTH = 130;
    private static final double LYRIC_SLOT_WIDTH = 22;
    private static final double DURATION_WIDTH = 48;
    private static final double INDEX_WIDTH = 22;
    private static final double ARTWORK_WIDTH = 38;

    private final PlaybackService playback;
    private final PlayerUiHost host;
    private final FavoritesService favorites;
    private final ObjectProperty<LibraryView> activeView;
    private final ObservableList<Track> allTracks;
    private final FilteredList<Track> filteredTracks;
    private final SortedList<Track> sortedTracks;
    private final BooleanProperty showAlbum = new SimpleBooleanProperty(true);

    private final Label titleLabel = UiUtils.label(LibraryView.ALL.title(), "library-title");
    private final Label subtitleLabel = UiUtils.label(LibraryView.ALL.description(), "library-subtitle");
    private final Label countLabel = UiUtils.label("共 0 首歌曲", "library-count");
    private final SearchField searchField = new SearchField("搜索歌曲、歌手或专辑");
    private final ListView<Track> trackList = new ListView<>();
    private final Button scanButton = new Button("扫描");
    private final HBox headerActions = new HBox(8);
    private final HBox albumHeader;

    private final HBox scanBanner;
    private final VBox scanBannerWrap;
    private final ProgressBar scanProgress = new ProgressBar(0);
    private final Label scanTitle = UiUtils.label("正在刮削资料库", "scan-title");
    private final Label scanDetail = UiUtils.label("", "scan-detail");
    private final Button cancelScanButton = new Button("取消");

    private Runnable onCancelScan = () -> { };
    private String libraryDirectory = "";
    private boolean scanning;
    private boolean remoteSource;

    public LibraryPane(ObservableList<Track> allTracks,
                       ObjectProperty<LibraryView> activeView,
                       PlaybackService playback,
                       PlayerUiHost host,
                       FavoritesService favorites) {
        this.allTracks = allTracks;
        this.activeView = activeView;
        this.playback = playback;
        this.host = host;
        this.favorites = favorites;
        getStyleClass().add("library-pane");

        filteredTracks = new FilteredList<>(allTracks, track -> true);
        sortedTracks = new SortedList<>(filteredTracks);
        sortedTracks.setComparator(comparatorFor(activeView.get()));

        trackList.setItems(sortedTracks);
        trackList.getStyleClass().add("track-list");
        trackList.setFixedCellSize(58);
        trackList.setFocusTraversable(true);
        trackList.setCellFactory(list -> new TrackCell());
        VBox.setVgrow(trackList, Priority.ALWAYS);
        trackList.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                Track selected = trackList.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    host.playTrack(visibleTracks(), selected);
                    event.consume();
                }
            }
        });

        scanButton.setGraphic(Icons.view(Icons.Glyph.SYNC, 14));
        scanButton.getStyleClass().add("scan-button");
        scanButton.setContentDisplay(javafx.scene.control.ContentDisplay.LEFT);
        scanButton.setGraphicTextGap(6);
        scanButton.setOnAction(event -> host.requestScan());
        UiUtils.installTooltip(scanButton, "扫描音乐文件夹，更新歌曲信息、封面和歌词");

        searchField.setMaxWidth(300);
        searchField.setMinWidth(140);
        searchField.setPrefWidth(250);
        HBox.setHgrow(searchField, Priority.ALWAYS);
        countLabel.setMinWidth(0);
        countLabel.setMaxWidth(220);
        countLabel.setEllipsisString("…");
        HBox toolbar = new HBox(12, searchField, UiUtils.spacer(), countLabel);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        HBox.setMargin(countLabel, new Insets(0, 2, 0, 0));

        titleLabel.setMinWidth(0);
        titleLabel.setMaxWidth(Double.MAX_VALUE);
        titleLabel.setEllipsisString("…");
        subtitleLabel.setMinWidth(0);
        subtitleLabel.setMaxWidth(Double.MAX_VALUE);
        subtitleLabel.setEllipsisString("…");
        VBox titles = new VBox(2, titleLabel, subtitleLabel);
        titles.setMinWidth(0);
        HBox.setHgrow(titles, Priority.ALWAYS);
        headerActions.setAlignment(Pos.CENTER_RIGHT);
        HBox titleRow = new HBox(14, titles, headerActions, scanButton);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        VBox header = new VBox(12, titleRow, toolbar);
        header.setPadding(new Insets(20, 24, 10, 24));

        scanProgress.getStyleClass().add("scan-progress");
        scanProgress.setPrefWidth(140);
        scanTitle.setMinWidth(110);
        scanDetail.setMaxWidth(Double.MAX_VALUE);
        scanDetail.setEllipsisString("…");
        HBox.setHgrow(scanDetail, Priority.ALWAYS);
        cancelScanButton.getStyleClass().add("link-button");
        cancelScanButton.setOnAction(event -> onCancelScan.run());
        VBox scanText = new VBox(2, scanTitle, scanDetail);
        HBox.setHgrow(scanText, Priority.ALWAYS);
        scanBanner = new HBox(11, Icons.view(Icons.Glyph.SYNC, 15, "scan-banner-icon"),
                scanText, scanProgress, cancelScanButton);
        scanBanner.setAlignment(Pos.CENTER_LEFT);
        scanBanner.getStyleClass().add("scan-banner");
        scanBannerWrap = new VBox(scanBanner);
        scanBannerWrap.setPadding(new Insets(0, 24, 10, 24));
        scanBannerWrap.setVisible(false);
        scanBannerWrap.setManaged(false);

        albumHeader = buildAlbumHeader();
        HBox columnHeader = buildColumnHeader(albumHeader);

        getChildren().addAll(header, scanBannerWrap, columnHeader, trackList);

        searchField.textProperty().addListener((obs, oldValue, newValue) -> {
            updatePredicate();
            updatePlaceholder();
            trackList.scrollTo(0);
        });
        filteredTracks.addListener((ListChangeListener<Track>) change -> {
            updateMeta();
            if (sortedTracks.isEmpty()) {
                updatePlaceholder();
            }
        });
        activeView.addListener((obs, oldView, newView) -> {
            if (newView == null) {
                return;
            }
            titleLabel.setText(newView.title());
            subtitleLabel.setText(newView.description());
            sortedTracks.setComparator(comparatorFor(newView));
            updatePredicate();
            updatePlaceholder();
            updateMeta();
            trackList.scrollTo(0);
        });
        favorites.locations().addListener((SetChangeListener<String>) change -> updatePredicate());
        playback.currentTrackProperty().addListener((obs, oldTrack, newTrack) -> trackList.refresh());
        // 远程歌曲的时长在首次播放后才补全，刷新列表让时长列立即更新。
        playback.durationSecondsProperty().addListener((obs, oldValue, newValue) -> trackList.refresh());

        widthProperty().addListener((obs, oldValue, newValue) ->
                showAlbum.set(newValue.doubleValue() >= 560));
        showAlbum.addListener((obs, oldValue, newValue) -> trackList.refresh());

        updatePredicate();
        updatePlaceholder();
        updateMeta();
    }

    public void setOnCancelScan(Runnable handler) {
        onCancelScan = handler == null ? () -> { } : handler;
    }

    /** 把主题切换、设置等全局操作放入列表标题行，替代旧的无边框标题栏。 */
    public void setHeaderActions(Node... actions) {
        headerActions.getChildren().setAll(actions);
    }

    public void setLibraryDirectory(String directory) {
        libraryDirectory = directory == null ? "" : directory;
        updatePlaceholder();
    }

    public void setRemoteSource(boolean remoteSource) {
        this.remoteSource = remoteSource;
        updatePlaceholder();
    }

    public void setScanning(boolean scanning) {
        this.scanning = scanning;
        scanBannerWrap.setVisible(scanning);
        scanBannerWrap.setManaged(scanning);
        scanButton.setDisable(scanning);
        scanButton.setText(scanning ? "扫描中" : "扫描");
        if (scanning) {
            scanProgress.setProgress(0);
            scanTitle.setText("正在刮削资料库…");
            scanDetail.setText("正在读取文件夹内容");
        }
        updatePlaceholder();
    }

    public void updateScanProgress(ScanProgress progress) {
        if (!scanning || progress == null) {
            return;
        }
        if (progress.total() > 0) {
            scanProgress.setProgress(Math.min(1, (double) progress.scanned() / progress.total()));
            scanTitle.setText("正在刮削 · " + progress.scanned() + "/" + progress.total());
        } else {
            scanProgress.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
            scanTitle.setText("正在读取文件夹…");
        }
        String file = progress.currentFile();
        scanDetail.setText(file == null || file.isBlank() ? "正在整理歌曲信息" : file);
    }

    public void focusSearch() {
        searchField.focusSearch();
    }

    public void clearSearch() {
        searchField.textProperty().set("");
    }

    public List<Track> visibleTracks() {
        return List.copyOf(sortedTracks);
    }

    public Track selectedTrack() {
        return trackList.getSelectionModel().getSelectedItem();
    }

    private void updatePredicate() {
        String query = searchField.getText() == null ? "" : searchField.getText().trim();
        String normalized = query.toLowerCase(Locale.ROOT);
        LibraryView view = activeView.get() == null ? LibraryView.ALL : activeView.get();
        String[] tokens = normalized.isBlank() ? new String[0] : normalized.split("\\s+");
        filteredTracks.setPredicate(track -> {
            if (view == LibraryView.FAVORITES && !favorites.isFavorite(track)) {
                return false;
            }
            if (view == LibraryView.WITH_LYRICS && !track.hasLyrics()) {
                return false;
            }
            if (view == LibraryView.NO_LYRICS && track.hasLyrics()) {
                return false;
            }
            if (tokens.length == 0) {
                return true;
            }
            String haystack = (track.displayTitle() + " " + track.displayArtist() + " "
                    + track.displayAlbum() + " " + track.getFileName()).toLowerCase(Locale.ROOT);
            for (String token : tokens) {
                if (!haystack.contains(token)) {
                    return false;
                }
            }
            return true;
        });
    }

    private void updateMeta() {
        String query = searchField.getText() == null ? "" : searchField.getText().trim();
        LibraryView view = activeView.get() == null ? LibraryView.ALL : activeView.get();
        if (!query.isBlank()) {
            countLabel.setText("找到 " + sortedTracks.size() + " 首歌曲");
        } else if (view == LibraryView.FAVORITES
                || view == LibraryView.WITH_LYRICS
                || view == LibraryView.NO_LYRICS) {
            countLabel.setText("共 " + sortedTracks.size() + " 首歌曲");
        } else {
            countLabel.setText("共 " + allTracks.size() + " 首歌曲");
        }
    }

    private void updatePlaceholder() {
        if (!sortedTracks.isEmpty()) {
            return;
        }
        String query = searchField.getText() == null ? "" : searchField.getText().trim();
        LibraryView view = activeView.get() == null ? LibraryView.ALL : activeView.get();

        if (scanning && allTracks.isEmpty()) {
            trackList.setPlaceholder(emptyState(Icons.Glyph.SYNC,
                    "正在整理你的音乐",
                    "首次刮削会读取歌曲标签、内嵌封面，并自动配对同名 LRC 歌词。",
                    null, null));
            return;
        }
        if (!query.isBlank()) {
            trackList.setPlaceholder(emptyState(Icons.Glyph.SEARCH,
                    "没有找到相关歌曲",
                    "换个关键词试试，或者清空搜索查看完整资料库。",
                    "清空搜索", this::clearSearch));
            return;
        }
        if (libraryDirectory.isBlank()) {
            if (remoteSource) {
                trackList.setPlaceholder(emptyState(Icons.Glyph.CLOUD,
                        "连接你的 WebDAV 音乐库",
                        "在设置中填写 WebDAV 地址、账号和音乐根目录，就能像本地文件夹一样浏览和播放。",
                        "配置 WebDAV", host::openSettings));
            } else {
                trackList.setPlaceholder(emptyState(Icons.Glyph.FOLDER,
                        "让音乐住进资料库",
                        "选择一个本地音乐文件夹，剩下的元数据、封面和歌词配对都交给 ZLLCY MUSIC。",
                        "选择音乐文件夹", host::openSettings));
            }
            return;
        }
        if (allTracks.isEmpty()) {
            trackList.setPlaceholder(emptyState(Icons.Glyph.NOTE,
                    "这里还没有音乐",
                    remoteSource
                            ? "支持 MP3、M4A、AAC、WAV、AIFF 和 FLAC。确认 WebDAV 路径后可以重新扫描。"
                            : "支持 MP3、M4A、AAC、WAV、AIFF 等常见格式。确认文件夹后可以重新扫描。",
                    "重新扫描", host::requestScan));
            return;
        }
        if (view == LibraryView.FAVORITES) {
            trackList.setPlaceholder(emptyState(Icons.Glyph.HEART,
                    "还没有喜欢的歌曲",
                    "播放歌曲时点击底部的爱心按钮，就能把它加入这里。",
                    null, null));
            return;
        }
        if (view == LibraryView.WITH_LYRICS) {
            trackList.setPlaceholder(emptyState(Icons.Glyph.LYRICS,
                    "还没有配对歌词",
                    "把与歌曲同名的 .lrc 文件放在歌曲旁边，然后重新扫描资料库。",
                    "重新扫描", host::requestScan));
            return;
        }
        if (view == LibraryView.NO_LYRICS) {
            trackList.setPlaceholder(emptyState(Icons.Glyph.CHECK,
                    "所有歌曲都有歌词",
                    "当前资料库里没有缺少歌词的歌曲。",
                    null, null));
            return;
        }
        trackList.setPlaceholder(emptyState(Icons.Glyph.NOTE,
                "没有可显示的歌曲",
                "试试切换资料库分类或清空搜索条件。",
                "清空搜索", this::clearSearch));
    }

    private VBox emptyState(Icons.Glyph icon, String title, String description,
                            String actionText, Runnable action) {
        StackPane iconHost = new StackPane(Icons.view(icon, 22));
        iconHost.getStyleClass().add("empty-icon");
        iconHost.setMinSize(56, 56);
        iconHost.setPrefSize(56, 56);
        iconHost.setMaxSize(56, 56);

        Label titleLabel = UiUtils.label(title, "empty-title");
        Label descriptionLabel = UiUtils.label(description, "empty-description");
        descriptionLabel.setWrapText(true);
        descriptionLabel.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        descriptionLabel.setMaxWidth(360);

        VBox box = new VBox(9, iconHost, titleLabel, descriptionLabel);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("library-empty");
        box.setPadding(new Insets(28, 32, 40, 32));
        if (actionText != null && action != null) {
            Button actionButton = new Button(actionText);
            actionButton.getStyleClass().add("primary-button");
            actionButton.setOnAction(event -> action.run());
            VBox.setMargin(actionButton, new Insets(10, 0, 0, 0));
            box.getChildren().add(actionButton);
        }
        return box;
    }

    private HBox buildColumnHeader(HBox albumHeader) {
        Label titleHeader = UiUtils.label("标题", "column-title");
        titleHeader.setMinWidth(0);
        titleHeader.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(titleHeader, Priority.ALWAYS);
        albumHeader.visibleProperty().bind(showAlbum);
        albumHeader.managedProperty().bind(showAlbum);

        Label durationHeader = UiUtils.label("时长", "column-title", "column-duration");
        durationHeader.setMinWidth(DURATION_WIDTH);
        durationHeader.setPrefWidth(DURATION_WIDTH);
        durationHeader.setMaxWidth(DURATION_WIDTH);
        durationHeader.setAlignment(Pos.CENTER_RIGHT);

        HBox header = new HBox(12,
                fixedSpacer(INDEX_WIDTH),
                fixedSpacer(ARTWORK_WIDTH),
                titleHeader,
                albumHeader,
                fixedSpacer(LYRIC_SLOT_WIDTH),
                durationHeader);
        header.getStyleClass().add("column-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 24, 7, 24));
        return header;
    }

    private HBox buildAlbumHeader() {
        Label album = UiUtils.label("专辑", "column-title");
        album.setMinWidth(ALBUM_WIDTH);
        album.setPrefWidth(ALBUM_WIDTH);
        album.setMaxWidth(ALBUM_WIDTH);
        HBox albumHeader = new HBox(album);
        albumHeader.setMinWidth(ALBUM_WIDTH);
        albumHeader.setPrefWidth(ALBUM_WIDTH);
        albumHeader.setMaxWidth(ALBUM_WIDTH);
        return albumHeader;
    }

    private static Region fixedSpacer(double width) {
        Region region = new Region();
        region.setMinWidth(width);
        region.setPrefWidth(width);
        region.setMaxWidth(width);
        return region;
    }

    private static Comparator<Track> comparatorFor(LibraryView view) {
        Comparator<Track> byTitle = Comparator
                .comparing((Track track) -> track.displayTitle().toLowerCase(Locale.ROOT))
                .thenComparing(track -> track.displayArtist().toLowerCase(Locale.ROOT));
        if (view == LibraryView.RECENT) {
            return Comparator.comparingLong(Track::getAddedAt).reversed().thenComparing(byTitle);
        }
        return byTitle;
    }

    private final class TrackCell extends ListCell<Track> {

        private final Label indexLabel = new Label();
        private final ArtworkView artwork = new ArtworkView(38, 7);
        private final StackPane playingBadge = new StackPane(Icons.view(Icons.Glyph.WAVE, 11));
        private final Label titleLabel = new Label();
        private final Label artistLabel = new Label();
        private final Label albumLabel = new Label();
        private final StackPane lyricIcon = Icons.view(Icons.Glyph.LYRICS, 14, "cell-lyric-icon");
        private final StackPane warningIcon = Icons.view(Icons.Glyph.WARNING, 14, "cell-warning-icon");
        private final StackPane lyricSlot = new StackPane(lyricIcon, warningIcon);
        private final Label durationLabel = new Label();
        private final HBox row;
        private final Tooltip titleTooltip = new Tooltip();
        private final Tooltip artistTooltip = new Tooltip();
        private final Tooltip lyricTooltip = new Tooltip();

        private TrackCell() {
            getStyleClass().add("track-cell");
            indexLabel.getStyleClass().add("track-index");
            indexLabel.setMinWidth(INDEX_WIDTH);
            indexLabel.setPrefWidth(INDEX_WIDTH);
            indexLabel.setMaxWidth(INDEX_WIDTH);
            indexLabel.setAlignment(Pos.CENTER_RIGHT);

            StackPane artworkHost = new StackPane(artwork, playingBadge);
            artworkHost.setMinSize(ARTWORK_WIDTH, ARTWORK_WIDTH);
            artworkHost.setPrefSize(ARTWORK_WIDTH, ARTWORK_WIDTH);
            artworkHost.setMaxSize(ARTWORK_WIDTH, ARTWORK_WIDTH);
            playingBadge.getStyleClass().add("cell-playing-badge");
            playingBadge.setMinSize(19, 19);
            playingBadge.setPrefSize(19, 19);
            playingBadge.setMaxSize(19, 19);
            playingBadge.setMouseTransparent(true);
            playingBadge.setVisible(false);

            titleLabel.getStyleClass().add("track-title");
            artistLabel.getStyleClass().add("track-artist");
            titleLabel.setMinWidth(0);
            artistLabel.setMinWidth(0);
            titleLabel.setMaxWidth(Double.MAX_VALUE);
            artistLabel.setMaxWidth(Double.MAX_VALUE);
            titleLabel.setEllipsisString("…");
            artistLabel.setEllipsisString("…");
            VBox text = new VBox(2, titleLabel, artistLabel);
            text.setAlignment(Pos.CENTER_LEFT);
            text.setMinWidth(0);
            HBox.setHgrow(text, Priority.ALWAYS);

            albumLabel.getStyleClass().add("track-album");
            albumLabel.setMinWidth(ALBUM_WIDTH);
            albumLabel.setPrefWidth(ALBUM_WIDTH);
            albumLabel.setMaxWidth(ALBUM_WIDTH);
            albumLabel.setEllipsisString("…");
            albumLabel.visibleProperty().bind(showAlbum);
            albumLabel.managedProperty().bind(showAlbum);

            lyricSlot.getStyleClass().add("lyric-slot");
            lyricSlot.setMinWidth(LYRIC_SLOT_WIDTH);
            lyricSlot.setPrefWidth(LYRIC_SLOT_WIDTH);
            lyricSlot.setMaxWidth(LYRIC_SLOT_WIDTH);
            lyricIcon.setVisible(false);
            warningIcon.setVisible(false);
            Tooltip.install(lyricSlot, lyricTooltip);

            durationLabel.getStyleClass().add("track-duration");
            durationLabel.setMinWidth(DURATION_WIDTH);
            durationLabel.setPrefWidth(DURATION_WIDTH);
            durationLabel.setMaxWidth(DURATION_WIDTH);
            durationLabel.setAlignment(Pos.CENTER_RIGHT);

            row = new HBox(12, indexLabel, artworkHost, text, albumLabel, lyricSlot, durationLabel);
            row.getStyleClass().add("track-row");
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(0, 10, 0, 10));
            // 行宽跟随列表单元格，长标题只在标题列内省略，避免出现横向滚动条。
            row.prefWidthProperty().bind(widthProperty());

            Tooltip.install(titleLabel, titleTooltip);
            Tooltip.install(artistLabel, artistTooltip);
            setOnMouseClicked(event -> {
                Track track = getItem();
                if (track != null && event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                    host.playTrack(visibleTracks(), track);
                }
            });
        }

        @Override
        protected void updateItem(Track track, boolean empty) {
            super.updateItem(track, empty);
            if (empty || track == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            setText(null);
            setGraphic(row);

            row.getStyleClass().removeAll("playing", "unplayable");
            boolean current = Objects.equals(playback.getCurrentTrack(), track);
            if (current) {
                row.getStyleClass().add("playing");
            }
            if (!track.isPlayable()) {
                row.getStyleClass().add("unplayable");
            }
            playingBadge.setVisible(current);
            indexLabel.setText(String.valueOf(getIndex() + 1));
            titleLabel.setText(track.displayTitle());
            artistLabel.setText(track.displayArtist());
            albumLabel.setText(track.displayAlbum());
            durationLabel.setText(track.durationLabel());
            titleTooltip.setText(track.displayTitle());
            artistTooltip.setText(track.displayArtist());
            artwork.setArtwork(track);

            lyricSlot.getStyleClass().removeAll("present", "synced", "warning");
            lyricIcon.setVisible(false);
            warningIcon.setVisible(false);
            if (!track.isPlayable()) {
                warningIcon.setVisible(true);
                lyricSlot.getStyleClass().add("warning");
                lyricTooltip.setText("当前版本暂不支持播放 " + track.getFormat() + " 格式");
                lyricSlot.setMouseTransparent(false);
            } else if (track.hasLyrics()) {
                lyricIcon.setVisible(true);
                lyricSlot.getStyleClass().add("present");
                if (track.isSyncedLyrics()) {
                    lyricSlot.getStyleClass().add("synced");
                    lyricTooltip.setText("同步歌词 · " + track.getLyricLineCount() + " 行");
                } else {
                    lyricTooltip.setText("纯文本歌词");
                }
                lyricSlot.setMouseTransparent(false);
            } else {
                lyricTooltip.setText("");
                lyricSlot.setMouseTransparent(true);
            }
        }
    }
}
