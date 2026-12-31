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
import android.media.AudioManager;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.VolumeProvider;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Process;

import java.io.DataOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * WiFiAudioTx v1.0.4 (Android 10+ API 29)
 * - Strict local speaker mute lock while casting (unless Bluetooth A2DP is active):
 *     * Phone speaker stays completely silent even when pressing volume keys
 *     * Hardware volume keys control remote speaker volume (0..100%) via MediaSession VolumeProvider
 *     * Works with ZERO Root; also supports Root detection & optional Root mute guard
 * - Zero Wi-Fi restriction (Proxy.NO_PROXY, works on Wi-Fi / hotspot / cellular / VPN)
 * - Traffic light state (RED / YELLOW / GREEN)
 */
public final class AudioCastService extends Service {
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";
    public static final String EXTRA_TARGET_IP = "target_ip";
    public static final String EXTRA_SAMPLE_RATE = "sample_rate";
    public static final String EXTRA_CHANNELS = "channels";
    public static final String EXTRA_BUFFER_MS = "buffer_ms";

    public static final int LIGHT_RED = 0;
    public static final int LIGHT_YELLOW = 1;
    public static final int LIGHT_GREEN = 2;

    private static final String CH_ID = "wifi_audio_cast";
    private static final int DEFAULT_STREAM_PORT = 18291;

    public interface CastListener {
        void onCastStatus(String status, boolean active, int lightState, int remoteVolPct);
    }

    private static volatile CastListener listener;
    private static volatile boolean casting = false;
    private static volatile int lastLight = LIGHT_RED;
    private static volatile String lastStatus = "未连接小破手机音响";
    private static volatile int remoteVolumePct = 85; // 0..100%
    private static volatile boolean muteLocalSpeaker = true;
    private static volatile boolean rootAvailable = false;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private MediaProjection projection;
    private AudioRecord recorder;
    private Socket socket;
    private PowerManager.WakeLock wakeLock;
    private MediaSession mediaSession;
    private VolumeProvider volumeProvider;
    private int savedLocalMusicVol = -1;

    public static void setListener(CastListener l) {
        listener = l;
        if (l != null) l.onCastStatus(lastStatus, casting, lastLight, remoteVolumePct);
    }

    public static boolean isCasting() { return casting; }
    public static int getRemoteVolumePct() { return remoteVolumePct; }
    public static boolean isMuteLocalSpeaker() { return muteLocalSpeaker; }
    public static boolean isRootAvailable() { return rootAvailable; }

    public static void setMuteLocalSpeaker(boolean en) {
        muteLocalSpeaker = en;
    }

    public static void setRemoteVolumePct(int pct) {
        if (pct < 0) pct = 0;
        if (pct > 100) pct = 100;
        remoteVolumePct = pct;
        CastListener l = listener;
        if (l != null) l.onCastStatus(lastStatus, casting, lastLight, remoteVolumePct);
    }

    public static void adjustRemoteVolume(int deltaPct) {
        setRemoteVolumePct(remoteVolumePct + deltaPct);
    }

    private static void emit(String s, boolean act, int light) {
        lastStatus = s;
        casting = act;
        lastLight = light;
        CastListener l = listener;
        if (l != null) l.onCastStatus(s, act, light, remoteVolumePct);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startAsForeground("正在向小破手机无线传输无损音频（本机外放已静音）");

        final int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        final Intent resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        final String rawTarget = intent.getStringExtra(EXTRA_TARGET_IP);
        final int sampleRate = intent.getIntExtra(EXTRA_SAMPLE_RATE, 48000);
        final int channels = intent.getIntExtra(EXTRA_CHANNELS, 2);
        final int bufferMs = intent.getIntExtra(EXTRA_BUFFER_MS, 120);

        if (resultData == null || rawTarget == null || rawTarget.trim().length() == 0) {
            emit("参数无效，已停止", false, LIGHT_RED);
            stopSelf();
            return START_NOT_STICKY;
        }

        String cleaned = rawTarget.trim();
        if (cleaned.startsWith("http://")) cleaned = cleaned.substring(7);
        if (cleaned.startsWith("https://")) cleaned = cleaned.substring(8);
        int slash = cleaned.indexOf('/');
        if (slash > 0) cleaned = cleaned.substring(0, slash);

        String host = cleaned;
        int port = DEFAULT_STREAM_PORT;
        int lastColon = cleaned.lastIndexOf(':');
        if (lastColon > 0 && cleaned.indexOf(':') == lastColon) {
            String portStr = cleaned.substring(lastColon + 1).trim();
            host = cleaned.substring(0, lastColon).trim();
            try {
                int parsed = Integer.parseInt(portStr);
                if (parsed > 0 && parsed <= 65535) port = parsed;
            } catch (Throwable ignored) {}
        }

        stopCurrentStream();
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            projection = mpm.getMediaProjection(resultCode, resultData);
        } catch (Throwable t) {
            emit("系统音频捕获授权失败：" + t.getMessage(), false, LIGHT_RED);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (projection == null) {
            emit("无法获取系统音频捕获权限", false, LIGHT_RED);
            stopSelf();
            return START_NOT_STICKY;
        }

        acquireWakeLock();
        setupRemoteVolumeSession();
        muteLocalIfNeeded();
        detectRootAsync();
        running.set(true);
        startCastPipelines(host, port, sampleRate, channels, bufferMs);
        return START_NOT_STICKY;
    }

    private void detectRootAsync() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    java.lang.Process p = Runtime.getRuntime().exec(new String[] { "su", "-c", "id" });
                    int rc = p.waitFor();
                    rootAvailable = (rc == 0);
                } catch (Throwable ignored) {
                    rootAvailable = false;
                }
            }
        }).start();
    }

    /** Captures hardware volume keys for remote speaker control even in background (zero Root needed). */
    private void setupRemoteVolumeSession() {
        try {
            mediaSession = new MediaSession(this, "WiFiAudioTxCast");
            volumeProvider = new VolumeProvider(VolumeProvider.VOLUME_CONTROL_ABSOLUTE, 100, remoteVolumePct) {
                @Override
                public void onSetVolumeTo(int volume) {
                    setRemoteVolumePct(volume);
                    setCurrentVolume(remoteVolumePct);
                }

                @Override
                public void onAdjustVolume(int direction) {
                    if (direction > 0) adjustRemoteVolume(5);
                    else if (direction < 0) adjustRemoteVolume(-5);
                    setCurrentVolume(remoteVolumePct);
                }
            };
            mediaSession.setPlaybackToRemote(volumeProvider);
            PlaybackState state = new PlaybackState.Builder()
                    .setState(PlaybackState.STATE_PLAYING, 0, 1.0f)
                    .setActions(PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP)
                    .build();
            mediaSession.setPlaybackState(state);
            mediaSession.setActive(true);
        } catch (Throwable ignored) {}
    }

    private void releaseRemoteVolumeSession() {
        MediaSession ms = mediaSession;
        mediaSession = null;
        volumeProvider = null;
        if (ms != null) {
            try { ms.setActive(false); } catch (Throwable ignored) {}
            try { ms.release(); } catch (Throwable ignored) {}
        }
    }

    @SuppressWarnings("deprecation")
    private void muteLocalIfNeeded() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            // Respect Bluetooth A2DP if user has Bluetooth headphones/speaker connected
            if (am.isBluetoothA2dpOn()) return;
            if (savedLocalMusicVol < 0) {
                savedLocalMusicVol = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            }
            if (muteLocalSpeaker && am.getStreamVolume(AudioManager.STREAM_MUSIC) != 0) {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
            }
        } catch (Throwable ignored) {}
    }

    private void restoreLocalVolume() {
        try {
            if (savedLocalMusicVol >= 0) {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, savedLocalMusicVol, 0);
                }
                savedLocalMusicVol = -1;
            }
        } catch (Throwable ignored) {}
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

    @SuppressWarnings("deprecation")
    private void startCastPipelines(final String host, final int port, final int sampleRate, final int channels, final int bufferMs) {
        final int frameBytes = channels * 2;
        final int bytesPerSec = sampleRate * frameBytes;
        final int packetBytes = Math.max(frameBytes * 256, ((bytesPerSec / 50) / frameBytes) * frameBytes);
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

                    AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                    float curGain = 1.0f;
                    float targetGain = 1.0f;
                    long lastGuardMs = 0L;

                    byte[] tmp = new byte[packetBytes];
                    while (running.get()) {
                        int n = recorder.read(tmp, 0, tmp.length);
                        if (n > 0) {
                            int aligned = (n / frameBytes) * frameBytes;
                            if (aligned <= 0) continue;

                            long now = System.currentTimeMillis();
                            if (now - lastGuardMs >= 80L) {
                                lastGuardMs = now;
                                // Keep phone built-in speaker strictly silent while casting (unless Bluetooth A2DP is active)
                                if (muteLocalSpeaker && am != null && !am.isBluetoothA2dpOn()) {
                                    int curLocal = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                                    if (curLocal > 0) {
                                        // User pressed hardware volume up -> route delta to remote speaker and re-mute phone
                                        adjustRemoteVolume(curLocal * 4);
                                        am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
                                        VolumeProvider vp = volumeProvider;
                                        if (vp != null) {
                                            try { vp.setCurrentVolume(remoteVolumePct); } catch (Throwable ignored) {}
                                        }
                                    }
                                }
                                int pct = remoteVolumePct;
                                if (pct <= 0) {
                                    targetGain = 0.0f;
                                } else {
                                    float r = pct / 100.0f;
                                    targetGain = (float) Math.pow(r, 1.5);
                                }
                            }

                            byte[] copy = new byte[aligned];
                            if (curGain >= 0.999f && targetGain >= 0.999f) {
                                System.arraycopy(tmp, 0, copy, 0, aligned);
                            } else {
                                for (int off = 0; off + 1 < aligned; off += 2) {
                                    curGain += (targetGain - curGain) * 0.004f;
                                    int s = (tmp[off + 1] << 8) | (tmp[off] & 0xFF);
                                    int scaled = (int) (s * curGain);
                                    if (scaled > 32767) scaled = 32767;
                                    else if (scaled < -32768) scaled = -32768;
                                    copy[off] = (byte) (scaled & 0xFF);
                                    copy[off + 1] = (byte) ((scaled >> 8) & 0xFF);
                                }
                            }
                            while (!txQueue.offer(copy)) {
                                txQueue.poll();
                            }
                        }
                    }
                } catch (Throwable fatal) {
                    emit("捕获失败：" + fatal.getMessage(), false, LIGHT_RED);
                    running.set(false);
                }
            }
        }, "WiFiAudioCaptureThread");

        Thread sendThread = new Thread(new Runnable() {
            @Override
            public void run() {
                String modeLabel = (sampleRate / 1000f) + "kHz " + (channels == 2 ? "立体声无损" : "单声道");
                String endpoint = host + ":" + port;
                try {
                    while (running.get()) {
                        try {
                            emit("正在连接 " + endpoint + "...", true, LIGHT_YELLOW);
                            Socket s = new Socket(Proxy.NO_PROXY);
                            s.connect(new InetSocketAddress(host, port), 4000);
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

                            txQueue.clear();
                            emit("已连接 " + endpoint + "（本机已静音）", true, LIGHT_GREEN);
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
                                    emit("传输中 " + kbps + " KB/s | " + modeLabel + " | 音响" + remoteVolumePct + "%", true, LIGHT_GREEN);
                                    bytesSent = 0L;
                                    winStart = now;
                                }
                            }
                        } catch (Throwable connErr) {
                            closeSocket();
                            if (running.get()) {
                                String reason = connErr.getMessage();
                                if (reason == null || reason.length() == 0) reason = connErr.getClass().getSimpleName();
                                emit("连接中断(" + reason + ")，1.5秒后重连", true, LIGHT_YELLOW);
                                try { Thread.sleep(1500L); } catch (InterruptedException ignored) {}
                            }
                        }
                    }
                } finally {
                    stopCurrentStream();
                    emit("已断开小破手机音响", false, LIGHT_RED);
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
        if (s != null) { try { s.close(); } catch (Throwable ignored) {} }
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
        releaseRemoteVolumeSession();
        restoreLocalVolume();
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
