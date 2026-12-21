package com.retroclock.updater;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 极速下载器 · 复古专版 (Android 2.3.5 / API 9+)
 * - 通过电脑端 PocketHubInput 局域网免梯子极速中转下载 RetroClock-Android2.3.apk
 * - 实时显示网速 (KB/s / MB/s)、大进度条、本机与云端版本号
 * - 支持白天/黑夜切换、自动 1 秒状态同步、已是最新版防误点
 */
public final class MainActivity extends Activity {

    private static final String PKG_REMOTE = "com.retroclock.app";
    private static final String PKG_AI = "com.pockethub.retroai";
    private int selectedTab = 0; // 0 = 极速远控, 1 = 极简AI
    private Button btnTabRemote;
    private Button btnTabAi;

    private String curTargetPkg() { return selectedTab == 1 ? PKG_AI : PKG_REMOTE; }
    private String curTargetKey() { return selectedTab == 1 ? "retroai" : "retroclock"; }
    private String curTargetLabel() { return selectedTab == 1 ? "极简AI" : "极速远控"; }
    private static final int TCP_PORT = 8099;
    private static final int HTTP_PORT = 8088;
    private static final int UDP_DISCOVERY_PORT = 18921;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean downloading = new AtomicBoolean(false);

    private volatile Socket pcClient = null;
    private volatile ServerSocket tcpServer = null;
    private volatile ServerSocket httpServer = null;

    private boolean isDarkMode = false;
    private boolean pcConnected = false;
    private int cloudVerCode = 0;
    private String cloudVerName = "等待电脑连线...";
    private long lastBytes = 0L;
    private long lastTickMs = 0L;

    private TextView tvPcStatus;
    private EditText etPcAddr;
    private volatile String activePcHost = "";
    private volatile String activeRouteTag = "自动搜寻电脑中";
    private final AtomicBoolean autoScanning = new AtomicBoolean(false);
    private TextView tvVersionInfo;
    private TextView tvSpeedBig;
    private TextView tvSizeAndPct;
    private TextView tvStatus;
    private ProgressBar progressBar;
    private Button btnDownload;
    private Button btnInstall;
    private Button btnClear;

    private final Runnable autoTick = new Runnable() {
        @Override
        public void run() {
            refreshUiState();
            if (pcConnected && !downloading.get() && cloudVerCode <= 0) {
                sendOtaCheck(false);
            }
            ui.postDelayed(this, 1000L);
        }
    };

    private int colBg() { return isDarkMode ? 0xFF0B1120 : 0xFFF1F5F9; }
    private int colCard() { return isDarkMode ? 0xFF111827 : 0xFFFFFFFF; }
    private int colBorder() { return isDarkMode ? 0xFF1F2937 : 0xFFCBD5E1; }
    private int colTextMain() { return isDarkMode ? 0xFFF8FAFC : 0xFF0F172A; }
    private int colTextSub() { return isDarkMode ? 0xFF94A3B8 : 0xFF475569; }
    private int colSpeed() { return isDarkMode ? 0xFF38BDF8 : 0xFF0284C7; }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        SharedPreferences sp = getSharedPreferences("retro_updater_prefs", MODE_PRIVATE);
        isDarkMode = sp.getBoolean("dark_mode", false);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(colBg());
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(14), dp(12), dp(16));
        scroll.addView(root);

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("极速下载器 (小破机版)");
        tvTitle.setTextColor(colTextMain());
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        tvTitle.getPaint().setFakeBoldText(true);
        header.addView(tvTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button btnTheme = makeBtn(isDarkMode ? "切白天" : "切夜间", isDarkMode ? 0xFF1E293B : 0xFFE2E8F0, colTextMain());
        btnTheme.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getSharedPreferences("retro_updater_prefs", MODE_PRIVATE)
                        .edit().putBoolean("dark_mode", !isDarkMode).commit();
                Intent i = getIntent();
                finish();
                startActivity(i);
            }
        });
        header.addView(btnTheme, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)));
        root.addView(header);

        tvPcStatus = new TextView(this);
        tvPcStatus.setTextColor(colTextSub());
        tvPcStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvPcStatus.setPadding(0, dp(4), 0, dp(6));
        root.addView(tvPcStatus);

        // Cross-router / Cellular PC address row (auto-saved on first LAN connect, or enter PC IP / WAN host)
        LinearLayout pcRow = new LinearLayout(this);
        pcRow.setOrientation(LinearLayout.HORIZONTAL);
        pcRow.setGravity(Gravity.CENTER_VERTICAL);
        etPcAddr = new EditText(this);
        etPcAddr.setHint("跨路由/流量可填电脑IP (如 192.168.1.5)");
        etPcAddr.setSingleLine(true);
        etPcAddr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        etPcAddr.setTextColor(colTextMain());
        etPcAddr.setHintTextColor(colTextSub());
        String savedAddr = sp.getString("last_pc_ip", "");
        if (savedAddr.length() > 0) {
            etPcAddr.setText(savedAddr);
            activePcHost = savedAddr;
        }
        pcRow.addView(etPcAddr, new LinearLayout.LayoutParams(0, dp(36), 1f));
        Button btnConnPc = makeBtn("直连", 0xFF0F766E, 0xFFFFFFFF);
        btnConnPc.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String addr = etPcAddr.getText().toString().trim();
                getSharedPreferences("retro_updater_prefs", MODE_PRIVATE).edit().putString("last_pc_ip", addr).commit();
                activePcHost = addr;
                if (addr.length() > 0) {
                    tvStatus.setText("状态：正在跨网直连 " + addr + " ...");
                    fetchVersionViaHttpPull(addr);
                } else {
                    Toast.makeText(MainActivity.this, "已清空，将自动搜索同网段电脑", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(dp(56), dp(34));
        bcLp.leftMargin = dp(6);
        pcRow.addView(btnConnPc, bcLp);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prLp.bottomMargin = dp(8);
        root.addView(pcRow, prLp);

        // Card 1: Target selector + Version info
        LinearLayout c1 = makeCard();
        TextView s1 = new TextView(this);
        s1.setText("1. 选择要下载/更新的小破机软件");
        s1.setTextColor(colTextSub());
        s1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        c1.addView(s1);

        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(36));
        trLp.topMargin = dp(6);

        btnTabRemote = makeBtn("极速远控", 0xFF0284C7, 0xFFFFFFFF);
        btnTabRemote.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { switchTargetTab(0); }
        });
        tabRow.addView(btnTabRemote, new LinearLayout.LayoutParams(0, dp(36), 1f));

        btnTabAi = makeBtn("极简AI", 0xFF334155, 0xFFCBD5E1);
        btnTabAi.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { switchTargetTab(1); }
        });
        LinearLayout.LayoutParams aiTabLp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        aiTabLp.leftMargin = dp(8);
        tabRow.addView(btnTabAi, aiTabLp);
        c1.addView(tabRow, trLp);

        tvVersionInfo = new TextView(this);
        tvVersionInfo.setTextColor(colTextMain());
        tvVersionInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvVersionInfo.setPadding(0, dp(6), 0, 0);
        c1.addView(tvVersionInfo);
        root.addView(c1);

        // Card 2: Speed + progress + buttons
        LinearLayout c2 = makeCard();
        TextView s2 = new TextView(this);
        s2.setText("2. 实时下载进度与网速（电脑免梯子中转）");
        s2.setTextColor(colTextSub());
        s2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        c2.addView(s2);

        tvSpeedBig = new TextView(this);
        tvSpeedBig.setText("0.0 KB/s");
        tvSpeedBig.setTextColor(colSpeed());
        tvSpeedBig.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        tvSpeedBig.getPaint().setFakeBoldText(true);
        tvSpeedBig.setGravity(Gravity.CENTER_HORIZONTAL);
        tvSpeedBig.setPadding(0, dp(6), 0, dp(2));
        c2.addView(tvSpeedBig);

        tvSizeAndPct = new TextView(this);
        tvSizeAndPct.setText("等待开始 · 0.00 / -- MB (0%)");
        tvSizeAndPct.setTextColor(colTextMain());
        tvSizeAndPct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvSizeAndPct.setGravity(Gravity.CENTER_HORIZONTAL);
        c2.addView(tvSizeAndPct);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgress(0);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(16));
        pbLp.topMargin = dp(8);
        pbLp.bottomMargin = dp(6);
        c2.addView(progressBar, pbLp);

        tvStatus = new TextView(this);
        tvStatus.setText("状态：请确保电脑端 PocketHubInput 已开启且同Wi-Fi");
        tvStatus.setTextColor(colTextSub());
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvStatus.setGravity(Gravity.CENTER_HORIZONTAL);
        c2.addView(tvStatus);

        btnDownload = makeBtn("下载 " + curTargetLabel() + " 最新版本", 0xFF0284C7, 0xFFFFFFFF);
        btnDownload.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String hostSnap = activePcHost;
                if ((hostSnap == null || hostSnap.length() == 0) && etPcAddr != null) {
                    hostSnap = etPcAddr.getText().toString().trim();
                }
                if (!pcConnected && (hostSnap == null || hostSnap.length() == 0)) {
                    tvStatus.setText("状态：正在自动跨路由搜寻电脑，找到后自动开始下载...");
                    startMultiSubnetAutoScan(true);
                    return;
                }
                if (hostSnap != null && hostSnap.length() > 0) {
                    startHttpPullDownload(hostSnap);
                    return;
                }
                downloading.set(true);
                lastBytes = 0L;
                lastTickMs = System.currentTimeMillis();
                tvStatus.setText("已请求电脑端拉取云端最新安装包...");
                sendOtaCheck(true);
                refreshUiState();
            }
        });
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        dLp.topMargin = dp(10);
        c2.addView(btnDownload, dLp);

        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(38));
        srLp.topMargin = dp(8);

        btnInstall = makeBtn("安装已下载包", 0xFF059669, 0xFFFFFFFF);
        btnInstall.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                File f = getApkFile();
                if (!f.exists() || f.length() < 8_000L) {
                    Toast.makeText(MainActivity.this, "本地还没有下好的安装包", Toast.LENGTH_SHORT).show();
                    return;
                }
                installApk(f);
            }
        });
        subRow.addView(btnInstall, new LinearLayout.LayoutParams(0, dp(38), 1.3f));

        btnClear = makeBtn("清空缓存", isDarkMode ? 0xFF334155 : 0xFFFEE2E2, isDarkMode ? 0xFFFCA5A5 : 0xFFDC2626);
        btnClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getApkFile().delete();
                progressBar.setProgress(0);
                tvSpeedBig.setText("0.0 KB/s");
                tvSizeAndPct.setText("已清空缓存 · 0.00 / -- MB (0%)");
                refreshUiState();
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        cLp.leftMargin = dp(8);
        subRow.addView(btnClear, cLp);
        c2.addView(subRow, srLp);

        root.addView(c2);
        setContentView(scroll);

        startNetworkThreads();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(autoTick);
        ui.post(autoTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(autoTick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        running.set(false);
        try { if (pcClient != null) pcClient.close(); } catch (Throwable ignored) {}
        try { if (tcpServer != null) tcpServer.close(); } catch (Throwable ignored) {}
        try { if (httpServer != null) httpServer.close(); } catch (Throwable ignored) {}
    }

    private File getApkFile() {
        File ext = Environment.getExternalStorageDirectory();
        if (ext != null && ext.canWrite()) {
            return new File(ext, selectedTab == 1 ? "RetroAi_update.apk" : "RetroClock_update.apk");
        }
        return new File(selectedTab == 1 ? "/sdcard/RetroAi_update.apk" : "/sdcard/RetroClock_update.apk");
    }

    private int getLocalTargetCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(curTargetPkg(), 0);
            return pi.versionCode;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private String getLocalTargetVer() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(curTargetPkg(), 0);
            return "v" + pi.versionName + " (code " + pi.versionCode + ")";
        } catch (Throwable ignored) {
            return "未安装";
        }
    }

    private void switchTargetTab(int tab) {
        if (downloading.get()) return;
        selectedTab = tab;
        cloudVerCode = 0;
        cloudVerName = pcConnected ? "正在检测云端版本..." : "等待电脑连线...";
        progressBar.setProgress(0);
        tvSpeedBig.setText("0.0 KB/s");
        tvSizeAndPct.setText("等待开始 · 0.00 / -- MB (0%)");
        refreshUiState();
        if (pcConnected) sendOtaCheck(false);
    }

    private void refreshUiState() {
        if (btnTabRemote != null && btnTabAi != null) {
            styleBtn(btnTabRemote, selectedTab == 0 ? 0xFF0284C7 : (isDarkMode ? 0xFF1E293B : 0xFFE2E8F0), selectedTab == 0 ? 0xFFFFFFFF : colTextMain());
            styleBtn(btnTabAi, selectedTab == 1 ? 0xFF0D9488 : (isDarkMode ? 0xFF1E293B : 0xFFE2E8F0), selectedTab == 1 ? 0xFFFFFFFF : colTextMain());
        }
        String ip = getWifiIp();
        tvPcStatus.setText((pcConnected ? ("● 已连电脑(" + activeRouteTag + ")") : "○ 自动探测同网段/跨网中转") + " · 本机IP: " + ip);

        int localCode = getLocalTargetCode();
        File ready = getApkFile();
        String cacheHint = (ready.exists() && ready.length() > 8_000L)
                ? String.format(Locale.US, "\n本地已有完整包：%.2f MB（可直接点「安装已下载包」）", ready.length() / (1024.0 * 1024.0))
                : "";
        tvVersionInfo.setText("当前本机：" + getLocalTargetVer()
                + "\n云端最新：" + cloudVerName + (cloudVerCode > 0 ? " (code " + cloudVerCode + ")" : "")
                + cacheHint);

        if (!downloading.get()) {
            boolean isLatest = (cloudVerCode > 0 && localCode >= cloudVerCode);
            if (isLatest) {
                btnDownload.setEnabled(false);
                btnDownload.setText(curTargetLabel() + " 已是最新版本");
                styleBtn(btnDownload, isDarkMode ? 0xFF1E293B : 0xFFCBD5E1, 0xFF64748B);
            } else {
                btnDownload.setEnabled(true);
                btnDownload.setText(localCode > 0 ? "下载 " + curTargetLabel() + " 最新版本" : "开始下载 " + curTargetLabel());
                styleBtn(btnDownload, 0xFF0284C7, 0xFFFFFFFF);
            }
        } else {
            btnDownload.setEnabled(false);
            btnDownload.setText("正在极速下载中...");
            styleBtn(btnDownload, 0xFFD97706, 0xFFFFFFFF);
        }
    }

    private void startNetworkThreads() {
        if (!running.compareAndSet(false, true)) return;

        // 1. UDP beacon so PC PocketHubInput discovers this phone automatically
        new Thread(new Runnable() {
            @Override
            public void run() {
                while (running.get()) {
                    try {
                        String ip = getWifiIp();
                        if (!"0.0.0.0".equals(ip)) {
                            byte[] data = ("POCKETHUB_INPUT_HOST|" + ip + "|" + TCP_PORT).getBytes("UTF-8");
                            DatagramSocket ds = new DatagramSocket();
                            ds.setBroadcast(true);
                            try {
                                ds.send(new DatagramPacket(data, data.length, InetAddress.getByName("255.255.255.255"), UDP_DISCOVERY_PORT));
                            } catch (Throwable ignored2) {}
                            int lastDot = ip.lastIndexOf('.');
                            if (lastDot > 0) {
                                try {
                                    ds.send(new DatagramPacket(data, data.length, InetAddress.getByName(ip.substring(0, lastDot) + ".255"), UDP_DISCOVERY_PORT));
                                } catch (Throwable ignored2) {}
                            }
                            ds.close();
                        }
                    } catch (Throwable ignored) {}
                    try { Thread.sleep(2000L); } catch (InterruptedException ignored) {}
                }
            }
        }, "Updater-Beacon").start();

        // 1b. UDP probe responder (18921) so PC PocketHubInput discovery probes get an instant reply
        new Thread(new Runnable() {
            @Override
            public void run() {
                DatagramSocket ds = null;
                try {
                    ds = new DatagramSocket(null);
                    ds.setReuseAddress(true);
                    ds.bind(new InetSocketAddress(UDP_DISCOVERY_PORT));
                    byte[] buf = new byte[512];
                    while (running.get()) {
                        DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                        ds.receive(pkt);
                        String txt = new String(pkt.getData(), 0, pkt.getLength(), "UTF-8").trim();
                        if (txt.startsWith("POCKETHUB_DISCOVER")) {
                            String ip = getWifiIp();
                            if (!"0.0.0.0".equals(ip)) {
                                byte[] resp = ("POCKETHUB_INPUT_HOST|" + ip + "|" + TCP_PORT).getBytes("UTF-8");
                                ds.send(new DatagramPacket(resp, resp.length, pkt.getAddress(), pkt.getPort()));
                            }
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    try { if (ds != null) ds.close(); } catch (Throwable ignored) {}
                }
            }
        }, "Updater-UdpResp").start();

        // 2. TCP control server (8099) for PC PocketHubInput handshake + OTA status
        new Thread(new Runnable() {
            @Override
            public void run() {
                while (running.get()) {
                    try {
                        tcpServer = new ServerSocket();
                        tcpServer.setReuseAddress(true);
                        tcpServer.bind(new InetSocketAddress(TCP_PORT));
                        while (running.get()) {
                            final Socket s = tcpServer.accept();
                            pcClient = s;
                            pcConnected = true;
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    refreshUiState();
                                    sendOtaCheck(false);
                                }
                            });
                            try {
                                BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                                String line;
                                while (running.get() && (line = br.readLine()) != null) {
                                    if (line.indexOf("pc_hello") >= 0) {
                                        try {
                                            JSONObject ho = new JSONObject(line);
                                            final String hip = ho.optString("ip", "").trim();
                                            if (hip.length() > 0 && !"127.0.0.1".equals(hip)) {
                                                activePcHost = hip;
                                                activeRouteTag = "局域网低延迟";
                                                getSharedPreferences("retro_updater_prefs", MODE_PRIVATE).edit().putString("last_pc_ip", hip).commit();
                                                ui.post(new Runnable() {
                                                    @Override public void run() {
                                                        if (etPcAddr != null && etPcAddr.getText().toString().trim().length() == 0) {
                                                            etPcAddr.setText(hip);
                                                        }
                                                        refreshUiState();
                                                    }
                                                });
                                            }
                                        } catch (Throwable ignored) {}
                                    } else if (line.indexOf("legacy_ota_status") >= 0) {
                                        try {
                                            JSONObject obj = new JSONObject(line);
                                            final int code = obj.optInt("latestCode", 0);
                                            String verTmp = obj.optString("latestName", "");
                                            if (verTmp.length() == 0) verTmp = obj.optString("latestVer", "");
                                            final String ver = verTmp;
                                            final boolean hasUpd = obj.optBoolean("hasUpdate", false);
                                            final boolean pushing = obj.optBoolean("pushing", false);
                                            final String msg = obj.optString("msg", "");
                                            ui.post(new Runnable() {
                                                @Override public void run() {
                                                    if (code > 0) cloudVerCode = code;
                                                    if (ver.length() > 0) cloudVerName = ver.startsWith("v") ? ver : ("v" + ver);
                                                    if (msg.length() > 0) {
                                                        tvStatus.setText("状态：" + msg);
                                                    } else if (!hasUpd && code > 0) {
                                                        tvStatus.setText("状态：" + curTargetLabel() + " 已是最新版本，无需更新");
                                                    } else if (hasUpd && pushing) {
                                                        tvStatus.setText("状态：发现新版，电脑正在推送安装包...");
                                                    } else if (hasUpd) {
                                                        tvStatus.setText("状态：发现新版，可点击下方按钮下载");
                                                    }
                                                    refreshUiState();
                                                }
                                            });
                                        } catch (Throwable ignored) {}
                                    }
                                }
                            } catch (Throwable ignored) {
                            } finally {
                                pcConnected = false;
                                if (pcClient == s) pcClient = null;
                                try { s.close(); } catch (Throwable ignored) {}
                                ui.post(new Runnable() { @Override public void run() { refreshUiState(); } });
                            }
                        }
                    } catch (Throwable ignored) {
                        try { Thread.sleep(1200L); } catch (InterruptedException ignored2) {}
                    } finally {
                        try { if (tcpServer != null) tcpServer.close(); } catch (Throwable ignored) {}
                    }
                }
            }
        }, "Updater-TCP").start();

        // 3. HTTP /ota_upload receiver (8088) with live speed + progress bar
        new Thread(new Runnable() {
            @Override
            public void run() {
                while (running.get()) {
                    try {
                        httpServer = new ServerSocket();
                        httpServer.setReuseAddress(true);
                        httpServer.bind(new InetSocketAddress(HTTP_PORT));
                        while (running.get()) {
                            Socket s = httpServer.accept();
                            handleHttpUpload(s);
                        }
                    } catch (Throwable ignored) {
                        try { Thread.sleep(1200L); } catch (InterruptedException ignored2) {}
                    } finally {
                        try { if (httpServer != null) httpServer.close(); } catch (Throwable ignored) {}
                    }
                }
            }
        }, "Updater-HTTP").start();

        // 4. Reverse-TCP (8098) & Cross-router/Cellular HTTP (8097) auto-connect fallback
        new Thread(new Runnable() {
            @Override
            public void run() {
                while (running.get()) {
                    try { Thread.sleep(2500L); } catch (InterruptedException ignored) {}
                    if (!running.get()) break;
                    if (pcConnected) continue;
                    String host = activePcHost;
                    if (host == null || host.length() == 0) {
                        host = getSharedPreferences("retro_updater_prefs", MODE_PRIVATE).getString("last_pc_ip", "").trim();
                    }
                    if (host.length() == 0) continue;
                    String hOnly = host;
                    int rport = 8098;
                    int c = host.lastIndexOf(':');
                    if (c > 0) {
                        hOnly = host.substring(0, c).trim();
                        try { rport = Integer.parseInt(host.substring(c + 1).trim()); } catch (Throwable ignored) {}
                    }
                    Socket rs = null;
                    try {
                        rs = new Socket();
                        rs.connect(new InetSocketAddress(hOnly, rport), 2200);
                        pcClient = rs;
                        pcConnected = true;
                        activePcHost = hOnly;
                        String myIp = getWifiIp();
                        boolean sameSubnet = myIp != null && !"0.0.0.0".equals(myIp) && myIp.lastIndexOf('.') > 0
                                && hOnly.startsWith(myIp.substring(0, myIp.lastIndexOf('.') + 1));
                        activeRouteTag = sameSubnet ? "局域网低延迟" : "跨网/流量线路";
                        ui.post(new Runnable() {
                            @Override public void run() {
                                refreshUiState();
                                sendOtaCheck(false);
                            }
                        });
                        BufferedReader br = new BufferedReader(new InputStreamReader(rs.getInputStream(), "UTF-8"));
                        String line;
                        while (running.get() && (line = br.readLine()) != null) {
                            if (line.indexOf("legacy_ota_status") >= 0) {
                                try {
                                    JSONObject obj = new JSONObject(line);
                                    final int code = obj.optInt("latestCode", 0);
                                    String verTmp = obj.optString("latestName", "");
                                    if (verTmp.length() == 0) verTmp = obj.optString("latestVer", "");
                                    final String ver = verTmp;
                                    final boolean hasUpd = obj.optBoolean("hasUpdate", false);
                                    final String msg = obj.optString("msg", "");
                                    ui.post(new Runnable() {
                                        @Override public void run() {
                                            if (code > 0) cloudVerCode = code;
                                            if (ver.length() > 0) cloudVerName = ver.startsWith("v") ? ver : ("v" + ver);
                                            if (msg.length() > 0) tvStatus.setText("状态：" + msg);
                                            else if (!hasUpd && code > 0) tvStatus.setText("状态：" + curTargetLabel() + " 已是最新版本，无需更新");
                                            else if (hasUpd) tvStatus.setText("状态：发现新版，点下方按钮直接高速拉取");
                                            refreshUiState();
                                        }
                                    });
                                } catch (Throwable ignored) {}
                            }
                        }
                    } catch (Throwable ignored) {
                        fetchVersionViaHttpPull(host);
                    } finally {
                        if (rs != null) {
                            if (pcClient == rs) {
                                pcClient = null;
                                pcConnected = false;
                            }
                            try { rs.close(); } catch (Throwable ignored) {}
                            ui.post(new Runnable() { @Override public void run() { refreshUiState(); } });
                        }
                    }
                }
            }
        }, "Updater-RevConn").start();

        // 5. Zero-config multi-subnet auto-discovery of PC 8097 pull server (works across secondary routers!)
        startMultiSubnetAutoScan(false);
    }

    private static String buildPullBaseUrl(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.length() == 0) return "";
        if (s.startsWith("http://") || s.startsWith("https://")) return s;
        int c = s.lastIndexOf(':');
        String h = (c > 0) ? s.substring(0, c).trim() : s;
        return "http://" + h + ":8097";
    }

    private void startMultiSubnetAutoScan(final boolean downloadWhenFound) {
        if (!autoScanning.compareAndSet(false, true)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (pcConnected && activePcHost.length() > 0) {
                        if (downloadWhenFound) {
                            ui.post(new Runnable() { @Override public void run() { startHttpPullDownload(activePcHost); } });
                        }
                        return;
                    }
                    java.util.ArrayList<String> prefixes = new java.util.ArrayList<String>();
                    String myIp = getWifiIp();
                    if (myIp != null && !"0.0.0.0".equals(myIp)) {
                        int d = myIp.lastIndexOf('.');
                        if (d > 0) prefixes.add(myIp.substring(0, d + 1));
                    }
                    String[] common = new String[] {
                        "192.168.1.", "192.168.0.", "192.168.31.", "192.168.3.",
                        "192.168.2.", "192.168.5.", "192.168.10.", "192.168.50."
                    };
                    for (int i = 0; i < common.length; i++) {
                        if (!prefixes.contains(common[i])) prefixes.add(common[i]);
                    }

                    final java.util.concurrent.atomic.AtomicReference<String> found = new java.util.concurrent.atomic.AtomicReference<String>("");
                    for (int pIdx = 0; pIdx < prefixes.size() && running.get() && !pcConnected && found.get().length() == 0; pIdx++) {
                        final String pfx = prefixes.get(pIdx);
                        ui.post(new Runnable() {
                            @Override public void run() {
                                if (!pcConnected) tvStatus.setText("状态：正在自动跨路由搜寻电脑 (" + pfx + "*)...");
                            }
                        });
                        final java.util.concurrent.atomic.AtomicInteger cursor = new java.util.concurrent.atomic.AtomicInteger(1);
                        int workers = 12;
                        Thread[] pool = new Thread[workers];
                        for (int w = 0; w < workers; w++) {
                            pool[w] = new Thread(new Runnable() {
                                @Override public void run() {
                                    while (running.get() && !pcConnected && found.get().length() == 0) {
                                        int hostNum = cursor.getAndIncrement();
                                        if (hostNum > 254) break;
                                        String cand = pfx + hostNum;
                                        Socket s = null;
                                        try {
                                            s = new Socket();
                                            s.connect(new InetSocketAddress(cand, 8097), 220);
                                            if (found.compareAndSet("", cand)) {
                                                break;
                                            }
                                        } catch (Throwable ignored) {
                                        } finally {
                                            if (s != null) { try { s.close(); } catch (Throwable ignored) {} }
                                        }
                                    }
                                }
                            });
                            pool[w].start();
                        }
                        for (int w = 0; w < workers; w++) {
                            try { pool[w].join(2500L); } catch (Throwable ignored) {}
                        }
                    }

                    final String pcIpFound = found.get();
                    if (pcIpFound.length() > 0) {
                        activePcHost = pcIpFound;
                        getSharedPreferences("retro_updater_prefs", MODE_PRIVATE).edit().putString("last_pc_ip", pcIpFound).commit();
                        ui.post(new Runnable() {
                            @Override public void run() {
                                if (etPcAddr != null) etPcAddr.setText(pcIpFound);
                                tvStatus.setText("状态：已自动找到电脑 " + pcIpFound + "，正在同步版本...");
                            }
                        });
                        fetchVersionViaHttpPull(pcIpFound);
                        if (downloadWhenFound) {
                            ui.post(new Runnable() { @Override public void run() { startHttpPullDownload(pcIpFound); } });
                        }
                    } else if (!pcConnected) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                tvStatus.setText("状态：未扫到电脑，请确认电脑端已升至 v4.0.1 并开启，或在上方填电脑IP/中转网址");
                            }
                        });
                    }
                } finally {
                    autoScanning.set(false);
                }
            }
        }, "Updater-AutoScan").start();
    }

    private void fetchVersionViaHttpPull(final String rawHost) {
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection conn = null;
                try {
                    String baseUrl = buildPullBaseUrl(rawHost);
                    if (baseUrl.length() == 0) return;
                    conn = (HttpURLConnection) new URL(baseUrl + "/retro_version.json").openConnection();
                    conn.setConnectTimeout(3000);
                    conn.setReadTimeout(6000);
                    if (conn.getResponseCode() == 200) {
                        BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String l;
                        while ((l = br.readLine()) != null) sb.append(l);
                        br.close();
                        JSONObject obj = new JSONObject(sb.toString());
                        final int code = (selectedTab == 1) ? obj.optInt("retroAiVersionCode", 0) : obj.optInt("retroClockVersionCode", 0);
                        final String ver = (selectedTab == 1) ? obj.optString("retroAiVersionName", "") : obj.optString("retroClockVersionName", "");
                        activePcHost = rawHost.trim();
                        pcConnected = true;
                        String myIp = getWifiIp();
                        boolean sameSubnet = myIp != null && !"0.0.0.0".equals(myIp) && myIp.lastIndexOf('.') > 0
                                && rawHost.trim().startsWith(myIp.substring(0, myIp.lastIndexOf('.') + 1));
                        activeRouteTag = sameSubnet ? "局域网低延迟" : "跨网/流量线路";
                        ui.post(new Runnable() {
                            @Override public void run() {
                                if (code > 0) cloudVerCode = code;
                                if (ver.length() > 0) cloudVerName = ver.startsWith("v") ? ver : ("v" + ver);
                                int lc = getLocalTargetCode();
                                tvStatus.setText((code > 0 && lc >= code) ? ("状态：" + curTargetLabel() + " 已是最新版本，无需更新") : "状态：已连上电脑中转，点下方按钮直接下载");
                                refreshUiState();
                            }
                        });
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        }, "Updater-VerPull").start();
    }

    private void startHttpPullDownload(final String rawHost) {
        if (!downloading.compareAndSet(false, true)) return;
        ui.post(new Runnable() {
            @Override public void run() {
                refreshUiState();
                tvStatus.setText("状态：正在通过电脑 8097 跨网拉取 " + curTargetLabel() + " ...");
            }
        });
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection conn = null;
                java.io.FileOutputStream fos = null;
                java.io.InputStream inp = null;
                boolean ok = false;
                String errMsg = "";
                final File outFile = getApkFile();
                File actualOut = outFile;
                try {
                    String baseUrl = buildPullBaseUrl(rawHost);
                    if (baseUrl.length() == 0) return;
                    conn = (HttpURLConnection) new URL(baseUrl + "/ota_apk?target=" + curTargetKey()).openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(45000);
                    conn.setRequestProperty("Connection", "close");
                    int rc = conn.getResponseCode();
                    if (rc == 200) {
                        int total = conn.getContentLength();
                        inp = conn.getInputStream();
                        try {
                            fos = new java.io.FileOutputStream(outFile);
                        } catch (Throwable sdErr) {
                            actualOut = new File(getFilesDir(), outFile.getName());
                            fos = openFileOutput(actualOut.getName(), MODE_WORLD_READABLE);
                        }
                        byte[] buf = new byte[16384];
                        int done = 0;
                        long winStart = System.currentTimeMillis();
                        long winBytes = 0;
                        long lastUi = 0;
                        double bps = 0;
                        int r;
                        while ((r = inp.read(buf)) > 0) {
                            fos.write(buf, 0, r);
                            done += r;
                            winBytes += r;
                            long now = System.currentTimeMillis();
                            if (now - winStart >= 350L) {
                                bps = (winBytes * 1000.0) / (now - winStart);
                                winStart = now;
                                winBytes = 0;
                            }
                            if (now - lastUi >= 200L || (total > 0 && done >= total)) {
                                lastUi = now;
                                final int dS = done, tS = total;
                                final double bS = bps;
                                ui.post(new Runnable() { @Override public void run() { updateProgress(dS, tS, bS); } });
                            }
                        }
                        fos.flush();
                        ok = (actualOut.exists() && actualOut.length() > 8000L);
                        if (!ok) errMsg = "文件过小(" + actualOut.length() + "B)";
                    } else {
                        errMsg = "HTTP " + rc;
                    }
                } catch (Throwable t) {
                    errMsg = t.getClass().getSimpleName() + ": " + (t.getMessage() != null ? t.getMessage() : "");
                } finally {
                    try { if (inp != null) inp.close(); } catch (Throwable ignored) {}
                    try { if (fos != null) fos.close(); } catch (Throwable ignored) {}
                    if (conn != null) conn.disconnect();
                }
                downloading.set(false);
                final boolean finalOk = ok;
                final File finalApk = actualOut;
                final String finalErr = errMsg;
                ui.post(new Runnable() {
                    @Override public void run() {
                        refreshUiState();
                        if (finalOk) {
                            tvSpeedBig.setText("100% 完成");
                            tvStatus.setText("状态：下载完成，正在调起安装...");
                            progressBar.setProgress(1000);
                            installApk(finalApk);
                        } else {
                            tvStatus.setText("状态：拉取失败（" + finalErr + "）");
                        }
                    }
                });
            }
        }, "Updater-ApkPull").start();
    }

    private void sendOtaCheck(final boolean push) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Socket s = pcClient;
                    if (s == null || s.isClosed()) return;
                    int verCode = getLocalTargetCode();
                    String msg = "{\"type\":\"legacy_ota_check\",\"verCode\":" + verCode
                            + ",\"httpPort\":" + HTTP_PORT + ",\"push\":" + push + ",\"target\":\"" + curTargetKey() + "\"}\n";
                    OutputStream out = s.getOutputStream();
                    out.write(msg.getBytes("UTF-8"));
                    out.flush();
                } catch (Throwable ignored) {}
            }
        }, "Updater-Send").start();
    }

    private void handleHttpUpload(Socket sock) {
        try {
            sock.setSoTimeout(15000);
            BufferedInputStream bis = new BufferedInputStream(sock.getInputStream(), 16384);
            StringBuilder hdr = new StringBuilder();
            int prev = -1, cur;
            int contentLength = -1;
            while ((cur = bis.read()) != -1) {
                hdr.append((char) cur);
                int len = hdr.length();
                if (len >= 4 && hdr.charAt(len - 4) == '\r' && hdr.charAt(len - 3) == '\n'
                        && hdr.charAt(len - 2) == '\r' && hdr.charAt(len - 1) == '\n') {
                    break;
                }
                if (len > 8192) break;
            }
            String headerText = hdr.toString();
            for (String line : headerText.split("\r\n")) {
                if (line.toLowerCase(Locale.US).startsWith("content-length:")) {
                    try { contentLength = Integer.parseInt(line.substring(15).trim()); } catch (Throwable ignored) {}
                }
            }
            if (headerText.startsWith("POST /ota_upload") && contentLength > 0) {
                downloading.set(true);
                File outFile = getApkFile();
                FileOutputStream fos = new FileOutputStream(outFile);
                byte[] buf = new byte[16384];
                int total = 0;
                lastBytes = 0L;
                lastTickMs = System.currentTimeMillis();
                while (total < contentLength) {
                    int n = bis.read(buf, 0, Math.min(buf.length, contentLength - total));
                    if (n <= 0) break;
                    fos.write(buf, 0, n);
                    total += n;
                    final int doneNow = total;
                    final int totNow = contentLength;
                    long now = System.currentTimeMillis();
                    if (now - lastTickMs >= 180L || doneNow >= totNow) {
                        double dt = Math.max(0.05, (now - lastTickMs) / 1000.0);
                        final double bps = (doneNow - lastBytes) / dt;
                        lastBytes = doneNow;
                        lastTickMs = now;
                        ui.post(new Runnable() {
                            @Override public void run() {
                                updateProgress(doneNow, totNow, bps);
                            }
                        });
                    }
                }
                fos.flush();
                fos.close();

                String resp = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK";
                sock.getOutputStream().write(resp.getBytes("UTF-8"));
                sock.getOutputStream().flush();

                final boolean ok = (total == contentLength);
                final File finalApk = outFile;
                downloading.set(false);
                ui.post(new Runnable() {
                    @Override public void run() {
                        refreshUiState();
                        if (ok) {
                            tvSpeedBig.setText("100% 下载完成");
                            tvStatus.setText("正在调起系统安装器...");
                            installApk(finalApk);
                        } else {
                            tvStatus.setText("传输中断，请重试");
                        }
                    }
                });
            }
        } catch (Throwable ignored) {
            downloading.set(false);
            ui.post(new Runnable() { @Override public void run() { refreshUiState(); } });
        } finally {
            try { sock.close(); } catch (Throwable ignored) {}
        }
    }

    private void updateProgress(int done, int total, double bps) {
        if (bps >= 1024.0 * 1024.0) {
            tvSpeedBig.setText(String.format(Locale.US, "%.2f MB/s", bps / (1024.0 * 1024.0)));
        } else {
            tvSpeedBig.setText(String.format(Locale.US, "%.1f KB/s", bps / 1024.0));
        }
        int pct1000 = (total > 0) ? Math.min(1000, (int) ((done * 1000L) / total)) : 0;
        progressBar.setProgress(pct1000);
        tvSizeAndPct.setText(String.format(Locale.US, "%.2f / %.2f MB (%.1f%%)",
                done / (1024.0 * 1024.0), total / (1024.0 * 1024.0), pct1000 / 10.0));
        tvStatus.setText("局域网极速下载中...");
    }

    private void installApk(File apk) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, "调起安装失败: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private String getWifiIp() {
        try {
            WifiManager wm = (WifiManager) getSystemService(WIFI_SERVICE);
            if (wm != null) {
                WifiInfo wi = wm.getConnectionInfo();
                int ip = wi != null ? wi.getIpAddress() : 0;
                if (ip != 0) {
                    return (ip & 0xFF) + "." + ((ip >> 8) & 0xFF) + "." + ((ip >> 16) & 0xFF) + "." + ((ip >> 24) & 0xFF);
                }
            }
        } catch (Throwable ignored) {}
        return "0.0.0.0";
    }

    private LinearLayout makeCard() {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(11), dp(11), dp(11), dp(11));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(colCard());
        gd.setCornerRadius(dp(10));
        gd.setStroke(dp(1), colBorder());
        ll.setBackgroundDrawable(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        ll.setLayoutParams(lp);
        return ll;
    }

    private Button makeBtn(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        b.getPaint().setFakeBoldText(true);
        styleBtn(b, bg, fg);
        return b;
    }

    private void styleBtn(Button b, int bg, int fg) {
        b.setTextColor(fg);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(8));
        b.setBackgroundDrawable(gd);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
