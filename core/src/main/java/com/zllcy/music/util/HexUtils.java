package com.zllcy.music.util;

/** 小写十六进制转换；避免依赖部分 Android 版本不提供的 API。 */
public final class HexUtils {

    private static final char[] DIGITS = "0123456789abcdef".toCharArray();

    private HexUtils() {
    }

    public static String formatHex(byte[] bytes) {
        char[] chars = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xff;
            chars[i * 2] = DIGITS[value >>> 4];
            chars[i * 2 + 1] = DIGITS[value & 0x0f];
        }
        return new String(chars);
    }
}
