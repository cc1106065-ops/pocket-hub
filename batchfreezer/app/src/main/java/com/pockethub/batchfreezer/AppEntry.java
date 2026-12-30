package com.pockethub.batchfreezer;

import android.graphics.drawable.Drawable;

public final class AppEntry {
    public final String pkg;
    public final String label;
    public final Drawable icon;
    public final boolean isSystem;
    public boolean isFrozen;
    public boolean hasShortcut;
    public boolean selected;

    public AppEntry(String pkg, String label, Drawable icon, boolean isSystem, boolean isFrozen, boolean hasShortcut) {
        this.pkg = pkg;
        this.label = label;
        this.icon = icon;
        this.isSystem = isSystem;
        this.isFrozen = isFrozen;
        this.hasShortcut = hasShortcut;
        this.selected = false;
    }
}
