package com.remote.server;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;

public class MainActivity extends Activity {

    private static final int REQ_PROJECTION = 100;
    private static final int REQ_PERM_AUDIO = 101;

    private TextView tvIp, tvStatus, tvRoot, tvA11y, tvLog;
    private Button btnStart, btnStop, btnStorage, btnA11y;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private int projectionCode = 0;
    private Intent projectionData = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setContentView(R.layout.activity_main);
        } catch (Throwable t) {
            toast("资源加载失败: " + t.getMessage());
            // 直接用代码创建基本 UI 兜底
            createFallbackUI();
            return;
        }

        try {
            tvIp = findViewById(R.id.tvIp);
            tvStatus = findViewById(R.id.tvStatus);
            tvRoot = findViewById(R.id.tvRoot);
            tvA11y = findViewById(R.id.tvA11y);
            tvLog = findViewById(R.id.tvLog);
            btnStart = findViewById(R.id.btnStart);
            btnStop = findViewById(R.id.btnStop);
            btnStorage = findViewById(R.id.btnStorage);
            btnA11y = findViewById(R.id.btnA11y);
        } catch (Throwable t) {
            AppLog.log("findViewById 失败: " + t.getMessage());
        }

        AppLog.log("应用启动 Android=" + Build.VERSION.SDK_INT
                + " 型号=" + Build.MODEL + " 厂商=" + Build.MANUFACTURER);

        if (btnStart != null) btnStart.setOnClickListener(v -> onStartClicked());
        if (btnStop != null) btnStop.setOnClickListener(v -> onStopClicked());
        if (btnStorage != null) btnStorage.setOnClickListener(v -> openAllFilesPermission());
        if (btnA11y != null) btnA11y.setOnClickListener(v -> openAccessibilitySettings());

        // Android 13+ POST_NOTIFICATIONS 授权（启动前台服务之前必须先给通知权限，部分系统会闪退）
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            try {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 200);
            } catch (Throwable ignored) {}
        }

        // MIUI/ColorOS 等国产系统建议先开启通知监听（提升前台服务存活率）
    }

    private void createFallbackUI() {
        // 极端兜底：资源加载失败也要给个启动入口
        android.widget.LinearLayout ll = new android.widget.LinearLayout(this);
        ll.setOrientation(android.widget.LinearLayout.VERTICAL);
        btnStart = new Button(this);
        btnStart.setText("启动服务（无资源模式）");
        btnStart.setOnClickListener(v -> onStartClicked());
        ll.addView(btnStart);
        tvLog = new TextView(this);
        tvLog.setPadding(16, 16, 16, 16);
        ll.addView(tvLog);
        setContentView(ll);
    }

    private void onStartClicked() {
        // 1. 通知权限检查 (Android 13+)
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            toast("请先允许通知权限，否则前台服务无法启动");
            try {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 200);
            } catch (Throwable ignored) {}
            return;
        }

        // 2. 无障碍引导（无 root 时必须开启）
        if (!isRooted() && !isA11yEnabled()) {
            toast("检测到未 root，将自动跳转开启无障碍服务（用于点击/打字控制）");
            AppLog.log("无 root 且未开启无障碍，提示引导");
            handler.postDelayed(this::openAccessibilitySettings, 400);
            // 仍然允许继续（至少可以看画面+系统按键）
        }

        // 3. 录音权限
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            AppLog.log("申请录音权限");
            try {
                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQ_PERM_AUDIO);
            } catch (Throwable t) {
                AppLog.log("申请录音权限失败: " + t.getMessage());
            }
            return;
        }

        if (RemoteService.isRunning()) {
            toast("服务已在运行");
            return;
        }

        // 4. 请求媒体投影授权
        AppLog.log("请求媒体投影授权...");
        try {
            MediaProjectionManager mpm =
                    (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            Intent captureIntent = mpm.createScreenCaptureIntent();
            startActivityForResult(captureIntent, REQ_PROJECTION);
        } catch (Throwable t) {
            AppLog.log("请求媒体投影失败: " + t.getMessage());
            toast("系统不支持屏幕捕获: " + t.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        try { super.onActivityResult(requestCode, resultCode, data); } catch (Throwable ignored) {}
        if (requestCode == REQ_PROJECTION) {
            if (resultCode == RESULT_OK && data != null) {
                projectionCode = resultCode;
                projectionData = data;
                startRemoteService();
            } else {
                AppLog.log("媒体投影授权被拒绝 resultCode=" + resultCode);
                toast("需要屏幕捕获授权才能使用");
            }
        }
    }

    private void startRemoteService() {
        AppLog.log("启动远程服务");
        try {
            Intent svc = new Intent(this, RemoteService.class);
            svc.putExtra("action", "start");
            svc.putExtra("code", projectionCode);
            svc.putExtra("data", projectionData);
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
            toast("服务已启动，如仍闪退请查看下方日志");
        } catch (Throwable t) {
            AppLog.log("启动服务失败: " + t.getClass().getSimpleName() + " " + t.getMessage());
            toast("启动失败: " + t.getMessage());
        }
    }

    private void onStopClicked() {
        try {
            Intent svc = new Intent(this, RemoteService.class);
            svc.putExtra("action", "stop");
            startService(svc);
            toast("正在停止服务...");
        } catch (Throwable t) {
            AppLog.log("停止服务失败: " + t.getMessage());
        }
    }

    private void openAllFilesPermission() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Intent i = new Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                } catch (Exception e2) {
                    toast("无法打开文件权限页面，请到系统设置-应用中设置");
                }
            }
        } else {
            try {
                requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 300);
            } catch (Throwable ignored) {}
        }
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            toast("在列表中找到【" + getString(R.string.app_name) + "】并开启服务");
        } catch (Throwable t) {
            toast("无法跳转无障碍设置，请手动进入系统设置-无障碍");
        }
    }

    private String getLocalIp() {
        try {
            for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
                 en.hasMoreElements(); ) {
                NetworkInterface intf = en.nextElement();
                for (Enumeration<InetAddress> ea = intf.getInetAddresses(); ea.hasMoreElements(); ) {
                    InetAddress addr = ea.nextElement();
                    if (!addr.isLoopbackAddress() && addr instanceof Inet4Address) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "未知";
    }

    private boolean isRooted() {
        try {
            String[] paths = {"/system/bin/su", "/system/xbin/su", "/sbin/su",
                    "/vendor/bin/su", "/system/sbin/su"};
            for (String p : paths) {
                if (new File(p).exists()) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean isA11yEnabled() {
        try {
            String enabled = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return enabled != null && enabled.contains(getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void toast(String msg) {
        try { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) {}
    }

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            try {
                if (tvIp != null) tvIp.setText("本机IP：" + getLocalIp());
                boolean root = isRooted();
                boolean a11y = isA11yEnabled();
                if (tvRoot != null) {
                    String rootInfo = root ? "已root" : "未root";
                    if (!root && a11y) rootInfo += " ✔无障碍已开（可触控/打字）";
                    else if (!root) rootInfo += " ✘需开启无障碍（否则仅查看+系统按键）";
                    else rootInfo += "（原生触控/打字）";
                    tvRoot.setText(rootInfo);
                }
                if (tvA11y != null) {
                    tvA11y.setText("无障碍服务：" + (a11y ? "已开启 ✓" : "未开启（点右侧按钮开启）"));
                }
                if (tvStatus != null) {
                    tvStatus.setText("服务状态：" + (RemoteService.isRunning() ? "运行中 ✓" : "未运行"));
                }
                AppLog.trim();
                if (tvLog != null) tvLog.setText(AppLog.get());
            } catch (Throwable ignored) {}
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        try { handler.post(refresher); } catch (Throwable ignored) {}
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { handler.removeCallbacks(refresher); } catch (Throwable ignored) {}
    }
}
