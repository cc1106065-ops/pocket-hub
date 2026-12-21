package com.pockethub.updater;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;
import java.util.Enumeration;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 极速下载器 (UpdaterManager v1.0.0)
 * - 纯原生轻量单界面，无冗余依赖，体积极小
 * - 支持 HTTP Range 断点续传 + 断流自动续传 + 3条线路自由切换
 * - 实时显示：大进度条、实时网速(KB/s / MB/s)、已下/总大小(MB)、预计剩余时间
 * - 下载完毕强制校验 字节完整性 + AndroidManifest + META-INF 签名证书，彻底杜绝「未包含任何证书」
 */
public final class MainActivity extends Activity {

    private static final String REPO = "cc1106065-ops/pocket-hub";
    private static final String VERSION_JSON_URL = "https://github.com/" + REPO + "/releases/latest/download/version.json";

    private static final String[] MIRROR_NAMES = {
            "线路1: gh-proxy镜像",
            "线路2: GitHub直连(开梯快)",
            "线路3: ghfast镜像"
    };
    private static final String[] MIRROR_PREFIXES = {
            "https://gh-proxy.com/",
            "",
            "https://ghfast.top/"
    };

    private static final class AppItem {
        final String key;
        final String title;
        final String pkgName;
        final String fileName;
        String latestVer = "未检查";
        int latestCode = 0;
        String rawUrl;

        AppItem(String key, String title, String pkgName, String fileName, String defaultUrl) {
            this.key = key;
            this.title = title;
            this.pkgName = pkgName;
            this.fileName = fileName;
            this.rawUrl = defaultUrl;
        }
    }

    private final AppItem[] apps = new AppItem[] {
            new AppItem("remote", "极速远控", "com.pockethub.remote", "RemoteControl.apk",
                    "https://github.com/" + REPO + "/releases/latest/download/RemoteControl.apk"),
            new AppItem("aichat", "AI软件", "com.pockethub.aichat", "AiChat.apk",
                    "https://github.com/" + REPO + "/releases/latest/download/AiChat.apk"),
            new AppItem("app", "极客中枢", "com.pockethub.app", "PocketHub.apk",
                    "https://github.com/" + REPO + "/releases/latest/download/PocketHub.apk"),
            new AppItem("cam", "独立监控", "com.pockethub.cam", "MonitorApp.apk",
                    "https://github.com/" + REPO + "/releases/latest/download/MonitorApp.apk"),
            new AppItem("print", "极速直打", "com.pockethub.print", "DirectPrint.apk",
                    "https://github.com/" + REPO + "/releases/latest/download/DirectPrint.apk"),
            new AppItem("updater", "下载器自身", "com.pockethub.updater", "UpdaterManager.apk",
                    "https://github.com/" + REPO + "/releases/latest/download/UpdaterManager.apk")
    };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean downloading = new AtomicBoolean(false);
    private final AtomicBoolean cancelFlag = new AtomicBoolean(false);
    private final AtomicBoolean fetchingVersion = new AtomicBoolean(false);

    private boolean isDarkMode = true;
    private boolean autoQueueEnabled = true;
    private boolean isActivityResumed = false;
    private boolean awaitingInstallReturn = false;
    private File pendingInstallFile = null;
    private int pendingInstallIdx = -1;
    private int pendingInstallTargetCode = 0;
    private int lastLaunchedIdx = -1;
    private int lastLaunchedTargetCode = 0;
    private final int[] skippedTargetCodes = new int[6];
    private int selectedAppIdx = 0;
    private int selectedMirrorIdx = 0;
    private Button btnAutoQueueToggle;

    private static final SSLSocketFactory COMPAT_SSL_FACTORY = buildCompatSslFactory();

    private static SSLSocketFactory buildCompatSslFactory() {
        try {
            X509TrustManager tm = new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] c, String a) {}
                @Override public void checkServerTrusted(X509Certificate[] c, String a) {}
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            };
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new javax.net.ssl.TrustManager[] { tm }, new SecureRandom());
            return ctx.getSocketFactory();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static HttpURLConnection openCompatConnection(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        if (conn instanceof HttpsURLConnection && COMPAT_SSL_FACTORY != null) {
            ((HttpsURLConnection) conn).setSSLSocketFactory(COMPAT_SSL_FACTORY);
        }
        return conn;
    }

    private Button[] appBtns;
    private TextView tvMirrorCurrent;
    private Button btnSwitchMirror;
    private Button btnThemeToggle;
    private TextView tvVersionInfo;
    private TextView tvSpeedBig;
    private TextView tvSizeAndPct;
    private TextView tvEtaAndStatus;
    private ProgressBar progressBar;
    private Button btnStartPause;
    private Button btnInstallReady;
    private Button btnClearCache;
    private Button btnSelfUpdateBanner;

    private final Runnable autoRefreshTick = new Runnable() {
        @Override
        public void run() {
            if (!isActivityResumed) return;
            if (!downloading.get()) {
                refreshAppSelectionUI();
                checkAndRunAutoUpdateQueue();
            }
            fetchVersionJson();
            ui.postDelayed(this, 3000L);
        }
    };

    private int findNextOutdatedInstalledApp() {
        for (int i = 0; i < apps.length; i++) {
            AppItem it = apps[i];
            if (it.latestCode <= 0) continue;
            int localCode = getInstalledVersionCode(it.pkgName);
            if (localCode > 0 && it.latestCode > localCode && skippedTargetCodes[i] != it.latestCode) {
                return i;
            }
        }
        return -1;
    }

    private int countPendingUpdates() {
        int c = 0;
        for (int i = 0; i < apps.length; i++) {
            AppItem it = apps[i];
            if (it.latestCode <= 0) continue;
            int localCode = getInstalledVersionCode(it.pkgName);
            if (localCode > 0 && it.latestCode > localCode) c++;
        }
        return c;
    }

    private void checkAndRunAutoUpdateQueue() {
        if (!autoQueueEnabled || !isActivityResumed || downloading.get()
                || awaitingInstallReturn || pendingInstallFile != null) return;
        int nextIdx = findNextOutdatedInstalledApp();
        if (nextIdx < 0) return;
        selectedAppIdx = nextIdx;
        refreshAppSelectionUI();
        AppItem target = apps[nextIdx];
        File ready = getReadyFile(target);
        if (ready.exists() && verifySignedApk(ready)) {
            int pkgCode = getApkArchiveVersionCode(ready);
            if (pkgCode >= target.latestCode && target.latestCode > 0) {
                tvEtaAndStatus.setText("检测到 " + target.title + " 新版包已就绪，正在拉起安装...");
                installApk(ready, nextIdx, target.latestCode);
                return;
            }
            ready.delete();
        }
        int remain = countPendingUpdates();
        tvEtaAndStatus.setText("自动巡检发现 " + remain + " 个更新，正在自动下载：" + target.title);
        getPartFile(target).delete();
        startDownload();
    }

    private int colBg() { return isDarkMode ? 0xFF0B1120 : 0xFFF1F5F9; }
    private int colCard() { return isDarkMode ? 0xFF111827 : 0xFFFFFFFF; }
    private int colBorder() { return isDarkMode ? 0xFF1F2937 : 0xFFCBD5E1; }
    private int colTextMain() { return isDarkMode ? 0xFFF8FAFC : 0xFF0F172A; }
    private int colTextSub() { return isDarkMode ? 0xFF94A3B8 : 0xFF475569; }
    private int colTextBody() { return isDarkMode ? 0xFFCBD5E1 : 0xFF334155; }
    private int colPillIdleBg() { return isDarkMode ? 0xFF1E293B : 0xFFE2E8F0; }
    private int colPillIdleText() { return isDarkMode ? 0xFFCBD5E1 : 0xFF1E293B; }
    private int colPillIdleBorder() { return isDarkMode ? 0xFF334155 : 0xFFCBD5E1; }
    private int colSpeed() { return isDarkMode ? 0xFF38BDF8 : 0xFF0284C7; }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        SharedPreferences sp = getSharedPreferences("updater_prefs", MODE_PRIVATE);
        isDarkMode = sp.getBoolean("dark_mode", false);
        autoQueueEnabled = sp.getBoolean("auto_queue_enabled", true);
        selectedMirrorIdx = sp.getInt("mirror_idx", 0) % MIRROR_NAMES.length;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(colBg());
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(16), dp(14), dp(20));
        scroll.addView(root);

        // Header row with Day/Night toggle
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("极速更新 v4.0.0");
        tvTitle.setTextColor(colTextMain());
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        tvTitle.getPaint().setFakeBoldText(true);
        headerRow.addView(tvTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        btnThemeToggle = makePillBtn(isDarkMode ? "☀ 切白天" : "🌙 切夜间");
        styleButton(btnThemeToggle, colPillIdleBg(), colTextMain(), colPillIdleBorder());
        btnThemeToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getSharedPreferences("updater_prefs", MODE_PRIVATE)
                        .edit().putBoolean("dark_mode", !isDarkMode).apply();
                recreate();
            }
        });
        headerRow.addView(btnThemeToggle, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34)));
        root.addView(headerRow);

        TextView tvSub = new TextView(this);
        tvSub.setText("每秒自动检测全部已装软件 · 发现新版自动逐个下载安装");
        tvSub.setTextColor(colTextSub());
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvSub.setPadding(0, dp(3), 0, dp(10));
        root.addView(tvSub);

        btnAutoQueueToggle = makeActionBtn(
                autoQueueEnabled ? "🤖 自动检测逐个安装：开" : "⏸ 自动检测安装：已暂停（点此开启）",
                autoQueueEnabled ? 0xFF059669 : 0xFF475569,
                0xFFFFFFFF
        );
        btnAutoQueueToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                autoQueueEnabled = !autoQueueEnabled;
                getSharedPreferences("updater_prefs", MODE_PRIVATE)
                        .edit().putBoolean("auto_queue_enabled", autoQueueEnabled).apply();
                if (autoQueueEnabled) {
                    for (int i = 0; i < skippedTargetCodes.length; i++) skippedTargetCodes[i] = 0;
                    awaitingInstallReturn = false;
                }
                refreshAutoQueueBtnUI();
                if (autoQueueEnabled) checkAndRunAutoUpdateQueue();
            }
        });
        LinearLayout.LayoutParams aqLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
        aqLp.bottomMargin = dp(8);
        root.addView(btnAutoQueueToggle, aqLp);

        btnSelfUpdateBanner = makeActionBtn("发现下载器新版本，点此一键原地升级", 0xFF059669, 0xFFFFFFFF);
        btnSelfUpdateBanner.setVisibility(View.GONE);
        btnSelfUpdateBanner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (downloading.get()) {
                    toast("请先暂停当前下载");
                    return;
                }
                selectedAppIdx = 5;
                refreshAppSelectionUI();
                startDownload();
            }
        });
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        bannerLp.bottomMargin = dp(10);
        root.addView(btnSelfUpdateBanner, bannerLp);

        // 1. App selector card
        LinearLayout appCard = makeCard();
        appCard.addView(makeSectionLabel("1. 选择要更新的软件"));

        LinearLayout appRow1 = new LinearLayout(this);
        appRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout appRow2 = new LinearLayout(this);
        appRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams row2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        row2Lp.topMargin = dp(6);
        appBtns = new Button[apps.length];
        for (int i = 0; i < apps.length; i++) {
            final int idx = i;
            Button b = makePillBtn(apps[i].title);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (downloading.get()) {
                        toast("请先暂停当前下载再切换软件");
                        return;
                    }
                    selectedAppIdx = idx;
                    refreshAppSelectionUI();
                }
            });
            LinearLayout targetRow = (i < 3) ? appRow1 : appRow2;
            int colInRow = (i < 3) ? i : (i - 3);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
            if (colInRow > 0) lp.leftMargin = dp(6);
            targetRow.addView(b, lp);
            appBtns[i] = b;
        }
        appCard.addView(appRow1);
        appCard.addView(appRow2, row2Lp);

        tvVersionInfo = new TextView(this);
        tvVersionInfo.setTextColor(colTextBody());
        tvVersionInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvVersionInfo.setPadding(0, dp(10), 0, 0);
        appCard.addView(tvVersionInfo);
        root.addView(appCard);

        // 2. Compact single-row mirror switcher card
        LinearLayout mirrorCard = makeCard();
        mirrorCard.addView(makeSectionLabel("2. 下载线路（默认线路1）"));
        LinearLayout mirrorRow = new LinearLayout(this);
        mirrorRow.setOrientation(LinearLayout.HORIZONTAL);
        mirrorRow.setGravity(Gravity.CENTER_VERTICAL);

        tvMirrorCurrent = new TextView(this);
        tvMirrorCurrent.setTextColor(colTextMain());
        tvMirrorCurrent.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvMirrorCurrent.getPaint().setFakeBoldText(true);
        mirrorRow.addView(tvMirrorCurrent, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        btnSwitchMirror = makePillBtn("切换线路");
        styleButton(btnSwitchMirror, 0xFF0F766E, 0xFFFFFFFF, 0xFF2DD4BF);
        btnSwitchMirror.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectedMirrorIdx = (selectedMirrorIdx + 1) % MIRROR_NAMES.length;
                getSharedPreferences("updater_prefs", MODE_PRIVATE)
                        .edit().putInt("mirror_idx", selectedMirrorIdx).apply();
                refreshMirrorSelectionUI();
                toast("已切换至 " + MIRROR_NAMES[selectedMirrorIdx]);
            }
        });
        mirrorRow.addView(btnSwitchMirror, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)));
        mirrorCard.addView(mirrorRow);
        root.addView(mirrorCard);

        // 3. Live progress dashboard card
        LinearLayout dashCard = makeCard();
        dashCard.addView(makeSectionLabel("3. 实时下载进度与网速"));

        tvSpeedBig = new TextView(this);
        tvSpeedBig.setText("0.0 KB/s");
        tvSpeedBig.setTextColor(colSpeed());
        tvSpeedBig.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f);
        tvSpeedBig.getPaint().setFakeBoldText(true);
        tvSpeedBig.setGravity(Gravity.CENTER_HORIZONTAL);
        tvSpeedBig.setPadding(0, dp(4), 0, dp(4));
        dashCard.addView(tvSpeedBig);

        tvSizeAndPct = new TextView(this);
        tvSizeAndPct.setText("等待开始 · 0.00 / -- MB (0%)");
        tvSizeAndPct.setTextColor(colTextMain());
        tvSizeAndPct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tvSizeAndPct.setGravity(Gravity.CENTER_HORIZONTAL);
        dashCard.addView(tvSizeAndPct);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgress(0);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(18));
        pbLp.topMargin = dp(10);
        pbLp.bottomMargin = dp(6);
        dashCard.addView(progressBar, pbLp);

        tvEtaAndStatus = new TextView(this);
        tvEtaAndStatus.setText("状态：就绪");
        tvEtaAndStatus.setTextColor(colTextSub());
        tvEtaAndStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvEtaAndStatus.setGravity(Gravity.CENTER_HORIZONTAL);
        dashCard.addView(tvEtaAndStatus);

        // Action buttons
        btnStartPause = makeActionBtn("开始下载（支持断点续传）", 0xFF0284C7, 0xFFFFFFFF);
        btnStartPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (downloading.get()) {
                    cancelFlag.set(true);
                    btnStartPause.setText("正在暂停...");
                } else {
                    startDownload();
                }
            }
        });
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        startLp.topMargin = dp(12);
        dashCard.addView(btnStartPause, startLp);

        LinearLayout subActRow = new LinearLayout(this);
        subActRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams subRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        subRowLp.topMargin = dp(8);

        btnInstallReady = makeActionBtn("安装已下载包", 0xFF059669, 0xFFFFFFFF);
        btnInstallReady.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tryInstallExisting();
            }
        });
        LinearLayout.LayoutParams insLp = new LinearLayout.LayoutParams(0, dp(42), 1.3f);
        subActRow.addView(btnInstallReady, insLp);

        btnClearCache = makeActionBtn("清空重下", isDarkMode ? 0xFF334155 : 0xFFFEE2E2, isDarkMode ? 0xFFFCA5A5 : 0xFFDC2626);
        btnClearCache.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (downloading.get()) {
                    toast("请先暂停下载");
                    return;
                }
                clearSelectedFiles();
            }
        });
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        clrLp.leftMargin = dp(8);
        subActRow.addView(btnClearCache, clrLp);
        dashCard.addView(subActRow, subRowLp);

        root.addView(dashCard);

        setContentView(scroll);

        refreshAppSelectionUI();
        refreshMirrorSelectionUI();
    }

    private void refreshAutoQueueBtnUI() {
        if (btnAutoQueueToggle == null) return;
        int pending = countPendingUpdates();
        if (autoQueueEnabled) {
            String suffix = (pending > 0) ? (" · 待更新 " + pending + " 个") : " · 全部最新";
            btnAutoQueueToggle.setText("🤖 自动检测逐个安装：开" + suffix);
            styleButton(btnAutoQueueToggle, 0xFF059669, 0xFFFFFFFF, 0xFF10B981);
        } else {
            btnAutoQueueToggle.setText("⏸ 自动检测安装：已暂停（点此开启）");
            styleButton(btnAutoQueueToggle, 0xFF475569, 0xFFFFFFFF, 0xFF64748B);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isActivityResumed = true;
        if (pendingInstallFile != null) {
            File toInstall = pendingInstallFile;
            int pIdx = pendingInstallIdx;
            int pCode = pendingInstallTargetCode;
            pendingInstallFile = null;
            pendingInstallIdx = -1;
            pendingInstallTargetCode = 0;
            if (toInstall.exists() && verifySignedApk(toInstall)) {
                installApk(toInstall, pIdx, pCode);
                return;
            }
        }
        if (awaitingInstallReturn) {
            awaitingInstallReturn = false;
            if (lastLaunchedIdx >= 0 && lastLaunchedIdx < apps.length) {
                AppItem doneItem = apps[lastLaunchedIdx];
                int nowCode = getInstalledVersionCode(doneItem.pkgName);
                if (nowCode >= lastLaunchedTargetCode && lastLaunchedTargetCode > 0) {
                    getReadyFile(doneItem).delete();
                    getPartFile(doneItem).delete();
                    toast(doneItem.title + " 安装完成，继续检测下一个...");
                } else if (lastLaunchedTargetCode > 0) {
                    skippedTargetCodes[lastLaunchedIdx] = lastLaunchedTargetCode;
                    toast("已跳过 " + doneItem.title + "（可随时手动点「安装已下载包」）");
                }
            }
            lastLaunchedIdx = -1;
            lastLaunchedTargetCode = 0;
        }
        ui.removeCallbacks(autoRefreshTick);
        ui.post(autoRefreshTick);
    }

    @Override
    protected void onPause() {
        isActivityResumed = false;
        super.onPause();
        ui.removeCallbacks(autoRefreshTick);
    }

    private File getWorkDir() {
        File base = getExternalCacheDir();
        if (base == null) base = getCacheDir();
        File dir = new File(base, "mgr_apks");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private File getPartFile(AppItem item) {
        return new File(getWorkDir(), item.fileName + ".part");
    }

    private File getReadyFile(AppItem item) {
        return new File(getWorkDir(), item.fileName);
    }

    private int getInstalledVersionCode(String pkg) {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(pkg, 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return (int) pi.getLongVersionCode();
            }
            return pi.versionCode;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private String getInstalledVersion(String pkg) {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(pkg, 0);
            return "v" + pi.versionName + " (code " + pi.versionCode + ")";
        } catch (Throwable t) {
            return "未安装";
        }
    }

    private void refreshAppSelectionUI() {
        for (int i = 0; i < appBtns.length; i++) {
            boolean sel = (i == selectedAppIdx);
            int lc = getInstalledVersionCode(apps[i].pkgName);
            boolean hasNew = (lc > 0 && apps[i].latestCode > lc);
            appBtns[i].setText(hasNew ? (apps[i].title + " ●") : apps[i].title);
            styleButton(
                    appBtns[i],
                    sel ? 0xFF0284C7 : (hasNew ? 0xFF0F766E : colPillIdleBg()),
                    (sel || hasNew) ? 0xFFFFFFFF : colPillIdleText(),
                    sel ? 0xFF38BDF8 : (hasNew ? 0xFF2DD4BF : colPillIdleBorder())
            );
        }
        refreshAutoQueueBtnUI();
        AppItem item = apps[selectedAppIdx];
        String localVer = getInstalledVersion(item.pkgName);
        int localCode = getInstalledVersionCode(item.pkgName);
        File ready = getReadyFile(item);
        File part = getPartFile(item);
        String cacheHint = "";
        if (ready.exists() && ready.length() > 50_000L) {
            cacheHint = String.format(Locale.US, "\n本地已有完整包：%.2f MB（可直接点「安装已下载包」）", ready.length() / (1024.0 * 1024.0));
        } else if (part.exists() && part.length() > 0L) {
            cacheHint = String.format(Locale.US, "\n检测到断点缓存：已下 %.2f MB（点开始将自动续传）", part.length() / (1024.0 * 1024.0));
        }
        tvVersionInfo.setText("当前本机：" + localVer + "\n云端最新：" + item.latestVer + (item.latestCode > 0 ? " (code " + item.latestCode + ")" : "") + cacheHint);

        if (!downloading.get()) {
            boolean isLatest = (item.latestCode > 0 && localCode >= item.latestCode);
            if (isLatest) {
                btnStartPause.setEnabled(false);
                btnStartPause.setText(item.title + " 已是最新版本");
                styleButton(btnStartPause, isDarkMode ? 0xFF1E293B : 0xFFCBD5E1, isDarkMode ? 0xFF64748B : 0xFF64748B, colBorder());
            } else {
                btnStartPause.setEnabled(true);
                if (localCode > 0 && item.latestCode > localCode) {
                    btnStartPause.setText("下载 " + item.title + " 最新版本");
                } else {
                    btnStartPause.setText("开始下载 " + item.title);
                }
                styleButton(btnStartPause, 0xFF0284C7, 0xFFFFFFFF, 0xFF38BDF8);
            }
        }
    }

    private void refreshMirrorSelectionUI() {
        if (tvMirrorCurrent != null) {
            tvMirrorCurrent.setText("当前：" + MIRROR_NAMES[selectedMirrorIdx]);
        }
    }

    private void fetchVersionJson() {
        if (!fetchingVersion.compareAndSet(false, true)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                int[] order = new int[] { selectedMirrorIdx, 0, 1, 2 };
                boolean ok = false;
                for (int idx : order) {
                    String u = MIRROR_PREFIXES[idx] + VERSION_JSON_URL;
                    HttpURLConnection conn = null;
                    try {
                        conn = openCompatConnection(u);
                        conn.setConnectTimeout(6000);
                        conn.setReadTimeout(8000);
                        conn.setInstanceFollowRedirects(true);
                        conn.setUseCaches(false);
                        conn.setRequestProperty("User-Agent", "PocketHub-UpdaterMgr/1.0");
                        if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                            StringBuilder sb = new StringBuilder();
                            String line;
                            while ((line = br.readLine()) != null) sb.append(line);
                            br.close();
                            JSONObject obj = new JSONObject(sb.toString());
                            apps[0].latestCode = obj.optInt("remoteVersionCode", 0);
                            apps[0].latestVer = "v" + obj.optString("remoteVersionName", "?");
                            // Always keep RemoteControl.apk direct URL so bootstrap bridge never loops back to UpdaterManager.apk

                            apps[1].latestCode = obj.optInt("aiVersionCode", 0);
                            apps[1].latestVer = "v" + obj.optString("aiVersionName", "?");
                            apps[1].rawUrl = obj.optString("aiApkUrl", apps[1].rawUrl);

                            apps[2].latestCode = obj.optInt("versionCode", 0);
                            apps[2].latestVer = "v" + obj.optString("versionName", "?");
                            apps[2].rawUrl = obj.optString("apkUrl", apps[2].rawUrl);

                            apps[3].latestCode = obj.optInt("camVersionCode", 0);
                            apps[3].latestVer = "v" + obj.optString("camVersionName", "?");
                            apps[3].rawUrl = obj.optString("camApkUrl", apps[3].rawUrl);

                            apps[4].latestCode = obj.optInt("printVersionCode", 0);
                            apps[4].latestVer = "v" + obj.optString("printVersionName", "?");
                            apps[4].rawUrl = obj.optString("directPrintApkUrl", apps[4].rawUrl);

                            apps[5].latestCode = obj.optInt("updaterVersionCode", 0);
                            apps[5].latestVer = "v" + obj.optString("updaterVersionName", "?");
                            apps[5].rawUrl = obj.optString("updaterApkUrl", apps[5].rawUrl);

                            final String usedLine = MIRROR_NAMES[idx];
                            ok = true;
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    refreshAppSelectionUI();
                                    int myCode = getInstalledVersionCode(getPackageName());
                                    if (apps[5].latestCode > myCode && myCode > 0) {
                                        btnSelfUpdateBanner.setText("发现下载器新版 " + apps[5].latestVer + "（点此一键原地升级）");
                                        btnSelfUpdateBanner.setVisibility(View.VISIBLE);
                                    } else {
                                        btnSelfUpdateBanner.setVisibility(View.GONE);
                                    }
                                    appendLog("已同步最新版本（通过 " + usedLine + "）");
                                    checkAndRunAutoUpdateQueue();
                                }
                            });
                            break;
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        if (conn != null) conn.disconnect();
                    }
                }
                fetchingVersion.set(false);
                if (!ok) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!downloading.get() && tvEtaAndStatus != null) {
                                tvEtaAndStatus.setText("状态：自动同步重试中（也可直接下载）");
                            }
                        }
                    });
                }
            }
        }, "Fetch-Version").start();
    }

    private void startDownload() {
        if (!downloading.compareAndSet(false, true)) return;
        cancelFlag.set(false);
        final int dlIdx = selectedAppIdx;
        final AppItem item = apps[dlIdx];
        final int dlTargetCode = item.latestCode;
        btnStartPause.setText("暂停下载");
        styleButton(btnStartPause, 0xFFD97706, 0xFFFFFFFF, 0xFFF59E0B);

        new Thread(new Runnable() {
            @Override
            public void run() {
                File partFile = getPartFile(item);
                File readyFile = getReadyFile(item);
                int maxAutoRetries = 8;
                int attempt = 0;
                boolean finished = false;

                while (attempt < maxAutoRetries && !cancelFlag.get()) {
                    attempt++;
                    String urlStr = MIRROR_PREFIXES[selectedMirrorIdx] + item.rawUrl;
                    long existingLen = partFile.exists() ? partFile.length() : 0L;
                    final long existSnap = existingLen;
                    final int attSnap = attempt;
                    final String mirrorSnap = MIRROR_NAMES[selectedMirrorIdx];
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            tvEtaAndStatus.setText("正在连接 " + mirrorSnap + " (第 " + attSnap + " 次)...");
                            appendLog("连接 " + mirrorSnap + (existSnap > 0 ? String.format(Locale.US, " [续传 %.2f MB]", existSnap / (1024.0 * 1024.0)) : ""));
                        }
                    });

                    HttpURLConnection conn = null;
                    RandomAccessFile raf = null;
                    InputStream inp = null;
                    try {
                        conn = openCompatConnection(urlStr);
                        conn.setConnectTimeout(10000);
                        conn.setReadTimeout(20000);
                        conn.setInstanceFollowRedirects(true);
                        conn.setUseCaches(false);
                        conn.setRequestProperty("User-Agent", "PocketHub-UpdaterMgr/1.0");
                        if (existingLen > 0L) {
                            conn.setRequestProperty("Range", "bytes=" + existingLen + "-");
                        }

                        int code = conn.getResponseCode();
                        if (code == 416) {
                            // Range not satisfiable -> check if already complete or corrupt
                            if (verifySignedApk(partFile)) {
                                if (readyFile.exists()) readyFile.delete();
                                if (!partFile.renameTo(readyFile)) {
                                    readyFile = partFile;
                                }
                                finished = true;
                                break;
                            } else {
                                partFile.delete();
                                continue;
                            }
                        }
                        if (code != 200 && code != 206) {
                            final int cSnap = code;
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    appendLog("服务器返回 HTTP " + cSnap + "，准备重试...");
                                }
                            });
                            try { Thread.sleep(1200L); } catch (InterruptedException ignored) {}
                            continue;
                        }

                        boolean isResume = (code == 206 && existingLen > 0L);
                        long contentLen = parseContentLength(conn);
                        long totalBytes;
                        if (isResume) {
                            totalBytes = parseTotalFromContentRange(conn.getHeaderField("Content-Range"));
                            if (totalBytes <= 0L && contentLen > 0L) {
                                totalBytes = existingLen + contentLen;
                            }
                        } else {
                            if (existingLen > 0L) {
                                partFile.delete();
                                existingLen = 0L;
                            }
                            totalBytes = contentLen;
                        }

                        raf = new RandomAccessFile(partFile, "rw");
                        raf.seek(isResume ? existingLen : 0L);
                        long doneBytes = isResume ? existingLen : 0L;

                        inp = conn.getInputStream();
                        byte[] buf = new byte[16 * 1024];
                        long winStartMs = System.currentTimeMillis();
                        long winBytes = 0L;
                        long lastUiMs = 0L;
                        double smoothSpeedBps = 0.0;

                        while (!cancelFlag.get()) {
                            int r = inp.read(buf);
                            if (r <= 0) break;
                            raf.write(buf, 0, r);
                            doneBytes += r;
                            winBytes += r;

                            long now = System.currentTimeMillis();
                            long dt = now - winStartMs;
                            if (dt >= 400L) {
                                double instSpeed = (winBytes * 1000.0) / dt;
                                smoothSpeedBps = (smoothSpeedBps <= 1.0) ? instSpeed : (smoothSpeedBps * 0.6 + instSpeed * 0.4);
                                winStartMs = now;
                                winBytes = 0L;
                            }
                            if (now - lastUiMs >= 200L || (totalBytes > 0L && doneBytes >= totalBytes)) {
                                lastUiMs = now;
                                final long dSnap = doneBytes;
                                final long tSnap = totalBytes;
                                final double spdSnap = smoothSpeedBps;
                                final boolean resSnap = isResume;
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        updateProgressUI(dSnap, tSnap, spdSnap, resSnap);
                                    }
                                });
                            }
                        }
                        raf.getFD().sync();

                        if (cancelFlag.get()) {
                            break;
                        }

                        // Check completeness
                        boolean sizeOk = (totalBytes > 0L) ? (doneBytes == totalBytes && partFile.length() == totalBytes) : (partFile.length() > 50_000L);
                        if (sizeOk) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    tvEtaAndStatus.setText("下载完成，正在校验 ZIP 与签名证书...");
                                }
                            });
                            if (verifySignedApk(partFile)) {
                                if (readyFile.exists()) readyFile.delete();
                                if (!partFile.renameTo(readyFile)) {
                                    // fallback copy not needed on same dir, but just in case
                                    readyFile = partFile;
                                }
                                finished = true;
                                break;
                            } else {
                                partFile.delete();
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        appendLog("校验失败（包损坏或缺少证书），已删残包重下");
                                    }
                                });
                            }
                        } else {
                            final long dSnap = doneBytes;
                            final long tSnap = totalBytes;
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    appendLog(String.format(Locale.US, "网络中断在 %.2f / %.2f MB，自动断点续传...",
                                            dSnap / (1024.0 * 1024.0), tSnap / (1024.0 * 1024.0)));
                                }
                            });
                            try { Thread.sleep(1000L); } catch (InterruptedException ignored) {}
                        }
                    } catch (final Throwable e) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                appendLog("连接波动: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()) + "，自动续传...");
                            }
                        });
                        try { Thread.sleep(1200L); } catch (InterruptedException ignored) {}
                    } finally {
                        try { if (inp != null) inp.close(); } catch (Throwable ignored) {}
                        try { if (raf != null) raf.close(); } catch (Throwable ignored) {}
                        if (conn != null) conn.disconnect();
                    }
                }

                final boolean okFinal = finished;
                final boolean cancelled = cancelFlag.get();
                final File finalApk = readyFile;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (okFinal) {
                            tvSpeedBig.setText("100% 校验通过");
                            progressBar.setProgress(1000);
                            if (isActivityResumed) {
                                tvEtaAndStatus.setText("证书完整 ✓ 正在调起系统安装器...");
                                awaitingInstallReturn = true;
                                downloading.set(false);
                                btnStartPause.setText("开始下载（支持断点续传）");
                                styleButton(btnStartPause, 0xFF0284C7, 0xFFFFFFFF, 0xFF38BDF8);
                                refreshAppSelectionUI();
                                installApk(finalApk, dlIdx, dlTargetCode);
                            } else {
                                pendingInstallFile = finalApk;
                                pendingInstallIdx = dlIdx;
                                pendingInstallTargetCode = dlTargetCode;
                                tvEtaAndStatus.setText("下载完成 ✓ 返回本界面后自动拉起安装");
                                downloading.set(false);
                                btnStartPause.setText("开始下载（支持断点续传）");
                                styleButton(btnStartPause, 0xFF0284C7, 0xFFFFFFFF, 0xFF38BDF8);
                                refreshAppSelectionUI();
                            }
                        } else {
                            if (!cancelled && dlTargetCode > 0) {
                                // 防止网络/校验失败后被自动巡检死循环重下，跳过本轮等待手动点下载或切线路
                                skippedTargetCodes[dlIdx] = dlTargetCode;
                            }
                            downloading.set(false);
                            btnStartPause.setText(cancelled ? "继续下载（断点续传）" : "开始下载（支持断点续传）");
                            styleButton(btnStartPause, 0xFF0284C7, 0xFFFFFFFF, 0xFF38BDF8);
                            refreshAppSelectionUI();
                            if (cancelled) {
                                tvSpeedBig.setText("已暂停");
                                tvEtaAndStatus.setText("已保留断点，随时点「继续下载」或换线路续传");
                            } else {
                                tvSpeedBig.setText("下载中断");
                                tvEtaAndStatus.setText("自动重试未完成（已防死循环跳过），请切线路后点「开始下载」");
                            }
                        }
                    }
                });
            }
        }, "Apk-Downloader").start();
    }

    private static long parseContentLength(HttpURLConnection conn) {
        try {
            String h = conn.getHeaderField("Content-Length");
            if (h != null && h.trim().length() > 0) {
                return Long.parseLong(h.trim());
            }
        } catch (Throwable ignored) {}
        return (long) conn.getContentLength();
    }

    private static long parseTotalFromContentRange(String header) {
        if (header == null) return -1L;
        int slash = header.lastIndexOf('/');
        if (slash < 0 || slash + 1 >= header.length()) return -1L;
        try {
            return Long.parseLong(header.substring(slash + 1).trim());
        } catch (Throwable t) {
            return -1L;
        }
    }

    private void updateProgressUI(long doneBytes, long totalBytes, double speedBps, boolean resumed) {
        String speedStr;
        if (speedBps >= 1024.0 * 1024.0) {
            speedStr = String.format(Locale.US, "%.2f MB/s", speedBps / (1024.0 * 1024.0));
        } else {
            speedStr = String.format(Locale.US, "%.1f KB/s", speedBps / 1024.0);
        }
        tvSpeedBig.setText(speedStr);

        double doneMb = doneBytes / (1024.0 * 1024.0);
        if (totalBytes > 0L) {
            double totalMb = totalBytes / (1024.0 * 1024.0);
            int pct1000 = (int) Math.min(1000L, Math.max(0L, (doneBytes * 1000L) / totalBytes));
            progressBar.setProgress(pct1000);
            tvSizeAndPct.setText(String.format(Locale.US, "%.2f / %.2f MB (%.1f%%)", doneMb, totalMb, pct1000 / 10.0));
            if (speedBps > 100.0) {
                long remSec = (long) ((totalBytes - doneBytes) / speedBps);
                long m = remSec / 60L;
                long s = remSec % 60L;
                tvEtaAndStatus.setText(String.format(Locale.US, "%s · 预计剩余 %02d:%02d",
                        resumed ? "断点续传中" : "高速下载中", m, s));
            } else {
                tvEtaAndStatus.setText(resumed ? "断点续传中 · 测速中..." : "下载中 · 测速中...");
            }
        } else {
            tvSizeAndPct.setText(String.format(Locale.US, "已下载 %.2f MB", doneMb));
            tvEtaAndStatus.setText("下载中（服务器未返回总大小）");
        }
    }

    private boolean verifySignedApk(File file) {
        ZipFile zf = null;
        try {
            if (!file.exists() || file.length() < 50_000L) return false;
            zf = new ZipFile(file);
            if (zf.getEntry("AndroidManifest.xml") == null) return false;
            boolean hasCert = false;
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.startsWith("META-INF/") && (name.endsWith(".RSA") || name.endsWith(".DSA") || name.endsWith(".EC"))) {
                    hasCert = true;
                    break;
                }
            }
            return hasCert;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (zf != null) zf.close(); } catch (Throwable ignored) {}
        }
    }

    private int getApkArchiveVersionCode(File apkFile) {
        try {
            PackageInfo pi = getPackageManager().getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
            if (pi == null) return 0;
            if (Build.VERSION.SDK_INT >= 28) {
                return (int) pi.getLongVersionCode();
            }
            return pi.versionCode;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private void tryInstallExisting() {
        AppItem item = apps[selectedAppIdx];
        File ready = getReadyFile(item);
        if (!ready.exists()) {
            toast("本地还没有下好的完整安装包，请先点「开始下载」");
            return;
        }
        if (!verifySignedApk(ready)) {
            ready.delete();
            refreshAppSelectionUI();
            toast("本地包校验不完整，已自动清理，请重新下载");
            return;
        }
        installApk(ready, selectedAppIdx, item.latestCode);
    }

    private void clearSelectedFiles() {
        AppItem item = apps[selectedAppIdx];
        boolean d1 = getPartFile(item).delete();
        boolean d2 = getReadyFile(item).delete();
        progressBar.setProgress(0);
        tvSpeedBig.setText("0.0 KB/s");
        tvSizeAndPct.setText("已清空缓存 · 0.00 / -- MB (0%)");
        tvEtaAndStatus.setText("状态：就绪");
        refreshAppSelectionUI();
        appendLog("已清理 " + item.title + " 的本地缓存" + ((d1 || d2) ? "" : "（原本为空）"));
    }

    private void installApk(File apkFile, int appIdx, int targetCode) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
                awaitingInstallReturn = false;
                pendingInstallFile = apkFile;
                pendingInstallIdx = appIdx;
                pendingInstallTargetCode = targetCode;
                toast("请先允许「更新」安装未知应用，返回后自动继续安装");
                Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
                perm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(perm);
                return;
            }
            Uri uri = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                    ? FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apkFile)
                    : Uri.fromFile(apkFile);
            awaitingInstallReturn = true;
            lastLaunchedIdx = appIdx;
            lastLaunchedTargetCode = targetCode;
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        } catch (Throwable t) {
            awaitingInstallReturn = false;
            if (appIdx >= 0 && appIdx < skippedTargetCodes.length && targetCode > 0) {
                skippedTargetCodes[appIdx] = targetCode;
            }
            toast("调起安装失败: " + t.getMessage());
            tvEtaAndStatus.setText("调起安装失败：" + t.getMessage() + "（可点下方「安装已下载包」重试）");
        }
    }

    private void appendLog(String msg) {
        // Log card removed per user request; status is shown directly in progress card
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private LinearLayout makeCard() {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(colCard());
        gd.setCornerRadius(dp(12));
        gd.setStroke(dp(1), colBorder());
        ll.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        ll.setLayoutParams(lp);
        return ll;
    }

    private TextView makeSectionLabel(String txt) {
        TextView tv = new TextView(this);
        tv.setText(txt);
        tv.setTextColor(colTextSub());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.getPaint().setFakeBoldText(true);
        tv.setPadding(0, 0, 0, dp(8));
        return tv;
    }

    private Button makePillBtn(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        b.setPadding(dp(6), 0, dp(6), 0);
        styleButton(b, 0xFF1E293B, 0xFFCBD5E1, 0xFF334155);
        return b;
    }

    private Button makeActionBtn(String text, int bgColor, int txtColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        b.getPaint().setFakeBoldText(true);
        styleButton(b, bgColor, txtColor, bgColor);
        return b;
    }

    private void styleButton(Button b, int bg, int fg, int stroke) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(9));
        gd.setStroke(dp(1), stroke);
        b.setBackground(gd);
        b.setTextColor(fg);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        cancelFlag.set(true);
        super.onDestroy();
    }
}
