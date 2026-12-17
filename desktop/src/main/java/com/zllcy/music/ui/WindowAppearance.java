package com.zllcy.music.ui;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.zllcy.music.model.AppTheme;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 让 Windows 原生标题栏跟随应用的浅色 / 深色主题。
 * 通过 DWM 的标题栏、文字和边框颜色属性着色；旧版系统不支持时静默保留默认外观。
 */
public final class WindowAppearance {

    private static final String WINDOW_TITLE = "ZLLCY MUSIC";
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE_OLD = 19;
    private static final int DWMWA_BORDER_COLOR = 34;
    private static final int DWMWA_CAPTION_COLOR = 35;
    private static final int DWMWA_TEXT_COLOR = 36;

    private static final boolean WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).contains("win");

    private WindowAppearance() {
    }

    public static void apply(AppTheme theme) {
        if (!WINDOWS) {
            return;
        }
        try {
            Pointer window = findWindow();
            if (window == null) {
                return;
            }
            // 颜色与 app.css 中两套主题的深色 / 浅色底保持一致。
            boolean dark = theme != AppTheme.LIGHT;
            if (setInt(window, DWMWA_USE_IMMERSIVE_DARK_MODE, dark ? 1 : 0) != 0) {
                // Windows 10 早期版本使用属性 19。
                setInt(window, DWMWA_USE_IMMERSIVE_DARK_MODE_OLD, dark ? 1 : 0);
            }
            setColor(window, DWMWA_CAPTION_COLOR, dark ? 0x17141B : 0xF8F6F9);
            setColor(window, DWMWA_TEXT_COLOR, dark ? 0xF7F3F9 : 0x211A28);
            setColor(window, DWMWA_BORDER_COLOR, dark ? 0x2A2531 : 0xE7E2EA);
        } catch (Throwable error) {
            // 旧版 Windows 可能不支持这些 DWM 属性，保留系统默认标题栏即可。
            System.err.println("Cannot apply window appearance: " + error.getMessage());
        }
    }

    private static void setColor(Pointer window, int attribute, int rgb) {
        // DWM 的 COLORREF 是 0x00BBGGRR，而界面里习惯使用 0xRRGGBB。
        int colorRef = ((rgb & 0xFF) << 16) | (rgb & 0x00FF00) | ((rgb >> 16) & 0xFF);
        setInt(window, attribute, colorRef);
    }

    private static int setInt(Pointer window, int attribute, int value) {
        return DwmApi.INSTANCE.DwmSetWindowAttribute(window, attribute, new IntByReference(value), 4);
    }

    private static Pointer findWindow() {
        int processId = (int) ProcessHandle.current().pid();
        AtomicReference<Pointer> found = new AtomicReference<>();
        User32.INSTANCE.EnumWindows((window, data) -> {
            if (!User32.INSTANCE.IsWindowVisible(window)) {
                return true;
            }
            IntByReference windowProcessId = new IntByReference();
            User32.INSTANCE.GetWindowThreadProcessId(window, windowProcessId);
            if (windowProcessId.getValue() != processId) {
                return true;
            }
            byte[] title = new byte[256];
            int length = User32.INSTANCE.GetWindowTextA(window, title, title.length);
            String text = length <= 0 ? "" : new String(title, 0, length, StandardCharsets.ISO_8859_1);
            if (WINDOW_TITLE.equals(text)) {
                found.set(window);
                return false;
            }
            return true;
        }, Pointer.NULL);
        return found.get();
    }

    private interface User32 extends StdCallLibrary {
        User32 INSTANCE = Native.load("user32", User32.class);

        boolean EnumWindows(EnumWindowsProc callback, Pointer data);

        int GetWindowThreadProcessId(Pointer window, IntByReference processId);

        boolean IsWindowVisible(Pointer window);

        int GetWindowTextA(Pointer window, byte[] text, int maxLength);
    }

    private interface DwmApi extends StdCallLibrary {
        DwmApi INSTANCE = Native.load("dwmapi", DwmApi.class);

        int DwmSetWindowAttribute(Pointer window, int attribute, IntByReference value, int size);
    }

    private interface EnumWindowsProc extends StdCallLibrary.StdCallCallback {
        boolean invoke(Pointer window, Pointer data);
    }
}
