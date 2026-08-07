package com.remote.server;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 全局日志缓冲，供 Activity 与 Service 共用。
 */
public class AppLog {
    private static final StringBuilder SB = new StringBuilder();
    private static final int MAX = 400;
    private static final SimpleDateFormat SDF =
            new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    public static synchronized void log(String msg) {
        SB.append(SDF.format(new Date())).append("  ").append(msg).append('\n');
        // 超长裁剪
        if (SB.length() > 20000) {
            SB.delete(0, SB.length() - 20000);
        }
    }

    public static synchronized String get() {
        return SB.toString();
    }

    public static synchronized void clear() {
        SB.setLength(0);
    }

    /** 仅保留最近 MAX 行的裁剪（按行） */
    public static synchronized void trim() {
        String[] lines = SB.toString().split("\n");
        if (lines.length <= MAX) return;
        SB.setLength(0);
        for (int i = lines.length - MAX; i < lines.length; i++) {
            SB.append(lines[i]).append('\n');
        }
    }
}
