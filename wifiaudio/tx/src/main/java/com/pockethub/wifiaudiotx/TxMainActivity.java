package com.pockethub.wifiaudiotx;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Proxy;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class TxMainActivity extends Activity {
    private static final int REQ_RECORD_AUDIO = 201;
    private static final int REQ_MEDIA_PROJ = 202;
    private static final String PREFS = "wifiaudio_tx_prefs";

    private static final String[] QUALITY_NAMES = {
            "母带无损 (48kHz 立体声 · 192KB/s)",
            "CD 无损 (44.1kHz 立体声 · 176KB/s · 听FLAC推荐)",
            "视频低延迟 (32kHz 立体声 · 128KB/s)",
            "穿墙极稳 (24kHz 单声道 · 48KB/s)"
    };
    private static final int[] QUALITY_RATES = { 48000, 44100, 32000, 24000 };
    private static final int[] QUALITY_CHS = { 2, 2, 2, 1 };

    private static final String[] BUF_NAMES = { "低延迟 60ms", "均衡 120ms", "抗抖动 220ms" };
    private static final int[] BUF_MS = { 60, 120, 220 };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean scanning = new AtomicBoolean(false);
    private SharedPreferences prefs;

    private int qualityIdx = 1;
    private int bufIdx = 1;
    private String discoveredTarget = "";

    private View lampRed;
    private View lampYellow;
    private View lampGreen;
    private TextView lblStatus;
    private TextView lblFound;
    private LinearLayout manualBox;
    private EditText edtIp;
    private Button[] qBtns = new Button[4];
    private Button[] bBtns = new Button[3];
    private Button btnCast;
    private Button btnVolSync;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        qualityIdx = prefs.getInt("q_idx", 1);
        if (qualityIdx < 0 || qualityIdx >= QUALITY_RATES.length) qualityIdx = 1;
        bufIdx = prefs.getInt("b_idx", 1);
        if (bufIdx < 0 || bufIdx >= BUF_MS.length) bufIdx = 1;
        discoveredTarget = prefs.getString("last_ip", "");
        AudioCastService.setSyncVolume(prefs.getBoolean("sync_vol", true));

        buildUi();
        AudioCastService.setListener(new AudioCastService.CastListener() {
            @Override
            public void onCastStatus(final String status, final boolean active, final int lightState) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        updateTrafficLight(lightState);
                        lblStatus.setText(status);
                        int c = (lightState == AudioCastService.LIGHT_GREEN) ? 0xFF34D399
                                : (lightState == AudioCastService.LIGHT_YELLOW ? 0xFFFBBF24 : 0xFFF87171);
                        lblStatus.setTextColor(c);
                        btnCast.setText(active ? "断开小破手机音响" : "一键连接并投放音频");
                        btnCast.setBackground(roundBg(active ? 0xFFDC2626 : 0xFF059669, 10f));
                    }
                });
            }
        });
        startAutoDiscovery();
    }

    @Override
    protected void onDestroy() {
        scanning.set(false);
        AudioCastService.setListener(null);
        super.onDestroy();
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable roundBg(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable circleBg(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private void updateTrafficLight(int lightState) {
        if (lampRed == null) return;
        lampRed.setBackground(circleBg(lightState == AudioCastService.LIGHT_RED ? 0xFFEF4444 : 0xFF3B1519));
        lampYellow.setBackground(circleBg(lightState == AudioCastService.LIGHT_YELLOW ? 0xFFFACC15 : 0xFF3B3314));
        lampGreen.setBackground(circleBg(lightState == AudioCastService.LIGHT_GREEN ? 0xFF22C55E : 0xFF143523));
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0B1220);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(16), dp(14), dp(20));

        // Top Title + Traffic Light
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("无线无损音响 · 发射端 v1.0.3");
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        title.getPaint().setFakeBoldText(true);
        topRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout tlBox = new LinearLayout(this);
        tlBox.setOrientation(LinearLayout.HORIZONTAL);
        tlBox.setGravity(Gravity.CENTER_VERTICAL);
        tlBox.setBackground(roundBg(0xFF1E293B, 14f));
        tlBox.setPadding(dp(8), dp(5), dp(8), dp(5));
        lampRed = new View(this);
        lampYellow = new View(this);
        lampGreen = new View(this);
        LinearLayout.LayoutParams lpLamp = new LinearLayout.LayoutParams(dp(14), dp(14));
        lpLamp.setMargins(dp(3), 0, dp(3), 0);
        tlBox.addView(lampRed, lpLamp);
        tlBox.addView(lampYellow, lpLamp);
        tlBox.addView(lampGreen, lpLamp);
        topRow.addView(tlBox);
        root.addView(topRow);

        lblStatus = new TextView(this);
        lblStatus.setText("未连接小破手机音响");
        lblStatus.setTextColor(0xFFF87171);
        lblStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        lblStatus.setPadding(0, dp(6), 0, dp(8));
        root.addView(lblStatus);

        // Zero-IP Auto-Discovery card
        LinearLayout discRow = new LinearLayout(this);
        discRow.setOrientation(LinearLayout.HORIZONTAL);
        discRow.setGravity(Gravity.CENTER_VERTICAL);
        discRow.setBackground(roundBg(0xFF131F33, 8f));
        discRow.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drLp.bottomMargin = dp(8);

        lblFound = new TextView(this);
        lblFound.setText("正在全自动搜索小破手机（无需输入IP）...");
        lblFound.setTextColor(0xFF38BDF8);
        lblFound.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        discRow.addView(lblFound, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnScan = new Button(this);
        btnScan.setText("重搜");
        btnScan.setTextColor(0xFFFFFFFF);
        btnScan.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btnScan.setAllCaps(false);
        btnScan.setBackground(roundBg(0xFF0284C7, 6f));
        btnScan.setPadding(dp(10), 0, dp(10), 0);
        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startAutoDiscovery(); }
        });
        discRow.addView(btnScan, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));

        Button btnAdv = new Button(this);
        btnAdv.setText("手动");
        btnAdv.setTextColor(0xFFCBD5E1);
        btnAdv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btnAdv.setAllCaps(false);
        btnAdv.setBackground(roundBg(0xFF334155, 6f));
        btnAdv.setPadding(dp(10), 0, dp(10), 0);
        btnAdv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                manualBox.setVisibility(manualBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            }
        });
        LinearLayout.LayoutParams advLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        advLp.leftMargin = dp(6);
        discRow.addView(btnAdv, advLp);
        root.addView(discRow, drLp);

        // Collapsible manual address box (hidden by default so user never needs to type IP)
        manualBox = new LinearLayout(this);
        manualBox.setOrientation(LinearLayout.HORIZONTAL);
        manualBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams mbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mbLp.bottomMargin = dp(10);

        edtIp = new EditText(this);
        edtIp.setHint("可选：手动填 IP 或 穿透域名:端口");
        edtIp.setHintTextColor(0xFF64748B);
        edtIp.setTextColor(0xFFF1F5F9);
        edtIp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        edtIp.setSingleLine(true);
        edtIp.setBackground(roundBg(0xFF1E293B, 8f));
        edtIp.setPadding(dp(10), dp(8), dp(10), dp(8));
        edtIp.setText(discoveredTarget);
        manualBox.addView(edtIp, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(manualBox, mbLp);

        // Main connect/disconnect button placed prominently
        btnCast = new Button(this);
        btnCast.setText("一键连接并投放音频");
        btnCast.setTextColor(0xFFFFFFFF);
        btnCast.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        btnCast.getPaint().setFakeBoldText(true);
        btnCast.setAllCaps(false);
        btnCast.setBackground(roundBg(0xFF059669, 10f));
        btnCast.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (AudioCastService.isCasting()) {
                    stopService(new Intent(TxMainActivity.this, AudioCastService.class));
                } else {
                    beginCastFlow();
                }
            }
        });
        LinearLayout.LayoutParams castLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        castLp.bottomMargin = dp(16);
        root.addView(btnCast, castLp);

        TextView qHeader = new TextView(this);
        qHeader.setText("选择音质模式（无压缩 PCM 直出，无蓝牙损耗）");
        qHeader.setTextColor(0xFFE2E8F0);
        qHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        qHeader.getPaint().setFakeBoldText(true);
        qHeader.setPadding(0, 0, 0, dp(6));
        root.addView(qHeader);

        for (int i = 0; i < QUALITY_NAMES.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(QUALITY_NAMES[i]);
            b.setTextColor(0xFFFFFFFF);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            b.setAllCaps(false);
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            b.setPadding(dp(12), 0, dp(12), 0);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    qualityIdx = idx;
                    prefs.edit().putInt("q_idx", idx).apply();
                    updateOptionStyles();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
            lp.bottomMargin = dp(6);
            qBtns[i] = b;
            root.addView(b, lp);
        }

        TextView bHeader = new TextView(this);
        bHeader.setText("接收端缓冲延迟（听歌推荐 120ms，看视频选 60ms）");
        bHeader.setTextColor(0xFFE2E8F0);
        bHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        bHeader.setPadding(0, dp(6), 0, dp(6));
        root.addView(bHeader);

        LinearLayout bRow = new LinearLayout(this);
        bRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < BUF_NAMES.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(BUF_NAMES[i]);
            b.setTextColor(0xFFFFFFFF);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            b.setAllCaps(false);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    bufIdx = idx;
                    prefs.edit().putInt("b_idx", idx).apply();
                    updateOptionStyles();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            if (i < BUF_NAMES.length - 1) lp.rightMargin = dp(6);
            bBtns[i] = b;
            bRow.addView(b, lp);
        }
        root.addView(bRow);

        btnVolSync = new Button(this);
        btnVolSync.setTextColor(0xFFFFFFFF);
        btnVolSync.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        btnVolSync.setAllCaps(false);
        btnVolSync.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !AudioCastService.isSyncVolume();
                AudioCastService.setSyncVolume(next);
                prefs.edit().putBoolean("sync_vol", next).apply();
                updateOptionStyles();
            }
        });
        LinearLayout.LayoutParams vsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        vsLp.topMargin = dp(10);
        root.addView(btnVolSync, vsLp);

        TextView tip = new TextView(this);
        tip.setText("免输IP说明：自动双引擎发现（UDP全网卡广播 + TCP直连快扫，穿透代理限制）。不限 Wi-Fi / 手机热点 / 流量组网。红灯=未连，黄灯=连接中，绿灯=正在传输。");
        tip.setTextColor(0xFF64748B);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tip.setPadding(0, dp(14), 0, 0);
        root.addView(tip);

        scroll.addView(root);
        setContentView(scroll);
        updateOptionStyles();
        updateTrafficLight(AudioCastService.LIGHT_RED);
    }

    private void updateOptionStyles() {
        for (int i = 0; i < qBtns.length; i++) {
            qBtns[i].setBackground(roundBg(i == qualityIdx ? 0xFF0284C7 : 0xFF1E293B, 8f));
        }
        for (int i = 0; i < bBtns.length; i++) {
            bBtns[i].setBackground(roundBg(i == bufIdx ? 0xFF0F766E : 0xFF1E293B, 8f));
        }
        if (btnVolSync != null) {
            boolean sv = AudioCastService.isSyncVolume();
            btnVolSync.setText(sv ? "音量跟随本机按键：已开启（按音量键同步调音响）" : "音量跟随本机按键：已关闭（固定满音量推流）");
            btnVolSync.setBackground(roundBg(sv ? 0xFF0F766E : 0xFF334155, 8f));
        }
    }

    private void onReceiverFound(final String ip, final String model) {
        scanning.set(false);
        discoveredTarget = ip;
        prefs.edit().putString("last_ip", ip).apply();
        ui.post(new Runnable() {
            @Override
            public void run() {
                edtIp.setText(ip);
                lblFound.setText("已自动锁定：" + model + " (" + ip + ")");
                lblFound.setTextColor(0xFF34D399);
            }
        });
    }

    /** Dual-engine zero-IP auto-discovery: Tier 1 UDP multi-NIC broadcast -> Tier 2 fast TCP :18292/ping scan. */
    private void startAutoDiscovery() {
        scanning.set(false);
        lblFound.setText("正在全自动搜索小破手机（无需输入IP）...");
        lblFound.setTextColor(0xFF38BDF8);
        scanning.set(true);

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                // Tier 0: Quick verify last saved IP first (instant if unchanged)
                String saved = prefs.getString("last_ip", "").trim();
                if (saved.length() > 0 && saved.indexOf(':') < 0) {
                    String model = probeTcpPing(saved, 450);
                    if (model != null) {
                        onReceiverFound(saved, model);
                        return;
                    }
                }

                // Tier 1: Multi-interface UDP broadcast discovery (~1.6s)
                DatagramSocket ds = null;
                try {
                    ds = new DatagramSocket();
                    ds.setBroadcast(true);
                    ds.setSoTimeout(800);
                    byte[] ask = "WHOIS_RETRO_AUDIO".getBytes("UTF-8");
                    byte[] buf = new byte[256];
                    for (int attempt = 0; attempt < 2 && scanning.get(); attempt++) {
                        try {
                            ds.send(new DatagramPacket(ask, ask.length, InetAddress.getByName("255.255.255.255"), 18290));
                            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
                            while (ifaces != null && ifaces.hasMoreElements()) {
                                NetworkInterface ni = ifaces.nextElement();
                                if (!ni.isUp() || ni.isLoopback()) continue;
                                List<InterfaceAddress> list = ni.getInterfaceAddresses();
                                for (int k = 0; k < list.size(); k++) {
                                    InetAddress bcast = list.get(k).getBroadcast();
                                    if (bcast != null) {
                                        try { ds.send(new DatagramPacket(ask, ask.length, bcast, 18290)); } catch (Throwable ignored) {}
                                    }
                                }
                            }
                            DatagramPacket rx = new DatagramPacket(buf, buf.length);
                            ds.receive(rx);
                            String s = new String(rx.getData(), 0, rx.getLength(), "UTF-8").trim();
                            if (s.startsWith("RETRO_AUDIO_RX|")) {
                                String[] parts = s.split("\\|");
                                if (parts.length >= 2) {
                                    onReceiverFound(parts[1], parts.length >= 4 ? parts[3] : "小破手机");
                                    return;
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (ds != null) { try { ds.close(); } catch (Throwable ignored) {} }
                }

                if (!scanning.get()) return;

                // Tier 2: Fast parallel TCP :18292/ping subnet scan (bypasses UDP/VPN broadcast blocks!)
                Set<String> prefixes = collectLocalSubnets();
                if (prefixes.isEmpty()) {
                    prefixes.add("192.168.5.");
                    prefixes.add("192.168.1.");
                    prefixes.add("192.168.43.");
                }
                ExecutorService pool = Executors.newFixedThreadPool(36);
                try {
                    for (final String pfx : prefixes) {
                        for (int host = 2; host <= 254; host++) {
                            final String candidate = pfx + host;
                            pool.submit(new Runnable() {
                                @Override
                                public void run() {
                                    if (!scanning.get()) return;
                                    String model = probeTcpPing(candidate, 350);
                                    if (model != null && scanning.get()) {
                                        onReceiverFound(candidate, model);
                                    }
                                }
                            });
                        }
                    }
                    pool.shutdown();
                    long deadline = System.currentTimeMillis() + 4500L;
                    while (scanning.get() && !pool.isTerminated() && System.currentTimeMillis() < deadline) {
                        try { Thread.sleep(100L); } catch (InterruptedException ignored) { break; }
                    }
                } finally {
                    pool.shutdownNow();
                }

                if (scanning.get()) {
                    scanning.set(false);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (discoveredTarget.length() > 0) {
                                lblFound.setText("使用上次设备：" + discoveredTarget + "（点「重搜」可刷新）");
                                lblFound.setTextColor(0xFFFBBF24);
                            } else {
                                lblFound.setText("暂未搜到小破手机，请确认小破手机已打开接收端（或点右侧「手动」）");
                                lblFound.setTextColor(0xFFFBBF24);
                            }
                        }
                    });
                }
            }
        });
        t.start();
    }

    private Set<String> collectLocalSubnets() {
        Set<String> out = new HashSet<String>();
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        String ip = a.getHostAddress();
                        if (ip != null && (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172."))) {
                            int lastDot = ip.lastIndexOf('.');
                            if (lastDot > 0) out.add(ip.substring(0, lastDot + 1));
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private String probeTcpPing(String ip, int timeoutMs) {
        Socket s = null;
        try {
            s = new Socket(Proxy.NO_PROXY);
            s.connect(new InetSocketAddress(ip, 18292), timeoutMs);
            s.setSoTimeout(timeoutMs);
            s.getOutputStream().write("GET /ping HTTP/1.0\r\nHost: x\r\n\r\n".getBytes("UTF-8"));
            s.getOutputStream().flush();
            BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("RETRO_AUDIO_RX|")) {
                    String[] parts = line.split("\\|");
                    return parts.length >= 4 ? parts[3] : "小破手机";
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (s != null) { try { s.close(); } catch (Throwable ignored) {} }
        }
        return null;
    }

    private void beginCastFlow() {
        String ip = edtIp.getText() == null ? "" : edtIp.getText().toString().trim();
        if (ip.length() == 0) ip = discoveredTarget;
        if (ip.length() == 0) {
            Toast.makeText(this, "正在搜索小破手机，请稍等2秒或点「重搜」", Toast.LENGTH_SHORT).show();
            startAutoDiscovery();
            return;
        }
        prefs.edit().putString("last_ip", ip).apply();

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS }, REQ_RECORD_AUDIO);
            } else {
                requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, REQ_RECORD_AUDIO);
            }
            return;
        }
        requestProjectionPermission();
    }

    private void requestProjectionPermission() {
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mpm != null) {
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_MEDIA_PROJ);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_RECORD_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                requestProjectionPermission();
            } else {
                Toast.makeText(this, "需要音频权限才能内录手机音乐发送到音响", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_MEDIA_PROJ) {
            if (resultCode == RESULT_OK && data != null) {
                String target = edtIp.getText() == null ? "" : edtIp.getText().toString().trim();
                if (target.length() == 0) target = discoveredTarget;
                Intent svc = new Intent(this, AudioCastService.class);
                svc.putExtra(AudioCastService.EXTRA_RESULT_CODE, resultCode);
                svc.putExtra(AudioCastService.EXTRA_RESULT_DATA, data);
                svc.putExtra(AudioCastService.EXTRA_TARGET_IP, target);
                svc.putExtra(AudioCastService.EXTRA_SAMPLE_RATE, QUALITY_RATES[qualityIdx]);
                svc.putExtra(AudioCastService.EXTRA_CHANNELS, QUALITY_CHS[qualityIdx]);
                svc.putExtra(AudioCastService.EXTRA_BUFFER_MS, BUF_MS[bufIdx]);
                if (Build.VERSION.SDK_INT >= 26) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
            } else {
                Toast.makeText(this, "已取消音频共享授权", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
