package com.elasticpanel.core.util;

import java.util.Locale;

/**
 * 字节数格式化工具，供 HTTP 客户端与界面共用。
 */
public final class ByteSizes {

    private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB"};

    private ByteSizes() {
    }

    /**
     * 将字节数格式化为可读文本。0 或负数输出 "0 B"，其余保留一位小数。
     */
    public static String format(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        double value = bytes;
        int unit = 0;
        while (value >= 1024.0 && unit < UNITS.length - 1) {
            value /= 1024.0;
            unit++;
        }
        return unit == 0 ? bytes + " B" : String.format(Locale.ROOT, "%.1f %s", value, UNITS[unit]);
    }
}
