package com.zllcy.music.ui.components;

import com.zllcy.music.model.Track;
import com.zllcy.music.ui.Icons;
import javafx.animation.FadeTransition;
import javafx.geometry.Rectangle2D;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** 带圆角的专辑封面；没有图片时使用确定性渐变作为回退。 */
public final class ArtworkView extends StackPane {

    private static final int CACHE_LIMIT = 180;
    private static final Map<String, Image> IMAGE_CACHE = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
            return size() > CACHE_LIMIT;
        }
    };

    private final Rectangle background = new Rectangle();
    private final Rectangle clip = new Rectangle();
    private final ImageView imageView = new ImageView();
    private final StackPane placeholder = new StackPane();
    private final SVGPath placeholderNote = Icons.path(Icons.Glyph.NOTE, 20);
    private final FadeTransition fadeIn = new FadeTransition(Duration.millis(190), imageView);

    private double artworkSize;
    private double cornerRadius;
    private String displayedKey = "";

    public ArtworkView(double size, double radius) {
        artworkSize = size;
        cornerRadius = radius;
        getStyleClass().add("artwork-view");
        setMinSize(size, size);
        setPrefSize(size, size);
        setMaxSize(size, size);
        setPickOnBounds(true);
        setMouseTransparent(true);

        background.setFill(Color.web("#3B3544"));
        background.widthProperty().bind(widthProperty());
        background.heightProperty().bind(heightProperty());

        placeholderNote.getStyleClass().add("artwork-note");
        placeholder.setMouseTransparent(true);
        placeholder.getChildren().add(placeholderNote);

        imageView.setPreserveRatio(true);
        imageView.setSmooth(true);
        imageView.setVisible(false);
        imageView.setMouseTransparent(true);

        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);

        getChildren().addAll(background, placeholder, imageView);
        updateClip();
        updateNoteSize();
        setPlaceholderColors(null);
        fadeIn.setFromValue(0);
        fadeIn.setToValue(1);
    }

    public void setArtwork(Track track) {
        String key = (track == null ? "idle" : track.getLocation())
                + "|" + (track == null ? "" : Objects.toString(track.getCoverPath(), ""))
                + "|" + (int) artworkSize;
        if (key.equals(displayedKey)) {
            return;
        }
        displayedKey = key;

        setPlaceholderColors(track);
        if (track == null || track.getCoverPath() == null || track.getCoverPath().isBlank()) {
            showPlaceholder();
            return;
        }

        Image image = loadImage(track.getCoverPath(), artworkSize);
        if (image == null) {
            showPlaceholder();
            return;
        }

        imageView.setImage(image);
        cropToSquare(image);
        imageView.setFitWidth(artworkSize);
        imageView.setFitHeight(artworkSize);
        imageView.setOpacity(0);
        imageView.setVisible(true);
        placeholder.setVisible(false);
        fadeIn.stop();
        fadeIn.playFromStart();
    }

    public void setArtworkSize(double size) {
        if (Math.abs(size - artworkSize) < 0.5) {
            return;
        }
        artworkSize = size;
        setMinSize(size, size);
        setPrefSize(size, size);
        setMaxSize(size, size);
        imageView.setFitWidth(size);
        imageView.setFitHeight(size);
        updateClip();
        updateNoteSize();
        if (imageView.getImage() != null) {
            cropToSquare(imageView.getImage());
        }
        // 强制下次按正确的分辨率档位重新加载。
        displayedKey = "";
    }

    private void showPlaceholder() {
        imageView.setVisible(false);
        imageView.setImage(null);
        placeholder.setVisible(true);
    }

    private void updateClip() {
        clip.setArcWidth(cornerRadius * 2);
        clip.setArcHeight(cornerRadius * 2);
    }

    private void updateNoteSize() {
        double target = Math.max(12, artworkSize * 0.29);
        double scale = target / 24.0;
        placeholderNote.setScaleX(scale);
        placeholderNote.setScaleY(scale);
    }

    private void setPlaceholderColors(Track track) {
        String title = track == null ? "ZLLCY MUSIC" : track.displayTitle();
        String artist = track == null ? "idle" : track.displayArtist();
        int hash = Objects.hash(title, artist);
        double hue = Math.floorMod(hash, 360);
        if (track == null) {
            hue = 272;
        }
        Color first = Color.hsb(hue, 0.42, track == null ? 0.30 : 0.56, 0.96);
        Color second = Color.hsb((hue + 38) % 360, 0.54, track == null ? 0.20 : 0.31, 0.98);
        Color third = Color.hsb((hue + 72) % 360, 0.36, track == null ? 0.24 : 0.39, 0.98);
        background.setFill(new LinearGradient(
                0.1, 0.02, 0.9, 0.98, true, CycleMethod.NO_CYCLE,
                new Stop(0, first),
                new Stop(0.55, second),
                new Stop(1, third)));
        placeholderNote.setOpacity(track == null ? 0.42 : 0.72);
    }

    private static void cropToSquare(ImageView view, Image image) {
        double width = image.getWidth();
        double height = image.getHeight();
        double side = Math.min(width, height);
        view.setViewport(new Rectangle2D((width - side) / 2, (height - side) / 2, side, side));
    }

    private void cropToSquare(Image image) {
        cropToSquare(imageView, image);
    }

    private static Image loadImage(String path, double displaySize) {
        int requested = displaySize <= 70 ? 128 : displaySize <= 160 ? 256 : 512;
        String cacheKey;
        try {
            long modified = Files.getLastModifiedTime(Path.of(path)).toMillis();
            cacheKey = path + "|" + modified + "|" + requested;
        } catch (Exception e) {
            return null;
        }

        synchronized (IMAGE_CACHE) {
            Image cached = IMAGE_CACHE.get(cacheKey);
            if (cached != null) {
                return cached.isError() ? null : cached;
            }
            try {
                Image image = new Image(Path.of(path).toUri().toString(), requested, 0, true, true, false);
                if (image.isError() || image.getWidth() <= 0 || image.getHeight() <= 0) {
                    IMAGE_CACHE.put(cacheKey, image);
                    return null;
                }
                IMAGE_CACHE.put(cacheKey, image);
                return image;
            } catch (Exception e) {
                return null;
            }
        }
    }
}
