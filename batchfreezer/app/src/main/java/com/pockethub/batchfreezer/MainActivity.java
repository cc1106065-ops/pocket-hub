package com.pockethub.batchfreezer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class MainActivity extends Activity {
    private static final int FILTER_FROZEN = 0;
    private static final int FILTER_USER = 1;
    private static final int FILTER_ALL = 2;
    private static final int FILTER_SYSTEM = 3;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final List<AppEntry> allApps = new ArrayList<AppEntry>();
    private final List<AppEntry> shownApps = new ArrayList<AppEntry>();
    private final List<AppEntry> pinQueue = new ArrayList<AppEntry>();
    private boolean pinRunning = false;
    private int pinTotal = 0;
    private int pinDone = 0;
    private int currentFilter = FILTER_FROZEN;
    private boolean rootOk = false;

    private TextView lblSubtitle;
    private TextView lblSelectedCount;
    private EditText edtSearch;
    private Button[] filterBtns = new Button[4];
    private ListView listView;
    private AppListAdapter adapter;
    private Button btnBatchShortcut;
    private Button btnBatchFreeze;
    private Button btnBatchUnfreeze;
    private Button btnBatchOpen;
    private Button btnOta;
    private OtaUpdater.UpdateInfo pendingUpdate;

    private final Runnable pinNextRunnable = new Runnable() {
        @Override
        public void run() {
            sendNextPinInQueue();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        ShortcutPinnedReceiver.setListener(new ShortcutPinnedReceiver.Listener() {
            @Override
            public void onShortcutPinned(final String pkg) {
                uiHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        markShortcutCreated(pkg);
                        if (pinRunning) {
                            uiHandler.removeCallbacks(pinNextRunnable);
                            uiHandler.postDelayed(pinNextRunnable, 220L);
                        }
                    }
                });
            }
        });
        refreshAppsAsync();
        uiHandler.postDelayed(new Runnable() {
            @Override public void run() { checkForUpdates(true); }
        }, 1600L);
    }

    @Override
    protected void onDestroy() {
        ShortcutPinnedReceiver.setListener(null);
        uiHandler.removeCallbacks(pinNextRunnable);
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

        // Top Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(0xFF0F172A);
        header.setPadding(dp(12), dp(10), dp(10), dp(10));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);

        TextView lblTitle = new TextView(this);
        lblTitle.setText("批量冰屋 v" + OtaUpdater.getLocalVersionName(this));
        lblTitle.setTextColor(0xFFF8FAFC);
        lblTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        lblTitle.getPaint().setFakeBoldText(true);
        titleBox.addView(lblTitle);

        lblSubtitle = new TextView(this);
        lblSubtitle.setText("正在检测 Root 与已冻结应用...");
        lblSubtitle.setTextColor(0xFF94A3B8);
        lblSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        titleBox.addView(lblSubtitle);

        header.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnFreezeShortcut = makeSmallBtn("建全冻图标", 0xFF334155);
        btnFreezeShortcut.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean ok = ShortcutHelper.requestPinFreezeAllShortcut(MainActivity.this);
                Toast.makeText(MainActivity.this,
                        ok ? "已请求创建「一键全冻」桌面图标" : "当前桌面不支持创建快捷方式",
                        Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams fsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        fsLp.rightMargin = dp(6);
        header.addView(btnFreezeShortcut, fsLp);

        btnOta = makeSmallBtn("查更新", 0xFF0F766E);
        btnOta.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pendingUpdate != null) {
                    promptInstallUpdate(pendingUpdate);
                } else {
                    checkForUpdates(false);
                }
            }
        });
        LinearLayout.LayoutParams otaLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        otaLp.rightMargin = dp(6);
        header.addView(btnOta, otaLp);

        Button btnRefresh = makeSmallBtn("刷新", 0xFF0284C7);
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshAppsAsync();
            }
        });
        header.addView(btnRefresh, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));

        root.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Search box
        edtSearch = new EditText(this);
        edtSearch.setHint("搜索应用名称或包名...");
        edtSearch.setHintTextColor(0xFF64748B);
        edtSearch.setTextColor(0xFFF1F5F9);
        edtSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        edtSearch.setSingleLine(true);
        edtSearch.setBackground(roundBg(0xFF1E293B, 8f));
        edtSearch.setPadding(dp(12), dp(8), dp(12), dp(8));
        edtSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { applyFilter(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.setMargins(dp(10), dp(8), dp(10), dp(6));
        root.addView(edtSearch, sLp);

        // Filter row
        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setPadding(dp(10), 0, dp(10), dp(6));
        String[] labels = { "已冻结", "第三方", "全部", "系统" };
        for (int i = 0; i < 4; i++) {
            final int f = i;
            Button b = makeSmallBtn(labels[i], 0xFF1E293B);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    currentFilter = f;
                    updateFilterStyle();
                    applyFilter();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1f);
            if (i < 3) lp.rightMargin = dp(6);
            filterBtns[i] = b;
            filterRow.addView(b, lp);
        }
        root.addView(filterRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateFilterStyle();

        // Selection utility row
        LinearLayout selRow = new LinearLayout(this);
        selRow.setOrientation(LinearLayout.HORIZONTAL);
        selRow.setGravity(Gravity.CENTER_VERTICAL);
        selRow.setPadding(dp(12), dp(2), dp(10), dp(6));

        lblSelectedCount = new TextView(this);
        lblSelectedCount.setText("已选 0 项 · 点图标可直接解冻打开");
        lblSelectedCount.setTextColor(0xFF94A3B8);
        lblSelectedCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        selRow.addView(lblSelectedCount, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnAll = makeSmallBtn("全选", 0xFF1E293B);
        btnAll.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setAllShownSelected(true); }
        });
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28));
        aLp.rightMargin = dp(5);
        selRow.addView(btnAll, aLp);

        Button btnInv = makeSmallBtn("反选", 0xFF1E293B);
        btnInv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { invertShownSelection(); }
        });
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28));
        iLp.rightMargin = dp(5);
        selRow.addView(btnInv, iLp);

        Button btnClr = makeSmallBtn("清空", 0xFF1E293B);
        btnClr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { clearAllSelection(); }
        });
        selRow.addView(btnClr, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));

        root.addView(selRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // App list
        listView = new ListView(this);
        listView.setDividerHeight(dp(1));
        adapter = new AppListAdapter();
        listView.setAdapter(adapter);
        root.addView(listView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom Batch Action Bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0xFF0F172A);
        bar.setPadding(dp(8), dp(8), dp(8), dp(10));

        btnBatchShortcut = makeBarBtn("批量建快捷方式", 0xFF0284C7);
        btnBatchShortcut.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBatchCreateShortcuts(); }
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(42), 1.45f);
        b1.rightMargin = dp(5);
        bar.addView(btnBatchShortcut, b1);

        btnBatchOpen = makeBarBtn("批量打开", 0xFF0F766E);
        btnBatchOpen.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBatchOpenApps(); }
        });
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, dp(42), 0.95f);
        b2.rightMargin = dp(5);
        bar.addView(btnBatchOpen, b2);

        btnBatchFreeze = makeBarBtn("冻结", 0xFFD97706);
        btnBatchFreeze.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBatchFreeze(true); }
        });
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, dp(42), 0.72f);
        b3.rightMargin = dp(5);
        bar.addView(btnBatchFreeze, b3);

        btnBatchUnfreeze = makeBarBtn("解冻", 0xFF059669);
        btnBatchUnfreeze.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBatchFreeze(false); }
        });
        bar.addView(btnBatchUnfreeze, new LinearLayout.LayoutParams(0, dp(42), 0.72f));

        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);
    }

    private Button makeSmallBtn(String text, int bg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        b.setAllCaps(false);
        b.setBackground(roundBg(bg, 7f));
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    private Button makeBarBtn(String text, int bg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        b.getPaint().setFakeBoldText(true);
        b.setAllCaps(false);
        b.setBackground(roundBg(bg, 8f));
        b.setPadding(dp(4), 0, dp(4), 0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    private void updateFilterStyle() {
        for (int i = 0; i < filterBtns.length; i++) {
            if (filterBtns[i] == null) continue;
            filterBtns[i].setBackground(roundBg(i == currentFilter ? 0xFF0284C7 : 0xFF1E293B, 7f));
        }
    }

    private void refreshAppsAsync() {
        lblSubtitle.setText("正在扫描应用与冻结状态...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean hasSu = RootHelper.hasRoot();
                final Set<String> disabled = hasSu ? RootHelper.getDisabledPackages() : new HashSet<String>();
                final Set<String> pinnedIds = ShortcutHelper.getExistingPinnedIds(MainActivity.this);
                final PackageManager pm = getPackageManager();
                final String selfPkg = getPackageName();
                final List<ApplicationInfo> infos = pm.getInstalledApplications(PackageManager.GET_META_DATA);
                final List<AppEntry> result = new ArrayList<AppEntry>();
                int frozenCount = 0;
                for (int i = 0; i < infos.size(); i++) {
                    ApplicationInfo ai = infos.get(i);
                    if (ai == null || selfPkg.equals(ai.packageName)) continue;
                    boolean isSys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                            && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
                    boolean isFrozen = disabled.contains(ai.packageName) || !ai.enabled;
                    if (isFrozen) frozenCount++;
                    String label;
                    try {
                        CharSequence cs = pm.getApplicationLabel(ai);
                        label = cs == null ? ai.packageName : cs.toString();
                    } catch (Throwable ignored) {
                        label = ai.packageName;
                    }
                    boolean hasSc = pinnedIds.contains(ShortcutHelper.shortcutIdFor(ai.packageName));
                    result.add(new AppEntry(ai.packageName, label, ai.loadIcon(pm), isSys, isFrozen, hasSc));
                }
                Collections.sort(result, new Comparator<AppEntry>() {
                    @Override
                    public int compare(AppEntry a, AppEntry b) {
                        if (a.isFrozen != b.isFrozen) return a.isFrozen ? -1 : 1;
                        if (a.isSystem != b.isSystem) return a.isSystem ? 1 : -1;
                        return a.label.compareToIgnoreCase(b.label);
                    }
                });
                final int finalFrozen = frozenCount;
                uiHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        rootOk = hasSu;
                        allApps.clear();
                        allApps.addAll(result);
                        // 若默认“已冻结”为空，自动切到“第三方”方便直接勾选
                        if (currentFilter == FILTER_FROZEN && finalFrozen == 0) {
                            currentFilter = FILTER_USER;
                            updateFilterStyle();
                        }
                        lblSubtitle.setText((hasSu ? "Root 已授权" : "未获 Root（请授权）")
                                + " · 已冻结 " + finalFrozen + " 个 · 共 " + result.size() + " 个");
                        applyFilter();
                    }
                });
            }
        }).start();
    }

    private void applyFilter() {
        String q = edtSearch.getText() == null ? "" : edtSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        shownApps.clear();
        for (int i = 0; i < allApps.size(); i++) {
            AppEntry e = allApps.get(i);
            if (currentFilter == FILTER_FROZEN && !e.isFrozen) continue;
            if (currentFilter == FILTER_USER && e.isSystem) continue;
            if (currentFilter == FILTER_SYSTEM && !e.isSystem) continue;
            if (q.length() > 0) {
                boolean matchName = e.label.toLowerCase(Locale.ROOT).contains(q);
                boolean matchPkg = e.pkg.toLowerCase(Locale.ROOT).contains(q);
                if (!matchName && !matchPkg) continue;
            }
            shownApps.add(e);
        }
        adapter.notifyDataSetChanged();
        updateSelectedLabel();
    }

    private List<AppEntry> getSelectedEntries() {
        List<AppEntry> out = new ArrayList<AppEntry>();
        for (int i = 0; i < allApps.size(); i++) {
            AppEntry e = allApps.get(i);
            if (e.selected) out.add(e);
        }
        return out;
    }

    private void updateSelectedLabel() {
        int sel = 0;
        for (int i = 0; i < allApps.size(); i++) {
            if (allApps.get(i).selected) sel++;
        }
        lblSelectedCount.setText("已选 " + sel + " / " + shownApps.size() + " 项 · 点图标直接解冻打开");
    }

    private void setAllShownSelected(boolean sel) {
        for (int i = 0; i < shownApps.size(); i++) {
            shownApps.get(i).selected = sel;
        }
        adapter.notifyDataSetChanged();
        updateSelectedLabel();
    }

    private void invertShownSelection() {
        for (int i = 0; i < shownApps.size(); i++) {
            shownApps.get(i).selected = !shownApps.get(i).selected;
        }
        adapter.notifyDataSetChanged();
        updateSelectedLabel();
    }

    private void clearAllSelection() {
        for (int i = 0; i < allApps.size(); i++) {
            allApps.get(i).selected = false;
        }
        adapter.notifyDataSetChanged();
        updateSelectedLabel();
    }

    private void markShortcutCreated(String pkg) {
        for (int i = 0; i < allApps.size(); i++) {
            if (allApps.get(i).pkg.equals(pkg)) {
                allApps.get(i).hasShortcut = true;
            }
        }
        adapter.notifyDataSetChanged();
    }

    private void onBatchCreateShortcuts() {
        List<AppEntry> picked = getSelectedEntries();
        if (picked.isEmpty()) {
            Toast.makeText(this, "请先勾选要创建快捷方式的应用", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<AppEntry> toCreate = new ArrayList<AppEntry>();
        int skipped = 0;
        for (int i = 0; i < picked.size(); i++) {
            AppEntry e = picked.get(i);
            if (e.hasShortcut) skipped++;
            else toCreate.add(e);
        }
        if (toCreate.isEmpty()) {
            Toast.makeText(this, "所选 " + picked.size() + " 个应用都已存在快捷方式", Toast.LENGTH_SHORT).show();
            return;
        }
        final String msg = "准备批量创建 " + toCreate.size() + " 个桌面快捷方式"
                + (skipped > 0 ? "（自动跳过已存在的 " + skipped + " 个）" : "")
                + "。\n\n若系统桌面逐个弹出确认框，请依次点「添加」，程序会自动队列接力下一个。";
        new AlertDialog.Builder(this)
                .setTitle("批量创建快捷方式")
                .setMessage(msg)
                .setPositiveButton("开始创建", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        pinQueue.clear();
                        pinQueue.addAll(toCreate);
                        pinTotal = toCreate.size();
                        pinDone = 0;
                        pinRunning = true;
                        sendNextPinInQueue();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void sendNextPinInQueue() {
        if (!pinRunning) return;
        if (pinQueue.isEmpty()) {
            pinRunning = false;
            Toast.makeText(this, "批量创建队列已全部发送完成（" + pinDone + "/" + pinTotal + "）", Toast.LENGTH_LONG).show();
            return;
        }
        AppEntry next = pinQueue.remove(0);
        pinDone++;
        boolean ok = ShortcutHelper.requestPinAppShortcut(this, next.pkg, next.label, next.icon);
        if (!ok) {
            pinRunning = false;
            Toast.makeText(this, "当前桌面拒绝创建快捷方式，请在系统设置开启「桌面快捷方式」权限", Toast.LENGTH_LONG).show();
            return;
        }
        lblSubtitle.setText("批量创建中 " + pinDone + "/" + pinTotal + "：" + next.label);
        // 兜底定时器：防止部分桌面不回调 BroadcastReceiver 导致队列卡住
        uiHandler.removeCallbacks(pinNextRunnable);
        uiHandler.postDelayed(pinNextRunnable, 1300L);
    }

    private void onBatchFreeze(final boolean freeze) {
        if (!rootOk) {
            Toast.makeText(this, "尚未获取 Root 权限", Toast.LENGTH_SHORT).show();
            return;
        }
        List<AppEntry> picked = getSelectedEntries();
        if (picked.isEmpty()) {
            Toast.makeText(this, "请先勾选要" + (freeze ? "冻结" : "解冻") + "的应用", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<String> pkgs = new ArrayList<String>();
        for (int i = 0; i < picked.size(); i++) {
            pkgs.add(picked.get(i).pkg);
        }
        Toast.makeText(this, "正在批量" + (freeze ? "冻结" : "解冻") + " " + pkgs.size() + " 个应用...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (freeze) {
                    RootHelper.freezePackages(pkgs);
                    saveManagedPackages(pkgs, true);
                } else {
                    RootHelper.unfreezePackages(pkgs);
                }
                uiHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(MainActivity.this,
                                "已完成批量" + (freeze ? "冻结" : "解冻") + "（" + pkgs.size() + " 个）",
                                Toast.LENGTH_SHORT).show();
                        refreshAppsAsync();
                    }
                });
            }
        }).start();
    }

    private void onBatchOpenApps() {
        List<AppEntry> picked = getSelectedEntries();
        if (picked.isEmpty()) {
            Toast.makeText(this, "请先勾选要打开的应用", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<String> pkgs = new ArrayList<String>();
        for (int i = 0; i < picked.size(); i++) {
            pkgs.add(picked.get(i).pkg);
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < pkgs.size(); i++) {
                    String p = pkgs.get(i);
                    String comp = ShortcutHelper.resolveComponentShort(MainActivity.this, p);
                    RootHelper.enableAndLaunchFast(p, comp);
                    try { Thread.sleep(220L); } catch (InterruptedException ignored) {}
                }
                uiHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        refreshAppsAsync();
                    }
                });
            }
        }).start();
    }

    private void launchSingleApp(final AppEntry entry) {
        Intent sc = new Intent(this, ShortcutLaunchActivity.class);
        sc.setAction(ShortcutHelper.ACTION_OPEN_APP);
        sc.putExtra(ShortcutHelper.EXTRA_PKG, entry.pkg);
        String comp = ShortcutHelper.resolveComponentShort(this, entry.pkg);
        if (comp.length() > 0) sc.putExtra(ShortcutHelper.EXTRA_COMPONENT, comp);
        startActivity(sc);
    }

    private void checkForUpdates(final boolean silent) {
        if (!silent) {
            Toast.makeText(this, "正在检查新版本...", Toast.LENGTH_SHORT).show();
        }
        OtaUpdater.checkAsync(this, new OtaUpdater.CheckCallback() {
            @Override
            public void onResult(OtaUpdater.UpdateInfo info, boolean hasUpdate, String error) {
                if (error != null) {
                    if (!silent) Toast.makeText(MainActivity.this, "检查更新失败：" + error, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (hasUpdate && info != null) {
                    pendingUpdate = info;
                    if (btnOta != null) {
                        btnOta.setText("升v" + info.versionName);
                        btnOta.setBackground(roundBg(0xFFD97706, 7f));
                    }
                    promptInstallUpdate(info);
                } else if (!silent) {
                    Toast.makeText(MainActivity.this,
                            "当前已是最新版 v" + OtaUpdater.getLocalVersionName(MainActivity.this),
                            Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void promptInstallUpdate(final OtaUpdater.UpdateInfo info) {
        String msg = "发现新版本：v" + info.versionName + " (Code " + info.versionCode + ")\n"
                + (info.changelog != null && info.changelog.length() > 0 ? info.changelog : "优化性能与体验")
                + "\n\n已配置固定签名，可直接 Root 一键静默覆盖升级（保留桌面快捷方式）。";
        new AlertDialog.Builder(this)
                .setTitle("发现新版本")
                .setMessage(msg)
                .setPositiveButton("立即升级", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        OtaUpdater.downloadAndRootInstall(MainActivity.this, info, new OtaUpdater.DownloadCallback() {
                            @Override
                            public void onProgress(int pct, String status) {
                                lblSubtitle.setText(status);
                            }

                            @Override
                            public void onFinished(boolean success, String message) {
                                lblSubtitle.setText(message);
                                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                })
                .setNegativeButton("稍后", null)
                .show();
    }

    private void saveManagedPackages(List<String> pkgs, boolean add) {
        SharedPreferences sp = getSharedPreferences(ShortcutLaunchActivity.PREFS, MODE_PRIVATE);
        Set<String> set = new HashSet<String>(sp.getStringSet(ShortcutLaunchActivity.KEY_MANAGED_PKGS, new HashSet<String>()));
        if (add) set.addAll(pkgs);
        else set.removeAll(pkgs);
        sp.edit().putStringSet(ShortcutLaunchActivity.KEY_MANAGED_PKGS, set).apply();
    }

    private final class AppListAdapter extends BaseAdapter {
        @Override public int getCount() { return shownApps.size(); }
        @Override public Object getItem(int position) { return shownApps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder h;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(8), dp(10), dp(8));
                row.setBackgroundColor(0xFF111827);

                CheckBox cb = new CheckBox(MainActivity.this);
                cb.setFocusable(false);
                row.addView(cb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                ImageView iv = new ImageView(MainActivity.this);
                LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(40), dp(40));
                ivLp.setMargins(dp(6), 0, dp(10), 0);
                row.addView(iv, ivLp);

                LinearLayout info = new LinearLayout(MainActivity.this);
                info.setOrientation(LinearLayout.VERTICAL);

                TextView tvName = new TextView(MainActivity.this);
                tvName.setTextColor(0xFFF8FAFC);
                tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                tvName.setSingleLine(true);
                tvName.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(tvName);

                TextView tvPkg = new TextView(MainActivity.this);
                tvPkg.setTextColor(0xFF64748B);
                tvPkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                tvPkg.setSingleLine(true);
                tvPkg.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(tvPkg);

                row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView tvBadge = new TextView(MainActivity.this);
                tvBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                tvBadge.setPadding(dp(7), dp(3), dp(7), dp(3));
                row.addView(tvBadge, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                h = new ViewHolder(row, cb, iv, tvName, tvPkg, tvBadge);
                row.setTag(h);
                convertView = row;
            } else {
                h = (ViewHolder) convertView.getTag();
            }

            final AppEntry entry = shownApps.get(position);
            h.iv.setImageDrawable(entry.icon);
            h.tvName.setText(entry.label + (entry.hasShortcut ? "  [已建快捷]" : ""));
            h.tvPkg.setText(entry.pkg);

            if (entry.isFrozen) {
                h.tvBadge.setText("已冻结");
                h.tvBadge.setTextColor(0xFF38BDF8);
                h.tvBadge.setBackground(roundBg(0xFF0C4A6E, 6f));
            } else {
                h.tvBadge.setText("启用中");
                h.tvBadge.setTextColor(0xFF34D399);
                h.tvBadge.setBackground(roundBg(0xFF064E3B, 6f));
            }

            h.cb.setOnCheckedChangeListener(null);
            h.cb.setChecked(entry.selected);
            h.cb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    entry.selected = ((CheckBox) v).isChecked();
                    updateSelectedLabel();
                }
            });

            h.iv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launchSingleApp(entry);
                }
            });

            final ViewHolder vh = h;
            vh.row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    entry.selected = !entry.selected;
                    vh.cb.setChecked(entry.selected);
                    updateSelectedLabel();
                }
            });

            return convertView;
        }
    }

    private static final class ViewHolder {
        final View row;
        final CheckBox cb;
        final ImageView iv;
        final TextView tvName;
        final TextView tvPkg;
        final TextView tvBadge;

        ViewHolder(View row, CheckBox cb, ImageView iv, TextView tvName, TextView tvPkg, TextView tvBadge) {
            this.row = row;
            this.cb = cb;
            this.iv = iv;
            this.tvName = tvName;
            this.tvPkg = tvPkg;
            this.tvBadge = tvBadge;
        }
    }
}
