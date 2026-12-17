package com.zllcy.music.ui;

import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;

import java.net.URL;

/**
 * ZLLCY MUSIC 品牌图标的唯一来源。应用内 Logo 和原生任务栏图标
 * 均从同一套 PNG 资源加载。
 */
public final class AppBrand {

    private static final String ICON_RESOURCE = "/com/zllcy/music/images/app-icon-%d.png";
    private static final int[] STAGE_ICON_SIZES = {16, 20, 24, 32, 40, 48, 64, 128, 256, 512};
    private static Image logoImage;

    private AppBrand() {
    }

    /** 注册所有栅格尺寸，使 Windows 任务栏可以使用与标题栏完全一致的标识。 */
    public static void installStageIcons(Stage stage) {
        boolean loaded = false;
        for (int size : STAGE_ICON_SIZES) {
            URL resource = resource(size);
            if (resource != null) {
                stage.getIcons().add(new Image(resource.toExternalForm(), size, size, true, true));
                loaded = true;
            }
        }
        if (!loaded) {
            System.err.println("Missing application icon resources");
        }
    }

    /** 返回标题栏 Logo，它与任务栏图标使用同一个文件。 */
    public static ImageView logoView(double size) {
        ImageView view = new ImageView(logoImage());
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setMouseTransparent(true);
        return view;
    }

    private static Image logoImage() {
        if (logoImage == null) {
            URL resource = resource(256);
            if (resource == null) {
                throw new IllegalStateException("Missing application logo resource");
            }
            logoImage = new Image(resource.toExternalForm(), 256, 256, true, true);
        }
        return logoImage;
    }

    private static URL resource(int size) {
        return AppBrand.class.getResource(ICON_RESOURCE.formatted(size));
    }
}
