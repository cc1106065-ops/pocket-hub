package com.pockethub.batchfreezer;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public final class OtaUpdater {
    private static final String VERSION_JSON_RAW =
            "https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/batchfreezer_version.json";
    private static final String[] MIRROR_PREFIXES = new String[] {
            "https://ghfast.top/",
            "https://gh-proxy.com/",
            ""
    };

    public static final class UpdateInfo {
        public final int versionCode;
        public final String versionName;
        public final String apkUrl;
        public final String changelog;

        public UpdateInfo(int code, String name, String url, String log) {
            this.versionCode = code;
            this.versionName = name;
            this.apkUrl = url;
            this.changelog = log;
        }
    }

    public interface CheckCallback {
        void onResult(UpdateInfo info, boolean hasUpdate, String error);
    }

    public interface DownloadCallback {
        void onProgress(int pct, String status);
        void onFinished(boolean success, String message);
    }

    private static final Handler UI = new Handler(Looper.getMainLooper());

    private OtaUpdater() {}

    public static int getLocalVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionCode;
        } catch (Throwable ignored) {
            return 1;
        }
    }

    public static String getLocalVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName == null ? "1.0.0" : pi.versionName;
        } catch (Throwable ignored) {
            return "1.0.0";
        }
    }

    public static void checkAsync(final Context ctx, final CheckCallback cb) {
        final int localCode = getLocalVersionCode(ctx);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String lastErr = "网络不可达";
                for (int i = 0; i < MIRROR_PREFIXES.length; i++) {
                    String target = MIRROR_PREFIXES[i] + VERSION_JSON_RAW;
                    try {
                        String body = httpGetText(target, 7500);
                        if (body != null && body.trim().startsWith("{")) {
                            JSONObject obj = new JSONObject(body);
                            int rCode = obj.optInt("versionCode", 0);
                            String rName = obj.optString("versionName", "");
                            String apkUrl = obj.optString("apkUrl", "");
                            String log = obj.optString("changelog", "");
                            if (rCode > 0 && apkUrl.length() > 0) {
                                final UpdateInfo info = new UpdateInfo(rCode, rName, apkUrl, log);
                                final boolean hasUpd = rCode > localCode;
                                UI.post(new Runnable() {
                                    @Override public void run() { cb.onResult(info, hasUpd, null); }
                                });
                                return;
                            }
                        }
                    } catch (Throwable t) {
                        lastErr = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                    }
                }
                final String err = lastErr;
                UI.post(new Runnable() {
                    @Override public void run() { cb.onResult(null, false, err); }
                });
            }
        }).start();
    }

    public static void downloadAndRootInstall(final Context ctx, final UpdateInfo info, final DownloadCallback cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                File dir = ctx.getExternalCacheDir();
                if (dir == null) dir = ctx.getCacheDir();
                File apkFile = new File(dir, "BatchFreezer_update.apk");
                boolean downloaded = false;
                String lastErr = "下载失败";

                for (int i = 0; i < MIRROR_PREFIXES.length; i++) {
                    String urlStr = MIRROR_PREFIXES[i] + info.apkUrl;
                    try {
                        postProgress(cb, 0, "正在连接线路 " + (i + 1) + " 下载 v" + info.versionName + "...");
                        downloadFile(urlStr, apkFile, cb);
                        if (apkFile.exists() && apkFile.length() > 20000L) {
                            downloaded = true;
                            break;
                        }
                    } catch (Throwable t) {
                        lastErr = t.getMessage() == null ? "下载中断" : t.getMessage();
                    }
                }

                if (!downloaded) {
                    postFinished(cb, false, "下载失败：" + lastErr);
                    return;
                }

                postProgress(cb, 100, "下载完成，正在通过 Root 静默覆盖安装...");
                String tmpPath = "/data/local/tmp/batchfreezer_ota.apk";
                String cmd = "cp "" + apkFile.getAbsolutePath() + "" " + tmpPath
                        + " && chmod 644 " + tmpPath
                        + " && pm install -r -d " + tmpPath
                        + "; rm -f " + tmpPath;
                String res = RootHelper.exec(cmd);
                if (res != null && res.toLowerCase().contains("success")) {
                    postFinished(cb, true, "已静默升级到 v" + info.versionName + "，重新打开即可生效");
                } else {
                    postFinished(cb, false, "Root 安装返回：" + (res == null || res.length() == 0 ? "无输出（请检查 Root 授权）" : res));
                }
            }
        }).start();
    }

    private static void postProgress(final DownloadCallback cb, final int pct, final String status) {
        UI.post(new Runnable() {
            @Override public void run() { cb.onProgress(pct, status); }
        });
    }

    private static void postFinished(final DownloadCallback cb, final boolean ok, final String msg) {
        UI.post(new Runnable() {
            @Override public void run() { cb.onFinished(ok, msg); }
        });
    }

    private static String httpGetText(String urlStr, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "BatchFreezer-OTA");
        try {
            if (conn.getResponseCode() != 200) throw new Exception("HTTP " + conn.getResponseCode());
            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private static void downloadFile(String urlStr, File dst, DownloadCallback cb) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(20000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "BatchFreezer-OTA");
        try {
            if (conn.getResponseCode() != 200) throw new Exception("HTTP " + conn.getResponseCode());
            long total = conn.getContentLength();
            InputStream in = conn.getInputStream();
            FileOutputStream out = new FileOutputStream(dst);
            byte[] buf = new byte[16384];
            long done = 0L;
            int lastPct = -1;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                if (total > 0) {
                    int pct = (int) (done * 100L / total);
                    if (pct != lastPct && (pct % 5 == 0 || pct == 100)) {
                        lastPct = pct;
                        postProgress(cb, pct, "正在下载更新 " + pct + "%...");
                    }
                }
            }
            out.flush();
            out.close();
            in.close();
        } finally {
            conn.disconnect();
        }
    }
}
