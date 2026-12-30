package com.pockethub.batchfreezer;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

public final class ShortcutLaunchActivity extends Activity {
    public static final String PREFS = "batchfreezer_prefs";
    public static final String KEY_MANAGED_PKGS = "managed_pkgs";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        overridePendingTransition(0, 0);
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        overridePendingTransition(0, 0);
        handleIntent(intent);
    }

    private void handleIntent(final Intent intent) {
        if (intent == null) {
            finishInstant();
            return;
        }
        String action = intent.getAction();
        if (ShortcutHelper.ACTION_FREEZE_ALL.equals(action)) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
                    Set<String> saved = sp.getStringSet(KEY_MANAGED_PKGS, new HashSet<String>());
                    final int count = saved.size();
                    if (count > 0) {
                        RootHelper.freezePackages(new ArrayList<String>(saved));
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(getApplicationContext(),
                                    count > 0 ? ("已一键冻结 " + count + " 个应用") : "暂无已记录的冻结列表，请先在批量冰屋里冻结或勾选",
                                    Toast.LENGTH_SHORT).show();
                            finishInstant();
                        }
                    });
                }
            }).start();
            return;
        }

        final String pkg = intent.getStringExtra(ShortcutHelper.EXTRA_PKG);
        final String comp = intent.getStringExtra(ShortcutHelper.EXTRA_COMPONENT);
        if (pkg == null || pkg.trim().length() == 0) {
            finishInstant();
            return;
        }

        // 快速通道 1：如果应用本来就没冻结，直接原生秒开（0ms Root 开销、0 过场动画）
        PackageManager pm = getPackageManager();
        Intent direct = pm.getLaunchIntentForPackage(pkg);
        if (direct != null) {
            direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            try {
                startActivity(direct);
                finishInstant();
                return;
            } catch (Throwable ignored) {}
        }

        // 快速通道 2：已冻结应用 -> 走常驻 su 单条合并命令「解冻 + 直拉 Activity」，不重启 su、不二次扫包
        new Thread(new Runnable() {
            @Override
            public void run() {
                RootHelper.enableAndLaunchFast(pkg, comp);
                // 极速结束中转页，把界面完全交给目标应用
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        finishInstant();
                    }
                });
            }
        }).start();
    }

    private void finishInstant() {
        finish();
        overridePendingTransition(0, 0);
    }
}
