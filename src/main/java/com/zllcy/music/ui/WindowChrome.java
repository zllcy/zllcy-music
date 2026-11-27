package com.zllcy.music.ui;

import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Slider;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Toggle;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * 无边框、可调整大小的窗口外壳：macOS 风格红绿灯按钮、拖动移动、
 * 双击最大化和透明窗口的边缘缩放。
 */
public final class WindowChrome {

    private static final double RESIZE_MARGIN = 22;
    private static final int N = 1;
    private static final int S = 2;
    private static final int W = 4;
    private static final int E = 8;

    private final Stage stage;
    private final StackPane root;
    private final Node dragArea;

    private double dragStartScreenX;
    private double dragStartScreenY;
    private double dragStartWindowX;
    private double dragStartWindowY;
    private boolean moving;

    private int resizeDirection;
    private boolean resizing;
    private double resizeStartScreenX;
    private double resizeStartScreenY;
    private double resizeStartX;
    private double resizeStartY;
    private double resizeStartWidth;
    private double resizeStartHeight;

    private double restoreX;
    private double restoreY;
    private double restoreWidth;
    private double restoreHeight;
    private boolean maximized;

    public WindowChrome(Stage stage, StackPane root, Node dragArea) {
        this.stage = stage;
        this.root = root;
        this.dragArea = dragArea;
        installDragHandlers();
        root.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                installResizeHandlers(newScene);
            }
        });
    }

    public HBox createTrafficLights() {
        HBox lights = new HBox(8);
        lights.getStyleClass().addAll("window-controls", "interactive");
        lights.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        lights.getChildren().addAll(
                createDot("close", "M3.3 3.3 L8.7 8.7 M8.7 3.3 L3.3 8.7", "关闭", this::close),
                createDot("minimize", "M3.1 6 H8.9", "最小化", this::minimize),
                createDot("maximize", "M3.1 6 H8.9 M6 3.1 V8.9", "最大化", this::toggleMaximize));
        return lights;
    }

    public void close() {
        stage.close();
    }

    public void minimize() {
        stage.setIconified(true);
    }

    public void toggleMaximize() {
        if (!maximized) {
            Rectangle2D bounds = currentScreen().getVisualBounds();
            restoreX = stage.getX();
            restoreY = stage.getY();
            restoreWidth = stage.getWidth();
            restoreHeight = stage.getHeight();
            maximized = true;
            if (!root.getStyleClass().contains("maximized")) {
                root.getStyleClass().add("maximized");
            }
            stage.setX(bounds.getMinX());
            stage.setY(bounds.getMinY());
            stage.setWidth(bounds.getWidth());
            stage.setHeight(bounds.getHeight());
        } else {
            maximized = false;
            root.getStyleClass().remove("maximized");
            stage.setX(restoreX);
            stage.setY(restoreY);
            stage.setWidth(restoreWidth);
            stage.setHeight(restoreHeight);
        }
    }

    private StackPane createDot(String type, String glyphPath, String tooltip, Runnable action) {
        Circle circle = new Circle(6.2);
        circle.getStyleClass().addAll("traffic-dot", type);

        SVGPath glyph = new SVGPath();
        glyph.setContent(glyphPath);
        glyph.getStyleClass().addAll("traffic-glyph", type);
        glyph.setMouseTransparent(true);
        glyph.setOpacity(0.9);

        StackPane host = new StackPane(circle, glyph);
        host.getStyleClass().addAll("traffic-host", "interactive");
        host.setMinSize(15, 15);
        host.setPrefSize(15, 15);
        host.setMaxSize(15, 15);
        UiUtils.installTooltip(host, tooltip);

        host.setOnMouseEntered(event -> glyph.setOpacity(1));
        host.setOnMouseExited(event -> glyph.setOpacity(0.9));
        host.setOnMousePressed(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                event.consume();
            }
        });
        host.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                event.consume();
                action.run();
            }
        });
        return host;
    }

    private void installDragHandlers() {
        dragArea.setOnMousePressed(event -> {
            if (event.getButton() != MouseButton.PRIMARY || isInteractive(event.getTarget()) || maximized) {
                return;
            }
            moving = true;
            dragStartScreenX = event.getScreenX();
            dragStartScreenY = event.getScreenY();
            dragStartWindowX = stage.getX();
            dragStartWindowY = stage.getY();
            stage.toFront();
        });
        dragArea.setOnMouseDragged(event -> {
            if (!moving) {
                return;
            }
            stage.setX(dragStartWindowX + event.getScreenX() - dragStartScreenX);
            stage.setY(dragStartWindowY + event.getScreenY() - dragStartScreenY);
            event.consume();
        });
        dragArea.setOnMouseReleased(event -> moving = false);
        dragArea.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY
                    && event.getClickCount() == 2
                    && !isInteractive(event.getTarget())) {
                toggleMaximize();
                event.consume();
            }
        });
    }

    private void installResizeHandlers(Scene scene) {
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            if (maximized || resizing) {
                return;
            }
            int direction = directionAt(event.getSceneX(), event.getSceneY());
            if (direction == 0) {
                if (scene.getCursor() != Cursor.DEFAULT) {
                    scene.setCursor(Cursor.DEFAULT);
                }
            } else {
                scene.setCursor(cursorFor(direction));
            }
        });

        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (maximized || event.getButton() != MouseButton.PRIMARY) {
                return;
            }
            int direction = directionAt(event.getSceneX(), event.getSceneY());
            if (direction == 0) {
                return;
            }
            resizing = true;
            resizeDirection = direction;
            resizeStartScreenX = event.getScreenX();
            resizeStartScreenY = event.getScreenY();
            resizeStartX = stage.getX();
            resizeStartY = stage.getY();
            resizeStartWidth = stage.getWidth();
            resizeStartHeight = stage.getHeight();
            scene.setCursor(cursorFor(direction));
            event.consume();
        });

        scene.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> {
            if (!resizing) {
                return;
            }
            double dx = event.getScreenX() - resizeStartScreenX;
            double dy = event.getScreenY() - resizeStartScreenY;
            double minWidth = Math.max(720, stage.getMinWidth());
            double minHeight = Math.max(540, stage.getMinHeight());

            double newX = resizeStartX;
            double newY = resizeStartY;
            double newWidth = resizeStartWidth;
            double newHeight = resizeStartHeight;

            if ((resizeDirection & W) != 0) {
                newWidth = Math.max(minWidth, resizeStartWidth - dx);
                newX = resizeStartX + resizeStartWidth - newWidth;
            } else if ((resizeDirection & E) != 0) {
                newWidth = Math.max(minWidth, resizeStartWidth + dx);
            }
            if ((resizeDirection & N) != 0) {
                newHeight = Math.max(minHeight, resizeStartHeight - dy);
                newY = resizeStartY + resizeStartHeight - newHeight;
            } else if ((resizeDirection & S) != 0) {
                newHeight = Math.max(minHeight, resizeStartHeight + dy);
            }

            stage.setX(newX);
            stage.setY(newY);
            stage.setWidth(newWidth);
            stage.setHeight(newHeight);
            event.consume();
        });

        scene.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
            if (!resizing) {
                return;
            }
            resizing = false;
            resizeDirection = 0;
            scene.setCursor(directionAt(event.getSceneX(), event.getSceneY()) == 0
                    ? Cursor.DEFAULT
                    : cursorFor(directionAt(event.getSceneX(), event.getSceneY())));
            event.consume();
        });
    }

    private int directionAt(double x, double y) {
        Scene scene = root.getScene();
        if (scene == null || maximized) {
            return 0;
        }
        double width = scene.getWidth();
        double height = scene.getHeight();
        int direction = 0;
        if (x <= RESIZE_MARGIN) {
            direction |= W;
        } else if (x >= width - RESIZE_MARGIN) {
            direction |= E;
        }
        if (y <= RESIZE_MARGIN) {
            direction |= N;
        } else if (y >= height - RESIZE_MARGIN) {
            direction |= S;
        }
        return direction;
    }

    private static Cursor cursorFor(int direction) {
        return switch (direction) {
            case N -> Cursor.N_RESIZE;
            case S -> Cursor.S_RESIZE;
            case W -> Cursor.W_RESIZE;
            case E -> Cursor.E_RESIZE;
            case N | W -> Cursor.NW_RESIZE;
            case N | E -> Cursor.NE_RESIZE;
            case S | W -> Cursor.SW_RESIZE;
            case S | E -> Cursor.SE_RESIZE;
            default -> Cursor.DEFAULT;
        };
    }

    private Screen currentScreen() {
        var screens = Screen.getScreensForRectangle(stage.getX(), stage.getY(), 1, 1);
        return screens.isEmpty() ? Screen.getPrimary() : screens.get(0);
    }

    private boolean isInteractive(Object target) {
        if (!(target instanceof Node node)) {
            return false;
        }
        Node current = node;
        while (current != null) {
            if (current instanceof ButtonBase
                    || current instanceof TextInputControl
                    || current instanceof Slider
                    || current instanceof Toggle) {
                return true;
            }
            if (current.getStyleClass().contains("interactive")
                    || current.getStyleClass().contains("window-controls")) {
                return true;
            }
            if (current == dragArea) {
                break;
            }
            current = current.getParent();
        }
        return false;
    }
}
