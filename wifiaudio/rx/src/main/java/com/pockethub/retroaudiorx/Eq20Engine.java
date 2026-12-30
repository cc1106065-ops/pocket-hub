package com.pockethub.retroaudiorx;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 20-Band Graphic Equalizer with 0.1 dB precision (-12.0 dB to +12.0 dB).
 * Uses Q14 fixed-point RBJ peaking biquads + zero-gain bypass so Android 2.3.5 CPUs
 * process 44.1/48kHz stereo PCM smoothly without stutter or GC churn.
 */
public final class Eq20Engine {
    public static final int BAND_COUNT = 20;
    public static final int MIN_TENTHS = -120; // -12.0 dB
    public static final int MAX_TENTHS = 120;  // +12.0 dB

    public static final int[] FREQS = {
            31, 45, 63, 90, 125,
            180, 250, 355, 500, 710,
            1000, 1400, 2000, 2800, 4000,
            5600, 8000, 11200, 16000, 20000
    };

    public static final String[] LABELS = {
            "31Hz", "45Hz", "63Hz", "90Hz", "125Hz",
            "180Hz", "250Hz", "355Hz", "500Hz", "710Hz",
            "1k", "1.4k", "2k", "2.8k", "4k",
            "5.6k", "8k", "11.2k", "16k", "20k"
    };

    private static final String PREFS = "retro_eq20_prefs";
    private static final int SHIFT = 14;
    private static final int ONE_Q14 = 1 << SHIFT;

    private static final class FilterSnapshot {
        final boolean enabled;
        final int activeCount;
        final int preampQ14;
        final int[] b0;
        final int[] b1;
        final int[] b2;
        final int[] a1;
        final int[] a2;

        FilterSnapshot(boolean enabled, int activeCount, int preampQ14,
                       int[] b0, int[] b1, int[] b2, int[] a1, int[] a2) {
            this.enabled = enabled;
            this.activeCount = activeCount;
            this.preampQ14 = preampQ14;
            this.b0 = b0;
            this.b1 = b1;
            this.b2 = b2;
            this.a1 = a1;
            this.a2 = a2;
        }
    }

    private final int[] gainTenths = new int[BAND_COUNT];
    private boolean enabled = true;
    private int sampleRate = 44100;
    private SharedPreferences prefs;

    // Biquad delay lines for L and R channels (up to 20 bands)
    private final int[] x1L = new int[BAND_COUNT];
    private final int[] x2L = new int[BAND_COUNT];
    private final int[] y1L = new int[BAND_COUNT];
    private final int[] y2L = new int[BAND_COUNT];
    private final int[] x1R = new int[BAND_COUNT];
    private final int[] x2R = new int[BAND_COUNT];
    private final int[] y1R = new int[BAND_COUNT];
    private final int[] y2R = new int[BAND_COUNT];

    private volatile FilterSnapshot snapshot = new FilterSnapshot(
            true, 0, ONE_Q14, new int[0], new int[0], new int[0], new int[0], new int[0]);

    public synchronized void init(Context ctx) {
        if (ctx != null && prefs == null) {
            prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            enabled = prefs.getBoolean("eq_enabled", true);
            for (int i = 0; i < BAND_COUNT; i++) {
                gainTenths[i] = clamp(prefs.getInt("b_" + i, 0), MIN_TENTHS, MAX_TENTHS);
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

    public synchronized boolean isEnabled() {
        return enabled;
    }

    public synchronized void setEnabled(boolean en) {
        this.enabled = en;
        if (prefs != null) {
            prefs.edit().putBoolean("eq_enabled", en).commit();
        }
        rebuildSnapshot();
    }

    public synchronized int getBandTenths(int idx) {
        if (idx < 0 || idx >= BAND_COUNT) return 0;
        return gainTenths[idx];
    }

    public synchronized int[] getAllBandTenths() {
        int[] copy = new int[BAND_COUNT];
        System.arraycopy(gainTenths, 0, copy, 0, BAND_COUNT);
        return copy;
    }

    public synchronized void setBandTenths(int idx, int tenths) {
        if (idx < 0 || idx >= BAND_COUNT) return;
        int clamped = clamp(tenths, MIN_TENTHS, MAX_TENTHS);
        if (gainTenths[idx] == clamped) return;
        gainTenths[idx] = clamped;
        if (prefs != null) {
            prefs.edit().putInt("b_" + idx, clamped).commit();
        }
        rebuildSnapshot();
    }

    public synchronized void resetAll() {
        SharedPreferences.Editor ed = prefs != null ? prefs.edit() : null;
        for (int i = 0; i < BAND_COUNT; i++) {
            gainTenths[i] = 0;
            if (ed != null) ed.putInt("b_" + i, 0);
        }
        if (ed != null) ed.commit();
        resetStates();
        rebuildSnapshot();
    }

    public synchronized void resetStates() {
        for (int i = 0; i < BAND_COUNT; i++) {
            x1L[i] = 0; x2L[i] = 0; y1L[i] = 0; y2L[i] = 0;
            x1R[i] = 0; x2R[i] = 0; y1R[i] = 0; y2R[i] = 0;
        }
    }

    private void rebuildSnapshot() {
        if (!enabled) {
            snapshot = new FilterSnapshot(false, 0, ONE_Q14, new int[0], new int[0], new int[0], new int[0], new int[0]);
            return;
        }
        int active = 0;
        int maxBoostTenths = 0;
        double nyquistLimit = sampleRate * 0.45;
        for (int i = 0; i < BAND_COUNT; i++) {
            if (gainTenths[i] != 0 && FREQS[i] < nyquistLimit) {
                active++;
                if (gainTenths[i] > maxBoostTenths) maxBoostTenths = gainTenths[i];
            }
        }
        if (active == 0) {
            snapshot = new FilterSnapshot(true, 0, ONE_Q14, new int[0], new int[0], new int[0], new int[0], new int[0]);
            return;
        }
        int[] b0 = new int[active];
        int[] b1 = new int[active];
        int[] b2 = new int[active];
        int[] a1 = new int[active];
        int[] a2 = new int[active];

        // Gentle headroom attenuation only when positive boost exists to prevent clipping
        double preampDb = maxBoostTenths > 0 ? -(maxBoostTenths * 0.05) : 0.0;
        if (preampDb < -6.0) preampDb = -6.0;
        int preampQ14 = (int) Math.round(Math.pow(10.0, preampDb / 20.0) * ONE_Q14);

        int k = 0;
        double q = 2.8; // Optimal Q for 20-band ISO spacing (~1/2 octave)
        for (int i = 0; i < BAND_COUNT; i++) {
            int gt = gainTenths[i];
            if (gt == 0 || FREQS[i] >= nyquistLimit) continue;
            double db = gt / 10.0;
            double A = Math.pow(10.0, db / 40.0);
            double w0 = 2.0 * Math.PI * FREQS[i] / (double) sampleRate;
            double cosW = Math.cos(w0);
            double sinW = Math.sin(w0);
            double alpha = sinW / (2.0 * q);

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
            k++;
        }
        snapshot = new FilterSnapshot(true, active, preampQ14, b0, b1, b2, a1, a2);
    }

    /** In-place 16-bit little-endian PCM EQ processing. */
    public void process16BitLE(byte[] pcm, int len, int channels) {
        FilterSnapshot snap = snapshot;
        if (!snap.enabled || snap.activeCount == 0) return;

        int ac = snap.activeCount;
        int preamp = snap.preampQ14;
        int[] b0 = snap.b0;
        int[] b1 = snap.b1;
        int[] b2 = snap.b2;
        int[] a1 = snap.a1;
        int[] a2 = snap.a2;

        if (channels == 2) {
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
                    x2L[i] = x1L[i]; x1L[i] = sL;
                    y2L[i] = y1L[i]; y1L[i] = outL;
                    sL = outL;

                    long yR = (long) b0[i] * sR + (long) b1[i] * x1R[i] + (long) b2[i] * x2R[i]
                            - (long) a1[i] * y1R[i] - (long) a2[i] * y2R[i];
                    int outR = (int) (yR >> SHIFT);
                    x2R[i] = x1R[i]; x1R[i] = sR;
                    y2R[i] = y1R[i]; y1R[i] = outR;
                    sR = outR;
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
                if (preamp != ONE_Q14) {
                    s = (int) (((long) s * preamp) >> SHIFT);
                }
                for (int i = 0; i < ac; i++) {
                    long y = (long) b0[i] * s + (long) b1[i] * x1L[i] + (long) b2[i] * x2L[i]
                            - (long) a1[i] * y1L[i] - (long) a2[i] * y2L[i];
                    int out = (int) (y >> SHIFT);
                    x2L[i] = x1L[i]; x1L[i] = s;
                    y2L[i] = y1L[i]; y1L[i] = out;
                    s = out;
                }
                if (s > 32767) s = 32767; else if (s < -32768) s = -32768;
                pcm[off] = (byte) (s & 0xFF);
                pcm[off + 1] = (byte) ((s >> 8) & 0xFF);
            }
        }
    }

    public static String formatDb(int tenths) {
        int abs = Math.abs(tenths);
        String sign = tenths > 0 ? "+" : (tenths < 0 ? "-" : " ");
        return sign + (abs / 10) + "." + (abs % 10) + "dB";
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }
}
