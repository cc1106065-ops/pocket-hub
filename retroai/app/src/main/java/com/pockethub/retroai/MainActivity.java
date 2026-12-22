package com.pockethub.retroai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.hardware.Camera;
import android.util.Base64;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.ClipboardManager;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public class MainActivity extends Activity {

    private static final String PREFS_NAME = "retro_ai_prefs";
    private static final String DEFAULT_BASE_URL = "https://openminds.one/v1";
    private static final String DEFAULT_MODEL = "gpt-6.1-sol";
    private static final String DEFAULT_EFFORT = "low";
    private static final String DEFAULT_PROTOCOL = "OPENAI_RESPONSES";

    private static final String[] PRESET_MODELS = new String[] {
            "gpt-6.1-sol", "gpt-5.2", "gpt-5", "o3", "o4-mini",
            "gpt-4o", "gpt-4o-mini", "deepseek-chat", "deepseek-reasoner",
            "gemini-2.5-flash", "gemini-2.5-pro"
    };

    private static final String[][] EFFORT_OPTIONS = new String[][] {
            {"none", "关闭"},
            {"minimal", "极低"},
            {"low", "低"},
            {"medium", "中"},
            {"high", "高"},
            {"xhigh", "极高"}
    };

    private static final String[][] PROTOCOL_OPTIONS = new String[][] {
            {"OPENAI_RESPONSES", "Responses"},
            {"OPENAI", "OpenAI兼容"},
            {"GEMINI", "Gemini原生"}
    };

    // 10 档背景色（纯白 -> 柔白 -> 微灰 -> 暖纸 -> 淡蓝灰 -> 浅绿 -> 中灰 -> 深暗灰）: {名称, 页面背景, AI气泡背景, 气泡边框}
    private static final String[][] BG_COLOR_PRESETS = new String[][] {
            {"纯白", "#FFFFFF", "#F8FAFC", "#E2E8F0"},
            {"柔白", "#F3F4F6", "#FFFFFF", "#E2E8F0"},
            {"微灰1", "#E5E7EB", "#F9FAFB", "#CBD5E1"},
            {"微灰2", "#D1D5DB", "#F3F4F6", "#9CA3AF"},
            {"暖纸白", "#F5F0E6", "#FAF7F0", "#DDD3C0"},
            {"护眼米", "#EDE7D9", "#F7F3EA", "#D6CCB8"},
            {"淡蓝灰", "#E2E8F0", "#F1F5F9", "#CBD5E1"},
            {"浅绿纸", "#E6EFE6", "#F2F7F2", "#C5D8C5"},
            {"中灰", "#CBD5E1", "#E2E8F0", "#94A3B8"},
            {"深暗灰", "#181C24", "#222834", "#334155"}
    };

    // 普通正文颜色（8 档手动可选）
    private static final String[][] BODY_COLOR_OPTIONS = new String[][] {
            {"纯黑", "#000000"},
            {"炭黑", "#111827"},
            {"深灰", "#334155"},
            {"中灰", "#475569"},
            {"深蓝", "#1E3A8A"},
            {"深棕", "#451A03"},
            {"深绿", "#14532D"},
            {"纯白", "#FFFFFF"}
    };

    // 加粗重点字颜色（8 档手动可选）
    private static final String[][] BOLD_COLOR_OPTIONS = new String[][] {
            {"纯黑", "#000000"},
            {"亮蓝", "#1D4ED8"},
            {"深红", "#B91C1C"},
            {"橙棕", "#C2410C"},
            {"深紫", "#6D28D9"},
            {"墨绿", "#047857"},
            {"金黄", "#FBBF24"},
            {"纯白", "#FFFFFF"}
    };

    private static final String[][] ASSISTANT_PRESETS = new String[][] {
            {"通用", "你是一位博学、清晰、高效的中文 AI 助手。回答直接给重点，结构清晰，不废话。"},
            {"代码", "你是资深全栈与移动端架构师。给出可直接运行的完整代码，注重边界条件、性能和零语法错误。"},
            {"分析", "请像顶级研究员一样拆解问题：先列出核心假设与关键变量，再逐步推导，最后给出可执行结论。"},
            {"翻译", "你是专业中英双语译者。自动识别输入语言：中文翻成地道英文，外文翻成自然流畅中文，仅输出译文。"},
            {"简答", "极简模式：所有回答尽量控制在 3 句话以内，直接给答案，不要铺垫和客套。"},
            {"清空", ""}
    };

    private SharedPreferences prefs;
    private Handler mainHandler;
    private SSLSocketFactory compatSsl;

    private LinearLayout rootLayout;
    private LinearLayout bottomBarView;
    private LinearLayout liveTuneBar;
    private TextView tvLiveTuneTitle;
    private LinearLayout liveTuneControlsBox;
    private LinearLayout liveTuneTabsRow;
    private int liveTuneMode = -1; // 0=背景, 1=正文大小, 2=正文粗细, 3=正文颜色, 4=加粗大小, 5=加粗粗细, 6=加粗颜色
    private int[] liveBackupVals = null;
    private boolean liveHasSampleBubble = false;
    private View statusDotView;
    private View micDotView;
    private LinearLayout topMicPill;
    private LinearLayout topFloatPill;
    private Button btnTopMenuToggle;
    private LinearLayout topMenuBar;
    private boolean topMenuOpen = false;
    private float topBarTouchY = 0f;
    private FrameLayout cameraOverlay;
    private SurfaceView camFullSurface;
    private SurfaceHolder camFullHolder;
    private volatile boolean camFullSurfaceReady = false;
    private TextView tvCamOverlayCount;
    private Button btnCamShutter;
    private Button btnCamUpload;
    private volatile boolean camAutoUploadAfterShot = false;
    private volatile boolean shutterMutedNow = false;
    private static final int[] SHUTTER_MUTE_STREAMS = new int[] {
            AudioManager.STREAM_SYSTEM,
            AudioManager.STREAM_RING,
            AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_MUSIC,
            7 // STREAM_SYSTEM_ENFORCED on Android 2.3.5
    };

    private synchronized void setShutterStreamsMuted(boolean mute) {
        if (mute == shutterMutedNow) return;
        shutterMutedNow = mute;
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return;
            for (int i = 0; i < SHUTTER_MUTE_STREAMS.length; i++) {
                try { am.setStreamMute(SHUTTER_MUTE_STREAMS[i], mute); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }
    private TextView tvTitle;
    private ScrollView scrollChat;
    private volatile boolean autoScrollEnabled = true;
    private float lastTouchY = 0f;
    private LinearLayout chatContainer;
    private Button btnCamera;
    private Button btnVoiceCancel;
    private Button btnVoiceStopKeep;
    private Button btnVoice;
    private Button btnStagedSend;
    private static final String[] STT_MODE_LABELS = new String[] { "停后再转(稳)", "1秒边说边显", "局域网流式" };
    private volatile boolean liveAsrBusy = false;
    private long lastLiveAsrMs = 0L;
    private int lastLiveAsrBytes = 0;
    private String liveAsrPreviewText = "";
    private volatile int liveMicLevel = 0; // 0..3 for ASCII level meter
    private volatile int lastClipPeak = 0;
    private LinearLayout photoBar;
    private TextView tvPhotoStatus;
    private SurfaceView camPreviewSurface;
    private SurfaceHolder camSurfaceHolder;
    private volatile boolean camSurfaceReady = false;
    private volatile Camera activeCamera = null;
    private volatile boolean camBusy = false;
    private final List<String> pendingPhotosB64 = new ArrayList<String>();
    private static final int[] CAM_DELAY_OPTS = new int[] { 0, 1, 2, 3 };
    private static final String[] CAM_DELAY_LABELS = new String[] { "立即拍", "提前1秒", "提前2秒", "提前3秒" };
    private static final int[] CAM_BURST_OPTS = new int[] { 1, 2, 3, 5 };
    private static final String[] CAM_BURST_LABELS = new String[] { "单拍", "2连拍", "3连拍", "5连拍" };
    private static final int[] BOT_POS_OPTS = new int[] { 0, 1, 2, 3 };
    private static final String[] BOT_POS_LABELS = new String[] { "贴底紧凑", "标准", "上移12", "上移24" };
    private LinearLayout queueBannerBar;
    private TextView tvQueueBanner;
    private LinearLayout draftBar;
    private ScrollView draftScroll;
    private TextView tvDraftText;
    private Button btnDraftSend;
    private Button btnDraftHide;
    private TextView tvDraftTitle;
    private String pendingDraftText = "";
    private boolean draftCollapsed = false;
    private static final int[] VOICE_PANEL_PCTS = new int[] { 25, 33, 50, 66, 75 };
    private static final String[] VOICE_PANEL_LABELS = new String[] { "紧凑", "1/3屏", "1/2屏", "2/3屏(默认)", "3/4屏" };

    private final List<String[]> history = new ArrayList<String[]>();
    private String currentSessionId = "";
    private volatile boolean connOnline = false;
    private final AtomicBoolean connProbeBusy = new AtomicBoolean(false);
    private final Runnable connProbeTicker = new Runnable() {
        @Override
        public void run() {
            if (!serverRunning) return;
            probeConnectionStatus();
            mainHandler.postDelayed(this, 1000L);
        }
    };
    private volatile boolean isAiReplying = false;
    private volatile boolean isTranscribing = false;
    private volatile boolean aiCancelRequested = false;
    private volatile int activeAiSeq = 0;
    private volatile HttpURLConnection activeAiConn = null;
    private volatile String currentPartialReply = "";
    private final java.util.LinkedList<String> pendingNextQueue = new java.util.LinkedList<String>();
    private volatile boolean serverRunning = true;
    private ServerSocket configServer;

    // 录音状态（支持多采样率 AudioRecord + Android 2.3 原生 MediaRecorder 兜底）
    private final AtomicBoolean isRecording = new AtomicBoolean(false);
    private final Object recLock = new Object();
    private ByteArrayOutputStream pcmBuf;
    private Thread recThread;
    private long recStartMs = 0L;
    private volatile int recSampleRate = 16000;
    private volatile boolean recUsedMediaRecorder = false;
    private volatile String recDiagMsg = "";
    private volatile AudioRecord activeRecAr = null;
    private volatile AudioRecord activePreRollAr = null;
    private volatile MediaRecorder fallbackMediaRecorder = null;
    private File fallbackAudioFile = null;
    private volatile String fallbackFileName = "voice.m4a";
    private volatile String fallbackMimeType = "audio/mp4";
    private volatile long lastStreamUiMs = 0L;
    private volatile boolean autoUpdateBusy = false;

    // 常驻环形预录缓冲（点击说话瞬间 0 延迟补录前 N 秒，绝不自动截断）
    private final AtomicBoolean preRollWant = new AtomicBoolean(false);
    private volatile boolean preRollLive = false;
    private Thread preRollThread = null;
    private final Object preRollLock = new Object();
    private byte[] preRollRing = null;
    private int preRollWritePos = 0;
    private int preRollFilled = 0;
    private volatile int preRollSampleRate = 16000;
    private volatile boolean recUsedPreRoll = false;
    private volatile boolean isTailDelaying = false;
    private Runnable pendingTailStop = null;

    private static final int[] REC_DURATION_OPTIONS = new int[] {0, 1, 2, 3};
    private static final String[] REC_DURATION_LABELS = new String[] {
            "关闭预录", "预录前1秒", "预录前2秒", "预录前3秒"
    };
    private static final int[] REC_TAIL_OPTIONS = new int[] {0, 1, 2};
    private static final String[] REC_TAIL_LABELS = new String[] {
            "关闭延录", "延录后1秒", "延录后2秒"
    };
    private static final String[][] REC_ENGINE_OPTIONS = new String[][] {
            {"0", "自动兼容"},
            {"1", "旧机MediaRecorder"},
            {"2", "PCM直录"}
    };
    private static final String[] MIC_SENS_LABELS = new String[] {
            "1档极低", "2档偏低", "3档标准", "4档偏高", "5档极高"
    };
    private static final float[] MIC_SENS_GAINS = new float[] {
            0.65f, 1.0f, 1.8f, 3.0f, 5.0f
    };

    // 思考进度动画
    private TextView activeThinkingView = null;
    private int thinkPct = 10;
    private long thinkStartMs = 0L;
    private boolean thinkingActive = false;

    private final Runnable thinkTicker = new Runnable() {
        @Override
        public void run() {
            if (!thinkingActive || activeThinkingView == null) return;
            if (thinkPct < 96) {
                thinkPct += (thinkPct < 55 ? 6 : (thinkPct < 82 ? 3 : 1));
                if (thinkPct > 96) thinkPct = 96;
                activeThinkingView.setText("思考中 " + thinkPct + "% ...");
                mainHandler.postDelayed(this, 260L);
            } else {
                long sec = Math.max(1L, (System.currentTimeMillis() - thinkStartMs) / 1000L);
                activeThinkingView.setText("思考中（已等待 " + sec + "s）...");
                mainHandler.postDelayed(this, 500L);
            }
        }
    };

    private final Runnable recTicker = new Runnable() {
        @Override
        public void run() {
            if (!isRecording.get()) return;
            long now = System.currentTimeMillis();
            long sec = Math.max(0L, (now - recStartMs) / 1000L);
            if (btnVoice != null && !isTailDelaying) {
                String meter = recUsedMediaRecorder ? ""
                        : (liveMicLevel >= 3 ? " [|||]" : (liveMicLevel == 2 ? " [|| ]" : (liveMicLevel == 1 ? " [|  ]" : " [...]")));
                btnVoice.setText("发送 " + sec + "s" + meter);
            }
            if (getSttMode() == 1 && !recUsedMediaRecorder && !liveAsrBusy && (now - lastLiveAsrMs) >= 1200L) {
                byte[] snap = null;
                synchronized (recLock) {
                    if (pcmBuf != null && pcmBuf.size() >= lastLiveAsrBytes + 16000) {
                        snap = pcmBuf.toByteArray();
                        lastLiveAsrBytes = snap.length;
                    }
                }
                if (snap != null && snap.length >= 16000) {
                    liveAsrBusy = true;
                    lastLiveAsrMs = now;
                    final byte[] pcmSnap = snap;
                    final int srSnap = recSampleRate;
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                byte[] gained = applyMicGain(pcmSnap, getMicSensitivityLevel());
                                byte[] wav = pcmToWav(gained, srSnap);
                                String vk = prefs.getString("voice_key", BuildSecrets.DEFAULT_VOICE_KEY).trim();
                                String relay = resolveSmartRelayUrl(false);
                                boolean isG = vk.startsWith("gsk_");
                                String ep = relay.length() > 0
                                        ? (relay.replaceAll("/+$", "") + "/voice")
                                        : (isG ? "https://api.groq.com/openai/v1/audio/transcriptions"
                                               : "https://api.siliconflow.cn/v1/audio/transcriptions");
                                final String txt = uploadAudio(ep, vk, wav, "live.wav", "audio/wav");
                                if (txt != null && txt.length() > 0 && isRecording.get()) {
                                    mainHandler.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (!isRecording.get()) return;
                                            liveAsrPreviewText = txt;
                                            refreshDraftBar();
                                        }
                                    });
                                }
                            } catch (Throwable ignored) {
                            } finally {
                                liveAsrBusy = false;
                            }
                        }
                    }, "RetroAi-LiveAsr").start();
                }
            }
            mainHandler.postDelayed(this, 250L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        // v4.0.20 一次性迁移：关掉默认5秒静音预录(导致Whisper幻觉“感谢观看”)，默认切回自动兼容引擎
        if (!prefs.getBoolean("voice_v420_migrated", false)) {
            SharedPreferences.Editor ed = prefs.edit();
            if (prefs.getInt("rec_duration_sec", 5) == 5) {
                ed.putInt("rec_duration_sec", 0);
            }
            if (prefs.getInt("rec_engine_mode", 2) == 2) {
                ed.putInt("rec_engine_mode", 0);
            }
            ed.putBoolean("voice_v420_migrated", true);
            ed.commit();
        }
        // v4.0.21 一次性迁移：默认开启预录前1秒 + 停止后尾音延录1秒，防丢开头和结尾字
        if (!prefs.getBoolean("voice_v421_migrated", false)) {
            SharedPreferences.Editor ed = prefs.edit();
            if (prefs.getInt("rec_duration_sec", 0) <= 0) {
                ed.putInt("rec_duration_sec", 1);
            }
            ed.putInt("rec_tail_delay_sec", 1);
            ed.putBoolean("voice_v421_migrated", true);
            ed.commit();
        }
        mainHandler = new Handler(Looper.getMainLooper());
        initCompatSsl();
        autoLoadLocalKeyIfEmpty();
        buildUi();
        if (!restoreLatestSession()) {
            currentSessionId = "s_" + System.currentTimeMillis();
            addSystemTip("极简AI v4.0.9 已就绪（支持10档护眼背景、正文/加粗色独立调、手滑暂停自动滚）");
        }
        startLanConfigServer();
        mainHandler.postDelayed(connProbeTicker, 400L);
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                checkSelfAutoUpdate(true);
            }
        }, 2500L);
    }

    private void initCompatSsl() {
        try {
            TrustManager[] tm = new TrustManager[]{
                new X509TrustManager() {
                    public void checkClientTrusted(X509Certificate[] c, String a) {}
                    public void checkServerTrusted(X509Certificate[] c, String a) {}
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                }
            };
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, tm, new SecureRandom());
            compatSsl = sc.getSocketFactory();
        } catch (Throwable ignored) {}
    }

    private void autoLoadLocalKeyIfEmpty() {
        if (prefs.getString("api_key", "").trim().length() == 0 && BuildSecrets.DEFAULT_AI_KEY.length() > 0) {
            prefs.edit().putString("api_key", BuildSecrets.DEFAULT_AI_KEY).commit();
        }
        if (prefs.getString("voice_key", "").trim().length() == 0 && BuildSecrets.DEFAULT_VOICE_KEY.length() > 0) {
            prefs.edit().putString("voice_key", BuildSecrets.DEFAULT_VOICE_KEY).commit();
        }
        if (prefs.getString("api_key", "").trim().length() > 0) return;
        try {
            File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            File f = new File(dl, "aichat_key.txt");
            if (f.exists() && f.canRead()) {
                FileInputStream fis = new FileInputStream(f);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] b = new byte[512];
                int n;
                while ((n = fis.read(b)) > 0) bos.write(b, 0, n);
                fis.close();
                String k = new String(bos.toByteArray(), "UTF-8").trim();
                if (k.length() > 8) {
                    prefs.edit().putString("api_key", k).commit();
                }
            }
        } catch (Throwable ignored) {}
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable makeRoundedBg(String fillHex, String strokeHex, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null && strokeHex.length() > 0) {
            gd.setStroke(1, Color.parseColor(strokeHex));
        }
        return gd;
    }

    private void updateStatusLight(final boolean online, final boolean checking) {
        connOnline = online;
        if (mainHandler == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (statusDotView == null) return;
                GradientDrawable dot = new GradientDrawable();
                dot.setShape(GradientDrawable.OVAL);
                if (checking) {
                    dot.setColor(Color.parseColor("#F59E0B"));
                } else if (online) {
                    dot.setColor(Color.parseColor("#16A34A"));
                } else {
                    dot.setColor(Color.parseColor("#DC2626"));
                }
                dot.setStroke(1, Color.parseColor("#FFFFFF"));
                statusDotView.setBackgroundDrawable(dot);
            }
        });
    }

    private static final String[] FIXED_LAN_RELAYS = new String[] {
        "http://192.168.5.14:8787",
        "http://192.168.5.202:8787",
        "http://192.168.5.200:8787"
    };
    private volatile String cachedActiveRelay = "";
    private volatile long cachedRelayOkAtMs = 0L;

    private void updateMicDotLight() {
        if (mainHandler == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (micDotView == null) return;
                boolean rec = isRecording.get();
                GradientDrawable d = new GradientDrawable();
                d.setShape(GradientDrawable.OVAL);
                d.setColor(Color.parseColor(rec ? "#EF4444" : "#94A3B8"));
                d.setStroke(dp(1), Color.parseColor(rec ? "#DC2626" : "#64748B"));
                micDotView.setBackgroundDrawable(d);
            }
        });
    }

    private int getSttMode() {
        int m = prefs.getInt("stt_mode", 0);
        if (m < 0 || m > 2) m = 0;
        return m;
    }

    private boolean isUrlReachableQuick(String targetUrl, int timeoutMs) {
        if (targetUrl == null || targetUrl.trim().length() == 0) return false;
        HttpURLConnection conn = null;
        try {
            String probeUrl = targetUrl.endsWith("/") ? targetUrl : (targetUrl + "/");
            URL u = new URL(probeUrl);
            conn = (HttpURLConnection) u.openConnection();
            if (conn instanceof HttpsURLConnection && compatSsl != null) {
                ((HttpsURLConnection) conn).setSSLSocketFactory(compatSsl);
            }
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            int code = conn.getResponseCode();
            return (code > 0 && code < 500);
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) {}
            }
        }
    }

    /**
     * 固定 IP 局域网直连优先（用户填写 -> 电脑 .14 -> 华为 .202 -> OPPO .200）；
     * 若所有局域网中转都直连不上（如外出切数据流量），返回空串自动回退直连上游。
     */
    private String resolveSmartRelayUrl(boolean forceProbe) {
        long now = System.currentTimeMillis();
        if (!forceProbe && cachedActiveRelay.length() > 0 && (now - cachedRelayOkAtMs) < 3500L) {
            return cachedActiveRelay;
        }
        String prefRelay = prefs.getString("relay_url", "").trim().replaceAll("/+$", "");
        java.util.ArrayList<String> candidates = new java.util.ArrayList<String>();
        if (prefRelay.length() > 0) candidates.add(prefRelay);
        for (int i = 0; i < FIXED_LAN_RELAYS.length; i++) {
            if (!candidates.contains(FIXED_LAN_RELAYS[i])) {
                candidates.add(FIXED_LAN_RELAYS[i]);
            }
        }
        for (int i = 0; i < candidates.size(); i++) {
            String cand = candidates.get(i);
            if (isUrlReachableQuick(cand, 600)) {
                cachedActiveRelay = cand;
                cachedRelayOkAtMs = System.currentTimeMillis();
                return cand;
            }
        }
        cachedActiveRelay = "";
        return "";
    }

    private void probeConnectionStatus() {
        if (!connProbeBusy.compareAndSet(false, true)) return;
        final String base = prefs.getString("base_url", DEFAULT_BASE_URL).trim();
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                try {
                    String activeRelay = resolveSmartRelayUrl(true);
                    if (activeRelay.length() > 0) {
                        ok = true;
                    } else if (base.length() > 0) {
                        ok = isUrlReachableQuick(base, 900);
                    }
                } catch (Throwable ignored) {
                    ok = false;
                } finally {
                    connProbeBusy.set(false);
                }
                updateStatusLight(ok, false);
            }
        }).start();
    }

    private void buildUi() {
        FrameLayout rootFrame = new FrameLayout(this);
        LinearLayout root = new LinearLayout(this);
        rootLayout = root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor(getBgPageHex()));

        // 中部聊天区（支持手动上滑暂停自动滚、滑回底部自动恢复跟随）
        scrollChat = new ScrollView(this);
        scrollChat.setBackgroundColor(Color.parseColor(getBgPageHex()));
        scrollChat.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int act = event.getAction();
                if (act == MotionEvent.ACTION_DOWN) {
                    lastTouchY = event.getY();
                } else if (act == MotionEvent.ACTION_MOVE) {
                    float dy = event.getY() - lastTouchY;
                    lastTouchY = event.getY();
                    if (dy > 4f) {
                        // 手指向下拉（画面往上翻看旧内容）-> 立即暂停自动滚到底
                        autoScrollEnabled = false;
                    } else if (dy < -4f) {
                        // 手指往上滑（往底部看）-> 如果已经接近底部则自动恢复跟随
                        if (isScrollNearBottom()) {
                            autoScrollEnabled = true;
                        }
                    }
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    if (isScrollNearBottom()) {
                        autoScrollEnabled = true;
                    }
                }
                return false;
            }
        });
        chatContainer = new LinearLayout(this);
        chatContainer.setOrientation(LinearLayout.VERTICAL);
        chatContainer.setPadding(dp(8), dp(32), dp(8), dp(12));
        scrollChat.addView(chatContainer, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scrollChat, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View botDivider = new View(this);
        botDivider.setBackgroundColor(Color.parseColor("#E2E8F0"));
        root.addView(botDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        // 主界面底部「实时外观调参栏」（默认隐藏，从「设置」点任意外观项后直接回主界面弹出，所见即所得）
        liveTuneBar = new LinearLayout(this);
        liveTuneBar.setOrientation(LinearLayout.VERTICAL);
        liveTuneBar.setBackgroundColor(Color.WHITE);
        liveTuneBar.setPadding(dp(8), dp(6), dp(8), dp(8));
        liveTuneBar.setVisibility(View.GONE);

        LinearLayout ltHeader = new LinearLayout(this);
        ltHeader.setOrientation(LinearLayout.HORIZONTAL);
        ltHeader.setGravity(Gravity.CENTER_VERTICAL);

        tvLiveTuneTitle = new TextView(this);
        tvLiveTuneTitle.setTextColor(Color.BLACK);
        tvLiveTuneTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvLiveTuneTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvLiveTuneTitle.setSingleLine(true);
        ltHeader.addView(tvLiveTuneTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnLtSave = makeSmallBtn("保存", "#16A34A");
        btnLtSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveLiveTuneCurrent();
            }
        });
        LinearLayout.LayoutParams lpLtSave = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        lpLtSave.leftMargin = dp(6);
        ltHeader.addView(btnLtSave, lpLtSave);

        Button btnLtClose = makeSmallBtn("退出", "#475569");
        btnLtClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeLiveTuneBar(true);
            }
        });
        LinearLayout.LayoutParams lpLtClose = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        lpLtClose.leftMargin = dp(4);
        ltHeader.addView(btnLtClose, lpLtClose);

        liveTuneBar.addView(ltHeader, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        liveTuneControlsBox = new LinearLayout(this);
        liveTuneControlsBox.setOrientation(LinearLayout.VERTICAL);
        liveTuneControlsBox.setPadding(0, dp(5), 0, dp(5));
        liveTuneBar.addView(liveTuneControlsBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        HorizontalScrollView hsvLtTabs = new HorizontalScrollView(this);
        liveTuneTabsRow = new LinearLayout(this);
        liveTuneTabsRow.setOrientation(LinearLayout.HORIZONTAL);
        hsvLtTabs.addView(liveTuneTabsRow);
        liveTuneBar.addView(hsvLtTabs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(liveTuneBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 下一条预判排队提示条（AI 回复中预录/预发的下一问会显示在这里）
        queueBannerBar = new LinearLayout(this);
        queueBannerBar.setOrientation(LinearLayout.HORIZONTAL);
        queueBannerBar.setBackgroundColor(Color.parseColor("#FEF3C7"));
        queueBannerBar.setPadding(dp(10), dp(6), dp(8), dp(6));
        queueBannerBar.setGravity(Gravity.CENTER_VERTICAL);
        queueBannerBar.setVisibility(View.GONE);

        tvQueueBanner = new TextView(this);
        tvQueueBanner.setTextColor(Color.parseColor("#92400E"));
        tvQueueBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvQueueBanner.setSingleLine(true);
        tvQueueBanner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!isAiReplying && !pendingNextQueue.isEmpty()) {
                    String nextPrompt = pendingNextQueue.removeFirst();
                    refreshQueueBanner();
                    sendPrompt(nextPrompt);
                }
            }
        });
        queueBannerBar.addView(tvQueueBanner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnQueueClear = new Button(this);
        btnQueueClear.setText("清空");
        btnQueueClear.setTextColor(Color.parseColor("#92400E"));
        btnQueueClear.setBackgroundDrawable(makeRoundedBg("#FDE68A", "#F59E0B", 5));
        btnQueueClear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        btnQueueClear.setPadding(dp(8), dp(2), dp(8), dp(2));
        btnQueueClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pendingNextQueue.clear();
                refreshQueueBanner();
                Toast.makeText(MainActivity.this, "已清空待发队列", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lpQClr = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
        lpQClr.leftMargin = dp(6);
        queueBannerBar.addView(btnQueueClear, lpQClr);
        root.addView(queueBannerBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 语音文字保留面板：默认占屏幕下方 2/3（可在设置里手动调高度），多行自动往下滚，支持点 v 下滑隐藏/展开
        draftBar = new LinearLayout(this);
        draftBar.setOrientation(LinearLayout.VERTICAL);
        draftBar.setBackgroundColor(Color.parseColor("#EFF6FF"));
        draftBar.setPadding(dp(8), dp(6), dp(8), dp(6));
        draftBar.setVisibility(View.GONE);

        LinearLayout draftHeader = new LinearLayout(this);
        draftHeader.setOrientation(LinearLayout.HORIZONTAL);
        draftHeader.setGravity(Gravity.CENTER_VERTICAL);

        btnDraftHide = new Button(this);
        btnDraftHide.setText("v");
        btnDraftHide.setTextColor(Color.parseColor("#1E3A8A"));
        btnDraftHide.setBackgroundDrawable(makeRoundedBg("#DBEAFE", "#93C5FD", 6));
        btnDraftHide.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnDraftHide.setPadding(0, 0, 0, 0);
        btnDraftHide.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                draftCollapsed = !draftCollapsed;
                refreshDraftBar();
            }
        });
        LinearLayout.LayoutParams lpDHide = new LinearLayout.LayoutParams(dp(30), dp(30));
        lpDHide.rightMargin = dp(6);
        draftHeader.addView(btnDraftHide, lpDHide);

        tvDraftTitle = new TextView(this);
        tvDraftTitle.setText("语音文字");
        tvDraftTitle.setTextColor(Color.parseColor("#1E40AF"));
        tvDraftTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvDraftTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvDraftTitle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (draftCollapsed) {
                    draftCollapsed = false;
                    refreshDraftBar();
                }
            }
        });
        draftHeader.addView(tvDraftTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnDraftDel = new Button(this);
        btnDraftDel.setText("删除");
        btnDraftDel.setTextColor(Color.WHITE);
        btnDraftDel.setBackgroundDrawable(makeRoundedBg("#64748B", "#475569", 6));
        btnDraftDel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnDraftDel.setPadding(dp(8), dp(4), dp(8), dp(4));
        btnDraftDel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pendingDraftText = "";
                draftCollapsed = false;
                refreshBottomVoiceBar();
                Toast.makeText(MainActivity.this, "已删除草稿", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lpDDel = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        lpDDel.leftMargin = dp(6);
        draftHeader.addView(btnDraftDel, lpDDel);

        btnDraftSend = new Button(this);
        btnDraftSend.setText("发送");
        btnDraftSend.setTextColor(Color.WHITE);
        btnDraftSend.setBackgroundDrawable(makeRoundedBg("#2563EB", "#1D4ED8", 6));
        btnDraftSend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnDraftSend.setTypeface(Typeface.DEFAULT_BOLD);
        btnDraftSend.setPadding(dp(10), dp(4), dp(10), dp(4));
        btnDraftSend.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String toSend = pendingDraftText != null ? pendingDraftText.trim() : "";
                pendingDraftText = "";
                draftCollapsed = false;
                refreshBottomVoiceBar();
                if (toSend.length() > 0) {
                    sendPrompt(toSend);
                }
            }
        });
        LinearLayout.LayoutParams lpDSend = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        lpDSend.leftMargin = dp(6);
        draftHeader.addView(btnDraftSend, lpDSend);

        draftBar.addView(draftHeader, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        draftScroll = new ScrollView(this);
        draftScroll.setFillViewport(true);
        draftScroll.setBackgroundColor(Color.WHITE);
        tvDraftText = new TextView(this);
        tvDraftText.setTextColor(Color.parseColor("#0F172A"));
        tvDraftText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvDraftText.setPadding(dp(8), dp(6), dp(8), dp(6));
        tvDraftText.setLineSpacing(dp(3), 1.0f);
        draftScroll.addView(tvDraftText, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lpDScroll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(160));
        lpDScroll.topMargin = dp(6);
        draftBar.addView(draftScroll, lpDScroll);

        root.addView(draftBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 已拍照片待发条（拍完后自动附带到下一条提问，也可一键直接识图或清空）
        photoBar = new LinearLayout(this);
        photoBar.setOrientation(LinearLayout.HORIZONTAL);
        photoBar.setBackgroundColor(Color.parseColor("#ECFDF5"));
        photoBar.setPadding(dp(8), dp(4), dp(8), dp(4));
        photoBar.setGravity(Gravity.CENTER_VERTICAL);
        photoBar.setVisibility(View.GONE);

        tvPhotoStatus = new TextView(this);
        tvPhotoStatus.setTextColor(Color.parseColor("#065F46"));
        tvPhotoStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvPhotoStatus.setSingleLine(true);
        photoBar.addView(tvPhotoStatus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnPhotoAsk = new Button(this);
        btnPhotoAsk.setText("直接识图");
        btnPhotoAsk.setTextColor(Color.WHITE);
        btnPhotoAsk.setBackgroundDrawable(makeRoundedBg("#059669", "#047857", 5));
        btnPhotoAsk.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        btnPhotoAsk.setPadding(dp(8), dp(2), dp(8), dp(2));
        btnPhotoAsk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!pendingPhotosB64.isEmpty()) {
                    sendPrompt("请看图并详细说明内容");
                }
            }
        });
        LinearLayout.LayoutParams lpPAsk = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
        lpPAsk.leftMargin = dp(6);
        photoBar.addView(btnPhotoAsk, lpPAsk);

        Button btnPhotoClr = new Button(this);
        btnPhotoClr.setText("清空");
        btnPhotoClr.setTextColor(Color.parseColor("#065F46"));
        btnPhotoClr.setBackgroundDrawable(makeRoundedBg("#D1FAE5", "#10B981", 5));
        btnPhotoClr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        btnPhotoClr.setPadding(dp(8), dp(2), dp(8), dp(2));
        btnPhotoClr.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pendingPhotosB64.clear();
                refreshBottomVoiceBar();
            }
        });
        LinearLayout.LayoutParams lpPClr = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
        lpPClr.leftMargin = dp(4);
        photoBar.addView(btnPhotoClr, lpPClr);
        root.addView(photoBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 底部操作栏：待机时左 1/5「拍照」+ 右 4/5「点击说话」（拍照按钮可开关，整体栏位高度/上下位置可在设置里调）
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBarView = bottomBar;
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(Color.parseColor("#F8FAFC"));
        bottomBar.setPadding(dp(6), dp(5), dp(6), dp(4));
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);

        btnCamera = new Button(this);
        btnCamera.setText("拍照");
        btnCamera.setTextColor(Color.WHITE);
        btnCamera.setBackgroundDrawable(makeRoundedBg("#334155", "#1E293B", 10));
        btnCamera.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btnCamera.setTypeface(Typeface.DEFAULT_BOLD);
        btnCamera.setPadding(0, 0, 0, 0);
        btnCamera.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCameraOverlay();
            }
        });
        LinearLayout.LayoutParams lpCam = new LinearLayout.LayoutParams(0, dp(40), 1f);
        lpCam.rightMargin = dp(6);
        bottomBar.addView(btnCamera, lpCam);

        btnVoiceCancel = new Button(this);
        btnVoiceCancel.setText("删除");
        btnVoiceCancel.setTextColor(Color.WHITE);
        btnVoiceCancel.setBackgroundDrawable(makeRoundedBg("#64748B", "#475569", 8));
        btnVoiceCancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnVoiceCancel.setTypeface(Typeface.DEFAULT_BOLD);
        btnVoiceCancel.setVisibility(View.GONE);
        btnVoiceCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isRecording.get()) {
                    cancelVoiceRecord();
                } else if (isAiReplying) {
                    stopAiReply(false);
                }
            }
        });
        LinearLayout.LayoutParams lpCancel = new LinearLayout.LayoutParams(0, dp(40), 1f);
        lpCancel.rightMargin = dp(6);
        bottomBar.addView(btnVoiceCancel, lpCancel);

        btnVoiceStopKeep = new Button(this);
        btnVoiceStopKeep.setText("停止");
        btnVoiceStopKeep.setTextColor(Color.WHITE);
        btnVoiceStopKeep.setBackgroundDrawable(makeRoundedBg("#D97706", "#B45309", 8));
        btnVoiceStopKeep.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnVoiceStopKeep.setTypeface(Typeface.DEFAULT_BOLD);
        btnVoiceStopKeep.setVisibility(View.GONE);
        btnVoiceStopKeep.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isRecording.get()) {
                    stopVoiceAndTranscribe(false);
                }
            }
        });
        LinearLayout.LayoutParams lpStopKeep = new LinearLayout.LayoutParams(0, dp(40), 1f);
        lpStopKeep.rightMargin = dp(6);
        bottomBar.addView(btnVoiceStopKeep, lpStopKeep);

        btnVoice = new Button(this);
        btnVoice.setText(getVoiceBtnIdleLabel());
        btnVoice.setTextColor(Color.WHITE);
        btnVoice.setBackgroundDrawable(makeRoundedBg("#0D9488", "#0F766E", 8));
        btnVoice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        btnVoice.setTypeface(Typeface.DEFAULT_BOLD);
        btnVoice.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleVoiceRecord();
            }
        });
        btnVoice.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showRecDurationPickerDialog();
                return true;
            }
        });
        bottomBar.addView(btnVoice, new LinearLayout.LayoutParams(0, dp(40), 4f));

        btnStagedSend = new Button(this);
        btnStagedSend.setText("直接发送");
        btnStagedSend.setTextColor(Color.WHITE);
        btnStagedSend.setBackgroundDrawable(makeRoundedBg("#2563EB", "#1D4ED8", 10));
        btnStagedSend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnStagedSend.setTypeface(Typeface.DEFAULT_BOLD);
        btnStagedSend.setVisibility(View.GONE);
        btnStagedSend.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String draft = pendingDraftText != null ? pendingDraftText.trim() : "";
                boolean hasImg = !pendingPhotosB64.isEmpty();
                if (draft.length() == 0 && !hasImg) {
                    refreshBottomVoiceBar();
                    return;
                }
                pendingDraftText = "";
                draftCollapsed = false;
                refreshBottomVoiceBar();
                sendPrompt(draft.length() > 0 ? draft : "请看图并详细说明内容");
            }
        });
        LinearLayout.LayoutParams lpStagedSend = new LinearLayout.LayoutParams(0, dp(40), 1.35f);
        lpStagedSend.leftMargin = dp(6);
        bottomBar.addView(btnStagedSend, lpStagedSend);

        root.addView(bottomBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rootFrame.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 左上角悬浮超紧凑红绿灯 + 小方框下拉按钮（不占顶部整行，收起时红绿灯右边直接就是聊天内容）
        topFloatPill = new LinearLayout(this);
        topFloatPill.setOrientation(LinearLayout.HORIZONTAL);
        topFloatPill.setGravity(Gravity.CENTER_VERTICAL);
        topFloatPill.setPadding(dp(6), dp(3), dp(5), dp(3));
        topFloatPill.setBackgroundDrawable(makeRoundedBg("#F2FFFFFF", "#CBD5E1", 12));

        statusDotView = new View(this);
        LinearLayout.LayoutParams lpDot = new LinearLayout.LayoutParams(dp(10), dp(10));
        lpDot.rightMargin = dp(4);
        topFloatPill.addView(statusDotView, lpDot);
        updateStatusLight(false, true);
        statusDotView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                updateStatusLight(false, true);
                probeConnectionStatus();
                Toast.makeText(MainActivity.this, "正在检测连接状态...", Toast.LENGTH_SHORT).show();
            }
        });

        btnTopMenuToggle = new Button(this);
        btnTopMenuToggle.setText("v");
        btnTopMenuToggle.setTextColor(Color.parseColor("#334155"));
        btnTopMenuToggle.setBackgroundDrawable(makeRoundedBg("#F1F5F9", "#94A3B8", 4));
        btnTopMenuToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        btnTopMenuToggle.setTypeface(Typeface.DEFAULT_BOLD);
        btnTopMenuToggle.setPadding(0, 0, 0, 0);
        btnTopMenuToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTopMenuOpen(!topMenuOpen);
            }
        });
        topFloatPill.addView(btnTopMenuToggle, new LinearLayout.LayoutParams(dp(20), dp(20)));
        topFloatPill.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                    topBarTouchY = ev.getY();
                } else if (ev.getAction() == MotionEvent.ACTION_UP) {
                    float dy = ev.getY() - topBarTouchY;
                    if (dy > dp(10)) {
                        setTopMenuOpen(true);
                        return true;
                    } else if (dy < -dp(10)) {
                        setTopMenuOpen(false);
                        return true;
                    }
                }
                return false;
            }
        });

        FrameLayout.LayoutParams lpFloatPill = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpFloatPill.gravity = Gravity.TOP | Gravity.LEFT;
        lpFloatPill.leftMargin = dp(6);
        lpFloatPill.topMargin = dp(4);
        rootFrame.addView(topFloatPill, lpFloatPill);

        // 右上角固定麦克风录音状态灯（灰=未录音/已释放，红=录音中）
        topMicPill = new LinearLayout(this);
        topMicPill.setOrientation(LinearLayout.HORIZONTAL);
        topMicPill.setGravity(Gravity.CENTER);
        topMicPill.setPadding(dp(6), dp(5), dp(6), dp(5));
        topMicPill.setBackgroundDrawable(makeRoundedBg("#F2FFFFFF", "#CBD5E1", 12));
        micDotView = new View(this);
        topMicPill.addView(micDotView, new LinearLayout.LayoutParams(dp(10), dp(10)));
        topMicPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Toast.makeText(MainActivity.this,
                        isRecording.get() ? "麦克风录音中（红灯）" : "麦克风空闲已释放（灰灯）",
                        Toast.LENGTH_SHORT).show();
            }
        });
        FrameLayout.LayoutParams lpMicPill = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpMicPill.gravity = Gravity.TOP | Gravity.RIGHT;
        lpMicPill.rightMargin = dp(6);
        lpMicPill.topMargin = dp(4);
        rootFrame.addView(topMicPill, lpMicPill);
        updateMicDotLight();

        // 顶部悬浮下拉面板（默认隐藏，点左上角小方框 [v] 展开，点 [^ 收起] 或上滑隐藏）
        topMenuBar = new LinearLayout(this);
        topMenuBar.setOrientation(LinearLayout.VERTICAL);
        topMenuBar.setBackgroundColor(Color.parseColor("#F8FAFC"));
        topMenuBar.setPadding(dp(10), dp(8), dp(10), dp(8));
        topMenuBar.setVisibility(View.GONE);
        topMenuBar.setClickable(true);

        LinearLayout menuTitleRow = new LinearLayout(this);
        menuTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        menuTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        menuTitleRow.setPadding(0, 0, 0, dp(6));

        tvTitle = new TextView(this);
        tvTitle.setTextColor(Color.parseColor("#0F172A"));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Toast.makeText(MainActivity.this, connOnline ? "连接正常（绿灯）" : "未连上中转/服务器（红灯），请进设置检查", Toast.LENGTH_SHORT).show();
                probeConnectionStatus();
            }
        });
        menuTitleRow.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnMenuCollapse = makeTopBtnLight("^ 收起", "#FFFFFF", "#CBD5E1", "#334155");
        btnMenuCollapse.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTopMenuOpen(false);
            }
        });
        menuTitleRow.addView(btnMenuCollapse, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        topMenuBar.addView(menuTitleRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout menuBtnRow = new LinearLayout(this);
        menuBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        menuBtnRow.setGravity(Gravity.CENTER_VERTICAL);

        Button btnConv = makeTopBtnLight("对话", "#FFFFFF", "#CBD5E1", "#0F172A");
        btnConv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTopMenuOpen(false);
                showConversationsDialog();
            }
        });
        LinearLayout.LayoutParams lpConv = new LinearLayout.LayoutParams(0, dp(34), 1f);
        lpConv.rightMargin = dp(8);
        menuBtnRow.addView(btnConv, lpConv);

        Button btnSet = makeTopBtnLight("设置", "#2563EB", "#1D4ED8", "#FFFFFF");
        btnSet.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTopMenuOpen(false);
                showSettingsDialog();
            }
        });
        menuBtnRow.addView(btnSet, new LinearLayout.LayoutParams(0, dp(34), 1f));
        topMenuBar.addView(menuBtnRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View menuBotLine = new View(this);
        menuBotLine.setBackgroundColor(Color.parseColor("#CBD5E1"));
        LinearLayout.LayoutParams lpMenuLine = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lpMenuLine.topMargin = dp(8);
        topMenuBar.addView(menuBotLine, lpMenuLine);

        topMenuBar.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                    topBarTouchY = ev.getY();
                } else if (ev.getAction() == MotionEvent.ACTION_UP) {
                    float dy = ev.getY() - topBarTouchY;
                    if (dy < -dp(12)) {
                        setTopMenuOpen(false);
                        return true;
                    }
                }
                return false;
            }
        });

        FrameLayout.LayoutParams lpMenuFloat = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpMenuFloat.gravity = Gravity.TOP;
        rootFrame.addView(topMenuBar, lpMenuFloat);

        // 全屏拍照取景页面（点底部「拍照」弹出，可随意连拍多张，点右边绿色「√ 上传」立即发给 AI 并释放相机）
        cameraOverlay = new FrameLayout(this);
        cameraOverlay.setBackgroundColor(Color.BLACK);
        cameraOverlay.setVisibility(View.GONE);
        cameraOverlay.setClickable(true);

        camFullSurface = new SurfaceView(this);
        camFullHolder = camFullSurface.getHolder();
        camFullHolder.setType(SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS);
        camFullHolder.addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                camFullSurfaceReady = true;
                camSurfaceReady = true;
                camSurfaceHolder = holder;
                if (cameraOverlay != null && cameraOverlay.getVisibility() == View.VISIBLE) {
                    openFullCameraPreview();
                }
            }
            @Override
            public void surfaceChanged(SurfaceHolder holder, int f, int w, int h) {}
            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                camFullSurfaceReady = false;
                camSurfaceReady = false;
                releaseCameraNow();
            }
        });
        cameraOverlay.addView(camFullSurface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout camTopBar = new LinearLayout(this);
        camTopBar.setOrientation(LinearLayout.HORIZONTAL);
        camTopBar.setBackgroundColor(Color.parseColor("#99000000"));
        camTopBar.setPadding(dp(10), dp(8), dp(10), dp(8));
        camTopBar.setGravity(Gravity.CENTER_VERTICAL);

        tvCamOverlayCount = new TextView(this);
        tvCamOverlayCount.setText("已拍 0 张（可连拍多张）");
        tvCamOverlayCount.setTextColor(Color.WHITE);
        tvCamOverlayCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvCamOverlayCount.setTypeface(Typeface.DEFAULT_BOLD);
        camTopBar.addView(tvCamOverlayCount, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnCamRetake = new Button(this);
        btnCamRetake.setText("重拍");
        btnCamRetake.setTextColor(Color.WHITE);
        btnCamRetake.setBackgroundDrawable(makeRoundedBg("#475569", "#334155", 6));
        btnCamRetake.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnCamRetake.setPadding(dp(10), dp(2), dp(10), dp(2));
        btnCamRetake.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                synchronized (pendingPhotosB64) {
                    pendingPhotosB64.clear();
                }
                refreshPhotoBar();
                refreshCameraOverlayHud();
                Toast.makeText(MainActivity.this, "已清空，请重新拍照", Toast.LENGTH_SHORT).show();
            }
        });
        camTopBar.addView(btnCamRetake, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));

        FrameLayout.LayoutParams lpCamTop = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpCamTop.gravity = Gravity.TOP;
        cameraOverlay.addView(camTopBar, lpCamTop);

        LinearLayout camBotBar = new LinearLayout(this);
        camBotBar.setOrientation(LinearLayout.HORIZONTAL);
        camBotBar.setBackgroundColor(Color.parseColor("#B3000000"));
        camBotBar.setPadding(dp(8), dp(10), dp(8), dp(12));
        camBotBar.setGravity(Gravity.CENTER_VERTICAL);

        Button btnCamCancel = new Button(this);
        btnCamCancel.setText("取消");
        btnCamCancel.setTextColor(Color.WHITE);
        btnCamCancel.setBackgroundDrawable(makeRoundedBg("#475569", "#334155", 8));
        btnCamCancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnCamCancel.setTypeface(Typeface.DEFAULT_BOLD);
        btnCamCancel.setPadding(0, 0, 0, 0);
        btnCamCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeCameraOverlay();
            }
        });
        LinearLayout.LayoutParams lpCamCancel = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lpCamCancel.rightMargin = dp(8);
        camBotBar.addView(btnCamCancel, lpCamCancel);

        btnCamShutter = new Button(this);
        btnCamShutter.setText("拍照");
        btnCamShutter.setTextColor(Color.WHITE);
        btnCamShutter.setBackgroundDrawable(makeRoundedBg("#2563EB", "#1D4ED8", 8));
        btnCamShutter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        btnCamShutter.setTypeface(Typeface.DEFAULT_BOLD);
        btnCamShutter.setPadding(0, 0, 0, 0);
        btnCamShutter.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                camAutoUploadAfterShot = false;
                triggerOverlayShutter();
            }
        });
        LinearLayout.LayoutParams lpCamShut = new LinearLayout.LayoutParams(0, dp(44), 1.4f);
        lpCamShut.rightMargin = dp(8);
        camBotBar.addView(btnCamShutter, lpCamShut);

        btnCamUpload = new Button(this);
        btnCamUpload.setText("√ 选好");
        btnCamUpload.setTextColor(Color.WHITE);
        btnCamUpload.setBackgroundDrawable(makeRoundedBg("#16A34A", "#15803D", 8));
        btnCamUpload.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnCamUpload.setTypeface(Typeface.DEFAULT_BOLD);
        btnCamUpload.setPadding(0, 0, 0, 0);
        btnCamUpload.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (camBusy) {
                    camAutoUploadAfterShot = true;
                    Toast.makeText(MainActivity.this, "拍完这一张后选择是否讲话...", Toast.LENGTH_SHORT).show();
                    return;
                }
                int cnt;
                synchronized (pendingPhotosB64) {
                    cnt = pendingPhotosB64.size();
                }
                if (cnt > 0) {
                    closeCameraOverlay();
                    showPhotoNextStepDialog();
                } else {
                    camAutoUploadAfterShot = true;
                    triggerOverlayShutter();
                }
            }
        });
        camBotBar.addView(btnCamUpload, new LinearLayout.LayoutParams(0, dp(44), 1.2f));

        FrameLayout.LayoutParams lpCamBot = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpCamBot.gravity = Gravity.BOTTOM;
        cameraOverlay.addView(camBotBar, lpCamBot);

        rootFrame.addView(cameraOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(rootFrame);
        applyBottomBarPosition();
        refreshBottomVoiceBar();
        refreshTitle();
    }

    private void setTopMenuOpen(boolean open) {
        topMenuOpen = open;
        if (topMenuBar != null) topMenuBar.setVisibility(open ? View.VISIBLE : View.GONE);
        if (topFloatPill != null) topFloatPill.setVisibility(open ? View.GONE : View.VISIBLE);
        if (btnTopMenuToggle != null) btnTopMenuToggle.setText(open ? "^" : "v");
    }

    private void refreshCameraOverlayHud() {
        int cnt;
        synchronized (pendingPhotosB64) {
            cnt = pendingPhotosB64.size();
        }
        if (tvCamOverlayCount != null) {
            tvCamOverlayCount.setText(cnt == 0 ? "已拍 0 张（可连拍多张）" : ("已拍 " + cnt + " 张（继续拍或点 √ 选好）"));
        }
        if (btnCamUpload != null) {
            btnCamUpload.setText(cnt > 0 ? ("√ 选好(" + cnt + ")") : "√ 选好");
        }
    }

    private void openCameraOverlay() {
        setTopMenuOpen(false);
        camAutoUploadAfterShot = false;
        if (cameraOverlay != null) {
            cameraOverlay.setVisibility(View.VISIBLE);
        }
        if (camFullSurface != null) {
            camFullSurface.setVisibility(View.VISIBLE);
        }
        refreshCameraOverlayHud();
        if (camFullSurfaceReady) {
            openFullCameraPreview();
        }
    }

    private void closeCameraOverlay() {
        camAutoUploadAfterShot = false;
        releaseCameraNow();
        if (camFullSurface != null) {
            camFullSurface.setVisibility(View.GONE);
        }
        if (cameraOverlay != null) {
            cameraOverlay.setVisibility(View.GONE);
        }
        refreshPhotoBar();
    }

    private void showPhotoNextStepDialog() {
        int cnt;
        synchronized (pendingPhotosB64) {
            cnt = pendingPhotosB64.size();
        }
        if (cnt <= 0) return;
        new AlertDialog.Builder(this)
                .setTitle("已拍好 " + cnt + " 张照片")
                .setMessage("还要讲话补充提问吗？讲话后会自动和照片合并一起发给 AI。")
                .setPositiveButton("讲话一起发", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (!isRecording.get()) {
                            toggleVoiceRecord();
                        }
                    }
                })
                .setNeutralButton("直接发图", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (!pendingPhotosB64.isEmpty()) {
                            sendPrompt("请看图并详细说明内容");
                        }
                    }
                })
                .setNegativeButton("先暂存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        refreshPhotoBar();
                        Toast.makeText(MainActivity.this, "照片已暂存，随时点「点击说话」会一起发送", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void openFullCameraPreview() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = ensureCameraOpened();
                if (!ok) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this, "摄像头打开失败，请确认未在其他软件占用", Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }, "RetroAi-CamFull").start();
    }

    private void triggerOverlayShutter() {
        if (camBusy) {
            Toast.makeText(this, "正在拍照中...", Toast.LENGTH_SHORT).show();
            return;
        }
        camBusy = true;
        final int delaySec = getCamDelaySec();
        final int totalShots = camAutoUploadAfterShot ? 1 : getCamBurstCount();
        if (btnCamShutter != null) btnCamShutter.setText(delaySec > 0 ? (delaySec + "s") : "拍摄中");
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (!ensureCameraOpened()) {
                    camBusy = false;
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (btnCamShutter != null) btnCamShutter.setText("拍照");
                            Toast.makeText(MainActivity.this, "摄像头打开失败", Toast.LENGTH_SHORT).show();
                        }
                    });
                    return;
                }
                if (delaySec > 0) {
                    try { Thread.sleep(delaySec * 1000L); } catch (Throwable ignored) {}
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        takeOverlayShot(1, totalShots);
                    }
                });
            }
        }, "RetroAi-CamShut").start();
    }

    private void takeOverlayShot(final int shotIdx, final int totalShots) {
        final Camera c = activeCamera;
        if (c == null) {
            camBusy = false;
            if (btnCamShutter != null) btnCamShutter.setText("拍照");
            return;
        }
        if (btnCamShutter != null) btnCamShutter.setText(totalShots > 1 ? (shotIdx + "/" + totalShots) : "拍摄中");
        try {
            setShutterStreamsMuted(true);
            c.takePicture(null, null, new Camera.PictureCallback() {
                @Override
                public void onPictureTaken(final byte[] data, Camera camera) {
                    mainHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() { setShutterStreamsMuted(false); }
                    }, 350L);
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            String b64 = compressPhotoToBase64(data);
                            if (b64 != null && b64.length() > 0) {
                                synchronized (pendingPhotosB64) {
                                    if (pendingPhotosB64.size() >= 8) pendingPhotosB64.remove(0);
                                    pendingPhotosB64.add(b64);
                                }
                            }
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    refreshPhotoBar();
                                    refreshCameraOverlayHud();
                                    if (shotIdx < totalShots && activeCamera != null
                                            && cameraOverlay != null && cameraOverlay.getVisibility() == View.VISIBLE) {
                                        try { activeCamera.startPreview(); } catch (Throwable ignored) {}
                                        mainHandler.postDelayed(new Runnable() {
                                            @Override
                                            public void run() {
                                                takeOverlayShot(shotIdx + 1, totalShots);
                                            }
                                        }, 380L);
                                    } else {
                                        camBusy = false;
                                        if (btnCamShutter != null) btnCamShutter.setText("拍照");
                                        if (camAutoUploadAfterShot) {
                                            camAutoUploadAfterShot = false;
                                            closeCameraOverlay();
                                            refreshBottomVoiceBar();
                                            if (!pendingPhotosB64.isEmpty()) {
                                                Toast.makeText(MainActivity.this, "已暂存 " + pendingPhotosB64.size() + " 张图，点「继续讲话」或「直接发送」", Toast.LENGTH_SHORT).show();
                                            }
                                        } else if (activeCamera != null
                                                && cameraOverlay != null && cameraOverlay.getVisibility() == View.VISIBLE) {
                                            try { activeCamera.startPreview(); } catch (Throwable ignored) {}
                                        }
                                    }
                                }
                            });
                        }
                    }, "RetroAi-CamEnc").start();
                }
            });
        } catch (Throwable e) {
            setShutterStreamsMuted(false);
            camBusy = false;
            if (btnCamShutter != null) btnCamShutter.setText("拍照");
            try { if (activeCamera != null) activeCamera.startPreview(); } catch (Throwable ignored) {}
            Toast.makeText(this, "拍照失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private boolean isShowCameraBtn() {
        return prefs.getBoolean("show_camera_btn", true);
    }

    private boolean isCamPrewarmEnabled() {
        return prefs.getBoolean("cam_prewarm_mode", false);
    }

    private int getCamDelaySec() {
        int d = prefs.getInt("cam_delay_sec", 0);
        if (d < 0) d = 0;
        if (d > 3) d = 3;
        return d;
    }

    private int getCamBurstCount() {
        int b = prefs.getInt("cam_burst_count", 1);
        if (b < 1) b = 1;
        if (b > 5) b = 5;
        return b;
    }

    private int getBottomBarPosMode() {
        int p = prefs.getInt("bottom_bar_pos", 0);
        if (p < 0 || p > 3) p = 0;
        return p;
    }

    private void applyBottomBarPosition() {
        if (bottomBarView == null) return;
        int mode = getBottomBarPosMode();
        int padTop = (mode == 0) ? dp(3) : dp(6);
        int padBot = (mode == 0) ? dp(2) : (mode == 1 ? dp(8) : (mode == 2 ? dp(16) : dp(28)));
        int btnH = (mode == 0) ? dp(38) : dp(44);
        bottomBarView.setPadding(dp(6), padTop, dp(6), padBot);
        Button[] allB = new Button[] { btnCamera, btnVoiceCancel, btnVoiceStopKeep, btnVoice, btnStagedSend };
        for (int i = 0; i < allB.length; i++) {
            if (allB[i] != null && allB[i].getLayoutParams() != null) {
                allB[i].getLayoutParams().height = btnH;
                allB[i].requestLayout();
            }
        }
    }

    private void refreshPhotoBar() {
        if (photoBar == null || tvPhotoStatus == null) return;
        if (pendingPhotosB64.isEmpty()) {
            photoBar.setVisibility(View.GONE);
            return;
        }
        tvPhotoStatus.setText("已拍 " + pendingPhotosB64.size() + " 张照片（说话提问自动附图）");
        photoBar.setVisibility(View.VISIBLE);
    }

    private synchronized void releaseCameraNow() {
        setShutterStreamsMuted(false);
        camBusy = false;
        Camera c = activeCamera;
        activeCamera = null;
        if (c != null) {
            try { c.stopPreview(); } catch (Throwable ignored) {}
            try { c.release(); } catch (Throwable ignored) {}
        }
    }

    private synchronized boolean ensureCameraOpened() {
        if (activeCamera != null) return true;
        if (!camSurfaceReady || camSurfaceHolder == null) return false;
        try {
            Camera c = Camera.open();
            if (c == null) return false;
            try {
                Camera.Parameters p = c.getParameters();
                p.setJpegQuality(72);
                try { p.setRotation(90); } catch (Throwable ignoredRot) {}
                try { p.set("shutter-sound", "0"); } catch (Throwable ignored2) {}
                try { p.set("camera-shutter-sound", "0"); } catch (Throwable ignored2) {}
                c.setParameters(p);
            } catch (Throwable ignored) {}
            try { c.setDisplayOrientation(90); } catch (Throwable ignored) {}
            c.setPreviewDisplay(camSurfaceHolder);
            c.startPreview();
            activeCamera = c;
            return true;
        } catch (Throwable e) {
            releaseCameraNow();
            return false;
        }
    }

    private void startCameraPrewarm() {
        if (!isCamPrewarmEnabled() || !isShowCameraBtn()) return;
        if (!camSurfaceReady) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                ensureCameraOpened();
            }
        }, "RetroAi-CamPre").start();
    }

    private void triggerCameraCapture() {
        if (camBusy) {
            Toast.makeText(this, "正在拍照中...", Toast.LENGTH_SHORT).show();
            return;
        }
        camBusy = true;
        final int delaySec = getCamDelaySec();
        final int totalShots = getCamBurstCount();
        final boolean keepPrewarm = isCamPrewarmEnabled();
        if (btnCamera != null) btnCamera.setText(delaySec > 0 ? (delaySec + "s") : "拍摄");

        new Thread(new Runnable() {
            @Override
            public void run() {
                if (!ensureCameraOpened()) {
                    camBusy = false;
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (btnCamera != null) btnCamera.setText("拍照");
                            Toast.makeText(MainActivity.this, "摄像头打开失败，请确认未在其他软件占用", Toast.LENGTH_SHORT).show();
                        }
                    });
                    return;
                }
                long waitMs = delaySec > 0 ? (delaySec * 1000L) : (keepPrewarm ? 80L : 450L);
                try { Thread.sleep(waitMs); } catch (Throwable ignored) {}
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        takeNextBurstShot(1, totalShots, keepPrewarm);
                    }
                });
            }
        }, "RetroAi-CamOpen").start();
    }

    private void takeNextBurstShot(final int shotIdx, final int totalShots, final boolean keepPrewarm) {
        final Camera c = activeCamera;
        if (c == null) {
            camBusy = false;
            if (btnCamera != null) btnCamera.setText("拍照");
            return;
        }
        if (btnCamera != null) btnCamera.setText(totalShots > 1 ? (shotIdx + "/" + totalShots) : "拍摄");
        try {
            setShutterStreamsMuted(true);
            c.takePicture(null, null, new Camera.PictureCallback() {
                @Override
                public void onPictureTaken(final byte[] data, Camera camera) {
                    mainHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() { setShutterStreamsMuted(false); }
                    }, 350L);
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            String b64 = compressPhotoToBase64(data);
                            if (b64 != null && b64.length() > 0) {
                                synchronized (pendingPhotosB64) {
                                    if (pendingPhotosB64.size() >= 6) pendingPhotosB64.remove(0);
                                    pendingPhotosB64.add(b64);
                                }
                            }
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    refreshPhotoBar();
                                    if (shotIdx < totalShots && activeCamera != null) {
                                        try { activeCamera.startPreview(); } catch (Throwable ignored) {}
                                        mainHandler.postDelayed(new Runnable() {
                                            @Override
                                            public void run() {
                                                takeNextBurstShot(shotIdx + 1, totalShots, keepPrewarm);
                                            }
                                        }, 420L);
                                    } else {
                                        if (keepPrewarm && activeCamera != null) {
                                            try { activeCamera.startPreview(); } catch (Throwable ignored) {}
                                        } else {
                                            releaseCameraNow();
                                        }
                                        camBusy = false;
                                        if (btnCamera != null) btnCamera.setText("拍照");
                                        Toast.makeText(MainActivity.this, "拍照完成（共 " + pendingPhotosB64.size() + " 张）", Toast.LENGTH_SHORT).show();
                                    }
                                }
                            });
                        }
                    }, "RetroAi-CamEnc").start();
                }
            });
        } catch (Throwable e) {
            releaseCameraNow();
            camBusy = false;
            if (btnCamera != null) btnCamera.setText("拍照");
            Toast.makeText(this, "拍照失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private String compressPhotoToBase64(byte[] jpegBytes) {
        if (jpegBytes == null || jpegBytes.length == 0) return "";
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length, opts);
            int maxDim = Math.max(opts.outWidth, opts.outHeight);
            int sample = 1;
            while (maxDim / sample > 800) sample *= 2;
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            Bitmap bmp = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length, opts);
            if (bmp == null) return "";
            if (bmp.getWidth() > bmp.getHeight()) {
                try {
                    Matrix mx = new Matrix();
                    mx.postRotate(90f);
                    Bitmap rot = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), mx, true);
                    if (rot != null && rot != bmp) {
                        bmp.recycle();
                        bmp = rot;
                    }
                } catch (Throwable ignoredRot) {}
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 72, bos);
            bmp.recycle();
            return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
        } catch (Throwable e) {
            return "";
        }
    }

    private Button makeTopBtnLight(String text, String fillHex, String strokeHex, String textHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.parseColor(textHex));
        b.setBackgroundDrawable(makeRoundedBg(fillHex, strokeHex, 6));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setPadding(dp(10), dp(2), dp(10), dp(2));
        return b;
    }

    private Button makeTopBtn(String text, String hexBg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setBackgroundDrawable(makeRoundedBg(hexBg, null, 6));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setPadding(dp(8), dp(4), dp(8), dp(4));
        return b;
    }

    private Button makeSmallBtn(String text, String hexBg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.parseColor(hexBg));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        b.setPadding(dp(8), dp(4), dp(8), dp(4));
        return b;
    }

    private String getModel() {
        return prefs.getString("model", DEFAULT_MODEL);
    }

    private int getFontScalePct() {
        int v = prefs.getInt("font_scale_pct", 100);
        if (v < 60) v = 60;
        if (v > 180) v = 180;
        return v;
    }

    private int getBodyWeightPct() {
        int v = prefs.getInt("body_weight_pct", -1);
        if (v < 0) {
            int oldM = prefs.getInt("font_weight_mode", 0);
            v = oldM == 2 ? 180 : (oldM == 1 ? 140 : 100);
        }
        if (v < 100) v = 100;
        if (v > 350) v = 350;
        return v;
    }

    private int getBoldFontScalePct() {
        int v = prefs.getInt("bold_font_scale_pct", 110);
        if (v < 70) v = 70;
        if (v > 200) v = 200;
        return v;
    }

    private int getBoldWeightPct() {
        int v = prefs.getInt("bold_weight_pct", -1);
        if (v < 0) {
            int oldM = prefs.getInt("bold_weight_mode", 2);
            v = oldM == 0 ? 100 : (oldM == 1 ? 160 : 200);
        }
        if (v < 100) v = 100;
        if (v > 400) v = 400;
        return v;
    }

    private static void applyWeightPctToPaint(Paint p, int weightPct) {
        if (p == null) return;
        p.setFakeBoldText(false);
        if (weightPct <= 100) {
            p.setStyle(Paint.Style.FILL);
            p.setStrokeWidth(0f);
        } else {
            float extra = (weightPct - 100) / 100.0f;
            float stroke = extra * p.getTextSize() * 0.032f;
            p.setStyle(Paint.Style.FILL_AND_STROKE);
            p.setStrokeWidth(stroke);
        }
    }

    private static class BoldWeightSpan extends CharacterStyle {
        private final int weightPct;
        private final int color;

        BoldWeightSpan(int weightPct, int color) {
            this.weightPct = weightPct;
            this.color = color;
        }

        @Override
        public void updateDrawState(TextPaint tp) {
            tp.setColor(color);
            applyWeightPctToPaint(tp, weightPct);
        }
    }

    private int getBgColorIdx() {
        int idx = prefs.getInt("bg_color_idx", 1);
        if (idx < 0 || idx >= BG_COLOR_PRESETS.length) idx = 1;
        return idx;
    }

    private String getBgPageHex() {
        return BG_COLOR_PRESETS[getBgColorIdx()][1];
    }

    private String getBgBubbleHex() {
        return BG_COLOR_PRESETS[getBgColorIdx()][2];
    }

    private String getBgBorderHex() {
        return BG_COLOR_PRESETS[getBgColorIdx()][3];
    }

    private int getBodyColorIdx() {
        int idx = prefs.getInt("body_color_idx", 1);
        if (idx < 0 || idx >= BODY_COLOR_OPTIONS.length) idx = 1;
        return idx;
    }

    private String getBodyColorHex() {
        return BODY_COLOR_OPTIONS[getBodyColorIdx()][1];
    }

    private int getBoldColorIdx() {
        int idx = prefs.getInt("bold_color_idx", 0);
        if (idx < 0 || idx >= BOLD_COLOR_OPTIONS.length) idx = 0;
        return idx;
    }

    private String getBoldColorHex() {
        return BOLD_COLOR_OPTIONS[getBoldColorIdx()][1];
    }

    private boolean isScrollNearBottom() {
        if (scrollChat == null || chatContainer == null) return true;
        int diff = chatContainer.getBottom() - (scrollChat.getHeight() + scrollChat.getScrollY());
        return diff <= dp(42);
    }

    private int getRecDurationSec() {
        int sec = prefs.getInt("rec_duration_sec", 1);
        if (sec < 0) sec = 0;
        if (sec > 3) sec = 3;
        return sec;
    }

    private int getRecTailDelaySec() {
        int sec = prefs.getInt("rec_tail_delay_sec", 1);
        if (sec < 0) sec = 0;
        if (sec > 2) sec = 2;
        return sec;
    }

    private int getRecEngineMode() {
        int m = prefs.getInt("rec_engine_mode", 0);
        if (m < 0 || m > 2) m = 0;
        return m;
    }

    private int getMicSensitivityLevel() {
        int lv = prefs.getInt("mic_sensitivity_level", 3);
        if (lv < 1) lv = 1;
        if (lv > 5) lv = 5;
        return lv;
    }

    private boolean isHideUserMsgsEnabled() {
        return prefs.getBoolean("allow_hide_user_msgs", true);
    }

    private int getVoicePanelHeightPct() {
        int pct = prefs.getInt("voice_panel_height_pct", 66);
        if (pct < 20) pct = 20;
        if (pct > 80) pct = 80;
        return pct;
    }

    private byte[] applyMicGain(byte[] pcm, int level) {
        if (pcm == null || pcm.length < 4) return pcm;
        int idx = Math.max(0, Math.min(4, level - 1));
        float sensMult = MIC_SENS_GAINS[idx];
        int nSamples = pcm.length / 2;
        float[] filt = new float[nSamples];

        // 1. 高通滤波：去除旧机麦克风直流偏置与 50Hz 低频嗡嗡声
        float prevX = 0f;
        float prevY = 0f;
        float maxAbs = 1f;
        for (int i = 0; i < nSamples; i++) {
            int lo = pcm[i * 2] & 0xFF;
            int hi = pcm[i * 2 + 1];
            float x = (float) ((short) ((hi << 8) | lo));
            float y = 0.96f * (prevY + x - prevX);
            prevX = x;
            prevY = y;
            filt[i] = y;
            float a = Math.abs(y);
            if (a > maxAbs) maxAbs = a;
        }
        lastClipPeak = (int) maxAbs;

        // 2. 分帧计算能量 (20ms/帧)，裁剪首尾长静音（根治 Whisper 幻觉“感谢观看”）
        int frameLen = Math.max(160, recSampleRate / 50);
        int nFrames = Math.max(1, nSamples / frameLen);
        float[] frameRms = new float[nFrames];
        float maxFrameRms = 1f;
        for (int f = 0; f < nFrames; f++) {
            int s0 = f * frameLen;
            int s1 = Math.min(nSamples, s0 + frameLen);
            double sumSq = 0.0;
            for (int i = s0; i < s1; i++) {
                double v = filt[i];
                sumSq += v * v;
            }
            float rms = (float) Math.sqrt(sumSq / Math.max(1, s1 - s0));
            frameRms[f] = rms;
            if (rms > maxFrameRms) maxFrameRms = rms;
        }

        // 用 90 分位帧能量（非单点点击爆音）决定增益，避免手指点屏瞬间把整段人声压成蚊子声
        float[] sortedRms = new float[nFrames];
        System.arraycopy(frameRms, 0, sortedRms, 0, nFrames);
        java.util.Arrays.sort(sortedRms);
        float p90Rms = sortedRms[Math.min(nFrames - 1, (int) (nFrames * 0.90f))];
        float noiseEst = sortedRms[Math.min(nFrames - 1, (int) (nFrames * 0.15f))];
        float speechThresh = Math.max(110f, Math.max(noiseEst * 2.2f, p90Rms * 0.16f));

        int firstSpeech = 0;
        int lastSpeech = nFrames - 1;
        boolean foundSpeech = false;
        for (int f = 0; f < nFrames; f++) {
            if (frameRms[f] >= speechThresh) {
                if (!foundSpeech) firstSpeech = f;
                lastSpeech = f;
                foundSpeech = true;
            }
        }
        int startSample = 0;
        int endSample = nSamples;
        if (foundSpeech && nFrames > 25) {
            int padFrames = 14; // 前后各留 ~280ms 自然气口，绝不切字
            startSample = Math.max(0, (firstSpeech - padFrames) * frameLen);
            endSample = Math.min(nSamples, (lastSpeech + padFrames + 1) * frameLen);
            if (endSample - startSample < frameLen * 15) {
                startSample = 0;
                endSample = nSamples;
            }
        }

        // 3. 基于有效人声 RMS 自动归一化增益 + 软限幅（不吞字、不爆音）
        float targetRms = 4200f + idx * 900f; // 1档:4200 .. 5档:7800
        float refRms = Math.max(180f, p90Rms);
        float autoGain = targetRms / refRms;
        float maxAllowedGain = 4.0f * sensMult;
        float finalGain = Math.min(autoGain, maxAllowedGain);
        if (finalGain < 0.45f) finalGain = 0.45f;

        int outLen = endSample - startSample;
        byte[] out = new byte[outLen * 2];
        for (int i = 0; i < outLen; i++) {
            float s = filt[startSample + i] * finalGain;
            if (s > 24000f) {
                s = 24000f + (s - 24000f) * 0.18f;
            } else if (s < -24000f) {
                s = -24000f + (s + 24000f) * 0.18f;
            }
            int iv = (int) s;
            if (iv > 32767) iv = 32767;
            else if (iv < -32768) iv = -32768;
            out[i * 2] = (byte) (iv & 0xFF);
            out[i * 2 + 1] = (byte) ((iv >> 8) & 0xFF);
        }
        return out;
    }

    private static boolean isWhisperHallucination(String txt) {
        if (txt == null) return true;
        String clean = txt.replaceAll("[\\s。，,！？!?.…~～「」『』【】()（）]", "").toLowerCase(Locale.US);
        if (clean.length() == 0) return true;
        String[] bad = new String[] {
                "感谢观看", "谢谢观看", "感谢收看", "谢谢收看", "感谢您的观看", "谢谢大家观看",
                "请不吝点赞订阅转发打赏支持明镜与点点栏目", "请不吝点赞", "字幕由", "字幕提供",
                "thankyouforwatching", "thanksforwatching", "subtitlesby", "mingpaocanada"
        };
        for (int i = 0; i < bad.length; i++) {
            if (clean.equals(bad[i]) || (clean.length() <= 14 && clean.contains(bad[i]))) {
                return true;
            }
        }
        return false;
    }

    private String getVoiceBtnIdleLabel() {
        return "点击说话";
    }

    private void showRecDurationPickerDialog() {
        int cur = getRecDurationSec();
        int checked = 0;
        for (int i = 0; i < REC_DURATION_OPTIONS.length; i++) {
            if (REC_DURATION_OPTIONS[i] == cur) {
                checked = i;
                break;
            }
        }
        new AlertDialog.Builder(this)
            .setTitle("选择语音预录补发时长（点选即生效）")
            .setSingleChoiceItems(REC_DURATION_LABELS, checked, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    int sec = REC_DURATION_OPTIONS[which];
                    prefs.edit().putInt("rec_duration_sec", sec).commit();
                    if (sec > 0) {
                        startPreRollStandby();
                    } else {
                        stopPreRollStandby();
                    }
                    refreshBottomVoiceBar();
                    dialog.dismiss();
                    Toast.makeText(MainActivity.this, "已设为：" + REC_DURATION_LABELS[which], Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private void startPreRollStandby() {
        if (getRecDurationSec() <= 0 || getRecEngineMode() == 1) {
            stopPreRollStandby();
            return;
        }
        if (preRollWant.get() && preRollThread != null && preRollThread.isAlive()) return;
        preRollWant.set(true);
        preRollThread = new Thread(new Runnable() {
            @Override
            public void run() {
                int[][] candidates = new int[][] {
                        {16000, MediaRecorder.AudioSource.MIC},
                        {8000, MediaRecorder.AudioSource.MIC},
                        {16000, MediaRecorder.AudioSource.DEFAULT},
                        {8000, MediaRecorder.AudioSource.DEFAULT}
                };
                AudioRecord ar = null;
                int activeRate = 16000;
                int activeBuf = 4096;
                for (int i = 0; i < candidates.length && preRollWant.get(); i++) {
                    int rate = candidates[i][0];
                    int src = candidates[i][1];
                    int minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    if (minBuf <= 0) minBuf = 4096;
                    int bufSize = Math.max(minBuf * 2, 4096);
                    AudioRecord cand = null;
                    try {
                        cand = new AudioRecord(src, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                        if (cand.getState() != AudioRecord.STATE_INITIALIZED) {
                            cand.release();
                            continue;
                        }
                        cand.startRecording();
                        byte[] probe = new byte[Math.min(bufSize, 2048)];
                        int got = 0;
                        for (int p = 0; p < 3 && preRollWant.get(); p++) {
                            int r = cand.read(probe, 0, probe.length);
                            if (r > 0) { got = r; break; }
                            try { Thread.sleep(25L); } catch (Throwable ignored) {}
                        }
                        if (got > 0) {
                            ar = cand;
                            activeRate = rate;
                            activeBuf = bufSize;
                            break;
                        }
                        try { cand.stop(); } catch (Throwable ignored) {}
                        try { cand.release(); } catch (Throwable ignored) {}
                    } catch (Throwable ignored) {
                        if (cand != null) { try { cand.release(); } catch (Throwable ignored2) {} }
                    }
                }
                if (ar == null) {
                    preRollLive = false;
                    return;
                }
                activePreRollAr = ar;
                int ringBytes = activeRate * 2 * 10; // 最多缓存 10 秒 16-bit PCM
                synchronized (preRollLock) {
                    preRollSampleRate = activeRate;
                    preRollRing = new byte[ringBytes];
                    preRollWritePos = 0;
                    preRollFilled = 0;
                }
                preRollLive = true;
                byte[] chunk = new byte[Math.min(activeBuf, 4096)];
                int maxActiveBytes = activeRate * 2 * 65;
                try {
                    while (preRollWant.get() && serverRunning) {
                        int n = ar.read(chunk, 0, chunk.length);
                        if (n <= 0) {
                            try { Thread.sleep(15L); } catch (Throwable ignored) {}
                            continue;
                        }
                        if (isRecording.get() && recUsedPreRoll) {
                            synchronized (recLock) {
                                if (pcmBuf != null && pcmBuf.size() < maxActiveBytes) {
                                    pcmBuf.write(chunk, 0, n);
                                }
                            }
                        } else {
                            synchronized (preRollLock) {
                                if (preRollRing != null) {
                                    int cap = preRollRing.length;
                                    int first = Math.min(n, cap - preRollWritePos);
                                    System.arraycopy(chunk, 0, preRollRing, preRollWritePos, first);
                                    if (n > first) {
                                        System.arraycopy(chunk, first, preRollRing, 0, n - first);
                                    }
                                    preRollWritePos = (preRollWritePos + n) % cap;
                                    preRollFilled = Math.min(cap, preRollFilled + n);
                                }
                            }
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    preRollLive = false;
                    if (activePreRollAr == ar) activePreRollAr = null;
                    try { ar.stop(); } catch (Throwable ignored) {}
                    try { ar.release(); } catch (Throwable ignored) {}
                }
            }
        }, "RetroAi-PreRoll");
        preRollThread.start();
    }

    private void stopPreRollStandby() {
        preRollWant.set(false);
        preRollLive = false;
        AudioRecord ar = activePreRollAr;
        activePreRollAr = null;
        if (ar != null) {
            try { ar.stop(); } catch (Throwable ignored) {}
            try { ar.release(); } catch (Throwable ignored) {}
        }
        Thread t = preRollThread;
        preRollThread = null;
        if (t != null) {
            try { t.join(600L); } catch (Throwable ignored) {}
        }
    }

    private byte[] copyPreRollBytes(int preSec) {
        if (preSec <= 0) return new byte[0];
        synchronized (preRollLock) {
            if (preRollRing == null || preRollFilled <= 0) return new byte[0];
            int want = Math.min(preRollFilled, preRollSampleRate * 2 * preSec);
            want = want & ~1;
            if (want <= 0) return new byte[0];
            byte[] out = new byte[want];
            int cap = preRollRing.length;
            int start = (preRollWritePos - want + cap) % cap;
            int first = Math.min(want, cap - start);
            System.arraycopy(preRollRing, start, out, 0, first);
            if (want > first) {
                System.arraycopy(preRollRing, 0, out, first, want - first);
            }
            return out;
        }
    }

    private void applyBubbleFontStyle(TextView tv) {
        float sp = 15.0f * (getFontScalePct() / 100.0f);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTypeface(Typeface.DEFAULT);
        applyWeightPctToPaint(tv.getPaint(), getBodyWeightPct());
        tv.invalidate();
    }

    private void refreshAllBubbleStyles() {
        if (rootLayout != null) rootLayout.setBackgroundColor(Color.parseColor(getBgPageHex()));
        if (scrollChat != null) scrollChat.setBackgroundColor(Color.parseColor(getBgPageHex()));
        if (chatContainer == null) return;
        int prevScrollY = scrollChat != null ? scrollChat.getScrollY() : 0;
        if (history.size() > 0 && !isAiReplying) {
            chatContainer.removeAllViews();
            for (int i = 0; i < history.size(); i++) {
                String[] pair = history.get(i);
                addBubble(pair[1], "user".equals(pair[0]));
            }
            if (scrollChat != null) {
                final int sy = prevScrollY;
                scrollChat.post(new Runnable() {
                    @Override public void run() { scrollChat.scrollTo(0, sy); }
                });
            }
            return;
        }
        if (liveHasSampleBubble && history.size() == 0) {
            chatContainer.removeAllViews();
            addBubble("这是实时样式预览：普通正文效果，以及 **加粗重点文字效果**。你可以直接在下方微调大小、粗细百分比和颜色，满意后点保存。", false);
            return;
        }
        for (int i = 0; i < chatContainer.getChildCount(); i++) {
            View child = chatContainer.getChildAt(i);
            if (child instanceof TextView && "bubble".equals(child.getTag())) {
                applyBubbleFontStyle((TextView) child);
            }
        }
    }

    private CharSequence formatRichText(String raw) {
        return formatRichTextWithStyle(raw, getFontScalePct(), getBoldFontScalePct(), getBoldWeightPct(), getBoldColorHex());
    }

    private void appendInlineRich(SpannableStringBuilder ssb, String line, float relSize, int boldWeightPct, int boldCol, boolean darkBg) {
        int idx = 0;
        int len = line.length();
        while (idx < len) {
            int bPos = line.indexOf("**", idx);
            int cPos = line.indexOf('`', idx);
            int nextPos = -1;
            boolean isCode = false;
            if (bPos >= 0 && (cPos < 0 || bPos < cPos)) {
                nextPos = bPos;
                isCode = false;
            } else if (cPos >= 0) {
                nextPos = cPos;
                isCode = true;
            }
            if (nextPos < 0) {
                ssb.append(line.substring(idx));
                break;
            }
            if (nextPos > idx) {
                ssb.append(line.substring(idx, nextPos));
            }
            if (isCode) {
                int end = line.indexOf('`', nextPos + 1);
                if (end < 0) {
                    ssb.append(line.substring(nextPos));
                    break;
                }
                int s0 = ssb.length();
                ssb.append(line.substring(nextPos + 1, end));
                int s1 = ssb.length();
                if (s1 > s0) {
                    ssb.setSpan(new TypefaceSpan("monospace"), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new BackgroundColorSpan(Color.parseColor(darkBg ? "#334155" : "#E2E8F0")), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new ForegroundColorSpan(Color.parseColor(darkBg ? "#E2E8F0" : "#0F172A")), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                idx = end + 1;
            } else {
                int end = line.indexOf("**", nextPos + 2);
                if (end < 0) {
                    ssb.append(line.substring(nextPos));
                    break;
                }
                int s0 = ssb.length();
                ssb.append(line.substring(nextPos + 2, end));
                int s1 = ssb.length();
                if (s1 > s0) {
                    if (Math.abs(relSize - 1.0f) > 0.02f) {
                        ssb.setSpan(new RelativeSizeSpan(relSize), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                    ssb.setSpan(new BoldWeightSpan(boldWeightPct, boldCol), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                idx = end + 2;
            }
        }
    }

    private CharSequence formatRichTextWithStyle(String raw, int bodyPct, int boldPct, int boldWeightPct, String boldColorHex) {
        if (raw == null || raw.length() == 0) return "";
        SpannableStringBuilder ssb = new SpannableStringBuilder();
        float relSize = (float) boldPct / Math.max(40f, (float) bodyPct);
        int boldCol = (boldColorHex != null && boldColorHex.length() > 0) ? Color.parseColor(boldColorHex) : Color.BLACK;
        boolean darkBg = (getBgColorIdx() == BG_COLOR_PRESETS.length - 1);
        String[] lines = raw.replace("\r\n", "\n").split("\n", -1);
        boolean inCode = false;
        for (int i = 0; i < lines.length; i++) {
            String ln = lines[i];
            String trimmed = ln.trim();
            if (trimmed.startsWith("```")) {
                if (!inCode) {
                    inCode = true;
                    String lang = trimmed.substring(3).trim();
                    if (lang.length() > 0) {
                        if (ssb.length() > 0 && ssb.charAt(ssb.length() - 1) != '\n') ssb.append('\n');
                        int s0 = ssb.length();
                        ssb.append("[" + lang + "]");
                        int s1 = ssb.length();
                        ssb.setSpan(new RelativeSizeSpan(0.82f), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        ssb.setSpan(new ForegroundColorSpan(Color.parseColor("#64748B")), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        ssb.append('\n');
                    }
                } else {
                    inCode = false;
                    if (i < lines.length - 1) ssb.append('\n');
                }
                continue;
            }
            if (inCode) {
                int s0 = ssb.length();
                ssb.append("  ").append(ln);
                int s1 = ssb.length();
                if (s1 > s0) {
                    ssb.setSpan(new TypefaceSpan("monospace"), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new RelativeSizeSpan(0.92f), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new BackgroundColorSpan(Color.parseColor(darkBg ? "#1E293B" : "#EDF2F7")), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new ForegroundColorSpan(Color.parseColor(darkBg ? "#E2E8F0" : "#0F172A")), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (i < lines.length - 1) ssb.append('\n');
                continue;
            }
            if (trimmed.equals("【思考过程】") || trimmed.equals("【回答】")) {
                int s0 = ssb.length();
                ssb.append(trimmed);
                int s1 = ssb.length();
                ssb.setSpan(new RelativeSizeSpan(0.86f), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new ForegroundColorSpan(Color.parseColor(trimmed.equals("【思考过程】") ? "#64748B" : "#0D9488")), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new StyleSpan(Typeface.BOLD), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (i < lines.length - 1) ssb.append('\n');
                continue;
            }
            if (trimmed.startsWith("### ") || trimmed.startsWith("## ") || trimmed.startsWith("# ")) {
                int cut = trimmed.indexOf(' ') + 1;
                String hText = trimmed.substring(cut).trim();
                int s0 = ssb.length();
                appendInlineRich(ssb, hText, relSize, boldWeightPct, boldCol, darkBg);
                int s1 = ssb.length();
                if (s1 > s0) {
                    ssb.setSpan(new RelativeSizeSpan(Math.max(1.06f, relSize)), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new BoldWeightSpan(boldWeightPct, boldCol), s0, s1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (i < lines.length - 1) ssb.append('\n');
                continue;
            }
            appendInlineRich(ssb, ln, relSize, boldWeightPct, boldCol, darkBg);
            if (i < lines.length - 1) ssb.append('\n');
        }
        return ssb;
    }

    private static final String[] LIVE_TUNE_TAB_NAMES = new String[] {
        "背景色", "正文大小", "正文粗细", "正文颜色", "加粗大小", "加粗粗细", "加粗颜色"
    };

    private void openLiveTuneBar(int mode) {
        liveTuneMode = mode;
        liveBackupVals = new int[] {
            getBgColorIdx(), getFontScalePct(), getBodyWeightPct(),
            getBodyColorIdx(), getBoldFontScalePct(), getBoldWeightPct(), getBoldColorIdx()
        };
        if (history.size() == 0) {
            liveHasSampleBubble = true;
            refreshAllBubbleStyles();
        }
        if (bottomBarView != null) bottomBarView.setVisibility(View.GONE);
        if (liveTuneBar != null) liveTuneBar.setVisibility(View.VISIBLE);
        renderLiveTuneBar();
    }

    private void saveLiveTuneCurrent() {
        // 当前调整已实时写入 prefs，点「保存」即确认锁定当前值并更新撤销基准，留在主界面可继续点下面切其他项
        liveBackupVals = new int[] {
            getBgColorIdx(), getFontScalePct(), getBodyWeightPct(),
            getBodyColorIdx(), getBoldFontScalePct(), getBoldWeightPct(), getBoldColorIdx()
        };
        Toast.makeText(this, "已保存！可继续点下方切换其他项，或点「退出」返回", Toast.LENGTH_SHORT).show();
    }

    private void closeLiveTuneBar(boolean keepSaved) {
        if (!keepSaved && liveBackupVals != null && liveBackupVals.length == 7) {
            prefs.edit()
                .putInt("bg_color_idx", liveBackupVals[0])
                .putInt("font_scale_pct", liveBackupVals[1])
                .putInt("body_weight_pct", liveBackupVals[2])
                .putInt("body_color_idx", liveBackupVals[3])
                .putInt("bold_font_scale_pct", liveBackupVals[4])
                .putInt("bold_weight_pct", liveBackupVals[5])
                .putInt("bold_color_idx", liveBackupVals[6])
                .commit();
        }
        liveTuneMode = -1;
        if (liveHasSampleBubble && history.size() == 0) {
            liveHasSampleBubble = false;
            if (chatContainer != null) chatContainer.removeAllViews();
        }
        if (liveTuneBar != null) liveTuneBar.setVisibility(View.GONE);
        if (bottomBarView != null) bottomBarView.setVisibility(View.VISIBLE);
        refreshAllBubbleStyles();
    }

    private void renderLiveTuneBar() {
        if (liveTuneBar == null || liveTuneControlsBox == null || liveTuneTabsRow == null) return;
        liveTuneControlsBox.removeAllViews();
        liveTuneTabsRow.removeAllViews();

        // 底部 7 项快捷切换条（调完保存一个，直接点下一个想调的项）
        for (int i = 0; i < LIVE_TUNE_TAB_NAMES.length; i++) {
            final int tabIdx = i;
            Button tb = makeSmallBtn(LIVE_TUNE_TAB_NAMES[i], liveTuneMode == i ? "#2563EB" : "#64748B");
            tb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    liveTuneMode = tabIdx;
                    renderLiveTuneBar();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28));
            if (i > 0) lp.leftMargin = dp(4);
            liveTuneTabsRow.addView(tb, lp);
        }

        if (liveTuneMode == 0) {
            int cur = getBgColorIdx();
            tvLiveTuneTitle.setText("背景颜色：" + BG_COLOR_PRESETS[cur][0]);
            HorizontalScrollView hsv = new HorizontalScrollView(this);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < BG_COLOR_PRESETS.length; i++) {
                final int idx = i;
                Button b = makeSmallBtn(BG_COLOR_PRESETS[i][0], cur == i ? "#2563EB" : "#475569");
                b.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        prefs.edit().putInt("bg_color_idx", idx).commit();
                        refreshAllBubbleStyles();
                        renderLiveTuneBar();
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
                if (i > 0) lp.leftMargin = dp(4);
                row.addView(b, lp);
            }
            hsv.addView(row);
            liveTuneControlsBox.addView(hsv);
        } else if (liveTuneMode == 1) {
            int cur = getFontScalePct();
            tvLiveTuneTitle.setText("普通正文大小：" + cur + "%");
            addLivePctStepperRow(liveTuneControlsBox, "font_scale_pct", cur, 60, 180, 100, new int[]{-10, -5, 0, 5, 10}, "#1A73E8");
        } else if (liveTuneMode == 2) {
            int cur = getBodyWeightPct();
            tvLiveTuneTitle.setText("普通正文粗细：" + cur + "%");
            addLivePctStepperRow(liveTuneControlsBox, "body_weight_pct", cur, 100, 350, 100, new int[]{-20, -10, 0, 10, 20}, "#7C3AED");
        } else if (liveTuneMode == 3) {
            int cur = getBodyColorIdx();
            tvLiveTuneTitle.setText("普通正文颜色：" + BODY_COLOR_OPTIONS[cur][0]);
            HorizontalScrollView hsv = new HorizontalScrollView(this);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < BODY_COLOR_OPTIONS.length; i++) {
                final int idx = i;
                Button b = makeSmallBtn(BODY_COLOR_OPTIONS[i][0], cur == i ? "#1A73E8" : "#475569");
                b.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        prefs.edit().putInt("body_color_idx", idx).commit();
                        refreshAllBubbleStyles();
                        renderLiveTuneBar();
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
                if (i > 0) lp.leftMargin = dp(4);
                row.addView(b, lp);
            }
            hsv.addView(row);
            liveTuneControlsBox.addView(hsv);
        } else if (liveTuneMode == 4) {
            int cur = getBoldFontScalePct();
            tvLiveTuneTitle.setText("加粗重点字大小：" + cur + "%");
            addLivePctStepperRow(liveTuneControlsBox, "bold_font_scale_pct", cur, 70, 200, 110, new int[]{-10, -5, 0, 5, 10}, "#0D9488");
        } else if (liveTuneMode == 5) {
            int cur = getBoldWeightPct();
            tvLiveTuneTitle.setText("加粗重点字粗细：" + cur + "%");
            addLivePctStepperRow(liveTuneControlsBox, "bold_weight_pct", cur, 100, 400, 180, new int[]{-20, -10, 0, 10, 20}, "#0F766E");
        } else if (liveTuneMode == 6) {
            int cur = getBoldColorIdx();
            tvLiveTuneTitle.setText("加粗重点字颜色：" + BOLD_COLOR_OPTIONS[cur][0]);
            HorizontalScrollView hsv = new HorizontalScrollView(this);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < BOLD_COLOR_OPTIONS.length; i++) {
                final int idx = i;
                Button b = makeSmallBtn(BOLD_COLOR_OPTIONS[i][0], cur == i ? "#0D9488" : "#475569");
                b.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        prefs.edit().putInt("bold_color_idx", idx).commit();
                        refreshAllBubbleStyles();
                        renderLiveTuneBar();
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
                if (i > 0) lp.leftMargin = dp(4);
                row.addView(b, lp);
            }
            hsv.addView(row);
            liveTuneControlsBox.addView(hsv);
        }
    }

    private void addLivePctStepperRow(LinearLayout parent, final String prefKey, final int curVal, final int minVal, final int maxVal, final int defVal, int[] deltas, String accentHex) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < deltas.length; i++) {
            final int d = deltas[i];
            String lbl = d == 0 ? (defVal + "%") : (d > 0 ? ("+" + d + "%") : (d + "%"));
            Button b = makeSmallBtn(lbl, d == 0 ? "#475569" : accentHex);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    int nv = (d == 0) ? defVal : Math.max(minVal, Math.min(maxVal, curVal + d));
                    prefs.edit().putInt(prefKey, nv).commit();
                    refreshAllBubbleStyles();
                    renderLiveTuneBar();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1f);
            if (i > 0) lp.leftMargin = dp(4);
            row.addView(b, lp);
        }
        parent.addView(row);
    }

    private void refreshTitle() {
        tvTitle.setText(getModel());
    }

    private File getSessionsFile() {
        return new File(getFilesDir(), "chat_sessions.json");
    }

    private JSONArray loadAllSessions() {
        try {
            File f = getSessionsFile();
            if (!f.exists()) return new JSONArray();
            FileInputStream fis = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
            fis.close();
            String s = new String(bos.toByteArray(), "UTF-8").trim();
            if (s.startsWith("[")) return new JSONArray(s);
        } catch (Throwable ignored) {}
        return new JSONArray();
    }

    private void writeAllSessions(JSONArray arr) {
        try {
            FileOutputStream fos = new FileOutputStream(getSessionsFile());
            fos.write(arr.toString().getBytes("UTF-8"));
            fos.flush();
            fos.close();
        } catch (Throwable ignored) {}
    }

    private void saveCurrentSession() {
        if (history.size() == 0) return;
        if (currentSessionId == null || currentSessionId.length() == 0) {
            currentSessionId = "s_" + System.currentTimeMillis();
        }
        try {
            String title = "新对话";
            for (int i = 0; i < history.size(); i++) {
                String[] p = history.get(i);
                if ("user".equals(p[0]) && p[1] != null && p[1].trim().length() > 0) {
                    String t = p[1].trim().replace("\n", " ");
                    title = t.length() > 14 ? (t.substring(0, 14) + "…") : t;
                    break;
                }
            }
            JSONArray msgs = new JSONArray();
            for (int i = 0; i < history.size(); i++) {
                String[] p = history.get(i);
                JSONArray m = new JSONArray();
                m.put(p[0]);
                m.put(p[1]);
                msgs.put(m);
            }
            JSONObject curObj = new JSONObject();
            curObj.put("id", currentSessionId);
            curObj.put("title", title);
            curObj.put("time", System.currentTimeMillis());
            curObj.put("msgs", msgs);

            JSONArray oldArr = loadAllSessions();
            JSONArray newArr = new JSONArray();
            newArr.put(curObj);
            for (int i = 0; i < oldArr.length() && newArr.length() < 30; i++) {
                JSONObject o = oldArr.optJSONObject(i);
                if (o == null) continue;
                if (currentSessionId.equals(o.optString("id", ""))) continue;
                newArr.put(o);
            }
            writeAllSessions(newArr);
        } catch (Throwable ignored) {}
    }

    private boolean restoreLatestSession() {
        try {
            JSONArray arr = loadAllSessions();
            if (arr.length() == 0) return false;
            JSONObject first = arr.optJSONObject(0);
            if (first == null) return false;
            loadSessionObject(first);
            return history.size() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void loadSessionObject(JSONObject obj) {
        stopAiReply(true);
        history.clear();
        chatContainer.removeAllViews();
        currentSessionId = obj.optString("id", "s_" + System.currentTimeMillis());
        JSONArray msgs = obj.optJSONArray("msgs");
        if (msgs != null) {
            for (int i = 0; i < msgs.length(); i++) {
                JSONArray m = msgs.optJSONArray(i);
                if (m != null && m.length() >= 2) {
                    String role = m.optString(0, "user");
                    String text = m.optString(1, "");
                    history.add(new String[]{role, text});
                    addBubble(text, "user".equals(role));
                }
            }
        }
    }

    private void startNewConversation() {
        stopAiReply(true);
        saveCurrentSession();
        history.clear();
        chatContainer.removeAllViews();
        currentSessionId = "s_" + System.currentTimeMillis();
        addSystemTip("已开启新对话");
    }

    private void showConversationsDialog() {
        saveCurrentSession();
        final JSONArray sessions = loadAllSessions();
        final int count = sessions.length();
        final String[] labels = new String[count + 1];
        labels[0] = "＋ 新建对话";
        for (int i = 0; i < count; i++) {
            JSONObject o = sessions.optJSONObject(i);
            String title = o != null ? o.optString("title", "未命名对话") : "未命名对话";
            JSONArray ms = o != null ? o.optJSONArray("msgs") : null;
            int n = ms != null ? ms.length() : 0;
            String mark = (o != null && currentSessionId.equals(o.optString("id", ""))) ? "● " : "";
            labels[i + 1] = mark + title + " (" + n + "条)";
        }
        new AlertDialog.Builder(this)
            .setTitle("对话记录")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    if (which == 0) {
                        startNewConversation();
                    } else {
                        JSONObject chosen = sessions.optJSONObject(which - 1);
                        if (chosen != null) {
                            loadSessionObject(chosen);
                            Toast.makeText(MainActivity.this, "已切换对话", Toast.LENGTH_SHORT).show();
                        }
                    }
                }
            })
            .setNeutralButton("清空历史", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    stopAiReply(true);
                    writeAllSessions(new JSONArray());
                    history.clear();
                    chatContainer.removeAllViews();
                    currentSessionId = "s_" + System.currentTimeMillis();
                    addSystemTip("历史对话已清空");
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private void scrollToBottom() {
        if (!autoScrollEnabled) return;
        scrollChat.post(new Runnable() {
            @Override
            public void run() {
                if (autoScrollEnabled) {
                    scrollChat.fullScroll(View.FOCUS_DOWN);
                }
            }
        });
    }

    private void scrollToBottomForce() {
        autoScrollEnabled = true;
        scrollChat.post(new Runnable() {
            @Override
            public void run() {
                scrollChat.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private void addSystemTip(String msg) {
        TextView tv = new TextView(this);
        tv.setText(msg);
        tv.setTextColor(Color.parseColor("#64748B"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setPadding(dp(6), dp(4), dp(6), dp(6));
        chatContainer.addView(tv);
        scrollToBottom();
    }

    private TextView addBubble(final String text, boolean isUser) {
        TextView tv = new TextView(this);
        tv.setTag("bubble");
        tv.setText(isUser ? text : formatRichText(text));
        applyBubbleFontStyle(tv);
        tv.setTextColor(isUser ? Color.WHITE : Color.parseColor(getBodyColorHex()));
        tv.setBackgroundDrawable(isUser
                ? makeRoundedBg("#2563EB", "#1D4ED8", 12)
                : makeRoundedBg(getBgBubbleHex(), getBgBorderHex(), 12));
        tv.setPadding(dp(11), dp(8), dp(11), dp(9));
        tv.setLineSpacing(dp(3), 1.05f);

        if (isUser && isHideUserMsgsEnabled()) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lpRow = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lpRow.topMargin = dp(8);

            final boolean[] hidden = new boolean[] { false };
            final TextView tvRef = tv;
            final Button btnHide = new Button(this);
            btnHide.setText("v");
            btnHide.setTextColor(Color.parseColor("#64748B"));
            btnHide.setBackgroundDrawable(makeRoundedBg("#E2E8F0", "#CBD5E1", 11));
            btnHide.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            btnHide.setTypeface(Typeface.DEFAULT_BOLD);
            btnHide.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams lpBtn = new LinearLayout.LayoutParams(dp(22), dp(22));
            lpBtn.rightMargin = dp(6);
            row.addView(btnHide, lpBtn);

            final Runnable toggleHide = new Runnable() {
                @Override
                public void run() {
                    hidden[0] = !hidden[0];
                    if (hidden[0]) {
                        btnHide.setText("^");
                        tvRef.setText("已隐藏提问（点 ^ 展开）");
                        tvRef.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                        tvRef.setTextColor(Color.parseColor("#64748B"));
                        tvRef.setBackgroundDrawable(makeRoundedBg("#E2E8F0", "#CBD5E1", 8));
                        tvRef.setPadding(dp(10), dp(4), dp(10), dp(4));
                    } else {
                        btnHide.setText("v");
                        tvRef.setText(text);
                        applyBubbleFontStyle(tvRef);
                        tvRef.setTextColor(Color.WHITE);
                        tvRef.setBackgroundDrawable(makeRoundedBg("#2563EB", "#1D4ED8", 10));
                        tvRef.setPadding(dp(10), dp(8), dp(10), dp(8));
                    }
                    tvRef.requestLayout();
                }
            };
            btnHide.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleHide.run();
                }
            });
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (hidden[0]) {
                        toggleHide.run();
                        return;
                    }
                    try {
                        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setText(text);
                            Toast.makeText(MainActivity.this, "已复制内容", Toast.LENGTH_SHORT).show();
                        }
                    } catch (Throwable ignored) {}
                }
            });
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            chatContainer.addView(row, lpRow);
        } else {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            if (isUser) {
                lp.leftMargin = dp(28);
            } else {
                lp.rightMargin = dp(6);
            }
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setText(((TextView) v).getText().toString());
                            Toast.makeText(MainActivity.this, "已复制内容", Toast.LENGTH_SHORT).show();
                        }
                    } catch (Throwable ignored) {}
                }
            });
            chatContainer.addView(tv, lp);
        }
        scrollToBottom();
        return tv;
    }

    private void refreshQueueBanner() {
        if (queueBannerBar == null || tvQueueBanner == null) return;
        if (pendingNextQueue.isEmpty()) {
            queueBannerBar.setVisibility(View.GONE);
            return;
        }
        String first = pendingNextQueue.getFirst();
        String preview = first.replace('\n', ' ').trim();
        if (preview.length() > 16) preview = preview.substring(0, 16) + "...";
        tvQueueBanner.setText("下一条待发(" + pendingNextQueue.size() + ")：" + preview);
        queueBannerBar.setVisibility(View.VISIBLE);
    }

    private void refreshDraftBar() {
        if (draftBar == null || tvDraftText == null || btnDraftSend == null || draftScroll == null) return;
        String savedDraft = pendingDraftText != null ? pendingDraftText.trim() : "";
        String livePart = (isRecording.get() && getSttMode() == 1)
                ? (liveAsrPreviewText.length() > 0 ? liveAsrPreviewText : "正在聆听...")
                : "";
        String d = savedDraft;
        if (livePart.length() > 0) {
            d = d.length() > 0 ? (d + "\n" + livePart) : livePart;
        }
        boolean recordingWithPanel = isRecording.get() && (d.length() > 0 || getSttMode() == 1);
        if (d.length() == 0 && !recordingWithPanel) {
            draftCollapsed = false;
            draftBar.setVisibility(View.GONE);
            return;
        }
        boolean allowHide = isHideUserMsgsEnabled();
        if (!allowHide) draftCollapsed = false;
        if (btnDraftHide != null) {
            btnDraftHide.setVisibility(allowHide ? View.VISIBLE : View.GONE);
            btnDraftHide.setText(draftCollapsed ? "^" : "v");
        }
        if (draftCollapsed) {
            if (tvDraftTitle != null) tvDraftTitle.setText("语音文字已隐藏（点 ^ 展开）");
            draftScroll.setVisibility(View.GONE);
        } else {
            int pct = getVoicePanelHeightPct();
            if (tvDraftTitle != null) tvDraftTitle.setText("语音文字（" + pct + "%屏）");
            int screenH = getResources().getDisplayMetrics().heightPixels;
            int targetH = Math.max(dp(72), (int) (screenH * (pct / 100.0f)) - dp(105));
            ViewGroup.LayoutParams slp = draftScroll.getLayoutParams();
            if (slp != null && slp.height != targetH) {
                slp.height = targetH;
                draftScroll.setLayoutParams(slp);
            }
            draftScroll.setVisibility(View.VISIBLE);
            tvDraftText.setText(d);
            draftScroll.post(new Runnable() {
                @Override
                public void run() {
                    draftScroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
        btnDraftSend.setText(isAiReplying ? "排队" : "发送");
        draftBar.setVisibility(View.VISIBLE);
    }

    private void setBtnWeight(Button b, float w) {
        if (b == null) return;
        ViewGroup.LayoutParams lp = b.getLayoutParams();
        if (lp instanceof LinearLayout.LayoutParams) {
            ((LinearLayout.LayoutParams) lp).weight = w;
            b.setLayoutParams(lp);
        }
    }

    private void refreshBottomVoiceBar() {
        updateMicDotLight();
        if (btnVoice == null || btnVoiceCancel == null) return;
        if (isRecording.get()) {
            if (btnCamera != null) btnCamera.setVisibility(View.GONE);
            if (btnStagedSend != null) btnStagedSend.setVisibility(View.GONE);
            btnVoiceCancel.setText("删除");
            btnVoiceCancel.setBackgroundDrawable(makeRoundedBg("#64748B", "#475569", 8));
            btnVoiceCancel.setVisibility(View.VISIBLE);
            setBtnWeight(btnVoiceCancel, 0.8f);
            if (btnVoiceStopKeep != null) {
                btnVoiceStopKeep.setText("停止");
                btnVoiceStopKeep.setVisibility(View.VISIBLE);
                setBtnWeight(btnVoiceStopKeep, 0.8f);
            }
            setBtnWeight(btnVoice, 1.4f);
            if (isTailDelaying) {
                btnVoice.setBackgroundDrawable(makeRoundedBg("#D97706", "#B45309", 8));
                btnVoice.setText("收尾多录" + getRecTailDelaySec() + "s...");
            } else {
                btnVoice.setBackgroundDrawable(makeRoundedBg("#2563EB", "#1D4ED8", 8));
                long sec = Math.max(0L, (System.currentTimeMillis() - recStartMs) / 1000L);
                btnVoice.setText("发送 (" + sec + "s)");
            }
        } else if (isTranscribing) {
            if (btnCamera != null) btnCamera.setVisibility(View.GONE);
            if (btnStagedSend != null) btnStagedSend.setVisibility(View.GONE);
            if (btnVoiceStopKeep != null) btnVoiceStopKeep.setVisibility(View.GONE);
            if (isAiReplying) {
                btnVoiceCancel.setText("停止回复");
                btnVoiceCancel.setBackgroundDrawable(makeRoundedBg("#DC2626", "#B91C1C", 8));
                btnVoiceCancel.setVisibility(View.VISIBLE);
                setBtnWeight(btnVoiceCancel, 1f);
                setBtnWeight(btnVoice, 1.3f);
            } else {
                btnVoiceCancel.setVisibility(View.GONE);
                setBtnWeight(btnVoice, 1f);
            }
            btnVoice.setBackgroundDrawable(makeRoundedBg("#0D9488", "#0F766E", 8));
            btnVoice.setText("识别中...");
        } else if (isAiReplying) {
            if (btnCamera != null) btnCamera.setVisibility(View.GONE);
            if (btnStagedSend != null) btnStagedSend.setVisibility(View.GONE);
            if (btnVoiceStopKeep != null) btnVoiceStopKeep.setVisibility(View.GONE);
            btnVoiceCancel.setText("停止回复");
            btnVoiceCancel.setBackgroundDrawable(makeRoundedBg("#DC2626", "#B91C1C", 8));
            btnVoiceCancel.setVisibility(View.VISIBLE);
            setBtnWeight(btnVoiceCancel, 1f);
            setBtnWeight(btnVoice, 1.3f);
            btnVoice.setBackgroundDrawable(makeRoundedBg("#0D9488", "#0F766E", 8));
            btnVoice.setText("下一条说话");
        } else {
            if (btnVoiceStopKeep != null) btnVoiceStopKeep.setVisibility(View.GONE);
            btnVoiceCancel.setVisibility(View.GONE);
            boolean hasStaged = (!pendingPhotosB64.isEmpty()) || (pendingDraftText != null && pendingDraftText.trim().length() > 0);
            if (hasStaged && btnStagedSend != null) {
                if (btnCamera != null) {
                    boolean showCam = isShowCameraBtn();
                    btnCamera.setVisibility(showCam ? View.VISIBLE : View.GONE);
                    setBtnWeight(btnCamera, 0.9f);
                }
                setBtnWeight(btnVoice, 1.35f);
                btnVoice.setBackgroundDrawable(makeRoundedBg("#0D9488", "#0F766E", 10));
                btnVoice.setText("继续讲话");
                btnStagedSend.setVisibility(View.VISIBLE);
                setBtnWeight(btnStagedSend, 1.35f);
                btnStagedSend.setText("直接发送");
            } else {
                if (btnStagedSend != null) btnStagedSend.setVisibility(View.GONE);
                if (btnCamera != null) {
                    boolean showCam = isShowCameraBtn();
                    btnCamera.setVisibility(showCam ? View.VISIBLE : View.GONE);
                    setBtnWeight(btnCamera, 1f);
                    setBtnWeight(btnVoice, showCam ? 4f : 1f);
                } else {
                    setBtnWeight(btnVoice, 1f);
                }
                btnVoice.setBackgroundDrawable(makeRoundedBg("#0D9488", "#0F766E", 10));
                btnVoice.setText(getVoiceBtnIdleLabel());
            }
        }
        refreshDraftBar();
        refreshPhotoBar();
    }

    private void stopAiReply(boolean clearQueue) {
        if (clearQueue) {
            pendingNextQueue.clear();
            refreshQueueBanner();
        }
        if (!isAiReplying) return;
        aiCancelRequested = true;
        activeAiSeq++;
        final HttpURLConnection connToClose = activeAiConn;
        activeAiConn = null;
        if (connToClose != null) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try { connToClose.disconnect(); } catch (Throwable ignored) {}
                }
            }, "RetroAi-Abort").start();
        }
        thinkingActive = false;
        mainHandler.removeCallbacks(thinkTicker);
        String partial = currentPartialReply != null ? currentPartialReply.trim() : "";
        if (activeThinkingView != null) {
            if (partial.length() > 0) {
                activeThinkingView.setText(formatRichText(partial + "\n\n（已停止回复）"));
                applyBubbleFontStyle(activeThinkingView);
                history.add(new String[]{"assistant", partial});
                saveCurrentSession();
            } else {
                activeThinkingView.setText("（已停止回复）");
                applyBubbleFontStyle(activeThinkingView);
            }
            activeThinkingView = null;
        }
        currentPartialReply = "";
        isAiReplying = false;
        refreshBottomVoiceBar();
        if (!clearQueue && !pendingNextQueue.isEmpty()) {
            String nextPrompt = pendingNextQueue.removeFirst();
            refreshQueueBanner();
            sendPrompt(nextPrompt);
        } else if (!clearQueue) {
            Toast.makeText(this, "已停止当前回复", Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleVoiceRecord() {
        if (isTranscribing) {
            Toast.makeText(this, "语音识别中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        if (isRecording.get()) {
            stopVoiceAndTranscribe(true);
        } else {
            startVoiceRecord();
        }
    }

    private void startVoiceRecord() {
        final String voiceKey = prefs.getString("voice_key", BuildSecrets.DEFAULT_VOICE_KEY).trim();
        if (voiceKey.length() == 0) {
            Toast.makeText(this, "请先点右上角「设置」填入语音识别 Key", Toast.LENGTH_LONG).show();
            showSettingsDialog();
            return;
        }

        int preSec = getRecDurationSec();
        boolean canUseHotPreRoll = (preSec > 0 && preRollLive && getRecEngineMode() != 1);
        byte[] preAudio = canUseHotPreRoll ? copyPreRollBytes(preSec) : new byte[0];
        synchronized (recLock) {
            pcmBuf = new ByteArrayOutputStream(Math.max(32768, preAudio.length + 32768));
            if (preAudio.length > 0) {
                pcmBuf.write(preAudio, 0, preAudio.length);
            }
        }
        recUsedMediaRecorder = false;
        recUsedPreRoll = canUseHotPreRoll;
        recDiagMsg = "";
        fallbackMediaRecorder = null;
        fallbackAudioFile = null;
        liveAsrBusy = false;
        lastLiveAsrMs = System.currentTimeMillis();
        lastLiveAsrBytes = 0;
        liveAsrPreviewText = "";
        isRecording.set(true);
        recStartMs = System.currentTimeMillis();
        refreshBottomVoiceBar();
        mainHandler.postDelayed(recTicker, 250L);

        if (canUseHotPreRoll) {
            recSampleRate = preRollSampleRate;
            recThread = null;
            return;
        }

        final int engineMode = getRecEngineMode();
        final boolean preferMediaRecorder = (engineMode == 1);

        recThread = new Thread(new Runnable() {
            @Override
            public void run() {
                StringBuilder diag = new StringBuilder();

                if (!preferMediaRecorder) {
                    // 较新系统优先尝试 AudioRecord PCM
                    int[][] candidates = new int[][] {
                            {16000, MediaRecorder.AudioSource.MIC},
                            {8000, MediaRecorder.AudioSource.MIC},
                            {16000, MediaRecorder.AudioSource.DEFAULT}
                    };
                    AudioRecord activeAr = null;
                    int activeRate = 16000;
                    int activeBuf = 4096;

                    for (int i = 0; i < candidates.length && isRecording.get(); i++) {
                        int rate = candidates[i][0];
                        int src = candidates[i][1];
                        int minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                        if (minBuf <= 0) minBuf = 4096;
                        int bufSize = Math.max(minBuf * 2, 4096);
                        AudioRecord ar = null;
                        try {
                            ar = new AudioRecord(src, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                            if (ar.getState() != AudioRecord.STATE_INITIALIZED) {
                                diag.append(rate).append("/").append(src).append(":uninit;");
                                ar.release();
                                continue;
                            }
                            ar.startRecording();
                            byte[] probe = new byte[Math.min(bufSize, 2048)];
                            int gotProbe = 0;
                            int lastRead = 0;
                            for (int p = 0; p < 3 && isRecording.get(); p++) {
                                lastRead = ar.read(probe, 0, probe.length);
                                if (lastRead > 0) {
                                    synchronized (recLock) {
                                        if (pcmBuf != null) pcmBuf.write(probe, 0, lastRead);
                                    }
                                    gotProbe += lastRead;
                                    break;
                                }
                                try { Thread.sleep(30L); } catch (Throwable ignored) {}
                            }
                            if (gotProbe > 0) {
                                activeAr = ar;
                                activeRate = rate;
                                activeBuf = bufSize;
                                break;
                            } else {
                                diag.append(rate).append("/").append(src).append(":r=").append(lastRead).append(";");
                                try { ar.stop(); } catch (Throwable ignored) {}
                                try { ar.release(); } catch (Throwable ignored) {}
                            }
                        } catch (Throwable t) {
                            diag.append(rate).append("/").append(src).append(":ex;");
                            if (ar != null) {
                                try { ar.release(); } catch (Throwable ignored) {}
                            }
                        }
                    }

                    if (activeAr != null) {
                        activeRecAr = activeAr;
                        recSampleRate = activeRate;
                        byte[] chunk = new byte[activeBuf];
                        int maxBytes = activeRate * 2 * 60;
                        try {
                            while (isRecording.get()) {
                                int curSize;
                                synchronized (recLock) {
                                    curSize = pcmBuf != null ? pcmBuf.size() : maxBytes;
                                }
                                if (curSize >= maxBytes) break;
                                int n = activeAr.read(chunk, 0, chunk.length);
                                if (n > 0) {
                                    int pk = 0;
                                    for (int bi = 0; bi + 1 < n; bi += 4) {
                                        int v = Math.abs((short) (((chunk[bi + 1]) << 8) | (chunk[bi] & 0xFF)));
                                        if (v > pk) pk = v;
                                    }
                                    liveMicLevel = (pk >= 4000) ? 3 : (pk >= 1200 ? 2 : (pk >= 300 ? 1 : 0));
                                    synchronized (recLock) {
                                        if (pcmBuf != null) pcmBuf.write(chunk, 0, n);
                                    }
                                } else {
                                    try { Thread.sleep(20L); } catch (Throwable ignored) {}
                                }
                            }
                        } catch (Throwable ignored) {
                        } finally {
                            if (activeRecAr == activeAr) activeRecAr = null;
                            try { activeAr.stop(); } catch (Throwable ignored) {}
                            try { activeAr.release(); } catch (Throwable ignored) {}
                        }
                        return;
                    }
                    if (engineMode == 2) {
                        recDiagMsg = diag.toString();
                        return;
                    }
                }

                // Android 2.3.5 旧机直接启动原生 MediaRecorder（零探测延迟，写内部目录免 SD 卡）
                // 按 Groq / 硅基流动最佳兼容顺序依次尝试：MPEG_4+AAC(.m4a) -> MPEG_4+AMR_NB(.mp4) -> THREE_GPP+AMR_NB(.3gp)
                if (!isRecording.get()) return;
                int[][] mrConfigs = new int[][] {
                        {MediaRecorder.AudioSource.MIC, MediaRecorder.OutputFormat.MPEG_4, MediaRecorder.AudioEncoder.AAC},
                        {MediaRecorder.AudioSource.MIC, MediaRecorder.OutputFormat.MPEG_4, MediaRecorder.AudioEncoder.AMR_NB},
                        {MediaRecorder.AudioSource.DEFAULT, MediaRecorder.OutputFormat.MPEG_4, MediaRecorder.AudioEncoder.AMR_NB},
                        {MediaRecorder.AudioSource.MIC, MediaRecorder.OutputFormat.THREE_GPP, MediaRecorder.AudioEncoder.AMR_NB},
                        {MediaRecorder.AudioSource.DEFAULT, MediaRecorder.OutputFormat.THREE_GPP, MediaRecorder.AudioEncoder.AMR_NB}
                };
                String[] mrFiles = new String[] {"retro_voice.m4a", "retro_voice.mp4", "retro_voice.mp4", "retro_voice.3gp", "retro_voice.3gp"};
                String[] mrMimes = new String[] {"audio/mp4", "audio/mp4", "audio/mp4", "audio/3gpp", "audio/3gpp"};

                MediaRecorder startedMr = null;
                for (int i = 0; i < mrConfigs.length && isRecording.get(); i++) {
                    MediaRecorder mr = null;
                    try {
                        File outF = new File(getFilesDir(), mrFiles[i]);
                        if (outF.exists()) outF.delete();
                        mr = new MediaRecorder();
                        mr.setAudioSource(mrConfigs[i][0]);
                        mr.setOutputFormat(mrConfigs[i][1]);
                        mr.setAudioEncoder(mrConfigs[i][2]);
                        mr.setOutputFile(outF.getAbsolutePath());
                        mr.prepare();
                        mr.start();
                        synchronized (recLock) {
                            fallbackMediaRecorder = mr;
                            fallbackAudioFile = outF;
                            fallbackFileName = mrFiles[i];
                            fallbackMimeType = mrMimes[i];
                            recUsedMediaRecorder = true;
                        }
                        startedMr = mr;
                        break;
                    } catch (Throwable mrErr) {
                        diag.append("MR").append(i).append(":").append(mrErr.getClass().getSimpleName()).append(";");
                        if (mr != null) {
                            try { mr.reset(); } catch (Throwable ignored) {}
                            try { mr.release(); } catch (Throwable ignored) {}
                        }
                    }
                }
                recDiagMsg = diag.toString();
                if (startedMr == null) return;
                try {
                    while (isRecording.get()) {
                        try { Thread.sleep(60L); } catch (Throwable ignored) {}
                    }
                } finally {
                    synchronized (recLock) {
                        if (fallbackMediaRecorder != null) {
                            try { fallbackMediaRecorder.stop(); } catch (Throwable ignored) {}
                            try { fallbackMediaRecorder.release(); } catch (Throwable ignored) {}
                            fallbackMediaRecorder = null;
                        }
                    }
                }
            }
        }, "RetroAi-Rec");
        recThread.start();
    }

    private void cancelVoiceRecord() {
        if (pendingTailStop != null) {
            mainHandler.removeCallbacks(pendingTailStop);
            pendingTailStop = null;
        }
        isTailDelaying = false;
        if (!isRecording.get()) return;
        isRecording.set(false);
        recUsedPreRoll = false;
        liveAsrPreviewText = "";
        mainHandler.removeCallbacks(recTicker);
        refreshBottomVoiceBar();
        final Thread t = recThread;
        recThread = null;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try { if (t != null) t.join(1200L); } catch (Throwable ignored) {}
                synchronized (recLock) { pcmBuf = null; }
                try {
                    if (fallbackAudioFile != null && fallbackAudioFile.exists()) {
                        fallbackAudioFile.delete();
                    }
                } catch (Throwable ignored) {}
            }
        }).start();
        Toast.makeText(this, "已删除当前录音", Toast.LENGTH_SHORT).show();
    }

    private void stopVoiceAndTranscribe(final boolean autoSend) {
        int tailSec = getRecTailDelaySec();
        if (autoSend && tailSec > 0 && isRecording.get() && !isTailDelaying) {
            isTailDelaying = true;
            refreshBottomVoiceBar();
            pendingTailStop = new Runnable() {
                @Override
                public void run() {
                    isTailDelaying = false;
                    pendingTailStop = null;
                    if (isRecording.get()) {
                        stopVoiceAndTranscribeNow(true);
                    }
                }
            };
            mainHandler.postDelayed(pendingTailStop, tailSec * 1000L);
            return;
        }
        if (pendingTailStop != null) {
            mainHandler.removeCallbacks(pendingTailStop);
            pendingTailStop = null;
        }
        isTailDelaying = false;
        stopVoiceAndTranscribeNow(autoSend);
    }

    private void stopVoiceAndTranscribeNow(final boolean autoSend) {
        final long elapsedMs = System.currentTimeMillis() - recStartMs;
        isRecording.set(false);
        recUsedPreRoll = false;
        liveAsrPreviewText = "";
        mainHandler.removeCallbacks(recTicker);
        isTranscribing = true;
        refreshBottomVoiceBar();

        final Thread t = recThread;
        recThread = null;

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (t != null) t.join(1800L);
                } catch (Throwable ignored) {}

                byte[] audioPayload = new byte[0];
                String fileName = "voice.wav";
                String mimeType = "audio/wav";

                if (recUsedMediaRecorder && fallbackAudioFile != null && fallbackAudioFile.exists()) {
                    try {
                        FileInputStream fis = new FileInputStream(fallbackAudioFile);
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
                        fis.close();
                        audioPayload = bos.toByteArray();
                        fileName = fallbackFileName;
                        mimeType = fallbackMimeType;
                    } catch (Throwable ignored) {}
                } else {
                    byte[] pcm;
                    synchronized (recLock) {
                        pcm = pcmBuf != null ? pcmBuf.toByteArray() : new byte[0];
                        pcmBuf = null;
                    }
                    if (pcm.length >= 1200) {
                        byte[] gained = applyMicGain(pcm, getMicSensitivityLevel());
                        if (lastClipPeak < 140 && elapsedMs >= 800) {
                            // AudioRecord 在老机上采集到死静音，自动切换为原生 MediaRecorder 兼容模式
                            prefs.edit().putInt("rec_engine_mode", 1).commit();
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    isTranscribing = false;
                                    refreshBottomVoiceBar();
                                    Toast.makeText(MainActivity.this, "检测到旧机PCM静音，已自动切至原生录音引擎，请再说一次", Toast.LENGTH_LONG).show();
                                }
                            });
                            return;
                        }
                        audioPayload = pcmToWav(gained, recSampleRate);
                    }
                }

                if (audioPayload.length < 180) {
                    final String tipMsg = elapsedMs < 600
                            ? "录音太短，请多说一会儿再点停止"
                            : ("录音未采集到音频数据（已录" + (elapsedMs / 1000.0f) + "秒），请检查麦克风是否被其他软件占用。" + (recDiagMsg.length() > 0 ? (" [" + recDiagMsg + "]") : ""));
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            isTranscribing = false;
                            refreshBottomVoiceBar();
                            Toast.makeText(MainActivity.this, elapsedMs < 600 ? "录音太短，请再说一次" : "未采到麦克风数据", Toast.LENGTH_LONG).show();
                            if (elapsedMs >= 600) addSystemTip(tipMsg);
                        }
                    });
                    return;
                }

                final String voiceKey = prefs.getString("voice_key", BuildSecrets.DEFAULT_VOICE_KEY).trim();
                final String relay = resolveSmartRelayUrl(false);
                final boolean isGroqKey = voiceKey.startsWith("gsk_");
                final String endpoint = relay.length() > 0
                        ? (relay.replaceAll("/+$", "") + "/voice")
                        : (isGroqKey
                            ? "https://api.groq.com/openai/v1/audio/transcriptions"
                            : "https://api.siliconflow.cn/v1/audio/transcriptions");

                try {
                    String asrText;
                    try {
                        asrText = uploadAudio(endpoint, voiceKey, audioPayload, fileName, mimeType);
                    } catch (Throwable firstErr) {
                        asrText = uploadAudio(endpoint, voiceKey, audioPayload, fileName, mimeType);
                    }
                    final String text = asrText;
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            isTranscribing = false;
                            if (text.length() > 0 && isWhisperHallucination(text)) {
                                refreshBottomVoiceBar();
                                Toast.makeText(MainActivity.this, "未听清（拦截了静音误识别「" + text + "」），请靠近麦克风重说", Toast.LENGTH_LONG).show();
                                return;
                            }
                            if (text.length() > 0) {
                                String prev = pendingDraftText != null ? pendingDraftText.trim() : "";
                                String merged = prev.length() > 0 ? (prev + " " + text) : text;
                                if (autoSend) {
                                    pendingDraftText = "";
                                    draftCollapsed = false;
                                    refreshBottomVoiceBar();
                                    sendPrompt(merged);
                                } else {
                                    pendingDraftText = merged;
                                    refreshBottomVoiceBar();
                                    Toast.makeText(MainActivity.this, "已追加到草稿，可继续讲话或点直接发送", Toast.LENGTH_SHORT).show();
                                }
                            } else {
                                refreshBottomVoiceBar();
                                Toast.makeText(MainActivity.this, "未识别到语音", Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                } catch (final Throwable e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            isTranscribing = false;
                            refreshBottomVoiceBar();
                            addSystemTip("语音失败：" + friendlyNetErr(e));
                        }
                    });
                }
            }
        }, "RetroAi-Asr").start();
    }

    private String uploadAudio(String endpoint, String voiceKey, byte[] audioBytes, String fileName, String mimeType) throws Exception {
        String boundary = "----RetroAi" + System.currentTimeMillis();
        HttpURLConnection conn = openConn(endpoint);
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(45000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Authorization", "Bearer " + voiceKey);
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

        DataOutputStream dos = new DataOutputStream(conn.getOutputStream());
        dos.writeBytes("--" + boundary + "\r\n");
        dos.writeBytes("Content-Disposition: form-data; name=\"model\"\r\n\r\n");
        boolean isGroq = voiceKey.startsWith("gsk_");
        String vModel = isGroq ? "whisper-large-v3" : "FunAudioLLM/SenseVoiceSmall";
        dos.write(vModel.getBytes("UTF-8"));
        if (isGroq) {
            dos.writeBytes("\r\n--" + boundary + "\r\n");
            dos.writeBytes("Content-Disposition: form-data; name=\"language\"\r\n\r\nzh");
            dos.writeBytes("\r\n--" + boundary + "\r\n");
            dos.writeBytes("Content-Disposition: form-data; name=\"temperature\"\r\n\r\n0");
        }
        dos.writeBytes("\r\n--" + boundary + "\r\n");
        dos.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n");
        dos.writeBytes("Content-Type: " + mimeType + "\r\n\r\n");
        dos.write(audioBytes);
        dos.writeBytes("\r\n--" + boundary + "--\r\n");
        dos.flush();
        dos.close();

        int code = conn.getResponseCode();
        String body = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + ": " + body);
        }
        String raw = body;
        try {
            raw = new JSONObject(body).optString("text", body);
        } catch (Throwable ignored) {}
        return raw.replaceAll("<\\|[^|]+\\|>", "").trim();
    }

    private void sendPrompt(final String userText) {
        if (userText == null || userText.trim().length() == 0) return;
        final String cleanText = userText.trim();
        if (isAiReplying) {
            pendingNextQueue.addLast(cleanText);
            refreshQueueBanner();
            Toast.makeText(this, "已排队下一条，回复完自动发（点「停止回复」可立即发）", Toast.LENGTH_SHORT).show();
            return;
        }
        final String apiKey = prefs.getString("api_key", BuildSecrets.DEFAULT_AI_KEY).trim();
        if (apiKey.length() == 0) {
            Toast.makeText(this, "请先在「设置」里填入 API Key", Toast.LENGTH_LONG).show();
            showSettingsDialog();
            return;
        }
        isAiReplying = true;
        aiCancelRequested = false;
        currentPartialReply = "";
        final int mySeq = ++activeAiSeq;
        refreshBottomVoiceBar();
        autoScrollEnabled = true;
        addBubble(cleanText, true);
        scrollToBottomForce();
        history.add(new String[]{"user", cleanText});
        saveCurrentSession();
        int maxMsgs = Math.max(2, prefs.getInt("context_turns", 12) * 2 + 1);
        while (history.size() > maxMsgs) {
            history.remove(0);
        }

        activeThinkingView = addBubble("思考中 10% ...", false);
        thinkPct = 10;
        thinkStartMs = System.currentTimeMillis();
        thinkingActive = true;
        mainHandler.postDelayed(thinkTicker, 260L);

        final List<String> attachedPhotos = new ArrayList<String>();
        synchronized (pendingPhotosB64) {
            if (!pendingPhotosB64.isEmpty()) {
                attachedPhotos.addAll(pendingPhotosB64);
                pendingPhotosB64.clear();
            }
        }
        refreshPhotoBar();

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String reply = callAiApi(apiKey, mySeq, attachedPhotos);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != activeAiSeq) return;
                            thinkingActive = false;
                            mainHandler.removeCallbacks(thinkTicker);
                            if (activeThinkingView != null) {
                                activeThinkingView.setText(formatRichText(reply));
                                applyBubbleFontStyle(activeThinkingView);
                                activeThinkingView = null;
                            }
                            history.add(new String[]{"assistant", reply});
                            saveCurrentSession();
                            updateStatusLight(true, false);
                            currentPartialReply = "";
                            isAiReplying = false;
                            refreshBottomVoiceBar();
                            scrollToBottom();
                            if (!pendingNextQueue.isEmpty()) {
                                String nextPrompt = pendingNextQueue.removeFirst();
                                refreshQueueBanner();
                                sendPrompt(nextPrompt);
                            }
                        }
                    });
                } catch (final Throwable e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != activeAiSeq) return;
                            thinkingActive = false;
                            mainHandler.removeCallbacks(thinkTicker);
                            if (activeThinkingView != null) {
                                activeThinkingView.setText("请求失败：" + friendlyNetErr(e));
                                activeThinkingView = null;
                            }
                            currentPartialReply = "";
                            isAiReplying = false;
                            refreshBottomVoiceBar();
                            scrollToBottom();
                            if (!pendingNextQueue.isEmpty()) {
                                Toast.makeText(MainActivity.this, "上一条失败，点上方黄条可立即发待发问题", Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                }
            }
        }, "RetroAi-Chat").start();
    }

    private String buildOpenAiUrl(String baseUrl, String suffix) {
        String clean = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        if (clean.length() == 0) clean = DEFAULT_BASE_URL;
        if (clean.endsWith(suffix)) return clean;
        if (clean.endsWith("/chat/completions")) return clean.substring(0, clean.length() - 17) + suffix;
        if (clean.endsWith("/responses")) return clean.substring(0, clean.length() - 10) + suffix;
        if (clean.endsWith("/models")) return clean.substring(0, clean.length() - 7) + suffix;
        if (clean.endsWith("/v1")) return clean + suffix;
        return clean + "/v1" + suffix;
    }

    private String callAiApi(String apiKey, final int mySeq, List<String> attachedPhotos) throws Exception {
        String protocol = prefs.getString("api_protocol", DEFAULT_PROTOCOL);
        String relay = resolveSmartRelayUrl(false);
        String baseUrl = prefs.getString("base_url", DEFAULT_BASE_URL).trim();
        if (baseUrl.length() == 0) baseUrl = DEFAULT_BASE_URL;

        String model = getModel();
        boolean thinkingEnabled = prefs.getBoolean("thinking_enabled", true);
        boolean showReasoning = prefs.getBoolean("show_reasoning", true);
        String effort = prefs.getString("effort", DEFAULT_EFFORT).trim();
        String systemPrompt = prefs.getString("system_prompt", "").trim();
        float temperature = prefs.getFloat("temperature", 0.7f);
        float topP = prefs.getFloat("top_p", 0.95f);
        int maxTokens = prefs.getInt("max_tokens", 4096);

        String upstreamUrl;
        String relayPath;
        JSONObject req = new JSONObject();

        if ("GEMINI".equals(protocol)) {
            String cleanBase = baseUrl.replaceAll("/+$", "");
            upstreamUrl = cleanBase + "/v1beta/models/" + URLEncoder.encode(model, "UTF-8")
                    + ":generateContent?key=" + URLEncoder.encode(apiKey, "UTF-8");
            relayPath = "/v1/responses";
            if (systemPrompt.length() > 0) {
                JSONObject sp = new JSONObject();
                JSONArray parts = new JSONArray();
                parts.put(new JSONObject().put("text", systemPrompt));
                sp.put("parts", parts);
                req.put("systemInstruction", sp);
            }
            JSONArray contents = new JSONArray();
            for (int i = 0; i < history.size(); i++) {
                String[] pair = history.get(i);
                JSONObject item = new JSONObject();
                item.put("role", "assistant".equals(pair[0]) ? "model" : "user");
                JSONArray parts = new JSONArray();
                parts.put(new JSONObject().put("text", pair[1]));
                if (i == history.size() - 1 && "user".equals(pair[0]) && attachedPhotos != null && !attachedPhotos.isEmpty()) {
                    for (int pi = 0; pi < attachedPhotos.size(); pi++) {
                        JSONObject inl = new JSONObject();
                        inl.put("mimeType", "image/jpeg");
                        inl.put("data", attachedPhotos.get(pi));
                        parts.put(new JSONObject().put("inlineData", inl));
                    }
                }
                item.put("parts", parts);
                contents.put(item);
            }
            req.put("contents", contents);
            JSONObject gen = new JSONObject();
            gen.put("temperature", (double) temperature);
            gen.put("topP", (double) topP);
            if (maxTokens > 0) gen.put("maxOutputTokens", maxTokens);
            req.put("generationConfig", gen);
        } else if ("OPENAI".equals(protocol)) {
            String targetModel = model;
            if (thinkingEnabled && "deepseek-chat".equalsIgnoreCase(targetModel)) {
                targetModel = "deepseek-reasoner";
            }
            upstreamUrl = buildOpenAiUrl(baseUrl, "/chat/completions");
            relayPath = "/v1/chat/completions";
            req.put("model", targetModel);
            JSONArray msgs = new JSONArray();
            if (systemPrompt.length() > 0) {
                msgs.put(new JSONObject().put("role", "system").put("content", systemPrompt));
            }
            for (int i = 0; i < history.size(); i++) {
                String[] pair = history.get(i);
                if (i == history.size() - 1 && "user".equals(pair[0]) && attachedPhotos != null && !attachedPhotos.isEmpty()) {
                    JSONArray cArr = new JSONArray();
                    cArr.put(new JSONObject().put("type", "text").put("text", pair[1]));
                    for (int pi = 0; pi < attachedPhotos.size(); pi++) {
                        JSONObject iu = new JSONObject().put("url", "data:image/jpeg;base64," + attachedPhotos.get(pi));
                        cArr.put(new JSONObject().put("type", "image_url").put("image_url", iu));
                    }
                    msgs.put(new JSONObject().put("role", pair[0]).put("content", cArr));
                } else {
                    msgs.put(new JSONObject().put("role", pair[0]).put("content", pair[1]));
                }
            }
            req.put("messages", msgs);
            String lowM = targetModel.toLowerCase(Locale.US);
            if (!lowM.contains("reasoner") && !lowM.startsWith("o1") && !lowM.startsWith("o3")) {
                req.put("temperature", (double) temperature);
                req.put("top_p", (double) topP);
            }
            if (maxTokens > 0) req.put("max_tokens", maxTokens);
            if (thinkingEnabled && effort.length() > 0 && !"none".equalsIgnoreCase(effort) && !lowM.contains("deepseek")) {
                req.put("reasoning_effort", effort);
            }
            req.put("stream", true);
        } else {
            // OPENAI_RESPONSES（强制开启真流式输出，兼容 openminds.one 等仅支持流式的上游）
            upstreamUrl = buildOpenAiUrl(baseUrl, "/responses");
            relayPath = "/v1/responses";
            req.put("model", model);
            req.put("stream", true);
            if (systemPrompt.length() > 0) {
                req.put("instructions", systemPrompt);
            }
            JSONArray inputArr = new JSONArray();
            for (int i = 0; i < history.size(); i++) {
                String[] pair = history.get(i);
                JSONObject item = new JSONObject();
                item.put("role", pair[0]);
                if (i == history.size() - 1 && "user".equals(pair[0]) && attachedPhotos != null && !attachedPhotos.isEmpty()) {
                    JSONArray cArr = new JSONArray();
                    cArr.put(new JSONObject().put("type", "input_text").put("text", pair[1]));
                    for (int pi = 0; pi < attachedPhotos.size(); pi++) {
                        cArr.put(new JSONObject().put("type", "input_image").put("image_url", "data:image/jpeg;base64," + attachedPhotos.get(pi)));
                    }
                    item.put("content", cArr);
                } else {
                    item.put("content", pair[1]);
                }
                inputArr.put(item);
            }
            req.put("input", inputArr);
            if (maxTokens > 0) req.put("max_output_tokens", maxTokens);
            if (thinkingEnabled && effort.length() > 0 && !"none".equalsIgnoreCase(effort)) {
                JSONObject r = new JSONObject();
                r.put("effort", effort);
                r.put("summary", "auto");
                req.put("reasoning", r);
            }
        }

        String endpoint = relay.length() > 0 ? (relay + relayPath) : upstreamUrl;
        HttpURLConnection conn = openConn(endpoint);
        activeAiConn = conn;
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(180000);
        conn.setDoOutput(true);
        if (!"GEMINI".equals(protocol)) {
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setRequestProperty("Accept", "text/event-stream");
        }
        if (relay.length() > 0) {
            conn.setRequestProperty("X-Target-Url", upstreamUrl);
        }
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("Accept-Encoding", "identity");
        conn.setRequestProperty("Connection", "close");

        byte[] outBytes = req.toString().getBytes("UTF-8");
        OutputStream os = conn.getOutputStream();
        os.write(outBytes);
        os.flush();
        os.close();

        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            String errBody = readStream(conn.getErrorStream());
            conn.disconnect();
            throw new Exception("HTTP " + code + ": " + errBody.substring(0, Math.min(errBody.length(), 220)));
        }

        String respType = conn.getContentType();
        boolean isSse = respType != null && respType.toLowerCase(Locale.US).contains("text/event-stream");
        BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"), 256);
        StringBuilder rawAll = new StringBuilder();
        StringBuilder sseAnswer = new StringBuilder();
        StringBuilder sseReason = new StringBuilder();
        String sseFallbackFull = null;
        boolean sawSseLine = isSse;
        lastStreamUiMs = 0L;

        String line;
        while ((line = br.readLine()) != null) {
            if (aiCancelRequested || mySeq != activeAiSeq) break;
            String trimmed = line.trim();
            if (!sawSseLine) {
                if (trimmed.startsWith("data:") || trimmed.startsWith("event:")) {
                    sawSseLine = true;
                } else {
                    if (rawAll.length() > 0) rawAll.append('\n');
                    rawAll.append(line);
                    continue;
                }
            }
            if (!trimmed.startsWith("data:")) continue;
            String payload = trimmed.substring(5).trim();
            if (payload.length() == 0) continue;
            if ("[DONE]".equals(payload)) break;
            try {
                JSONObject ev = new JSONObject(payload);
                String evType = ev.optString("type", "");
                boolean updated = false;
                boolean streamFinished = false;
                if ("response.output_text.delta".equals(evType)) {
                    String d = ev.optString("delta", "");
                    if (d.length() > 0) {
                        sseAnswer.append(d);
                        updated = true;
                    }
                } else if ("response.output_text.done".equals(evType)) {
                    String fullT = ev.optString("text", "");
                    if (sseAnswer.length() == 0 && fullT.length() > 0) {
                        sseAnswer.append(fullT);
                        updated = true;
                    }
                } else if ("response.reasoning_summary_text.delta".equals(evType)
                        || "response.reasoning_text.delta".equals(evType)) {
                    String d = ev.optString("delta", "");
                    if (d.length() > 0) {
                        sseReason.append(d);
                        updated = true;
                    }
                } else if ("response.completed".equals(evType) || "response.done".equals(evType)) {
                    JSONObject respObj = ev.optJSONObject("response");
                    if (respObj != null) {
                        sseFallbackFull = parseAiReplyText(respObj.toString(), showReasoning);
                    }
                    streamFinished = true;
                } else if ("response.failed".equals(evType) || "error".equals(evType)) {
                    String errMsg = ev.optString("message", "");
                    JSONObject errObj = ev.optJSONObject("error");
                    if (errObj != null && errMsg.length() == 0) errMsg = errObj.optString("message", "");
                    if (errMsg.length() > 0 && sseAnswer.length() == 0) {
                        sseFallbackFull = "接口返回错误：" + errMsg;
                    }
                    streamFinished = true;
                } else {
                    // 兼容 OpenAI /chat/completions SSE (choices[0].delta)
                    JSONArray choices = ev.optJSONArray("choices");
                    if (choices != null && choices.length() > 0) {
                        JSONObject c0 = choices.getJSONObject(0);
                        JSONObject delta = c0.optJSONObject("delta");
                        if (delta != null) {
                            String rc = delta.optString("reasoning_content", "");
                            if (rc.length() > 0) {
                                sseReason.append(rc);
                                updated = true;
                            }
                            String dc = delta.optString("content", "");
                            if (dc.length() > 0) {
                                sseAnswer.append(dc);
                                updated = true;
                            }
                        }
                    }
                }
                if (updated) {
                    final String liveTxtNow = composeLiveReply(sseReason.toString(), sseAnswer.toString(), showReasoning);
                    final boolean hasVisibleText = liveTxtNow.trim().length() > 0;
                    if (mySeq == activeAiSeq && hasVisibleText) {
                        currentPartialReply = liveTxtNow;
                    }
                    long now = System.currentTimeMillis();
                    if (lastStreamUiMs == 0L || now - lastStreamUiMs >= 100L) {
                        lastStreamUiMs = now;
                        if (hasVisibleText) {
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (mySeq != activeAiSeq) return;
                                    thinkingActive = false;
                                    mainHandler.removeCallbacks(thinkTicker);
                                    if (activeThinkingView != null) {
                                        activeThinkingView.setText(liveTxtNow);
                                        activeThinkingView.requestLayout();
                                        activeThinkingView.invalidate();
                                        scrollToBottom();
                                    }
                                }
                            });
                        } else if (!showReasoning && sseReason.length() > 0) {
                            final int rLen = sseReason.length();
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (mySeq != activeAiSeq) return;
                                    thinkingActive = false;
                                    mainHandler.removeCallbacks(thinkTicker);
                                    if (activeThinkingView != null) {
                                        activeThinkingView.setText("深度思考中（已推演 " + rLen + " 字）...");
                                    }
                                }
                            });
                        }
                    }
                }
                if (streamFinished) break;
            } catch (Throwable ignored) {}
        }
        try { br.close(); } catch (Throwable ignored) {}
        if (activeAiConn == conn) activeAiConn = null;
        try { conn.disconnect(); } catch (Throwable ignored) {}

        if (sawSseLine) {
            String composed = composeLiveReply(sseReason.toString(), sseAnswer.toString(), showReasoning);
            if (composed.length() > 0) return composed;
            if (sseFallbackFull != null && sseFallbackFull.length() > 0) return sseFallbackFull;
            return "(空回复)";
        }
        return parseAiReplyText(rawAll.toString(), showReasoning);
    }

    private String composeLiveReply(String reason, String answer, boolean showReasoning) {
        String r = reason == null ? "" : reason.trim();
        String a = answer == null ? "" : answer;
        if (showReasoning && r.length() > 0) {
            if (a.length() > 0) return "【思考过程】\n" + r + "\n\n" + a;
            return "【思考中】\n" + r;
        }
        return a;
    }

    private String parseAiReplyText(String body, boolean showReasoning) {
        try {
            JSONObject root = new JSONObject(body);
            // 1. Gemini 原生响应
            JSONArray cands = root.optJSONArray("candidates");
            if (cands != null && cands.length() > 0) {
                JSONObject contentObj = cands.getJSONObject(0).optJSONObject("content");
                if (contentObj != null) {
                    JSONArray parts = contentObj.optJSONArray("parts");
                    if (parts != null) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < parts.length(); i++) {
                            String t = parts.getJSONObject(i).optString("text", "");
                            if (t.length() > 0) sb.append(t);
                        }
                        if (sb.length() > 0) return sb.toString().trim();
                    }
                }
            }

            // 2. OpenAI Responses API
            StringBuilder reasonSb = new StringBuilder();
            StringBuilder textSb = new StringBuilder();
            JSONArray out = root.optJSONArray("output");
            if (out != null) {
                for (int i = 0; i < out.length(); i++) {
                    JSONObject item = out.optJSONObject(i);
                    if (item == null) continue;
                    String itType = item.optString("type", "");
                    if ("reasoning".equals(itType)) {
                        JSONArray sumArr = item.optJSONArray("summary");
                        if (sumArr != null) {
                            for (int j = 0; j < sumArr.length(); j++) {
                                JSONObject sObj = sumArr.optJSONObject(j);
                                if (sObj != null) {
                                    String rt = sObj.optString("text", "");
                                    if (rt.length() > 0) reasonSb.append(rt);
                                }
                            }
                        }
                    } else {
                        JSONArray content = item.optJSONArray("content");
                        if (content != null) {
                            for (int j = 0; j < content.length(); j++) {
                                JSONObject c = content.optJSONObject(j);
                                if (c == null) continue;
                                String t = c.optString("text", "");
                                if (t.length() > 0) textSb.append(t);
                            }
                        }
                    }
                }
            }
            String direct = root.optString("output_text", "").trim();
            String finalText = textSb.length() > 0 ? textSb.toString().trim() : direct;
            if (finalText.length() > 0) {
                if (showReasoning && reasonSb.length() > 0) {
                    return "【思考过程】\n" + reasonSb.toString().trim() + "\n\n" + finalText;
                }
                return finalText;
            }

            // 3. OpenAI Chat Completions
            JSONArray choices = root.optJSONArray("choices");
            if (choices != null && choices.length() > 0) {
                JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
                if (msg != null) {
                    String c = msg.optString("content", "").trim();
                    String r = msg.optString("reasoning_content", "").trim();
                    if (showReasoning && r.length() > 0) {
                        return "【思考过程】\n" + r + "\n\n" + c;
                    }
                    return c;
                }
            }
        } catch (Throwable ignored) {}
        return body;
    }

    private List<String> loadSavedModels() {
        Set<String> set = new LinkedHashSet<String>();
        String cur = getModel();
        if (cur != null && cur.trim().length() > 0) set.add(cur.trim());
        try {
            JSONArray arr = new JSONArray(prefs.getString("saved_models_json", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String m = arr.optString(i, "").trim();
                if (m.length() > 0) set.add(m);
            }
        } catch (Throwable ignored) {}
        for (int i = 0; i < PRESET_MODELS.length; i++) {
            set.add(PRESET_MODELS[i]);
        }
        return new ArrayList<String>(set);
    }

    private void saveFetchedModels(List<String> fetched) {
        Set<String> merged = new LinkedHashSet<String>();
        for (int i = 0; i < fetched.size(); i++) {
            String m = fetched.get(i);
            if (m != null && m.trim().length() > 0) merged.add(m.trim());
        }
        List<String> old = loadSavedModels();
        for (int i = 0; i < old.size(); i++) {
            merged.add(old.get(i));
        }
        JSONArray arr = new JSONArray();
        for (String m : merged) arr.put(m);
        prefs.edit().putString("saved_models_json", arr.toString()).commit();
    }

    private void fetchModelsFromServer(
            final String relayRaw,
            final String baseRaw,
            final String keyRaw,
            final String protocol,
            final EditText targetModelEdit,
            final Button btnPickModel
    ) {
        final String key = keyRaw.trim();
        final String relay = relayRaw.trim().replaceAll("/+$", "");
        final String base = baseRaw.trim().length() > 0 ? baseRaw.trim() : DEFAULT_BASE_URL;
        if (key.length() == 0) {
            Toast.makeText(this, "请先填写 API Key 再拉取模型", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "正在拉取模型列表...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String upstreamUrl;
                    if ("GEMINI".equals(protocol)) {
                        upstreamUrl = base.replaceAll("/+$", "") + "/v1beta/models?key=" + URLEncoder.encode(key, "UTF-8");
                    } else {
                        upstreamUrl = buildOpenAiUrl(base, "/models");
                    }
                    String reqUrl = relay.length() > 0 ? (relay + "/v1/models") : upstreamUrl;
                    HttpURLConnection conn = openConn(reqUrl);
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(12000);
                    conn.setReadTimeout(20000);
                    if (!"GEMINI".equals(protocol)) {
                        conn.setRequestProperty("Authorization", "Bearer " + key);
                    }
                    if (relay.length() > 0) {
                        conn.setRequestProperty("X-Target-Url", upstreamUrl);
                    }
                    conn.setRequestProperty("Accept", "application/json");

                    int code = conn.getResponseCode();
                    String body = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
                    conn.disconnect();
                    if (code < 200 || code >= 300) {
                        throw new Exception("HTTP " + code + ": " + body.substring(0, Math.min(body.length(), 120)));
                    }

                    final List<String> fetched = new ArrayList<String>();
                    JSONObject obj = new JSONObject(body);
                    if ("GEMINI".equals(protocol)) {
                        JSONArray arr = obj.optJSONArray("models");
                        if (arr != null) {
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject m = arr.optJSONObject(i);
                                if (m == null) continue;
                                String name = m.optString("name", "");
                                if (name.startsWith("models/")) name = name.substring(7);
                                if (name.length() > 0) fetched.add(name);
                            }
                        }
                    } else {
                        JSONArray arr = obj.optJSONArray("data");
                        if (arr != null) {
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject m = arr.optJSONObject(i);
                                if (m == null) continue;
                                String id = m.optString("id", "").trim();
                                if (id.length() > 0) fetched.add(id);
                            }
                        }
                    }
                    Collections.sort(fetched);
                    if (fetched.size() == 0) {
                        throw new Exception("接口返回空模型列表");
                    }
                    saveFetchedModels(fetched);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            List<String> all = loadSavedModels();
                            if (btnPickModel != null) {
                                btnPickModel.setText("选择模型(" + all.size() + ")");
                            }
                            Toast.makeText(MainActivity.this, "成功拉取 " + fetched.size() + " 个模型！", Toast.LENGTH_SHORT).show();
                            showModelPickerDialog(fetched, targetModelEdit);
                        }
                    });
                } catch (final Throwable e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this, "拉取模型失败：" + friendlyNetErr(e), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }, "RetroAi-FetchModels").start();
    }

    private void showModelPickerDialog(final List<String> models, final EditText targetModelEdit) {
        if (models == null || models.size() == 0) {
            Toast.makeText(this, "暂无可选模型，请先点「获取模型」", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] arr = models.toArray(new String[models.size()]);
        int checked = -1;
        String cur = targetModelEdit != null ? targetModelEdit.getText().toString().trim() : getModel();
        for (int i = 0; i < arr.length; i++) {
            if (arr[i].equals(cur)) {
                checked = i;
                break;
            }
        }
        new AlertDialog.Builder(this)
            .setTitle("选择模型（共 " + arr.length + " 个）")
            .setSingleChoiceItems(arr, checked, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    if (targetModelEdit != null) {
                        targetModelEdit.setText(arr[which]);
                    }
                    dialog.dismiss();
                    Toast.makeText(MainActivity.this, "已选模型：" + arr[which], Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private HttpURLConnection openConn(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        if (conn instanceof HttpsURLConnection && compatSsl != null) {
            ((HttpsURLConnection) conn).setSSLSocketFactory(compatSsl);
        }
        return conn;
    }

    private String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
        }
        br.close();
        return sb.toString();
    }

    private String friendlyNetErr(Throwable e) {
        String m = e.getMessage() != null ? e.getMessage() : e.toString();
        if (m.toLowerCase(Locale.US).contains("ssl") || m.toLowerCase(Locale.US).contains("handshake") || m.toLowerCase(Locale.US).contains("protocol")) {
            return "安卓2.3不支持直连HTTPS，请在「设置」填局域网中转地址（如 http://192.168.5.22:8787）";
        }
        return m;
    }

    private byte[] pcmToWav(byte[] pcm, int sampleRate) {
        int totalDataLen = pcm.length + 36;
        int byteRate = sampleRate * 2;
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put(new byte[]{'R','I','F','F'});
        h.putInt(totalDataLen);
        h.put(new byte[]{'W','A','V','E'});
        h.put(new byte[]{'f','m','t',' '});
        h.putInt(16);
        h.putShort((short) 1);
        h.putShort((short) 1);
        h.putInt(sampleRate);
        h.putInt(byteRate);
        h.putShort((short) 2);
        h.putShort((short) 16);
        h.put(new byte[]{'d','a','t','a'});
        h.putInt(pcm.length);
        byte[] out = new byte[44 + pcm.length];
        System.arraycopy(h.array(), 0, out, 0, 44);
        System.arraycopy(pcm, 0, out, 44, pcm.length);
        return out;
    }

    private void addSectionHeader(LinearLayout parent, String title) {
        TextView tv = new TextView(this);
        tv.setText("── " + title + " ──");
        tv.setTextColor(Color.parseColor("#1D4ED8"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(10), 0, dp(4));
        parent.addView(tv);
    }

    private String readClipboardText() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.getText() != null) {
                return cm.getText().toString().trim();
            }
        } catch (Throwable ignored) {}
        return "";
    }

    private void showSettingsDialog() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.WHITE);
        LinearLayout box = new LinearLayout(this);
        box.setBackgroundColor(Color.WHITE);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(8), dp(12), dp(8));
        final AlertDialog[] settingsDlgHolder = new AlertDialog[1];

        final String[] selProtocol = new String[] { prefs.getString("api_protocol", DEFAULT_PROTOCOL) };
        final String[] selEffort = new String[] { prefs.getString("effort", DEFAULT_EFFORT) };
        // 外观参数统一通过「回主界面实时调参栏」所见即所得调整并实时保存
        final int[] selRecDur = new int[] { getRecDurationSec() };
        final int[] selRecTail = new int[] { getRecTailDelaySec() };
        final int[] selRecEngine = new int[] { getRecEngineMode() };
        final int[] selSttMode = new int[] { getSttMode() };
        final int[] selMicSens = new int[] { getMicSensitivityLevel() };

        // 0. 软件自动更新
        addSectionHeader(box, "软件自动更新与工具（当前 v4.0.18）");
        Button btnOpenClip = makeSmallBtn("打开网页剪贴板同步", "#475569");
        btnOpenClip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showClipboardDialog();
            }
        });
        box.addView(btnOpenClip);
        Button btnCheckUpd = makeSmallBtn("检查并自动更新极简AI（通过中转免梯）", "#0F766E");
        btnCheckUpd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkSelfAutoUpdate(false);
            }
        });
        box.addView(btnCheckUpd);

        // 1. 连接与协议
        addSectionHeader(box, "连接与 API 协议");
        final EditText edRelay = addField(box, "局域网中转地址（留空自动直连 .14/.202/.200）", prefs.getString("relay_url", ""), "http://192.168.5.14:8787");
        final EditText edBase = addField(box, "API 链接 (Base URL)", prefs.getString("base_url", DEFAULT_BASE_URL), DEFAULT_BASE_URL);

        TextView tvProtoLbl = new TextView(this);
        tvProtoLbl.setText("API 协议类型");
        tvProtoLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvProtoLbl.setPadding(0, dp(6), 0, dp(2));
        box.addView(tvProtoLbl);

        final Button[] protoBtns = new Button[PROTOCOL_OPTIONS.length];
        LinearLayout protoRow = new LinearLayout(this);
        protoRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PROTOCOL_OPTIONS.length; i++) {
            final int idx = i;
            Button b = makeSmallBtn(PROTOCOL_OPTIONS[i][1],
                    PROTOCOL_OPTIONS[i][0].equals(selProtocol[0]) ? "#1A73E8" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selProtocol[0] = PROTOCOL_OPTIONS[idx][0];
                    for (int k = 0; k < protoBtns.length; k++) {
                        protoBtns[k].setBackgroundColor(Color.parseColor(k == idx ? "#1A73E8" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(4);
            protoRow.addView(b, lp);
            protoBtns[i] = b;
        }
        box.addView(protoRow);

        final EditText edKey = addField(box, "对话 API Key", prefs.getString("api_key", ""), "sk-...");
        Button btnPasteKey = makeSmallBtn("粘贴对话 Key", "#334155");
        btnPasteKey.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String c = readClipboardText();
                if (c.length() > 0) {
                    edKey.setText(c);
                    Toast.makeText(MainActivity.this, "已粘贴对话 Key", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(MainActivity.this, "剪贴板为空", Toast.LENGTH_SHORT).show();
                }
            }
        });
        box.addView(btnPasteKey);

        final EditText edVoice = addField(box, "语音识别 Key（自动识别 gsk_ / sk-）", prefs.getString("voice_key", ""), "gsk_... 或 sk-...");
        Button btnPasteVoice = makeSmallBtn("粘贴语音 Key", "#334155");
        btnPasteVoice.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String c = readClipboardText();
                if (c.length() > 0) {
                    edVoice.setText(c);
                    Toast.makeText(MainActivity.this, "已粘贴语音 Key", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(MainActivity.this, "剪贴板为空", Toast.LENGTH_SHORT).show();
                }
            }
        });
        box.addView(btnPasteVoice);

        // 2. 获取与选择模型
        addSectionHeader(box, "模型获取与选择");
        final EditText edModel = addField(box, "当前模型名称（可点下方拉取或选择）", getModel(), DEFAULT_MODEL);
        LinearLayout modelActRow = new LinearLayout(this);
        modelActRow.setOrientation(LinearLayout.HORIZONTAL);
        final Button btnPickModel = makeSmallBtn("选择模型(" + loadSavedModels().size() + ")", "#0D9488");
        Button btnFetchModel = makeSmallBtn("从链接获取模型", "#1A73E8");
        btnFetchModel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fetchModelsFromServer(
                        edRelay.getText().toString(),
                        edBase.getText().toString(),
                        edKey.getText().toString(),
                        selProtocol[0],
                        edModel,
                        btnPickModel
                );
            }
        });
        btnPickModel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showModelPickerDialog(loadSavedModels(), edModel);
            }
        });
        LinearLayout.LayoutParams lpM1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams lpM2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpM2.leftMargin = dp(6);
        modelActRow.addView(btnFetchModel, lpM1);
        modelActRow.addView(btnPickModel, lpM2);
        box.addView(modelActRow);

        // 3. 思考等级（低 / 中 / 高）
        addSectionHeader(box, "深度思考与思考等级");
        final CheckBox cbThinking = new CheckBox(this);
        cbThinking.setText("开启深度思考模式");
        cbThinking.setChecked(prefs.getBoolean("thinking_enabled", true));
        box.addView(cbThinking);

        final CheckBox cbShowReasoning = new CheckBox(this);
        cbShowReasoning.setText("回复中显示思考过程摘要");
        cbShowReasoning.setChecked(prefs.getBoolean("show_reasoning", true));
        box.addView(cbShowReasoning);

        TextView tvEffLbl = new TextView(this);
        tvEffLbl.setText("思考等级（关闭 / 极低 / 低 / 中 / 高 / 极高）");
        tvEffLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvEffLbl.setPadding(0, dp(4), 0, dp(2));
        box.addView(tvEffLbl);

        HorizontalScrollView hsvEff = new HorizontalScrollView(this);
        LinearLayout effRow = new LinearLayout(this);
        effRow.setOrientation(LinearLayout.HORIZONTAL);
        final Button[] effBtns = new Button[EFFORT_OPTIONS.length];
        for (int i = 0; i < EFFORT_OPTIONS.length; i++) {
            final int idx = i;
            boolean active = EFFORT_OPTIONS[i][0].equalsIgnoreCase(selEffort[0]);
            Button b = makeSmallBtn(EFFORT_OPTIONS[i][1], active ? "#7C3AED" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selEffort[0] = EFFORT_OPTIONS[idx][0];
                    if ("none".equals(selEffort[0])) {
                        cbThinking.setChecked(false);
                    } else {
                        cbThinking.setChecked(true);
                    }
                    for (int k = 0; k < effBtns.length; k++) {
                        effBtns[k].setBackgroundColor(Color.parseColor(k == idx ? "#7C3AED" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(4);
            effRow.addView(b, lp);
            effBtns[i] = b;
        }
        hsvEff.addView(effRow);
        box.addView(hsvEff);

        // 4. 正常手机 AI 完整参数
        addSectionHeader(box, "AI 生成参数（同步正常手机）");
        TextView tvSysLbl = new TextView(this);
        tvSysLbl.setText("系统提示词 / 助手角色预设");
        tvSysLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvSysLbl.setPadding(0, dp(4), 0, dp(2));
        box.addView(tvSysLbl);

        final EditText edSystemPrompt = new EditText(this);
        edSystemPrompt.setText(prefs.getString("system_prompt", ""));
        edSystemPrompt.setHint("可留空或点下方角色预设...");
        edSystemPrompt.setMinLines(2);
        edSystemPrompt.setMaxLines(4);

        HorizontalScrollView hsvAst = new HorizontalScrollView(this);
        LinearLayout astRow = new LinearLayout(this);
        astRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < ASSISTANT_PRESETS.length; i++) {
            final int idx = i;
            Button b = makeSmallBtn(ASSISTANT_PRESETS[i][0], "#263247");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    edSystemPrompt.setText(ASSISTANT_PRESETS[idx][1]);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(4);
            astRow.addView(b, lp);
        }
        hsvAst.addView(astRow);
        box.addView(hsvAst);
        box.addView(edSystemPrompt);

        final EditText edTemp = addField(box, "Temperature 温度 (0.0 ~ 2.0)", String.format(Locale.US, "%.2f", prefs.getFloat("temperature", 0.7f)), "0.70");
        final EditText edTopP = addField(box, "Top-P 核采样 (0.1 ~ 1.0)", String.format(Locale.US, "%.2f", prefs.getFloat("top_p", 0.95f)), "0.95");
        final EditText edCtxTurns = addField(box, "历史上下文轮数 (1 ~ 30)", String.valueOf(prefs.getInt("context_turns", 12)), "12");
        final EditText edMaxTokens = addField(box, "单次最大输出 Tokens (512 ~ 16384)", String.valueOf(prefs.getInt("max_tokens", 4096)), "4096");

        // 4.5 语音定时录音（1~10秒可选）与旧机录音引擎
        addSectionHeader(box, "语音预录与尾音延录（防丢开头与结尾）");
        TextView tvRecDurLbl = new TextView(this);
        tvRecDurLbl.setText("打开界面后常驻静默预录，点击说话时自动把前 N 秒一起发给 AI（不会自动截断）");
        tvRecDurLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvRecDurLbl.setPadding(0, dp(4), 0, dp(2));
        box.addView(tvRecDurLbl);

        HorizontalScrollView hsvRecDur = new HorizontalScrollView(this);
        LinearLayout recDurRow = new LinearLayout(this);
        recDurRow.setOrientation(LinearLayout.HORIZONTAL);
        final Button[] recDurBtns = new Button[REC_DURATION_OPTIONS.length];
        for (int i = 0; i < REC_DURATION_OPTIONS.length; i++) {
            final int idx = i;
            Button b = makeSmallBtn(REC_DURATION_LABELS[i], REC_DURATION_OPTIONS[i] == selRecDur[0] ? "#0D9488" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selRecDur[0] = REC_DURATION_OPTIONS[idx];
                    for (int k = 0; k < recDurBtns.length; k++) {
                        recDurBtns[k].setBackgroundColor(Color.parseColor(k == idx ? "#0D9488" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(4);
            recDurRow.addView(b, lp);
            recDurBtns[i] = b;
        }
        hsvRecDur.addView(recDurRow);
        box.addView(hsvRecDur);

        TextView tvRecTailLbl = new TextView(this);
        tvRecTailLbl.setText("尾音延录（点击发送后多录 N 秒再发，不影响播报延迟）");
        tvRecTailLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvRecTailLbl.setPadding(0, dp(6), 0, dp(2));
        box.addView(tvRecTailLbl);

        final Button[] recTailBtns = new Button[REC_TAIL_OPTIONS.length];
        LinearLayout recTailRow = new LinearLayout(this);
        recTailRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < REC_TAIL_OPTIONS.length; i++) {
            final int idx = i;
            Button b = makeSmallBtn(REC_TAIL_LABELS[i], REC_TAIL_OPTIONS[i] == selRecTail[0] ? "#0D9488" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selRecTail[0] = REC_TAIL_OPTIONS[idx];
                    for (int k = 0; k < recTailBtns.length; k++) {
                        recTailBtns[k].setBackgroundColor(Color.parseColor(k == idx ? "#0D9488" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(4);
            recTailRow.addView(b, lp);
            recTailBtns[i] = b;
        }
        box.addView(recTailRow);

        TextView tvMicSensLbl = new TextView(this);
        tvMicSensLbl.setText("麦克风灵敏度（5 档可调：1档极低 ~ 5档极高）");
        tvMicSensLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvMicSensLbl.setPadding(0, dp(6), 0, dp(2));
        box.addView(tvMicSensLbl);

        final Button[] micSensBtns = new Button[MIC_SENS_LABELS.length];
        LinearLayout micSensRow = new LinearLayout(this);
        micSensRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < MIC_SENS_LABELS.length; i++) {
            final int lv = i + 1;
            Button b = makeSmallBtn(MIC_SENS_LABELS[i], selMicSens[0] == lv ? "#0D9488" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selMicSens[0] = lv;
                    for (int k = 0; k < micSensBtns.length; k++) {
                        micSensBtns[k].setBackgroundColor(Color.parseColor((k + 1) == lv ? "#0D9488" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(3);
            micSensRow.addView(b, lp);
            micSensBtns[i] = b;
        }
        box.addView(micSensRow);

        TextView tvRecEngLbl = new TextView(this);
        tvRecEngLbl.setText("麦克风录音引擎（旧机推荐默认「自动兼容」）");
        tvRecEngLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvRecEngLbl.setPadding(0, dp(6), 0, dp(2));
        box.addView(tvRecEngLbl);

        final Button[] recEngBtns = new Button[REC_ENGINE_OPTIONS.length];
        LinearLayout recEngRow = new LinearLayout(this);
        recEngRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < REC_ENGINE_OPTIONS.length; i++) {
            final int idx = i;
            Button b = makeSmallBtn(REC_ENGINE_OPTIONS[i][1], selRecEngine[0] == i ? "#1A73E8" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selRecEngine[0] = idx;
                    for (int k = 0; k < recEngBtns.length; k++) {
                        recEngBtns[k].setBackgroundColor(Color.parseColor(k == idx ? "#1A73E8" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(4);
            recEngRow.addView(b, lp);
            recEngBtns[i] = b;
        }
        box.addView(recEngRow);

        TextView tvSttModeLbl = new TextView(this);
        tvSttModeLbl.setText("语音转字模式（停后再转最稳 / 1秒边说边显）");
        tvSttModeLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvSttModeLbl.setPadding(0, dp(6), 0, dp(2));
        box.addView(tvSttModeLbl);

        final Button[] sttModeBtns = new Button[STT_MODE_LABELS.length];
        LinearLayout sttModeRow = new LinearLayout(this);
        sttModeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < STT_MODE_LABELS.length; i++) {
            final int idx = i;
            Button b = makeSmallBtn(STT_MODE_LABELS[i], selSttMode[0] == i ? "#0D9488" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selSttMode[0] = idx;
                    for (int k = 0; k < sttModeBtns.length; k++) {
                        sttModeBtns[k].setBackgroundColor(Color.parseColor(k == idx ? "#0D9488" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(4);
            sttModeRow.addView(b, lp);
            sttModeBtns[i] = b;
        }
        box.addView(sttModeRow);

        // 5. 字体大小与字体加粗
        addSectionHeader(box, "字体大小与加粗显示");
        TextView tvLiveHint = new TextView(this);
        tvLiveHint.setText("点击下面任意一项，直接回到聊天主界面看实际列表实时调整并保存（粗细全部为百分比）：");
        tvLiveHint.setTextColor(Color.BLACK);
        tvLiveHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvLiveHint.setPadding(0, dp(2), 0, dp(6));
        box.addView(tvLiveHint);

        final String[] liveEntryLabels = new String[] {
            "① 调背景颜色（当前：" + BG_COLOR_PRESETS[getBgColorIdx()][0] + "）  ▶ 回主界面实时调",
            "② 调普通正文大小（当前：" + getFontScalePct() + "%）  ▶ 回主界面实时调",
            "③ 调普通正文粗细（当前：" + getBodyWeightPct() + "%）  ▶ 回主界面实时调",
            "④ 调普通正文颜色（当前：" + BODY_COLOR_OPTIONS[getBodyColorIdx()][0] + "）  ▶ 回主界面实时调",
            "⑤ 调加粗重点字大小（当前：" + getBoldFontScalePct() + "%）  ▶ 回主界面实时调",
            "⑥ 调加粗重点字粗细（当前：" + getBoldWeightPct() + "%）  ▶ 回主界面实时调",
            "⑦ 调加粗重点字颜色（当前：" + BOLD_COLOR_OPTIONS[getBoldColorIdx()][0] + "）  ▶ 回主界面实时调"
        };
        final String[] liveEntryColors = new String[] {
            "#2563EB", "#1A73E8", "#7C3AED", "#1E40AF", "#0D9488", "#0F766E", "#047857"
        };
        for (int i = 0; i < liveEntryLabels.length; i++) {
            final int modeIdx = i;
            Button b = makeSmallBtn(liveEntryLabels[i], liveEntryColors[i]);
            b.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
            b.setPadding(dp(10), dp(8), dp(10), dp(8));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (settingsDlgHolder[0] != null) {
                        try { settingsDlgHolder[0].dismiss(); } catch (Throwable ignored) {}
                    }
                    openLiveTuneBar(modeIdx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(5);
            box.addView(b, lp);
        }

        addSectionHeader(box, "语音文字框位置与下滑隐藏");
        final CheckBox cbHideUserBtn = new CheckBox(this);
        cbHideUserBtn.setText("开启「下滑隐藏我的话」按钮（点 v 可随时隐藏/展开提问与语音文字框）");
        cbHideUserBtn.setChecked(isHideUserMsgsEnabled());
        cbHideUserBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        box.addView(cbHideUserBtn);

        TextView tvPanelH = new TextView(this);
        tvPanelH.setText("语音文字框高度位置（默认屏幕下方 2/3，多行自动往下滚）");
        tvPanelH.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvPanelH.setPadding(0, dp(6), 0, dp(2));
        box.addView(tvPanelH);

        final int[] selPanelPct = new int[] { getVoicePanelHeightPct() };
        final Button[] panelPctBtns = new Button[VOICE_PANEL_PCTS.length];
        LinearLayout panelPctRow = new LinearLayout(this);
        panelPctRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < VOICE_PANEL_PCTS.length; i++) {
            final int idx = i;
            Button b = makeSmallBtn(VOICE_PANEL_LABELS[i], selPanelPct[0] == VOICE_PANEL_PCTS[i] ? "#0D9488" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selPanelPct[0] = VOICE_PANEL_PCTS[idx];
                    for (int k = 0; k < panelPctBtns.length; k++) {
                        panelPctBtns[k].setBackgroundColor(Color.parseColor(k == idx ? "#0D9488" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(3);
            panelPctRow.addView(b, lp);
            panelPctBtns[i] = b;
        }
        box.addView(panelPctRow);

        addSectionHeader(box, "拍照按钮、连拍与底部栏位置");
        final CheckBox cbShowCam = new CheckBox(this);
        cbShowCam.setText("显示左下角「拍照」按钮（左 1/5 拍照 + 右 4/5 点击说话）");
        cbShowCam.setChecked(isShowCameraBtn());
        cbShowCam.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        box.addView(cbShowCam);

        final CheckBox cbCamPrewarm = new CheckBox(this);
        cbCamPrewarm.setText("摄像头常驻预热（前台保持待机秒拍，退后台自动秒关释放）");
        cbCamPrewarm.setChecked(isCamPrewarmEnabled());
        cbCamPrewarm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        box.addView(cbCamPrewarm);

        TextView tvCamDelay = new TextView(this);
        tvCamDelay.setText("提前打开摄像头倒计时（对焦预热 N 秒后自动拍）");
        tvCamDelay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvCamDelay.setPadding(0, dp(6), 0, dp(2));
        box.addView(tvCamDelay);

        final int[] selCamDelay = new int[] { getCamDelaySec() };
        final Button[] camDelayBtns = new Button[CAM_DELAY_OPTS.length];
        LinearLayout camDelayRow = new LinearLayout(this);
        camDelayRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < CAM_DELAY_OPTS.length; i++) {
            final int idx = i;
            Button b = makeSmallBtn(CAM_DELAY_LABELS[i], selCamDelay[0] == CAM_DELAY_OPTS[i] ? "#0D9488" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selCamDelay[0] = CAM_DELAY_OPTS[idx];
                    for (int k = 0; k < camDelayBtns.length; k++) {
                        camDelayBtns[k].setBackgroundColor(Color.parseColor(k == idx ? "#0D9488" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(4);
            camDelayRow.addView(b, lp);
            camDelayBtns[i] = b;
        }
        box.addView(camDelayRow);

        TextView tvCamBurst = new TextView(this);
        tvCamBurst.setText("单拍 / 连拍张数");
        tvCamBurst.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvCamBurst.setPadding(0, dp(6), 0, dp(2));
        box.addView(tvCamBurst);

        final int[] selCamBurst = new int[] { getCamBurstCount() };
        final Button[] camBurstBtns = new Button[CAM_BURST_OPTS.length];
        LinearLayout camBurstRow = new LinearLayout(this);
        camBurstRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < CAM_BURST_OPTS.length; i++) {
            final int idx = i;
            Button b = makeSmallBtn(CAM_BURST_LABELS[i], selCamBurst[0] == CAM_BURST_OPTS[i] ? "#0D9488" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selCamBurst[0] = CAM_BURST_OPTS[idx];
                    for (int k = 0; k < camBurstBtns.length; k++) {
                        camBurstBtns[k].setBackgroundColor(Color.parseColor(k == idx ? "#0D9488" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(4);
            camBurstRow.addView(b, lp);
            camBurstBtns[i] = b;
        }
        box.addView(camBurstRow);

        TextView tvBotPos = new TextView(this);
        tvBotPos.setText("底部操作栏上下位置（默认贴底更紧凑）");
        tvBotPos.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvBotPos.setPadding(0, dp(6), 0, dp(2));
        box.addView(tvBotPos);

        final int[] selBotPos = new int[] { getBottomBarPosMode() };
        final Button[] botPosBtns = new Button[BOT_POS_OPTS.length];
        LinearLayout botPosRow = new LinearLayout(this);
        botPosRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < BOT_POS_OPTS.length; i++) {
            final int idx = i;
            Button b = makeSmallBtn(BOT_POS_LABELS[i], selBotPos[0] == BOT_POS_OPTS[i] ? "#0D9488" : "#334155");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selBotPos[0] = BOT_POS_OPTS[idx];
                    for (int k = 0; k < botPosBtns.length; k++) {
                        botPosBtns[k].setBackgroundColor(Color.parseColor(k == idx ? "#0D9488" : "#334155"));
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(4);
            botPosRow.addView(b, lp);
            botPosBtns[i] = b;
        }
        box.addView(botPosRow);

        sv.addView(box);
        for (int ci = 0; ci < box.getChildCount(); ci++) {
            View ch = box.getChildAt(ci);
            if (ch instanceof CheckBox) {
                ((CheckBox) ch).setTextColor(Color.BLACK);
            } else if (ch instanceof TextView && !(ch instanceof Button) && !(ch instanceof EditText)) {
                TextView tvCh = (TextView) ch;
                if (tvCh.getCurrentTextColor() != Color.parseColor("#1D4ED8")) {
                    tvCh.setTextColor(Color.BLACK);
                    tvCh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                }
            }
        }
        settingsDlgHolder[0] = new AlertDialog.Builder(this)
            .setTitle("极简AI 完整设置")
            .setView(sv)
            .setPositiveButton("保存并生效", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    float tempVal = parseFloatSafe(edTemp.getText().toString(), 0.7f, 0.0f, 2.0f);
                    float topPVal = parseFloatSafe(edTopP.getText().toString(), 0.95f, 0.1f, 1.0f);
                    int ctxVal = parseIntSafe(edCtxTurns.getText().toString(), 12, 1, 30);
                    int maxTokVal = parseIntSafe(edMaxTokens.getText().toString(), 4096, 256, 32768);
                    String mName = edModel.getText().toString().trim();
                    if (mName.length() == 0) mName = DEFAULT_MODEL;
                    prefs.edit()
                        .putString("relay_url", edRelay.getText().toString().trim())
                        .putString("base_url", edBase.getText().toString().trim())
                        .putString("api_protocol", selProtocol[0])
                        .putString("api_key", edKey.getText().toString().trim())
                        .putString("voice_key", edVoice.getText().toString().trim())
                        .putString("model", mName)
                        .putBoolean("thinking_enabled", cbThinking.isChecked())
                        .putBoolean("show_reasoning", cbShowReasoning.isChecked())
                        .putString("effort", selEffort[0])
                        .putString("system_prompt", edSystemPrompt.getText().toString().trim())
                        .putFloat("temperature", tempVal)
                        .putFloat("top_p", topPVal)
                        .putInt("context_turns", ctxVal)
                        .putInt("max_tokens", maxTokVal)
                        .putInt("rec_duration_sec", selRecDur[0])
                        .putInt("rec_tail_delay_sec", selRecTail[0])
                        .putInt("rec_engine_mode", selRecEngine[0])
                        .putInt("stt_mode", selSttMode[0])
                        .putInt("mic_sensitivity_level", selMicSens[0])
                        .putBoolean("allow_hide_user_msgs", cbHideUserBtn.isChecked())
                        .putInt("voice_panel_height_pct", selPanelPct[0])
                        .putBoolean("show_camera_btn", cbShowCam.isChecked())
                        .putBoolean("cam_prewarm_mode", cbCamPrewarm.isChecked())
                        .putInt("cam_delay_sec", selCamDelay[0])
                        .putInt("cam_burst_count", selCamBurst[0])
                        .putInt("bottom_bar_pos", selBotPos[0])
                        .commit();
                    refreshTitle();
                    updateStatusLight(false, true);
                    probeConnectionStatus();
                    if (selRecDur[0] > 0 && selRecEngine[0] != 1) {
                        startPreRollStandby();
                    } else {
                        stopPreRollStandby();
                    }
                    applyBottomBarPosition();
                    if (cbCamPrewarm.isChecked() && cbShowCam.isChecked()) {
                        startCameraPrewarm();
                    } else {
                        releaseCameraNow();
                    }
                    refreshBottomVoiceBar();
                    refreshAllBubbleStyles();
                    Toast.makeText(MainActivity.this, "设置已保存并立即生效", Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private float parseFloatSafe(String s, float def, float min, float max) {
        try {
            float v = Float.parseFloat(s.trim());
            if (v < min) v = min;
            if (v > max) v = max;
            return v;
        } catch (Throwable ignored) {
            return def;
        }
    }

    private int parseIntSafe(String s, int def, int min, int max) {
        try {
            int v = Integer.parseInt(s.trim());
            if (v < min) v = min;
            if (v > max) v = max;
            return v;
        } catch (Throwable ignored) {
            return def;
        }
    }

    private EditText addField(LinearLayout parent, String label, String val, String hint) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.BLACK);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(6), 0, dp(2));
        parent.addView(tv);

        EditText ed = new EditText(this);
        ed.setText(val);
        ed.setHint(hint);
        ed.setTextColor(Color.BLACK);
        ed.setHintTextColor(Color.parseColor("#64748B"));
        ed.setSingleLine(true);
        ed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        parent.addView(ed);
        return ed;
    }

    @SuppressWarnings("deprecation")
    private void copyToClipboard(final String txt) {
        if (txt == null || txt.length() == 0) return;
        mainHandler.post(new Runnable() {
            @Override public void run() {
                try {
                    android.text.ClipboardManager cm = (android.text.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) cm.setText(txt);
                } catch (Throwable ignored) {}
            }
        });
    }

    private void startLanConfigServer() {
        serverRunning = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    configServer = new ServerSocket(8766);
                    while (serverRunning) {
                        Socket s = configServer.accept();
                        handleLanConfigClient(s);
                    }
                } catch (Throwable ignored) {}
            }
        }, "RetroAi-Cfg8766").start();
    }

    private void handleLanConfigClient(final Socket s) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    s.setSoTimeout(6000);
                    java.io.BufferedInputStream bis = new java.io.BufferedInputStream(s.getInputStream());
                    StringBuilder hdr = new StringBuilder();
                    int b, contentLen = 0;
                    while ((b = bis.read()) != -1) {
                        hdr.append((char) b);
                        int l = hdr.length();
                        if (l >= 4 && hdr.charAt(l - 4) == '\r' && hdr.charAt(l - 3) == '\n'
                                && hdr.charAt(l - 2) == '\r' && hdr.charAt(l - 1) == '\n') break;
                        if (l > 4096) break;
                    }
                    String[] lines = hdr.toString().split("\r\n");
                    String path = "/";
                    if (lines.length > 0) {
                        String[] p = lines[0].split(" ");
                        if (p.length >= 2) path = p[1];
                    }
                    for (int i = 1; i < lines.length; i++) {
                        String low = lines[i].toLowerCase(Locale.US);
                        if (low.startsWith("content-length:")) {
                            try { contentLen = Integer.parseInt(lines[i].substring(15).trim()); } catch (Throwable ignored) {}
                        }
                    }
                    byte[] bodyBytes = new byte[Math.max(0, Math.min(contentLen, 65536))];
                    int got = 0;
                    while (got < bodyBytes.length) {
                        int r = bis.read(bodyBytes, got, bodyBytes.length - got);
                        if (r <= 0) break;
                        got += r;
                    }
                    String body = new String(bodyBytes, 0, got, "UTF-8").trim();
                    String respText = "OK";

                    if (lines.length > 0 && lines[0].startsWith("GET ") && (path.equals("/") || path.startsWith("/index"))) {
                        String html = buildWebClipboardHtml();
                        byte[] hb = html.getBytes("UTF-8");
                        String outHdr = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + hb.length + "\r\nConnection: close\r\n\r\n";
                        s.getOutputStream().write(outHdr.getBytes("ASCII"));
                        s.getOutputStream().write(hb);
                        s.getOutputStream().flush();
                        return;
                    } else if (path.startsWith("/clip_del")) {
                        String idStr = body;
                        int qi = path.indexOf("id=");
                        if (qi >= 0) idStr = path.substring(qi + 3).trim();
                        deleteClipItemById(idStr);
                        respText = "DELETED";
                    } else if (path.startsWith("/clip")) {
                        String clipVal = body;
                        if (clipVal.startsWith("text=")) {
                            try { clipVal = URLDecoder.decode(clipVal.substring(5), "UTF-8").trim(); } catch (Throwable ignored) {}
                        }
                        if (clipVal.length() > 0) {
                            addClipRecord(clipVal);
                            copyToClipboard(clipVal);
                            mainHandler.post(new Runnable() {
                                @Override public void run() {
                                    Toast.makeText(MainActivity.this, "已保存到跨设备剪贴板（24h有效）并自动复制！", Toast.LENGTH_LONG).show();
                                }
                            });
                        }
                        respText = "CLIP_SAVED";
                    } else if (path.startsWith("/config")) {
                        SharedPreferences.Editor ed = prefs.edit();
                        String lastVal = "";
                        int count = 0;
                        String[] pairs = body.split("&");
                        for (int i = 0; i < pairs.length; i++) {
                            int eq = pairs[i].indexOf('=');
                            if (eq <= 0) continue;
                            String k = URLDecoder.decode(pairs[i].substring(0, eq), "UTF-8").trim();
                            String v = URLDecoder.decode(pairs[i].substring(eq + 1), "UTF-8").trim();
                            if ("api_key".equals(k) || "voice_key".equals(k) || "relay_url".equals(k)
                                    || "base_url".equals(k) || "model".equals(k) || "effort".equals(k)
                                    || "api_protocol".equals(k) || "system_prompt".equals(k)) {
                                ed.putString(k, v);
                                lastVal = v;
                                count++;
                            }
                        }
                        ed.commit();
                        if (lastVal.length() > 0) copyToClipboard(lastVal);
                        final int cSnap = count;
                        mainHandler.post(new Runnable() {
                            @Override public void run() {
                                refreshTitle();
                                Toast.makeText(MainActivity.this, "已自动保存 " + cSnap + " 项配置并写入剪贴板！", Toast.LENGTH_LONG).show();
                                addSystemTip("已收到电脑推送配置（" + cSnap + " 项），现在可以直接对话或点「语音」说话了！");
                            }
                        });
                        respText = "CONFIG_SAVED:" + count;
                    }
                    byte[] rb = respText.getBytes("UTF-8");
                    String outHdr = "HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: " + rb.length + "\r\nConnection: close\r\n\r\n";
                    s.getOutputStream().write(outHdr.getBytes("ASCII"));
                    s.getOutputStream().write(rb);
                    s.getOutputStream().flush();
                } catch (Throwable ignored) {
                } finally {
                    try { s.close(); } catch (Throwable ignored) {}
                }
            }
        }).start();
    }

    private static final long CLIP_TTL_MS = 24L * 60L * 60L * 1000L;

    private synchronized JSONArray loadValidClipRecords() {
        JSONArray out = new JSONArray();
        long now = System.currentTimeMillis();
        boolean changed = false;
        try {
            String raw = prefs.getString("clip_history_json", "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                long ts = o.optLong("ts", 0L);
                String txt = o.optString("text", "").trim();
                if (txt.length() == 0 || (ts > 0 && now - ts > CLIP_TTL_MS)) {
                    changed = true;
                    continue;
                }
                out.put(o);
            }
            if (changed) {
                prefs.edit().putString("clip_history_json", out.toString()).commit();
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private synchronized void addClipRecord(String text) {
        if (text == null || text.trim().length() == 0) return;
        String clean = text.trim();
        JSONArray cur = loadValidClipRecords();
        JSONArray next = new JSONArray();
        try {
            JSONObject item = new JSONObject();
            item.put("id", String.valueOf(System.currentTimeMillis()));
            item.put("text", clean);
            item.put("ts", System.currentTimeMillis());
            next.put(item);
            for (int i = 0; i < cur.length() && next.length() < 40; i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o != null && !clean.equals(o.optString("text", ""))) {
                    next.put(o);
                }
            }
            prefs.edit().putString("clip_history_json", next.toString()).commit();
        } catch (Throwable ignored) {}
    }

    private synchronized void deleteClipItemById(String id) {
        if (id == null || id.length() == 0) return;
        JSONArray cur = loadValidClipRecords();
        JSONArray next = new JSONArray();
        for (int i = 0; i < cur.length(); i++) {
            JSONObject o = cur.optJSONObject(i);
            if (o != null && !id.equals(o.optString("id", ""))) {
                next.put(o);
            }
        }
        prefs.edit().putString("clip_history_json", next.toString()).commit();
    }

    private String buildWebClipboardHtml() {
        JSONArray arr = loadValidClipRecords();
        StringBuilder sb = new StringBuilder();
        sb.append("<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>极简AI 跨设备剪贴板</title>");
        sb.append("<style>body{background:#0f172a;color:#e2e8f0;font-family:sans-serif;max-width:640px;margin:20px auto;padding:0 14px;}textarea{width:100%;height:96px;background:#1e293b;color:#fff;border:1px solid #334155;border-radius:8px;padding:10px;box-sizing:border-box;}button{background:#0d9488;color:#fff;border:none;border-radius:8px;padding:10px 16px;font-weight:bold;cursor:pointer;margin-top:8px;}.card{background:#1e293b;border:1px solid #334155;border-radius:8px;padding:10px;margin-top:10px;word-break:break-all;}</style></head><body>");
        sb.append("<h3>极简AI 跨设备剪贴板（24小时自动清理）</h3>");
        sb.append("<textarea id=\"t\" placeholder=\"在这里粘贴密钥、链接或任意文字...\"></textarea>");
        sb.append("<button onclick=\"send()\">发送到小破手机</button>");
        sb.append("<script>function send(){var v=document.getElementById('t').value.trim();if(!v)return;fetch('/clip',{method:'POST',body:v}).then(function(){location.reload();});}function del(id){fetch('/clip_del?id='+id,{method:'POST'}).then(function(){location.reload();});}</script>");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "");
            String txt = o.optString("text", "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
            sb.append("<div class=\"card\"><div>").append(txt).append("</div><button style=\"background:#dc2626;padding:4px 10px;font-size:12px\" onclick=\"del('").append(id).append("')\">删除</button></div>");
        }
        sb.append("</body></html>");
        return sb.toString();
    }

    private void syncClipFromRelayAsync(final Runnable onDone) {
        final String relay = cachedActiveRelay.length() > 0 ? cachedActiveRelay : prefs.getString("relay_url", "").trim();
        if (relay.length() == 0) {
            if (onDone != null) mainHandler.post(onDone);
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String u = relay.replaceAll("/+$", "") + "/clip";
                    HttpURLConnection c = openConn(u);
                    c.setConnectTimeout(3000);
                    c.setReadTimeout(4000);
                    if (c.getResponseCode() == 200) {
                        String body = readStream(c.getInputStream());
                        JSONArray arr = new JSONArray(body);
                        for (int i = arr.length() - 1; i >= 0; i--) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o != null) addClipRecord(o.optString("text", ""));
                        }
                    }
                    c.disconnect();
                } catch (Throwable ignored) {}
                if (onDone != null) mainHandler.post(onDone);
            }
        }, "Clip-Sync").start();
    }

    private void pushClipToRelayAsync(final String text) {
        final String relay = cachedActiveRelay.length() > 0 ? cachedActiveRelay : prefs.getString("relay_url", "").trim();
        if (relay.length() == 0 || text == null || text.trim().length() == 0) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    HttpURLConnection c = openConn(relay.replaceAll("/+$", "") + "/clip");
                    c.setRequestMethod("POST");
                    c.setDoOutput(true);
                    c.setConnectTimeout(3000);
                    c.setReadTimeout(4000);
                    byte[] b = text.trim().getBytes("UTF-8");
                    c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
                    c.getOutputStream().write(b);
                    c.getOutputStream().flush();
                    c.getResponseCode();
                    c.disconnect();
                } catch (Throwable ignored) {}
            }
        }, "Clip-Push").start();
    }

    private void showClipboardDialog() {
        syncClipFromRelayAsync(new Runnable() {
            @Override public void run() {
                renderClipboardDialog();
            }
        });
    }

    private void renderClipboardDialog() {
        final JSONArray arr = loadValidClipRecords();
        final String[] labels = new String[arr.length() + 1];
        labels[0] = "+ 新建一条记录（同时同步到网络剪贴板）";
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("HH:mm", Locale.US);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            String txt = o.optString("text", "");
            long ts = o.optLong("ts", System.currentTimeMillis());
            String preview = txt.length() > 36 ? (txt.substring(0, 36) + "...") : txt;
            labels[i + 1] = "[" + sdf.format(new java.util.Date(ts)) + "] " + preview;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("跨设备剪贴板（" + arr.length() + "条 · 24h自动删）");
        b.setItems(labels, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == 0) {
                    showCreateClipDialog();
                } else {
                    JSONObject item = arr.optJSONObject(which - 1);
                    if (item != null) showClipItemActionsDialog(item);
                }
            }
        });
        b.setNeutralButton("清空全部", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                prefs.edit().putString("clip_history_json", "[]").commit();
                Toast.makeText(MainActivity.this, "已清空剪贴板记录", Toast.LENGTH_SHORT).show();
            }
        });
        b.setNegativeButton("关闭", null);
        b.show();
    }

    private void showCreateClipDialog() {
        final EditText ed = new EditText(this);
        ed.setHint("输入或粘贴内容，保存24小时...");
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("新建剪贴板记录");
        b.setView(ed);
        b.setPositiveButton("保存并复制", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                String v = ed.getText().toString().trim();
                if (v.length() > 0) {
                    addClipRecord(v);
                    copyToClipboard(v);
                    pushClipToRelayAsync(v);
                    Toast.makeText(MainActivity.this, "已保存并复制到剪贴板", Toast.LENGTH_SHORT).show();
                }
            }
        });
        b.setNegativeButton("取消", null);
        b.show();
    }

    private void showClipItemActionsDialog(final JSONObject item) {
        final String id = item.optString("id", "");
        final String txt = item.optString("text", "");
        String[] acts = new String[] {
                "复制到系统剪贴板",
                "直接发给 AI 提问",
                "一键设为对话 API Key",
                "一键设为语音识别 Key",
                "删除此条记录"
        };
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle(txt.length() > 28 ? (txt.substring(0, 28) + "...") : txt);
        b.setItems(acts, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == 0) {
                    copyToClipboard(txt);
                    Toast.makeText(MainActivity.this, "已复制！", Toast.LENGTH_SHORT).show();
                } else if (which == 1) {
                    sendPrompt(txt);
                } else if (which == 2) {
                    prefs.edit().putString("api_key", txt).commit();
                    Toast.makeText(MainActivity.this, "已设为对话 API Key", Toast.LENGTH_SHORT).show();
                } else if (which == 3) {
                    prefs.edit().putString("voice_key", txt).commit();
                    Toast.makeText(MainActivity.this, "已设为语音识别 Key", Toast.LENGTH_SHORT).show();
                } else if (which == 4) {
                    deleteClipItemById(id);
                    Toast.makeText(MainActivity.this, "已删除", Toast.LENGTH_SHORT).show();
                    renderClipboardDialog();
                }
            }
        });
        b.setNegativeButton("返回", null);
        b.show();
    }

    private int getInstalledVersionCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionCode;
        } catch (Throwable ignored) {
            return 106;
        }
    }

    private void checkSelfAutoUpdate(final boolean silent) {
        if (autoUpdateBusy) {
            if (!silent) Toast.makeText(this, "正在检查/下载更新中...", Toast.LENGTH_SHORT).show();
            return;
        }
        final String relay = cachedActiveRelay.length() > 0 ? cachedActiveRelay : prefs.getString("relay_url", "http://192.168.5.14:8787").trim().replaceAll("/+$", "");
        if (relay.length() == 0) {
            if (!silent) {
                Toast.makeText(this, "请先填好局域网中转地址（如 http://192.168.5.18:8787）再检查更新", Toast.LENGTH_LONG).show();
            }
            return;
        }
        autoUpdateBusy = true;
        if (!silent) Toast.makeText(this, "正在通过中转检查极简AI新版本...", Toast.LENGTH_SHORT).show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    HttpURLConnection conn = openConn(relay + "/retro_version.json");
                    conn.setConnectTimeout(6000);
                    conn.setReadTimeout(12000);
                    int code = conn.getResponseCode();
                    String body = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
                    conn.disconnect();
                    if (code < 200 || code >= 300) {
                        throw new Exception("HTTP " + code);
                    }
                    JSONObject obj = new JSONObject(body);
                    final int remoteCode = obj.optInt("retroAiVersionCode", 0);
                    final String remoteName = obj.optString("retroAiVersionName", "新版本");
                    final int localCode = getInstalledVersionCode();
                    autoUpdateBusy = false;
                    if (remoteCode > localCode) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("发现极简AI新版本 v" + remoteName)
                                    .setMessage("当前版本 code=" + localCode + "，最新版本 code=" + remoteCode + "。\n点击立即自动下载并拉起安装（免电脑、免SD卡）。")
                                    .setPositiveButton("立即更新", new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface d, int w) {
                                            downloadAndInstallSelfApk(relay + "/ota_apk?target=retroai", remoteName);
                                        }
                                    })
                                    .setNegativeButton("稍后", null)
                                    .show();
                            }
                        });
                    } else if (!silent) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this, "当前已是最新版 (code=" + localCode + ")", Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                } catch (final Throwable e) {
                    autoUpdateBusy = false;
                    if (!silent) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this, "检查更新失败：" + friendlyNetErr(e), Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            }
        }, "RetroAi-OtaCheck").start();
    }

    @SuppressWarnings("deprecation")
    private void downloadAndInstallSelfApk(final String apkUrl, final String verName) {
        if (autoUpdateBusy) return;
        autoUpdateBusy = true;
        addSystemTip("正在后台下载极简AI v" + verName + " 更新包...");
        Toast.makeText(this, "开始下载 v" + verName + "，完成后自动弹出安装", Toast.LENGTH_LONG).show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                FileOutputStream fos = null;
                try {
                    HttpURLConnection conn = openConn(apkUrl);
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(60000);
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) {
                        conn.disconnect();
                        throw new Exception("下载失败 HTTP " + code);
                    }
                    String fname = "RetroAi_update.apk";
                    deleteFile(fname);
                    fos = openFileOutput(fname, MODE_WORLD_READABLE);
                    InputStream is = conn.getInputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    long total = 0L;
                    byte b0 = 0, b1 = 0;
                    while ((n = is.read(buf)) > 0) {
                        if (total == 0 && n >= 2) {
                            b0 = buf[0];
                            b1 = buf[1];
                        }
                        fos.write(buf, 0, n);
                        total += n;
                    }
                    fos.flush();
                    fos.close();
                    fos = null;
                    is.close();
                    conn.disconnect();

                    if (total < 30000L || b0 != 'P' || b1 != 'K') {
                        throw new Exception("下载文件不完整(" + total + "字节)");
                    }
                    final File apkFile = getFileStreamPath(fname);
                    autoUpdateBusy = false;
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            addSystemTip("极简AI v" + verName + " 下载完成，正在拉起系统安装界面...");
                            Intent intent = new Intent(Intent.ACTION_VIEW);
                            intent.setDataAndType(Uri.fromFile(apkFile), "application/vnd.android.package-archive");
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(intent);
                        }
                    });
                } catch (final Throwable e) {
                    if (fos != null) {
                        try { fos.close(); } catch (Throwable ignored) {}
                    }
                    autoUpdateBusy = false;
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            addSystemTip("自动更新失败：" + friendlyNetErr(e));
                            Toast.makeText(MainActivity.this, "自动更新失败：" + friendlyNetErr(e), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }, "RetroAi-OtaDl").start();
    }

    private void releaseAllForegroundResources() {
        // 离开前台/返回主屏时 0 延迟强释放全部麦克风 + 摄像头句柄与后台轮询，绝不占用极速远控等其他软件
        if (pendingTailStop != null) {
            mainHandler.removeCallbacks(pendingTailStop);
            pendingTailStop = null;
        }
        isTailDelaying = false;
        if (isRecording.get()) {
            isRecording.set(false);
            recUsedPreRoll = false;
            mainHandler.removeCallbacks(recTicker);
        }
        AudioRecord rAr = activeRecAr;
        activeRecAr = null;
        if (rAr != null) {
            try { rAr.stop(); } catch (Throwable ignored) {}
            try { rAr.release(); } catch (Throwable ignored) {}
        }
        MediaRecorder mr = fallbackMediaRecorder;
        fallbackMediaRecorder = null;
        if (mr != null) {
            try { mr.stop(); } catch (Throwable ignored) {}
            try { mr.release(); } catch (Throwable ignored) {}
        }
        Thread rt = recThread;
        recThread = null;
        if (rt != null) {
            try { rt.join(600L); } catch (Throwable ignored) {}
        }
        stopPreRollStandby();
        releaseCameraNow();
        if (cameraOverlay != null) {
            cameraOverlay.setVisibility(View.GONE);
        }
        mainHandler.removeCallbacks(connProbeTicker);
        refreshBottomVoiceBar();
    }

    @Override
    public void onBackPressed() {
        if (cameraOverlay != null && cameraOverlay.getVisibility() == View.VISIBLE) {
            closeCameraOverlay();
            return;
        }
        if (topMenuOpen) {
            setTopMenuOpen(false);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 回到前台秒恢复状态灯、预录热待机与摄像头预热
        mainHandler.removeCallbacks(connProbeTicker);
        mainHandler.post(connProbeTicker);
        if (getRecDurationSec() > 0 && getRecEngineMode() != 1) {
            startPreRollStandby();
        }
        if (isCamPrewarmEnabled() && isShowCameraBtn() && camSurfaceReady) {
            startCameraPrewarm();
        }
        refreshBottomVoiceBar();
    }

    @Override
    protected void onPause() {
        releaseAllForegroundResources();
        super.onPause();
    }

    @Override
    protected void onStop() {
        releaseAllForegroundResources();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        serverRunning = false;
        releaseAllForegroundResources();
        try { if (configServer != null) configServer.close(); } catch (Throwable ignored) {}
        super.onDestroy();
    }
}
