package com.zllcy.music.ui;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.zllcy.music.model.AppTheme;

import java.util.Locale;

/** 读取 Windows 系统应用主题（浅色 / 深色）。 */
public final class SystemTheme {

    private static final boolean WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).contains("win");
    private static final int HKEY_CURRENT_USER = 0x80000001;
    private static final int RRF_RT_REG_DWORD = 0x00000010;
    private static final WString SUB_KEY = new WString(
            "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize");
    private static final WString VALUE_NAME = new WString("AppsUseLightTheme");

    private SystemTheme() {
    }

    public static AppTheme current() {
        if (!WINDOWS) {
            return AppTheme.DARK;
        }
        try {
            Memory data = new Memory(4);
            IntByReference type = new IntByReference();
            IntByReference size = new IntByReference(4);
            int result = Advapi32.INSTANCE.RegGetValueW(
                    HKEY_CURRENT_USER, SUB_KEY, VALUE_NAME,
                    RRF_RT_REG_DWORD, type, data, size);
            if (result != 0 || size.getValue() < 4) {
                return AppTheme.DARK;
            }
            return data.getInt(0) == 0 ? AppTheme.DARK : AppTheme.LIGHT;
        } catch (Throwable error) {
            return AppTheme.DARK;
        }
    }

    private interface Advapi32 extends StdCallLibrary {
        Advapi32 INSTANCE = Native.load("advapi32", Advapi32.class);

        int RegGetValueW(int hkey, WString subKey, WString value, int flags,
                IntByReference type, Pointer data, IntByReference dataSize);
    }
}
