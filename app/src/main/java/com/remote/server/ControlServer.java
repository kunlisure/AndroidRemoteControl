package com.remote.server;

import android.content.Context;
import android.media.AudioManager;
import android.view.KeyEvent;

import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetSocketAddress;
import java.nio.ByteBuffer;

/**
 * WebSocket 服务器（默认 9090）：
 * 接收控制端文本指令（JSON），分发到输入/文件/捕获模块。
 * 安卓→网页：屏幕/音频为二进制（首字节类型），状态为文本 JSON。
 */
public class ControlServer extends WebSocketServer {

    private final RemoteService svc;

    ControlServer(int port, RemoteService svc) {
        super(new InetSocketAddress(port));
        this.svc = svc;
        setTcpNoDelay(true);
    }

    @Override
    public void onOpen(WebSocket conn, ClientHandshake handshake) {
        AppLog.log("控制端连接：" + conn.getRemoteSocketAddress());
        sendScreenInfo();
    }

    @Override
    public void onClose(WebSocket conn, int code, String reason, boolean remote) {
        AppLog.log("控制端断开：" + reason);
    }

    @Override
    public void onMessage(WebSocket conn, String message) {
        handle(message);
    }

    @Override
    public void onMessage(WebSocket conn, ByteBuffer message) {
    }

    @Override
    public void onError(WebSocket conn, Exception ex) {
        AppLog.log("WS错误：" + (ex == null ? "" : ex.getMessage()));
    }

    @Override
    public void onStart() {
        AppLog.log("WebSocket服务器已启动 :9090");
    }

    void sendAllText(String s) {
        broadcast(s);
    }

    void sendAllBinary(byte[] b) {
        broadcast(b);
    }

    private void sendScreenInfo() {
        ScreenCapture sc = svc.screenCapture;
        if (sc == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "screen_info");
            o.put("width", sc.getWidth());
            o.put("height", sc.getHeight());
            o.put("density", sc.getDensity());
            sendAllText(o.toString());
        } catch (Exception ignored) {
        }
    }

    private void handle(String msg) {
        try {
            JSONObject o = new JSONObject(msg);
            String type = o.optString("type");
            switch (type) {
                case "hello":
                    sendScreenInfo();
                    break;
                case "click":
                    svc.input.tap(o.optInt("x"), o.optInt("y"));
                    break;
                case "long_click":
                    svc.input.longClick(o.optInt("x"), o.optInt("y"),
                            o.optInt("duration", 800));
                    break;
                case "swipe":
                    svc.input.swipe(o.optInt("x1"), o.optInt("y1"),
                            o.optInt("x2"), o.optInt("y2"),
                            o.optInt("duration", 300));
                    break;
                case "key":
                    svc.input.keyEvent(o.optInt("code"));
                    break;
                case "key_name":
                    handleKeyName(o.optString("name"));
                    break;
                case "text":
                    svc.input.text(o.optString("text"));
                    break;
                case "media":
                    handleMedia(o.optString("action"));
                    break;
                case "file_list":
                    handleFileList(o.optString("path"));
                    break;
                case "screen_quality":
                    if (svc.screenCapture != null)
                        svc.screenCapture.setQuality(o.optInt("quality", 50));
                    break;
                case "audio":
                    if (svc.audioCapture != null)
                        svc.audioCapture.setEnabled(o.optBoolean("on", true));
                    break;
                case "screen":
                    if (svc.screenCapture != null)
                        svc.screenCapture.setEnabled(o.optBoolean("on", true));
                    break;
                default:
                    break;
            }
        } catch (Exception e) {
            AppLog.log("指令解析失败：" + e.getMessage());
        }
    }

    private boolean doGlobal(int action) {
        RemoteAccessibilityService a = RemoteAccessibilityService.get();
        if (a != null) {
            return a.doGlobal(action);
        }
        return false;
    }

    /** 优先用无障碍全局动作，失败则回退到 keyevent(root) */
    private void globalOrKey(int globalAction, int keyCode) {
        if (!doGlobal(globalAction)) {
            svc.input.keyEvent(keyCode);
        }
    }

    private void handleKeyName(String name) {
        if (name == null) return;
        switch (name) {
            case "back":
                globalOrKey(1, 4);
                break;          // GLOBAL_ACTION_BACK / KEYCODE_BACK
            case "home":
                globalOrKey(2, 3);
                break;          // GLOBAL_ACTION_HOME / KEYCODE_HOME
            case "recents":
                globalOrKey(3, 187);
                break;       // GLOBAL_ACTION_RECENTS
            case "notifications":
                doGlobal(4);
                break;        // GLOBAL_ACTION_NOTIFICATIONS
            case "quick_settings":
                doGlobal(5);
                break;     // GLOBAL_ACTION_QUICK_SETTINGS
            case "power_dialog":
                doGlobal(6);
                break;
            case "lock_screen":
                doGlobal(8);
                break;
            case "power":
                svc.input.keyEvent(26);
                break;
            case "menu":
                svc.input.keyEvent(1);
                break;
            case "volume_up":
                adjustVolume(true);
                break;
            case "volume_down":
                adjustVolume(false);
                break;
            case "volume_mute":
                toggleMute();
                break;
            case "dpad_up":
                svc.input.keyEvent(19);
                break;
            case "dpad_down":
                svc.input.keyEvent(20);
                break;
            case "dpad_left":
                svc.input.keyEvent(21);
                break;
            case "dpad_right":
                svc.input.keyEvent(22);
                break;
            case "dpad_center":
                svc.input.keyEvent(23);
                break;
            case "enter":
                svc.input.keyEvent(66);
                break;
            case "del":
                svc.input.keyEvent(67);
                break;
            case "tab":
                svc.input.keyEvent(61);
                break;
            case "escape":
                svc.input.keyEvent(111);
                break;
            case "space":
                svc.input.keyEvent(62);
                break;
            default:
                break;
        }
    }

    private void adjustVolume(boolean up) {
        try {
            AudioManager am = (AudioManager) svc.getSystemService(Context.AUDIO_SERVICE);
            am.adjustVolume(up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI);
        } catch (Exception e) {
            svc.input.keyEvent(up ? 24 : 25);
        }
    }

    private void toggleMute() {
        try {
            AudioManager am = (AudioManager) svc.getSystemService(Context.AUDIO_SERVICE);
            am.adjustVolume(AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
        } catch (Exception e) {
            svc.input.keyEvent(164);
        }
    }

    private void handleMedia(String action) {
        int code;
        switch (action == null ? "" : action) {
            case "play_pause":
                code = 85;
                break;
            case "next":
                code = 87;
                break;
            case "prev":
                code = 88;
                break;
            case "stop":
                code = 86;
                break;
            default:
                return;
        }
        // 优先用系统媒体按键分发（非 root 友好），失败回退 root keyevent
        try {
            AudioManager am = (AudioManager) svc.getSystemService(Context.AUDIO_SERVICE);
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        } catch (Exception e) {
            svc.input.keyEvent(code);
        }
    }

    private void handleFileList(String path) {
        try {
            JSONObject r = new JSONObject();
            r.put("type", "file_list_result");
            r.put("path", path);
            JSONArray arr = new JSONArray();
            for (FileManager.Entry e : svc.fileManager.list(path)) {
                JSONObject f = new JSONObject();
                f.put("name", e.name);
                f.put("dir", e.dir);
                f.put("size", e.size);
                arr.put(f);
            }
            r.put("files", arr);
            sendAllText(r.toString());
        } catch (Exception e) {
            AppLog.log("文件列表失败：" + e.getMessage());
        }
    }
}
