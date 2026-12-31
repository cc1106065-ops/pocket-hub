package com.pockethub.wifiaudiotx;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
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
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * WiFiAudioTx v1.0.4:
 * - FxSound-style Console: 2 Editable Presets (TV / Movies), 5 Effects (0..10), 20-Band 0.1dB EQ + live red curve graph
 * - Real-time 1-second multi-device sync with RetroAudioRx (:18292/fx_state & /fx_set)
 * - Strict local speaker mute while casting + hardware volume keys control remote speaker
 * - Dual-engine zero-IP auto-discovery + Traffic Light (RED / YELLOW / GREEN)
 */
public final class TxMainActivity extends Activity {
    private static final int REQ_RECORD_AUDIO = 201;
    private static final int REQ_MEDIA_PROJ = 202;
    private static final String PREFS = "wifiaudio_tx_prefs";

    private static final int PRESET_COUNT = 2;
    private static final int FX_COUNT = 5;
    private static final int BAND_COUNT = 20;
    private static final int MIN_TENTHS = -120;
    private static final int MAX_TENTHS = 120;

    private static final String[] PRESET_NAMES = { "自定义1 (TV)", "自定义2 (Movies)" };
    private static final String[] FX_NAMES = { "清晰度", "环境", "环绕声", "动态增强", "低音增强" };
    private static final String[] BAND_LABELS = {
            "31Hz", "45Hz", "62Hz", "85Hz", "116Hz",
            "170Hz", "250Hz", "320Hz", "397Hz", "540Hz",
            "735Hz", "1.0k", "1.36k", "1.85k", "2.52k",
            "3.7k", "5.35k", "6.8k", "8.64k", "13.8k"
    };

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
    private final AtomicBoolean syncLoopAlive = new AtomicBoolean(false);
    private final ExecutorService netExec = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;

    private int qualityIdx = 1;
    private int bufIdx = 1;
    private String discoveredTarget = "";

    // Mirror of authoritative FxSound state on RetroAudioRx
    private volatile long localRev = 0L;
    private boolean fxEnabled = true;
    private int activePreset = 0;
    private final int[][] fxVals = {
            { 0, 0, 0, 0, 0 },
            { 0, 0, 1, 0, 0 }
    };
    private final int[][] eqTenths = {
            { -40, -40, -40, -40, -40, -35, -30, -25, -20, -5, 10, 15, 20, 25, 30, 30, 30, 30, 30, 20 },
            {   0,   0,   0,  20,  40,  35,  30,  15,   0,  0,  0,  0,  0,  0,  0,  5, 10, 15, 20, 10 }
    };

    private View lampRed, lampYellow, lampGreen;
    private TextView lblStatus, lblFound, lblSyncBadge, lblRemoteVol;
    private LinearLayout manualBox;
    private EditText edtIp;
    private SeekBar seekRemoteVol;
    private Button btnCast, btnMuteLock;
    private Button btnPreset0, btnPreset1, btnFxPower;
    private final TextView[] fxValLabels = new TextView[FX_COUNT];
    private final SeekBar[] fxSliders = new SeekBar[FX_COUNT];
    private final TextView[] eqValLabels = new TextView[BAND_COUNT];
    private final SeekBar[] eqSliders = new SeekBar[BAND_COUNT];
    private EqCurveView eqCurveView;
    private Button[] qBtns = new Button[4];
    private Button[] bBtns = new Button[3];
    private boolean updatingUi = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        qualityIdx = clamp(prefs.getInt("q_idx", 1), 0, QUALITY_RATES.length - 1);
        bufIdx = clamp(prefs.getInt("b_idx", 1), 0, BUF_MS.length - 1);
        discoveredTarget = prefs.getString("last_ip", "");
        AudioCastService.setMuteLocalSpeaker(prefs.getBoolean("mute_local", true));
        AudioCastService.setRemoteVolumePct(prefs.getInt("remote_vol", 85));

        buildUi();
        AudioCastService.setListener(new AudioCastService.CastListener() {
            @Override
            public void onCastStatus(final String status, final boolean active, final int lightState, final int remoteVolPct) {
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
                        updatingUi = true;
                        if (seekRemoteVol != null) seekRemoteVol.setProgress(remoteVolPct);
                        if (lblRemoteVol != null) lblRemoteVol.setText("远程音响音量：" + remoteVolPct + "%（投流时本机外放静音）");
                        updatingUi = false;
                    }
                });
            }
        });
        startAutoDiscovery();
        startFxSyncLoop();
    }

    @Override
    protected void onDestroy() {
        scanning.set(false);
        syncLoopAlive.set(false);
        AudioCastService.setListener(null);
        netExec.shutdownNow();
        super.onDestroy();
    }

    /** In foreground while casting, volume keys directly control remote speaker and never unmute phone. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (AudioCastService.isCasting()) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                AudioCastService.adjustRemoteVolume(5);
                prefs.edit().putInt("remote_vol", AudioCastService.getRemoteVolumePct()).apply();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                AudioCastService.adjustRemoteVolume(-5);
                prefs.edit().putInt("remote_vol", AudioCastService.getRemoteVolumePct()).apply();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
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

    /** FxSound-inspired crimson-pink live 20-band EQ curve canvas. */
    private final class EqCurveView extends View {
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        EqCurveView(Context ctx) {
            super(ctx);
            gridPaint.setColor(0xFF2D3748);
            gridPaint.setStrokeWidth(dp(1));
            linePaint.setColor(0xFFF43F5E);
            linePaint.setStrokeWidth(dp(2));
            dotPaint.setColor(0xFFFB7185);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            canvas.drawColor(0xFF111827);
            float padX = dp(10);
            float padY = dp(10);
            float midY = h / 2f;
            canvas.drawLine(padX, midY, w - padX, midY, gridPaint);

            float stepX = (w - 2 * padX) / (float) (BAND_COUNT - 1);
            float prevX = 0f, prevY = 0f;
            for (int i = 0; i < BAND_COUNT; i++) {
                float x = padX + i * stepX;
                float norm = eqTenths[activePreset][i] / 120.0f; // -1..+1
                float y = midY - norm * (h / 2f - padY);
                if (i > 0) canvas.drawLine(prevX, prevY, x, y, linePaint);
                canvas.drawCircle(x, y, dp(2.8f), dotPaint);
                prevX = x;
                prevY = y;
            }
        }
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0B1220);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(14), dp(12), dp(24));

        // 1. Header + Traffic Light
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("无线无损音响 · FxSound 发射端 v1.0.4");
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        title.getPaint().setFakeBoldText(true);
        topRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout tlBox = new LinearLayout(this);
        tlBox.setOrientation(LinearLayout.HORIZONTAL);
        tlBox.setGravity(Gravity.CENTER_VERTICAL);
        tlBox.setBackground(roundBg(0xFF1E293B, 14f));
        tlBox.setPadding(dp(7), dp(4), dp(7), dp(4));
        lampRed = new View(this);
        lampYellow = new View(this);
        lampGreen = new View(this);
        LinearLayout.LayoutParams lpLamp = new LinearLayout.LayoutParams(dp(13), dp(13));
        lpLamp.setMargins(dp(3), 0, dp(3), 0);
        tlBox.addView(lampRed, lpLamp);
        tlBox.addView(lampYellow, lpLamp);
        tlBox.addView(lampGreen, lpLamp);
        topRow.addView(tlBox);
        root.addView(topRow);

        lblStatus = new TextView(this);
        lblStatus.setText("未连接小破手机音响");
        lblStatus.setTextColor(0xFFF87171);
        lblStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        lblStatus.setPadding(0, dp(5), 0, dp(6));
        root.addView(lblStatus);

        // 2. Zero-IP Auto-Discovery bar
        LinearLayout discRow = new LinearLayout(this);
        discRow.setOrientation(LinearLayout.HORIZONTAL);
        discRow.setGravity(Gravity.CENTER_VERTICAL);
        discRow.setBackground(roundBg(0xFF131F33, 8f));
        discRow.setPadding(dp(10), dp(7), dp(10), dp(7));
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drLp.bottomMargin = dp(8);

        lblFound = new TextView(this);
        lblFound.setText("正在全自动搜索小破手机（无需输入IP）...");
        lblFound.setTextColor(0xFF38BDF8);
        lblFound.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        discRow.addView(lblFound, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnScan = new Button(this);
        btnScan.setText("重搜");
        btnScan.setTextColor(0xFFFFFFFF);
        btnScan.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        btnScan.setAllCaps(false);
        btnScan.setBackground(roundBg(0xFF0284C7, 6f));
        btnScan.setPadding(dp(8), 0, dp(8), 0);
        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startAutoDiscovery(); }
        });
        discRow.addView(btnScan, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));

        Button btnAdv = new Button(this);
        btnAdv.setText("手动");
        btnAdv.setTextColor(0xFFCBD5E1);
        btnAdv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        btnAdv.setAllCaps(false);
        btnAdv.setBackground(roundBg(0xFF334155, 6f));
        btnAdv.setPadding(dp(8), 0, dp(8), 0);
        btnAdv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                manualBox.setVisibility(manualBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            }
        });
        LinearLayout.LayoutParams advLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        advLp.leftMargin = dp(5);
        discRow.addView(btnAdv, advLp);
        root.addView(discRow, drLp);

        manualBox = new LinearLayout(this);
        manualBox.setOrientation(LinearLayout.HORIZONTAL);
        manualBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams mbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mbLp.bottomMargin = dp(8);
        edtIp = new EditText(this);
        edtIp.setHint("可选：手动填 IP 或 穿透域名:端口");
        edtIp.setHintTextColor(0xFF64748B);
        edtIp.setTextColor(0xFFF1F5F9);
        edtIp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        edtIp.setSingleLine(true);
        edtIp.setBackground(roundBg(0xFF1E293B, 8f));
        edtIp.setPadding(dp(10), dp(8), dp(10), dp(8));
        edtIp.setText(discoveredTarget);
        manualBox.addView(edtIp, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(manualBox, mbLp);

        // 3. Main Connect Button + Local Mute Lock + Remote Speaker Volume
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
        LinearLayout.LayoutParams castLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        castLp.bottomMargin = dp(8);
        root.addView(btnCast, castLp);

        btnMuteLock = new Button(this);
        btnMuteLock.setTextColor(0xFFFFFFFF);
        btnMuteLock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btnMuteLock.setAllCaps(false);
        btnMuteLock.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !AudioCastService.isMuteLocalSpeaker();
                AudioCastService.setMuteLocalSpeaker(next);
                prefs.edit().putBoolean("mute_local", next).apply();
                updateOptionStyles();
            }
        });
        LinearLayout.LayoutParams mlLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        mlLp.bottomMargin = dp(8);
        root.addView(btnMuteLock, mlLp);

        lblRemoteVol = new TextView(this);
        lblRemoteVol.setText("远程音响音量：" + AudioCastService.getRemoteVolumePct() + "%（投流时本机外放静音）");
        lblRemoteVol.setTextColor(0xFFE2E8F0);
        lblRemoteVol.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        root.addView(lblRemoteVol);

        seekRemoteVol = new SeekBar(this);
        seekRemoteVol.setMax(100);
        seekRemoteVol.setProgress(AudioCastService.getRemoteVolumePct());
        seekRemoteVol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (updatingUi || !fromUser) return;
                AudioCastService.setRemoteVolumePct(progress);
                prefs.edit().putInt("remote_vol", progress).apply();
                lblRemoteVol.setText("远程音响音量：" + progress + "%（投流时本机外放静音）");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        LinearLayout.LayoutParams rvLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rvLp.bottomMargin = dp(12);
        root.addView(seekRemoteVol, rvLp);

        // 4. FxSound 1:1 Control Card (Synced across all transmitters every 1s via RetroAudioRx)
        LinearLayout fxCard = new LinearLayout(this);
        fxCard.setOrientation(LinearLayout.VERTICAL);
        fxCard.setBackground(roundBg(0xFF141B2D, 10f));
        fxCard.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams fcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fcLp.bottomMargin = dp(14);

        LinearLayout fxHdr = new LinearLayout(this);
        fxHdr.setOrientation(LinearLayout.HORIZONTAL);
        fxHdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView fxTitle = new TextView(this);
        fxTitle.setText("FxSound 音效中心（多设备1秒实时同步）");
        fxTitle.setTextColor(0xFFFB7185);
        fxTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        fxTitle.getPaint().setFakeBoldText(true);
        fxHdr.addView(fxTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        lblSyncBadge = new TextView(this);
        lblSyncBadge.setText("待同步");
        lblSyncBadge.setTextColor(0xFF94A3B8);
        lblSyncBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        fxHdr.addView(lblSyncBadge);
        fxCard.addView(fxHdr);

        // Preset selector row: TV | Movies | Power | Reset
        LinearLayout pRow = new LinearLayout(this);
        pRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.setMargins(0, dp(8), 0, dp(8));

        btnPreset0 = makePresetBtn(PRESET_NAMES[0], 0);
        btnPreset1 = makePresetBtn(PRESET_NAMES[1], 1);
        btnFxPower = new Button(this);
        btnFxPower.setTextColor(0xFFFFFFFF);
        btnFxPower.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btnFxPower.setAllCaps(false);
        btnFxPower.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fxEnabled = !fxEnabled;
                refreshFxUi();
                pushFxChange("en", activePreset, 0, fxEnabled ? 1 : 0);
            }
        });

        Button btnFxReset = new Button(this);
        btnFxReset.setText("重置");
        btnFxReset.setTextColor(0xFFE2E8F0);
        btnFxReset.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btnFxReset.setAllCaps(false);
        btnFxReset.setBackground(roundBg(0xFF334155, 6f));
        btnFxReset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pushFxChange("reset", activePreset, 0, 0);
                Toast.makeText(TxMainActivity.this, "已恢复 " + PRESET_NAMES[activePreset] + " 默认值", Toast.LENGTH_SHORT).show();
            }
        });

        LinearLayout.LayoutParams p0Lp = new LinearLayout.LayoutParams(0, dp(34), 1.3f); p0Lp.rightMargin = dp(4);
        LinearLayout.LayoutParams p1Lp = new LinearLayout.LayoutParams(0, dp(34), 1.5f); p1Lp.rightMargin = dp(4);
        LinearLayout.LayoutParams pwLp = new LinearLayout.LayoutParams(0, dp(34), 0.9f); pwLp.rightMargin = dp(4);
        LinearLayout.LayoutParams rsLp = new LinearLayout.LayoutParams(0, dp(34), 0.8f);
        pRow.addView(btnPreset0, p0Lp);
        pRow.addView(btnPreset1, p1Lp);
        pRow.addView(btnFxPower, pwLp);
        pRow.addView(btnFxReset, rsLp);
        fxCard.addView(pRow, prLp);

        // 5 FxSound Effect sliders (0..10)
        for (int f = 0; f < FX_COUNT; f++) {
            final int fIdx = f;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(2), 0, dp(2));

            TextView lbl = new TextView(this);
            lbl.setText(FX_NAMES[f]);
            lbl.setTextColor(0xFFE2E8F0);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            row.addView(lbl, new LinearLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView valLbl = new TextView(this);
            valLbl.setTextColor(0xFFFB7185);
            valLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            fxValLabels[f] = valLbl;
            row.addView(valLbl, new LinearLayout.LayoutParams(dp(26), ViewGroup.LayoutParams.WRAP_CONTENT));

            SeekBar sb = new SeekBar(this);
            sb.setMax(10);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (updatingUi || !fromUser) return;
                    fxVals[activePreset][fIdx] = progress;
                    fxValLabels[fIdx].setText(String.valueOf(progress));
                    pushFxChange("fx", activePreset, fIdx, progress);
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
            fxSliders[f] = sb;
            row.addView(sb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            fxCard.addView(row);
        }

        // Live 20-Band FxSound Curve View
        eqCurveView = new EqCurveView(this);
        LinearLayout.LayoutParams cvLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(88));
        cvLp.setMargins(0, dp(8), 0, dp(8));
        fxCard.addView(eqCurveView, cvLp);

        // 20-Band 0.1dB fine-tune sliders with -0.1 / +0.1 buttons
        for (int b = 0; b < BAND_COUNT; b++) {
            final int bIdx = b;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(1.5f), 0, dp(1.5f));

            TextView lblF = new TextView(this);
            lblF.setText(BAND_LABELS[b]);
            lblF.setTextColor(0xFFCBD5E1);
            lblF.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            row.addView(lblF, new LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView lblV = new TextView(this);
            lblV.setTextColor(0xFFFB7185);
            lblV.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            eqValLabels[b] = lblV;
            row.addView(lblV, new LinearLayout.LayoutParams(dp(50), ViewGroup.LayoutParams.WRAP_CONTENT));

            Button bMin = new Button(this);
            bMin.setText("-");
            bMin.setTextColor(0xFFFFFFFF);
            bMin.setBackground(roundBg(0xFF334155, 5f));
            bMin.setPadding(0, 0, 0, 0);
            bMin.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    int nv = clamp(eqTenths[activePreset][bIdx] - 1, MIN_TENTHS, MAX_TENTHS);
                    eqTenths[activePreset][bIdx] = nv;
                    refreshFxUi();
                    pushFxChange("eq", activePreset, bIdx, nv);
                }
            });
            row.addView(bMin, new LinearLayout.LayoutParams(dp(28), dp(26)));

            SeekBar sb = new SeekBar(this);
            sb.setMax(MAX_TENTHS - MIN_TENTHS);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (updatingUi || !fromUser) return;
                    int tenths = progress + MIN_TENTHS;
                    eqTenths[activePreset][bIdx] = tenths;
                    eqValLabels[bIdx].setText(formatDb(tenths));
                    if (eqCurveView != null) eqCurveView.invalidate();
                    pushFxChange("eq", activePreset, bIdx, tenths);
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
            eqSliders[b] = sb;
            row.addView(sb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button bPls = new Button(this);
            bPls.setText("+");
            bPls.setTextColor(0xFFFFFFFF);
            bPls.setBackground(roundBg(0xFF334155, 5f));
            bPls.setPadding(0, 0, 0, 0);
            bPls.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    int nv = clamp(eqTenths[activePreset][bIdx] + 1, MIN_TENTHS, MAX_TENTHS);
                    eqTenths[activePreset][bIdx] = nv;
                    refreshFxUi();
                    pushFxChange("eq", activePreset, bIdx, nv);
                }
            });
            row.addView(bPls, new LinearLayout.LayoutParams(dp(28), dp(26)));

            fxCard.addView(row);
        }
        root.addView(fxCard, fcLp);

        // 5. Sound Quality & Buffer settings
        TextView qHeader = new TextView(this);
        qHeader.setText("音质模式（无压缩 Linear PCM 原装直出）");
        qHeader.setTextColor(0xFFE2E8F0);
        qHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        qHeader.getPaint().setFakeBoldText(true);
        qHeader.setPadding(0, 0, 0, dp(6));
        root.addView(qHeader);

        for (int i = 0; i < QUALITY_NAMES.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(QUALITY_NAMES[i]);
            b.setTextColor(0xFFFFFFFF);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            b.setAllCaps(false);
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            b.setPadding(dp(12), 0, dp(12), 0);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    qualityIdx = idx;
                    prefs.edit().putInt("q_idx", idx).apply();
                    updateOptionStyles();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
            lp.bottomMargin = dp(5);
            qBtns[i] = b;
            root.addView(b, lp);
        }

        LinearLayout bRow = new LinearLayout(this);
        bRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < BUF_NAMES.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(BUF_NAMES[i]);
            b.setTextColor(0xFFFFFFFF);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            b.setAllCaps(false);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    bufIdx = idx;
                    prefs.edit().putInt("b_idx", idx).apply();
                    updateOptionStyles();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), 1f);
            if (i < BUF_NAMES.length - 1) lp.rightMargin = dp(5);
            bBtns[i] = b;
            bRow.addView(b, lp);
        }
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(4);
        root.addView(bRow, brLp);

        scroll.addView(root);
        setContentView(scroll);
        updateOptionStyles();
        refreshFxUi();
        updateTrafficLight(AudioCastService.LIGHT_RED);
    }

    private Button makePresetBtn(String name, final int presetIdx) {
        Button b = new Button(this);
        b.setText(name);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        b.setAllCaps(false);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                activePreset = presetIdx;
                refreshFxUi();
                pushFxChange("preset", presetIdx, 0, presetIdx);
            }
        });
        return b;
    }

    private void updateOptionStyles() {
        for (int i = 0; i < qBtns.length; i++) {
            qBtns[i].setBackground(roundBg(i == qualityIdx ? 0xFF0284C7 : 0xFF1E293B, 8f));
        }
        for (int i = 0; i < bBtns.length; i++) {
            bBtns[i].setBackground(roundBg(i == bufIdx ? 0xFF0F766E : 0xFF1E293B, 8f));
        }
        if (btnMuteLock != null) {
            boolean m = AudioCastService.isMuteLocalSpeaker();
            String rTag = AudioCastService.isRootAvailable() ? " · Root已就绪" : " · 免Root可用";
            btnMuteLock.setText(m ? ("投流时本机外放强静音：已开启（音量键控音响" + rTag + "）")
                    : "投流时本机外放强静音：已关闭（双端同时出声）");
            btnMuteLock.setBackground(roundBg(m ? 0xFF0F766E : 0xFF334155, 8f));
        }
    }

    private void refreshFxUi() {
        updatingUi = true;
        if (btnPreset0 != null) btnPreset0.setBackground(roundBg(activePreset == 0 ? 0xFFE11D48 : 0xFF1E293B, 6f));
        if (btnPreset1 != null) btnPreset1.setBackground(roundBg(activePreset == 1 ? 0xFFE11D48 : 0xFF1E293B, 6f));
        if (btnFxPower != null) {
            btnFxPower.setText(fxEnabled ? "音效:开" : "音效:关");
            btnFxPower.setBackground(roundBg(fxEnabled ? 0xFF059669 : 0xFF475569, 6f));
        }
        for (int f = 0; f < FX_COUNT; f++) {
            int v = fxVals[activePreset][f];
            if (fxValLabels[f] != null) fxValLabels[f].setText(String.valueOf(v));
            if (fxSliders[f] != null) fxSliders[f].setProgress(v);
        }
        for (int b = 0; b < BAND_COUNT; b++) {
            int t = eqTenths[activePreset][b];
            if (eqValLabels[b] != null) eqValLabels[b].setText(formatDb(t));
            if (eqSliders[b] != null) eqSliders[b].setProgress(t - MIN_TENTHS);
        }
        if (eqCurveView != null) eqCurveView.invalidate();
        updatingUi = false;
    }

    /** 1-second real-time sync loop pulling authoritative FxSound state from RetroAudioRx. */
    private void startFxSyncLoop() {
        syncLoopAlive.set(true);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (syncLoopAlive.get()) {
                    try {
                        String host = getTargetHostOnly();
                        if (host.length() > 0) {
                            String resp = httpGetText(host, 18292, "/fx_state", 900);
                            if (resp != null && resp.startsWith("FXSTATE|")) {
                                applySyncPayload(resp);
                            }
                        }
                    } catch (Throwable ignored) {}
                    try { Thread.sleep(1000L); } catch (InterruptedException ignored) { break; }
                }
            }
        }, "FxSyncPoller");
        t.start();
    }

    private void pushFxChange(final String type, final int preset, final int idx, final int val) {
        netExec.submit(new Runnable() {
            @Override
            public void run() {
                String host = getTargetHostOnly();
                if (host.length() == 0) return;
                String path = "/fx_set?t=" + type + "&p=" + preset + "&i=" + idx + "&v=" + val;
                String resp = httpGetText(host, 18292, path, 1200);
                if (resp != null && resp.startsWith("FXSTATE|")) {
                    applySyncPayload(resp);
                }
            }
        });
    }

    private void applySyncPayload(String payload) {
        try {
            // Format: FXSTATE|rev|enabled|activePreset|fx0...|eq0...|fx1...|eq1...
            String[] parts = payload.trim().split("\\|");
            if (parts.length < 8) return;
            final long rev = Long.parseLong(parts[1]);
            if (rev == localRev) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (lblSyncBadge != null) {
                            lblSyncBadge.setText("已同步 v" + rev);
                            lblSyncBadge.setTextColor(0xFF34D399);
                        }
                    }
                });
                return;
            }
            final boolean en = "1".equals(parts[2]);
            final int ap = clamp(Integer.parseInt(parts[3]), 0, PRESET_COUNT - 1);
            final int[][] newFx = new int[PRESET_COUNT][FX_COUNT];
            final int[][] newEq = new int[PRESET_COUNT][BAND_COUNT];
            for (int p = 0; p < PRESET_COUNT; p++) {
                String[] fs = parts[4 + p * 2].split(",");
                String[] es = parts[5 + p * 2].split(",");
                for (int f = 0; f < FX_COUNT && f < fs.length; f++) newFx[p][f] = clamp(Integer.parseInt(fs[f]), 0, 10);
                for (int b = 0; b < BAND_COUNT && b < es.length; b++) newEq[p][b] = clamp(Integer.parseInt(es[b]), MIN_TENTHS, MAX_TENTHS);
            }
            localRev = rev;
            ui.post(new Runnable() {
                @Override
                public void run() {
                    fxEnabled = en;
                    activePreset = ap;
                    for (int p = 0; p < PRESET_COUNT; p++) {
                        System.arraycopy(newFx[p], 0, fxVals[p], 0, FX_COUNT);
                        System.arraycopy(newEq[p], 0, eqTenths[p], 0, BAND_COUNT);
                    }
                    refreshFxUi();
                    if (lblSyncBadge != null) {
                        lblSyncBadge.setText("已同步 v" + rev);
                        lblSyncBadge.setTextColor(0xFF34D399);
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private String getTargetHostOnly() {
        String raw = edtIp != null && edtIp.getText() != null ? edtIp.getText().toString().trim() : "";
        if (raw.length() == 0) raw = discoveredTarget;
        if (raw == null) return "";
        raw = raw.trim();
        int c = raw.indexOf(':');
        if (c > 0) raw = raw.substring(0, c).trim();
        return raw;
    }

    private String httpGetText(String ip, int port, String path, int timeoutMs) {
        Socket s = null;
        try {
            s = new Socket(Proxy.NO_PROXY);
            s.connect(new InetSocketAddress(ip, port), timeoutMs);
            s.setSoTimeout(timeoutMs);
            String req = "GET " + path + " HTTP/1.0\r\nHost: " + ip + "\r\n\r\n";
            s.getOutputStream().write(req.getBytes("UTF-8"));
            s.getOutputStream().flush();
            BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
            String line;
            boolean body = false;
            StringBuilder sb = new StringBuilder();
            while ((line = br.readLine()) != null) {
                if (!body) {
                    if (line.length() == 0) body = true;
                } else {
                    sb.append(line);
                }
            }
            return sb.toString().trim();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (s != null) { try { s.close(); } catch (Throwable ignored) {} }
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
        // Immediately pull latest FxSound presets upon discovery
        netExec.submit(new Runnable() {
            @Override public void run() {
                String resp = httpGetText(ip, 18292, "/fx_state", 1200);
                if (resp != null && resp.startsWith("FXSTATE|")) applySyncPayload(resp);
            }
        });
    }

    private void startAutoDiscovery() {
        scanning.set(false);
        lblFound.setText("正在全自动搜索小破手机（无需输入IP）...");
        lblFound.setTextColor(0xFF38BDF8);
        scanning.set(true);

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String saved = prefs.getString("last_ip", "").trim();
                if (saved.length() > 0 && saved.indexOf(':') < 0) {
                    String model = probeTcpPing(saved, 450);
                    if (model != null) {
                        onReceiverFound(saved, model);
                        return;
                    }
                }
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
                                @Override public void run() {
                                    if (!scanning.get()) return;
                                    String model = probeTcpPing(candidate, 350);
                                    if (model != null && scanning.get()) onReceiverFound(candidate, model);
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
                        @Override public void run() {
                            if (discoveredTarget.length() > 0) {
                                lblFound.setText("使用上次设备：" + discoveredTarget + "（点「重搜」可刷新）");
                            } else {
                                lblFound.setText("暂未搜到小破手机，请确认同网络或点「手动」");
                            }
                            lblFound.setTextColor(0xFFFBBF24);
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
        String resp = httpGetText(ip, 18292, "/ping", timeoutMs);
        if (resp != null && resp.startsWith("RETRO_AUDIO_RX|")) {
            String[] parts = resp.split("\\|");
            return parts.length >= 4 ? parts[3] : "小破手机";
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
        if (mpm != null) startActivityForResult(mpm.createScreenCaptureIntent(), REQ_MEDIA_PROJ);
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
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
                else startService(svc);
            } else {
                Toast.makeText(this, "已取消音频共享授权", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private static String formatDb(int tenths) {
        int abs = Math.abs(tenths);
        String sign = tenths > 0 ? "+" : (tenths < 0 ? "-" : " ");
        return sign + (abs / 10) + "." + (abs % 10) + "dB";
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }
}
