package com.pockethub.batchfreezer;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ShortcutHelper {
    public static final String ACTION_OPEN_APP = "com.pockethub.batchfreezer.OPEN_APP";
    public static final String ACTION_FREEZE_ALL = "com.pockethub.batchfreezer.FREEZE_ALL";
    public static final String EXTRA_PKG = "target_pkg";
    public static final String EXTRA_COMPONENT = "target_component";

    private ShortcutHelper() {}

    public static Set<String> getExistingPinnedIds(Context ctx) {
        Set<String> ids = new HashSet<String>();
        if (Build.VERSION.SDK_INT >= 25) {
            ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
            if (sm != null) {
                List<ShortcutInfo> list = sm.getPinnedShortcuts();
                if (list != null) {
                    for (int i = 0; i < list.size(); i++) {
                        ids.add(list.get(i).getId());
                    }
                }
            }
        }
        return ids;
    }

    public static String shortcutIdFor(String pkg) {
        return "bf_" + pkg;
    }

    public static String resolveComponentShort(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent li = pm.getLaunchIntentForPackage(pkg);
            if (li != null && li.getComponent() != null) {
                return li.getComponent().flattenToShortString();
            }
            // 关键修复：应用已冻结时 getLaunchIntentForPackage 会返回 null，必须带 MATCH_DISABLED_COMPONENTS 查出真实启动入口！
            Intent q = new Intent(Intent.ACTION_MAIN);
            q.addCategory(Intent.CATEGORY_LAUNCHER);
            q.setPackage(pkg);
            int flags = Build.VERSION.SDK_INT >= 24
                    ? PackageManager.MATCH_DISABLED_COMPONENTS
                    : PackageManager.GET_DISABLED_COMPONENTS;
            List<android.content.pm.ResolveInfo> ris = pm.queryIntentActivities(q, flags);
            if (ris != null && !ris.isEmpty() && ris.get(0).activityInfo != null) {
                ComponentName cn = new ComponentName(ris.get(0).activityInfo.packageName, ris.get(0).activityInfo.name);
                return cn.flattenToShortString();
            }
        } catch (Throwable ignored) {}
        return "";
    }

    public static boolean requestPinAppShortcut(Context ctx, String pkg, String label, Drawable drawable) {
        Intent launch = new Intent(ctx, ShortcutLaunchActivity.class);
        launch.setAction(ACTION_OPEN_APP);
        launch.putExtra(EXTRA_PKG, pkg);
        String comp = resolveComponentShort(ctx, pkg);
        if (comp.length() > 0) {
            launch.putExtra(EXTRA_COMPONENT, comp);
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION);

        Bitmap bmp = drawableToBitmap(drawable, 192);
        if (Build.VERSION.SDK_INT >= 26) {
            ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) {
                return false;
            }
            ShortcutInfo.Builder builder = new ShortcutInfo.Builder(ctx, shortcutIdFor(pkg))
                    .setShortLabel(safeLabel(label, pkg))
                    .setLongLabel(safeLabel(label, pkg))
                    .setIntent(launch);
            if (bmp != null) {
                builder.setIcon(Icon.createWithBitmap(bmp));
            }
            Intent cbIntent = new Intent(ctx, ShortcutPinnedReceiver.class);
            cbIntent.setAction(ShortcutPinnedReceiver.ACTION_PINNED_CALLBACK);
            cbIntent.putExtra("pkg", pkg);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent pi = PendingIntent.getBroadcast(ctx, pkg.hashCode(), cbIntent, flags);
            return sm.requestPinShortcut(builder.build(), pi.getIntentSender());
        } else {
            Intent add = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            add.putExtra("duplicate", false);
            add.putExtra(Intent.EXTRA_SHORTCUT_NAME, safeLabel(label, pkg));
            if (bmp != null) add.putExtra(Intent.EXTRA_SHORTCUT_ICON, bmp);
            add.putExtra(Intent.EXTRA_SHORTCUT_INTENT, launch);
            ctx.sendBroadcast(add);
            return true;
        }
    }

    public static boolean requestPinFreezeAllShortcut(Context ctx) {
        Intent launch = new Intent(ctx, ShortcutLaunchActivity.class);
        launch.setAction(ACTION_FREEZE_ALL);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION);

        Drawable iconDrw = null;
        try {
            iconDrw = ctx.getPackageManager().getApplicationIcon(ctx.getPackageName());
        } catch (PackageManager.NameNotFoundException ignored) {}
        Bitmap bmp = drawableToBitmap(iconDrw, 192);

        if (Build.VERSION.SDK_INT >= 26) {
            ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) return false;
            ShortcutInfo.Builder builder = new ShortcutInfo.Builder(ctx, "bf_freeze_all")
                    .setShortLabel("一键全冻")
                    .setLongLabel("一键冻结已记录应用")
                    .setIntent(launch);
            if (bmp != null) builder.setIcon(Icon.createWithBitmap(bmp));
            return sm.requestPinShortcut(builder.build(), null);
        } else {
            Intent add = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            add.putExtra("duplicate", false);
            add.putExtra(Intent.EXTRA_SHORTCUT_NAME, "一键全冻");
            if (bmp != null) add.putExtra(Intent.EXTRA_SHORTCUT_ICON, bmp);
            add.putExtra(Intent.EXTRA_SHORTCUT_INTENT, launch);
            ctx.sendBroadcast(add);
            return true;
        }
    }

    private static String safeLabel(String label, String fallback) {
        String s = (label == null || label.trim().length() == 0) ? fallback : label.trim();
        return s.length() > 16 ? s.substring(0, 16) : s;
    }

    public static Bitmap drawableToBitmap(Drawable d, int maxSize) {
        if (d == null) return null;
        if (d instanceof BitmapDrawable) {
            Bitmap b = ((BitmapDrawable) d).getBitmap();
            if (b != null) return b;
        }
        int w = d.getIntrinsicWidth();
        int h = d.getIntrinsicHeight();
        if (w <= 0) w = maxSize;
        if (h <= 0) h = maxSize;
        if (w > maxSize) { h = (int) (h * (maxSize / (float) w)); w = maxSize; }
        if (h > maxSize) { w = (int) (w * (maxSize / (float) h)); h = maxSize; }
        if (w < 1) w = 1;
        if (h < 1) h = 1;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        d.setBounds(0, 0, w, h);
        d.draw(c);
        return out;
    }
}
