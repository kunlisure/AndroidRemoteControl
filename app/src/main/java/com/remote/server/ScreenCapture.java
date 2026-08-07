package com.remote.server;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/**
 * 屏幕捕获：MediaProjection + ImageReader → JPEG。
 * 对高版本与国产系统做全面崩溃保护。
 */
public class ScreenCapture {

    public interface FrameCallback {
        void onFrame(byte[] jpeg);
    }

    private final Context ctx;
    private final MediaProjection projection;
    private final FrameCallback callback;

    private int width, height, density;
    private volatile int quality = 50;
    private volatile boolean enabled = true;
    private volatile long minIntervalMs = 60;

    private ImageReader imageReader;
    private VirtualDisplay virtualDisplay;
    private HandlerThread ht;
    private Handler handler;
    private long lastSent = 0;
    private volatile boolean stopped = false;

    public ScreenCapture(Context ctx, MediaProjection projection, FrameCallback callback) {
        this.ctx = ctx;
        this.projection = projection;
        this.callback = callback;
    }

    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getDensity() { return density; }

    public void setQuality(int q) {
        if (q < 10) q = 10;
        if (q > 100) q = 100;
        this.quality = q;
    }

    public void setEnabled(boolean on) {
        this.enabled = on;
    }

    public void start() throws Exception {
        if (projection == null) throw new IllegalStateException("MediaProjection is null");

        // —— 获取屏幕尺寸（API 30+ 已废弃 getDefaultDisplay，做分支保护）——
        try {
            DisplayMetrics dm = new DisplayMetrics();
            if (Build.VERSION.SDK_INT >= 30) {
                Display display = ctx.getDisplay();
                if (display != null) {
                    display.getRealMetrics(dm);
                } else {
                    WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                    if (wm != null && wm.getDefaultDisplay() != null) {
                        wm.getDefaultDisplay().getRealMetrics(dm);
                    } else {
                        dm.widthPixels = 720;
                        dm.heightPixels = 1280;
                        dm.densityDpi = 320;
                    }
                }
            } else {
                WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                wm.getDefaultDisplay().getRealMetrics(dm);
            }
            width = dm.widthPixels;
            height = dm.heightPixels;
            density = dm.densityDpi;
        } catch (Throwable t) {
            AppLog.log("获取屏幕尺寸失败，使用降级尺寸: " + t.getMessage());
            Configuration cfg = ctx.getResources().getConfiguration();
            width = cfg.screenWidthDp * (cfg.densityDpi / 160);
            height = cfg.screenHeightDp * (cfg.densityDpi / 160);
            density = cfg.densityDpi;
            if (width <= 0) width = 720;
            if (height <= 0) height = 1280;
            if (density <= 0) density = 320;
        }

        // 限制最大边长，降低码率
        int maxSide = 1280;
        if (Math.max(width, height) > maxSide) {
            float scale = maxSide / (float) Math.max(width, height);
            width = Math.round(width * scale);
            height = Math.round(height * scale);
        }
        // 确保尺寸是 2 的倍数（某些编码器要求）
        if (width % 2 != 0) width -= 1;
        if (height % 2 != 0) height -= 1;

        ht = new HandlerThread("ScreenCapture");
        ht.start();
        handler = new Handler(ht.getLooper());

        // 创建 ImageReader（PixelFormat.RGBA_8888 兼容性最好）
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
        imageReader.setOnImageAvailableListener(reader -> {
            if (stopped) return;
            Image image = null;
            try {
                image = reader.acquireLatestImage();
                if (image == null) return;
                long now = System.currentTimeMillis();
                if (now - lastSent < minIntervalMs) {
                    image.close();
                    return;
                }
                if (!enabled) {
                    image.close();
                    return;
                }
                lastSent = now;
                byte[] jpeg = toJpeg(image);
                if (jpeg != null && jpeg.length > 0) {
                    try { callback.onFrame(jpeg); } catch (Throwable ignored) {}
                }
            } catch (Throwable t) {
                AppLog.log("抓帧异常：" + t.getMessage());
            } finally {
                if (image != null) try { image.close(); } catch (Throwable ignored) {}
            }
        }, handler);

        // 创建 VirtualDisplay
        try {
            virtualDisplay = projection.createVirtualDisplay("RemoteScreen",
                    width, height, density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.getSurface(), null, handler);
        } catch (Throwable t) {
            AppLog.log("createVirtualDisplay 失败，尝试不带 AUTO_MIRROR 标志: " + t.getMessage());
            virtualDisplay = projection.createVirtualDisplay("RemoteScreen",
                    width, height, density,
                    0, // 最小 flag
                    imageReader.getSurface(), null, handler);
        }

        AppLog.log("屏幕捕获已启动 " + width + "x" + height + " @" + density);
    }

    private byte[] toJpeg(Image image) {
        Bitmap bmp = null;
        Bitmap cropped = null;
        try {
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int rowPadding = rowStride - pixelStride * width;

            if (rowPadding == 0) {
                bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                bmp.copyPixelsFromBuffer(buffer);
            } else {
                int bmpWidth = width + rowPadding / pixelStride;
                if (bmpWidth < width) bmpWidth = width;
                bmp = Bitmap.createBitmap(bmpWidth, height, Bitmap.Config.ARGB_8888);
                bmp.copyPixelsFromBuffer(buffer);
                try {
                    cropped = Bitmap.createBitmap(bmp, 0, 0, width, height);
                    bmp.recycle();
                    bmp = cropped;
                    cropped = null;
                } catch (Throwable t) {
                    AppLog.log("Bitmap 裁剪失败: " + t.getMessage());
                }
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream(64 * 1024);
            boolean ok = bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos);
            if (!ok) return null;
            return baos.toByteArray();
        } catch (Throwable t) {
            AppLog.log("toJpeg 转换失败: " + t.getMessage());
            return null;
        } finally {
            if (bmp != null) try { bmp.recycle(); } catch (Throwable ignored) {}
            if (cropped != null) try { cropped.recycle(); } catch (Throwable ignored) {}
        }
    }

    public void stop() {
        stopped = true;
        try {
            if (virtualDisplay != null) virtualDisplay.release();
        } catch (Throwable ignored) {}
        try {
            if (imageReader != null) imageReader.close();
        } catch (Throwable ignored) {}
        if (ht != null) {
            try { ht.quitSafely(); } catch (Throwable ignored) {}
        }
        virtualDisplay = null;
        imageReader = null;
        ht = null;
        handler = null;
        AppLog.log("屏幕捕获已停止");
    }
}
