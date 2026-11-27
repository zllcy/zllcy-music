package com.zllcy.music;

import com.zllcy.music.ui.AppBrand;
import com.zllcy.music.ui.MainView;
import javafx.application.Application;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.net.URL;

/** JavaFX 应用入口。窗口采用无系统装饰，由界面自身绘制圆角。 */
public final class MusicApp extends Application {

    private static final double MIN_WIDTH = 1040;
    private static final double MIN_HEIGHT = 700;

    private MainView mainView;

    @Override
    public void start(Stage stage) {
        stage.initStyle(StageStyle.TRANSPARENT);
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
        scene.setFill(Color.TRANSPARENT);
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
        stage.show();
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
