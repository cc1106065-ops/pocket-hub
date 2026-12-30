package com.pockethub.wifiaudiotx;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Process;

import java.io.DataOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * WiFiAudioTx v1.0.1 (Android 10+ API 29)
 * Decouples AudioRecord capture thread from TCP NetworkSendThread via a bounded packet queue
 * (drops stale frames on temporary Wi-Fi stalls so latency never snowballs).
 */
public final class AudioCastService extends Service {
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";
    public static final String EXTRA_TARGET_IP = "target_ip";
    public static final String EXTRA_SAMPLE_RATE = "sample_rate";
    public static final String EXTRA_CHANNELS = "channels";
    public static final String EXTRA_BUFFER_MS = "buffer_ms";

    private static final String CH_ID = "wifi_audio_cast";
    private static final int STREAM_PORT = 18291;

    public interface CastListener {
        void onCastStatus(String status, boolean active);
    }

    private static volatile CastListener listener;
    private static volatile boolean casting = false;
    private static volatile String lastStatus = "未连接小破手机音响";

    private final AtomicBoolean running = new AtomicBoolean(false);
    private MediaProjection projection;
    private AudioRecord recorder;
    private Socket socket;
    private PowerManager.WakeLock wakeLock;

    public static void setListener(CastListener l) {
        listener = l;
        if (l != null) l.onCastStatus(lastStatus, casting);
    }

    public static boolean isCasting() {
        return casting;
    }

    private static void emit(String s, boolean act) {
        lastStatus = s;
        casting = act;
        CastListener l = listener;
        if (l != null) l.onCastStatus(s, act);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startAsForeground("正在向小破手机无线传输无损音频");

        final int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        final Intent resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        final String targetIp = intent.getStringExtra(EXTRA_TARGET_IP);
        final int sampleRate = intent.getIntExtra(EXTRA_SAMPLE_RATE, 48000);
        final int channels = intent.getIntExtra(EXTRA_CHANNELS, 2);
        final int bufferMs = intent.getIntExtra(EXTRA_BUFFER_MS, 120);

        if (resultData == null || targetIp == null || targetIp.trim().length() == 0) {
            emit("参数无效，已停止", false);
            stopSelf();
            return START_NOT_STICKY;
        }

        stopCurrentStream();
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            projection = mpm.getMediaProjection(resultCode, resultData);
        } catch (Throwable t) {
            emit("系统音频捕获授权失败：" + t.getMessage(), false);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (projection == null) {
            emit("无法获取系统音频捕获权限", false);
            stopSelf();
            return START_NOT_STICKY;
        }

        acquireWakeLock();
        running.set(true);
        startCastPipelines(targetIp.trim(), sampleRate, channels, bufferMs);
        return START_NOT_STICKY;
    }

    private void startAsForeground(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH_ID, "无线无损音响传输", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder nb = (Build.VERSION.SDK_INT >= 26)
                ? new Notification.Builder(this, CH_ID)
                : new Notification.Builder(this);
        Notification n = nb
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("无线音响·发射端")
                .setContentText(text)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(101, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(101, n);
        }
    }

    private void startCastPipelines(final String ip, final int sampleRate, final int channels, final int bufferMs) {
        final int frameBytes = channels * 2;
        final int bytesPerSec = sampleRate * frameBytes;
        // ~20ms packet size, strictly frame-aligned
        final int packetBytes = Math.max(frameBytes * 256, ((bytesPerSec / 50) / frameBytes) * frameBytes);
        // Bounded queue (~160ms max backlog on sender side)
        final ArrayBlockingQueue<byte[]> txQueue = new ArrayBlockingQueue<byte[]>(8);

        Thread captureThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
                    AudioPlaybackCaptureConfiguration config = new AudioPlaybackCaptureConfiguration.Builder(projection)
                            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME)
                            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                            .build();

                    int chMask = (channels == 1) ? AudioFormat.CHANNEL_IN_MONO : AudioFormat.CHANNEL_IN_STEREO;
                    AudioFormat fmt = new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(chMask)
                            .build();

                    int minBuf = AudioRecord.getMinBufferSize(sampleRate, chMask, AudioFormat.ENCODING_PCM_16BIT);
                    int recBuf = Math.max(minBuf * 2, packetBytes * 2);
                    recorder = new AudioRecord.Builder()
                            .setAudioFormat(fmt)
                            .setBufferSizeInBytes(recBuf)
                            .setAudioPlaybackCaptureConfig(config)
                            .build();
                    recorder.startRecording();

                    byte[] tmp = new byte[packetBytes];
                    while (running.get()) {
                        int n = recorder.read(tmp, 0, tmp.length);
                        if (n > 0) {
                            int aligned = (n / frameBytes) * frameBytes;
                            if (aligned <= 0) continue;
                            byte[] copy = new byte[aligned];
                            System.arraycopy(tmp, 0, copy, 0, aligned);
                            // Drop oldest queued packet if network stalls so latency stays flat
                            while (!txQueue.offer(copy)) {
                                txQueue.poll();
                            }
                        }
                    }
                } catch (Throwable fatal) {
                    emit("捕获失败：" + fatal.getMessage(), false);
                    running.set(false);
                }
            }
        }, "WiFiAudioCaptureThread");

        Thread sendThread = new Thread(new Runnable() {
            @Override
            public void run() {
                String modeLabel = (sampleRate / 1000f) + "kHz " + (channels == 2 ? "立体声无损" : "单声道");
                try {
                    while (running.get()) {
                        try {
                            emit("正在连接小破手机 " + ip + "...", true);
                            Socket s = new Socket();
                            s.connect(new InetSocketAddress(ip, STREAM_PORT), 3500);
                            s.setTcpNoDelay(true);
                            s.setSendBufferSize(65536);
                            socket = s;

                            OutputStream rawOut = s.getOutputStream();
                            DataOutputStream dos = new DataOutputStream(rawOut);
                            dos.writeByte('R');
                            dos.writeByte('P');
                            dos.writeByte('C');
                            dos.writeByte('M');
                            dos.writeInt(sampleRate);
                            dos.writeInt(channels);
                            dos.writeInt(bufferMs);
                            dos.flush();

                            // Clear any stale packets buffered while connecting
                            txQueue.clear();
                            emit("● 已连接 " + ip + " (" + modeLabel + ")", true);
                            long bytesSent = 0L;
                            long winStart = System.currentTimeMillis();

                            while (running.get()) {
                                byte[] pkt = txQueue.poll(300L, TimeUnit.MILLISECONDS);
                                if (pkt == null) continue;
                                rawOut.write(pkt, 0, pkt.length);
                                bytesSent += pkt.length;
                                long now = System.currentTimeMillis();
                                if (now - winStart >= 1500L) {
                                    int kbps = (int) ((bytesSent * 1000L / Math.max(1L, now - winStart)) / 1024L);
                                    emit("● 正在传输 " + kbps + " KB/s | " + modeLabel, true);
                                    bytesSent = 0L;
                                    winStart = now;
                                }
                            }
                        } catch (Throwable connErr) {
                            closeSocket();
                            if (running.get()) {
                                emit("连接中断，1.5 秒后自动重连 " + ip + "...", true);
                                try { Thread.sleep(1500L); } catch (InterruptedException ignored) {}
                            }
                        }
                    }
                } finally {
                    stopCurrentStream();
                    emit("已断开无线音响", false);
                    stopSelf();
                }
            }
        }, "WiFiAudioSendThread");

        captureThread.start();
        sendThread.start();
    }

    private void closeSocket() {
        Socket s = socket;
        socket = null;
        if (s != null) {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    private void stopCurrentStream() {
        running.set(false);
        closeSocket();
        AudioRecord r = recorder;
        recorder = null;
        if (r != null) {
            try { r.stop(); } catch (Throwable ignored) {}
            try { r.release(); } catch (Throwable ignored) {}
        }
        MediaProjection p = projection;
        projection = null;
        if (p != null) {
            try { p.stop(); } catch (Throwable ignored) {}
        }
        releaseWakeLock();
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WiFiAudioTx:CastLock");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Throwable ignored) {}
    }

    private void releaseWakeLock() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Throwable ignored) {}
    }

    @Override
    public void onDestroy() {
        stopCurrentStream();
        super.onDestroy();
    }
}
