package com.zllcy.music.ui.components;

import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.UiUtils;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

public final class ToastHost extends StackPane {

    public enum Type { INFO, SUCCESS, ERROR }

    private final PauseTransition hideDelay = new PauseTransition(Duration.seconds(3.2));
    private FadeTransition activeFade;

    public ToastHost() {
        setAlignment(Pos.BOTTOM_CENTER);
        setMouseTransparent(true);
        setPickOnBounds(false);
        setPadding(new Insets(0, 24, 112, 24));
        setVisible(false);

        hideDelay.setOnFinished(event -> hideToast());
    }

    public void showInfo(String message) {
        show(message, Type.INFO);
    }

    public void showSuccess(String message) {
        show(message, Type.SUCCESS);
    }

    public void showError(String message) {
        show(message, Type.ERROR);
    }

    public void show(String message, Type type) {
        if (message == null || message.isBlank()) {
            return;
        }
        hideDelay.stop();
        if (activeFade != null) {
            activeFade.stop();
        }

        Icons.Glyph glyph = switch (type) {
            case SUCCESS -> Icons.Glyph.CHECK;
            case ERROR -> Icons.Glyph.WARNING;
            default -> Icons.Glyph.NOTE;
        };
        Label text = UiUtils.label(message, "toast-text");
        text.setWrapText(true);
        text.setMaxWidth(460);
        HBox content = new HBox(10, Icons.view(glyph, 16, "toast-icon"), text);
        content.setAlignment(Pos.CENTER_LEFT);
        content.getStyleClass().addAll("toast", "toast-" + type.name().toLowerCase(java.util.Locale.ROOT));
        content.setMaxWidth(560);
        content.setOpacity(0);
        content.setTranslateY(10);

        getChildren().setAll(content);
        setVisible(true);

        FadeTransition fadeIn = new FadeTransition(Duration.millis(180), content);
        fadeIn.setFromValue(0);
        fadeIn.setToValue(1);
        TranslateTransition slideIn = new TranslateTransition(Duration.millis(220), content);
        slideIn.setFromY(10);
        slideIn.setToY(0);
        new ParallelTransition(fadeIn, slideIn).play();
        hideDelay.playFromStart();
    }

    private void hideToast() {
        if (getChildren().isEmpty()) {
            setVisible(false);
            return;
        }
        javafx.scene.Node content = getChildren().get(0);
        FadeTransition fadeOut = new FadeTransition(Duration.millis(170), content);
        fadeOut.setFromValue(content.getOpacity());
        fadeOut.setToValue(0);
        fadeOut.setOnFinished(event -> {
            getChildren().clear();
            setVisible(false);
        });
        activeFade = fadeOut;
        fadeOut.playFromStart();
    }
}
