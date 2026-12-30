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
import android.widget.TextView;
import android.widget.Toast;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.concurrent.atomic.AtomicBoolean;

public final class TxMainActivity extends Activity {
    private static final int REQ_RECORD_AUDIO = 201;
    private static final int REQ_MEDIA_PROJ = 202;
    private static final String PREFS = "wifiaudio_tx_prefs";

    // 4 档可选音质模式（全部为无压缩 Linear PCM，原装音质直出）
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

    private int qualityIdx = 1; // 默认 CD 无损 44.1kHz 立体声
    private int bufIdx = 1;     // 默认 120ms 均衡缓冲

    private TextView lblStatus;
    private TextView lblFound;
    private EditText edtIp;
    private Button[] qBtns = new Button[4];
    private Button[] bBtns = new Button[3];
    private Button btnCast;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        qualityIdx = prefs.getInt("q_idx", 1);
        if (qualityIdx < 0 || qualityIdx >= QUALITY_RATES.length) qualityIdx = 1;
        bufIdx = prefs.getInt("b_idx", 1);
        if (bufIdx < 0 || bufIdx >= BUF_MS.length) bufIdx = 1;

        buildUi();
        AudioCastService.setListener(new AudioCastService.CastListener() {
            @Override
            public void onCastStatus(final String status, final boolean active) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        lblStatus.setText(status);
                        lblStatus.setTextColor(active ? 0xFF34D399 : 0xFF94A3B8);
                        btnCast.setText(active ? "断开小破手机音响" : "一键连接并投放音频");
                        btnCast.setBackground(roundBg(active ? 0xFFDC2626 : 0xFF059669, 10f));
                    }
                });
            }
        });
        startDiscoveryScan();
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

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B1220);
        root.setPadding(dp(14), dp(16), dp(14), dp(16));

        TextView title = new TextView(this);
        title.setText("无线无损音响 · 主力机发射端 v1.0.0");
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        title.getPaint().setFakeBoldText(true);
        root.addView(title);

        lblStatus = new TextView(this);
        lblStatus.setText("未连接小破手机音响");
        lblStatus.setTextColor(0xFF94A3B8);
        lblStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        lblStatus.setPadding(0, dp(6), 0, dp(12));
        root.addView(lblStatus);

        // Auto-discovery + IP row
        lblFound = new TextView(this);
        lblFound.setText("正在局域网自动搜索小破手机接收端...");
        lblFound.setTextColor(0xFF38BDF8);
        lblFound.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        root.addView(lblFound);

        LinearLayout ipRow = new LinearLayout(this);
        ipRow.setOrientation(LinearLayout.HORIZONTAL);
        ipRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams irLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        irLp.setMargins(0, dp(6), 0, dp(14));

        edtIp = new EditText(this);
        edtIp.setHint("小破手机 IP（自动填入或手动输入）");
        edtIp.setHintTextColor(0xFF64748B);
        edtIp.setTextColor(0xFFF1F5F9);
        edtIp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        edtIp.setSingleLine(true);
        edtIp.setBackground(roundBg(0xFF1E293B, 8f));
        edtIp.setPadding(dp(12), dp(10), dp(12), dp(10));
        edtIp.setText(prefs.getString("last_ip", ""));
        ipRow.addView(edtIp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnScan = new Button(this);
        btnScan.setText("重新搜索");
        btnScan.setTextColor(0xFFFFFFFF);
        btnScan.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btnScan.setAllCaps(false);
        btnScan.setBackground(roundBg(0xFF0284C7, 8f));
        btnScan.setPadding(dp(12), 0, dp(12), 0);
        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startDiscoveryScan(); }
        });
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        scLp.leftMargin = dp(8);
        ipRow.addView(btnScan, scLp);
        root.addView(ipRow, irLp);

        // Sound quality selector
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

        // Latency / buffer selector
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
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.bottomMargin = dp(18);
        root.addView(bRow, brLp);

        // Main connect/disconnect button
        btnCast = new Button(this);
        btnCast.setText("一键连接并投放音频");
        btnCast.setTextColor(0xFFFFFFFF);
        btnCast.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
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
        root.addView(btnCast, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        TextView tip = new TextView(this);
        tip.setText("说明：首次点击会弹出系统「立即开始」音频共享授权，同意后即可投放任意音乐播放器（FLAC/网易云/QQ音乐/B站等）的声音到小破手机 3.5mm 音响，息屏也可持续播放。");
        tip.setTextColor(0xFF64748B);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tip.setPadding(0, dp(14), 0, 0);
        root.addView(tip);

        setContentView(root);
        updateOptionStyles();
    }

    private void updateOptionStyles() {
        for (int i = 0; i < qBtns.length; i++) {
            qBtns[i].setBackground(roundBg(i == qualityIdx ? 0xFF0284C7 : 0xFF1E293B, 8f));
        }
        for (int i = 0; i < bBtns.length; i++) {
            bBtns[i].setBackground(roundBg(i == bufIdx ? 0xFF0F766E : 0xFF1E293B, 8f));
        }
    }

    private void startDiscoveryScan() {
        scanning.set(false);
        lblFound.setText("正在局域网搜索小破手机接收端...");
        scanning.set(true);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                DatagramSocket ds = null;
                try {
                    ds = new DatagramSocket();
                    ds.setBroadcast(true);
                    ds.setSoTimeout(1200);
                    byte[] ask = "WHOIS_RETRO_AUDIO".getBytes("UTF-8");
                    byte[] buf = new byte[256];
                    for (int attempt = 0; attempt < 5 && scanning.get(); attempt++) {
                        try {
                            DatagramPacket p = new DatagramPacket(ask, ask.length, InetAddress.getByName("255.255.255.255"), 18290);
                            ds.send(p);
                            DatagramPacket rx = new DatagramPacket(buf, buf.length);
                            ds.receive(rx);
                            String s = new String(rx.getData(), 0, rx.getLength(), "UTF-8").trim();
                            if (s.startsWith("RETRO_AUDIO_RX|")) {
                                final String[] parts = s.split("\\|");
                                if (parts.length >= 2) {
                                    final String ip = parts[1];
                                    final String model = parts.length >= 4 ? parts[3] : "小破手机";
                                    ui.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            edtIp.setText(ip);
                                            prefs.edit().putString("last_ip", ip).apply();
                                            lblFound.setText("已自动发现接收端：" + model + " (" + ip + ")");
                                            lblFound.setTextColor(0xFF34D399);
                                        }
                                    });
                                    scanning.set(false);
                                    return;
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (edtIp.getText().toString().trim().length() == 0) {
                                lblFound.setText("未自动搜到，请确认小破手机已打开接收端并连在同一 Wi-Fi，或手动填 IP");
                                lblFound.setTextColor(0xFFFBBF24);
                            }
                        }
                    });
                } catch (Throwable ignored) {
                } finally {
                    if (ds != null) {
                        try { ds.close(); } catch (Throwable ignored) {}
                    }
                }
            }
        });
        t.start();
    }

    private void beginCastFlow() {
        String ip = edtIp.getText() == null ? "" : edtIp.getText().toString().trim();
        if (ip.length() == 0) {
            Toast.makeText(this, "请先搜索或输入小破手机 IP", Toast.LENGTH_SHORT).show();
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
                Intent svc = new Intent(this, AudioCastService.class);
                svc.putExtra(AudioCastService.EXTRA_RESULT_CODE, resultCode);
                svc.putExtra(AudioCastService.EXTRA_RESULT_DATA, data);
                svc.putExtra(AudioCastService.EXTRA_TARGET_IP, edtIp.getText().toString().trim());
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
