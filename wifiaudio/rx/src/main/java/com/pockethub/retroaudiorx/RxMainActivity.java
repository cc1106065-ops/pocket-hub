package com.pockethub.retroaudiorx;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

public final class RxMainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView lblState;
    private TextView lblDetail;
    private TextView lblVol;
    private SeekBar seekVol;
    private Button btnToggle;
    private Button btnEqSwitch;
    private View lampRed;
    private View lampYellow;
    private View lampGreen;
    private AudioManager audioManager;
    private Eq20Engine eq;

    private final TextView[] eqValLabels = new TextView[Eq20Engine.BAND_COUNT];
    private final SeekBar[] eqSliders = new SeekBar[Eq20Engine.BAND_COUNT];
    private boolean updatingEqUi = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        eq = AudioRxService.getEq(this);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        buildUi();
        if (!AudioRxService.isRunning()) {
            startService(new Intent(this, AudioRxService.class));
        }
        AudioRxService.setListener(new AudioRxService.StatusListener() {
            @Override
            public void onStatusUpdated(final String stateText, final String detailText, final int lightState) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        updateTrafficLight(lightState);
                        if (lblState != null) {
                            lblState.setText(stateText);
                            int c = (lightState == AudioRxService.LIGHT_GREEN) ? 0xFF34D399
                                    : (lightState == AudioRxService.LIGHT_YELLOW ? 0xFFFBBF24 : 0xFFF87171);
                            lblState.setTextColor(c);
                        }
                        if (lblDetail != null) lblDetail.setText(detailText);
                        updateToggleBtn();
                    }
                });
            }

            @Override
            public void onEqChangedExternally() {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        refreshAllEqUi();
                    }
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        AudioRxService.setListener(null);
        super.onDestroy();
    }

    private GradientDrawable circleBg(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private void updateTrafficLight(int lightState) {
        if (lampRed == null) return;
        lampRed.setBackgroundDrawable(circleBg(lightState == AudioRxService.LIGHT_RED ? 0xFFEF4444 : 0xFF3B1519));
        lampYellow.setBackgroundDrawable(circleBg(lightState == AudioRxService.LIGHT_YELLOW ? 0xFFFACC15 : 0xFF3B3314));
        lampGreen.setBackgroundDrawable(circleBg(lightState == AudioRxService.LIGHT_GREEN ? 0xFF22C55E : 0xFF143523));
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0B1220);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(12, 12, 12, 20);

        // Header + Traffic Light row
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("小破手机无损音响 v1.0.3");
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        title.getPaint().setFakeBoldText(true);
        topRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 3-lamp Traffic Light housing
        LinearLayout tlBox = new LinearLayout(this);
        tlBox.setOrientation(LinearLayout.HORIZONTAL);
        tlBox.setGravity(Gravity.CENTER_VERTICAL);
        tlBox.setBackgroundColor(0xFF1E293B);
        tlBox.setPadding(8, 5, 8, 5);
        lampRed = makeLamp();
        lampYellow = makeLamp();
        lampGreen = makeLamp();
        LinearLayout.LayoutParams lpLamp = new LinearLayout.LayoutParams(18, 18);
        lpLamp.setMargins(3, 0, 3, 0);
        tlBox.addView(lampRed, lpLamp);
        tlBox.addView(lampYellow, lpLamp);
        tlBox.addView(lampGreen, lpLamp);
        topRow.addView(tlBox);
        root.addView(topRow);

        lblState = new TextView(this);
        lblState.setText("正在启动无损音频监听...");
        lblState.setTextColor(0xFFFBBF24);
        lblState.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        lblState.setPadding(0, 8, 0, 2);
        root.addView(lblState);

        lblDetail = new TextView(this);
        lblDetail.setText("本机 IP: " + AudioRxService.getLocalIp(this) + " | OTA:" + AudioRxService.OTA_HTTP_PORT);
        lblDetail.setTextColor(0xFF94A3B8);
        lblDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        lblDetail.setPadding(0, 0, 0, 10);
        root.addView(lblDetail);

        // Volume slider
        int maxVol = audioManager != null ? audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 15;
        int curVol = audioManager != null ? audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) : maxVol;

        lblVol = new TextView(this);
        lblVol.setText("3.5mm 硬件音量：" + curVol + "/" + maxVol);
        lblVol.setTextColor(0xFFE2E8F0);
        lblVol.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        root.addView(lblVol);

        seekVol = new SeekBar(this);
        seekVol.setMax(maxVol);
        seekVol.setProgress(curVol);
        seekVol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && audioManager != null) {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0);
                }
                lblVol.setText("3.5mm 硬件音量：" + progress + "/" + sb.getMax());
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        root.addView(seekVol);

        // Service toggle + OTA info row
        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actLp.setMargins(0, 6, 0, 12);

        btnToggle = new Button(this);
        btnToggle.setTextColor(0xFFFFFFFF);
        btnToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btnToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (AudioRxService.isRunning()) {
                    stopService(new Intent(RxMainActivity.this, AudioRxService.class));
                } else {
                    startService(new Intent(RxMainActivity.this, AudioRxService.class));
                }
                ui.postDelayed(new Runnable() {
                    @Override public void run() { updateToggleBtn(); }
                }, 250L);
            }
        });
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.rightMargin = 6;
        actRow.addView(btnToggle, tLp);

        Button btnOta = new Button(this);
        btnOta.setText("OTA更新通道");
        btnOta.setTextColor(0xFFFFFFFF);
        btnOta.setBackgroundColor(0xFF0284C7);
        btnOta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btnOta.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String ip = AudioRxService.getLocalIp(RxMainActivity.this);
                Toast.makeText(RxMainActivity.this,
                        "免SD卡更新已就绪！\n主力机浏览器打开:\nhttp://" + ip + ":" + AudioRxService.OTA_HTTP_PORT,
                        Toast.LENGTH_LONG).show();
            }
        });
        actRow.addView(btnOta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(actRow, actLp);

        // 20-Band 0.1dB EQ Header
        LinearLayout eqHeader = new LinearLayout(this);
        eqHeader.setOrientation(LinearLayout.HORIZONTAL);
        eqHeader.setGravity(Gravity.CENTER_VERTICAL);
        eqHeader.setPadding(0, 4, 0, 6);

        TextView eqTitle = new TextView(this);
        eqTitle.setText("20段精细EQ (0.1dB)");
        eqTitle.setTextColor(0xFF38BDF8);
        eqTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        eqTitle.getPaint().setFakeBoldText(true);
        eqHeader.addView(eqTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnEqSwitch = new Button(this);
        btnEqSwitch.setTextColor(0xFFFFFFFF);
        btnEqSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        btnEqSwitch.setPadding(8, 4, 8, 4);
        btnEqSwitch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                eq.setEnabled(!eq.isEnabled());
                updateEqSwitchBtn();
            }
        });
        eqHeader.addView(btnEqSwitch);

        Button btnReset = new Button(this);
        btnReset.setText("归零");
        btnReset.setTextColor(0xFFFFFFFF);
        btnReset.setBackgroundColor(0xFF475569);
        btnReset.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        btnReset.setPadding(8, 4, 8, 4);
        btnReset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                eq.resetAll();
                refreshAllEqUi();
                Toast.makeText(RxMainActivity.this, "20段EQ已全部归零", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.leftMargin = 6;
        eqHeader.addView(btnReset, rLp);
        root.addView(eqHeader);

        // 20-Band rows with -0.1 / SeekBar / +0.1
        for (int i = 0; i < Eq20Engine.BAND_COUNT; i++) {
            final int bandIdx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, 2, 0, 2);

            TextView lblFreq = new TextView(this);
            lblFreq.setText(Eq20Engine.LABELS[i]);
            lblFreq.setTextColor(0xFFE2E8F0);
            lblFreq.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            row.addView(lblFreq, new LinearLayout.LayoutParams(44, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView lblVal = new TextView(this);
            lblVal.setText(Eq20Engine.formatDb(eq.getBandTenths(i)));
            lblVal.setTextColor(0xFF34D399);
            lblVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            eqValLabels[i] = lblVal;
            row.addView(lblVal, new LinearLayout.LayoutParams(52, ViewGroup.LayoutParams.WRAP_CONTENT));

            Button btnMinus = new Button(this);
            btnMinus.setText("-");
            btnMinus.setTextColor(0xFFFFFFFF);
            btnMinus.setBackgroundColor(0xFF334155);
            btnMinus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            btnMinus.setPadding(0, 0, 0, 0);
            btnMinus.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int nv = eq.getBandTenths(bandIdx) - 1;
                    eq.setBandTenths(bandIdx, nv);
                    refreshSingleEqUi(bandIdx);
                }
            });
            row.addView(btnMinus, new LinearLayout.LayoutParams(28, 28));

            SeekBar sb = new SeekBar(this);
            sb.setMax(Eq20Engine.MAX_TENTHS - Eq20Engine.MIN_TENTHS); // 240 steps = 0.1dB each
            sb.setProgress(eq.getBandTenths(i) - Eq20Engine.MIN_TENTHS);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (updatingEqUi) return;
                    int tenths = progress + Eq20Engine.MIN_TENTHS;
                    eq.setBandTenths(bandIdx, tenths);
                    eqValLabels[bandIdx].setText(Eq20Engine.formatDb(tenths));
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
            eqSliders[i] = sb;
            row.addView(sb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button btnPlus = new Button(this);
            btnPlus.setText("+");
            btnPlus.setTextColor(0xFFFFFFFF);
            btnPlus.setBackgroundColor(0xFF334155);
            btnPlus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            btnPlus.setPadding(0, 0, 0, 0);
            btnPlus.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int nv = eq.getBandTenths(bandIdx) + 1;
                    eq.setBandTenths(bandIdx, nv);
                    refreshSingleEqUi(bandIdx);
                }
            });
            row.addView(btnPlus, new LinearLayout.LayoutParams(28, 28));

            root.addView(row);
        }

        TextView tip = new TextView(this);
        tip.setText("提示：20段EQ永久保存在小破手机，换任意手机连过来都自动生效。也可在主力机浏览器打开 http://IP:18292 大屏微调EQ或一键OTA更新。");
        tip.setTextColor(0xFF64748B);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tip.setPadding(0, 12, 0, 0);
        root.addView(tip);

        scroll.addView(root);
        setContentView(scroll);
        updateToggleBtn();
        updateEqSwitchBtn();
        updateTrafficLight(AudioRxService.isRunning() ? AudioRxService.LIGHT_YELLOW : AudioRxService.LIGHT_RED);
    }

    private View makeLamp() {
        View v = new View(this);
        v.setBackgroundDrawable(circleBg(0xFF334155));
        return v;
    }

    private void updateToggleBtn() {
        if (btnToggle == null) return;
        boolean on = AudioRxService.isRunning();
        btnToggle.setText(on ? "停止接收" : "开启接收");
        btnToggle.setBackgroundColor(on ? 0xFFDC2626 : 0xFF059669);
    }

    private void updateEqSwitchBtn() {
        if (btnEqSwitch == null) return;
        boolean en = eq.isEnabled();
        btnEqSwitch.setText(en ? "EQ:开" : "EQ:关");
        btnEqSwitch.setBackgroundColor(en ? 0xFF059669 : 0xFF64748B);
    }

    private void refreshSingleEqUi(int idx) {
        updatingEqUi = true;
        int t = eq.getBandTenths(idx);
        eqValLabels[idx].setText(Eq20Engine.formatDb(t));
        eqSliders[idx].setProgress(t - Eq20Engine.MIN_TENTHS);
        updatingEqUi = false;
    }

    private void refreshAllEqUi() {
        updatingEqUi = true;
        for (int i = 0; i < Eq20Engine.BAND_COUNT; i++) {
            int t = eq.getBandTenths(i);
            eqValLabels[i].setText(Eq20Engine.formatDb(t));
            eqSliders[i].setProgress(t - Eq20Engine.MIN_TENTHS);
        }
        updatingEqUi = false;
        updateEqSwitchBtn();
    }
}
