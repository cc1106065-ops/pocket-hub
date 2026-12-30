package com.pockethub.retroaudiorx;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Process;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Enumeration;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * RetroAudioRx v1.0.2 (Android 2.3.5+ API 9)
 * - Dual-thread RingBuffer jitter buffer + strict PCM frame alignment + overflow drop + anti-pop
 * - Built-in 20-band 0.1dB Graphic EQ (Eq20Engine) persisted on device
 * - Traffic Light state (RED=stopped, YELLOW=waiting, GREEN=streaming)
 * - Built-in zero-SD-card HTTP OTA & Web EQ server on port 18292 (POST /ota_upload)
 */
public final class AudioRxService extends Service {
    public static final int DISCOVERY_PORT = 18290;
    public static final int STREAM_PORT = 18291;
    public static final int OTA_HTTP_PORT = 18292;

    public static final int LIGHT_RED = 0;
    public static final int LIGHT_YELLOW = 1;
    public static final int LIGHT_GREEN = 2;

    public interface StatusListener {
        void onStatusUpdated(String stateText, String detailText, int lightState);
        void onEqChangedExternally();
    }

    private static final Eq20Engine EQ = new Eq20Engine();

    private static volatile StatusListener listener;
    private static volatile String lastState = "待机监听中（端口 18291）";
    private static volatile String lastDetail = "等待主力机连接...";
    private static volatile int lastLight = LIGHT_RED;
    private static volatile boolean serviceRunning = false;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private ServerSocket serverSocket;
    private ServerSocket otaServerSocket;
    private volatile Socket activeClient;
    private DatagramSocket udpSocket;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;

    public static Eq20Engine getEq(Context ctx) {
        if (ctx != null) EQ.init(ctx);
        return EQ;
    }

    public static void setListener(StatusListener l) {
        listener = l;
        if (l != null) {
            l.onStatusUpdated(lastState, lastDetail, lastLight);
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
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!a.isLoopbackAddress() && a instanceof Inet4Address) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) {}
        return "0.0.0.0";
    }

    private static void emitStatus(String st, String dt, int light) {
        lastState = st;
        lastDetail = dt;
        lastLight = light;
        StatusListener l = listener;
        if (l != null) {
            l.onStatusUpdated(st, dt, light);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        EQ.init(this);
        serviceRunning = true;
        try {
            startForeground(18291, new Notification());
        } catch (Throwable ignored) {}
        acquireLocks();
        running.set(true);
        startUdpBeaconThread();
        startTcpServerThread();
        startOtaHttpServerThread();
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
        closeQuiet(otaServerSocket);
        if (udpSocket != null) {
            try { udpSocket.close(); } catch (Throwable ignored) {}
        }
        releaseLocks();
        emitStatus("已停止接收", "点击下方按钮重新开启无线音响", LIGHT_RED);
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

    /** Built-in HTTP OTA + Web 20-Band EQ controller on port 18292 (zero SD card required). */
    private void startOtaHttpServerThread() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (running.get()) {
                    try {
                        otaServerSocket = new ServerSocket(OTA_HTTP_PORT);
                        otaServerSocket.setReuseAddress(true);
                        while (running.get()) {
                            final Socket client = otaServerSocket.accept();
                            handleOtaHttpClient(client);
                        }
                    } catch (Throwable ignored) {
                        if (running.get()) {
                            try { Thread.sleep(1500L); } catch (InterruptedException ignored2) {}
                        }
                    } finally {
                        closeQuiet(otaServerSocket);
                    }
                }
            }
        }, "AudioOtaHttpServer");
        t.start();
    }

    @SuppressWarnings("deprecation")
    private void handleOtaHttpClient(Socket sock) {
        try {
            sock.setSoTimeout(15000);
            BufferedInputStream in = new BufferedInputStream(sock.getInputStream(), 16384);
            String reqLine = readHeaderLine(in);
            if (reqLine == null || reqLine.length() == 0) return;
            String[] parts = reqLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "GET";
            String path = parts.length > 1 ? parts[1] : "/";

            int contentLength = 0;
            String line;
            while ((line = readHeaderLine(in)) != null && line.length() > 0) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String k = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    String v = line.substring(colon + 1).trim();
                    if ("content-length".equals(k)) {
                        try { contentLength = Integer.parseInt(v); } catch (Throwable ignored) {}
                    }
                }
            }

            if ("POST".equals(method) && path.startsWith("/ota_upload")) {
                if (contentLength <= 1024 || contentLength > 30 * 1024 * 1024) {
                    sendHttp(sock, "400 Bad Request", "text/plain; charset=utf-8", "Invalid APK size");
                    return;
                }
                String fileName = "RetroAudioRx_update.apk";
                OutputStream fos = openFileOutput(fileName, Context.MODE_WORLD_READABLE);
                int total = 0;
                byte[] buf = new byte[8192];
                try {
                    while (total < contentLength) {
                        int n = in.read(buf, 0, Math.min(buf.length, contentLength - total));
                        if (n <= 0) break;
                        fos.write(buf, 0, n);
                        total += n;
                    }
                    fos.flush();
                } finally {
                    try { fos.close(); } catch (Throwable ignored) {}
                }
                if (total == contentLength) {
                    File apkFile = new File(getFilesDir(), fileName);
                    try { apkFile.setReadable(true, false); } catch (Throwable ignored) {}
                    sendHttp(sock, "200 OK", "text/plain; charset=utf-8", "OK:" + total);
                    launchApkInstaller(apkFile);
                } else {
                    sendHttp(sock, "500 Error", "text/plain; charset=utf-8", "Incomplete:" + total);
                }
                return;
            }

            if (path.startsWith("/ping")) {
                String ip = getLocalIp(AudioRxService.this);
                sendHttp(sock, "200 OK", "text/plain; charset=utf-8", "RETRO_AUDIO_RX|" + ip + "|" + STREAM_PORT + "|" + Build.MODEL);
                return;
            }

            if (path.startsWith("/eq_set")) {
                int b = parseQueryInt(path, "b", -1);
                int v = parseQueryInt(path, "v", 0);
                if (b >= 0 && b < Eq20Engine.BAND_COUNT) {
                    EQ.setBandTenths(b, v);
                    notifyEqChanged();
                }
                sendHttp(sock, "200 OK", "text/plain; charset=utf-8", "OK");
                return;
            }

            if (path.startsWith("/eq_reset")) {
                EQ.resetAll();
                notifyEqChanged();
                sendHttp(sock, "200 OK", "text/plain; charset=utf-8", "OK");
                return;
            }

            // Default GET / : OTA upload + 20-Band 0.1dB Web EQ control page
            StringBuilder html = new StringBuilder();
            html.append("<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>")
                .append("<title>RetroAudioRx OTA & 20段EQ</title>")
                .append("<style>body{background:#0b1220;color:#e2e8f0;font-family:sans-serif;padding:14px}button{padding:8px 12px;margin:4px;border:0;border-radius:6px;background:#0284c7;color:#fff}</style></head><body>")
                .append("<h3>小破手机无线无损音响 v1.0.2</h3>")
                .append("<p>状态：").append(lastState).append("</p>")
                .append("<h4>1. 无 SD 卡一键 OTA 更新</h4>")
                .append("<input type='file' id='f' accept='.apk'/><button onclick='up()'>上传并安装</button><div id='st'></div>")
                .append("<h4>2. 20段 EQ 远程精调 (0.1dB)</h4><button onclick='fetch(\"/eq_reset\").then(()=>location.reload())'>全部归零</button><div id='eq'>");
            int[] vals = EQ.getAllBandTenths();
            for (int i = 0; i < Eq20Engine.BAND_COUNT; i++) {
                html.append("<div style='margin:6px 0'>").append(Eq20Engine.LABELS[i])
                    .append(" <span id='v").append(i).append("'>").append(Eq20Engine.formatDb(vals[i])).append("</span> ")
                    .append("<input type='range' min='-120' max='120' value='").append(vals[i])
                    .append("' oninput='se(").append(i).append(",this.value)' style='width:65%'/></div>");
            }
            html.append("</div><script>")
                .append("function se(b,v){var s=v>0?'+':(v<0?'-':' ');var a=Math.abs(v);document.getElementById('v'+b).innerText=s+Math.floor(a/10)+'.'+(a%10)+'dB';fetch('/eq_set?b='+b+'&v='+v);}")
                .append("function up(){var f=document.getElementById('f').files[0];if(!f){alert('请选择APK');return;}document.getElementById('st').innerText='上传中...';var x=new XMLHttpRequest();x.open('POST','/ota_upload',true);x.onload=function(){document.getElementById('st').innerText='结果: '+x.responseText;};x.send(f);}")
                .append("</script></body></html>");
            sendHttp(sock, "200 OK", "text/html; charset=utf-8", html.toString());
        } catch (Throwable ignored) {
        } finally {
            closeQuiet(sock);
        }
    }

    private void launchApkInstaller(File apkFile) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(Uri.fromFile(apkFile), "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable ignored) {}
    }

    private void notifyEqChanged() {
        StatusListener l = listener;
        if (l != null) l.onEqChangedExternally();
    }

    private static int parseQueryInt(String path, String key, int def) {
        int q = path.indexOf('?');
        if (q < 0) return def;
        String[] pairs = path.substring(q + 1).split("&");
        for (int i = 0; i < pairs.length; i++) {
            int eq = pairs[i].indexOf('=');
            if (eq > 0 && key.equals(pairs[i].substring(0, eq))) {
                try { return Integer.parseInt(pairs[i].substring(eq + 1)); } catch (Throwable ignored) {}
            }
        }
        return def;
    }

    private static String readHeaderLine(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\r') continue;
            if (c == '\n') break;
            sb.append((char) c);
            if (sb.length() > 1024) break;
        }
        if (c == -1 && sb.length() == 0) return null;
        return sb.toString();
    }

    private static void sendHttp(Socket sock, String status, String ctype, String body) {
        try {
            byte[] b = body.getBytes("UTF-8");
            String hdr = "HTTP/1.1 " + status + "\r\nContent-Type: " + ctype
                    + "\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n";
            OutputStream out = sock.getOutputStream();
            out.write(hdr.getBytes("UTF-8"));
            out.write(b);
            out.flush();
        } catch (Throwable ignored) {}
    }

    private void startTcpServerThread() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (running.get()) {
                    try {
                        serverSocket = new ServerSocket(STREAM_PORT);
                        serverSocket.setReuseAddress(true);
                        emitStatus("待机监听中（息屏不断流）", "本机 IP: " + getLocalIp(AudioRxService.this) + " | OTA:" + OTA_HTTP_PORT, LIGHT_YELLOW);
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
            int targetKeep = Math.max(frameBytes * 64, (maxBacklogBytes / frameBytes) * frameBytes);
            if (targetKeep > capacity) targetKeep = capacity;
            if (len >= targetKeep) {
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

            EQ.setSampleRate(sampleRate);
            EQ.resetStates();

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
                            EQ.process16BitLE(out, n, channels);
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
            emitStatus("已连接 · 正在播放无线无损音频", remoteIp + " | " + modeDesc, LIGHT_GREEN);

            byte[] netBuf = new byte[4096];
            byte[] alignedBuf = new byte[4096 + 4];
            int carryLen = 0;
            byte[] carry = new byte[4];

            long bytesWindow = 0L;
            long windowStart = System.currentTimeMillis();
            while (running.get() && sock == activeClient) {
                int n = rawIn.read(netBuf, 0, netBuf.length);
                if (n <= 0) break;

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
                    String extra = drops > 0 ? (" · 削峰" + drops) : (" · 缓冲" + bufMsNow + "ms");
                    emitStatus("正在播放 (" + kbps + " KB/s)", remoteIp + " | " + modeDesc + extra, LIGHT_GREEN);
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
                emitStatus("待机监听中（息屏不断流）", "本机 IP: " + getLocalIp(AudioRxService.this) + " | OTA:" + OTA_HTTP_PORT, LIGHT_YELLOW);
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
