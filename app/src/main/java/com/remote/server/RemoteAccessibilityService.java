package com.remote.server;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Path;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 无障碍服务：
 *  - 全局动作（返回/Home/最近任务/通知栏...）
 *  - dispatchGesture 模拟触控点击/滑动/长按（无需 root，Android 7.0+）
 *  - 剪贴板 + 粘贴（ACTION_PASTE）实现任意文字输入（无需 root）
 */
public class RemoteAccessibilityService extends AccessibilityService {

    private static volatile RemoteAccessibilityService INSTANCE;
    private static final AtomicBoolean gestureRunning = new AtomicBoolean(false);

    public static RemoteAccessibilityService get() {
        return INSTANCE;
    }

    public static boolean isRunning() {
        return INSTANCE != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        INSTANCE = this;
        AppLog.log("无障碍服务已连接 (手势支持=" + (Build.VERSION.SDK_INT >= 24) + ")");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        INSTANCE = null;
        AppLog.log("无障碍服务已断开");
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    // ======== 全局动作 ========

    public boolean doGlobal(int action) {
        return performGlobalAction(action);
    }

    // ======== 手势（Android 7.0+） ========

    /** 点击（x, y），返回 true 表示手势已提交 */
    public boolean tap(int x, int y) {
        if (Build.VERSION.SDK_INT < 24) return false;
        Path p = new Path();
        p.moveTo(x, y);
        return dispatchGesture(buildStroke(p, 0, 50), null, null);
    }

    /** 长按：在(x,y)停留 duration 毫秒 */
    public boolean longPress(int x, int y, int duration) {
        if (Build.VERSION.SDK_INT < 24) return false;
        Path p = new Path();
        p.moveTo(x, y);
        return dispatchGesture(buildStroke(p, 0, Math.max(400, duration)), null, null);
    }

    /** 滑动 */
    public boolean swipe(int x1, int y1, int x2, int y2, int duration) {
        if (Build.VERSION.SDK_INT < 24) return false;
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        return dispatchGesture(buildStroke(p, 0, Math.max(100, duration)), null, null);
    }

    private static GestureDescription.StrokeDescription buildStroke(Path path, long startTime, long duration) {
        return new GestureDescription.StrokeDescription(path, startTime, duration);
    }

    private static boolean dispatchGesture(GestureDescription.StrokeDescription stroke,
                                            GestureResultCallback cb, Handler handler) {
        if (INSTANCE == null) return false;
        if (!gestureRunning.compareAndSet(false, true)) {
            // 前一个手势未完成，跳过（不阻塞主线程）
            AppLog.log("手势冲突，已跳过");
            return false;
        }
        GestureDescription.Builder b = new GestureDescription.Builder();
        b.addStroke(stroke);
        final GestureDescription gd = b.build();
        try {
            GestureResultCallback wrapper = new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription g) { gestureRunning.set(false); }
                @Override public void onCancelled(GestureDescription g) { gestureRunning.set(false); }
            };
            return INSTANCE.dispatchGesture(gd, wrapper, handler == null ? new Handler(Looper.getMainLooper()) : handler);
        } catch (Exception e) {
            gestureRunning.set(false);
            AppLog.log("dispatchGesture 失败: " + e.getMessage());
            return false;
        }
    }

    // ======== 文字输入（剪贴板 + 粘贴） ========

    /** 把文本写入剪贴板，然后触发粘贴动作（焦点输入框需要已获得焦点） */
    public boolean pasteText(String text) {
        if (text == null || text.isEmpty()) return false;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = ClipData.newPlainText("arc_paste", text);
            cm.setPrimaryClip(clip);

            // 找到当前焦点节点，执行 ACTION_PASTE
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (focus == null) focus = findEditable(root);
                if (focus != null) {
                    Bundle args = new Bundle();
                    args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_MOVEMENT_GRANULARITY_INT, 1);
                    boolean r = focus.performAction(AccessibilityNodeInfo.ACTION_PASTE);
                    AppLog.log("粘贴动作结果: " + r);
                    return r;
                }
            }
            // 若未找到输入框，使用全局 PASTE（仅部分场景生效）
            AppLog.log("未找到输入焦点，尝试全局 PASTE");
            return performGlobalAction(GLOBAL_ACTION_PASTE);
        } catch (Exception e) {
            AppLog.log("pasteText 失败: " + e.getMessage());
            return false;
        }
    }

    private static AccessibilityNodeInfo findEditable(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isEditable()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo r = findEditable(node.getChild(i));
            if (r != null) return r;
        }
        return null;
    }

    // ======== 按键/DPad 支持 ========

    /** DPad / Enter / Del 等按键通过节点操作模拟 */
    public boolean dpadOrAction(int keyCode) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        int action = -1;
        switch (keyCode) {
            case 19: action = AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD; break; // UP
            case 20: action = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD; break;  // DOWN
            case 66: // ENTER
                AccessibilityNodeInfo f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (f != null) return f.performAction(AccessibilityNodeInfo.ACTION_NEXT_AT_MOVEMENT_GRANULARITY, args(AccessibilityNodeInfo.MOVEMENT_GRANULARITY_LINE));
                return false;
            case 67: // DEL
                // 用选择末尾+cut 模拟删除一个字符
                return simulateDel();
            case 62: // SPACE
                return pasteText(" ");
            case 61: // TAB
                return pasteText("\t");
            default: return false;
        }
        if (action >= 0) {
            AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (focus == null) focus = root;
            return focus.performAction(action);
        }
        return false;
    }

    private static Bundle args(int granularity) {
        Bundle b = new Bundle();
        b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_MOVEMENT_GRANULARITY_INT, granularity);
        return b;
    }

    private boolean simulateDel() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focus == null) focus = findEditable(root);
        if (focus == null) return false;
        try {
            CharSequence txt = focus.getText();
            if (txt == null || txt.length() == 0) return true;
            String newText = txt.subSequence(0, txt.length() - 1).toString();
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText);
            return focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        } catch (Exception e) {
            return false;
        }
    }

    // Android 13+ 全局 PASTE 常量
    private static final int GLOBAL_ACTION_PASTE = 14;
}
