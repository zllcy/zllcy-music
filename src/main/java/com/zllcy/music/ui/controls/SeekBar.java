package com.zllcy.music.ui.controls;

import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;

import java.util.function.DoubleConsumer;

/**
 * 轻量自定义进度条，用来替代标准 Slider，使播放进度拥有原生音乐播放器拖动条的外观与交互。
 */
public final class SeekBar extends Region {

    private final Region track = new Region();
    private final Region fill = new Region();
    private final Region thumb = new Region();
    private final DoubleProperty fraction = new SimpleDoubleProperty(0);
    private final ReadOnlyBooleanWrapper scrubbing = new ReadOnlyBooleanWrapper(false);

    private DoubleConsumer onSeek = value -> { };
    private DoubleConsumer onPreview = value -> { };
    private boolean dragging;

    public SeekBar() {
        getStyleClass().add("seek-bar");
        setCursor(Cursor.HAND);
        setFocusTraversable(true);
        setMinHeight(20);
        setPrefHeight(20);
        setMaxHeight(20);
        setAccessibleRole(AccessibleRole.SLIDER);
        setAccessibleText("播放进度");

        track.getStyleClass().add("seek-track");
        fill.getStyleClass().add("seek-fill");
        thumb.getStyleClass().add("seek-thumb");
        track.setMouseTransparent(true);
        fill.setMouseTransparent(true);
        thumb.setMouseTransparent(true);
        getChildren().addAll(track, fill, thumb);

        fraction.addListener((obs, oldValue, newValue) -> requestLayout());

        setOnMousePressed(event -> {
            if (event.getButton() != MouseButton.PRIMARY) {
                return;
            }
            dragging = true;
            scrubbing.set(true);
            getStyleClass().add("scrubbing");
            setValueFromMouse(event.getX(), true);
            requestFocus();
            event.consume();
        });
        setOnMouseDragged(event -> {
            if (!dragging) {
                return;
            }
            setValueFromMouse(event.getX(), true);
            event.consume();
        });
        setOnMouseReleased(event -> {
            if (!dragging || event.getButton() != MouseButton.PRIMARY) {
                return;
            }
            setValueFromMouse(event.getX(), false);
            // 先记录本次拖动的目标值：结束拖动会立刻触发外部刷新，
            // 外部可能把 fraction 重置回当前播放进度，导致拖动结果丢失。
            double target = fraction.get();
            dragging = false;
            scrubbing.set(false);
            getStyleClass().remove("scrubbing");
            onSeek.accept(target);
            event.consume();
        });
        setOnKeyPressed(event -> {
            double delta = switch (event.getCode()) {
                case LEFT -> -0.01;
                case RIGHT -> 0.01;
                case HOME -> -1;
                case END -> 1;
                default -> 0;
            };
            if (delta != 0) {
                setFraction(fraction.get() + delta);
                onSeek.accept(fraction.get());
                event.consume();
            }
        });
    }

    public void setOnSeek(DoubleConsumer handler) {
        onSeek = handler == null ? value -> { } : handler;
    }

    public void setOnPreview(DoubleConsumer handler) {
        onPreview = handler == null ? value -> { } : handler;
    }

    public DoubleProperty fractionProperty() {
        return fraction;
    }

    public double getFraction() {
        return fraction.get();
    }

    public void setFraction(double value) {
        fraction.set(clamp(value));
    }

    public boolean isScrubbing() {
        return scrubbing.get();
    }

    public ReadOnlyBooleanProperty scrubbingProperty() {
        return scrubbing.getReadOnlyProperty();
    }

    private void setValueFromMouse(double mouseX, boolean preview) {
        double available = Math.max(1, getWidth());
        double value = clamp(mouseX / available);
        setFraction(value);
        if (preview) {
            onPreview.accept(value);
        }
    }

    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }

    @Override
    protected void layoutChildren() {
        double width = getWidth();
        double height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        double trackHeight = 4;
        double thumbSize = 12;
        double y = (height - trackHeight) / 2;
        track.resizeRelocate(0, y, width, trackHeight);

        double filledWidth = Math.max(0, Math.min(width, width * fraction.get()));
        if (filledWidth > 0.5) {
            fill.resizeRelocate(0, y, filledWidth, trackHeight);
            fill.setVisible(true);
        } else {
            fill.setVisible(false);
        }

        double thumbX = clampDouble(width * fraction.get() - thumbSize / 2, 0, Math.max(0, width - thumbSize));
        thumb.resizeRelocate(thumbX, (height - thumbSize) / 2, thumbSize, thumbSize);
    }

    private static double clampDouble(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
