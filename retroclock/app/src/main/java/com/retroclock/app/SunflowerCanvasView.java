package com.retroclock.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public final class SunflowerCanvasView extends LinearLayout implements PcRemoteHub.FrameListener, PcRemoteHub.WinListListener {
    public interface OrientationCallback {
        void onToggleOrientation();
    }

    private static final String PREFS = "retro_sunflower_prefs";
    private static final String[] BITRATE_LABELS = { "极省 (Q22)", "省流 (Q32)", "均衡 (Q45)", "高清 (Q60)", "原画 (Q76)" };
    private static final int[] BITRATE_Q = { 22, 32, 45, 60, 76 };
    private static final String[] QUALITY_MODES = { "1080p", "720p", "480p", "360p", "240p" };
    private static final String[] QUALITY_LABELS = { "1080P", "720P", "480P (推荐)", "360P (省流)", "240P (极省)" };
    private static final int[] FPS_VALS = { 12, 15, 24, 30, 60 };
    private static final String[] FPS_LABELS = { "12帧 (极省)", "15帧 (推荐)", "24帧", "30帧", "60帧" };

    private final Context ctx;
    private final SharedPreferences prefs;
    private final PcRemoteHub hub;
    private final OrientationCallback orientationCallback;
    private final ScreenCanvas screenCanvas;
    private final Button btnWindow;
    private final Button btnPointerMode;
    private final Button btnZoomReset;
    private final TextView lblFps;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private boolean directTouchMode = true;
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

    private final Runnable stallWatchdog = new Runnable() {
        @Override
        public void run() {
            if (!streamingWanted || !foregroundActive) return;
            if (hub.isConnected()) {
                long now = System.currentTimeMillis();
                long last = hub.getLastStreamFrameAtMs();
                boolean never = (last == 0L && (now - enteredStreamAtMs) > 2500L);
                boolean stalled = (last > 0L && (now - last) > 2800L);
                if (never || stalled) {
                    hub.kickStreamReconnect();
                    pushEffectiveStreamCmd(true);
                }
            }
            uiHandler.postDelayed(this, 1600L);
        }
    };

    public SunflowerCanvasView(Context context, final PcRemoteHub hub, OrientationCallback orientationCb) {
        super(context);
        this.ctx = context;
        this.prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.hub = hub;
        this.orientationCallback = orientationCb;
        this.dataSaverMode = prefs.getBoolean("sf_data_saver", true);
        this.autoWanDataSaver = prefs.getBoolean("sf_auto_wan_saver", true);
        this.bitrateTier = prefs.getInt("sf_bitrate_tier", 1);
        if (this.bitrateTier < 0 || this.bitrateTier >= BITRATE_Q.length) this.bitrateTier = 1;
        this.qualityMode = prefs.getString("sf_quality_mode", "480p");
        this.targetFps = prefs.getInt("sf_target_fps", 15);

        setOrientation(VERTICAL);
        setBackgroundColor(0xFF000000);

        screenCanvas = new ScreenCanvas(context, hub, new ZoomListener() {
            @Override
            public void onZoomChanged(float scale) {
                if (btnZoomReset != null) {
                    int tenths = Math.round(scale * 10f);
                    btnZoomReset.setText((tenths / 10) + "." + (tenths % 10) + "x");
                    btnZoomReset.setBackgroundColor(scale > 1.05f ? 0xFFD97706 : 0xFF334155);
                }
            }
        });
        addView(screenCanvas, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(HORIZONTAL);
        bar.setBackgroundColor(0xFF0F172A);
        bar.setPadding(2, 3, 2, 3);

        lblFps = new TextView(context);
        lblFps.setText("0f");
        lblFps.setTextColor(0xFF34D399);
        lblFps.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        lblFps.setPadding(3, 0, 3, 0);
        bar.addView(lblFps, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        btnWindow = makeBarBtn(context, "切窗口", 0xFF0F766E);
        btnWindow.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                requestWindowPicker();
            }
        });
        bar.addView(btnWindow, weightLp());

        Button btnRight = makeBarBtn(context, "右键", 0xFF7C3AED);
        btnRight.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                hub.sendMouseBtn("right", "click");
            }
        });
        bar.addView(btnRight, weightLp());

        Button btnOps = makeBarBtn(context, "操作", 0xFF1D4ED8);
        btnOps.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                showQuickOpsDialog();
            }
        });
        bar.addView(btnOps, weightLp());

        btnPointerMode = makeBarBtn(context, "直点", 0xFF0369A1);
        btnPointerMode.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                directTouchMode = !directTouchMode;
                screenCanvas.setDirectTouchMode(directTouchMode);
                btnPointerMode.setText(directTouchMode ? "直点" : "指针");
            }
        });
        bar.addView(btnPointerMode, weightLp());

        btnZoomReset = makeBarBtn(context, "1.0x", 0xFF334155);
        btnZoomReset.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                screenCanvas.resetZoom();
            }
        });
        bar.addView(btnZoomReset, weightLp());

        Button btnSet = makeBarBtn(context, "设置", 0xFF475569);
        btnSet.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                showSettingsDialog();
            }
        });
        bar.addView(btnSet, weightLp());

        addView(bar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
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
        int effQ = low ? Math.min(tierQ, 32) : tierQ;
        hub.sendStreamCmd(active, effMode, effFps, effQ);
    }

    public void startStreaming() {
        streamingWanted = true;
        foregroundActive = true;
        enteredStreamAtMs = System.currentTimeMillis();
        hub.setFrameListener(this);
        hub.setWinListListener(this);
        hub.kickStreamReconnect();
        pushEffectiveStreamCmd(true);
        if (!"0".equals(monitoredHwnd)) {
            hub.sendStreamWin(monitoredHwnd);
        }
        uiHandler.removeCallbacks(stallWatchdog);
        uiHandler.postDelayed(stallWatchdog, 1600L);
    }

    public void stopStreaming() {
        streamingWanted = false;
        uiHandler.removeCallbacks(stallWatchdog);
        hub.sendStreamCmd(false, qualityMode, targetFps, BITRATE_Q[bitrateTier]);
        hub.kickStreamReconnect();
        hub.setFrameListener(null);
        hub.setWinListListener(null);
        screenCanvas.clearFrame();
    }

    public void pauseForBackground() {
        foregroundActive = false;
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
            hub.kickStreamReconnect();
            pushEffectiveStreamCmd(true);
            if (!"0".equals(monitoredHwnd)) {
                hub.sendStreamWin(monitoredHwnd);
            }
            uiHandler.removeCallbacks(stallWatchdog);
            uiHandler.postDelayed(stallWatchdog, 1600L);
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
            }
        });
        b.setNegativeButton("取消", null);
        b.show();
    }

    private void updateWindowBtnStyle() {
        boolean single = !"0".equals(monitoredHwnd);
        btnWindow.setText(single ? "单窗" : "切窗口");
        btnWindow.setBackgroundColor(single ? 0xFFD97706 : 0xFF0F766E);
    }

    private void showQuickOpsDialog() {
        final String[] items = {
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
        b.setTitle("快捷操作（复制/移动文件）");
        b.setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (which == 0) hub.sendSpecialKey("COPY");
                else if (which == 1) hub.sendSpecialKey("PASTE");
                else if (which == 2) hub.sendSpecialKey("SELECT_ALL");
                else if (which == 3) hub.sendSpecialKey("UNDO");
                else if (which == 4) hub.sendSpecialKey("ENTER");
                else if (which == 5) hub.sendSpecialKey("BACKSPACE");
                else if (which == 6) hub.sendSysCmd("SHOW_DESKTOP");
                else if (which == 7) hub.sendSysCmd("LOCK_PC");
                else if (which == 8) {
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
        String route = "WAN".equals(hub.getActiveRouteMode()) ? "跨网/热点" : "本地Wi-Fi";
        String wanNow = hub.getWanPcAddr();
        if (wanNow == null || wanNow.length() == 0) wanNow = "未设置";
        final String[] items = {
                "省流模式：" + (dataSaverMode ? "开（省流量推荐）" : "关"),
                "出门/热点自动省流：" + (autoWanDataSaver ? "开" : "关"),
                "画面码率（五档）：" + BITRATE_LABELS[bitrateTier],
                "画面分辨率（五档）：" + qualityMode.toUpperCase(),
                "画面帧率（五档）：" + targetFps + "帧",
                "切窗口监控：" + ("0".equals(monitoredHwnd) ? "当前全屏" : ("单窗(" + monitoredTitle + ")")),
                "出门跨网直连地址：" + wanNow + " [" + route + "]",
                "切换横屏 / 竖屏"
        };
        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("向日葵设置（实时 " + hub.getStreamKbps() + "KB/s）");
        b.setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (which == 0) {
                    dataSaverMode = !dataSaverMode;
                    prefs.edit().putBoolean("sf_data_saver", dataSaverMode).commit();
                    pushEffectiveStreamCmd(true);
                    showSettingsDialog();
                } else if (which == 1) {
                    autoWanDataSaver = !autoWanDataSaver;
                    prefs.edit().putBoolean("sf_auto_wan_saver", autoWanDataSaver).commit();
                    pushEffectiveStreamCmd(true);
                    showSettingsDialog();
                } else if (which == 2) {
                    showBitratePicker();
                } else if (which == 3) {
                    showQualityPicker();
                } else if (which == 4) {
                    showFpsPicker();
                } else if (which == 5) {
                    requestWindowPicker();
                } else if (which == 6) {
                    showWanAddrDialog();
                } else if (which == 7) {
                    if (orientationCallback != null) orientationCallback.onToggleOrientation();
                }
            }
        });
        b.setNegativeButton("关闭", null);
        b.show();
    }

    private void showBitratePicker() {
        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("选择画面码率（实时生效）");
        b.setItems(BITRATE_LABELS, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                bitrateTier = which;
                prefs.edit().putInt("sf_bitrate_tier", bitrateTier).commit();
                pushEffectiveStreamCmd(true);
                Toast.makeText(ctx, "已切换码率：" + BITRATE_LABELS[bitrateTier], Toast.LENGTH_SHORT).show();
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
                pushEffectiveStreamCmd(true);
                Toast.makeText(ctx, "已切换分辨率：" + qualityMode.toUpperCase(), Toast.LENGTH_SHORT).show();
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
        b.setPositiveButton("保存并重连", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                hub.setWanPcAddr(et.getText().toString().trim());
                hub.kickStreamReconnect();
                Toast.makeText(ctx, "已保存跨网直连地址，离家连热点将自动切换", Toast.LENGTH_SHORT).show();
            }
        });
        b.setNegativeButton("取消", null);
        b.show();
    }

    @Override
    public void onNewFrame(final Bitmap bmp, final int curX, final int curY, final int curShape, final int fps) {
        post(new Runnable() {
            @Override
            public void run() {
                int kbps = hub.getStreamKbps();
                lblFps.setText(fps + "f " + kbps + "K");
                screenCanvas.updateFrame(bmp, curX, curY, curShape);
            }
        });
    }

    private LayoutParams weightLp() {
        LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = 1;
        lp.rightMargin = 1;
        return lp;
    }

    private Button makeBarBtn(Context ctx, String label, int bgColor) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setTextColor(0xFFF8FAFC);
        b.setBackgroundColor(bgColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        b.setPadding(1, 6, 1, 6);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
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
        private int curX = 5000;
        private int curY = 5000;
        private int curShape = 0;
        private boolean directTouchMode = true;

        private float zoomScale = 1.0f;
        private float panX = 0f;
        private float panY = 0f;
        private boolean pinching = false;
        private boolean gestureHadMultiTouch = false;
        private float pinchStartDist = 1f;
        private float pinchStartScale = 1f;
        private float pinchLastMidX = 0f;
        private float pinchLastMidY = 0f;

        private float downX = 0f;
        private float downY = 0f;
        private float lastX = 0f;
        private float lastY = 0f;
        private long downTime = 0L;
        private boolean moved = false;
        private boolean draggingLeft = false;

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

        void setDirectTouchMode(boolean direct) {
            this.directTouchMode = direct;
        }

        void resetZoom() {
            zoomScale = 1.0f;
            panX = 0f;
            panY = 0f;
            if (zoomListener != null) zoomListener.onZoomChanged(zoomScale);
            invalidate();
        }

        void updateFrame(Bitmap bmp, int cx, int cy, int shape) {
            Bitmap old = currentBmp;
            currentBmp = bmp;
            curX = cx;
            curY = cy;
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
            float nx = (x - dstRect.left) / dstRect.width();
            float ny = (y - dstRect.top) / dstRect.height();
            hub.queueMouseMoveAbs(nx, ny);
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
            computeDstRect(bw, bh);
            canvas.drawBitmap(currentBmp, srcRect, dstRect, bmpPaint);

            float px = dstRect.left + (curX / 10000f) * dstRect.width();
            float py = dstRect.top + (curY / 10000f) * dstRect.height();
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
                downX = event.getX();
                downY = event.getY();
                lastX = downX;
                lastY = downY;
                downTime = SystemClock.uptimeMillis();
                moved = false;
                draggingLeft = false;
                pinching = false;
                gestureHadMultiTouch = false;
                handler.removeCallbacks(longPressDrag);
                handler.postDelayed(longPressDrag, 350L);
                if (directTouchMode && zoomScale <= 1.05f) {
                    sendAbsForPoint(downX, downY);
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
                    moved = true;
                    pinchStartDist = spacing(event);
                    pinchStartScale = zoomScale;
                    pinchLastMidX = (event.getX(0) + event.getX(1)) * 0.5f;
                    pinchLastMidY = (event.getY(0) + event.getY(1)) * 0.5f;
                }
                return true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (pinching && event.getPointerCount() >= 2) {
                    float curDist = spacing(event);
                    float midX = (event.getX(0) + event.getX(1)) * 0.5f;
                    float midY = (event.getY(0) + event.getY(1)) * 0.5f;
                    float newScale = pinchStartScale * (curDist / Math.max(10f, pinchStartDist));
                    if (newScale < 1.0f) newScale = 1.0f;
                    if (newScale > 8.0f) newScale = 8.0f;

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
                        clampPan(currentBmp.getWidth(), currentBmp.getHeight());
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
                if (!moved && (Math.abs(x - downX) > 9f || Math.abs(y - downY) > 9f)) {
                    moved = true;
                    handler.removeCallbacks(longPressDrag);
                }

                if (draggingLeft) {
                    if (directTouchMode) {
                        sendAbsForPoint(x, y);
                    } else {
                        int mx = Math.round(dx * 1.8f);
                        int my = Math.round(dy * 1.8f);
                        if (mx != 0 || my != 0) hub.queueMouseMoveRel(mx, my);
                    }
                } else if (zoomScale > 1.05f && moved) {
                    panX += dx;
                    panY += dy;
                    if (currentBmp != null && !currentBmp.isRecycled()) {
                        clampPan(currentBmp.getWidth(), currentBmp.getHeight());
                    }
                    invalidate();
                } else if (directTouchMode) {
                    sendAbsForPoint(x, y);
                } else {
                    int mx = Math.round(dx * 1.8f);
                    int my = Math.round(dy * 1.8f);
                    if (mx != 0 || my != 0) hub.queueMouseMoveRel(mx, my);
                }
                return true;
            } else if (action == MotionEvent.ACTION_POINTER_UP) {
                if (event.getPointerCount() <= 2) {
                    pinching = false;
                }
                return true;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacks(longPressDrag);
                pinching = false;
                if (draggingLeft) {
                    draggingLeft = false;
                    hub.sendMouseBtn("left", "up");
                    invalidate();
                } else if (action == MotionEvent.ACTION_UP && !gestureHadMultiTouch && !moved
                        && (SystemClock.uptimeMillis() - downTime) < 340L) {
                    if (directTouchMode) {
                        sendAbsForPoint(event.getX(), event.getY());
                    }
                    hub.sendMouseBtn("left", "click");
                }
                gestureHadMultiTouch = false;
                return true;
            }
            return super.onTouchEvent(event);
        }
    }
}
