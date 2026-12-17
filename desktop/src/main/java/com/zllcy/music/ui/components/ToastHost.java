package com.zllcy.music.ui.components;

import com.zllcy.music.ui.Icons;
import com.zllcy.music.ui.UiUtils;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

public final class ToastHost extends StackPane {

    private static final double MAX_TOAST_WIDTH = 420;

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
        text.setWrapText(false);
        text.setTextOverrun(OverrunStyle.ELLIPSIS);
        text.setMinWidth(0);
        text.setMaxWidth(Double.MAX_VALUE);
        text.setGraphic(Icons.view(glyph, 16, "toast-icon"));
        text.setContentDisplay(ContentDisplay.LEFT);
        text.setGraphicTextGap(10);
        ToastBar content = new ToastBar(text);
        content.getStyleClass().addAll("toast", "toast-" + type.name().toLowerCase(java.util.Locale.ROOT));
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

    /** 单行提示条：宽度随内容收缩，过长时截断，避免变成大号弹窗。 */
    private static final class ToastBar extends StackPane {

        ToastBar(Label text) {
            super(text);
            setAlignment(Pos.CENTER_LEFT);
            setMaxWidth(Region.USE_PREF_SIZE);
            setMaxHeight(Region.USE_PREF_SIZE);
        }

        @Override
        protected double computePrefWidth(double height) {
            return Math.min(super.computePrefWidth(height), MAX_TOAST_WIDTH);
        }
    }
}
