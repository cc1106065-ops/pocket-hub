package com.pockethub.retroai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.ClipboardManager;
import android.text.InputType;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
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

    private SharedPreferences prefs;
    private Handler mainHandler;
    private SSLSocketFactory compatSsl;

    private TextView tvTitle;
    private ScrollView scrollChat;
    private LinearLayout chatContainer;
    private EditText etInput;
    private Button btnVoice;
    private Button btnSend;

    private final List<String[]> history = new ArrayList<String[]>();
    private boolean isBusy = false;
    private volatile boolean serverRunning = true;
    private ServerSocket configServer;

    // 录音状态
    private final AtomicBoolean isRecording = new AtomicBoolean(false);
    private ByteArrayOutputStream pcmBuf;
    private Thread recThread;
    private long recStartMs = 0L;

    // 思考进度动画
    private TextView activeThinkingView = null;
    private int thinkPct = 10;
    private boolean thinkingActive = false;

    private final Runnable thinkTicker = new Runnable() {
        @Override
        public void run() {
            if (!thinkingActive || activeThinkingView == null) return;
            if (thinkPct < 96) {
                thinkPct += (thinkPct < 55 ? 6 : (thinkPct < 82 ? 3 : 1));
                if (thinkPct > 98) thinkPct = 98;
            }
            activeThinkingView.setText("思考中 " + thinkPct + "% ...");
            mainHandler.postDelayed(this, 260L);
        }
    };

    private final Runnable recTicker = new Runnable() {
        @Override
        public void run() {
            if (!isRecording.get()) return;
            long sec = (System.currentTimeMillis() - recStartMs) / 1000L;
            btnVoice.setText("停" + sec + "s");
            mainHandler.postDelayed(this, 400L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        mainHandler = new Handler(Looper.getMainLooper());
        initCompatSsl();
        autoLoadLocalKeyIfEmpty();
        buildUi();
        addSystemTip("极简AI v4.0.4 已就绪（监听 8766 端口）\n可直接由电脑推送密钥/中转地址，自动保存并写入剪贴板。");
        startLanConfigServer();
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

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#111318"));

        // 顶部栏
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setBackgroundColor(Color.parseColor("#1B1F2A"));
        topBar.setPadding(dp(8), dp(6), dp(8), dp(6));
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        tvTitle = new TextView(this);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lpTitle = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(tvTitle, lpTitle);

        Button btnClip = makeTopBtn("剪贴板", "#0F766E");
        btnClip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showClipboardDialog();
            }
        });
        topBar.addView(btnClip);

        Button btnNew = makeTopBtn("新对话", "#263247");
        btnNew.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                history.clear();
                chatContainer.removeAllViews();
                addSystemTip("已开启新对话");
            }
        });
        LinearLayout.LayoutParams lpNew = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpNew.leftMargin = dp(4);
        topBar.addView(btnNew, lpNew);

        Button btnSet = makeTopBtn("设置", "#1A73E8");
        btnSet.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSettingsDialog();
            }
        });
        LinearLayout.LayoutParams lpSet = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpSet.leftMargin = dp(6);
        topBar.addView(btnSet, lpSet);

        root.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 中部聊天区
        scrollChat = new ScrollView(this);
        chatContainer = new LinearLayout(this);
        chatContainer.setOrientation(LinearLayout.VERTICAL);
        chatContainer.setPadding(dp(8), dp(8), dp(8), dp(8));
        scrollChat.addView(chatContainer, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scrollChat, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 底部输入栏
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(Color.parseColor("#1B1F2A"));
        bottomBar.setPadding(dp(6), dp(5), dp(6), dp(5));
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);

        btnVoice = new Button(this);
        btnVoice.setText("语音");
        btnVoice.setTextColor(Color.WHITE);
        btnVoice.setBackgroundColor(Color.parseColor("#0D9488"));
        btnVoice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnVoice.setPadding(dp(8), dp(6), dp(8), dp(6));
        btnVoice.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleVoiceRecord();
            }
        });
        bottomBar.addView(btnVoice, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)));

        etInput = new EditText(this);
        etInput.setHint("问问 " + getModel() + "...");
        etInput.setHintTextColor(Color.parseColor("#8A94A6"));
        etInput.setTextColor(Color.WHITE);
        etInput.setBackgroundColor(Color.parseColor("#252B38"));
        etInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        etInput.setPadding(dp(8), dp(6), dp(8), dp(6));
        etInput.setMaxLines(3);
        LinearLayout.LayoutParams lpIn = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpIn.leftMargin = dp(5);
        lpIn.rightMargin = dp(5);
        bottomBar.addView(etInput, lpIn);

        btnSend = new Button(this);
        btnSend.setText("发送");
        btnSend.setTextColor(Color.WHITE);
        btnSend.setBackgroundColor(Color.parseColor("#1A73E8"));
        btnSend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnSend.setPadding(dp(10), dp(6), dp(10), dp(6));
        btnSend.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String txt = etInput.getText().toString().trim();
                if (txt.length() > 0) {
                    etInput.setText("");
                    sendPrompt(txt);
                }
            }
        });
        bottomBar.addView(btnSend, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)));

        root.addView(bottomBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        refreshTitle();
    }

    private Button makeTopBtn(String text, String hexBg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.parseColor(hexBg));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setPadding(dp(8), dp(4), dp(8), dp(4));
        return b;
    }

    private String getModel() {
        return prefs.getString("model", DEFAULT_MODEL);
    }

    private void refreshTitle() {
        String relay = prefs.getString("relay_url", "").trim();
        String mode = relay.length() > 0 ? "中转" : "直连";
        tvTitle.setText(getModel() + " (" + mode + ")");
        if (etInput != null) etInput.setHint("问问 " + getModel() + "...");
    }

    private void scrollToBottom() {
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
        tv.setTextColor(Color.parseColor("#94A3B8"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setPadding(dp(6), dp(4), dp(6), dp(6));
        chatContainer.addView(tv);
        scrollToBottom();
    }

    private TextView addBubble(final String text, boolean isUser) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTextColor(isUser ? Color.WHITE : Color.parseColor("#F1F5F9"));
        tv.setBackgroundColor(isUser ? Color.parseColor("#1E3A5F") : Color.parseColor("#1D222D"));
        tv.setPadding(dp(10), dp(8), dp(10), dp(8));
        tv.setLineSpacing(dp(3), 1.0f);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        if (isUser) {
            lp.leftMargin = dp(36);
        } else {
            lp.rightMargin = dp(12);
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
        scrollToBottom();
        return tv;
    }

    private void toggleVoiceRecord() {
        if (isBusy) {
            Toast.makeText(this, "AI 正在回复中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        if (isRecording.get()) {
            stopVoiceAndTranscribe();
        } else {
            startVoiceRecord();
        }
    }

    private void startVoiceRecord() {
        final String voiceKey = prefs.getString("voice_key", BuildSecrets.DEFAULT_VOICE_KEY).trim();
        if (voiceKey.length() == 0) {
            Toast.makeText(this, "请先点右上角「设置」填入硅基流动语音 Key", Toast.LENGTH_LONG).show();
            showSettingsDialog();
            return;
        }
        final int rate = 16000;
        int minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) minBuf = 4096;
        final int bufSize = minBuf * 2;
        AudioRecord ar = null;
        try {
            ar = new AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
            if (ar.getState() != AudioRecord.STATE_INITIALIZED) {
                ar.release();
                ar = null;
            }
        } catch (Throwable t) {
            ar = null;
        }
        if (ar == null) {
            Toast.makeText(this, "无法打开麦克风", Toast.LENGTH_SHORT).show();
            return;
        }

        final AudioRecord recorder = ar;
        pcmBuf = new ByteArrayOutputStream(32768);
        isRecording.set(true);
        recStartMs = System.currentTimeMillis();
        btnVoice.setBackgroundColor(Color.parseColor("#E11D48"));
        btnVoice.setText("停0s");
        mainHandler.postDelayed(recTicker, 400L);

        recThread = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] chunk = new byte[bufSize];
                int maxBytes = rate * 2 * 60; // 最长60秒，保护小破机内存
                try {
                    recorder.startRecording();
                    while (isRecording.get() && pcmBuf.size() < maxBytes) {
                        int n = recorder.read(chunk, 0, chunk.length);
                        if (n > 0) pcmBuf.write(chunk, 0, n);
                    }
                } catch (Throwable ignored) {
                } finally {
                    try { recorder.stop(); } catch (Throwable ignored) {}
                    try { recorder.release(); } catch (Throwable ignored) {}
                }
            }
        }, "RetroAi-Rec");
        recThread.start();
    }

    private void stopVoiceAndTranscribe() {
        isRecording.set(false);
        mainHandler.removeCallbacks(recTicker);
        btnVoice.setBackgroundColor(Color.parseColor("#0D9488"));
        btnVoice.setText("识别中");
        isBusy = true;

        final Thread t = recThread;
        final ByteArrayOutputStream captured = pcmBuf;
        recThread = null;
        pcmBuf = null;

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (t != null) t.join(800L);
                } catch (Throwable ignored) {}
                final byte[] pcm = captured != null ? captured.toByteArray() : new byte[0];
                if (pcm.length < 3200) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            isBusy = false;
                            btnVoice.setText("语音");
                            Toast.makeText(MainActivity.this, "录音太短，请再说一次", Toast.LENGTH_SHORT).show();
                        }
                    });
                    return;
                }
                final byte[] wav = pcmToWav(pcm, 16000);
                final String voiceKey = prefs.getString("voice_key", BuildSecrets.DEFAULT_VOICE_KEY).trim();
                final String relay = prefs.getString("relay_url", "").trim();
                final boolean isGroqKey = voiceKey.startsWith("gsk_");
                final String endpoint = relay.length() > 0
                        ? (relay.replaceAll("/+$", "") + "/voice")
                        : (isGroqKey
                            ? "https://api.groq.com/openai/v1/audio/transcriptions"
                            : "https://api.siliconflow.cn/v1/audio/transcriptions");

                try {
                    final String text = uploadWav(endpoint, voiceKey, wav);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            isBusy = false;
                            btnVoice.setText("语音");
                            if (text.length() > 0) {
                                sendPrompt(text);
                            } else {
                                Toast.makeText(MainActivity.this, "未识别到语音", Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                } catch (final Throwable e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            isBusy = false;
                            btnVoice.setText("语音");
                            addSystemTip("语音失败：" + friendlyNetErr(e));
                        }
                    });
                }
            }
        }, "RetroAi-Asr").start();
    }

    private String uploadWav(String endpoint, String voiceKey, byte[] wav) throws Exception {
        String boundary = "----RetroAi" + System.currentTimeMillis();
        HttpURLConnection conn = openConn(endpoint);
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Authorization", "Bearer " + voiceKey);
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

        DataOutputStream dos = new DataOutputStream(conn.getOutputStream());
        dos.writeBytes("--" + boundary + "\r\n");
        dos.writeBytes("Content-Disposition: form-data; name=\"model\"\r\n\r\n");
        String vModel = voiceKey.startsWith("gsk_") ? "whisper-large-v3-turbo" : "FunAudioLLM/SenseVoiceSmall";
        dos.write(vModel.getBytes("UTF-8"));
        dos.writeBytes("\r\n--" + boundary + "\r\n");
        dos.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\n");
        dos.writeBytes("Content-Type: audio/wav\r\n\r\n");
        dos.write(wav);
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
        if (isBusy) return;
        final String apiKey = prefs.getString("api_key", BuildSecrets.DEFAULT_AI_KEY).trim();
        if (apiKey.length() == 0) {
            Toast.makeText(this, "请先在「设置」里填入 API Key", Toast.LENGTH_LONG).show();
            showSettingsDialog();
            return;
        }
        isBusy = true;
        btnSend.setText("...");
        addBubble(userText, true);
        history.add(new String[]{"user", userText});
        if (history.size() > 12) {
            history.remove(0);
            history.remove(0);
        }

        activeThinkingView = addBubble("思考中 10% ...", false);
        thinkPct = 10;
        thinkingActive = true;
        mainHandler.postDelayed(thinkTicker, 260L);

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String reply = callResponsesApi(apiKey);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            thinkingActive = false;
                            mainHandler.removeCallbacks(thinkTicker);
                            if (activeThinkingView != null) {
                                activeThinkingView.setText(reply);
                                activeThinkingView = null;
                            }
                            history.add(new String[]{"assistant", reply});
                            isBusy = false;
                            btnSend.setText("发送");
                            scrollToBottom();
                        }
                    });
                } catch (final Throwable e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            thinkingActive = false;
                            mainHandler.removeCallbacks(thinkTicker);
                            if (activeThinkingView != null) {
                                activeThinkingView.setText("请求失败：" + friendlyNetErr(e));
                                activeThinkingView = null;
                            }
                            isBusy = false;
                            btnSend.setText("发送");
                            scrollToBottom();
                        }
                    });
                }
            }
        }, "RetroAi-Chat").start();
    }

    private String callResponsesApi(String apiKey) throws Exception {
        String relay = prefs.getString("relay_url", "").trim();
        String baseUrl = relay.length() > 0 ? relay : prefs.getString("base_url", DEFAULT_BASE_URL).trim();
        if (baseUrl.length() == 0) baseUrl = DEFAULT_BASE_URL;
        baseUrl = baseUrl.replaceAll("/+$", "");
        String endpoint = baseUrl.endsWith("/v1") ? (baseUrl + "/responses") : (baseUrl + "/v1/responses");

        JSONObject req = new JSONObject();
        req.put("model", getModel());
        JSONArray inputArr = new JSONArray();
        for (int i = 0; i < history.size(); i++) {
            String[] pair = history.get(i);
            JSONObject item = new JSONObject();
            item.put("role", pair[0]);
            item.put("content", pair[1]);
            inputArr.put(item);
        }
        req.put("input", inputArr);

        String effort = prefs.getString("effort", DEFAULT_EFFORT).trim();
        if (effort.length() > 0 && !"none".equalsIgnoreCase(effort)) {
            JSONObject r = new JSONObject();
            r.put("effort", effort);
            req.put("reasoning", r);
        }

        HttpURLConnection conn = openConn(endpoint);
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(90000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");

        byte[] outBytes = req.toString().getBytes("UTF-8");
        OutputStream os = conn.getOutputStream();
        os.write(outBytes);
        os.flush();
        os.close();

        int code = conn.getResponseCode();
        String body = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
        conn.disconnect();

        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + ": " + body.substring(0, Math.min(body.length(), 140)));
        }
        return parseResponsesText(body);
    }

    private String parseResponsesText(String body) {
        try {
            JSONObject root = new JSONObject(body);
            String direct = root.optString("output_text", "").trim();
            if (direct.length() > 0) return direct;
            StringBuilder sb = new StringBuilder();
            JSONArray out = root.optJSONArray("output");
            if (out != null) {
                for (int i = 0; i < out.length(); i++) {
                    JSONObject item = out.optJSONObject(i);
                    if (item == null) continue;
                    JSONArray content = item.optJSONArray("content");
                    if (content == null) continue;
                    for (int j = 0; j < content.length(); j++) {
                        JSONObject c = content.optJSONObject(j);
                        if (c == null) continue;
                        String t = c.optString("text", "");
                        if (t.length() > 0) sb.append(t);
                    }
                }
            }
            if (sb.length() > 0) return sb.toString().trim();
            JSONArray choices = root.optJSONArray("choices");
            if (choices != null && choices.length() > 0) {
                JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
                if (msg != null) return msg.optString("content", "").trim();
            }
        } catch (Throwable ignored) {}
        return body;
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
        if (m.toLowerCase().contains("ssl") || m.toLowerCase().contains("handshake") || m.toLowerCase().contains("protocol")) {
            return "安卓2.3不支持直连HTTPS，请在「设置」填局域网中转地址（如 http://192.168.x.x:8787）";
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

    private void showSettingsDialog() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(8), dp(12), dp(8));

        final EditText edRelay = addField(box, "局域网中转地址（安卓2.3强烈推荐）", prefs.getString("relay_url", ""), "http://192.168.1.x:8787");
        final EditText edKey = addField(box, "OpenMinds API Key（填一次永久保存）", prefs.getString("api_key", ""), "sk-...");
        final EditText edVoice = addField(box, "硅基流动语音 Key（免梯免费）", prefs.getString("voice_key", ""), "sk-...");
        final EditText edModel = addField(box, "模型名称", getModel(), "gpt-6.1-sol");
        final EditText edEffort = addField(box, "思考等级 (none/minimal/low/medium/high)", prefs.getString("effort", DEFAULT_EFFORT), "low");
        final EditText edBase = addField(box, "直连 Base URL（留空走默认）", prefs.getString("base_url", DEFAULT_BASE_URL), DEFAULT_BASE_URL);

        sv.addView(box);
        new AlertDialog.Builder(this)
            .setTitle("极简AI 设置")
            .setView(sv)
            .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    prefs.edit()
                        .putString("relay_url", edRelay.getText().toString().trim())
                        .putString("api_key", edKey.getText().toString().trim())
                        .putString("voice_key", edVoice.getText().toString().trim())
                        .putString("model", edModel.getText().toString().trim().length() > 0 ? edModel.getText().toString().trim() : DEFAULT_MODEL)
                        .putString("effort", edEffort.getText().toString().trim())
                        .putString("base_url", edBase.getText().toString().trim())
                        .commit();
                    refreshTitle();
                    Toast.makeText(MainActivity.this, "设置已永久保存", Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private EditText addField(LinearLayout parent, String label, String val, String hint) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setPadding(0, dp(6), 0, dp(2));
        parent.addView(tv);

        EditText ed = new EditText(this);
        ed.setText(val);
        ed.setHint(hint);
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
                        String low = lines[i].toLowerCase();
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
                            if ("api_key".equals(k) || "voice_key".equals(k) || "relay_url".equals(k) || "base_url".equals(k) || "model".equals(k)) {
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
        final String relay = prefs.getString("relay_url", "").trim();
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
        final String relay = prefs.getString("relay_url", "").trim();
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
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US);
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
                "填入下方对话框",
                "一键设为 OpenMinds API Key",
                "一键设为 语音识别 Key",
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
                    etInput.setText(txt);
                    etInput.setSelection(txt.length());
                } else if (which == 2) {
                    prefs.edit().putString("api_key", txt).commit();
                    Toast.makeText(MainActivity.this, "已设为 OpenMinds API Key", Toast.LENGTH_SHORT).show();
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

    @Override
    protected void onDestroy() {
        serverRunning = false;
        try { if (configServer != null) configServer.close(); } catch (Throwable ignored) {}
        super.onDestroy();
    }
}
