package com.retroclock.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

public final class SunflowerCanvasView extends LinearLayout implements PcRemoteHub.FrameListener, PcRemoteHub.WinListListener {
    public interface OrientationCallback {
        void onToggleOrientation();
    }

    private static final String PREFS = "retro_sunflower_prefs";
    private static final String[] BITRATE_LABELS = { "极省 (Q22)", "省流 (Q34)", "均衡 (Q50)", "高清 (Q68)", "原画 (Q84)" };
    private static final int[] BITRATE_Q = { 22, 34, 50, 68, 84 };
    private static final String[] QUALITY_MODES = { "1080p", "720p", "480p", "360p", "240p" };
    private static final String[] QUALITY_LABELS = { "1080P (超清)", "720P (高清)", "480P (均衡)", "360P (省流)", "240P (极省)" };
    private static final int[] FPS_VALS = { 12, 15, 24, 30, 60 };
    private static final String[] FPS_LABELS = { "12帧 (极省)", "15帧 (均衡)", "24帧", "30帧", "60帧" };

    private final Context ctx;
    private final SharedPreferences prefs;
    private final PcRemoteHub hub;
    private final OrientationCallback orientationCallback;
    private final ScreenCanvas screenCanvas;
    private final TextView lblStatus;
    private final TextView lblPower;
    private final Button btnWindow;
    private final Button btnSettings;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private boolean directTouchMode = false; // 默认指针模式：单指滑光标，双指滑屏+缩放
    private boolean dataSaverMode;
    private boolean autoWanDataSaver;
    private int bitrateTier;
    private String qualityMode;
    private int targetFps;
    private boolean streamingWanted = false;
    private boolean foregroundActive = true;
    private String monitoredHwnd = "0";
    private String monitoredTitle = "";
    private long enteredStreamAtMs = 0L;
    private int lastFps = 0;
    private int lastFrameW = 0;
    private String lastPowerText = "功耗检测中...";
    private int lastPowerColor = 0xFF94A3B8;

    // 专业屏幕色彩调节（全部以 100% 为基准，支持 80%~120%，即上下各 20 档）
    private int redPct;      // R 红：80~120
    private int greenPct;    // G 绿：80~120
    private int bluePct;     // B 蓝：80~120
    private int whitePct;    // 白色阶：80~120
    private int grayPct;     // 灰色阶：80~120

    private final Runnable stallWatchdog = new Runnable() {
        @Override
        public void run() {
            if (!streamingWanted || !foregroundActive) return;
            updateStatusBar();
            if (hub.isConnected()) {
                long now = System.currentTimeMillis();
                long last = hub.getLastStreamFrameAtMs();
                boolean never = (last == 0L && (now - enteredStreamAtMs) > 2600L);
                boolean stalled = (last > 0L && (now - last) > 3200L);
                if (never || stalled) {
                    enteredStreamAtMs = now;
                    hub.forceRestartStreamServer();
                    pushEffectiveStreamCmd(true);
                }
            }
            uiHandler.postDelayed(this, 1000L);
        }
    };

    public SunflowerCanvasView(Context context, final PcRemoteHub hub, OrientationCallback orientationCb) {
        super(context);
        this.ctx = context;
        this.prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.hub = hub;
        this.orientationCallback = orientationCb;

        // 默认不偷偷降画质，避免用户选了 1080P 原画却被省流压成 480P 糊图
        this.dataSaverMode = prefs.getBoolean("sf_data_saver_v2", false);
        this.autoWanDataSaver = prefs.getBoolean("sf_auto_wan_saver_v2", false);
        this.bitrateTier = prefs.getInt("sf_bitrate_tier", 3);
        if (this.bitrateTier < 0 || this.bitrateTier >= BITRATE_Q.length) this.bitrateTier = 3;
        this.qualityMode = prefs.getString("sf_quality_mode", "720p");
        this.targetFps = prefs.getInt("sf_target_fps", 24);
        this.directTouchMode = prefs.getBoolean("sf_direct_touch", false);

        // 默认全部 100%（不启用软件 ColorMatrix 滤镜），单核老机直出零卡顿；需要调色时可在设置内调 80%~120%
        this.redPct = clamp80to120(prefs.getInt("sf_r_v3", 100));
        this.greenPct = clamp80to120(prefs.getInt("sf_g_v3", 100));
        this.bluePct = clamp80to120(prefs.getInt("sf_b_v3", 100));
        this.whitePct = clamp80to120(prefs.getInt("sf_white_v3", 100));
        this.grayPct = clamp80to120(prefs.getInt("sf_gray_v3", 100));

        setOrientation(VERTICAL);
        setBackgroundColor(0xFF000000);

        screenCanvas = new ScreenCanvas(context, hub, new ZoomListener() {
            @Override
            public void onZoomChanged(float scale) {
                updateStatusBar();
            }
        });
        screenCanvas.setDirectTouchMode(directTouchMode);
        screenCanvas.applyColorTuning(redPct, greenPct, bluePct, whitePct, grayPct);
        addView(screenCanvas, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        // 精简底栏：左侧两行实时信息（线路/延迟/帧率/网速 + 功耗/预计剩余时间），右侧仅留「切窗口/单窗」与「设置」
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFF0B1220);
        bar.setPadding(5, 2, 5, 2);

        LinearLayout infoCol = new LinearLayout(context);
        infoCol.setOrientation(VERTICAL);

        lblStatus = new TextView(context);
        lblStatus.setText("○ 直连 · --ms · 0fps · 0KB/s");
        lblStatus.setTextColor(0xFF34D399);
        lblStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f);
        lblStatus.setSingleLine(true);
        lblStatus.setEllipsize(TextUtils.TruncateAt.END);
        infoCol.addView(lblStatus, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        lblPower = new TextView(context);
        lblPower.setText(lastPowerText);
        lblPower.setTextColor(lastPowerColor);
        lblPower.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.2f);
        lblPower.setSingleLine(true);
        lblPower.setEllipsize(TextUtils.TruncateAt.END);
        infoCol.addView(lblPower, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LayoutParams infoLp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        infoLp.setMargins(2, 0, 4, 0);
        bar.addView(infoCol, infoLp);

        btnWindow = makeCompactBtn(context, "切窗口", 0xFF0F766E);
        btnWindow.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                requestWindowPicker();
            }
        });
        LayoutParams winLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        winLp.setMargins(0, 0, 4, 0);
        bar.addView(btnWindow, winLp);

        btnSettings = makeCompactBtn(context, "设置", 0xFF0284C7);
        btnSettings.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                showSettingsDialog();
            }
        });
        bar.addView(btnSettings, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        addView(bar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private static int clamp80to120(int v) {
        if (v < 80) return 80;
        if (v > 120) return 120;
        return v;
    }

    private Button makeCompactBtn(Context c, String text, int bg) {
        Button b = new Button(c);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        b.setBackgroundColor(bg);
        b.setPadding(8, 5, 8, 5);
        b.setMinimumHeight(0);
        b.setMinHeight(0);
        b.setMinimumWidth(0);
        b.setMinWidth(0);
        return b;
    }

    public void updateLivePower(final LiveBatteryPower.Snapshot snap) {
        if (snap == null) return;
        lastPowerText = "功耗 " + snap.mediaText;
        lastPowerColor = snap.color;
        if (lblPower != null) {
            uiHandler.post(new Runnable() {
                @Override
                public void run() {
                    lblPower.setText(lastPowerText);
                    lblPower.setTextColor(lastPowerColor);
                }
            });
        }
    }

    private void updateWindowBtnStyle() {
        if (btnWindow == null) return;
        boolean single = !"0".equals(monitoredHwnd);
        btnWindow.setText(single ? "单窗" : "切窗口");
        btnWindow.setBackgroundColor(single ? 0xFFD97706 : 0xFF0F766E);
    }

    private void updateStatusBar() {
        if (lblStatus == null) return;
        boolean conn = hub.isConnected();
        String route = "WAN".equals(hub.getActiveRouteMode()) ? "数据" : "直连";
        long rtt = hub.getEffectiveRttMs();
        String rttStr = (!conn || rtt < 0L) ? "--ms" : (rtt + "ms");
        int kbps = hub.getStreamKbps();
        String speedStr = (kbps >= 1024)
                ? String.format(Locale.US, "%.2fMB/s", kbps / 1024f)
                : (kbps + "KB/s");
        String zoomStr = screenCanvas.getZoomScale() > 1.05f
                ? String.format(Locale.US, " · %.1fx", screenCanvas.getZoomScale())
                : "";
        String roiStr = screenCanvas.isRoiActive() ? " · 局部省流" : "";
        String resStr = lastFrameW > 0 ? (" · " + lastFrameW + "w") : "";
        lblStatus.setText((conn ? "● " : "○ ") + route + " · " + rttStr + " · " + lastFps + "fps · " + speedStr + resStr + zoomStr + roiStr);
        if (!conn) {
            lblStatus.setTextColor(0xFFEF4444);
        } else if (rtt >= 0L && rtt <= 40L) {
            lblStatus.setTextColor(0xFF34D399);
        } else if (rtt <= 100L) {
            lblStatus.setTextColor(0xFFFBBF24);
        } else {
            lblStatus.setTextColor(0xFFF87171);
        }
    }

    private boolean isLowDataEffective() {
        return dataSaverMode || (autoWanDataSaver && "WAN".equals(hub.getActiveRouteMode()));
    }

    private void pushEffectiveStreamCmd(boolean active) {
        boolean low = isLowDataEffective();
        String effMode = qualityMode;
        if (low && ("1080p".equals(effMode) || "720p".equals(effMode))) effMode = "480p";
        int effFps = (low && targetFps > 15) ? 15 : targetFps;
        int tierQ = BITRATE_Q[bitrateTier];
        int effQ = low ? Math.min(tierQ, 34) : tierQ;
        hub.sendStreamCmd(active, effMode, effFps, effQ);
    }

    private final Runnable enterSafetyResend = new Runnable() {
        @Override
        public void run() {
            if (streamingWanted && foregroundActive && hub.isConnected() && hub.getLastStreamFrameAtMs() == 0L) {
                pushEffectiveStreamCmd(true);
                if (!"0".equals(monitoredHwnd)) {
                    hub.sendStreamWin(monitoredHwnd);
                }
            }
        }
    };

    public void startStreaming() {
        streamingWanted = true;
        foregroundActive = true;
        enteredStreamAtMs = System.currentTimeMillis();
        hub.setFrameListener(this);
        hub.setWinListListener(this);
        hub.forceRestartStreamServer();
        pushEffectiveStreamCmd(true);
        if (!"0".equals(monitoredHwnd)) {
            hub.sendStreamWin(monitoredHwnd);
        }
        updateWindowBtnStyle();
        updateStatusBar();
        uiHandler.removeCallbacks(enterSafetyResend);
        uiHandler.postDelayed(enterSafetyResend, 450L);
        uiHandler.removeCallbacks(stallWatchdog);
        uiHandler.postDelayed(stallWatchdog, 1000L);
    }

    public void stopStreaming() {
        streamingWanted = false;
        screenCanvas.cancelRoiSaver();
        uiHandler.removeCallbacks(enterSafetyResend);
        uiHandler.removeCallbacks(stallWatchdog);
        hub.sendStreamCmd(false, qualityMode, targetFps, BITRATE_Q[bitrateTier]);
        hub.kickStreamReconnect();
        hub.setFrameListener(null);
        hub.setWinListListener(null);
        clearPendingFrame();
        screenCanvas.clearFrame();
    }

    public void pauseForBackground() {
        foregroundActive = false;
        clearPendingFrame();
        screenCanvas.cancelRoiSaver();
        uiHandler.removeCallbacks(enterSafetyResend);
        uiHandler.removeCallbacks(stallWatchdog);
        if (streamingWanted) {
            hub.sendStreamCmd(false, qualityMode, targetFps, BITRATE_Q[bitrateTier]);
            hub.kickStreamReconnect();
        }
    }

    public void resumeFromBackground() {
        foregroundActive = true;
        if (streamingWanted) {
            enteredStreamAtMs = System.currentTimeMillis();
            hub.setFrameListener(this);
            hub.setWinListListener(this);
            hub.forceRestartStreamServer();
            pushEffectiveStreamCmd(true);
            if (!"0".equals(monitoredHwnd)) {
                hub.sendStreamWin(monitoredHwnd);
            }
            updateWindowBtnStyle();
            updateStatusBar();
            uiHandler.removeCallbacks(enterSafetyResend);
            uiHandler.postDelayed(enterSafetyResend, 450L);
            uiHandler.removeCallbacks(stallWatchdog);
            uiHandler.postDelayed(stallWatchdog, 1000L);
        }
    }

    private void requestWindowPicker() {
        if (!hub.isConnected()) {
            Toast.makeText(ctx, "尚未连上电脑，请先连接", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(ctx, "正在获取电脑窗口列表...", Toast.LENGTH_SHORT).show();
        hub.sendWinListRequest();
    }

    @Override
    public void onWinList(final String activeHwnd, final List<String> hwnds, final List<String> titles) {
        if (!streamingWanted) return;
        monitoredHwnd = (activeHwnd == null || activeHwnd.length() == 0) ? "0" : activeHwnd;
        updateWindowBtnStyle();
        updateStatusBar();
        final int n = titles.size();
        final String[] items = new String[n + 1];
        items[0] = "0".equals(monitoredHwnd)
                ? "✓ 全屏模式（当前全屏）"
                : "↩ 退出窗口监控（恢复全屏）";
        for (int i = 0; i < n; i++) {
            String prefix = hwnds.get(i).equals(monitoredHwnd) ? "✓ " : "• ";
            items[i + 1] = prefix + titles.get(i);
        }
        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("选择要单独监控的电脑窗口");
        b.setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (which == 0) {
                    monitoredHwnd = "0";
                    monitoredTitle = "";
                    hub.sendStreamWin("0");
                    screenCanvas.resetZoom();
                    Toast.makeText(ctx, "已退出窗口监控，恢复全屏", Toast.LENGTH_SHORT).show();
                } else if (which - 1 < hwnds.size()) {
                    monitoredHwnd = hwnds.get(which - 1);
                    monitoredTitle = titles.get(which - 1);
                    hub.sendStreamWin(monitoredHwnd);
                    screenCanvas.resetZoom();
                    Toast.makeText(ctx, "已锁定监控窗口：" + monitoredTitle, Toast.LENGTH_SHORT).show();
                }
                updateWindowBtnStyle();
                updateStatusBar();
            }
        });
        b.setNegativeButton("取消", null);
        b.show();
    }

    private void showQuickOpsDialog() {
        final String[] items = {
                "右键点击（也可双指轻点）",
                "复制 (Ctrl+C)",
                "粘贴 (Ctrl+V)",
                "全选 (Ctrl+A)",
                "撤销 (Ctrl+Z)",
                "回车 (Enter)",
                "退格 (Backspace)",
                "显示桌面",
                "锁定电脑",
                "立即刷新画面"
        };
        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("电脑快捷操作");
        b.setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (which == 0) hub.sendMouseBtn("right", "click");
                else if (which == 1) hub.sendSpecialKey("COPY");
                else if (which == 2) hub.sendSpecialKey("PASTE");
                else if (which == 3) hub.sendSpecialKey("SELECT_ALL");
                else if (which == 4) hub.sendSpecialKey("UNDO");
                else if (which == 5) hub.sendSpecialKey("ENTER");
                else if (which == 6) hub.sendSpecialKey("BACKSPACE");
                else if (which == 7) hub.sendSysCmd("SHOW_DESKTOP");
                else if (which == 8) hub.sendSysCmd("LOCK_PC");
                else if (which == 9) {
                    enteredStreamAtMs = System.currentTimeMillis();
                    hub.kickStreamReconnect();
                    pushEffectiveStreamCmd(true);
                    Toast.makeText(ctx, "已强制刷新画面", Toast.LENGTH_SHORT).show();
                }
            }
        });
        b.setNegativeButton("关闭", null);
        b.show();
    }

    private void showSettingsDialog() {
        String route = "WAN".equals(hub.getActiveRouteMode()) ? "数据/跨网" : "直连Wi-Fi";
        String wanNow = hub.getWanPcAddr();
        if (wanNow == null || wanNow.length() == 0) wanNow = "未设置";
        String zoomLabel = String.format(Locale.US, "%.1fx", screenCanvas.getZoomScale());
        final String[] items = {
                "屏幕色彩调节（RGB/白阶/灰阶 80%~120%）",
                "右键 / 电脑快捷操作（复制/粘贴/刷新等）",
                "操作模式：" + (directTouchMode ? "直点模式（点哪到哪）" : "指针模式（单指滑光标，双指滑屏缩放）"),
                "重置画面缩放（当前 " + zoomLabel + " → 1.0x）",
                "画面分辨率（五档）：" + qualityMode.toUpperCase(),
                "画面码率（五档）：" + BITRATE_LABELS[bitrateTier],
                "画面帧率（五档）：" + targetFps + "帧",
                "强制省流限画质：" + (dataSaverMode ? "开（限制480P/Q34）" : "关（按所选画质直出）"),
                "出门/热点自动省流：" + (autoWanDataSaver ? "开" : "关"),
                "出门跨网直连地址：" + wanNow + " [" + route + "]",
                "切换横屏 / 竖屏"
        };
        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("向日葵设置（" + route + " · " + hub.getStreamKbps() + "KB/s）");
        b.setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (which == 0) {
                    showColorTuningDialog();
                } else if (which == 1) {
                    showQuickOpsDialog();
                } else if (which == 2) {
                    directTouchMode = !directTouchMode;
                    prefs.edit().putBoolean("sf_direct_touch", directTouchMode).commit();
                    screenCanvas.setDirectTouchMode(directTouchMode);
                    Toast.makeText(ctx, directTouchMode ? "已切为直点模式" : "已切为指针模式（单指滑光标，双指滑屏缩放）", Toast.LENGTH_SHORT).show();
                    showSettingsDialog();
                } else if (which == 3) {
                    screenCanvas.resetZoom();
                    Toast.makeText(ctx, "已重置为 1.0x", Toast.LENGTH_SHORT).show();
                } else if (which == 4) {
                    showQualityPicker();
                } else if (which == 5) {
                    showBitratePicker();
                } else if (which == 6) {
                    showFpsPicker();
                } else if (which == 7) {
                    dataSaverMode = !dataSaverMode;
                    prefs.edit().putBoolean("sf_data_saver_v2", dataSaverMode).commit();
                    pushEffectiveStreamCmd(true);
                    showSettingsDialog();
                } else if (which == 8) {
                    autoWanDataSaver = !autoWanDataSaver;
                    prefs.edit().putBoolean("sf_auto_wan_saver_v2", autoWanDataSaver).commit();
                    pushEffectiveStreamCmd(true);
                    showSettingsDialog();
                } else if (which == 9) {
                    showWanAddrDialog();
                } else if (which == 10) {
                    if (orientationCallback != null) orientationCallback.onToggleOrientation();
                }
            }
        });
        b.setNegativeButton("关闭", null);
        b.show();
    }

    private void saveAndApplyColor() {
        prefs.edit()
                .putInt("sf_r_v3", redPct)
                .putInt("sf_g_v3", greenPct)
                .putInt("sf_b_v3", bluePct)
                .putInt("sf_white_v3", whitePct)
                .putInt("sf_gray_v3", grayPct)
                .commit();
        screenCanvas.applyColorTuning(redPct, greenPct, bluePct, whitePct, grayPct);
    }

    private String fmtDelta(int pct) {
        int d = pct - 100;
        return pct + "% (" + (d >= 0 ? ("+" + d) : String.valueOf(d)) + "档)";
    }

    private void showColorTuningDialog() {
        ScrollView sv = new ScrollView(ctx);
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(VERTICAL);
        root.setPadding(10, 6, 10, 6);

        // 一键预设（全部在 80%~120% 范围内）
        LinearLayout presetRow = new LinearLayout(ctx);
        presetRow.setOrientation(HORIZONTAL);
        final String[] presetNames = { "默认100", "压白清晰", "深灰护眼", "暖色降蓝" };
        // { R, G, B, White, Gray }
        final int[][] presetVals = {
                { 100, 100, 100, 100, 100 },
                { 100, 98, 94, 88, 108 },
                { 96, 95, 90, 82, 116 },
                { 104, 96, 84, 88, 106 }
        };

        final TextView[] tvs = new TextView[5];
        final SeekBar[] sbs = new SeekBar[5];
        final String[] chNames = { "红色通道 R", "绿色通道 G", "蓝色通道 B", "白色阶（高光）", "灰色阶（灰黑对比）" };

        final Runnable syncAll = new Runnable() {
            @Override
            public void run() {
                int[] vals = { redPct, greenPct, bluePct, whitePct, grayPct };
                for (int i = 0; i < 5; i++) {
                    tvs[i].setText(chNames[i] + "：" + fmtDelta(vals[i]));
                    sbs[i].setProgress(vals[i] - 80);
                }
            }
        };

        for (int i = 0; i < presetNames.length; i++) {
            final int idx = i;
            Button pb = new Button(ctx);
            pb.setText(presetNames[i]);
            pb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            pb.setPadding(3, 4, 3, 4);
            pb.setMinimumHeight(0);
            pb.setMinHeight(0);
            pb.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    redPct = presetVals[idx][0];
                    greenPct = presetVals[idx][1];
                    bluePct = presetVals[idx][2];
                    whitePct = presetVals[idx][3];
                    grayPct = presetVals[idx][4];
                    syncAll.run();
                    saveAndApplyColor();
                }
            });
            presetRow.addView(pb, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(presetRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        for (int i = 0; i < 5; i++) {
            final int ch = i;
            tvs[i] = new TextView(ctx);
            tvs[i].setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            tvs[i].setPadding(0, 6, 0, 1);
            root.addView(tvs[i]);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            Button btnMinus = new Button(ctx);
            btnMinus.setText("-");
            btnMinus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            btnMinus.setPadding(10, 2, 10, 2);
            btnMinus.setMinimumHeight(0);
            btnMinus.setMinHeight(0);
            btnMinus.setMinimumWidth(0);
            btnMinus.setMinWidth(0);

            sbs[i] = new SeekBar(ctx);
            sbs[i].setMax(40); // 80..120 (0..40, 20 = 100%)

            Button btnPlus = new Button(ctx);
            btnPlus.setText("+");
            btnPlus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            btnPlus.setPadding(10, 2, 10, 2);
            btnPlus.setMinimumHeight(0);
            btnPlus.setMinHeight(0);
            btnPlus.setMinimumWidth(0);
            btnPlus.setMinWidth(0);

            btnMinus.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    adjustChannel(ch, -1);
                    syncAll.run();
                    saveAndApplyColor();
                }
            });
            btnPlus.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    adjustChannel(ch, +1);
                    syncAll.run();
                    saveAndApplyColor();
                }
            });
            sbs[i].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    setChannel(ch, 80 + progress);
                    tvs[ch].setText(chNames[ch] + "：" + fmtDelta(80 + progress));
                    saveAndApplyColor();
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });

            row.addView(btnMinus, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            row.addView(sbs[i], new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            row.addView(btnPlus, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            root.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }

        syncAll.run();
        sv.addView(root);
        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("RGB / 白色阶 / 灰色阶调节（80~120%）");
        b.setView(sv);
        b.setPositiveButton("完成", null);
        b.show();
    }

    private void setChannel(int ch, int val) {
        int v = clamp80to120(val);
        if (ch == 0) redPct = v;
        else if (ch == 1) greenPct = v;
        else if (ch == 2) bluePct = v;
        else if (ch == 3) whitePct = v;
        else if (ch == 4) grayPct = v;
    }

    private void adjustChannel(int ch, int delta) {
        if (ch == 0) redPct = clamp80to120(redPct + delta);
        else if (ch == 1) greenPct = clamp80to120(greenPct + delta);
        else if (ch == 2) bluePct = clamp80to120(bluePct + delta);
        else if (ch == 3) whitePct = clamp80to120(whitePct + delta);
        else if (ch == 4) grayPct = clamp80to120(grayPct + delta);
    }

    private void showBitratePicker() {
        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("选择画面码率（实时生效）");
        b.setItems(BITRATE_LABELS, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                bitrateTier = which;
                prefs.edit().putInt("sf_bitrate_tier", bitrateTier).commit();
                if (which >= 3 && (dataSaverMode || autoWanDataSaver)) {
                    dataSaverMode = false;
                    autoWanDataSaver = false;
                    prefs.edit()
                            .putBoolean("sf_data_saver_v2", false)
                            .putBoolean("sf_auto_wan_saver_v2", false)
                            .commit();
                    Toast.makeText(ctx, "已切为" + BITRATE_LABELS[bitrateTier] + "（已自动关闭省流限画质）", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(ctx, "已切换码率：" + BITRATE_LABELS[bitrateTier], Toast.LENGTH_SHORT).show();
                }
                pushEffectiveStreamCmd(true);
                showSettingsDialog();
            }
        });
        b.setNegativeButton("返回", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { showSettingsDialog(); }
        });
        b.show();
    }

    private void showQualityPicker() {
        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("选择画面分辨率");
        b.setItems(QUALITY_LABELS, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                qualityMode = QUALITY_MODES[which];
                prefs.edit().putString("sf_quality_mode", qualityMode).commit();
                if (("1080p".equals(qualityMode) || "720p".equals(qualityMode)) && (dataSaverMode || autoWanDataSaver)) {
                    dataSaverMode = false;
                    autoWanDataSaver = false;
                    prefs.edit()
                            .putBoolean("sf_data_saver_v2", false)
                            .putBoolean("sf_auto_wan_saver_v2", false)
                            .commit();
                    Toast.makeText(ctx, "已切为 " + qualityMode.toUpperCase() + "（已自动关闭省流限画质）", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(ctx, "已切换分辨率：" + qualityMode.toUpperCase(), Toast.LENGTH_SHORT).show();
                }
                pushEffectiveStreamCmd(true);
                showSettingsDialog();
            }
        });
        b.setNegativeButton("返回", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { showSettingsDialog(); }
        });
        b.show();
    }

    private void showFpsPicker() {
        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("选择画面帧率");
        b.setItems(FPS_LABELS, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                targetFps = FPS_VALS[which];
                prefs.edit().putInt("sf_target_fps", targetFps).commit();
                pushEffectiveStreamCmd(true);
                Toast.makeText(ctx, "已切换帧率：" + targetFps + "帧", Toast.LENGTH_SHORT).show();
                showSettingsDialog();
            }
        });
        b.setNegativeButton("返回", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { showSettingsDialog(); }
        });
        b.show();
    }

    private void showWanAddrDialog() {
        final EditText et = new EditText(ctx);
        et.setHint("例如 10.144.0.1:8099 或 穿透域名:端口");
        et.setText(hub.getWanPcAddr());
        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("出门跨网直连地址（连手机热点自动切）");
        b.setView(et);
        b.setPositiveButton("保存并直连", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                String addr = et.getText() == null ? "" : et.getText().toString().trim();
                hub.setWanPcAddr(addr);
                Toast.makeText(ctx, addr.length() > 0 ? "已保存跨网地址，离家自动直连" : "已清空跨网地址", Toast.LENGTH_SHORT).show();
            }
        });
        b.setNegativeButton("取消", null);
        b.show();
    }

    private final Object pendingFrameLock = new Object();
    private Bitmap pendingBmp = null;
    private int pendingCurX = 5000;
    private int pendingCurY = 5000;
    private int pendingCurShape = 0;
    private int pendingFps = 0;
    private boolean pendingFrameIsRoi = false;
    private boolean frameApplyScheduled = false;
    private long lastStatusUpdateMs = 0L;

    private final Runnable applyPendingFrameRunnable = new Runnable() {
        @Override
        public void run() {
            Bitmap bmp;
            int cx, cy, shape, fps;
            boolean isRoi;
            synchronized (pendingFrameLock) {
                bmp = pendingBmp;
                pendingBmp = null;
                cx = pendingCurX;
                cy = pendingCurY;
                shape = pendingCurShape;
                fps = pendingFps;
                isRoi = pendingFrameIsRoi;
                frameApplyScheduled = false;
            }
            if (bmp == null || bmp.isRecycled()) return;
            if (!streamingWanted || !foregroundActive) {
                bmp.recycle();
                return;
            }
            lastFps = fps;
            if (!isRoi) {
                lastFrameW = bmp.getWidth();
            }
            screenCanvas.updateFrame(bmp, cx, cy, shape, isRoi);
            long now = SystemClock.uptimeMillis();
            if (now - lastStatusUpdateMs >= 450L) {
                lastStatusUpdateMs = now;
                updateStatusBar();
            }
        }
    };

    private void clearPendingFrame() {
        synchronized (pendingFrameLock) {
            if (pendingBmp != null && !pendingBmp.isRecycled()) {
                pendingBmp.recycle();
            }
            pendingBmp = null;
            frameApplyScheduled = false;
        }
        uiHandler.removeCallbacks(applyPendingFrameRunnable);
    }

    @Override
    public void onNewFrame(final Bitmap bmp, final int curX, final int curY, final int curShape, final int fps) {
        if (!streamingWanted || !foregroundActive) {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
            return;
        }
        boolean isRoi = hub.isLastFrameRoi();
        boolean needPost = false;
        synchronized (pendingFrameLock) {
            // 若主线程尚未消费上一帧，立刻丢弃旧帧并回收内存，杜绝队列积压卡顿与 GC 卡死
            if (pendingBmp != null && pendingBmp != bmp && !pendingBmp.isRecycled()) {
                pendingBmp.recycle();
            }
            pendingBmp = bmp;
            pendingCurX = curX;
            pendingCurY = curY;
            pendingCurShape = curShape;
            pendingFps = fps;
            pendingFrameIsRoi = isRoi;
            if (!frameApplyScheduled) {
                frameApplyScheduled = true;
                needPost = true;
            }
        }
        if (needPost) {
            uiHandler.post(applyPendingFrameRunnable);
        }
    }

    private interface ZoomListener {
        void onZoomChanged(float scale);
    }

    private static final class ScreenCanvas extends View {
        private final PcRemoteHub hub;
        private final ZoomListener zoomListener;
        private final Paint bmpPaint = new Paint();
        private final Paint cursorFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cursorStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint infoPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect srcRect = new Rect();
        private final RectF dstRect = new RectF();
        private final Path arrowPath = new Path();
        private final Handler handler = new Handler(Looper.getMainLooper());

        private Bitmap currentBmp = null;
        private boolean currentBmpIsRoi = false;
        private int fullBmpW = 1280;
        private int fullBmpH = 720;
        private boolean roiActive = false;
        private float roiL = 0f, roiT = 0f, roiR = 1f, roiB = 1f;
        private final RectF roiDstRect = new RectF();
        private final Runnable roiIdleRunnable = new Runnable() {
            @Override
            public void run() {
                if (zoomScale <= 1.25f || currentBmp == null || currentBmp.isRecycled() || !hub.isConnected()) return;
                computeDstRect(fullBmpW, fullBmpH);
                if (dstRect.width() <= 1f || dstRect.height() <= 1f) return;
                float pad = 0.015f;
                float nl = Math.max(0f, Math.min(0.94f, (0f - dstRect.left) / dstRect.width() - pad));
                float nt = Math.max(0f, Math.min(0.94f, (0f - dstRect.top) / dstRect.height() - pad));
                float nr = Math.max(nl + 0.05f, Math.min(1f, (getWidth() - dstRect.left) / dstRect.width() + pad));
                float nb = Math.max(nt + 0.05f, Math.min(1f, (getHeight() - dstRect.top) / dstRect.height() + pad));
                if ((nr - nl) < 0.95f || (nb - nt) < 0.95f) {
                    roiL = nl; roiT = nt; roiR = nr; roiB = nb;
                    roiActive = true;
                    hub.sendStreamRoi(true, nl, nt, nr, nb);
                    if (zoomListener != null) zoomListener.onZoomChanged(zoomScale);
                }
            }
        };
        private int curX = 5000;
        private int curY = 5000;
        private float localCurX = 0.5f;
        private float localCurY = 0.5f;
        private boolean localCurInit = false;
        private int curShape = 0;
        private boolean directTouchMode = false;

        private float zoomScale = 1.0f;
        private float panX = 0f;
        private float panY = 0f;
        private boolean pinching = false;
        private boolean gestureHadMultiTouch = false;
        private boolean twoFingerMoved = false;
        private float pinchStartDist = 1f;
        private float pinchStartScale = 1f;
        private float pinchStartMidX = 0f;
        private float pinchStartMidY = 0f;
        private float pinchLastMidX = 0f;
        private float pinchLastMidY = 0f;

        private float downX = 0f;
        private float downY = 0f;
        private float lastX = 0f;
        private float lastY = 0f;
        private long downTime = 0L;
        private boolean moved = false;
        private boolean draggingLeft = false;
        private boolean touchActive = false;
        private long lastMoveInvalidateMs = 0L;

        private final Runnable longPressDrag = new Runnable() {
            @Override
            public void run() {
                if (!moved && !draggingLeft && !pinching && !gestureHadMultiTouch) {
                    draggingLeft = true;
                    if (directTouchMode) {
                        sendAbsForPoint(downX, downY);
                    }
                    hub.sendMouseBtn("left", "down");
                    invalidate();
                }
            }
        };

        ScreenCanvas(Context ctx, PcRemoteHub hub, ZoomListener zl) {
            super(ctx);
            this.hub = hub;
            this.zoomListener = zl;
            bmpPaint.setFilterBitmap(true);
            cursorFill.setStyle(Paint.Style.FILL);
            cursorFill.setColor(0xFFFFFFFF);
            cursorStroke.setStyle(Paint.Style.STROKE);
            cursorStroke.setColor(0xFF000000);
            cursorStroke.setStrokeWidth(1.5f);
            infoPaint.setColor(0xFF94A3B8);
            infoPaint.setTextAlign(Paint.Align.CENTER);
            infoPaint.setTextSize(13f);
        }

        float getZoomScale() {
            return zoomScale;
        }

        boolean isRoiActive() {
            return roiActive;
        }

        void cancelRoiSaver() {
            handler.removeCallbacks(roiIdleRunnable);
            if (roiActive) {
                roiActive = false;
                hub.sendStreamRoi(false, 0f, 0f, 1f, 1f);
                if (zoomListener != null) zoomListener.onZoomChanged(zoomScale);
            }
        }

        private void scheduleRoiSaverIfZoomed() {
            handler.removeCallbacks(roiIdleRunnable);
            if (zoomScale > 1.25f) {
                handler.postDelayed(roiIdleRunnable, 5000L);
            }
        }

        void setDirectTouchMode(boolean direct) {
            this.directTouchMode = direct;
        }

        void applyColorTuning(int rPct, int gPct, int bPct, int whitePct, int grayPct) {
            if (rPct == 100 && gPct == 100 && bPct == 100 && whitePct == 100 && grayPct == 100) {
                bmpPaint.setColorFilter(null);
            } else {
                float r = rPct / 100f;
                float g = gPct / 100f;
                float bl = bPct / 100f;
                // 白色阶 80%~120% 控制高光输出比例
                float w = whitePct / 100f;
                // 灰色阶 80%~120% 映射为对比度 + 灰阶偏移（>100% 压黑灰字更锐利，<100% 柔和灰阶）
                float grayFactor = 1.0f + (grayPct - 100) * 0.018f; // 80->0.64, 100->1.0, 120->1.36
                float t = 128f * (1f - grayFactor);
                float[] m = new float[] {
                        grayFactor * w * r, 0f, 0f, 0f, t * w * r,
                        0f, grayFactor * w * g, 0f, 0f, t * w * g,
                        0f, 0f, grayFactor * w * bl, 0f, t * w * bl,
                        0f, 0f, 0f, 1f, 0f
                };
                bmpPaint.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(m)));
            }
            invalidate();
        }

        void resetZoom() {
            cancelRoiSaver();
            zoomScale = 1.0f;
            panX = 0f;
            panY = 0f;
            if (zoomListener != null) zoomListener.onZoomChanged(zoomScale);
            invalidate();
        }

        void updateFrame(Bitmap bmp, int cx, int cy, int shape, boolean isRoi) {
            Bitmap old = currentBmp;
            currentBmp = bmp;
            currentBmpIsRoi = isRoi;
            if (!isRoi && bmp != null && !bmp.isRecycled() && bmp.getWidth() > 0 && bmp.getHeight() > 0) {
                fullBmpW = bmp.getWidth();
                fullBmpH = bmp.getHeight();
            }
            curX = cx;
            curY = cy;
            if (!localCurInit) {
                localCurX = Math.max(0f, Math.min(1f, cx / 10000f));
                localCurY = Math.max(0f, Math.min(1f, cy / 10000f));
                localCurInit = true;
            }
            curShape = shape;
            if (old != null && old != bmp && !old.isRecycled()) {
                old.recycle();
            }
            invalidate();
        }

        void clearFrame() {
            Bitmap old = currentBmp;
            currentBmp = null;
            if (old != null && !old.isRecycled()) {
                old.recycle();
            }
            invalidate();
        }

        private void clampPan(int bw, int bh) {
            int vw = getWidth();
            int vh = getHeight();
            if (vw <= 0 || vh <= 0 || bw <= 0 || bh <= 0) return;
            float baseScale = Math.min((float) vw / bw, (float) vh / bh);
            float dw = bw * baseScale * zoomScale;
            float dh = bh * baseScale * zoomScale;
            float maxPanX = Math.max(0f, (dw - vw) * 0.5f) + 28f;
            float maxPanYTop = Math.max(0f, (dh - vh) * 0.5f) + 28f;
            float maxPanYBottom = Math.max(0f, (dh - vh) * 0.5f) + 90f;
            if (panX < -maxPanX) panX = -maxPanX;
            if (panX > maxPanX) panX = maxPanX;
            if (panY < -maxPanYBottom) panY = -maxPanYBottom;
            if (panY > maxPanYTop) panY = maxPanYTop;
        }

        private void computeDstRect(int bw, int bh) {
            int vw = getWidth();
            int vh = getHeight();
            if (vw <= 0 || vh <= 0 || bw <= 0 || bh <= 0) {
                dstRect.set(0, 0, vw, vh);
                return;
            }
            clampPan(bw, bh);
            float baseScale = Math.min((float) vw / bw, (float) vh / bh);
            float dw = bw * baseScale * zoomScale;
            float dh = bh * baseScale * zoomScale;
            float left = (vw - dw) * 0.5f + panX;
            float top = (vh - dh) * 0.5f + panY;
            dstRect.set(left, top, left + dw, top + dh);
        }

        private void sendAbsForPoint(float x, float y) {
            if (dstRect.width() <= 1f || dstRect.height() <= 1f) return;
            float nx = Math.max(0f, Math.min(1f, (x - dstRect.left) / dstRect.width()));
            float ny = Math.max(0f, Math.min(1f, (y - dstRect.top) / dstRect.height()));
            localCurX = nx;
            localCurY = ny;
            localCurInit = true;
            hub.queueMouseMoveAbs(nx, ny);
        }

        private void moveLocalCursorByDelta(float dx, float dy) {
            float rw = dstRect.width();
            float rh = dstRect.height();
            if (rw <= 1f || rh <= 1f) return;
            // 基础倍率 2.15x + 速度自适应加速，小屏单指轻滑即可流畅覆盖全屏，放大时依然精准跟手
            float dist = (float) Math.sqrt(dx * dx + dy * dy);
            float accel = dist > 12f ? 1.55f : (dist > 5f ? 1.22f : 1.0f);
            float zoomBoost = zoomScale > 1.05f ? Math.min(1.6f, 1.0f + (zoomScale - 1.0f) * 0.18f) : 1.0f;
            float gain = 2.15f * accel * zoomBoost;
            localCurX = Math.max(0f, Math.min(1f, localCurX + (dx * gain) / rw));
            localCurY = Math.max(0f, Math.min(1f, localCurY + (dy * gain) / rh));
            localCurInit = true;
            hub.queueMouseMoveAbs(localCurX, localCurY);

            // 放大状态下光标靠近屏幕边缘时自动微推画面跟随，绝不丢失光标
            if (zoomScale > 1.02f && currentBmp != null && !currentBmp.isRecycled()) {
                int vw = getWidth();
                int vh = getHeight();
                float px = dstRect.left + localCurX * rw;
                float py = dstRect.top + localCurY * rh;
                float mx = Math.min(vw * 0.14f, 36f);
                float my = Math.min(vh * 0.14f, 36f);
                if (px < mx) panX += (mx - px);
                else if (px > vw - mx) panX -= (px - (vw - mx));
                if (py < my) panY += (my - py);
                else if (py > vh - my) panY -= (py - (vh - my));
                int refW = currentBmpIsRoi ? fullBmpW : currentBmp.getWidth();
                int refH = currentBmpIsRoi ? fullBmpH : currentBmp.getHeight();
                clampPan(refW, refH);
            }
            long now = SystemClock.uptimeMillis();
            if (now - lastMoveInvalidateMs >= 22L) {
                lastMoveInvalidateMs = now;
                invalidate();
            }
        }

        private static float spacing(MotionEvent e) {
            if (e.getPointerCount() < 2) return 1f;
            float dx = e.getX(0) - e.getX(1);
            float dy = e.getY(0) - e.getY(1);
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            return d < 10f ? 10f : d;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawColor(0xFF000000);
            if (currentBmp == null || currentBmp.isRecycled()) {
                String msg = hub.isConnected()
                        ? "正在接收电脑向日葵画面 (端口 8100)..."
                        : "等待电脑直连（出门请在设置填入跨网地址）...";
                canvas.drawText(msg, getWidth() * 0.5f, getHeight() * 0.5f, infoPaint);
                return;
            }
            int bw = currentBmp.getWidth();
            int bh = currentBmp.getHeight();
            srcRect.set(0, 0, bw, bh);
            int refW = currentBmpIsRoi ? fullBmpW : bw;
            int refH = currentBmpIsRoi ? fullBmpH : bh;
            computeDstRect(refW, refH);
            if (currentBmpIsRoi && roiR > roiL + 0.01f && roiB > roiT + 0.01f) {
                float sl = dstRect.left + roiL * dstRect.width();
                float st = dstRect.top + roiT * dstRect.height();
                float sr = dstRect.left + roiR * dstRect.width();
                float sb = dstRect.top + roiB * dstRect.height();
                roiDstRect.set(sl, st, sr, sb);
                canvas.drawBitmap(currentBmp, srcRect, roiDstRect, bmpPaint);
            } else {
                canvas.drawBitmap(currentBmp, srcRect, dstRect, bmpPaint);
            }

            float drawNx = localCurInit ? localCurX : (curX / 10000f);
            float drawNy = localCurInit ? localCurY : (curY / 10000f);
            float px = dstRect.left + drawNx * dstRect.width();
            float py = dstRect.top + drawNy * dstRect.height();
            if (curShape == 1) {
                cursorStroke.setColor(0xFFFFFFFF);
                canvas.drawLine(px, py - 7f, px, py + 7f, cursorStroke);
                canvas.drawLine(px - 3f, py - 7f, px + 3f, py - 7f, cursorStroke);
                canvas.drawLine(px - 3f, py + 7f, px + 3f, py + 7f, cursorStroke);
                cursorStroke.setColor(0xFF000000);
            } else {
                arrowPath.reset();
                arrowPath.moveTo(px, py);
                arrowPath.lineTo(px, py + 13f);
                arrowPath.lineTo(px + 3.5f, py + 9.5f);
                arrowPath.lineTo(px + 9.5f, py + 9.5f);
                arrowPath.close();
                cursorFill.setColor(draggingLeft ? 0xFF38BDF8 : 0xFFFFFFFF);
                canvas.drawPath(arrowPath, cursorFill);
                canvas.drawPath(arrowPath, cursorStroke);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getAction() & MotionEvent.ACTION_MASK;

            if (action == MotionEvent.ACTION_DOWN) {
                touchActive = true;
                bmpPaint.setFilterBitmap(false);
                cancelRoiSaver();
                downX = event.getX();
                downY = event.getY();
                lastX = downX;
                lastY = downY;
                downTime = SystemClock.uptimeMillis();
                moved = false;
                draggingLeft = false;
                pinching = false;
                gestureHadMultiTouch = false;
                twoFingerMoved = false;
                handler.removeCallbacks(longPressDrag);
                handler.postDelayed(longPressDrag, 350L);
                if (directTouchMode) {
                    sendAbsForPoint(downX, downY);
                    invalidate();
                }
                return true;
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (event.getPointerCount() >= 2) {
                    handler.removeCallbacks(longPressDrag);
                    if (draggingLeft) {
                        draggingLeft = false;
                        hub.sendMouseBtn("left", "up");
                    }
                    pinching = true;
                    gestureHadMultiTouch = true;
                    twoFingerMoved = false;
                    moved = true;
                    pinchStartDist = spacing(event);
                    pinchStartScale = zoomScale;
                    pinchStartMidX = (event.getX(0) + event.getX(1)) * 0.5f;
                    pinchStartMidY = (event.getY(0) + event.getY(1)) * 0.5f;
                    pinchLastMidX = pinchStartMidX;
                    pinchLastMidY = pinchStartMidY;
                }
                return true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (pinching && event.getPointerCount() >= 2) {
                    float curDist = spacing(event);
                    float midX = (event.getX(0) + event.getX(1)) * 0.5f;
                    float midY = (event.getY(0) + event.getY(1)) * 0.5f;
                    if (!twoFingerMoved && (Math.abs(curDist - pinchStartDist) > 10f
                            || Math.abs(midX - pinchStartMidX) > 10f
                            || Math.abs(midY - pinchStartMidY) > 10f)) {
                        twoFingerMoved = true;
                    }
                    float newScale = pinchStartScale * (curDist / Math.max(10f, pinchStartDist));
                    if (newScale < 1.0f) newScale = 1.0f;
                    if (newScale > 12.0f) newScale = 12.0f;

                    float ratio = newScale / Math.max(1.0f, zoomScale);
                    float cx = getWidth() * 0.5f;
                    float cy = getHeight() * 0.5f;
                    panX = (panX - (midX - cx)) * ratio + (midX - cx) + (midX - pinchLastMidX);
                    panY = (panY - (midY - cy)) * ratio + (midY - cy) + (midY - pinchLastMidY);
                    zoomScale = newScale;
                    if (zoomScale <= 1.01f) {
                        zoomScale = 1.0f;
                        panX = 0f;
                        panY = 0f;
                    }
                    pinchLastMidX = midX;
                    pinchLastMidY = midY;
                    if (currentBmp != null && !currentBmp.isRecycled()) {
                        clampPan(currentBmpIsRoi ? fullBmpW : currentBmp.getWidth(),
                                currentBmpIsRoi ? fullBmpH : currentBmp.getHeight());
                    }
                    if (zoomListener != null) zoomListener.onZoomChanged(zoomScale);
                    invalidate();
                    return true;
                }

                if (gestureHadMultiTouch) {
                    return true;
                }

                float x = event.getX();
                float y = event.getY();
                float dx = x - lastX;
                float dy = y - lastY;
                lastX = x;
                lastY = y;
                if (!moved && (Math.abs(x - downX) > 3.5f || Math.abs(y - downY) > 3.5f)) {
                    moved = true;
                    handler.removeCallbacks(longPressDrag);
                }

                // 单指滑动始终控制光标移动（无论是否放大），绝不误滑屏幕；双指才控制画面平移与缩放！
                if (directTouchMode) {
                    sendAbsForPoint(x, y);
                    invalidate();
                } else if (moved || draggingLeft) {
                    moveLocalCursorByDelta(dx, dy);
                }
                return true;
            } else if (action == MotionEvent.ACTION_POINTER_UP) {
                if (event.getPointerCount() <= 2) {
                    pinching = false;
                }
                return true;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                touchActive = false;
                bmpPaint.setFilterBitmap(true);
                handler.removeCallbacks(longPressDrag);
                pinching = false;
                if (draggingLeft) {
                    draggingLeft = false;
                    hub.sendMouseBtn("left", "up");
                    invalidate();
                } else if (action == MotionEvent.ACTION_UP && gestureHadMultiTouch && !twoFingerMoved
                        && (SystemClock.uptimeMillis() - downTime) < 420L) {
                    // 双指轻点 = 右键点击
                    hub.sendMouseBtn("right", "click");
                } else if (action == MotionEvent.ACTION_UP && !gestureHadMultiTouch && !moved
                        && (SystemClock.uptimeMillis() - downTime) < 340L) {
                    if (directTouchMode) {
                        sendAbsForPoint(event.getX(), event.getY());
                        invalidate();
                    }
                    hub.sendMouseBtn("left", "click");
                }
                gestureHadMultiTouch = false;
                twoFingerMoved = false;
                scheduleRoiSaverIfZoomed();
                invalidate();
                return true;
            }
            return super.onTouchEvent(event);
        }
    }
}
