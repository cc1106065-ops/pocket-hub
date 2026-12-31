package com.pockethub.retroaudiorx;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * FxSound-style 1:1 Audio DSP Engine (5 Effects + 20-Band 0.1dB EQ + 2 Editable Presets).
 * Anchors all 10 FxSound frequencies (62, 116, 250, 397, 735, 1.36k, 2.52k, 5.35k, 8.64k, 13.8k Hz)
 * plus 10 smoothly interpolated intermediate bands (total 20 bands, 0.1 dB step).
 * Stored persistently on RetroAudioRx as Single Source of Truth for multi-device 1s sync.
 */
public final class FxSoundEngine {
    public static final int PRESET_COUNT = 2;
    public static final int FX_COUNT = 5;
    public static final int BAND_COUNT = 20;
    public static final int MIN_TENTHS = -120; // -12.0 dB
    public static final int MAX_TENTHS = 120;  // +12.0 dB

    public static final String[] PRESET_NAMES = { "自定义1 (TV)", "自定义2 (Movies)" };
    public static final String[] FX_NAMES = { "清晰度", "环境", "环绕声", "动态增强", "低音增强" };
    public static final int[] FREQS = {
            31, 45, 62, 85, 116,
            170, 250, 320, 397, 540,
            735, 1000, 1360, 1850, 2520,
            3700, 5350, 6800, 8640, 13800
    };
    public static final String[] BAND_LABELS = {
            "31Hz", "45Hz", "62Hz", "85Hz", "116Hz",
            "170Hz", "250Hz", "320Hz", "397Hz", "540Hz",
            "735Hz", "1.0k", "1.36k", "1.85k", "2.52k",
            "3.7k", "5.35k", "6.8k", "8.64k", "13.8k"
    };

    private static final int[][] DEFAULT_FX = {
            { 0, 0, 0, 0, 0 }, // 自定义1 (TV)
            { 0, 0, 1, 0, 0 }  // 自定义2 (Movies): 环绕声=1
    };

    // Smoothly interpolated 20-band defaults anchored exactly to user's FxSound TV & Movies photos (tenths of dB)
    private static final int[][] DEFAULT_EQ_TENTHS = {
            { -40, -40, -40, -40, -40, -35, -30, -25, -20, -5, 10, 15, 20, 25, 30, 30, 30, 30, 30, 20 },
            {   0,   0,   0,  20,  40,  35,  30,  15,   0,  0,  0,  0,  0,  0,  0,  5, 10, 15, 20, 10 }
    };

    private static final String PREFS = "retro_fxsound20_v104";
    private static final int SHIFT = 14;
    private static final int ONE_Q14 = 1 << SHIFT;

    private static final class Snapshot {
        final boolean enabled;
        final int activeBands;
        final int preampQ14;
        final int surroundQ14;
        final int ambienceQ14;
        final int dynamicQ14;
        final int[] b0, b1, b2, a1, a2;

        Snapshot(boolean enabled, int activeBands, int preampQ14,
                 int surroundQ14, int ambienceQ14, int dynamicQ14,
                 int[] b0, int[] b1, int[] b2, int[] a1, int[] a2) {
            this.enabled = enabled;
            this.activeBands = activeBands;
            this.preampQ14 = preampQ14;
            this.surroundQ14 = surroundQ14;
            this.ambienceQ14 = ambienceQ14;
            this.dynamicQ14 = dynamicQ14;
            this.b0 = b0; this.b1 = b1; this.b2 = b2; this.a1 = a1; this.a2 = a2;
        }
    }

    private SharedPreferences prefs;
    private boolean enabled = true;
    private int activePreset = 0;
    private long revision = 1L;
    private int sampleRate = 44100;

    private final int[][] fxVals = new int[PRESET_COUNT][FX_COUNT];
    private final int[][] eqTenths = new int[PRESET_COUNT][BAND_COUNT];

    private static final int MAX_BIQUADS = BAND_COUNT + 2;
    private final int[] x1L = new int[MAX_BIQUADS];
    private final int[] x2L = new int[MAX_BIQUADS];
    private final int[] y1L = new int[MAX_BIQUADS];
    private final int[] y2L = new int[MAX_BIQUADS];
    private final int[] x1R = new int[MAX_BIQUADS];
    private final int[] x2R = new int[MAX_BIQUADS];
    private final int[] y1R = new int[MAX_BIQUADS];
    private final int[] y2R = new int[MAX_BIQUADS];

    private static final int AMB_LEN = 1024;
    private final short[] ambBufL = new short[AMB_LEN];
    private final short[] ambBufR = new short[AMB_LEN];
    private int ambPos = 0;

    private volatile Snapshot snapshot = new Snapshot(
            true, 0, ONE_Q14, 0, 0, 0,
            new int[0], new int[0], new int[0], new int[0], new int[0]);

    public synchronized void init(Context ctx) {
        if (ctx != null && prefs == null) {
            prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            enabled = prefs.getBoolean("enabled", true);
            activePreset = clamp(prefs.getInt("preset", 0), 0, PRESET_COUNT - 1);
            revision = Math.max(1L, prefs.getLong("rev", 1L));
            for (int p = 0; p < PRESET_COUNT; p++) {
                for (int f = 0; f < FX_COUNT; f++) {
                    fxVals[p][f] = clamp(prefs.getInt("p" + p + "_fx" + f, DEFAULT_FX[p][f]), 0, 10);
                }
                for (int b = 0; b < BAND_COUNT; b++) {
                    eqTenths[p][b] = clamp(prefs.getInt("p" + p + "_eq" + b, DEFAULT_EQ_TENTHS[p][b]), MIN_TENTHS, MAX_TENTHS);
                }
            }
            rebuildSnapshot();
        }
    }

    public synchronized void setSampleRate(int sr) {
        if (sr < 8000 || sr > 48000) sr = 44100;
        if (this.sampleRate != sr) {
            this.sampleRate = sr;
            resetStates();
            rebuildSnapshot();
        }
    }

    public synchronized String getSummaryText() {
        if (!enabled) return "FxSound 音效：已关闭（直通原声）";
        int p = activePreset;
        return "当前预设：" + PRESET_NAMES[p]
                + " | 环绕:" + fxVals[p][2] + " 低音:" + fxVals[p][4] + " 清晰:" + fxVals[p][0];
    }

    public synchronized void setEnabled(boolean en) {
        this.enabled = en;
        bumpAndSave();
        rebuildSnapshot();
    }

    public synchronized void setActivePreset(int p) {
        this.activePreset = clamp(p, 0, PRESET_COUNT - 1);
        resetStates();
        bumpAndSave();
        rebuildSnapshot();
    }

    public synchronized void setFx(int p, int idx, int val) {
        if (p < 0 || p >= PRESET_COUNT || idx < 0 || idx >= FX_COUNT) return;
        fxVals[p][idx] = clamp(val, 0, 10);
        bumpAndSave();
        if (p == activePreset) rebuildSnapshot();
    }

    public synchronized void setEqTenths(int p, int idx, int tenths) {
        if (p < 0 || p >= PRESET_COUNT || idx < 0 || idx >= BAND_COUNT) return;
        eqTenths[p][idx] = clamp(tenths, MIN_TENTHS, MAX_TENTHS);
        bumpAndSave();
        if (p == activePreset) rebuildSnapshot();
    }

    public synchronized void resetPresetToDefault(int p) {
        if (p < 0 || p >= PRESET_COUNT) return;
        for (int f = 0; f < FX_COUNT; f++) fxVals[p][f] = DEFAULT_FX[p][f];
        for (int b = 0; b < BAND_COUNT; b++) eqTenths[p][b] = DEFAULT_EQ_TENTHS[p][b];
        resetStates();
        bumpAndSave();
        if (p == activePreset) rebuildSnapshot();
    }

    public synchronized void resetStates() {
        for (int i = 0; i < MAX_BIQUADS; i++) {
            x1L[i] = 0; x2L[i] = 0; y1L[i] = 0; y2L[i] = 0;
            x1R[i] = 0; x2R[i] = 0; y1R[i] = 0; y2R[i] = 0;
        }
        for (int i = 0; i < AMB_LEN; i++) {
            ambBufL[i] = 0; ambBufR[i] = 0;
        }
        ambPos = 0;
    }

    private void bumpAndSave() {
        revision++;
        if (prefs == null) return;
        SharedPreferences.Editor ed = prefs.edit();
        ed.putBoolean("enabled", enabled);
        ed.putInt("preset", activePreset);
        ed.putLong("rev", revision);
        for (int p = 0; p < PRESET_COUNT; p++) {
            for (int f = 0; f < FX_COUNT; f++) ed.putInt("p" + p + "_fx" + f, fxVals[p][f]);
            for (int b = 0; b < BAND_COUNT; b++) ed.putInt("p" + p + "_eq" + b, eqTenths[p][b]);
        }
        ed.commit();
    }

    public synchronized String exportSyncPayload() {
        StringBuilder sb = new StringBuilder();
        sb.append("FXSTATE|").append(revision).append("|").append(enabled ? 1 : 0).append("|").append(activePreset);
        for (int p = 0; p < PRESET_COUNT; p++) {
            sb.append("|");
            for (int f = 0; f < FX_COUNT; f++) {
                if (f > 0) sb.append(",");
                sb.append(fxVals[p][f]);
            }
            sb.append("|");
            for (int b = 0; b < BAND_COUNT; b++) {
                if (b > 0) sb.append(",");
                sb.append(eqTenths[p][b]);
            }
        }
        return sb.toString();
    }

    private void rebuildSnapshot() {
        if (!enabled) {
            snapshot = new Snapshot(false, 0, ONE_Q14, 0, 0, 0,
                    new int[0], new int[0], new int[0], new int[0], new int[0]);
            return;
        }
        int p = activePreset;
        int clarity = fxVals[p][0];
        int ambience = fxVals[p][1];
        int surround = fxVals[p][2];
        int dynamic = fxVals[p][3];
        int bass = fxVals[p][4];

        int[] tb0 = new int[MAX_BIQUADS];
        int[] tb1 = new int[MAX_BIQUADS];
        int[] tb2 = new int[MAX_BIQUADS];
        int[] ta1 = new int[MAX_BIQUADS];
        int[] ta2 = new int[MAX_BIQUADS];
        int count = 0;
        double maxBoostDb = 0.0;
        double nyquistLimit = sampleRate * 0.45;

        // 20-band Peaking EQ (Q=2.6 for smooth 20-band overlap)
        for (int i = 0; i < BAND_COUNT; i++) {
            int gt = eqTenths[p][i];
            if (gt == 0 || FREQS[i] >= nyquistLimit) continue;
            double db = gt / 10.0;
            if (db > maxBoostDb) maxBoostDb = db;
            count = addPeaking(tb0, tb1, tb2, ta1, ta2, count, FREQS[i], db, 2.6);
        }
        if (clarity > 0 && 6500 < nyquistLimit) {
            double db = clarity * 0.8;
            if (db > maxBoostDb) maxBoostDb = db;
            count = addHighShelf(tb0, tb1, tb2, ta1, ta2, count, 6500, db);
        }
        if (bass > 0) {
            double db = bass * 0.9;
            if (db > maxBoostDb) maxBoostDb = db;
            count = addLowShelf(tb0, tb1, tb2, ta1, ta2, count, 75, db);
        }

        int[] b0 = new int[count]; int[] b1 = new int[count]; int[] b2 = new int[count];
        int[] a1 = new int[count]; int[] a2 = new int[count];
        System.arraycopy(tb0, 0, b0, 0, count);
        System.arraycopy(tb1, 0, b1, 0, count);
        System.arraycopy(tb2, 0, b2, 0, count);
        System.arraycopy(ta1, 0, a1, 0, count);
        System.arraycopy(ta2, 0, a2, 0, count);

        double preampDb = maxBoostDb > 0 ? -(maxBoostDb * 0.45) : 0.0;
        if (preampDb < -6.0) preampDb = -6.0;
        int preampQ14 = (int) Math.round(Math.pow(10.0, preampDb / 20.0) * ONE_Q14);

        int surroundQ14 = (surround * ONE_Q14) / 14;
        int ambienceQ14 = (ambience * ONE_Q14) / 45;
        int dynamicQ14 = (dynamic * ONE_Q14) / 18;

        snapshot = new Snapshot(true, count, preampQ14, surroundQ14, ambienceQ14, dynamicQ14,
                b0, b1, b2, a1, a2);
    }

    private int addPeaking(int[] b0, int[] b1, int[] b2, int[] a1, int[] a2, int k, double freq, double db, double q) {
        double A = Math.pow(10.0, db / 40.0);
        double w0 = 2.0 * Math.PI * freq / (double) sampleRate;
        double cosW = Math.cos(w0);
        double alpha = Math.sin(w0) / (2.0 * q);
        double fb0 = 1.0 + alpha * A;
        double fb1 = -2.0 * cosW;
        double fb2 = 1.0 - alpha * A;
        double fa0 = 1.0 + alpha / A;
        double fa1 = -2.0 * cosW;
        double fa2 = 1.0 - alpha / A;
        b0[k] = (int) Math.round((fb0 / fa0) * ONE_Q14);
        b1[k] = (int) Math.round((fb1 / fa0) * ONE_Q14);
        b2[k] = (int) Math.round((fb2 / fa0) * ONE_Q14);
        a1[k] = (int) Math.round((fa1 / fa0) * ONE_Q14);
        a2[k] = (int) Math.round((fa2 / fa0) * ONE_Q14);
        return k + 1;
    }

    private int addLowShelf(int[] b0, int[] b1, int[] b2, int[] a1, int[] a2, int k, double freq, double db) {
        double A = Math.pow(10.0, db / 40.0);
        double w0 = 2.0 * Math.PI * freq / (double) sampleRate;
        double cosW = Math.cos(w0);
        double alpha = Math.sin(w0) / Math.sqrt(2.0);
        double twoSqrtA = 2.0 * Math.sqrt(A) * alpha;
        double fb0 = A * ((A + 1.0) - (A - 1.0) * cosW + twoSqrtA);
        double fb1 = 2.0 * A * ((A - 1.0) - (A + 1.0) * cosW);
        double fb2 = A * ((A + 1.0) - (A - 1.0) * cosW - twoSqrtA);
        double fa0 = (A + 1.0) + (A - 1.0) * cosW + twoSqrtA;
        double fa1 = -2.0 * ((A - 1.0) + (A + 1.0) * cosW);
        double fa2 = (A + 1.0) + (A - 1.0) * cosW - twoSqrtA;
        b0[k] = (int) Math.round((fb0 / fa0) * ONE_Q14);
        b1[k] = (int) Math.round((fb1 / fa0) * ONE_Q14);
        b2[k] = (int) Math.round((fb2 / fa0) * ONE_Q14);
        a1[k] = (int) Math.round((fa1 / fa0) * ONE_Q14);
        a2[k] = (int) Math.round((fa2 / fa0) * ONE_Q14);
        return k + 1;
    }

    private int addHighShelf(int[] b0, int[] b1, int[] b2, int[] a1, int[] a2, int k, double freq, double db) {
        double A = Math.pow(10.0, db / 40.0);
        double w0 = 2.0 * Math.PI * freq / (double) sampleRate;
        double cosW = Math.cos(w0);
        double alpha = Math.sin(w0) / Math.sqrt(2.0);
        double twoSqrtA = 2.0 * Math.sqrt(A) * alpha;
        double fb0 = A * ((A + 1.0) + (A - 1.0) * cosW + twoSqrtA);
        double fb1 = -2.0 * A * ((A - 1.0) + (A + 1.0) * cosW);
        double fb2 = A * ((A + 1.0) + (A - 1.0) * cosW - twoSqrtA);
        double fa0 = (A + 1.0) - (A - 1.0) * cosW + twoSqrtA;
        double fa1 = 2.0 * ((A - 1.0) - (A + 1.0) * cosW);
        double fa2 = (A + 1.0) - (A - 1.0) * cosW - twoSqrtA;
        b0[k] = (int) Math.round((fb0 / fa0) * ONE_Q14);
        b1[k] = (int) Math.round((fb1 / fa0) * ONE_Q14);
        b2[k] = (int) Math.round((fb2 / fa0) * ONE_Q14);
        a1[k] = (int) Math.round((fa1 / fa0) * ONE_Q14);
        a2[k] = (int) Math.round((fa2 / fa0) * ONE_Q14);
        return k + 1;
    }

    public void process16BitLE(byte[] pcm, int len, int channels) {
        Snapshot snap = snapshot;
        if (!snap.enabled) return;
        int ac = snap.activeBands;
        int sur = snap.surroundQ14;
        int amb = snap.ambienceQ14;
        int dyn = snap.dynamicQ14;
        if (ac == 0 && sur == 0 && amb == 0 && dyn == 0) return;

        int preamp = snap.preampQ14;
        int[] b0 = snap.b0; int[] b1 = snap.b1; int[] b2 = snap.b2;
        int[] a1 = snap.a1; int[] a2 = snap.a2;

        if (channels == 2) {
            int delayTap = (ambPos + AMB_LEN - 720) & (AMB_LEN - 1);
            for (int off = 0; off + 3 < len; off += 4) {
                int sL = (pcm[off + 1] << 8) | (pcm[off] & 0xFF);
                int sR = (pcm[off + 3] << 8) | (pcm[off + 2] & 0xFF);
                if (preamp != ONE_Q14) {
                    sL = (int) (((long) sL * preamp) >> SHIFT);
                    sR = (int) (((long) sR * preamp) >> SHIFT);
                }
                for (int i = 0; i < ac; i++) {
                    long yL = (long) b0[i] * sL + (long) b1[i] * x1L[i] + (long) b2[i] * x2L[i]
                            - (long) a1[i] * y1L[i] - (long) a2[i] * y2L[i];
                    int outL = (int) (yL >> SHIFT);
                    x2L[i] = x1L[i]; x1L[i] = sL; y2L[i] = y1L[i]; y1L[i] = outL; sL = outL;

                    long yR = (long) b0[i] * sR + (long) b1[i] * x1R[i] + (long) b2[i] * x2R[i]
                            - (long) a1[i] * y1R[i] - (long) a2[i] * y2R[i];
                    int outR = (int) (yR >> SHIFT);
                    x2R[i] = x1R[i]; x1R[i] = sR; y2R[i] = y1R[i]; y1R[i] = outR; sR = outR;
                }
                if (sur > 0) {
                    int mid = (sL + sR) >> 1;
                    int side = (sL - sR) >> 1;
                    side += (int) (((long) side * sur) >> SHIFT);
                    sL = mid + side;
                    sR = mid - side;
                }
                if (amb > 0) {
                    int refL = ambBufR[delayTap];
                    int refR = ambBufL[delayTap];
                    ambBufL[ambPos] = (short) clamp(sL, -32768, 32767);
                    ambBufR[ambPos] = (short) clamp(sR, -32768, 32767);
                    ambPos = (ambPos + 1) & (AMB_LEN - 1);
                    delayTap = (delayTap + 1) & (AMB_LEN - 1);
                    sL += (int) (((long) refL * amb) >> SHIFT);
                    sR += (int) (((long) refR * amb) >> SHIFT);
                }
                if (dyn > 0) {
                    sL = applySoftDynamic(sL, dyn);
                    sR = applySoftDynamic(sR, dyn);
                }
                if (sL > 32767) sL = 32767; else if (sL < -32768) sL = -32768;
                if (sR > 32767) sR = 32767; else if (sR < -32768) sR = -32768;
                pcm[off] = (byte) (sL & 0xFF);
                pcm[off + 1] = (byte) ((sL >> 8) & 0xFF);
                pcm[off + 2] = (byte) (sR & 0xFF);
                pcm[off + 3] = (byte) ((sR >> 8) & 0xFF);
            }
        } else {
            for (int off = 0; off + 1 < len; off += 2) {
                int s = (pcm[off + 1] << 8) | (pcm[off] & 0xFF);
                if (preamp != ONE_Q14) s = (int) (((long) s * preamp) >> SHIFT);
                for (int i = 0; i < ac; i++) {
                    long y = (long) b0[i] * s + (long) b1[i] * x1L[i] + (long) b2[i] * x2L[i]
                            - (long) a1[i] * y1L[i] - (long) a2[i] * y2L[i];
                    int out = (int) (y >> SHIFT);
                    x2L[i] = x1L[i]; x1L[i] = s; y2L[i] = y1L[i]; y1L[i] = out; s = out;
                }
                if (dyn > 0) s = applySoftDynamic(s, dyn);
                if (s > 32767) s = 32767; else if (s < -32768) s = -32768;
                pcm[off] = (byte) (s & 0xFF);
                pcm[off + 1] = (byte) ((s >> 8) & 0xFF);
            }
        }
    }

    private static int applySoftDynamic(int s, int dynQ14) {
        int boosted = s + (int) (((long) s * dynQ14) >> SHIFT);
        if (boosted > 28000) boosted = 28000 + ((boosted - 28000) >> 2);
        else if (boosted < -28000) boosted = -28000 + ((boosted + 28000) >> 2);
        return boosted;
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }
}
