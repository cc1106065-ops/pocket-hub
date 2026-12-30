package com.pockethub.retroaudiorx;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Process;

import java.io.DataInputStream;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * RetroAudioRx v1.0.1 (Android 2.3.5+ API 9)
 * Incorporates proven open-source PCM streaming optimizations (inspired by SimpleProtocolPlayer & AudioShare):
 * 1. Producer-Consumer decoupling: NetworkReadThread -> Bounded RingBuffer -> AudioPlayThread (URGENT_AUDIO)
 * 2. Strict PCM frame alignment (4B stereo / 2B mono) to prevent TCP fragmentation static/channel-swap
 * 3. Pre-buffer watermark + overflow catch-up drop to prevent latency snowballing on 2.4GHz Wi-Fi
 * 4. Soft fade-in ramp after underrun to prevent 3.5mm speaker pop noise
 */
public final class AudioRxService extends Service {
    public static final int DISCOVERY_PORT = 18290;
    public static final int STREAM_PORT = 18291;

    public interface StatusListener {
        void onStatusUpdated(String stateText, String detailText, boolean streaming);
    }

    private static volatile StatusListener listener;
    private static volatile String lastState = "待机监听中（端口 18291）";
    private static volatile String lastDetail = "等待主力机连接...";
    private static volatile boolean lastStreaming = false;
    private static volatile boolean serviceRunning = false;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private ServerSocket serverSocket;
    private volatile Socket activeClient;
    private DatagramSocket udpSocket;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;

    public static void setListener(StatusListener l) {
        listener = l;
        if (l != null) {
            l.onStatusUpdated(lastState, lastDetail, lastStreaming);
        }
    }

    public static boolean isRunning() {
        return serviceRunning;
    }

    public static String getLocalIp(Context ctx) {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                WifiInfo wi = wm.getConnectionInfo();
                if (wi != null) {
                    int ip = wi.getIpAddress();
                    if (ip != 0) {
                        return (ip & 0xFF) + "." + ((ip >> 8) & 0xFF) + "." + ((ip >> 16) & 0xFF) + "." + ((ip >> 24) & 0xFF);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return "0.0.0.0";
    }

    private static void emitStatus(String st, String dt, boolean streaming) {
        lastState = st;
        lastDetail = dt;
        lastStreaming = streaming;
        StatusListener l = listener;
        if (l != null) {
            l.onStatusUpdated(st, dt, streaming);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        serviceRunning = true;
        try {
            startForeground(18291, new Notification());
        } catch (Throwable ignored) {}
        acquireLocks();
        running.set(true);
        startUdpBeaconThread();
        startTcpServerThread();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running.set(false);
        serviceRunning = false;
        closeQuiet(activeClient);
        closeQuiet(serverSocket);
        if (udpSocket != null) {
            try { udpSocket.close(); } catch (Throwable ignored) {}
        }
        releaseLocks();
        emitStatus("已停止接收", "点击下方按钮重新开启无线音响", false);
        super.onDestroy();
    }

    private void acquireLocks() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RetroAudioRx:AudioLock");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Throwable ignored) {}
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL, "RetroAudioRx:WifiLock");
                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();
            }
        } catch (Throwable ignored) {}
    }

    private void releaseLocks() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Throwable ignored) {}
        try { if (wifiLock != null && wifiLock.isHeld()) wifiLock.release(); } catch (Throwable ignored) {}
    }

    private void startUdpBeaconThread() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    udpSocket = new DatagramSocket(DISCOVERY_PORT);
                    udpSocket.setBroadcast(true);
                    udpSocket.setSoTimeout(1500);
                } catch (Throwable t1) {
                    try {
                        udpSocket = new DatagramSocket();
                        udpSocket.setBroadcast(true);
                        udpSocket.setSoTimeout(1500);
                    } catch (Throwable ignored) {
                        return;
                    }
                }
                byte[] rxBuf = new byte[128];
                long lastBroadcast = 0L;
                while (running.get()) {
                    try {
                        long now = System.currentTimeMillis();
                        if (now - lastBroadcast >= 1500L) {
                            lastBroadcast = now;
                            String ip = getLocalIp(AudioRxService.this);
                            if (!"0.0.0.0".equals(ip)) {
                                String msg = "RETRO_AUDIO_RX|" + ip + "|" + STREAM_PORT + "|" + Build.MODEL;
                                byte[] data = msg.getBytes("UTF-8");
                                DatagramPacket pkt = new DatagramPacket(
                                        data, data.length, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT);
                                udpSocket.send(pkt);
                            }
                        }
                        DatagramPacket req = new DatagramPacket(rxBuf, rxBuf.length);
                        udpSocket.receive(req);
                        String text = new String(req.getData(), 0, req.getLength(), "UTF-8").trim();
                        if (text.startsWith("WHOIS_RETRO_AUDIO")) {
                            String ip = getLocalIp(AudioRxService.this);
                            String reply = "RETRO_AUDIO_RX|" + ip + "|" + STREAM_PORT + "|" + Build.MODEL;
                            byte[] data = reply.getBytes("UTF-8");
                            DatagramPacket resp = new DatagramPacket(data, data.length, req.getAddress(), req.getPort());
                            udpSocket.send(resp);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }, "AudioUdpBeacon");
        t.start();
    }

    private void startTcpServerThread() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (running.get()) {
                    try {
                        serverSocket = new ServerSocket(STREAM_PORT);
                        serverSocket.setReuseAddress(true);
                        emitStatus("待机监听中（息屏不断流）", "本机 IP: " + getLocalIp(AudioRxService.this) + ":" + STREAM_PORT, false);
                        while (running.get()) {
                            Socket client = serverSocket.accept();
                            Socket prev = activeClient;
                            activeClient = client;
                            if (prev != null && prev != client) {
                                closeQuiet(prev);
                            }
                            handleAudioClient(client);
                        }
                    } catch (Throwable ignored) {
                        if (running.get()) {
                            try { Thread.sleep(1000L); } catch (InterruptedException ignored2) {}
                        }
                    } finally {
                        closeQuiet(serverSocket);
                    }
                }
            }
        }, "AudioTcpServer");
        t.start();
    }

    /** Frame-aligned bounded byte ring buffer with overflow catch-up drop. */
    private static final class PcmRingBuffer {
        private final byte[] ring;
        private final int capacity;
        private final int frameBytes;
        private int readPos = 0;
        private int writePos = 0;
        private int available = 0;
        private boolean closed = false;
        private int droppedCount = 0;

        PcmRingBuffer(int capacityBytes, int frameBytes) {
            this.frameBytes = frameBytes;
            int aligned = (capacityBytes / frameBytes) * frameBytes;
            this.capacity = Math.max(frameBytes * 512, aligned);
            this.ring = new byte[this.capacity];
        }

        synchronized void writeAligned(byte[] src, int off, int len, int maxBacklogBytes) {
            if (closed || len <= 0) return;
            // If incoming data would push backlog past maxBacklogBytes, drop oldest whole frames to keep latency bounded
            int targetKeep = Math.max(frameBytes * 64, (maxBacklogBytes / frameBytes) * frameBytes);
            if (targetKeep > capacity) targetKeep = capacity;
            if (len >= targetKeep) {
                // Keep only the newest tail that fits targetKeep (frame-aligned)
                int skip = ((len - targetKeep) / frameBytes) * frameBytes;
                off += skip;
                len -= skip;
                readPos = 0;
                writePos = 0;
                available = 0;
                droppedCount++;
            } else if (available + len > targetKeep) {
                int excess = (available + len) - targetKeep;
                int drop = ((excess + frameBytes - 1) / frameBytes) * frameBytes;
                if (drop > available) drop = available;
                readPos = (readPos + drop) % capacity;
                available -= drop;
                droppedCount++;
            }

            int first = Math.min(len, capacity - writePos);
            System.arraycopy(src, off, ring, writePos, first);
            int remain = len - first;
            if (remain > 0) {
                System.arraycopy(src, off + first, ring, 0, remain);
            }
            writePos = (writePos + len) % capacity;
            available += len;
            notifyAll();
        }

        synchronized int readChunk(byte[] dst, int maxLen, int prefillBytes, boolean needPrefill) throws InterruptedException {
            int req = (maxLen / frameBytes) * frameBytes;
            if (needPrefill) {
                int waitTarget = Math.min(capacity / 2, (prefillBytes / frameBytes) * frameBytes);
                while (!closed && available < waitTarget) {
                    wait(200L);
                }
            }
            while (!closed && available < frameBytes) {
                wait(200L);
            }
            if (available < frameBytes) return -1;
            int toRead = Math.min(req, (available / frameBytes) * frameBytes);
            int first = Math.min(toRead, capacity - readPos);
            System.arraycopy(ring, readPos, dst, 0, first);
            int remain = toRead - first;
            if (remain > 0) {
                System.arraycopy(ring, 0, dst, first, remain);
            }
            readPos = (readPos + toRead) % capacity;
            available -= toRead;
            return toRead;
        }

        synchronized int getAvailable() {
            return available;
        }

        synchronized int consumeDropCount() {
            int c = droppedCount;
            droppedCount = 0;
            return c;
        }

        synchronized void close() {
            closed = true;
            notifyAll();
        }
    }

    private static void applyFadeIn16BitLE(byte[] pcm, int len, int channels) {
        int frameBytes = channels * 2;
        int totalFrames = len / frameBytes;
        int rampFrames = Math.min(totalFrames, 240);
        if (rampFrames <= 1) return;
        for (int f = 0; f < rampFrames; f++) {
            float gain = (float) f / (float) rampFrames;
            int base = f * frameBytes;
            for (int c = 0; c < channels; c++) {
                int idx = base + c * 2;
                int lo = pcm[idx] & 0xFF;
                int hi = pcm[idx + 1];
                int sample = (hi << 8) | lo;
                int scaled = (int) (sample * gain);
                pcm[idx] = (byte) (scaled & 0xFF);
                pcm[idx + 1] = (byte) ((scaled >> 8) & 0xFF);
            }
        }
    }

    private void handleAudioClient(final Socket sock) {
        AudioTrack track = null;
        PcmRingBuffer ring = null;
        Thread playThread = null;
        final AtomicBoolean sessionAlive = new AtomicBoolean(true);
        try {
            sock.setTcpNoDelay(true);
            sock.setReceiveBufferSize(65536);
            sock.setSoTimeout(6000);
            final String remoteIp = sock.getInetAddress() != null ? sock.getInetAddress().getHostAddress() : "主力机";

            InputStream rawIn = sock.getInputStream();
            DataInputStream dis = new DataInputStream(rawIn);
            int m0 = dis.readUnsignedByte();
            int m1 = dis.readUnsignedByte();
            int m2 = dis.readUnsignedByte();
            int m3 = dis.readUnsignedByte();
            if (m0 != 'R' || m1 != 'P' || m2 != 'C' || m3 != 'M') {
                return;
            }
            final int sampleRate = clampInt(dis.readInt(), 8000, 48000, 44100);
            final int channels = (dis.readInt() == 1) ? 1 : 2;
            final int bufferMs = clampInt(dis.readInt(), 40, 400, 120);
            final int frameBytes = channels * 2;

            int chConfig = (channels == 1) ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
            int minBuf = AudioTrack.getMinBufferSize(sampleRate, chConfig, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = 8192;
            final int bytesPerSec = sampleRate * frameBytes;
            int trackTarget = (bytesPerSec * Math.min(bufferMs, 100)) / 1000;
            int trackBuf = Math.max(minBuf, (trackTarget / frameBytes) * frameBytes);

            track = new AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    sampleRate,
                    chConfig,
                    AudioFormat.ENCODING_PCM_16BIT,
                    trackBuf,
                    AudioTrack.MODE_STREAM
            );
            track.play();

            final int prefillBytes = Math.max(frameBytes * 256, (bytesPerSec * (bufferMs / 2)) / 1000);
            final int maxBacklogBytes = Math.max(prefillBytes * 3, (bytesPerSec * Math.max(bufferMs * 2, 160)) / 1000);
            ring = new PcmRingBuffer(maxBacklogBytes + 16384, frameBytes);

            final AudioTrack playTrack = track;
            final PcmRingBuffer playRing = ring;
            final int chunkBytes = Math.max(frameBytes * 256, Math.min(4096, (bytesPerSec / 50 / frameBytes) * frameBytes));

            playThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
                    byte[] out = new byte[chunkBytes];
                    boolean needPrefill = true;
                    while (running.get() && sessionAlive.get()) {
                        try {
                            int n = playRing.readChunk(out, out.length, prefillBytes, needPrefill);
                            if (n <= 0) break;
                            if (needPrefill) {
                                applyFadeIn16BitLE(out, n, channels);
                                needPrefill = false;
                            }
                            int written = playTrack.write(out, 0, n);
                            if (written < 0) break;
                            if (playRing.getAvailable() == 0) {
                                needPrefill = true;
                            }
                        } catch (InterruptedException ie) {
                            break;
                        } catch (Throwable ignored) {
                            break;
                        }
                    }
                }
            }, "AudioPlayThread");
            playThread.start();

            String modeDesc = (sampleRate / 1000f) + "kHz · " + (channels == 2 ? "立体声无损" : "单声道") + " · 缓冲" + bufferMs + "ms";
            emitStatus("● 正在播放无线无损音频", remoteIp + " | " + modeDesc, true);

            byte[] netBuf = new byte[4096];
            byte[] alignedBuf = new byte[4096 + 4];
            int carryLen = 0;
            byte[] carry = new byte[4];

            long bytesWindow = 0L;
            long windowStart = System.currentTimeMillis();
            while (running.get() && sock == activeClient) {
                int n = rawIn.read(netBuf, 0, netBuf.length);
                if (n <= 0) break;

                // Stitch any carry bytes from previous TCP packet to guarantee strict frame alignment
                int total = carryLen + n;
                if (carryLen > 0) {
                    System.arraycopy(carry, 0, alignedBuf, 0, carryLen);
                }
                System.arraycopy(netBuf, 0, alignedBuf, carryLen, n);
                int alignedLen = (total / frameBytes) * frameBytes;
                carryLen = total - alignedLen;
                if (carryLen > 0) {
                    System.arraycopy(alignedBuf, alignedLen, carry, 0, carryLen);
                }
                if (alignedLen > 0) {
                    ring.writeAligned(alignedBuf, 0, alignedLen, maxBacklogBytes);
                }

                bytesWindow += n;
                long now = System.currentTimeMillis();
                if (now - windowStart >= 1500L) {
                    int kbps = (int) ((bytesWindow * 1000L / Math.max(1L, now - windowStart)) / 1024L);
                    int bufMsNow = (int) ((ring.getAvailable() * 1000L) / Math.max(1, bytesPerSec));
                    int drops = ring.consumeDropCount();
                    String extra = drops > 0 ? (" · 抗抖动削峰" + drops) : (" · 实时缓冲" + bufMsNow + "ms");
                    emitStatus("● 正在播放 (" + kbps + " KB/s)", remoteIp + " | " + modeDesc + extra, true);
                    bytesWindow = 0L;
                    windowStart = now;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            sessionAlive.set(false);
            if (ring != null) ring.close();
            if (playThread != null) {
                playThread.interrupt();
                try { playThread.join(400L); } catch (InterruptedException ignored) {}
            }
            if (track != null) {
                try { track.stop(); } catch (Throwable ignored) {}
                try { track.release(); } catch (Throwable ignored) {}
            }
            closeQuiet(sock);
            if (running.get() && sock == activeClient) {
                emitStatus("待机监听中（息屏不断流）", "本机 IP: " + getLocalIp(AudioRxService.this) + ":" + STREAM_PORT, false);
            }
        }
    }

    private static int clampInt(int v, int min, int max, int def) {
        if (v < min || v > max) return def;
        return v;
    }

    private static void closeQuiet(Socket s) {
        if (s != null) {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    private static void closeQuiet(ServerSocket s) {
        if (s != null) {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }
}
