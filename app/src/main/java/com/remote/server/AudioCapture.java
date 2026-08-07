package com.remote.server;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.os.Build;

/**
 * 音频捕获：基于 MediaProjection 的 AudioPlaybackCapture（Android 10+），
 * 输出 44100Hz / 单声道 / 16bit PCM。
 * 对 MIUI/ColorOS 等国产系统做全面异常保护，任何失败只做日志，不抛出。
 */
public class AudioCapture {

    public interface FrameCallback {
        void onFrame(byte[] pcm);
    }

    private static final int SAMPLE_RATE = 44100;

    private final Context ctx;
    private final MediaProjection projection;
    private final FrameCallback callback;
    private volatile boolean enabled = true;
    private volatile boolean stopped = false;

    private AudioRecord record;
    private Thread thread;

    public AudioCapture(Context ctx, MediaProjection projection, FrameCallback callback) {
        this.ctx = ctx;
        this.projection = projection;
        this.callback = callback;
    }

    public void setEnabled(boolean on) {
        this.enabled = on;
    }

    public void start() {
        if (Build.VERSION.SDK_INT < 29) {
            AppLog.log("音频捕获需要 Android 10+，已跳过");
            return;
        }
        if (projection == null) {
            AppLog.log("projection 为空，跳过音频捕获");
            return;
        }
        try {
            AudioPlaybackCaptureConfiguration config;
            try {
                config = new AudioPlaybackCaptureConfiguration.Builder(projection)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                        .build();
            } catch (Throwable t) {
                AppLog.log("AudioPlaybackCapture 配置失败: " + t.getMessage());
                return;
            }

            AudioFormat format;
            try {
                format = new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build();
            } catch (Throwable t) {
                AppLog.log("AudioFormat 构建失败: " + t.getMessage());
                return;
            }

            int minBuf;
            try {
                minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            } catch (Throwable t) {
                AppLog.log("getMinBufferSize 失败: " + t.getMessage());
                minBuf = 8192;
            }
            int bufSize = Math.max(minBuf * 2, 8192);
            if (bufSize < 4096) bufSize = 8192;

            try {
                record = new AudioRecord.Builder()
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(bufSize)
                        .setAudioPlaybackCaptureConfig(config)
                        .build();
            } catch (UnsupportedOperationException uoe) {
                // 某些手机（红米）拒绝 AudioPlaybackCapture 但允许普通麦克风
                AppLog.log("AudioPlaybackCapture 被系统拒绝，跳过音频: " + uoe.getMessage());
                record = null;
                return;
            } catch (SecurityException se) {
                AppLog.log("音频捕获权限不足: " + se.getMessage());
                record = null;
                return;
            } catch (IllegalArgumentException iae) {
                AppLog.log("音频参数不支持: " + iae.getMessage());
                record = null;
                return;
            } catch (Throwable t) {
                AppLog.log("AudioRecord 构建失败: " + t.getClass().getSimpleName() + " " + t.getMessage());
                record = null;
                return;
            }

            if (record == null || record.getState() != AudioRecord.STATE_INITIALIZED) {
                AppLog.log("音频录制初始化失败，跳过");
                if (record != null) try { record.release(); } catch (Throwable ignored) {}
                record = null;
                return;
            }

            try {
                record.startRecording();
            } catch (Throwable t) {
                AppLog.log("startRecording 失败: " + t.getMessage());
                try { record.release(); } catch (Throwable ignored) {}
                record = null;
                return;
            }

            try {
                thread = new Thread(this::loop, "AudioCapture");
                thread.setDaemon(true);
                thread.start();
            } catch (Throwable t) {
                AppLog.log("音频线程启动失败: " + t.getMessage());
                try { record.stop(); record.release(); } catch (Throwable ignored) {}
                record = null;
                return;
            }

            AppLog.log("音频捕获已启动 " + SAMPLE_RATE + "Hz mono PCM16");
        } catch (Throwable t) {
            AppLog.log("音频捕获启动失败(兜底): " + t.getClass().getSimpleName() + " " + t.getMessage());
            record = null;
        }
    }

    private void loop() {
        byte[] buf = new byte[4096];
        while (!stopped && record != null) {
            int n;
            try {
                n = record.read(buf, 0, buf.length);
            } catch (Throwable t) {
                AppLog.log("音频读取异常，停止: " + t.getMessage());
                break;
            }
            if (n > 0 && enabled) {
                byte[] data = new byte[n];
                System.arraycopy(buf, 0, data, 0, n);
                try {
                    callback.onFrame(data);
                } catch (Throwable ignored) {
                    // 发送失败不影响继续采集
                }
            } else if (n < 0) {
                // AudioRecord.ERROR_*
                break;
            }
        }
    }

    public void stop() {
        stopped = true;
        try {
            if (record != null) {
                try { record.stop(); } catch (Throwable ignored) {}
                try { record.release(); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        record = null;
        try {
            if (thread != null) {
                thread.interrupt();
                thread = null;
            }
        } catch (Throwable ignored) {}
        AppLog.log("音频捕获已停止");
    }
}
