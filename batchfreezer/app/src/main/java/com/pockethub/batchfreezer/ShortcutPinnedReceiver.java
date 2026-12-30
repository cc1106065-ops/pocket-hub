package com.pockethub.batchfreezer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class ShortcutPinnedReceiver extends BroadcastReceiver {
    public static final String ACTION_PINNED_CALLBACK = "com.pockethub.batchfreezer.SHORTCUT_PINNED";
    public interface Listener {
        void onShortcutPinned(String pkg);
    }
    private static volatile Listener listener;

    public static void setListener(Listener l) {
        listener = l;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String pkg = intent.getStringExtra("pkg");
        Listener l = listener;
        if (l != null) {
            l.onShortcutPinned(pkg == null ? "" : pkg);
        }
    }
}
