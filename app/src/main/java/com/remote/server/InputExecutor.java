package com.remote.server;

import java.io.File;
import java.io.InputStream;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 输入执行器，三级回退：
 *   1. Root (su -c input ...)  — 最快，全量支持
 *   2. 无障碍服务 dispatchGesture / pasteText  — 无需 root（Android 7.0+ 手势，全版本全局动作）
 *   3. 普通 shell input 命令  — ADB 连接时可用
 *
 * 串行执行避免命令堆积。
 */
public class InputExecutor {

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final boolean rooted;

    public InputExecutor() {
        this.rooted = hasSu();
        AppLog.log("InputExecutor 初始化 root=" + rooted
                + "  a11y=" + RemoteAccessibilityService.isRunning());
    }

    private static boolean hasSu() {
        String[] paths = {"/system/bin/su", "/system/xbin/su", "/sbin/su",
                "/vendor/bin/su", "/system/sbin/su"};
        for (String p : paths) {
            if (new File(p).exists()) return true;
        }
        return false;
    }

    // —— 触控类（手势 / tap / long_press / swipe） ——

    public void tap(int x, int y) {
        // 1) 无障碍手势（无 root，Android 7.0+）
        if (tryA11yTap(x, y)) return;
        // 2) shell
        run("input tap " + x + " " + y,
                new String[]{"input", "tap", String.valueOf(x), String.valueOf(y)});
    }

    public void longClick(int x, int y, int duration) {
        if (tryA11yLong(x, y, duration)) return;
        int d = Math.max(200, duration);
        run("input swipe " + x + " " + y + " " + x + " " + y + " " + d,
                new String[]{"input", "swipe", String.valueOf(x), String.valueOf(y),
                        String.valueOf(x), String.valueOf(y), String.valueOf(d)});
    }

    public void swipe(int x1, int y1, int x2, int y2, int duration) {
        if (tryA11ySwipe(x1, y1, x2, y2, duration)) return;
        int d = Math.max(100, duration);
        run("input swipe " + x1 + " " + y1 + " " + x2 + " " + y2 + " " + d,
                new String[]{"input", "swipe", String.valueOf(x1), String.valueOf(y1),
                        String.valueOf(x2), String.valueOf(y2), String.valueOf(d)});
    }

    // —— 按键 ——

    public void keyEvent(int code) {
        if (tryA11yDpadOrAction(code)) return;
        run("input keyevent " + code,
                new String[]{"input", "keyevent", String.valueOf(code)});
    }

    // —— 文字 ——

    public void text(String text) {
        if (text == null || text.isEmpty()) return;
        if (tryA11yText(text)) return;
        // shell input text 仅支持 ASCII，且某些字符需要转义；作为兜底
        run("input text '" + escape(text) + "'",
                new String[]{"input", "text", text});
    }

    // —— 无障碍辅助方法 ——

    private static boolean tryA11yTap(int x, int y) {
        RemoteAccessibilityService a = RemoteAccessibilityService.get();
        return a != null && a.tap(x, y);
    }

    private static boolean tryA11yLong(int x, int y, int duration) {
        RemoteAccessibilityService a = RemoteAccessibilityService.get();
        return a != null && a.longPress(x, y, duration);
    }

    private static boolean tryA11ySwipe(int x1, int y1, int x2, int y2, int duration) {
        RemoteAccessibilityService a = RemoteAccessibilityService.get();
        return a != null && a.swipe(x1, y1, x2, y2, duration);
    }

    private static boolean tryA11yText(String text) {
        RemoteAccessibilityService a = RemoteAccessibilityService.get();
        return a != null && a.pasteText(text);
    }

    private static boolean tryA11yDpadOrAction(int code) {
        RemoteAccessibilityService a = RemoteAccessibilityService.get();
        if (a == null) return false;
        // 对 DPad/Enter/Del/Space/Tab 等常用按键做节点操作模拟
        switch (code) {
            case 19: case 20: case 21: case 22:   // DPAD up/down/left/right
            case 66: case 67: case 62: case 61:   // enter/del/space/tab
                return a.dpadOrAction(code);
            default:
                return false;
        }
    }

    // —— shell 执行 ——

    private void run(String cmdString, String[] directArgs) {
        executor.submit(() -> {
            if (rooted) {
                try {
                    Process p = new ProcessBuilder("su", "-c", cmdString)
                            .redirectErrorStream(true).start();
                    drain(p);
                    boolean finished = p.waitFor(2, TimeUnit.SECONDS);
                    if (finished && p.exitValue() == 0) {
                        p.destroy();
                        return;
                    }
                    p.destroy();
                } catch (Exception ignored) {
                    // 回退
                }
            }
            try {
                Process p = new ProcessBuilder(directArgs)
                        .redirectErrorStream(true).start();
                drain(p);
                p.waitFor(2, TimeUnit.SECONDS);
                p.destroy();
            } catch (Exception e) {
                AppLog.log("input shell 执行失败：" + e.getMessage());
            }
        });
    }

    private static void drain(Process p) {
        try (InputStream is = p.getInputStream()) {
            byte[] buf = new byte[1024];
            while (is.read(buf) > 0) { /* drop */ }
        } catch (Exception ignored) {
        }
    }

    private static String escape(String s) {
        return s.replace("'", "'\"'\"'");
    }
}
