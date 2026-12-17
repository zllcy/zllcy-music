package com.zllcy.music;

import com.zllcy.music.ui.AppBrand;
import com.zllcy.music.ui.MainView;
import com.zllcy.music.ui.WindowAppearance;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.net.URL;

/** JavaFX 应用入口。使用系统原生标题栏和窗口控制，保证移动、缩放和最大化流畅。 */
public final class MusicApp extends Application {

    private static final double MIN_WIDTH = 1040;
    private static final double MIN_HEIGHT = 700;

    private MainView mainView;

    @Override
    public void start(Stage stage) {
        stage.initStyle(StageStyle.DECORATED);
        stage.setTitle("ZLLCY MUSIC");
        AppBrand.installStageIcons(stage);

        Rectangle2D visual = Screen.getPrimary().getVisualBounds();
        double width = Math.min(1280, Math.max(MIN_WIDTH, visual.getWidth() - 72));
        double height = Math.min(860, Math.max(MIN_HEIGHT, visual.getHeight() - 72));
        // 保持最小尺寸，确保较小的笔记本电脑屏幕也能正常使用。
        stage.setMinWidth(Math.min(MIN_WIDTH, width));
        stage.setMinHeight(Math.min(MIN_HEIGHT, height));

        mainView = new MainView(stage);
        Scene scene = new Scene(mainView, width, height);
        URL stylesheet = MusicApp.class.getResource("/com/zllcy/music/styles/app.css");
        if (stylesheet != null) {
            scene.getStylesheets().add(stylesheet.toExternalForm());
        } else {
            System.err.println("Missing stylesheet: /com/zllcy/music/styles/app.css");
        }

        stage.setScene(scene);
        stage.setX(visual.getMinX() + (visual.getWidth() - width) / 2);
        stage.setY(visual.getMinY() + (visual.getHeight() - height) / 2);
        stage.setOnCloseRequest(event -> {
            if (mainView != null) {
                mainView.shutdown();
            }
        });
        mainView.themeProperty().addListener((obs, oldTheme, newTheme) -> {
            if (newTheme != null) {
                WindowAppearance.apply(newTheme);
            }
        });
        stage.show();
        WindowAppearance.apply(mainView.themeProperty().get());
        // 首次显示后窗口句柄可能稍晚才可枚举，再补一次即可。
        Platform.runLater(() -> WindowAppearance.apply(mainView.themeProperty().get()));
        mainView.initialize();
    }

    @Override
    public void stop() {
        if (mainView != null) {
            mainView.shutdown();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
