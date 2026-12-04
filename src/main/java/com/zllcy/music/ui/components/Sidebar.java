package com.zllcy.music.ui.components;

import com.zllcy.music.AppVersion;
import com.zllcy.music.library.ScanProgress;
import com.zllcy.music.model.LibraryView;
import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.UiUtils;
import javafx.beans.property.ObjectProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** 资料库主导航，以及一个简洁的本地来源状态卡片。 */
public final class Sidebar extends VBox {

    private final ObjectProperty<LibraryView> activeView;
    private final Map<LibraryView, Button> navButtons = new EnumMap<>(LibraryView.class);
    private final Map<LibraryView, Label> countLabels = new EnumMap<>(LibraryView.class);

    private final Label sourceTitle = UiUtils.label("本地音乐", "source-title");
    private final Label sourceSubtitle = UiUtils.label("尚未选择文件夹", "source-subtitle");
    private final Label sourceStatus = UiUtils.label("点击配置音乐文件夹", "source-status");
    private final Label scanGlyph = UiUtils.label("●", "source-dot");
    private final StackPane sourceBadge = new StackPane(Icons.view(Icons.Glyph.FOLDER, 15));
    private final VBox sourceCard;

    private Runnable onOpenSettings = () -> { };
    private String directory = "";
    private long lastScanAt;
    private boolean scanning;
    private boolean remoteSource;
    private boolean sourceConfigured;

    public Sidebar(ObjectProperty<LibraryView> activeView) {
        this.activeView = activeView;
        getStyleClass().add("sidebar");
        setPrefWidth(226);
        setMinWidth(214);
        setMaxWidth(236);
        setPadding(new Insets(16, 12, 12, 12));
        setSpacing(0);

        Label heading = UiUtils.label("资料库", "sidebar-heading");
        VBox nav = new VBox(2);
        nav.setPadding(new Insets(7, 0, 0, 0));
        nav.getChildren().addAll(
                createNavItem(LibraryView.ALL, Icons.Glyph.NOTE),
                createNavItem(LibraryView.FAVORITES, Icons.Glyph.HEART_FILLED),
                createNavItem(LibraryView.RECENT, Icons.Glyph.CLOCK),
                createNavItem(LibraryView.WITH_LYRICS, Icons.Glyph.LYRICS),
                createNavItem(LibraryView.NO_LYRICS, Icons.Glyph.LYRICS_OFF));
        countLabels.get(LibraryView.RECENT).setVisible(false);
        countLabels.get(LibraryView.RECENT).setManaged(false);

        sourceBadge.getStyleClass().add("source-folder-badge");
        sourceBadge.setMinSize(30, 30);
        sourceBadge.setPrefSize(30, 30);
        sourceBadge.setMaxSize(30, 30);

        sourceSubtitle.setMaxWidth(138);
        sourceSubtitle.setEllipsisString("…");
        VBox titles = new VBox(1, sourceTitle, sourceSubtitle);
        titles.setAlignment(Pos.CENTER_LEFT);
        titles.setMinWidth(0);
        HBox.setHgrow(titles, Priority.ALWAYS);
        HBox top = new HBox(9, sourceBadge, titles, Icons.view(Icons.Glyph.CHEVRON_RIGHT, 13, "source-chevron"));
        top.setAlignment(Pos.CENTER_LEFT);

        HBox status = new HBox(6, scanGlyph, sourceStatus);
        status.setAlignment(Pos.CENTER_LEFT);
        status.setPadding(new Insets(2, 0, 0, 0));
        sourceStatus.setMaxWidth(176);
        sourceStatus.setEllipsisString("…");

        sourceCard = new VBox(8, top, status);
        sourceCard.getStyleClass().addAll("sidebar-source-card", "interactive");
        sourceCard.setPadding(new Insets(11, 10, 10, 10));
        sourceCard.setCursor(Cursor.HAND);
        sourceCard.setFocusTraversable(true);
        sourceCard.setAccessibleRole(AccessibleRole.BUTTON);
        sourceCard.setAccessibleText("管理本地音乐文件夹");
        sourceCard.setOnMouseClicked(event -> onOpenSettings.run());
        sourceCard.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                onOpenSettings.run();
                event.consume();
            }
        });
        UiUtils.installTooltip(sourceCard, "打开设置并管理音乐文件夹");

        Region spacer = UiUtils.vSpacer();
        Label version = UiUtils.label("ZLLCY MUSIC  ·  " + AppVersion.get(), "sidebar-version");

        getChildren().addAll(heading, nav, spacer, sourceCard, version);

        activeView.addListener((obs, oldView, newView) -> updateActive());
        updateActive();
    }

    public void setOnOpenSettings(Runnable handler) {
        onOpenSettings = handler == null ? () -> { } : handler;
    }

    public void setCounts(int total, int favorites, int withLyrics) {
        countLabels.get(LibraryView.ALL).setText(String.valueOf(total));
        countLabels.get(LibraryView.FAVORITES).setText(String.valueOf(favorites));
        countLabels.get(LibraryView.WITH_LYRICS).setText(String.valueOf(withLyrics));
        countLabels.get(LibraryView.NO_LYRICS).setText(String.valueOf(Math.max(0, total - withLyrics)));
    }

    public void setDirectory(String directory) {
        this.directory = directory == null ? "" : directory;
        remoteSource = false;
        sourceConfigured = !this.directory.isBlank();
        sourceTitle.setText("本地音乐");
        sourceBadge.getChildren().setAll(Icons.view(Icons.Glyph.FOLDER, 15));
        sourceCard.setAccessibleText("管理本地音乐文件夹");
        UiUtils.installTooltip(sourceCard, "打开设置并管理音乐文件夹");

        if (!sourceConfigured) {
            sourceSubtitle.setText("尚未选择文件夹");
            UiUtils.installTooltip(sourceSubtitle, "尚未选择音乐文件夹");
            updateStatus();
            return;
        }
        String folderName;
        try {
            Path path = Path.of(this.directory);
            folderName = path.getFileName() == null ? path.toString() : path.getFileName().toString();
        } catch (Exception e) {
            folderName = this.directory;
        }
        sourceSubtitle.setText(folderName);
        UiUtils.installTooltip(sourceSubtitle, this.directory);
        updateStatus();
    }

    /**
     * 切换到 WebDAV 来源。{@code name} 是侧边栏显示的短名称，
     * {@code location} 是完整地址；传入空地址表示尚未配置。
     */
    public void setWebDav(String name, String location) {
        directory = "";
        remoteSource = true;
        sourceConfigured = location != null && !location.isBlank();
        sourceTitle.setText("WebDAV 音乐");
        sourceBadge.getChildren().setAll(Icons.view(Icons.Glyph.CLOUD, 15));
        sourceCard.setAccessibleText("管理 WebDAV 音乐源");
        UiUtils.installTooltip(sourceCard, "打开设置并管理 WebDAV 音乐源");

        if (!sourceConfigured) {
            sourceSubtitle.setText("尚未配置");
            UiUtils.installTooltip(sourceSubtitle, "尚未配置 WebDAV 音乐源");
        } else {
            String shown = name == null || name.isBlank() ? "WebDAV" : name;
            sourceSubtitle.setText(shown);
            UiUtils.installTooltip(sourceSubtitle, location);
        }
        updateStatus();
    }

    public void setLastScanAt(long lastScanAt) {
        this.lastScanAt = lastScanAt;
        updateStatus();
    }

    public void setScanning(boolean scanning) {
        this.scanning = scanning;
        updateStatus();
    }

    public void updateScanProgress(ScanProgress progress) {
        if (!scanning || progress == null) {
            return;
        }
        if (progress.total() <= 0) {
            sourceStatus.setText(remoteSource ? "正在读取远程目录…" : "正在读取文件夹…");
            return;
        }
        sourceStatus.setText("正在刮削 · " + progress.scanned() + "/" + progress.total());
    }

    public String getDirectory() {
        return directory;
    }

    private Button createNavItem(LibraryView view, Icons.Glyph glyph) {
        Label name = UiUtils.label(view.title(), "nav-label");
        Label count = UiUtils.label("0", "nav-count");
        countLabels.put(view, count);
        HBox content = new HBox(10, Icons.view(glyph, 16, "nav-icon"), name, UiUtils.spacer(), count);
        content.setAlignment(Pos.CENTER_LEFT);
        content.setPrefWidth(182);
        content.setMaxWidth(Double.MAX_VALUE);
        content.setMinWidth(0);

        Button button = new Button();
        button.setGraphic(content);
        button.getStyleClass().add("sidebar-item");
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setFocusTraversable(true);
        button.setOnAction(event -> activeView.set(view));
        navButtons.put(view, button);
        return button;
    }

    private void updateActive() {
        LibraryView active = activeView.get();
        for (Map.Entry<LibraryView, Button> entry : new LinkedHashMap<>(navButtons).entrySet()) {
            boolean selected = entry.getKey() == active;
            if (selected) {
                if (!entry.getValue().getStyleClass().contains("active")) {
                    entry.getValue().getStyleClass().add("active");
                }
            } else {
                entry.getValue().getStyleClass().remove("active");
            }
        }
    }

    private void updateStatus() {
        scanGlyph.getStyleClass().removeAll("idle", "ready", "scanning");
        if (scanning) {
            scanGlyph.getStyleClass().add("scanning");
            sourceStatus.setText("正在刮削资料库…");
            return;
        }
        if (!sourceConfigured) {
            scanGlyph.getStyleClass().add("idle");
            sourceStatus.setText(remoteSource ? "点击配置 WebDAV" : "点击配置音乐文件夹");
            return;
        }
        scanGlyph.getStyleClass().add("ready");
        sourceStatus.setText(lastScanAt > 0
                ? "上次刮削 · " + UiUtils.formatScanTime(lastScanAt)
                : "等待首次刮削");
    }
}
