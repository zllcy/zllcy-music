package com.zllcy.music.ui.components;

import com.zllcy.music.model.AppTheme;
import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.UiUtils;
import javafx.animation.Interpolator;
import javafx.animation.TranslateTransition;
import javafx.beans.property.ObjectProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

/** 紧凑的太阳/月亮开关。实际主题状态保存在 {@link ObjectProperty} 中。 */
public final class ThemeToggle extends StackPane {

    private static final double THUMB_OFFSET = 26;

    private final Region thumb = new Region();
    private final StackPane sunHost = new StackPane(Icons.view(Icons.Glyph.SUN, 13));
    private final StackPane moonHost = new StackPane(Icons.view(Icons.Glyph.MOON, 13));
    private final ObjectProperty<AppTheme> theme;
    private final Runnable onToggle;
    private TranslateTransition animation;

    public ThemeToggle(ObjectProperty<AppTheme> theme, Runnable onToggle) {
        this.theme = theme;
        this.onToggle = onToggle;

        getStyleClass().addAll("theme-toggle", "interactive");
        setAlignment(Pos.CENTER_LEFT);
        setPrefSize(58, 30);
        setMinSize(58, 30);
        setMaxSize(58, 30);
        setPadding(new Insets(3));
        setCursor(Cursor.HAND);
        setFocusTraversable(true);

        thumb.getStyleClass().add("theme-toggle-thumb");
        thumb.setPrefSize(26, 24);
        thumb.setMinSize(26, 24);
        thumb.setMaxSize(26, 24);
        thumb.setMouseTransparent(true);

        sunHost.getStyleClass().addAll("theme-segment", "sun");
        moonHost.getStyleClass().addAll("theme-segment", "moon");
        sunHost.setMinSize(26, 24);
        sunHost.setPrefSize(26, 24);
        moonHost.setMinSize(26, 24);
        moonHost.setPrefSize(26, 24);

        HBox segments = new HBox(sunHost, moonHost);
        segments.setAlignment(Pos.CENTER);
        segments.setMouseTransparent(true);

        StackPane.setAlignment(thumb, Pos.CENTER_LEFT);
        StackPane.setAlignment(segments, Pos.CENTER);
        getChildren().addAll(thumb, segments);

        setOnMouseClicked(event -> {
            if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                onToggle.run();
                event.consume();
            }
        });
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.SPACE || event.getCode() == KeyCode.ENTER) {
                onToggle.run();
                event.consume();
            }
        });

        theme.addListener((obs, oldValue, newValue) -> updateState(true));
        UiUtils.installTooltip(this, "切换浅色 / 深色外观");
        updateState(false);
    }

    private void updateState(boolean animate) {
        AppTheme current = theme.get() == null ? AppTheme.DARK : theme.get();
        boolean light = current == AppTheme.LIGHT;
        sunHost.getStyleClass().remove("selected");
        moonHost.getStyleClass().remove("selected");
        (light ? sunHost : moonHost).getStyleClass().add("selected");

        double target = light ? 0 : THUMB_OFFSET;
        if (animation != null) {
            animation.stop();
        }
        if (!animate) {
            thumb.setTranslateX(target);
            return;
        }
        animation = new TranslateTransition(Duration.millis(230), thumb);
        animation.setToX(target);
        animation.setInterpolator(Interpolator.EASE_BOTH);
        animation.play();
    }
}
