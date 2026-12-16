package com.zllcy.music.ui;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class UiUtils {

    private static final DateTimeFormatter TIME_TODAY = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA);
    private static final DateTimeFormatter DATE_FULL = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA);

    private UiUtils() {
    }

    public static Label label(String text, String... styleClasses) {
        Label label = new Label(text);
        if (styleClasses != null) {
            label.getStyleClass().addAll(styleClasses);
        }
        return label;
    }

    public static Region spacer() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    public static Region vSpacer() {
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    public static HBox hbox(double spacing, Node... nodes) {
        HBox box = new HBox(spacing, nodes);
        box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        return box;
    }

    public static VBox vbox(double spacing, Node... nodes) {
        return new VBox(spacing, nodes);
    }

    public static Button iconButton(Icons.Glyph glyph, double iconSize, double buttonSize, String tooltip) {
        Button button = new Button();
        button.setGraphic(Icons.view(glyph, iconSize));
        button.getStyleClass().add("icon-button");
        button.setMinSize(buttonSize, buttonSize);
        button.setPrefSize(buttonSize, buttonSize);
        button.setMaxSize(buttonSize, buttonSize);
        button.setFocusTraversable(false);
        if (tooltip != null) {
            installTooltip(button, tooltip);
        }
        return button;
    }

    public static StackPane editableIconHost(Icons.Glyph glyph, double iconSize, double size, String styleClass) {
        StackPane host = new StackPane(Icons.view(glyph, iconSize));
        host.getStyleClass().add(styleClass);
        host.setMinSize(size, size);
        host.setPrefSize(size, size);
        host.setMaxSize(size, size);
        return host;
    }

    public static void installTooltip(Node node, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        Tooltip tooltip = new Tooltip(text);
        tooltip.setShowDelay(Duration.millis(420));
        tooltip.setHideDelay(Duration.millis(120));
        Tooltip.install(node, tooltip);
    }

    public static String formatTime(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) {
            seconds = 0;
        }
        long total = (long) Math.floor(seconds);
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        long secs = total % 60;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, secs);
        }
        return String.format(Locale.ROOT, "%d:%02d", minutes, secs);
    }

    public static String formatTrackDuration(double seconds) {
        return seconds <= 0 ? "--:--" : formatTime(seconds);
    }

    public static String formatScanTime(long epochMillis) {
        if (epochMillis <= 0) {
            return "尚未刮削";
        }
        LocalDateTime time = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault());
        LocalDate date = time.toLocalDate();
        LocalDate today = LocalDate.now();
        if (date.equals(today)) {
            return "今天 " + TIME_TODAY.format(time);
        }
        if (date.equals(today.minusDays(1))) {
            return "昨天 " + TIME_TODAY.format(time);
        }
        if (date.getYear() == today.getYear()) {
            return DATE_TIME.format(time);
        }
        return DATE_FULL.format(time);
    }

    public static String ellipsizeMiddle(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        if (value.length() <= maxLength) {
            return value;
        }
        int side = Math.max(3, (maxLength - 3) / 2);
        return value.substring(0, side) + "…" + value.substring(value.length() - side);
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        double value = bytes;
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int unit = 0;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        if (unit == 0) {
            return bytes + " B";
        }
        return String.format(Locale.ROOT, value >= 100 ? "%.0f %s" : "%.1f %s", value, units[unit]);
    }

    public static void setHgrow(Node node) {
        HBox.setHgrow(node, Priority.ALWAYS);
    }

    public static void setVgrow(Node node) {
        VBox.setVgrow(node, Priority.ALWAYS);
    }

    public static String imageUrl(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        try {
            return new Image("file:" + path).getUrl();
        } catch (Exception e) {
            return null;
        }
    }
}
