package com.remote.server;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.IBinder;

public class RemoteService extends Service {

    public static final int WS_PORT = 9090;
    public static final int HTTP_PORT = 9091;
    private static final int NOTIF_ID = 1001;
    private static final String CHANNEL = "remote_control";

    static volatile boolean running = false;
    static volatile ControlServer controlServer;
    static volatile FileServer fileServer;

    MediaProjection projection;
    ScreenCapture screenCapture;
    AudioCapture audioCapture;
    InputExecutor input;
    FileManager fileManager;

    public static boolean isRunning() {
        return running;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getStringExtra("action");
        if ("stop".equals(action)) {
            stopAll();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;

        int code = intent.getIntExtra("code", 0);
        Intent data = null;
        if (Build.VERSION.SDK_INT >= 33) {
            data = intent.getParcelableExtra("data", Intent.class);
        } else {
            data = intent.getParcelableExtra("data");
        }
        if (code == 0 || data == null) {
            AppLog.log("缺少媒体投影授权数据");
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground();

        MediaProjectionManager mpm =
                (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = mpm.getMediaProjection(code, data);
        if (projection == null) {
            AppLog.log("媒体投影获取失败");
            stopSelf();
            return START_NOT_STICKY;
        }

        try {
            startCore();
            running = true;
            AppLog.log("远程服务已启动 WS:" + WS_PORT + " HTTP:" + HTTP_PORT);
        } catch (Exception e) {
            AppLog.log("启动失败：" + e.getMessage());
            stopAll();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startCore() throws Exception {
        input = new InputExecutor();
        fileManager = new FileManager();

        // 1. 先启动 WebSocket + HTTP 服务器（核心通信，必须成功）
        controlServer = new ControlServer(WS_PORT, this);
        controlServer.setReuseAddr(true);
        controlServer.start();
        Thread.sleep(300); // 等待 WebSocket 绑定完成

        fileServer = new FileServer(HTTP_PORT, fileManager);
        fileServer.start();
        Thread.sleep(200);

        // 2. 屏幕捕获（失败不影响服务，只是没有画面）
        try {
            screenCapture = new ScreenCapture(this, projection, jpeg -> sendBinary((byte) 0x01, jpeg));
            screenCapture.start();
            AppLog.log("屏幕捕获已启动");
        } catch (Throwable t) {
            AppLog.log("屏幕捕获失败(不影响连接)：" + t.getMessage());
            screenCapture = null;
        }

        // 3. 音频捕获（失败不影响服务）
        try {
            audioCapture = new AudioCapture(this, projection, pcm -> sendBinary((byte) 0x02, pcm));
            audioCapture.start();
            AppLog.log("音频捕获已启动");
        } catch (Throwable t) {
            AppLog.log("音频捕获失败(不影响连接)：" + t.getMessage());
            audioCapture = null;
        }
    }

    static void sendBinary(byte type, byte[] payload) {
        ControlServer cs = controlServer;
        if (cs == null) return;
        byte[] out = new byte[payload.length + 1];
        out[0] = type;
        System.arraycopy(payload, 0, out, 1, payload.length);
        cs.sendAllBinary(out);
    }

    static void sendText(String json) {
        ControlServer cs = controlServer;
        if (cs != null) cs.sendAllText(json);
    }

    private void startForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL,
                    getString(R.string.channel_name),
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription(getString(R.string.channel_desc));
            nm.createNotificationChannel(ch);
        }
        Notification n = new Notification.Builder(this, CHANNEL)
                .setContentTitle("远程被控运行中")
                .setContentText("正在等待控制端连接")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private synchronized void stopAll() {
        running = false;
        try {
            if (screenCapture != null) screenCapture.stop();
        } catch (Exception ignored) {
        }
        try {
            if (audioCapture != null) audioCapture.stop();
        } catch (Exception ignored) {
        }
        try {
            if (projection != null) projection.stop();
        } catch (Exception ignored) {
        }
        try {
            if (controlServer != null) controlServer.stop(0);
        } catch (Exception ignored) {
        }
        try {
            if (fileServer != null) fileServer.stop();
        } catch (Exception ignored) {
        }
        controlServer = null;
        fileServer = null;
        screenCapture = null;
        audioCapture = null;
        projection = null;
        AppLog.log("远程服务已停止");
        stopForeground(true);
    }

    @Override
    public void onDestroy() {
        stopAll();
        super.onDestroy();
    }
}
